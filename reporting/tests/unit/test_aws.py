"""Synthetic S3 notifications and HTTP API v2 events. No AWS credentials or network."""

import io
import json
import os
from typing import Any
from uuid import UUID

import pytest
from botocore import UNSIGNED
from botocore.config import Config
from botocore.exceptions import ClientError
from botocore.session import Session
from botocore.stub import Stubber

from safekin_reporting import aws
from safekin_reporting.domain import ExportId
from safekin_reporting.ingestion import DIGESTS, fixture

PREFIX = "arn:aws:sts::111122223333:assumed-role/sample-"
WEEK = fixture(ExportId.WEEK)


def failure(code: str) -> ClientError:
    return ClientError({"Error": {"Code": code, "Message": "private-sdk-text"}}, "test")


class Objects:
    def __init__(self) -> None:
        self.versions = {("incoming/week.json", "v1"): WEEK}
        self.receipts: dict[str, bytes] = {}
        self.requests = 0
        self.lose_response = False

    def get_object(self, **params: Any) -> dict[str, Any]:
        self.requests += 1
        key = params["Key"]
        if params["Bucket"] == "inbox":
            return {"Body": io.BytesIO(self.versions[key, params["VersionId"]])}
        assert params["Bucket"] == "outbox" and key.startswith("receipts/")
        if key not in self.receipts:
            raise failure("NoSuchKey")
        return {"Body": io.BytesIO(self.receipts[key])}

    def put_object(self, **params: Any) -> None:
        self.requests += 1
        key = params["Key"]
        assert params["Bucket"] == "outbox" and key.startswith("receipts/")
        assert params["ServerSideEncryption"] == "AES256" and params["IfNoneMatch"] == "*"
        if key in self.receipts:
            raise failure("PreconditionFailed")
        self.receipts[key] = params["Body"]
        if self.lose_response:
            self.lose_response = False
            raise TimeoutError("private-sdk-text")


@pytest.fixture
def objects(monkeypatch: pytest.MonkeyPatch) -> Objects:
    store = Objects()
    monkeypatch.setattr(aws, "_s3", lambda: store)
    monkeypatch.setenv("INPUT_BUCKET", "inbox")
    monkeypatch.setenv("RECEIPT_BUCKET", "outbox")
    monkeypatch.setenv("API_ID", "lab-api")
    monkeypatch.setenv("OBSERVER_ARN_PREFIX", PREFIX + "observer")
    monkeypatch.setenv("REVIEWER_ARN_PREFIX", PREFIX + "reviewer")
    return store


def record(**fields: object) -> dict[str, Any]:
    return {
        "eventSource": "aws:s3",
        "eventName": "ObjectCreated:Put",
        "s3": {
            "bucket": {"name": "inbox"},
            "object": {
                "key": "incoming%2Fweek.json",
                "versionId": "v1",
                "size": len(WEEK),
                **fields,
            },
        },
    }


def request(role: str = "reviewer", path: str = "/v1/exports/week/report") -> dict[str, Any]:
    return {
        "version": "2.0",
        "rawPath": path,
        "rawQueryString": "",
        "headers": {"x-role": "reviewer", "authorization": "private-header"},
        "requestContext": {
            "apiId": "lab-api",
            "stage": "$default",
            "http": {"method": "GET"},
            "authorizer": {"iam": {"userArn": PREFIX + role + "/session"}},
        },
    }


def codes(capsys: pytest.CaptureFixture[str]) -> list[str]:
    output = capsys.readouterr()
    assert not output.err
    result = []
    for line in output.out.splitlines():
        data = json.loads(line)
        assert set(data) == {"requestId", "code"} and UUID(data["requestId"]).version == 4
        result.append(data["code"])
    return result


def test_lost_response_replays_once(objects: Objects, capsys: pytest.CaptureFixture[str]) -> None:
    objects.lose_response = True
    with pytest.raises(RuntimeError, match=r"^INGEST_FAILED$") as exc:
        aws.on_upload({"Records": [record()]}, None)
    assert exc.value.__context__ is None
    aws.on_upload({"Records": [record(), record()]}, None)
    assert list(objects.receipts) == ["receipts/week.json"]
    assert set(json.loads(objects.receipts["receipts/week.json"])) == {"status", "sha256"}
    assert codes(capsys) == ["INGEST_FAILED", "REPLAY", "REPLAY"]


def test_version_bound_ingestion_and_api(objects: Objects) -> None:
    assert aws.on_request(request(), None)["statusCode"] == 409
    objects.versions["incoming/week.json", "v2"] = WEEK.replace(b"4100", b"4101")
    aws.on_upload({"Records": [record(versionId="v2")]}, None)
    assert not objects.receipts
    aws.on_upload({"Records": [record()]}, None)
    event = request()
    event["rawQueryString"] = "start=2026-12-04&end=2026-12-04&check=true"
    report = aws.on_request(event, None)
    assert report["statusCode"] == 200
    body = json.loads(report["body"])
    assert body["days"] == [{"date": "2026-12-04", "steps": None}]
    assert body["check"] == "verified"
    status = aws.on_request(request("observer", "/v1/exports"), None)
    assert status["statusCode"] == 200
    assert [i["status"] for i in json.loads(status["body"])["exports"]] == [
        "ready",
        "pending",
        "pending",
        "pending",
    ]
    objects.receipts["receipts/week.json"] = b"unverified"
    assert aws.on_request(request(), None)["statusCode"] == 503


