import json
from datetime import date
from pathlib import Path

import pytest

from safekin_reporting.domain import ExportId, Period, Result, Status, summarize
from safekin_reporting.ingestion import (
    MAX_BYTES,
    UnapprovedFile,
    fixture,
    ingest,
    parse_days,
    validate,
)

REFERENCE = Path(__file__).resolve().parents[3] / "contracts/fixtures/visit.json"


def test_original_week_matches_the_phone_and_walkthrough() -> None:
    sample = json.loads(REFERENCE.read_bytes())
    result = validate(ExportId.WEEK, fixture(ExportId.WEEK))
    assert result.status is Status.READY
    assert [d.steps for d in result.days] == sample["steps"][-7:]
    facts = summarize(Period(), result.days)
    assert facts.recorded == sample["expected"]["recentCount"] == 6
    assert facts.median_steps == sample["expected"]["recent"] == 3900
    assert facts.missing == (date(2026, 12, 4),)


def test_zero_is_an_observation() -> None:
    result = validate(ExportId.ZERO, fixture(ExportId.ZERO))
    assert [d.steps for d in result.days] == [4100, 3600, 4000, 0, 5100, 3200, 3800]
    facts = summarize(Period(), result.days)
    assert facts.recorded == 7
    assert facts.median_steps == 3800
    assert not facts.missing


def test_empty_file_and_failed_file_are_distinct() -> None:
    empty = validate(ExportId.EMPTY, fixture(ExportId.EMPTY))
    assert empty.status is Status.READY
    facts = summarize(Period(), empty.days)
    assert facts.recorded == 0 and facts.missing == Period().dates()
    assert facts.median_steps is None
    assert validate(ExportId.INVALID, fixture(ExportId.INVALID)) == Result(
        ExportId.INVALID, Status.FAILED
    )


def test_unordered_input_and_calendar_integrity() -> None:
    data = json.loads(fixture(ExportId.WEEK))
    data["readings"].reverse()
    ordered = parse_days(json.dumps(data).encode())
    assert ordered == parse_days(fixture(ExportId.WEEK))
    with pytest.raises(ValueError):
        summarize(Period(), ordered[:-1])


@pytest.mark.parametrize(
    "change",
    [
        {"schema": True},
        {"synthetic": 1},
        {"zone": "UTC"},
        {"source": "unknown"},
        {"effectiveDate": "2026-12-09"},
        {"extra": 1},
        {"readings": None},
        {"readings": [{"date": "20261201", "steps": 0}]},
        {"readings": [{"date": "2026-12-08", "steps": 1}]},
        {"readings": [{"date": "2026-11-30", "steps": 5}]},
        {"readings": [{"date": "2026-12-01", "steps": 1, "unknown": True}]},
        {"readings": [{"date": "2026-12-01", "steps": val} for val in range(8)]},
    ],
)
def test_file_schema_rejects_unsupported_fields_and_dates(change: dict[str, object]) -> None:
    sample = json.loads(fixture(ExportId.WEEK))
    with pytest.raises(ValueError):
        parse_days(json.dumps({**sample, **change}).encode())


@pytest.mark.parametrize("value", [False, None, -1, 100001, 1.5, "100"])
def test_invalid_value(value: object) -> None:
    data = json.loads(fixture(ExportId.WEEK))
    data["readings"][0]["steps"] = value
    with pytest.raises(ValueError):
        parse_days(json.dumps(data).encode())


@pytest.mark.parametrize("bad", [b"[]", b"{", b'{"x":0,"x":1}', b"\xff", fixture(ExportId.INVALID)])
def test_invalid_structure(bad: bytes) -> None:
    with pytest.raises(ValueError):
        parse_days(bad)


@pytest.mark.parametrize(
    "raw",
    [
        b"",
        b"0" * (MAX_BYTES + 1),
        fixture(ExportId.ZERO),
        fixture(ExportId.WEEK) + b" ",
        fixture(ExportId.WEEK).replace(b"4100", b"4101"),
    ],
)
def test_unapproved_bytes_do_not_get_a_receipt(raw: bytes) -> None:
    class UnexpectedWrite:
        def save(self, result: Result) -> bool:
            pytest.fail("Unexpected write")

    with pytest.raises(UnapprovedFile):
        ingest(UnexpectedWrite(), ExportId.WEEK, raw)
