"""Process boundaries for the disposable local deployment."""

import logging
import sys
from uuid import uuid4

from waitress import serve

from .api import Role
from .domain import ExportId
from .ingestion import fixture, ingest
from .local import LocalApp, access_code
from .postgres import PostgresReader, PostgresWriter
from .telemetry import Code, log


def main() -> int:
    # Framework exceptions and access logs can include request data. Emit fixed codes only.
    logging.disable(logging.CRITICAL)
    match sys.argv[1:]:
        case ["ingest"]:
            writer = PostgresWriter()
            for key in ExportId:
                reference = uuid4()
                try:
                    outcome = ingest(writer, key, fixture(key))
                except Exception:
                    log(reference, Code.INGEST_FAILED)
                    return 1
                log(reference, outcome)
        case ["serve"]:
            app = LocalApp(PostgresReader(), access_code(Role.REVIEWER), access_code(Role.OBSERVER))
            serve(
                app,
                host="0.0.0.0",
                port=8080,
                max_request_body_size=4096,
                max_request_header_size=8192,
                expose_tracebacks=False,
                ident="",
            )
        case ["code"] if sys.stdout.isatty():
            # Explicit local operator action, never part of service startup or CI output.
            print(access_code(Role.REVIEWER))
        case _:
            return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
