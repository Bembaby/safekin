"""A provider can select a checked sentence, never supply prose to the caller."""

import asyncio
import json
from enum import StrEnum
from typing import Protocol

from .domain import EFFECTIVE, SOURCE, ZONE, Facts
from .ingestion import unique_fields

MAX_RESPONSE = 1024


class Check(StrEnum):
    OFF = "off"
    VERIFIED = "verified"
    REFUSED = "refused"
    TIMEOUT = "timeout"
    INVALID = "invalid"
    UNAVAILABLE = "unavailable"


class Provider(Protocol):
    async def complete(self, evidence: bytes) -> bytes: ...


class FakeProvider:
    async def complete(self, evidence: bytes) -> bytes:
        facts = json.loads(evidence)
        claim = "median" if facts["medianSteps"] is not None else "insufficient"
        return json.dumps({**facts, "claim": claim}).encode()


def approved_fields(facts: Facts) -> dict[str, object]:
    return {
        "source": SOURCE,
        "effectiveDate": EFFECTIVE.isoformat(),
        "zone": ZONE,
        "start": facts.period.start.isoformat(),
        "end": facts.period.end.isoformat(),
        "expectedDays": len(facts.period.dates()),
        "recordedDays": facts.recorded,
        "medianSteps": facts.median_steps,
    }


async def evaluate(facts: Facts, provider: Provider, timeout: float = 0.25) -> Check:
    fields = approved_fields(facts)
    try:
        async with asyncio.timeout(timeout):
            response = await provider.complete(json.dumps(fields, allow_nan=False).encode())
    except TimeoutError:
        return Check.TIMEOUT
    except Exception:
        return Check.UNAVAILABLE

    if not isinstance(response, bytes) or len(response) > MAX_RESPONSE:
        return Check.INVALID
    try:
        result = json.loads(response.decode("utf-8"), object_pairs_hook=unique_fields)
    except (ValueError, RecursionError):
        return Check.INVALID
    if not isinstance(result, dict):
        return Check.INVALID
    if set(result) == {"refused"} and result["refused"] is True:
        return Check.REFUSED

    fields["claim"] = "insufficient" if facts.median_steps is None else "median"
    # JSON booleans compare equal to 0 and 1 in Python. Match types as well as values.
    if fields != result or any(
        type(result[key]) is not type(value) for key, value in fields.items()
    ):
        return Check.INVALID
    return Check.VERIFIED