def test_invalid_fixture_is_terminal(objects: Objects, capsys: pytest.CaptureFixture[str]) -> None:
    raw = fixture(ExportId.INVALID)
    objects.versions["incoming/invalid.json", "v1"] = raw
    bad = record(key="incoming/invalid.json", size=len(raw))
    aws.on_upload({"Records": [bad, bad]}, None)
    assert codes(capsys) == ["INVALID_FILE", "REPLAY"]
    response = aws.on_request(request(path="/v1/exports/invalid/report"), None)
    assert response["statusCode"] == 409
    assert json.loads(response["body"])["code"] == "INVALID_FILE"


def test_untrusted_event_never_reads_an_object(
    objects: Objects, capsys: pytest.CaptureFixture[str]
) -> None:
    wrong = record()
    wrong["s3"]["bucket"]["name"] = "elsewhere"
    records = [
        wrong,
        {},
        record() | {"eventSource": "other"},
        record() | {"eventName": "ObjectRemoved:Delete"},
        record(size=4097),
        record(key="../file"),
        record(key="incoming/unknown.json"),
        record(versionId=""),
        record(versionId="null"),
        record(key=None),
        record(size=True),
    ]
    aws.on_upload({"Records": records}, None)
    assert codes(capsys) == ["REJECTED"] * len(records)
    aws.on_upload({"Event": "s3:TestEvent", "Bucket": "inbox"}, None)
    assert codes(capsys) == ["OK"]
    assert objects.requests == 0


def test_aws_denial_never_accesses_storage(objects: Objects) -> None:
    events = [
        {},
        request("reviewer-extra"),
        request("observer"),
        request() | {"version": "1.0"},
        request() | {"requestContext": {}},
        request() | {"body": "private-header"},
        request() | {"rawQueryString": "check=true&check=false"},
    ]
    wrong_gateway = request()
    wrong_gateway["requestContext"]["apiId"] = "elsewhere"
    events.append(wrong_gateway)
    for event in events:
        response = aws.on_request(event, None)
        assert response["statusCode"] in {400, 401, 403}
        assert "private-header" not in str(response)
    assert objects.requests == 0


def test_transient_error_retries_and_missing_access_is_not_pending(
    objects: Objects, monkeypatch: pytest.MonkeyPatch, capsys: pytest.CaptureFixture[str]
) -> None:
    def busy(**params: Any) -> None:
        raise failure("ConditionalRequestConflict")

    with monkeypatch.context() as patch:
        patch.setattr(objects, "put_object", busy)
        with pytest.raises(RuntimeError, match="INGEST_FAILED"):
            aws.on_upload({"Records": [record()]}, None)
    assert not objects.receipts
    aws.on_upload({"Records": [record()]}, None)
    assert codes(capsys) == ["INGEST_FAILED", "INGESTED"]
    monkeypatch.setattr(objects, "get_object", busy)
    assert aws.on_request(request(), None)["statusCode"] == 503


def test_sdk_validates_the_exact_version_and_conditional_put(
    objects: Objects, monkeypatch: pytest.MonkeyPatch
) -> None:
    for name in tuple(os.environ):
        if name.startswith("AWS_"):
            monkeypatch.delenv(name)
    monkeypatch.setenv("AWS_CONFIG_FILE", os.devnull)
    monkeypatch.setenv("AWS_SHARED_CREDENTIALS_FILE", os.devnull)
    monkeypatch.setenv("AWS_EC2_METADATA_DISABLED", "true")
    monkeypatch.setenv("INPUT_BUCKET", "inbox")
    monkeypatch.setenv("RECEIPT_BUCKET", "outbox")
    client = Session().create_client(
        "s3", region_name="us-east-1", config=Config(signature_version=UNSIGNED)
    )
    monkeypatch.setattr(aws, "_s3", lambda: client)
    payload = json.dumps({"sha256": DIGESTS[ExportId.WEEK], "status": "ready"}).encode()
    with Stubber(client) as stub:
        stub.add_response(
            "get_object",
            {"Body": io.BytesIO(WEEK)},
            {"Bucket": "inbox", "Key": "incoming/week.json", "VersionId": "v1"},
        )
        stub.add_response(
            "put_object",
            {},
            {
                "Bucket": "outbox",
                "Key": "receipts/week.json",
                "Body": payload,
                "ContentType": "application/json",
                "IfNoneMatch": "*",
                "ServerSideEncryption": "AES256",
            },
        )
        aws.on_upload({"Records": [record()]}, None)
        stub.assert_no_pending_responses()
