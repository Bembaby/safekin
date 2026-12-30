"""Run in a fresh Compose project after Flyway. No external connection string is accepted."""

from concurrent.futures import ThreadPoolExecutor
from datetime import date
from threading import Barrier

import psycopg
import pytest

from safekin_reporting.api import Role, handle
from safekin_reporting.domain import START, Day, ExportId, Period, Result, Status
from safekin_reporting.ingestion import fixture, ingest
from safekin_reporting.postgres import (
    PostgresReader,
    PostgresWriter,
    read_connection,
    write_connection,
)
from safekin_reporting.telemetry import Code


def test_rollback_racing_workers_and_retries() -> None:
    reader, writer = PostgresReader(), PostgresWriter()
    assert reader.statuses() == {}, "Use a fresh disposable test project."
    pending = handle(reader, Role.REVIEWER, "GET", "/v1/exports/week/report")
    assert pending.status == 409 and pending.body["code"] == "NOT_READY"

    # Fail on the second insert after the receipt and first reading have been written.
    malformed = Result(ExportId.WEEK, Status.READY, (Day(START, 100), Day(START, 200)))
    with pytest.raises(psycopg.errors.UniqueViolation):
        writer.save(malformed)
    assert reader.statuses() == {}
    with read_connection() as connection:
        assert connection.execute("SELECT 1 FROM reporting.readings").fetchall() == []

    gate = Barrier(4, timeout=10)

    def deliver(_: int) -> Code:
        gate.wait()
        return ingest(writer, ExportId.WEEK, fixture(ExportId.WEEK))

    with ThreadPoolExecutor(max_workers=4) as pool:
        assert sorted(pool.map(deliver, range(4))) == [Code.INGESTED, *([Code.REPLAY] * 3)]
    assert ingest(writer, ExportId.WEEK, fixture(ExportId.WEEK)) is Code.REPLAY
    for key in (ExportId.ZERO, ExportId.EMPTY, ExportId.INVALID):
        outcome = Code.INVALID_FILE if key is ExportId.INVALID else Code.INGESTED
        assert ingest(writer, key, fixture(key)) is outcome
        assert ingest(writer, key, fixture(key)) is Code.REPLAY

    assert reader.statuses() == {
        ExportId.WEEK: Status.READY,
        ExportId.ZERO: Status.READY,
        ExportId.EMPTY: Status.READY,
        ExportId.INVALID: Status.FAILED,
    }
    with read_connection() as connection:
        counts = connection.execute(
            "SELECT export_id, count(*) FROM reporting.readings "
            "GROUP BY export_id ORDER BY export_id"
        ).fetchall()
    assert counts == [("week", 6), ("zero", 7)]

    # Filtering occurs in SQL. The two files only differ on December 4.
    window = Period(date(2026, 12, 3), date(2026, 12, 5))
    for key, expected in ((ExportId.WEEK, None), (ExportId.ZERO, 0)):
        assert reader.read(key, window).days == (
            Day(date(2026, 12, 3), 4000),
            Day(date(2026, 12, 4), expected),
            Day(date(2026, 12, 5), 5100),
        )
    assert reader.read(ExportId.EMPTY, Period()).days == tuple(
        Day(date(2026, 12, d), None) for d in range(1, 8)
    )
    assert reader.read(ExportId.INVALID, Period()).days == ()
    for name, value in (("week", 3900), ("zero", 3800), ("empty", None)):
        result = handle(reader, Role.REVIEWER, "GET", f"/v1/exports/{name}/report", "check=true")
        assert result.status == 200 and result.body["check"] == "verified"
        assert result.body["medianSteps"] == value


def test_denied_requests_never_open_a_connection() -> None:
    calls = 0

    def connect() -> psycopg.Connection[tuple[object, ...]]:
        nonlocal calls
        calls += 1
        return read_connection()

    reader = PostgresReader(connect)
    assert handle(reader, None, "GET", "/v1/exports").status == 401
    assert handle(reader, Role.OBSERVER, "GET", "/v1/exports/week/report").status == 403
    assert calls == 0
    assert handle(reader, Role.OBSERVER, "GET", "/v1/exports").status == 200
    assert calls == 1


def test_reader_cannot_write_even_in_a_read_write_transaction() -> None:
    with read_connection() as connection:
        assert connection.execute("SHOW transaction_read_only").fetchone() == ("on",)
        assert connection.execute("SELECT current_user").fetchone() == ("visit_reader",)
    with read_connection() as connection:
        connection.read_only = False
        with pytest.raises(psycopg.errors.InsufficientPrivilege):
            connection.execute("DELETE FROM reporting.files WHERE false")
    with read_connection() as connection:
        connection.read_only = False
        with pytest.raises(psycopg.errors.InsufficientPrivilege):
            connection.execute("INSERT INTO reporting.readings DEFAULT VALUES")


def test_ingestion_cannot_read_or_revise_observations() -> None:
    with write_connection() as connection:
        assert connection.execute("SELECT current_user").fetchone() == ("visit_ingest",)
        with pytest.raises(psycopg.errors.InsufficientPrivilege):
            connection.execute("SELECT steps FROM reporting.readings")
    with write_connection() as connection, pytest.raises(psycopg.errors.InsufficientPrivilege):
        connection.execute("UPDATE reporting.readings SET steps = 0 WHERE false")
