"""Transport-independent GET handlers shared by the local app and Lambda."""

import asyncio
import re
from dataclasses import dataclass
from datetime import date
from enum import StrEnum
from http import HTTPStatus
from typing import Protocol
from urllib.parse import parse_qsl
from uuid import UUID, uuid4

from .domain import EFFECTIVE, END, SOURCE, START, ZONE, ExportId, Period, Result, Status, summarize
from .evaluation import Check, FakeProvider, Provider, evaluate
from .ingestion import fixture, validate
from .telemetry import Code, log

DEFAULT_PROVIDER = FakeProvider()


class Role(StrEnum):
    OBSERVER = "observer"
    REVIEWER = "reviewer"


class Reader(Protocol):
    def statuses(self) -> dict[ExportId, Status]: ...

    def read(self, export_id: ExportId, period: Period) -> Result: ...


@dataclass(frozen=True)
class Response:
    status: int
    headers: dict[str, str]
    body: dict[str, object]


def _reply(
    request_id: UUID, status: int, code: Code, data: dict[str, object] | None = None
) -> Response:
    log(request_id, code)
    headers = {
        "Content-Type": "application/json" if data is not None else "application/problem+json",
        "Cache-Control": "no-store",
        "X-Request-Id": str(request_id),
    }
    if status == 401:
        headers["WWW-Authenticate"] = "Bearer"
    if status == 503:
        headers["Retry-After"] = "2"
    if data is None:
        data = {
            "type": "about:blank",
            "title": HTTPStatus(status).phrase,
            "status": status,
            "code": code,
            "requestId": str(request_id),
        }
    return Response(status, headers, data)


def _parameters(query: str) -> tuple[Period, bool]:
    if len(query) > 128:
        raise ValueError
    pairs = parse_qsl(query, keep_blank_values=True, strict_parsing=True, max_num_fields=3)
    params = dict(pairs)
    if set(params) - {"start", "end", "check"} or len(params) != len(pairs):
        raise ValueError
    check = params.get("check", "false")
    if check not in {"true", "false"}:
        raise ValueError
    first = params.get("start", START.isoformat())
    last = params.get("end", END.isoformat())
    period = Period(date.fromisoformat(first), date.fromisoformat(last))
    if first != period.start.isoformat() or last != period.end.isoformat():
        raise ValueError
    return period, check == "true"


def _catalog(reader: Reader) -> dict[str, object]:
    states = reader.statuses()
    return {
        "exports": [
            {
                "id": key,
                "status": states.get(key, Status.PENDING),
                "code": Code.INVALID_FILE if states.get(key) is Status.FAILED else None,
            }
            for key in ExportId
        ]
    }


def _report(result: Result, period: Period, check: bool, provider: Provider) -> dict[str, object]:
    facts = summarize(period, result.days)
    evaluation = asyncio.run(evaluate(facts, provider)) if check else Check.OFF
    return {
        "id": result.export_id,
        "source": SOURCE,
        "effectiveDate": EFFECTIVE.isoformat(),
        "zone": ZONE,
        "start": period.start.isoformat(),
        "end": period.end.isoformat(),
        "days": [{"date": day.date.isoformat(), "steps": day.steps} for day in result.days],
        "recordedDays": facts.recorded,
        "missingDates": [day.isoformat() for day in facts.missing],
        "medianSteps": facts.median_steps,
        "summary": facts.describe(),
        "check": evaluation,
    }


def handle(
    reader: Reader,
    role: Role | None,
    method: str,
    path: str,
    query: str = "",
    *,
    has_body: bool = False,
    provider: Provider = DEFAULT_PROVIDER,
) -> Response:
    request_id = uuid4()
    if role is None:
        return _reply(request_id, 401, Code.UNAUTHENTICATED)
    if role is not Role.REVIEWER and role is not Role.OBSERVER:
        return _reply(request_id, 403, Code.FORBIDDEN)
    if method != "GET":
        return _reply(request_id, 404, Code.NOT_FOUND)
    if has_body:
        return _reply(request_id, 400, Code.INVALID_REQUEST)
    if path == "/v1/exports":
        if query:
            return _reply(request_id, 400, Code.INVALID_REQUEST)
        try:
            return _reply(request_id, 200, Code.OK, _catalog(reader))
        except Exception:
            return _reply(request_id, 503, Code.UNAVAILABLE)

    match = re.fullmatch(r"/v1/exports/([^/]+)/report", path)
    if not match:
        return _reply(request_id, 404, Code.NOT_FOUND)
    if role is not Role.REVIEWER:
        return _reply(request_id, 403, Code.FORBIDDEN)
    try:
        export_id = ExportId(match[1])
    except ValueError:
        return _reply(request_id, 404, Code.NOT_FOUND)
    try:
        period, check = _parameters(query)
    except ValueError:
        return _reply(request_id, 400, Code.INVALID_REQUEST)

    try:
        result = reader.read(export_id, period)
        if result.status is Status.PENDING:
            return _reply(request_id, 409, Code.NOT_READY)
        # Do not release records that disagree with the reviewed file, even after storage.
        if result != validate(export_id, fixture(export_id)).window(period):
            return _reply(request_id, 503, Code.UNAVAILABLE)
        if result.status is Status.FAILED:
            return _reply(request_id, 409, Code.INVALID_FILE)
        return _reply(request_id, 200, Code.OK, _report(result, period, check, provider))
    except Exception:
        return _reply(request_id, 503, Code.UNAVAILABLE)
