"""Local loopback transport. Credentials are scoped to this disposable Compose project."""

import hmac
import json
import re
from collections.abc import Iterable
from http import HTTPStatus
from pathlib import Path
from wsgiref.types import StartResponse, WSGIEnvironment

from .api import Reader, Role, handle

HEADERS = [
    ("Cache-Control", "no-store"),
    (
        "Content-Security-Policy",
        "default-src 'self'; frame-ancestors 'none'; "
        "object-src 'none'; base-uri 'none'; form-action 'none'",
    ),
    ("X-Content-Type-Options", "nosniff"),
    ("Referrer-Policy", "no-referrer"),
]


def access_code(role: Role) -> str:
    value = Path(f"/run/access/{role}").read_text("ascii").strip()
    if not re.fullmatch(r"[A-Za-z0-9_-]{32}", value):
        raise ValueError("Invalid lab setup")
    return value


class LocalApp:
    def __init__(self, reader: Reader, reviewer: str, observer: str):
        if not reviewer or not observer or reviewer == observer:
            raise ValueError("Distinct local credentials required")
        self.reader = reader
        self.codes = {Role.REVIEWER: reviewer, Role.OBSERVER: observer}

    def authenticate(self, header: str) -> Role | None:
        if not header.isascii():
            return None
        for role, code in self.codes.items():
            if hmac.compare_digest(header, f"Bearer {code}"):
                return role
        return None

    def __call__(self, env: WSGIEnvironment, start: StartResponse) -> Iterable[bytes]:
        method = env["REQUEST_METHOD"]
        path = env["PATH_INFO"]
        if method == "GET" and path == "/readyz":
            start("204 No Content", HEADERS.copy())
            return []
        result = handle(
            self.reader,
            self.authenticate(env.get("HTTP_AUTHORIZATION", "")),
            method,
            path,
            env.get("QUERY_STRING", ""),
            has_body=env.get("CONTENT_LENGTH", "") not in {"", "0"},
        )
        headers = dict(HEADERS) | result.headers
        start(f"{result.status} {HTTPStatus(result.status).phrase}", list(headers.items()))
        return [json.dumps(result.body, allow_nan=False).encode()]
