"""Portable checks for a proposed checkout, including new files outside the Git index."""

import argparse
import csv
import hashlib
import json
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parents[1]
WRAPPER_HASH = "621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8"
DIST_HASH = "b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b"
BINARY = {".jar", ".ttf", ".metrics"}
# Only the two reviewed browser captures of the bundled fictional examples belong here.
VISIT_SCREENS = {
    "docs/verification/visit-week.png": "555352f6e8086461475320ba9e3cd029dcf432aa37ed5853855edf4999ce747a",
    "docs/verification/visit-zero.png": "d431a3ab686453cc609ff7d9397e20a9c80855b40fe65a6f9ca08d21bf700377",
}
ERRORS: list[str] = []
EVIDENCE = "docs/research/evidence.csv"
PRIVATE_FILE = re.compile(
    r"\.(?:csv|tsv|pdf|zip|dump|healthdata|(?:sqlite3?|db)(?:-[^/]*)?)\Z",
    re.IGNORECASE,
)

# One human author per commit. Coding tools add these lines unless told otherwise.
CREDIT = re.compile(
    r"^\W*(?:co-?authored-by\s*:"
    r"|(?:generated|assisted|written|made)[ -](?:with|by)\b.*"
    r"\b(?:claude|anthropic|copilot|codex|chatgpt|openai|cursor|gemini|devin|aider|windsurf|jules)\b)",
    re.IGNORECASE | re.MULTILINE,
)


def check(condition, message):
    if not condition:
        ERRORS.append(message)


def source_paths():
    output = subprocess.check_output(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"], cwd=ROOT
    )
    paths = {}
    for name in output.decode("utf-8").split("\0"):
        if not name:
            continue
        if name != EVIDENCE and PRIVATE_FILE.search(name):
            # A forced add bypasses .gitignore. Omit both the path and its contents.
            ERRORS.append("Remove report, archive or database files from the source inventory.")
            continue
        path = ROOT / name
        if path.is_symlink() or not path.resolve().is_relative_to(ROOT):
            ERRORS.append(f"Review link before including {name}")
        elif not path.is_file():
            ERRORS.append(f"Missing indexed file {name}")
        else:
            paths[name] = path
    return paths


def check_markdown(paths, name, text):
    for link in re.findall(r"\]\(([^)\n]+)\)", text):
        url = urlsplit(link.strip("<>"))
        if url.scheme in ("https", "http", "mailto"):
            continue
        if url.scheme or url.netloc or url.path.startswith("/"):
            ERRORS.append(f"Non-portable reference in {name}")
            continue
        target = paths[name]
        if url.path:
            target = (target.parent / unquote(url.path)).resolve()
        if not target.is_relative_to(ROOT):
            ERRORS.append(f"Reference outside repository in {name}")
            continue
        dest = target.relative_to(ROOT).as_posix()
        if dest not in paths and not any(p.startswith(dest + "/") for p in paths):
            ERRORS.append(f"Missing document target in {name}: {link}")
        elif url.fragment and dest.endswith(".md"):
            headings = re.findall(r"^#+ (.+)$", target.read_text("utf-8"), re.M)
            anchors = {re.sub(r"[^\w -]", "", h.lower()).replace(" ", "-") for h in headings}
            check(unquote(url.fragment) in anchors, f"Missing heading in {name}: {link}")


def check_wrapper(module):
    folder = ROOT / module / "gradle/wrapper"
    jar = (folder / "gradle-wrapper.jar").read_bytes()
    check(hashlib.sha256(jar).hexdigest() == WRAPPER_HASH, f"Unexpected {module} wrapper")
    fields = (folder / "gradle-wrapper.properties").read_text("ascii").splitlines()
    for key, expected in {
        "distributionSha256Sum": DIST_HASH,
        "distributionUrl": r"https\://services.gradle.org/distributions/gradle-9.9.4-bin.zip",
        "validateDistributionUrl": "true",
    }.items():
        matches = [f for f in fields if f.startswith(key + "=")]
        check(matches == [f"{key}={expected}"], f"Unexpected {key} in {module}")


