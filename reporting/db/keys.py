"""Create throwaway credentials in isolated Compose volumes. Never print them."""

import secrets
from pathlib import Path

for name in (
    "admin/password",
    "reader/password",
    "writer/password",
    "access/observer",
    "access/reviewer",
):
    path = Path("/run") / name
    if not path.exists():
        path.write_text(secrets.token_urlsafe(24), encoding="ascii")
        path.chmod(0o444)
