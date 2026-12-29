# Fictional visit lab verification

**Local run, December 29, 2026 UTC.** The [reporting lab](../../reporting/README.md) and its [two screenshots](../../web/checks/reporting.mjs) used the packaged React client, Python API and disposable PostgreSQL 18.7 database. No phone, actual records, hosted model or AWS account participated. The [workflow](../../.github/workflows/verify.yml) was checked locally. A hosted result is still outstanding.

## Expected answers

The [source fixture](../../contracts/fixtures/visit.json) ends with seven closed days in New York. The snapshot takes effect December 8. Only the original and zero examples have readings.

| Example | Recorded days | Median steps | Expected behavior observed |
| --- | ---: | ---: | --- |
| Original week | 6 of 7 | 3,900 | December 4 is null. The middle two totals are 3,800 and 4,000. |
| Recorded zero | 7 of 7 | 3,800 | December 4 is zero. The middle total is 3,800. |
| No readings | 0 of 7 | Withheld | All seven dates remain visible. |
| Duplicate day | No rows saved | Withheld | One failed receipt. A report request returns 409 and `INVALID_FILE`. |
| Original, December 3 through 5 | 2 of 3 | Withheld | Two readings cover less than 70% of the selected dates. |

The [21 provider checks](../../reporting/tests/unit/test_evaluation.py) include an independently specified answer and exact input field set. A wrong source, date, count, time zone, median, unsupported claim or extra field fails. A boolean cannot substitute for a count. Refusals, malformed bytes and timeouts produce bounded outcomes. The [API tests](../../reporting/tests/unit/test_api.py) also cover a provider exception. Only the deterministic note reaches the UI. These are contract checks on a fake provider. They measure neither model quality nor clinical accuracy.

## Results and scope

| Local check | Observed result |
| --- | --- |
| Python 3.13.18 with uv 0.14.0 | Ruff formatting and lint passed. Strict mypy passed. **91 pytest cases** passed across file validation (32), API and contract (31), provider (21) and AWS adapters (7). |
| [PostgreSQL integration](../../reporting/tests/integration) | **4 passed** after Flyway migrated an empty database. An interrupted transaction left no receipt or readings. Four concurrent deliveries produced one insert and three replays. The two populated files held 6 and 7 rows. |
| Authorization | A missing code returned 401. An observer could list status and received 403 on the report. Both denials opened zero connections. Reviewers could read reports. The SQL reader could not insert or delete even with read-only mode disabled. Ingestion could not read or update step totals. |
| [Date filters](../../web/checks/reporting.mjs) | All 28 inclusive ranges for each of three ready files matched an independent calculation based on the walkthrough. The 84 requests checked ordered dates, values, missing dates, counts, median and provider outcome. |
| [Packaged browser check](../../web/checks/reporting.mjs) | Passed on Windows and Linux Chromium. Seven axe scans per run covered entry, denial, both week examples, empty and failed files, and forced colors with enlarged text. The test also checks retry, date bounds and browser storage. Manual assistive technology testing remains open. |
| [Application logs](../../reporting/tests/check_logs.py) | Fresh ingestion logged three successes and one invalid file. Repeating it yielded four replays. Each logged event contained a generated UUID and a fixed code only. |
| [Infrastructure](../../infra/reporting/README.md#check-without-aws-access) | Two Linux builds from different directories and Python environments produced identical Lambda ZIPs and passed isolated imports. Terraform 1.17.3 format, locked initialization, validation and **3 mocked plans** passed. No live plan, apply, event delivery, billing or CloudWatch verification. |

## Repeat the browser check

Follow the [Python and database instructions](../../reporting/README.md#reproduce-the-tests) for the first two rows. To exercise the packaged UI from the repository root with Bash, Node 24, uv and Docker Compose, use a fresh project name and a free loopback port 18770.

```sh
(
set -euo pipefail
cd web
npm ci --ignore-scripts --no-audit --no-fund
./node_modules/.bin/playwright install --only-shell chromium
cd ../reporting
export COMPOSE_PROJECT_NAME="visit-review-$$"
trap 'docker compose down -v' EXIT
docker compose up --build --wait api
docker compose run --rm --no-deps -T ingest | uv run --locked python tests/check_logs.py replay
docker compose exec -T api cat /run/access/reviewer /run/access/observer | node ../web/checks/reporting.mjs
docker compose logs --no-color --no-log-prefix api ingest | uv run --locked python tests/check_logs.py demo
)
```

The codes travel over a pipe. Do not print, record or save them. To refresh the [week](visit-week.png) and [zero](visit-zero.png) images, add `--screenshots` after the browser script name. Review both images before updating their approved hashes in the [source checker](../../tools/verify_repository.py). Browser and operating system differences can change rasterization.

## Existing regression suites

A separate Windows run of [Verify-Family](../../infra/local/Verify-Family.ps1) with `-Build -Reset` used fresh trial settings and disposable identities. **Use a disposable environment** because that command replaces trial data. The [result checker](../../tools/verify_results.py) confirmed 87 backend tests (2,280 of 2,416 measured lines), 125 Vitest cases across 17 suites (1,588 of 1,717 lines, including 13 new reporting cases) and 15 Playwright tests. The signed-in scenarios passed 166 family API and 112 identity checks plus both Java sender and browser runs. The standalone public demo build and high-severity npm audit passed.

The Android Gradle tasks `:spotlessCheck :verifyModuleBoundaries :core:domain:check :feature:reports:test :checkin-contract:test` passed with 16 domain, 12 report and 3 watch contract tests. The full mobile build, emulator matrix, physical device checks and hosted CI remain separate. The reporting change does not authorize family access to private phone data.
