"""Separate connections and database privileges for ingest and read-only operations."""

from collections.abc import Callable
from datetime import date
from pathlib import Path

import psycopg

from .domain import EFFECTIVE, SOURCE, ZONE, Day, ExportId, Period, Result, Status

type Connect = Callable[[], psycopg.Connection[tuple[object, ...]]]


def _connect(user: str, secret: str) -> psycopg.Connection[tuple[object, ...]]:
    return psycopg.connect(
        host="db",
        dbname="visit_lab",
        user=user,
        password=Path(secret).read_text().strip(),
        connect_timeout=3,
        options="-c statement_timeout=3000 -c lock_timeout=2000",
    )


def read_connection() -> psycopg.Connection[tuple[object, ...]]:
    return _connect("visit_reader", "/run/reader/password")


def write_connection() -> psycopg.Connection[tuple[object, ...]]:
    return _connect("visit_ingest", "/run/writer/password")


class PostgresWriter:
    def __init__(self, connect: Connect = write_connection):
        self.connect = connect

    def save(self, result: Result) -> bool:
        # A competing insert waits for commit or rollback. No visible half-file or stale claim.
        with self.connect() as connection, connection.cursor() as cursor:
            cursor.execute(
                """
                INSERT INTO reporting.files (export_id, state, source, zone, effective_on)
                VALUES (%s, %s, %s, %s, %s)
                ON CONFLICT (export_id) DO NOTHING
                """,
                (result.export_id.value, result.status.value, SOURCE, ZONE, EFFECTIVE),
            )
            if not cursor.rowcount:
                return False
            cursor.executemany(
                "INSERT INTO reporting.readings (export_id, report_day, steps) VALUES (%s, %s, %s)",
                [
                    (result.export_id.value, d.date, d.steps)
                    for d in result.days
                    if d.steps is not None
                ],
            )
            return True


class PostgresReader:
    def __init__(self, connect: Connect = read_connection):
        self.connect = connect

    def statuses(self) -> dict[ExportId, Status]:
        with self.connect() as connection:
            connection.read_only = True
            rows = connection.execute(
                "SELECT export_id, state FROM reporting.files ORDER BY export_id"
            ).fetchall()
        return {ExportId(str(key)): Status(str(state)) for key, state in rows}

    def read(self, export_id: ExportId, period: Period) -> Result:
        with self.connect() as connection:
            connection.read_only = True
            rows = connection.execute(
                """
                WITH calendar AS (
                    SELECT %(start)s::date + offset_day AS day
                    FROM generate_series(0, %(end)s::date - %(start)s::date) AS offset_day
                )
                SELECT f.state, c.day, r.steps
                FROM reporting.files AS f
                CROSS JOIN calendar AS c
                LEFT JOIN reporting.readings AS r
                    ON r.export_id = f.export_id AND r.report_day = c.day
                WHERE f.export_id = %(id)s AND f.source = %(source)s
                    AND f.zone = %(zone)s AND f.effective_on = %(effective)s
                ORDER BY c.day
                """,
                {
                    "id": export_id.value,
                    "start": period.start,
                    "end": period.end,
                    "source": SOURCE,
                    "zone": ZONE,
                    "effective": EFFECTIVE,
                },
            ).fetchall()
        if not rows:
            return Result(export_id, Status.PENDING)
        status = Status(str(rows[0][0]))
        if status is Status.FAILED:
            return Result(export_id, status)
        days: list[Day] = []
        for _, day, steps in rows:
            if not isinstance(day, date) or (steps is not None and type(steps) is not int):
                raise ValueError("Unexpected record")
            days.append(Day(day, steps))
        return Result(export_id, status, tuple(days))
