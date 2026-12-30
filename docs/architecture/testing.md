# Testing and quality assurance

[Decisions 66 to 77](README.md#architecture-decisions) · [Testing tab](system-map.html) · [Contributor checklist](../../CONTRIBUTING.md#evidence-required-for-a-change) · [Security exercises](security-verification.md) · [Release sequence](deployment.md#build-and-release)

**Approved design, December 14, 2026.** These are release acceptance criteria. See the [local test guide](../../TESTING.md) for the runnable subset, checks and omissions. The [UX verification matrix](ui-and-accessibility.md#verification-and-release) applies to complete user journeys. Emulator results do not establish physical device performance.

The [local verification record](../verification/README.md) lists the tested subset. The proposed [verification workflow](../../.github/workflows/verify.yml) runs every component on the proposed merge. Until the checks have run on GitHub, do not treat local evidence as an enforced repository rule.

Start with two independent demonstrations. On the phone, reopen a visit report in airplane mode and correct a day without releasing a stale preview. In Spring Boot, accept an encrypted delivery, lose the response, retry it and revoke one viewer without disturbing another. Connect the two through a paired browser only after each side passes its own checks.

## Where to test a change

Use the smallest test that can observe the failure. Add a wider test when a real dependency, process, device or deployment can change the outcome. Keep each suite with the component it exercises. Share contracts and data through `contracts/` so the backend can run without an Android SDK.

| Layer | Evidence to collect |
| --- | --- |
| Unit | Use JUnit Jupiter and AssertJ for Java, plain Kotlin for phone rules and Vitest for browser state. Cover boundaries, valid alternatives and failure outcomes. Use Mockito for external collaborators and stateful fakes for sources and queues. |
| Architecture | Verify the [seven modules](README.md#spring-boot-module-boundaries) with [Spring Modulith](https://docs.spring.io/spring-modulith/reference/verification.html). Declare allowed dependencies and reject cycles and internal imports. Add [ArchUnit](https://www.archunit.org/userguide/html/000_Index.html) checks for rules such as controllers bypassing services. Check Android and web feature imports separately. |
| Integration | Run the actual Spring filters, database policies and migrations. Exercise encrypted Room upgrades, import checkpoints, WorkManager retries and process restart on Android. Assert committed state and observable errors. |
| Contract | Validate the two [OpenAPI 3.1 surfaces](api.md#contracts-and-access), generated clients, Spring responses, runtime schemas and shared examples. Diff compatibility and test the previous released client when one exists. Check semantics including units, date boundaries, deletion and scope. |
| End-to-end | Exercise the installed phone and watch apps, the compiled React bundle and the configured Keycloak and gateway paths. Use separate browser profiles for unrelated families. Include denied access, disconnection and accessibility. |
| Operational | Use isolated synthetic workloads to measure resource limits, withdrawal during overload, failed upgrades, rollback and recovery. Verify both the hosted route and the portable installation where affected. |

### Spring Boot and PostgreSQL

Keep fast tests in Gradle `test` and place container and full-application tests in a separate [integrationTest suite](https://docs.gradle.org/current/userguide/jvm_test_suite_plugin.html). Wire both suites and [coverage verification](https://docs.gradle.org/current/userguide/jacoco_plugin.html) into `check`. Confirm discovery using the individual suite reports. Use Spring Boot's managed test dependencies and pin compatible tool and image versions when the build lands.

| Test boundary | Required observations |
| --- | --- |
| [MVC slice](https://docs.spring.io/spring-boot/reference/testing/spring-boot-applications.html) with `@WebMvcTest` | Import the production security chains. Exercise request validation, CSRF, client separation, concealed errors and the authorization matrix. Simulated identities can exercise policy. Verify token signatures, issuer, audience, expiry and sign-in separately with real test credentials. |
| `@DataJpaTest` with [Testcontainers](https://docs.spring.io/spring-boot/reference/testing/testcontainers.html) | Use pinned PostgreSQL 18 and Flyway for a clean database and an upgrade from a populated previous schema. Flush and clear before reading persisted results. Check constraints, indexes on representative data, deletion and rollback. |
| Database roles | Migrate with the migration role. Exercise application queries as the restricted non-owner role without superuser or [row security bypass](https://www.postgresql.org/docs/18/ddl-rowsecurity.html). Deny absent context and reuse a pooled connection across wearers. Verify background jobs with their own roles. |
| `@SpringBootTest` and real HTTP | Verify delivery receipts, retries, grants, audit failures and post-commit notifications. Use independent connections and controlled barriers to test both commit orders during a withdrawal. Observe results outside the writing transaction. Avoid sleeps and test-wide rollback that hides commit failures. |
| Packaged service | Exercise real Keycloak clients, Nginx and the [deployed browser edge](deployment.md#browser-edge-trial) in synthetic staging. Verify login, logout, session rotation, token validation, caching, event streams and fallback polling. A fixture-only demo cannot prove these controls. |

### Authorization matrix

For every protected operation record the actor, owner, credential type and age, device proof, grant and version, allowed metric, record kind, dates and expected outcome. Start with an allowed request. Change one condition at a time, then add interactions such as a valid retry after permission withdrawal. Link cases to the [threat register](SafeKin-threat-model.md) and [controls S1 to S11](security-verification.md#release-checks).

| Vary | Verify |
| --- | --- |
| Identity or client | Reject missing, expired or invalid credentials, swapped browser sessions and Android JWTs, missing CSRF protection where required, old authentication and unpaired devices. |
| Relationship or scope | Check two unrelated families, a shared caregiver, reciprocal grants and a service operator. Deny the wrong owner, device, metric, record kind, date, expired grant or narrowed scope. |
| Timing or failure | Recheck authorization before returning an old receipt or releasing a key. Force rollback, retry, delayed decryption, back navigation, stream loss and expiry during suspension. |
| Encryption | Use independently reviewed Android and browser vectors with disposable keys. Check valid decryption, altered context, wrong recipient, old revisions, key loss and fresh pairing. Inspect synthetic storage, backups, logs and traces for readable values or private keys. |

Check storage, notification, metadata and UI effects alongside the HTTP result. A denial must leave protected state intact, reveal no unrelated counts or timing and produce only the permitted audit information. Test server compromise and compromised viewer delivery separately under the [independent review plan](security-verification.md#identity-and-encryption).

## Shared acceptance cases

Keep versioned synthetic inputs beside independently calculated expectations. Fix clocks, offsets, reporting zones, locale, ordering and any random seed used to generate records. Never regenerate an expected answer from the implementation under test. Separate reproducible data generation from cryptographic randomness. Only disposable test endpoints hold decryption secrets.

| Case | Expected observation | Evidence links |
| --- | --- | --- |
| Report correction | The 35-day fixture has 26 of 28 and 6 of 7 usable days. Screen and PDF show medians of 5,200 and 3,900 steps. The 35 daily CSV rows reproduce them. Correct December 2 from 3,600 to 5,600, reject the old preview and obtain 4,050. Separately replace the original December 4 gap with zero and expect 3,800. | [Input series](health-data.md#synthetic-acceptance-cases) · [Outputs](visit-reports.md#acceptance-evidence) · TM-012 · S10, S11 |
| Lost response | Repeat identical bytes and delivery ID with fresh proof during the receipt window. Expect one current ciphertext and the original receipt. A changed body conflicts. Deletion survives an older revision. Withdraw publishing and deny a replay. | [Replay](data-and-sync.md#replay-exercise) · TM-006, TM-009 · S5 |
| Withdraw one grant | Alex shares steps with Sam and Jo. Fail the audit write and verify rollback and pending withdrawal. Commit on retry. Deny Sam's next read and delayed key delivery. Jo and reverse grants remain valid. | [Multiple roles](security-verification.md#one-person-in-both-roles) · TM-001, TM-004 · S1, S5 |
| Late browser reply | Switch from Alex to Casey and back. Discard the original page and worker reply. Clear on denial or suspension. A check valid for 20 seconds with 15 seconds spent in transit leaves at most five seconds to display. | [Protected views](security-verification.md#caregiver-dashboard) · TM-010 · S4, S9 |
| Lost watch acknowledgement | Stop the phone after commit and retry. Verify one retained entry. Repeat with deletion before retry and confirm the entry stays gone. Never confirm another pending mark. | [Wear OS exercises](security-verification.md#wear-os-exercises) · S10 |

These cases start the regression suite. Keep the full linked acceptance exercises. The phone owns calculations. Spring verifies ciphertext, revisions and authority. The approved browser verifies and displays only permitted daily values in the first trial.

### Client verification

- **Android.** Use fake Health Connect sources for missing history, permission loss, overlapping writers, changed units, daylight saving transitions and delayed corrections. Exercise [populated encrypted migrations](android-database.md#indexes-and-verification), duplicate work and recovery after process death. Use [Compose semantics](https://developer.android.com/develop/ui/compose/testing) for visible state and actions. Use installed builds for system permission dialogs, backup exclusions, real file grants and offline network checks.
- **Physical devices.** Start with the Galaxy Watch Ultra and paired phone. With consent, record versions, settings, field availability, overnight coverage, delay, battery observations and disconnect behavior. Keep readings private. Publish only a de-identified capability matrix. Separate documented capabilities, observations and proposals as in [S01, S02 and S23](../research/evidence.csv). Reproduce defects with synthetic records on test profiles. Never modify the wearer's history for a test.
- **Dashboard.** Type-check independently, validate responses and decrypted data at runtime, use Vitest for clocks and state, React Testing Library for controls and cleanup, Playwright for isolated sessions, and [axe-core alongside manual checks](https://playwright.dev/docs/accessibility-testing). Verify chart and table parity, focus, zoom, keyboard and screen reader output. Run the [browser exercises](dashboard.md#acceptance-evidence) against the packaged client and deployed proxy.

## Coverage and mandatory cases

Measure executable production lines for each scope independently, including eligible files no test touched. These are initial minimums for affected builds once each scope exists. Publish the file sets and justify exclusions such as generated clients. A missing report or an unexpectedly empty scope fails verification.

| Scope | Tool | Minimum line coverage |
| --- | --- | ---: |
| Spring Boot business logic | [JaCoCo](https://docs.gradle.org/current/userguide/jacoco_plugin.html), combined unit and integration execution data | 80% |
| Android domain logic | [Kover](https://github.com/Kotlin/kotlinx-kover) on the Kotlin domain | 85% |
| Health calculations within that domain | Separate Kover check for calculation rules | 95% |
| React application logic | [Vitest coverage](https://vitest.dev/guide/coverage.html) for TypeScript state, validation and presentation rules | 80% |

The Android build must meet both floors. Do not average results across components. Require **100% of applicable mandatory security and data integrity scenarios** at their assigned stage. Missing, skipped or failed cases block that stage even when line coverage passes. An unimplemented control cannot count as passing evidence for a feature that depends on it.

## When checks run

| Stage | Required work |
| --- | --- |
| Pull request | Check the proposed merge. Run formatting, lint, compilation, architecture, contracts, dependencies, secrets, affected unit and integration suites, component coverage and applicable browser and emulator checks. Check changed documentation for local links, map references and forbidden punctuation. |
| Nightly | Run the full regression set, extended browser and emulator combinations, larger data sets, transaction races, proxy interruptions and synthetic load. Once the Java suite is stable, use targeted [PIT mutation tests](https://pitest.org/) on changed business rules to find weak assertions. Review surviving mutations before setting a score target. |
| Release candidate | Repeat relevant checks on verified artifacts in isolation. Exercise clean install, upgrade, supported client compatibility, rollback and applicable recovery drills. Include physical device, accessibility, privacy, licensing and security evidence for the intended release. |

### Selecting required jobs

1. Map the full change to affected components, including shared tooling, removed files and both sides of renames. A contract change exercises Android, Spring and React. A gateway change includes client separation, caching and streaming checks. Documentation-only changes can use documentation checks and applicable repository scans. Unknown scope requires all suites.
2. Keep one required result for every pull request once the workflow is operational. Apply scope conditions to component jobs inside the workflow. Compare their actual results and discovered tests with the required list even when a dependency failed. [GitHub can count a skipped job as successful](https://docs.github.com/en/pull-requests/how-tos/merge-and-close-pull-requests/troubleshooting-required-status-checks). Reject failed, cancelled, missing or skipped required jobs, zero executed tests in an expected suite and absent mandatory cases. Exercise these failure paths before requiring the result on main.
3. Record why excluded jobs were outside scope. Keep fork runs unprivileged under the [delivery policy](deployment.md#build-and-release). A nightly run cannot replace a required pull request check. Investigate a nightly failure and block an affected release until resolved and retested.

## Performance and recovery

Use [k6](https://grafana.com/docs/k6/latest/using-k6/thresholds/) on isolated synthetic infrastructure. Record the candidate, resource limits, data volume, concurrency and duration. Measure median and tail latency, errors, queue age and connection use for uploads, reads and withdrawal. Set repeatable budgets from measured baselines before enforcing numeric thresholds. Track phone import, report latency, memory, storage and battery separately using the [device scale cases](android-database.md#indexes-and-verification).

Independently of timing targets, require bounded rejection, capacity for withdrawal and deletion, and continued access for unrelated families. Interrupt the host and event stream. Verify bounded retries, the [display deadline](api.md#display-deadline) and offline reporting. Fail a migration or readiness check and confirm rollback preserves withdrawals and erasures.

Run the [isolated restore drill](security-verification.md#deployment-and-recovery) quarterly and before service release tags. Restore a backup from before a withdrawal and deletion, reconcile independent records and reject old authority. Keep sharing closed if reconciliation fails. Verify the 30-day backup limit and measure the 24-hour recovery point and four-hour recovery time objectives. Record re-pairing and history rebuild separately.

Include the [operations exercises](security-verification.md#operations-exercises) for affected releases. Check the final log output, metric labels and alert payloads for synthetic markers. Rehearse the [incident procedures](observability.md#incident-procedures) quarterly with an unavailable primary responder. Record detection, escalation, containment and safe recovery separately. Include only sanitized results in release evidence.

## Release decisions

Decide each scope independently. Exercise all affected products for a shared change. Keep unapproved capabilities disabled and verify they cannot be reached in the released configuration. Run the [privacy and distribution exercises](security-verification.md#privacy-and-distribution-exercises) for each affected path and retain [release evidence](privacy-and-publishing.md#release-evidence).

| Scope | Required evidence before enabling it |
| --- | --- |
| Local Android | Clean install and encrypted upgrade, no-account use, no SafeKin traffic in local mode, correct reports and all seven CSV datasets, private [export handoff](security-verification.md#visit-report-exports), print legibility, TalkBack, enlarged text and applicable [distribution checks](access-and-operations.md#release-boundary). The wearer can use it without a watch app or host. |
| Wear OS companion | [Watch release evidence](wear-os.md#release-evidence) for the signed pair, compatible versions, authorized pairing, reconnect, deduplication, erasure, accessible round-screen use, battery cost and possible relay disclosure. |
| Family sharing | Two-family isolation, verified pairing and keys, session and token checks, withdrawal, retention, accessible browser, protected delivery and recovery. Require independent application and cryptography review, remediation and retesting, distribution eligibility and the [production review](deployment.md#production-review) for the actual providers and transfers. |

### Evidence and defects

For each reproducible defect, capture a minimal synthetic case that fails before the fix and passes afterward. Keep the original failure visible. Investigate intermittent results using the seed, clock, execution order, worker state and isolated data. Reruns aid diagnosis. A successful retry alone cannot close a failure. Never weaken, disable or silently exclude a failing check.

For each release record the scope, commit, artifact digests, configuration and tool versions, scenario and control IDs, expected and observed results, date, reviewer, exclusions, open risks and remediation owner. Attach sanitized summaries of automated runs and manual observations. Keep credentials, keys, health records, exports, sensitive screenshots and payload traces out of CI artifacts and public reports. Route vulnerabilities through [private reporting](https://github.com/Bembaby/safekin/security/advisories/new).

The owner approves the exact artifacts after review. Rebuilds need fresh verification. Repeat affected checks after configuration changes. A build result alone grants no production access.