def check_files(paths):
    for name, path in paths.items():
        if path.suffix.lower() == ".png":
            check(VISIT_SCREENS.get(name) == hashlib.sha256(path.read_bytes()).hexdigest(),
                  "Review the fictional examples before accepting a screenshot.")
            continue
        if path.suffix in BINARY:
            continue
        text = path.read_text("utf-8")
        check(chr(0x2014) not in text, f"Disallowed punctuation in {name}")
        check(all(line == line.rstrip() for line in text.splitlines()), f"Trailing space in {name}")
        if path.suffix == ".md":
            check_markdown(paths, name, text)
        elif path.suffix == ".xml":
            ET.fromstring(text)
        elif path.suffix == ".json":
            data = json.loads(text)
            if name.endswith(".openapi.json"):
                check(data["openapi"].startswith("3.1."), f"Unexpected OpenAPI version in {name}")
                check(data["info"]["version"] == "1.0.0", f"Review contract version in {name}")
                check(bool(data["paths"]), f"Missing paths in {name}")
        elif path.suffix in (".ps1", ".cmd"):
            check(text.isascii(), f"Use Windows PowerShell compatible text in {name}")
    decisions = paths["docs/architecture/README.md"].read_text("utf-8")
    decisions = decisions.split("## Architecture decisions", 1)[1].split("\n## ", 1)[0]
    sequence = [int(n) for n in re.findall(r"^\| (\d+)\.", decisions, re.M)]
    check(len(sequence) >= 139 and sequence == list(range(1, len(sequence) + 1)),
          "Architecture decision numbers are missing or duplicated")
    with paths[EVIDENCE].open(encoding="utf-8", newline="") as source:
        rows = list(csv.DictReader(source))
    keys = [row["id"] for row in rows]
    check(len(keys) == len(set(keys)) and len(keys) > 0, "Missing or duplicate evidence IDs")
    check(all(row["finding"] and row["verdict"] for row in rows), "Incomplete evidence entries")
    for module in ("backend", "android"):
        check_wrapper(module)
    print(f"Checked {len(paths)} source files, {len(sequence)} decisions and {len(rows)} evidence entries.")


def check_commit_credit():
    # The current branch only. Local checkpoint refs are not part of a contribution.
    log = subprocess.check_output(["git", "log", "-z", "--format=%h%n%B", "HEAD"], cwd=ROOT)
    for entry in log.decode("utf-8", "replace").split("\0"):
        commit, _, message = entry.partition("\n")
        check(not CREDIT.search(message), f"Remove the co-author or tool credit from commit {commit}")


def check_secrets(scanner, paths):
    # Scan Git history and the exact non-ignored text set. Exclude private local runtime state.
    # T3 Code keeps unpushed working tree checkpoints under refs/t3. The second scan covers the
    # current files. Otherwise these are the scanner's default history options.
    binary = str(Path(scanner).resolve()) if Path(scanner).is_file() else scanner
    args = ["--redact=100", "--no-banner", "--no-color"]
    history = "--log-opts=--full-history --diff-filter=tuxdb --exclude=refs/t3/* --all"
    subprocess.run([binary, "git", history, *args], cwd=ROOT, check=True)
    source = b"\n".join(path.read_bytes() for path in paths.values()
                        if path.suffix.lower() not in BINARY | {".png"})
    subprocess.run([binary, "stdin", *args], input=source, cwd=ROOT, check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--gitleaks", metavar="EXECUTABLE", help="also scan history and checkout")
    args = parser.parse_args()
    paths = source_paths()
    if ERRORS:
        for error in ERRORS:
            print(error, file=sys.stderr)
        sys.exit(1)
    check_files(paths)
    check_commit_credit()
    if args.gitleaks:
        check_secrets(args.gitleaks, paths)
    for error in ERRORS:
        print(error, file=sys.stderr)
    if ERRORS:
        sys.exit(1)


if __name__ == "__main__":
    main()
