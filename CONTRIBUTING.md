# SafeKin development standards

SafeKin has a [runnable synthetic lab](TESTING.md). The standards below govern the intended production build. Keep the demonstration isolated from production routes, personal data, device permissions and deployment credentials. Use fictional examples in issues, changes and screenshots.

[Architecture](docs/architecture/README.md) · [Android](docs/architecture/android.md) · [Measurement rules](docs/architecture/health-data.md) · [Visit reports](docs/architecture/visit-reports.md) · [Dashboard](docs/architecture/dashboard.md) · [REST API](docs/architecture/api.md) · [Data and sync](docs/architecture/data-and-sync.md) · [Access and operations](docs/architecture/access-and-operations.md) · [Deployment](docs/architecture/deployment.md) · [Security verification](docs/architecture/security-verification.md) · [Research](docs/research/README.md)

## A person writes and reviews every pull request

This applies to every contribution, including the owner's. Use any editor or AI tool you like to write code. You are responsible for all of it.

- **Review it yourself first.** Read the whole diff, run the change, and be ready to explain every line without a tool's help. Do this before you open the pull request. The maintainer's review comes second.
- **Write it in your own voice.** Write the title, description, commit messages and review replies yourself. Short and plain is fine, and so is imperfect English. Do not paste text a tool generated for you.
- **No co-authors.** Each commit has one human author. Leave out `Co-authored-by` trailers for tools and people, "Generated with" lines and tool badges. Name a person who helped in the pull request description. Many tools add this credit by default, so check `git log` before you push.
- **You press the button.** An agent or bot must not open a pull request or issue, or reply to a review, on its own.

The maintainer may close a pull request that nobody appears to have reviewed. You are welcome to come back with one you have. The [source check](tools/verify_repository.py) rejects co-author trailers and AI tool credit in commit messages.

## Before a change

Describe who benefits, one observable success case, and what should happen when data is absent, delayed or unauthorized. A new measurement also needs a source, unit, recording method, permission rationale, retention rule and a test for missing coverage. Label vendor documentation, observed device behavior and design assumptions separately.

Record consequential changes in the architecture decision table or a linked decision record. Include the date, status, constraints, alternatives considered, decision, tradeoff and evidence that would justify revisiting it. Preserve superseded decisions. Update the interactive map when a boundary or data route changes.

Every Spring Boot change must identify the caller, data owner, operation, allowed fields and failure behavior where relevant. Link the applicable [security checks](docs/architecture/security-verification.md) and include a regression test for denied access whenever a protected path changes. Explain any untested controls. Use the production security filters in integration tests.

## Repository layout

Create each directory with its first deliverable. Keep the Android and backend builds independent so the server can be built without an Android SDK.

| Planned location | Responsibility |
| --- | --- |
| backend/ | Java 25 Spring Boot application, Gradle wrapper, module tests and Flyway migrations |
| web/ | React, strict TypeScript and Vite. Keep one dependency lockfile. Build and promote the verified static bundle and worker assets independently of the server image. |
| android/ | Kotlin phone and Wear OS applications, one Android Gradle wrapper and version catalog, local data adapters and UI tests |
| contracts/ | Versioned mobile and browser contracts, metric definitions, synthetic inputs and expected results shared across clients and server |
| deploy/ | Railway and Vercel configuration, portable Compose installation, Nginx routes, container definitions, monitoring and recovery procedures. Keep secret values outside the repository. |
| docs/ | Architecture decisions, design artifact, capability matrix and evidence |

Check in wrapper versions and checksums. Pin exact toolchains, container releases and dependency versions. Follow Spring Boot's managed dependency versions unless an exception is documented. Select compatible Android Gradle Plugin, Kotlin and Compose releases together. Keep upgrades separate from behavior changes where practical. Publish actual build and test commands when each wrapper lands.

## Implementation conventions

**Spring Boot.** Package by business capability. Use constructor injection, immutable DTOs and explicit mappings. Controllers translate HTTP, application services own transactions, and repositories own persistence. Keep entities inside their owning module. Validate at entry and enforce ownership again at the service boundary. Reject undeclared module dependencies and cycles in CI.

