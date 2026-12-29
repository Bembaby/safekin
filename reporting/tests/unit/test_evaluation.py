import asyncio
import json

import pytest

from safekin_reporting.domain import ExportId, Facts, Period, summarize
from safekin_reporting.evaluation import Check, FakeProvider, evaluate
from safekin_reporting.ingestion import fixture, parse_days

WEEK = summarize(Period(), parse_days(fixture(ExportId.WEEK)))
EMPTY = summarize(Period(), parse_days(fixture(ExportId.EMPTY)))
EXPECTED = {
    "source": "synthetic-combined-steps",
    "effectiveDate": "2026-12-08",
    "zone": "America/New_York",
    "start": "2026-12-01",
    "end": "2026-12-07",
    "expectedDays": 7,
    "recordedDays": 6,
    "medianSteps": 3900.0,
}


class Fixed:
    def __init__(self, reply: bytes):
        self.reply = reply

    async def complete(self, evidence: bytes) -> bytes:
        assert json.loads(evidence) == EXPECTED
        return self.reply


@pytest.mark.parametrize(
    ("facts", "expected"),
    [
        (WEEK, "Daily steps recorded on 6 of 7 days. The median was 3,900 steps."),
        (EMPTY, "Daily steps recorded on 0 of 7 days. Too few readings to show a median."),
    ],
)
def test_fake_known_answers(facts: Facts, expected: str) -> None:
    assert asyncio.run(evaluate(facts, FakeProvider())) is Check.VERIFIED
    assert facts.describe() == expected


def test_independent_known_answer_and_input_allowlist() -> None:
    answer = json.dumps({**EXPECTED, "claim": "median"}).encode()
    assert asyncio.run(evaluate(WEEK, Fixed(answer))) is Check.VERIFIED


@pytest.mark.parametrize(
    "change",
    [
        {"claim": "unapproved interpretation"},
        {"extra": "unapproved"},
        {"source": "other"},
        {"effectiveDate": "2026-12-09"},
        {"recordedDays": 7},
        {"medianSteps": 0},
        {"start": "2026-11-30"},
        {"zone": "UTC"},
    ],
)
def test_reject_unfounded_claims_and_provenance(change: dict[str, object]) -> None:
    answer = json.dumps({**EXPECTED, "claim": "median", **change}).encode()
    assert asyncio.run(evaluate(WEEK, Fixed(answer))) is Check.INVALID


@pytest.mark.parametrize(
    ("raw", "outcome"),
    [
        (b'{"refused":true}', Check.REFUSED),
        (b'{"refused":true,"reason":"text"}', Check.INVALID),
        (b'{"refused":true,"refused":true}', Check.INVALID),
        (b"null", Check.INVALID),
        (b"{}", Check.INVALID),
        (b"{", Check.INVALID),
        (b"\xff", Check.INVALID),
        (b" " * 1025, Check.INVALID),
    ],
)
def test_refusal_and_malformed_output(raw: bytes, outcome: Check) -> None:
    assert asyncio.run(evaluate(WEEK, Fixed(raw))) is outcome


def test_zero_is_not_a_boolean() -> None:
    class WrongType:
        async def complete(self, evidence: bytes) -> bytes:
            return json.dumps(
                {**json.loads(evidence), "claim": "insufficient", "recordedDays": False}
            ).encode()

    assert asyncio.run(evaluate(EMPTY, WrongType())) is Check.INVALID


def test_timeout_cancels_before_response() -> None:
    class Slow:
        async def complete(self, evidence: bytes) -> bytes:
            await asyncio.sleep(1)
            return b"{}"

    assert asyncio.run(evaluate(WEEK, Slow(), timeout=0.005)) is Check.TIMEOUT
