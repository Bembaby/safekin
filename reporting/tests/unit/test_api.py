import json
from datetime import date
from pathlib import Path
from typing import Any
from uuid import UUID

import pytest
from jsonschema import Draft202012Validator, FormatChecker
from openapi_spec_validator import validate as validate_spec

from safekin_reporting import local
from safekin_reporting.api import Response, Role, handle
from safekin_reporting.domain import Day, ExportId, Period, Result, Status
from safekin_reporting.ingestion import fixture, validate
from safekin_reporting.local import LocalApp

SPEC = json.loads(
    (Path(__file__).resolve().parents[3] / "contracts/reporting.openapi.json").read_bytes()
)
CATALOG = "/v1/exports"
REPORT = "/v1/exports/week/report"


class Store:
    def __init__(self) -> None:
        self.calls = 0

    def statuses(self) -> dict[ExportId, Status]:
        self.calls += 1
        return {ExportId.WEEK: Status.READY, ExportId.INVALID: Status.FAILED}

    def read(self, export_id: ExportId, period: Period) -> Result:
        self.calls += 1
        return validate(export_id, fixture(export_id)).window(period)


def assert_contract(result: Response, path: str = REPORT) -> None:
    route = CATALOG if path == CATALOG else "/v1/exports/{id}/report"
    response = SPEC["paths"][route]["get"]["responses"][str(result.status)]
    if "$ref" in response:
        response = SPEC["components"]["responses"]["Problem"]
    schema = response["content"][result.headers["Content-Type"]]["schema"]
    validator = Draft202012Validator(
        {**schema, "components": SPEC["components"]}, format_checker=FormatChecker()
    )
    validator.validate(json.loads(json.dumps(result.body)))
    reference = result.headers["X-Request-Id"]
    assert UUID(reference).version == 4
    assert result.headers["Cache-Control"] == "no-store"
    if result.status != 200:
        assert result.body["requestId"] == reference and result.body["status"] == result.status


def test_openapi() -> None:
    validate_spec(SPEC)


@pytest.mark.parametrize("role", [Role.REVIEWER, Role.OBSERVER])
def test_catalog(role: Role) -> None:
    store = Store()
    result = handle(store, role, "GET", CATALOG)
    assert store.calls == 1 and result.status == 200
    assert result.body["exports"] == [
        {"id": "week", "status": "ready", "code": None},
        {"id": "zero", "status": "pending", "code": None},
        {"id": "empty", "status": "pending", "code": None},
        {"id": "invalid", "status": "failed", "code": "INVALID_FILE"},
    ]
    assert_contract(result, CATALOG)


@pytest.mark.parametrize(
    ("role", "path", "query", "status"),
    [
        (None, CATALOG, "", 401),
        (None, REPORT, "", 401),
        (Role.OBSERVER, REPORT, "", 403),
        (Role.OBSERVER, REPORT, "end=bad", 403),
        (Role.REVIEWER, CATALOG, "query=bad", 400),
        (Role.REVIEWER, "/v1/exports/bad/report", "", 404),
        (Role.REVIEWER, REPORT, "start=2026-11-30", 400),
        (Role.REVIEWER, REPORT, "end=2026-12-08", 400),
        (Role.REVIEWER, REPORT, "start=2026-12-07&end=2026-12-01", 400),
        (Role.REVIEWER, REPORT, "start=20261201", 400),
        (Role.REVIEWER, REPORT, "end=", 400),
        (Role.REVIEWER, REPORT, "check=true&check=false", 400),
        (Role.REVIEWER, REPORT, "start=2026-12-01&%73tart=2026-12-01", 400),
        (Role.REVIEWER, REPORT, "check=1", 400),
        (Role.REVIEWER, REPORT, "source=other", 400),
    ],
)
def test_rejection_precedes_storage(role: Role | None, path: str, query: str, status: int) -> None:
    store = Store()
    result = handle(store, role, "GET", path, query)
    assert result.status == status
    assert store.calls == 0
    assert_contract(result, path)


def test_no_submission_or_get_body() -> None:
    store = Store()
    assert handle(store, Role.REVIEWER, "POST", CATALOG).status == 404
    assert handle(store, Role.REVIEWER, "GET", REPORT, has_body=True).status == 400
    assert store.calls == 0


@pytest.mark.parametrize(
    ("path", "query", "recorded", "median"),
    [
        (REPORT, "", 6, 3900),
        (REPORT, "start=2026-12-01&end=2026-12-02", 2, 3850),
        (REPORT, "start=2026-12-04&end=2026-12-04", 0, None),
        (REPORT, "start=2026-12-03&end=2026-12-05", 2, None),
        (REPORT, "start=2026-12-07", 1, None),
        (REPORT, "end=2026-12-04", 3, 4000),
        ("/v1/exports/empty/report", "", 0, None),
        ("/v1/exports/zero/report", "", 7, 3800),
    ],
)
def test_windows(path: str, query: str, recorded: int, median: int | None) -> None:
    result = handle(Store(), Role.REVIEWER, "GET", path, query)
    assert result.status == 200 and result.body["recordedDays"] == recorded
    assert result.body["medianSteps"] == median and result.body["check"] == "off"
    assert_contract(result)


