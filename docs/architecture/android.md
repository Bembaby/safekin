# Android application architecture

Three [phone installations](../../TESTING.md) exercise the [five destinations](ui-and-accessibility.md#phone-navigation-and-setup). SafeKin Lab reads a packaged fixture. SafeKin Local and [SafeKin Private](../verification/private-phone.md) can request per-category Health Connect reads after a disclosure. Each has its own application ID, local encryption keys and preferences. None can upload to Spring. A separate test-only writer inserts fictional measurements on the dedicated emulator. Do not install it on a personal phone. The only code that both reads Health Connect and reaches Spring is the emulator-only [Health Sender](family-trial.md#approved-health-connect-days-on-the-emulator), a separate application that refuses to run on a physical device.

SafeKin Private has two non-debuggable choices. Both compile the same Health Connect adapter and privacy screen. Only the private APKs use the dedicated local signer. The build suppresses WorkManager's unused network-state and foreground-service permissions, foreground service and diagnostics receiver. CI inspects both unsigned phone choices and the unsigned watch APK. The [workstation build](../../android/Build-PrivatePhone.ps1) additionally checks the signed file, pinned certificate and alignment. An APK update must keep the same signer. Neither private choice has an export recipient or family login.

The current private phone manifests declare 26 measurement permissions for [28 categories](health-data.md#wearable-readings-on-the-phone) plus two optional reads for older history and background access. Android shares two permissions between categories. SafeKin requires a separate in-app choice for every category, even if Android already grants access. The package checks verify the exact set of reads, wake lock, boot completion and private receiver permission. The earlier signed phone versions have their own five-read allowlist. The Play build keeps three foreground reads and excludes the extra choices.

| Private build | Role and boundary |
| --- | --- |
| `:phone:assembleDevicePilot` | Standalone version 3. No Play services wearable SDK, listener, biometric prompt or watch setup. |
| `:phone:assemblePairedPilot` | Version 4 can update version 3 in place. Adds the Wear request listener, capability and local authentication. No Health Connect grant is needed to pair. |
| `:wear:assemblePilot` | Non-standalone version 5 for the watch. No sensor, Health Connect, database, direct internet or family client access. A protected queue holds pending taps. |

The two companion packages share the application ID and signing certificate across devices. The [pair checks](../verification/private-pair.md) verify role, permissions, listener scope, packaged code and signature. The `pairedDebug` instrumented phone uses the separate `dev.safekin.local.paircheck` ID. The release transport library has no virtual cable. Only the Lab phone source set contains the emulator's approval shortcut.

[Architecture decisions](README.md#architecture-decisions) · [System map](system-map.html) · [Health data processing](health-data.md) · [Import and sync](data-and-sync.md) · [Visit reports and exports](visit-reports.md) · [Security](access-and-operations.md) · [Device evidence](../research/README.md)

**Approved design, before implementation.** A wearer can open SafeKin in airplane mode, inspect previously imported records and prepare a visit report. This path requires no SafeKin account, watch app or server. The phone owns the history and calculations. Build that path first and develop the [Spring Boot contract](api.md) independently with synthetic records.

## Application boundaries

Use modular Clean Architecture with MVVM and [unidirectional data flow](https://developer.android.com/topic/architecture/recommendations). Compose sends actions to a screen ViewModel. The ViewModel calls domain use cases and exposes immutable UI state through StateFlow. Repositories expose Flow from local storage. Collect state with the UI lifecycle and use structured Kotlin coroutines with cancellation. A slow network request must never block the local read path.

Use Material 3, Navigation Compose and [Hilt](https://developer.android.com/training/dependency-injection/hilt-android) for the phone. Inject repositories, a clock and schedulers. Keep health values, credentials and keys out of navigation arguments, saved UI state and logs. Pass a local identifier and reload protected state after recreation. Distinguish loading, empty, incomplete, unavailable, permission needed, stale and failed states.

Start with Android 9 (API 28) as the **phone minimum to test**. Choose the compile and Play target SDKs separately at build time. [Health Connect availability](https://developer.android.com/health-and-fitness/health-connect/get-started) also depends on the installed provider, features and permissions. If unavailable, explain the missing capability and keep saved history, manual entry and reporting usable. Verify watch compatibility separately.

### Module plan

One Android Gradle build under `android/` uses the Kotlin DSL, a checked-in wrapper and a version catalog. Keep it independent from the backend build. Add modules with their first deliverable. Start with these five.

| Module | Responsibility and dependencies |
| --- | --- |
| `:phone` | Application entry point, navigation, Hilt bindings, permission UI, scheduling and initial screens. Wire implementations here. Screen logic uses domain interfaces. |
| `:core:domain` | Pure Kotlin models, repository interfaces, use cases, [measurement rules and comparisons](health-data.md#processing-path). No Android, database, UI or HTTP dependencies. |
| `:core:database` | Encrypted Room store, entities, DAOs, transactions, schema exports and migrations. Keep the local database key protected from the first build. |
| `:core:healthconnect` | Provider checks, permission queries, paged reads, changes and aggregation. Keep SDK types inside the adapter. |
| `:core:data` | Implement domain repositories using the database and Health Connect adapters. Map typed observations, coordinate validation, normalization and reconciliation, save checkpoints and invalidate affected days. |

Add the remaining boundaries incrementally. Move shared behavior out of the initial modules when the corresponding feature arrives.

| Module | Responsibility |
| --- | --- |
| `:core:security` | Key protection, phone identity, proof, signing, encryption and wrapping behind purpose-specific interfaces. |
| `:core:network` | Optional Android API client using Retrofit, OkHttp and Kotlinx Serialization. Isolate wire DTOs. Evaluate AppAuth for Android against Keycloak, system-browser redirects, PKCE and token rotation before adoption. |
| `:core:sync` | Coordinate policy changes, retries, encrypted deliveries and withdrawals through domain interfaces. The local store owns durable work. |
| `:core:designsystem` | The [palette, typefaces, icon and basic controls](ui-and-accessibility.md#visual-language) shared by the phone and test sender. The watch uses only the palette, typefaces and icon. Holds no records and depends on no other module. |
| `:core:testing` | Keep synthetic records, fake adapters and clocks in test dependencies. |
| `:feature:onboarding` · `:feature:overview` · `:feature:history` | Setup, permissions, latest data, gaps and historical detail. |
| `:feature:journal` · `:feature:reports` | Manual measurements, notes, report templates, preview, independent PDF and CSV renderers and wearer-controlled export. |
| `:feature:sharing` · `:feature:settings` | Host selection, pairing, grants, privacy, storage and preferences. |
| `:wear` · `:checkin-contract` | Separate Wear OS application and the versioned event and acknowledgement format shared with the phone. |

Features depend on domain interfaces and shared UI. They never import each other, Room DAOs, Health Connect clients or network services. Core modules cannot depend on features. Keep the dependency graph acyclic. Neither app imports the other app's implementation. Check these boundaries in CI.

## Sources and local history

Use the [seven processing stages](health-data.md#processing-path) inside the existing modules. Keep original values and units with the normalized meaning and rule version. Treat reported data, import status and eligibility for comparison separately. An issue in one metric must leave unrelated types and previously valid history available.

Start with read-only Health Connect access plus manual entry. Samsung documents a [watch to Samsung Health to Health Connect path](https://developer.samsung.com/health/health-connect-faq.html) with variable timing. The paired Galaxy Watch Ultra's exported types, granularity and latency remain **unverified**. Follow the [physical device exercise](../research/README.md#what-to-verify-on-the-actual-devices) and evidence entries [S01 to S09 and S23](../research/evidence.csv).

| Source | Initial treatment |
| --- | --- |
| Steps | Use the [Health Connect aggregate](https://developer.android.com/health-and-fitness/health-connect/aggregate-data) for combined totals. A [phone can contribute steps](https://developer.android.com/health-and-fitness/health-connect/features/steps). Check for a source change at setup. Refresh visible days to catch possible priority changes. |
| Sleep | Preserve sessions and any available stages separately. Apply the [single-writer session rules](data-and-sync.md#which-values-count). Session duration may include awake time. |
| Heart rate | Keep timed samples and [daily statistics](health-data.md#daily-rules) per comparable source, method and context. A sample minimum cannot establish resting heart rate. Sparse samples cannot establish wear time. |
| Cuff readings and symptoms | Label manual entries with method, time and context. Keep them local. |
| Oxygen, HRV, skin temperature and ECG | Verify availability, method and granularity before adding an importer. Preserve an existing ECG report workflow where available. |

Use additional adapters only for a verified gap. Evaluate Wear OS Health Services and the two Samsung SDKs separately, including device support, battery cost and [distribution requirements](../research/README.md#what-the-galaxy-watch-ultra-can-contribute). Keep direct sensor collection outside the initial release.

### Local data model

Follow the [approved local database design](android-database.md) and the Local DB tab of the [system map](system-map.html). Each local profile has its own Room 2 database, encrypted with SQLCipher and a dedicated installation-specific key protected by Android Keystore. Reserve DataStore for ordinary preferences. Test encrypted migrations and key loss. Never use destructive fallback.

Start with 13 offline entities. A measurement header owns typed detail. DayState tracks each day that needs repair, even when it has no summary. SummaryInput links only known contributors. Manual entries and journal records stay independent. Add CheckInEvent with Wear OS and the [11 publishing entities](android-database.md#optional-publishing-entities) with hosted sync.

[Local retention](android-database.md#local-retention) is configurable by category. Start with 12 months of heart rate samples, detailed activity intervals and sleep stages. Keep daily results, manual readings, journal, sleep sessions and phone check-ins until deleted by default. Retiring detail must preserve outstanding withdrawal requests.

## Background work and consent

The current phone uses unique WorkManager jobs for refresh, reconciliation and retention. Selecting a new measurement imports that category. A standard refresh covers 29 closed days and today. Longer history requires its own grant. The overview labels today's available measurements separately from closed-day comparisons. An empty day remains a gap.

After opt-in, schedule refresh after 30 minutes and reconciliation after a day. Neither runs immediately after the foreground import. Both require adequate battery and storage. Cleanup remains independent. Reevaluate permission changes on return to the app, at job execution and around each Health Connect call. A routine background update recalculates changed dates and dates from the start of the previous successful attempt through today in the reporting zone. Starting a scan, recovering from an interruption, explicit manual refresh and daily reconciliation recheck the whole requested window. This bounds routine work without losing late corrections or leaving yesterday provisional overnight. A change in step priority alone may wait for a full recheck. See [WorkManager constraints](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work).

Local-only operation is the default. Offer a visible refresh on opening and a manual refresh at any time. Request read permissions per enabled type. Ask separately for older history, background reads, online publishing and each caregiver grant. Recheck feature availability and permissions at use time. On denial or mid-read revocation, stop affected work and explain what the wearer can change.

Switching an import off or erasing the local profile can leave its Android permission in place. Enabling that import again always displays its in-app purpose and stop instructions. **Enable** confirms a read for which Android already allows access. **Continue** leads to the system request if access is missing. **Cancel** leaves the local choice off. A retained Android permission alone cannot activate imports.

Use one serialized import path per wearer, store and record type for interactive and scheduled refresh. Follow the [checkpoint and repair algorithm](data-and-sync.md#local-import-and-repair). Commit each page, its progress and affected dates together. Save calculated results and eligible delivery work atomically. If the local store is usable but a sharing key is unavailable, commit the local result and mark the authorized revision for later encryption. Recheck current consent before preparing immutable delivery bytes. Recover pending work from the database after process death. Pass only opaque work references to WorkManager.

| Planned worker | Trigger and behavior |
| --- | --- |
| `HealthImportWorker` | With supported and granted [background access](https://developer.android.com/health-and-fitness/health-connect/read-data), try every 30 minutes. Local reads require no SafeKin network connection. |
| `ReconciliationWorker` | Daily when permitted and after invalid tokens or inconsistencies. Reconcile only an equivalently readable interval. Defer restricted reads to foreground refresh. |
| `SummaryWorker` | Recompute affected days after imports, corrections, deletions or rule changes. Recheck the input and rule versions before committing. Refresh context after a manual edit. |
| `UploadWorker` | When online publishing is enabled and connectivity returns, send only eligible encrypted deliveries. Preserve exact bytes and delivery IDs on retry. |
| `KeyDeliveryWorker` | After record acknowledgement, verify the current record revision, local approval, live grant, browser key, scope and expiry before delivering a wrapped key. |
| `WithdrawalWorker` | Prioritize pending restrictions, revocations and removals ahead of uploads on reconnection. A blocked health read must not prevent withdrawal. |
| `CleanupWorker` | Apply local category cutoffs in restartable batches. Remove expired detail, temporary reports and obsolete payloads. Preserve valid summaries, minimal links needed for repair, pending withdrawals and eligible corrections. |

Use unique, bounded, idempotent work with cancellation and [retry rules](api.md#http-responses). Separate import and delivery failures. [WorkManager timing](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work) is approximate. Neither a 30-minute request nor a browser refresh guarantees an update from the watch.

### Security during unattended work

- After restart, wait for [first unlock](https://developer.android.com/privacy-and-security/direct-boot). Keep private records in credential-encrypted storage. If a required key remains unavailable, pause that operation until authorized. Never fall back to plaintext.
- Allow background processing only within existing permissions and verified device approvals. Require [fresh interactive authentication](access-and-operations.md#session-limits) for pairing, replacement, expanded access, longer retention and account deletion. A worker cannot approve its own request.
- On loss of a metric permission, stop new reads, queued uploads and key deliveries for that metric. Distinguish permission loss from deletion. Explain what remains locally and remotely. Offer [withdrawal controls](access-and-operations.md#withdrawal-and-deletion) and reconcile before resuming.
- Keep the latest observation, last successful phone import, last host acknowledgement and last browser refresh distinct. Show attempts and failures separately. Keep import activity local. The browser shows only permitted coverage, delivery metadata and its own refresh time.
- The first remote trial covers daily steps and sleep session duration only. Use synthetic fixtures until [hosted security checks](security-verification.md) and [Google Play transfer review](access-and-operations.md#release-boundary) pass. The local app can ship independently after its own checks.

## Visit reports

Follow the [wearer-only reporting workflow](visit-reports.md). Choose a template, period, sections and individual notes. Resolve [historical comparisons](health-data.md#historical-comparisons) once. Build the phone view, printable PDF and structured CSV from [one immutable snapshot](visit-reports.md#one-immutable-snapshot). Renderers never query the source or recalculate results.

Showing the screen needs no shared file. The wearer must preview the exact selection before [temporary read access or permanent saving](visit-reports.md#file-handoff-and-privacy). Discard stale previews. SafeKin never automatically uploads or archives reports.

The default comparison needs 35 closed days for complete coverage. [Default Health Connect history](https://developer.android.com/health-and-fitness/health-connect/read-data) can reach only 30 days before the first permission grant for other apps' records. Show the earliest usable date immediately. Offer extended history where available and apply the [existing coverage rules](data-and-sync.md#visit-report) even when the full range is unavailable. Never substitute zero for a gap.

## Watch companion

The [Wear OS companion](wear-os.md) is optional after the offline phone check. The Wear Compose Material 3 action **Mark this moment** saves a time in an encrypted watch queue. Keep it pending through disconnects and restarts. The wearer can add separate context later on the phone. Keep marks out of hosted sync and emergency workflows.

Use [MessageClient requests](wear-os.md#delivery-contract) to target the approved installation. Disclose the possible Google relay before pairing. Authenticate both devices and bind one phone profile. Commit a unique event and replay state together before confirming. A verified response retires only its matching pending item. Follow [commit and recovery](wear-os.md#commit-and-recovery) after a lost response, deletion or unlink. The phone can accept a mark without a SafeKin server or a Health Connect grant.

## Privacy controls

Put the [privacy center](privacy-and-publishing.md#privacy-center) in Settings. Explain US adult eligibility before setup. Show the applicable notice and permission rationale offline. Ask for each [choice](privacy-and-publishing.md#consent-decisions) in context. Keep permission denial, source removal, local erasure, remote withdrawal and external file copies distinct. Avoid bundling the hosted enrollment flow into a local release. Check the [signed phone and watch artifacts](privacy-and-publishing.md#google-play-submission) separately.


## Local diagnostics

Follow the [client diagnostic rules](observability.md#client-diagnostics). Keep sanitized errors, import and database status local. On the watch expose only check-in delivery status and its own sanitized errors. The wearer can review and explicitly share a minimal diagnostic file from the phone. Keep it outside report files, automatic transfers, scheduled sync and hosted storage. Exercise cancellation, destination isolation, expiry and cleanup after restart.

## Acceptance exercises

Use synthetic records and an injected clock. These checks describe work to run once the application exists.

| Exercise | Expected result |
| --- | --- |
| Offline first launch and return | With no account or host, enter a manual reading. With a prior import, reopen in airplane mode and reproduce the [sample report](../research/README.md). Confirm no SafeKin network requests. |
| Visit report and files | Run the [report exercises](visit-reports.md#acceptance-evidence) with stale inputs, yearly histories, A4 and US Letter pages, restricted file access, failed saves and cleanup after a restart. |
| Measurement rules | Reproduce the [synthetic results](health-data.md#synthetic-acceptance-cases) with a fixed clock and fake adapters. Test combined steps at onboarding, mixed heart rate sources, overlapping sleep, conversion and rule upgrades. |
| Limited history | Keep both periods fixed. With comparable sources, five usable days of seven and 20 of 28 meet the coverage rule. Test four of seven and 19 of 28 separately. Either shortfall must suppress the comparison while leaving usable observations visible. |
| Repair after interruption | Interrupt a page, replay an ID, move a record across midnight and delete by ID. Check both affected days, distinct writers, source priorities, time changes and stale calculation rejection. |
| Permission or device change | Test absent provider, restricted history, background denial, permission loss during work, reinstall, first unlock and missing keys. Withhold a sharing key while leaving the database key available. Verify offline reports still open and no unencrypted transfer occurs. |
| Server outage | Keep importing while the host is unavailable. Restart between commit and scheduling. On reconnect, apply withdrawal before delivery. Verify the [replay exercise](data-and-sync.md#replay-exercise) and discard obsolete wraps. |
| Local cleanup | Run the [database exercises](android-database.md#indexes-and-verification). Test source deletion after detail expiry, a late receipt, a pending withdrawal and the same local report with sharing disabled. |
| Watch disconnect | Exercise the [Wear OS acceptance cases](wear-os.md#release-evidence), including offline capture, process death, a lost acknowledgement, replay after erasure and an unauthorized replacement phone. |
| Privacy and accessibility | Test migrations, backup exclusion, export permissions and cleanup. With TalkBack and enlarged text, find the last import, preview a report and stop sharing. Check round-screen targets and one-handed use. |
