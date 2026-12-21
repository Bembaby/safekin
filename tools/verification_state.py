"""Compare local inputs and runnable files with the last successful workstation check.

This unsigned record helps a tester notice a stale build. Release approval is separate.
"""

import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path
from tempfile import NamedTemporaryFile

from verify_repository import ERRORS, ROOT, source_paths

PACKAGES = (
    "android/phone/build/outputs/apk/lab/debug/phone-lab-debug.apk",
    "android/phone/build/outputs/apk/device/debug/phone-device-debug.apk",
    "android/wear/build/outputs/apk/debug/wear-debug.apk",
    "android/test-writer/build/outputs/apk/debug/test-writer-debug.apk",
    "android/publisher/build/outputs/apk/debug/publisher-debug.apk",
    "android/publisher/build/outputs/apk/health/publisher-health.apk",
    "backend/build/libs/safekin-local.jar",
    "backend/trial/build/libs/safekin-family.jar",
)
INSTALL = "backend/publisher/build/install/publisher/lib"
WEB = "web/dist"
REQUIRED = {"publisher-0.1.0.jar", "family-client-0.1.0.jar"}


def fingerprint(paths):
    """Include the relative name so swapping, adding or removing a file changes the result."""
    digest = hashlib.sha256()
    for name, path in sorted(paths.items()):
        if path.is_symlink() or path.resolve(strict=True) != path or not path.is_file():
            raise ValueError("Unexpected file")
        digest.update(name.encode("utf-8") + b"\0")
        with path.open("rb") as stream:
            digest.update(hashlib.file_digest(stream, "sha256").digest())
    return digest.hexdigest()


def sources():
    paths = source_paths()
    if ERRORS or not paths:
        raise ValueError("Check the source inventory")
    return fingerprint(paths)


def artifacts(root):
    files = {name: root / name for name in PACKAGES}
    for folder in (root / INSTALL, root / WEB):
        if not folder.is_dir() or folder.resolve(strict=True) != folder:
            raise ValueError("Missing or redirected build directory")
        pending = [folder]
        while pending:
            for item in pending.pop().iterdir():
                if item.is_symlink() or item.resolve(strict=True) != item:
                    raise ValueError("Redirected output")
                if item.is_dir():
                    pending.append(item)
                elif folder == root / WEB or item.suffix.lower() == ".jar":
                    files[item.relative_to(root).as_posix()] = item
    if not all(f"{INSTALL}/{jar}" in files for jar in REQUIRED):
        raise ValueError("Incomplete sender")
    if not all(f"{WEB}/{entry}.html" in files for entry in ("index", "family")):
        raise ValueError("Incomplete web pages")
    if not any(name.startswith(f"{WEB}/assets/") and name.endswith(".js") for name in files):
        raise ValueError("Missing web assets")
    if any(not path.is_file() or not path.stat().st_size for path in files.values()):
        raise ValueError("Empty or missing output")
    return fingerprint(files)


def save(path, initial, current, built):
    if initial != current:
        raise ValueError("Source files changed during verification")
    document = {
        "version": 1,
        "utc": datetime.now(timezone.utc).strftime("%Y-%m-%d %H:%M:%S"),
        "source": current,
        "build": built,
    }
    with NamedTemporaryFile("w", dir=path.parent, encoding="ascii", delete=False) as stream:
        temporary = Path(stream.name)
        json.dump(document, stream, sort_keys=True)
    try:
        temporary.replace(path)
    finally:
        temporary.unlink(missing_ok=True)
    return document["utc"]


def compare(path, current, built):
    with path.open("rb") as stream:
        raw = stream.read(1025)
    if len(raw) > 1024:
        raise ValueError("Invalid verification record")
    obj = json.loads(raw.decode("ascii"))
    if not isinstance(obj, dict) or set(obj) != {"version", "utc", "source", "build"} or obj["version"] != 1:
        raise ValueError("Unknown verification record")
    for field in ("source", "build"):
        if not isinstance(obj[field], str) or not re.fullmatch("[0-9a-f]{64}", obj[field]):
            raise ValueError("Invalid digest")
    when = datetime.strptime(obj["utc"], "%Y-%m-%d %H:%M:%S").strftime("%Y-%m-%d %H:%M:%S")
    changes = []
    if obj["source"] != current:
        changes.append("checkout")
    if obj["build"] != built:
        changes.append("built files")
    return when, changes


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("start", "finish", "status"))
    parser.add_argument("initial", nargs="?")
    args = parser.parse_args()
    path = Path(os.environ["LOCALAPPDATA"]) / "SafeKin/run/full-check.json"
    if args.action == "start":
        print(sources())
    elif args.action == "finish":
        when = save(path, args.initial, sources(), artifacts(ROOT))
        print(f"[OK] Recorded the complete local check at {when} UTC.")
    elif not path.is_file():
        print("[Info] No full verification has been recorded here yet.")
    else:
        when, changes = compare(path, sources(), artifacts(ROOT))
        if changes:
            print(f"[Changed] The {' and '.join(changes)} changed since {when} UTC.")
            print("Run Verify-All.cmd after closing any active trial to test this version.")
        else:
            print(f"[OK] Checkout and built files match the local check from {when} UTC.")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, TypeError, KeyError, subprocess.SubprocessError):
        sys.exit("No verification match. Check the source, packages and local record, then run Verify-All.cmd.")
