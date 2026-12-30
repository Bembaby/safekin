# Check a fictional visit week

A missing day and a reported zero tell different stories about the file. Choose December 1 through 7, 2026 in New York. The original has six daily totals and a median of 3,900 steps. A second example reports zero on December 4. All seven days now count and the median is 3,800. Neither file says why the values differ.

## Run locally

Use Docker Compose with Linux containers on a trusted development machine. From this directory run `docker compose up --build --wait api`. Use `docker compose exec api python -m safekin_reporting code` in a private interactive terminal to see the temporary reviewer code. Paste it into [the local report](http://127.0.0.1:18770). Keep it out of shell history, screenshots and logs. No account or cloud credentials are needed.

[OpenAPI 3.1](../contracts/reporting.openapi.json) describes both GET operations on `http://127.0.0.1:18770`. Send the local code in the Authorization header with the Bearer scheme. No upload or write route exists. Use `docker compose run --rm --no-deps ingest` to replay all four files. Remove this lab's database and codes with `docker compose down -v`.

| Request | Expected outcome |
| --- | --- |
| `GET /v1/exports` | Three ready files and one failed file with `INVALID_FILE`. A file without a committed receipt is pending. |
| `GET /v1/exports/week/report?start=2026-12-04&end=2026-12-04` | One day, null steps, no median. Both bounds are inclusive. |
| `GET /v1/exports/zero/report?check=true` | Seven recorded days. The local fake returns the approved facts. |
| `GET /v1/exports/empty/report` | All seven dates are missing. The summary withholds the median. |
| `GET /v1/exports/invalid/report` | HTTP 409. A duplicate day invalidates the whole file. |

The summary uses the [existing weekly example](../contracts/fixtures/visit.json) and [coverage rule](../docs/architecture/health-data.md#historical-comparisons). Rule 1.0 requires at least two totals and 70% of the selected days for a median. The effective date is when this fictional snapshot applies. It does not describe ingestion time, sensor wear or an observed device.

## Compare one day

In the report, choose **Change dates** and set both dates to December 4. The service returns HTTP 200 in both cases. These two responses came from the Compose API.

`GET /v1/exports/week/report?start=2026-12-04&end=2026-12-04`

```json
{
  "id": "week", "source": "synthetic-combined-steps",
  "effectiveDate": "2026-12-08", "zone": "America/New_York",
  "start": "2026-12-04", "end": "2026-12-04",
  "days": [{"date": "2026-12-04", "steps": null}],
  "recordedDays": 0, "missingDates": ["2026-12-04"], "medianSteps": null,
  "summary": "No daily total was recorded. Too few readings to show a median.",
  "check": "off"
}
```

`GET /v1/exports/zero/report?start=2026-12-04&end=2026-12-04&check=true`

```json
{
  "id": "zero", "source": "synthetic-combined-steps",
  "effectiveDate": "2026-12-08", "zone": "America/New_York",
  "start": "2026-12-04", "end": "2026-12-04",
  "days": [{"date": "2026-12-04", "steps": 0}],
  "recordedDays": 1, "missingDates": [], "medianSteps": null,
  "summary": "One daily total was recorded. Too few readings to show a median.",
  "check": "verified"
}
```

The second file supplies a total, but one day still cannot establish a median under this rule. A verified check means the fake provider returned the approved facts. It says nothing about the person or the accuracy of a device.

<details>
<summary>View the seven-day zero example on a narrow screen</summary>

![The dark mobile layout shows Friday at zero, seven recorded days, a median of 3,800 steps and a matching simulated reply.](../docs/verification/visit-zero.png)

</details>

## Decision 164

**December 29, 2026. Accepted for local synthetic testing.** A reviewer needs to tell a gap from zero without handling anyone's private history. A Spring endpoint would require access to values only a paired browser should see. A static chart alone would miss file failures, retry races and database privileges. Keep a separate read-only Python service and a disposable PostgreSQL 18 database with [its own migration](db/migration/V1__synthetic_visits.sql). There is no route to Health Connect, Keycloak, Spring or the dashboard.

- **Input.** [Four files](src/safekin_reporting/fixtures) of at most 4 KiB have reviewed SHA-256 digests. The loader checks bytes before parsing, rejects unknown fields, enforces source, effective date, unit and range, and rejects duplicate days. Only the approved duplicate-day example can create a failed receipt. Other bytes cannot claim a file ID. A new example needs a new ID, migration, digest and review.
- **Storage.** Flyway runs before the worker. One transaction inserts the unique file ID and any readings. A race waits on the unique index. A rollback leaves no receipt, so a retry can finish. The reader builds a calendar and left joins observations using the file ID and day. It checks returned days against the packaged example. Rebuild the disposable lab to recover from drift.
- **Access.** These are temporary capabilities for a local operator. The observer code can list status. The reviewer can also request a report. Only the worker has the insertion login. Only the API has the read login at runtime. The privileged bootstrap and disposable integration test have separate lifetimes. See [threats](../docs/architecture/SafeKin-threat-model.md#fictional-reporting-boundary-december-29-2026) and the Reporting tab of the [map](../docs/architecture/system-map.html).
- **Optional check.** The [provider interface](src/safekin_reporting/evaluation.py) receives source, effective date, zone, interval, day counts and median. The only accepted answer contains exactly those facts with one supported claim. A refusal, timeout or malformed reply leaves the original summary intact. The service writes the words. No network model, interpretation or medical advice.
- **Diagnostics.** Operators can read local container logs. Application events contain a generated request ID and fixed code. Discard the containers and volumes after testing. Reconsider the boundary before introducing a new source, external model or hosted identity. This exercise grants no approval to process real records.

## Reproduce the tests

The [verification record](../docs/verification/reporting.md) lists the expected results, browser commands and limits of the evidence.

The [AWS rehearsal](../infra/reporting/README.md) uses the same examples and API. Its separate identity, conditional receipts and bounded Lambda retries can be exercised with synthetic events locally. The Terraform configuration is disabled by default.

With uv 0.14.0, run `uv sync --locked`, `uv run ruff format --check .`, `uv run ruff check .`, `uv run mypy` and `uv run pytest`. The default suite covers the domain, API, contract and provider. Run the database checks separately in a **fresh**, dedicated Compose project. The integration tests expect an empty schema and never truncate a database.

```sh
docker compose -p safekin-visit-test run --build --rm tests
docker compose -p safekin-visit-test --profile test down -v
```