def test_failed_and_corrupt_results() -> None:
    class WrongDay(Store):
        def read(self, export_id: ExportId, period: Period) -> Result:
            return Result(export_id, Status.READY, (Day(date(2026, 12, 4), 123),))

    invalid = handle(Store(), Role.REVIEWER, "GET", "/v1/exports/invalid/report")
    assert invalid.status == 409 and invalid.body["code"] == "INVALID_FILE"
    assert_contract(invalid)
    corrupt = handle(WrongDay(), Role.REVIEWER, "GET", REPORT)
    assert corrupt.status == 503 and "days" not in corrupt.body
    assert_contract(corrupt)


def test_storage_and_provider_errors_are_sanitized(capsys: pytest.CaptureFixture[str]) -> None:
    class Down(Store):
        def statuses(self) -> dict[ExportId, Status]:
            raise RuntimeError("do-not-print/credentials")

    class Broken:
        async def complete(self, evidence: bytes) -> bytes:
            raise RuntimeError("do-not-print/exception")

    failed = handle(Down(), Role.OBSERVER, "GET", CATALOG)
    assert failed.status == 503 and failed.headers["Retry-After"] == "2"
    assert_contract(failed, CATALOG)
    fallback = handle(Store(), Role.REVIEWER, "GET", REPORT, "check=true", provider=Broken())
    assert fallback.status == 200 and fallback.body["check"] == "unavailable"
    assert (
        fallback.body["summary"]
        == "Daily steps recorded on 6 of 7 days. The median was 3,900 steps."
    )
    assert_contract(fallback)
    assert "do-not-print" not in str((failed, fallback))
    lines = capsys.readouterr().out.splitlines()
    assert [json.loads(line) for line in lines] == [
        {"requestId": failed.headers["X-Request-Id"], "code": "UNAVAILABLE"},
        {"requestId": fallback.headers["X-Request-Id"], "code": "OK"},
    ]


def test_local_auth_ignores_claimed_role_and_request_id(capsys: pytest.CaptureFixture[str]) -> None:
    store = Store()
    app = LocalApp(store, "review-code", "observe-code")
    statuses = []

    def start(status: str, headers: list[tuple[str, str]], exc_info: Any = None) -> Any:
        statuses.append(status)
        assert dict(headers)["X-Request-Id"] != "user-controlled"

    for value in ["", "Bearer bad", "BaSic test", "Bearer observe-code", "Bearer review-code"]:
        env = {
            "REQUEST_METHOD": "GET",
            "PATH_INFO": REPORT,
            "HTTP_AUTHORIZATION": value,
            "HTTP_X_ROLE": "reviewer",
            "HTTP_X_REQUEST_ID": "user-controlled",
        }
        body = json.loads(b"".join(app(env, start)))
        assert "code" in body or body["id"] == "week"
    assert statuses == ["401 Unauthorized"] * 3 + ["403 Forbidden", "200 OK"]
    assert store.calls == 1
    for line in capsys.readouterr().out.splitlines():
        item = json.loads(line)
        assert set(item) == {"code", "requestId"} and UUID(item["requestId"]).version == 4
        assert item["code"] in {"UNAUTHENTICATED", "FORBIDDEN", "OK"}


def test_public_assets_are_isolated(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(local, "STATIC", tmp_path)
    (tmp_path / "reporting.html").write_text("Example")
    (tmp_path / "assets").mkdir()
    (tmp_path / "assets" / "app-1.js").write_text("app")
    (tmp_path / "private.js").write_text("secret")
    store = Store()
    app = LocalApp(store, "review-code", "observe-code")
    results: list[int] = []

    def start(status: str, headers: list[tuple[str, str]], exc_info: Any = None) -> Any:
        results.append(int(status.split()[0]))
        assert dict(headers)["Cache-Control"] == "no-store"
        assert "frame-ancestors 'none'" in dict(headers)["Content-Security-Policy"]

    for path, expected in [
        ("/", 200),
        ("/assets/app-1.js", 200),
        ("/assets/no.css", 404),
        ("/readyz", 204),
        ("/private.js", 401),
        ("/assets/../private.js", 401),
        ("/assets/app.js.map", 401),
        ("/assets/..\\private.js", 401),
        ("/assets/%2e%2e/private.js", 401),
    ]:
        body = b"".join(app({"REQUEST_METHOD": "GET", "PATH_INFO": path}, start))
        assert results[-1] == expected and b"secret" not in body
    assert store.calls == 0