**Identity and access.** Follow the [Keycloak and session rules](docs/architecture/access-and-operations.md#sign-in-and-request-checks). Keep sign-in, device proof and decryption keys separate. Enforce roles, directed grants and live scope checks inside the applicable service transaction, backed by row security. Cover stale authentication, copied credentials and a second browser with the same passkey in the [identity exercises](docs/architecture/security-verification.md#identity-and-encryption).

**Sharing.** Follow the [seven-module dependency table](docs/architecture/README.md#spring-boot-module-boundaries). Route relationship workflows through `sharing` and keep authorization decisions in `access`. Test the same account as owner and recipient. Include independent directions, unrelated grants, transaction rollback and late key deliveries in [sharing tests](docs/architecture/security-verification.md#one-person-in-both-roles).

**Remote history.** Follow the [database design](docs/architecture/database.md). Treat summary and sample access separately in policy, storage, encryption, grants, queries and cleanup. Include [retention tests](docs/architecture/security-verification.md#retention-and-detail) for changes to record scope, synchronization, client compatibility or expiry. Never infer detailed access from a legacy summary permission.

**React and TypeScript.** Follow the [dashboard boundaries](docs/architecture/dashboard.md#frontend-boundaries). Check feature imports and cycles. Generate browser types from OpenAPI, validate responses and decrypted records at runtime and pass only typed display rows to charts and tables. Type-check separately from Vite. Run ESLint and Prettier. Keep OAuth tokens on the server and private keys inside the approved endpoint. Enforce authorization in Spring for every protected operation.

**Protected views.** Follow the [view lifecycle](docs/architecture/dashboard.md#lifetime-of-a-protected-view). Reject old responses and worker messages even after a switch back to the original person. Clear data on suspension and denial. Exercise the [display deadline](docs/architecture/api.md#display-deadline) during retries and sleep. Never persist health values, share them across tabs or include them in logs, test recordings or error reports.

**Encryption.** Follow the [key separation rules](docs/architecture/access-and-operations.md#key-separation). Verify devices in person by QR and require pairing again after key loss. Keep proposed cryptographic choices provisional until reviewed and tested across Android and the browser. Use reviewed protocols and maintained libraries. Never introduce a plaintext fallback, server recovery key, custom cryptographic primitive or demo bypass. A change to pairing, key storage, protocol versions, recovery or client delivery needs an updated [threat model](docs/architecture/SafeKin-threat-model.md) and independent security review before release.

**PostgreSQL.** Use [Flyway migrations](https://docs.spring.io/spring-boot/how-to/data-initialization.html) as the single schema history. Validate mappings at startup. Never edit a migration already applied in a shared environment. For an incompatible change, add compatible fields, migrate and verify data, switch readers, then remove obsolete fields in a later release. Specify recovery before destructive changes. Use database constraints for uniqueness, bounded queries with stable ordering, and indexes justified by real query plans on synthetic data.

**Android modules.** Follow the [incremental module plan](docs/architecture/android.md#module-plan). Keep the domain in pure Kotlin. Use Hilt for wiring and inject a clock. Compose sends actions to ViewModels and collects immutable StateFlow with the UI lifecycle. Isolate SDKs, SQL and HTTP behind adapters. Check for module cycles and direct feature dependencies.

**Android storage and work.** Follow the [local database design](docs/architecture/android-database.md) and [worker rules](docs/architecture/android.md#background-work-and-consent). Version the exported Room schemas. Test populated, encrypted migrations and foreign key constraints. Prohibit destructive fallback. Commit each import page with its checkpoint, dirty days and invalidations. Validate the input version before saving a result. Protect pending removals from cascading deletes. Use structured coroutine cancellation and unique, retry-safe WorkManager jobs for deferrable work. Keep sensitive inputs in encrypted storage. Separate permission to read from authority to publish.

**Wear OS.** Follow the [companion design](docs/architecture/wear-os.md). Share only the versioned check-in contract. Commit pending marks locally before feedback and validate the approved destination before sending. Verify receipt after phone commit, retry, replay after deletion and revoked pairing. Keep marks, keys and timestamps out of diagnostics and hosted flows. Test round-screen accessibility, battery use and mixed app versions on the [watch release path](docs/architecture/wear-os.md#release-evidence).

**Contracts.** Update the applicable [OpenAPI 3.1 contract](docs/architecture/api.md) in `contracts/` before implementation. Document authentication, authorization, schemas, limits, retries and errors. Validate both clients and Spring MVC against shared synthetic fixtures. Check the contract diff for breaking changes. Keep compatible additions optional. Treat changes to units, inclusion rules, deletion meaning, access scope or time boundaries as behavioral changes even when the field names stay the same. Version calculation rules independently from the API. Support the previous released client during a compatible server upgrade. Publish a migration plan before a breaking release.

**HTTP and streaming.** Use dedicated DTOs and reject unexpected inputs. Follow the [REST conventions](docs/architecture/api.md#rest-conventions) for naming, paging, preconditions and error bodies. Test the [SSE and polling paths](docs/architecture/security-verification.md#api-and-dashboard-updates) with the same session, device and scope checks as record access. Never send health payloads through the event stream.

**Time and units.** Inject a clock in time-dependent logic. Keep UTC instants, original offsets where known and the selected reporting zone. Name the measurement method and unit. Round for display after calculations. An absent record never becomes a zero by default.

**Health calculations.** Follow the [processing design](docs/architecture/health-data.md). Document each metric's source, original and canonical units, conversion, inclusion criteria, conflict handling, quality indicators, retention and permitted outputs. Preserve unusual observations that pass structural checks. Keep normalization, calculation and coverage rules versioned independently of the API. Describe which days an upgrade affects and how to handle unavailable inputs or an obsolete shared result.

**Visit reports.** Use [one immutable snapshot](docs/architecture/visit-reports.md#one-immutable-snapshot) for the screen, PDF and CSV. Keep source reads and calculations out of renderers. Preview before release and invalidate stale previews. Restrict generation and export to the wearer. Version CSV schemas, exclude free text and test all six datasets. Keep generated files out of version control and public CI artifacts.

**Accessibility.** Follow the [UI and accessibility standards](docs/architecture/ui-and-accessibility.md) for every visible change. Include empty, partial, pending, error, denied and large-text examples as applicable. Use the native control semantics, accessible names, keyboard actions and focus behavior appropriate to each platform. Match chart and table values. Verify that clearing a protected view also clears assistive text. Treat WCAG 2.2 AA as a web release target. Record actual evidence before making any conformance claim.

**Observability.** Follow the [field and access rules](docs/architecture/observability.md#signals-and-access). Identify each new signal, its readers, destination, retention and failure behavior. Keep application logging, aggregate metrics, security audit and withdrawal recovery separate. Update the threat model and interactive map when a provider or diagnostic path changes.

**Privacy and release scope.** Keep the [data inventory, consent choices and Play declarations](docs/architecture/privacy-and-publishing.md) aligned with actual permissions, libraries, destinations and retention. Update the written design and map for a changed boundary. Show how an existing user can decline or withdraw. Use isolated synthetic accounts for review. Keep unapproved paths out of release builds.


## Evidence required for a change

Review the [current verification scope](docs/verification/README.md). Run [source checks](infra/local/Verify-Source.ps1) on Windows or `python3 tools/verify_repository.py` for the portable subset. [Verify-All.cmd](Verify-All.cmd) resets the local family trial and runs the automated workstation suites. The [workflow review](docs/verification/actions.md) explains the proposed GitHub checks and the limits of local verification.

Follow the [testing strategy](docs/architecture/testing.md) and [schedule](docs/architecture/testing.md#when-checks-run). Run the narrowest relevant test first, then all required checks for affected components. Keep synthetic fixtures deterministic, including the clock, time zone and independently derived expected output. For a reproducible bug, include a regression test and show the failing and corrected outcomes. Investigate intermittent failures. A successful retry alone cannot clear them.

| Layer | How to verify it | Required examples |
| --- | --- | --- |
| Structure | Spring Modulith and ArchUnit for Java, dependency checks for Android and React | Reject cycles, internal imports and controllers that bypass services. |
| Domain | JUnit and plain Kotlin tests with [synthetic inputs and expected results](docs/architecture/health-data.md#synthetic-acceptance-cases) | Unit conversions, duplicate and corrected records, gaps, zero denominator, changed writer, clock change, overlapping sessions, rule upgrades |
| API and security | OpenAPI compatibility checks and Spring MVC slices with the real security filters | Missing credentials, wrong audience, invalid body, stale ETag, delivery conflicts, wrong owner, expired grant, missing browser CSRF token |
| Dashboard | Strict type and contract checks, Vitest, React Testing Library, Playwright, axe-core and manual accessibility review | Run the [dashboard exercises](docs/architecture/security-verification.md#caregiver-dashboard) through the packaged bundle and proxy. Include independent families, missed events, expired access, late decryption, logout across tabs, keyboard navigation and chart parity. |
| Storage | JPA slice and [PostgreSQL Testcontainers](https://docs.spring.io/spring-boot/reference/testing/testcontainers.html) on the deployment major | Migrate an empty database and an older fixture. Exercise unique conflicts, rollback and concurrent policy changes. |
| Full application | Spring Boot integration tests plus a deployment smoke test with the configured Keycloak clients | Replay the [delivery exercise](docs/architecture/data-and-sync.md#replay-exercise). Deny ungranted reads and verify revocation in both directions independently. |
| Android | [Android acceptance exercises](docs/architecture/android.md#acceptance-exercises), fake sources, [database exercises](docs/architecture/android-database.md#indexes-and-verification), worker tests, Compose semantics and instrumented tests | First unlock, reinstallation, expired token, lost permission, late correction after local expiry, duplicate ID, loss of acknowledgement, offline report, pending watch event |
| Reporting | [Report acceptance cases](docs/architecture/visit-reports.md#acceptance-evidence) and [export security checks](docs/architecture/security-verification.md#visit-report-exports) | Offline parity, A4 and US Letter, TalkBack, missing history, unsafe text, changed scope, temporary grants and failed saves |
| UI and accessibility | [Automated and manual checks](docs/architecture/ui-and-accessibility.md#verification-and-release) with synthetic records | Contrast, reflow, keyboard, TalkBack, Switch Access, browser screen readers, tagged PDF structure, print, access loss and uncoached tasks |
| Release | Manual device, accessibility, privacy and restore checks | Paired Galaxy Watch Ultra, disconnected phone, enlarged text, print legibility, no unexpected network transfers, revoked access after restore |
| Infrastructure | [Deployment and recovery tests](docs/architecture/security-verification.md#deployment-and-recovery) on isolated synthetic data | Cross-environment denial, cache and proxy checks, API and web release isolation, failed migration, expired backups and recovery after withdrawal |
| Operations | [Monitoring and response exercises](docs/architecture/security-verification.md#operations-exercises) and restricted incident rehearsals | Log field checks, local privacy, provider capture, bounded labels, failed alert route, emergency suspension and controlled recovery |
| Privacy and Play | [Distribution exercises](docs/architecture/security-verification.md#privacy-and-distribution-exercises) and artifact review | Notice versions, permission denial, pending withdrawal, erasure, observed traffic, reviewer access and restricted routes |

Enforce the [coverage floors](docs/architecture/testing.md#coverage-and-mandatory-cases) separately. Require 80% of backend business logic lines with JaCoCo, 85% of the Android domain and 95% of its health calculations with Kover, and 80% of React business logic with Vitest. Publish exclusions. Wire backend unit tests, integration tests and coverage verification into Gradle `check`.

Every applicable mandatory security and data integrity case must pass at its assigned stage. For protected operations, attach the [authorization matrix](docs/architecture/testing.md#authorization-matrix) with relevant threat and control IDs. Fail the combined check if any required job or report is missing, skipped, cancelled or failed, or an expected suite executes zero tests. Explain which jobs were outside scope.

## Pull requests and releases

Open a [public issue](https://github.com/Bembaby/safekin/issues/new) for a feature idea or ordinary bug. Submit code and documentation through a pull request from a fork. Only the repository owner can merge. Changes to main require a pull request with resolved review discussions, including the owner's changes. The owner reviews external contributions before merging. The rule requires no second approver, so the sole maintainer can merge their own work.

1. Follow [the rule on human review](#a-person-writes-and-reviews-every-pull-request). Use a short-lived branch for one reviewable change. Give the PR a descriptive title. Include user-visible behavior, permission or data changes, test evidence and any migration or rollback steps. List skipped checks and the reason.
2. GitHub Actions should run formatting and static analysis, dependency and secret checks, module checks, unit and integration tests, dashboard checks, Android lint and applicable emulator tests. Contract changes trigger Android and server jobs, including the web build. Run documentation link and forbidden punctuation checks on docs changes. Use permitted GitHub-owned actions pinned to full commit SHAs, grant minimum token permissions and isolate untrusted contributions from credentials. [GitHub secure use](https://docs.github.com/en/actions/reference/security/secure-use)
3. Use Spotless with Google Java Format for Java and ktlint for Kotlin. The Gradle Kotlin scripts use ktfmt. Run the affected wrapper's `:spotlessCheck` before sending a change. Use UTF-8 and LF in text files. Keep logs, failure snapshots, build scans, notices and CI artifacts free of real health data and secrets. Write direct language and avoid em dashes.
4. Before tagging a release, review [readiness for each affected product](docs/architecture/testing.md#release-decisions). Verify clean installation, upgrade and compatibility. Exercise backup restoration for service releases. Review dependency licenses, record unresolved risks and publish migration and privacy notes. Keep demonstration data separate from real deployments. Never ship a demo authentication bypass.

Keep reports, archives and local databases outside the checkout. Git ignores PDFs, CSVs, TSVs, ZIPs, database dumps and SQLite files, including sidecars. Only the [research ledger](docs/research/evidence.csv) is allowed as CSV. The [source check](tools/verify_repository.py) rejects these export formats if they are added to the index by force. A filename check cannot identify sensitive text in ordinary source files. Review the staged changes before sharing them.

Follow the [release sequence](docs/architecture/deployment.md#build-and-release). Keep public fork checks unprivileged. Never promote untrusted builds. Require the combined CI result on main once its workflow is operational. Build from the reviewed commit, identify exact release artifacts and keep migration, API, web and Android release permissions separate. Production promotion requires explicit owner approval after the merge.

Treat provider routing, logging, secret access, backup schedules and policy changes as security-sensitive changes. Record rollback steps and evidence for both hosted and self-hosted installations where affected. Use only synthetic records in staging and the public demo. Keep real enrollment closed until the [production review](docs/architecture/deployment.md#production-review) passes.

Use [private vulnerability reporting](https://github.com/Bembaby/safekin/security/advisories/new) for security concerns. Use a synthetic reproduction and omit access tokens, instance URLs, real records, and identifying details from public discussion.
