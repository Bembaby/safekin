REVOKE ALL ON DATABASE visit_lab FROM PUBLIC;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT CONNECT ON DATABASE visit_lab TO visit_reader, visit_ingest;
ALTER ROLE visit_reader SET default_transaction_read_only = on;
CREATE SCHEMA reporting;
GRANT USAGE ON SCHEMA reporting TO visit_reader, visit_ingest;

CREATE TABLE reporting.files (
    export_id text PRIMARY KEY CHECK (export_id IN ('week', 'zero', 'empty', 'invalid')),
    state text NOT NULL CHECK (state IN ('ready', 'failed')),
    source text NOT NULL CHECK (source = 'synthetic-combined-steps'),
    zone text NOT NULL CHECK (zone = 'America/New_York'),
    effective_on date NOT NULL CHECK (effective_on = DATE '2026-12-08'),
    CHECK ((export_id = 'invalid') = (state = 'failed'))
);

CREATE TABLE reporting.readings (
    export_id text REFERENCES reporting.files CHECK (export_id IN ('week', 'zero')),
    report_day date CHECK (report_day BETWEEN DATE '2026-12-01' AND DATE '2026-12-07'),
    steps integer NOT NULL CHECK (steps BETWEEN 0 AND 100000),
    PRIMARY KEY (export_id, report_day)
);

GRANT INSERT ON reporting.files, reporting.readings TO visit_ingest;
GRANT SELECT (export_id) ON reporting.files TO visit_ingest;
GRANT SELECT ON reporting.files, reporting.readings TO visit_reader;
