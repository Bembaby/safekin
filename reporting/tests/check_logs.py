"""Check container output without echoing an offending line into the CI log."""

import json
import sys
from collections import Counter
from uuid import UUID

from safekin_reporting.telemetry import Code


def verify(mode: str) -> bool:
    counts: Counter[Code] = Counter()
    seen: set[UUID] = set()
    for line in sys.stdin:
        event = json.loads(line)
        request_id = UUID(event["requestId"])
        code = Code(event["code"])
        expected = json.dumps({"requestId": str(request_id), "code": code})
        if line.rstrip("\r\n") != expected or request_id.version != 4 or request_id in seen:
            return False
        seen.add(request_id)
        counts[code] += 1
    if mode == "replay":
        return counts == Counter({Code.REPLAY: 4})
    if mode == "demo":
        return (
            all(
                counts[code]
                for code in (Code.UNAUTHENTICATED, Code.FORBIDDEN, Code.OK, Code.INVALID_FILE)
            )
            and counts[Code.INGESTED] == 3
        )
    return False


if __name__ == "__main__":
    try:
        valid = verify(sys.argv[1])
    except (AttributeError, IndexError, KeyError, RecursionError, TypeError, ValueError):
        valid = False
    if not valid:
        sys.exit("Missing or unexpected reporting log entries. Raw output withheld.")
    print("Verified request IDs and fixed application codes.")
