"""Never accept raw application, exception, event or request fields as log strings."""

import json
from enum import StrEnum
from uuid import UUID


class Code(StrEnum):
    OK = "OK"
    INVALID_REQUEST = "INVALID_REQUEST"
    UNAUTHENTICATED = "UNAUTHENTICATED"
    FORBIDDEN = "FORBIDDEN"
    NOT_FOUND = "NOT_FOUND"
    NOT_READY = "NOT_READY"
    INVALID_FILE = "INVALID_FILE"
    UNAVAILABLE = "UNAVAILABLE"
    INGESTED = "INGESTED"
    REPLAY = "REPLAY"
    REJECTED = "REJECTED"
    INGEST_FAILED = "INGEST_FAILED"


def log(request_id: UUID, code: Code) -> None:
    if not isinstance(request_id, UUID) or not isinstance(code, Code):
        raise TypeError("Invalid log fields")
    print(json.dumps({"requestId": str(request_id), "code": code}), flush=True)
