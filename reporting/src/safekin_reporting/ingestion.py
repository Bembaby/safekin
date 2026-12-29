"""Only the exact reviewed bytes may cross the parser and storage boundaries."""

import hashlib
import json
from datetime import date
from importlib.resources import files
from typing import Protocol

from .domain import EFFECTIVE, END, SOURCE, START, ZONE, Day, ExportId, Period, Result, Status
from .telemetry import Code

MAX_BYTES = 4096
DIGESTS = {
    ExportId.WEEK: "9c8376d8497b94a49bdc3235b62e055063d81c68ed851c36b682e3303af98526",
    ExportId.ZERO: "bf827c434297eefce86a82a30e724dc4d9a273af1c86bbd8a758c7eb8004039d",
    ExportId.EMPTY: "22fd89812f7b1c34da55e240dcbc31f474fbc4a509e014b8a3645c73055125ad",
    ExportId.INVALID: "8dacfb677715e5ce340ee4f5a819af9899420c715f0363506138835c5ccfbe82",
}


class UnapprovedFile(ValueError):
    """Do not persist a receipt for bytes outside the reviewed catalog."""


class Writer(Protocol):
    def save(self, result: Result) -> bool:
        """Return true only for a newly committed result."""
        ...


def fixture(export_id: ExportId) -> bytes:
    return files(__package__).joinpath("fixtures", f"{export_id}.json").read_bytes()


def unique_fields(pairs: list[tuple[str, object]]) -> dict[str, object]:
    data = dict(pairs)
    if len(data) != len(pairs):
        raise ValueError("Repeated field")
    return data


def parse_days(raw: bytes) -> tuple[Day, ...]:
    data = json.loads(raw.decode("utf-8"), object_pairs_hook=unique_fields)
    if not isinstance(data, dict):
        raise ValueError("Invalid document")
    rows = data.pop("readings", None)
    if (
        data
        != {
            "schema": 1,
            "synthetic": True,
            "source": SOURCE,
            "effectiveDate": EFFECTIVE.isoformat(),
            "zone": ZONE,
            "start": START.isoformat(),
            "end": END.isoformat(),
        }
        or type(data["schema"]) is not int
        or data["synthetic"] is not True
        or not isinstance(rows, list)
        or len(rows) > 7
    ):
        raise ValueError("Invalid file header")

    totals: dict[date, int] = {}
    for row in rows:
        if not isinstance(row, dict) or set(row) != {"date", "steps"}:
            raise ValueError("Invalid fields")
        value, steps = row["date"], row["steps"]
        if not isinstance(value, str) or type(steps) is not int or not 0 <= steps <= 100_000:
            raise ValueError("Invalid reading")
        day = date.fromisoformat(value)
        if day.isoformat() != value or day in totals or not START <= day <= END:
            raise ValueError("Invalid day")
        totals[day] = steps
    return tuple(Day(day, totals.get(day)) for day in Period().dates())


def validate(export_id: ExportId, raw: bytes) -> Result:
    if len(raw) > MAX_BYTES or hashlib.sha256(raw).hexdigest() != DIGESTS[export_id]:
        raise UnapprovedFile
    try:
        days = parse_days(raw)
    except (ValueError, RecursionError):
        return Result(export_id, Status.FAILED)
    return Result(export_id, Status.READY, days)


def ingest(writer: Writer, export_id: ExportId, raw: bytes) -> Code:
    result = validate(export_id, raw)
    if not writer.save(result):
        return Code.REPLAY
    return Code.INGESTED if result.status is Status.READY else Code.INVALID_FILE
