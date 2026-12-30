"""Package only the cloud adapters, shared domain, approved fixtures and locked AWS SDK."""

import subprocess
import sys
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parent
OUTPUT = ROOT / "build" / "lambda.zip"
MODULES = ("__init__", "api", "aws", "domain", "evaluation", "ingestion", "telemetry")
FIXTURES = ("week", "zero", "empty", "invalid")


def add(archive: ZipFile, source: Path, root: Path) -> None:
    info = ZipInfo(source.relative_to(root).as_posix(), date_time=(2026, 12, 1, 0, 0, 0))
    info.create_system = 3
    info.external_attr = 0o100644 << 16
    archive.writestr(info, source.read_bytes(), compress_type=ZIP_DEFLATED)


def build() -> None:
    OUTPUT.parent.mkdir(exist_ok=True)
    with TemporaryDirectory() as temp:
        requirements = Path(temp) / "requirements.txt"
        packages = Path(temp) / "packages"
        subprocess.run(
            [
                "uv",
                "export",
                "--locked",
                "--only-group",
                "aws",
                "--no-emit-project",
                "--output-file",
                str(requirements),
                "--quiet",
            ],
            cwd=ROOT,
            check=True,
            stdout=subprocess.DEVNULL,
        )
        subprocess.run(
            [
                "uv",
                "pip",
                "install",
                "--require-hashes",
                "--no-deps",
                "--link-mode=copy",
                "--only-binary",
                ":all:",
                "--target",
                str(packages),
                "--python-platform",
                "x86_64-manylinux2014",
                "--python-version",
                "3.13",
                "-r",
                str(requirements),
            ],
            cwd=ROOT,
            check=True,
        )
        src = ROOT / "src"
        package = src / "safekin_reporting"
        with ZipFile(OUTPUT, "w") as archive:
            for file in sorted(packages.rglob("*")):
                if file.relative_to(packages).parts[0] in {".lock", "bin", "Scripts"}:
                    continue
                # Installer manifests include checksums for excluded CLI scripts whose
                # shebang depends on the local Python path. Keep metadata and licenses.
                if file.name == "RECORD" and file.parent.name.endswith(".dist-info"):
                    continue
                if file.is_file() and "__pycache__" not in file.parts and file.suffix != ".pyc":
                    add(archive, file, packages)
            for module in MODULES:
                add(archive, package / f"{module}.py", src)
            for name in FIXTURES:
                add(archive, package / "fixtures" / f"{name}.json", src)
        extracted = Path(temp) / "unpacked"
        with ZipFile(OUTPUT) as archive:
            archive.extractall(extracted)
        # No virtual environment or repository imports can mask an incomplete ZIP.
        subprocess.run(
            [
                sys.executable,
                "-ES",
                "-c",
                """
from safekin_reporting.aws import on_request, on_upload
from safekin_reporting.ingestion import ExportId, fixture, validate
for key in ExportId:
    validate(key, fixture(key))
""",
            ],
            cwd=extracted,
            check=True,
        )
    print(f"Built {OUTPUT.name} ({OUTPUT.stat().st_size:,} bytes)")


if __name__ == "__main__":
    build()
