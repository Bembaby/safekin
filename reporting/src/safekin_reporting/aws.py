"""Two Lambda entry points. The API never reads the incoming bucket."""

import json
import os
import re
from contextlib import closing
from dataclasses import dataclass
from functools import cache
from typing import Any, Protocol, TypedDict
from urllib.parse import unquote_plus
from uuid import uuid4

import boto3
from botocore.config import Config
from botocore.exceptions import ClientError

from .api import Role, handle
from .domain import ExportId, Period, Result, Status
from .ingestion import DIGESTS, MAX_BYTES, UnapprovedFile, fixture, ingest, validate
from .telemetry import Code, log


class S3(Protocol):
    def get_object(self, **params: object) -> dict[str, Any]: ...
    def put_object(self, **params: object) -> object: ...


@cache
def _s3() -> S3:
    # A warm execution environment can reuse the SDK client, never a caller's authorization.
    config = Config(connect_timeout=1, read_timeout=2, retries={"total_max_attempts": 2})
    client: S3 = boto3.client("s3", config=config)
    return client


def _receipt(result: Result) -> bytes:
    return json.dumps({"sha256": DIGESTS[result.export_id], "status": result.status}).encode()


@dataclass(frozen=True)
class ReceiptWriter:
    bucket: str
    client: S3

    def save(self, result: Result) -> bool:
        try:
            self.client.put_object(
                Bucket=self.bucket,
                Key=f"receipts/{result.export_id}.json",
                Body=_receipt(result),
                ContentType="application/json",
                IfNoneMatch="*",
                ServerSideEncryption="AES256",
            )
        except ClientError as exc:
            if exc.response["Error"]["Code"] == "PreconditionFailed":
                return False
            raise
        return True


@dataclass(frozen=True)
class ReceiptReader:
    bucket: str

    def read(self, export_id: ExportId, period: Period) -> Result:
        try:
            response = _s3().get_object(Bucket=self.bucket, Key=f"receipts/{export_id}.json")
        except ClientError as exc:
            if exc.response["Error"]["Code"] == "NoSuchKey":
                return Result(export_id, Status.PENDING)
            raise
        expected = validate(export_id, fixture(export_id))
        with closing(response["Body"]) as body:
            if body.read(MAX_BYTES + 1) != _receipt(expected):
                raise ValueError("Receipt mismatch")
        return expected.window(period)

    def statuses(self) -> dict[ExportId, Status]:
        return {key: self.read(key, Period()).status for key in ExportId}


def _process(record: dict[str, Any]) -> Code:
    source = os.environ["INPUT_BUCKET"]
    try:
        bucket = record["s3"]["bucket"]["name"]
        obj = record["s3"]["object"]
        key = unquote_plus(obj["key"], errors="strict")
        version = obj["versionId"]
        size = obj["size"]
        if (
            bucket != source
            or record["eventSource"] != "aws:s3"
            or record["eventName"] != "ObjectCreated:Put"
            or not isinstance(version, str)
            or version in {"", "null"}
            or type(size) is not int
            or not 0 < size <= MAX_BYTES
        ):
            return Code.REJECTED
        match = re.fullmatch(r"incoming/([a-z]+)\.json", key)
        if not match:
            return Code.REJECTED
        export_id = ExportId(match[1])
    except (KeyError, ValueError, TypeError, AttributeError):
        return Code.REJECTED

    client = _s3()
    response = client.get_object(Bucket=source, Key=key, VersionId=version)
    with closing(response["Body"]) as body:
        raw = body.read(MAX_BYTES + 1)
    if len(raw) != size:
        return Code.REJECTED
    writer = ReceiptWriter(os.environ["RECEIPT_BUCKET"], client)
    try:
        return ingest(writer, export_id, raw)
    except UnapprovedFile:
        return Code.REJECTED


def on_upload(event: dict[str, Any], context: object) -> None:
    if isinstance(event, dict) and event.get("Event") == "s3:TestEvent":
        known = event.get("Bucket") == os.environ["INPUT_BUCKET"]
        log(uuid4(), Code.OK if known else Code.REJECTED)
        return
    records = event.get("Records") if isinstance(event, dict) else None
    if not isinstance(records, list) or not records:
        log(uuid4(), Code.REJECTED)
        return
    failed = False
    for record in records:
        reference = uuid4()
        try:
            code = _process(record)
        except Exception:
            # Keep credentials, bucket names, SDK errors and event bodies out of runtime logs.
            code = Code.INGEST_FAILED
            failed = True
        log(reference, code)
    if failed:
        # S3 invokes asynchronously. Let Lambda retry the batch, including committed records.
        raise RuntimeError(Code.INGEST_FAILED.value)


def _role(event: dict[str, Any]) -> Role | None:
    try:
        context = event["requestContext"]
        if (
            event["version"] != "2.0"
            or context["apiId"] != os.environ["API_ID"]
            or context["stage"] != "$default"
        ):
            return None
        arn = context["authorizer"]["iam"]["userArn"]
        role_path, session = arn.rsplit("/", 1)
        if not session:
            return None
        for role in Role:
            if role_path == os.environ[f"{role.name}_ARN_PREFIX"]:
                return role
    except (KeyError, TypeError, AttributeError, ValueError):
        return None
    return None


class ProxyResponse(TypedDict):
    statusCode: int
    headers: dict[str, str]
    body: str


def on_request(event: dict[str, Any], context: object) -> ProxyResponse:
    if not isinstance(event, dict):
        event = {}
    role = _role(event)
    method = path = query = ""
    if role:
        try:
            method = event["requestContext"]["http"]["method"]
            path = event["rawPath"]
            query = event.get("rawQueryString", "")
            if not all(isinstance(value, str) for value in (method, path, query)):
                role = None
        except (KeyError, TypeError):
            role = None
    # Only API Gateway supplies the trusted context. Ignore all caller-provided role headers.
    result = handle(
        ReceiptReader(os.environ["RECEIPT_BUCKET"]),
        role,
        method,
        path,
        query,
        has_body=bool(event.get("body")),
    )
    result.headers.pop("WWW-Authenticate", None)
    return {
        "statusCode": result.status,
        "headers": result.headers,
        "body": json.dumps(result.body, allow_nan=False),
    }
