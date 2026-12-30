# Android local database

[Android application](android.md) · [Processing](health-data.md) · [Architecture decisions](README.md#architecture-decisions) · [Interactive map](system-map.html) · [Import and sync](data-and-sync.md) · [Hosted PostgreSQL](database.md)

**Logical design and first implementation, December 15, 2026.** The phone owns the history. Each build stores one encrypted profile with a Keystore-wrapped key. Room exports the [physical schema](../../android/core/database/schemas/). The Local DB tab shows the broader target model, including optional hosted state. The local implementation combines some related fields and does not implement the hosted outbox. Validate migrations, performance and physical device behavior before release.

| Capability | Entities added | What can work independently |
| --- | ---: | --- |
| Offline phone | 13 | Import, manual entry, correction, daily results and reports without an account |
| Optional watch | 1 | Acknowledge a check-in without a SafeKin host |
| Optional publishing | 11 | Track approvals, encrypted deliveries and outstanding removals across restarts |

These 25 entities are grouped by capability. Add them with the corresponding [milestones](README.md#delivery-sequence). A local-only user needs no account, grant, destination or network request. The server has a [separate 13-table model](database.md#logical-model) with no copy of the phone's source records.

## Storage boundary

- Give each local wearer profile a separate Room 2 database in credential-encrypted app storage. Start with [SQLCipher for Android](https://github.com/sqlcipher/sqlcipher-android) and its Room 2 integration. Generate a random database key for each profile on that installation. Protect it with a dedicated [Android Keystore](https://developer.android.com/privacy-and-security/keystore) key. Keep the protected database key outside the database. Isolate it from [account, proof, signing and sharing keys](access-and-operations.md#key-separation). SQLCipher uses the unwrapped database key in the app process. A compromised, unlocked process may read the history.
- Wait for first unlock after restart. If the database key cannot be opened, preserve the store, stop affected work and offer recovery guidance. Never silently replace it. Exclude databases, sidecar files, keys, credentials, exports and queues from [cloud backup and device transfers](https://developer.android.com/identity/data/autobackup). Verify each supported transfer path separately.
- Keep entities, transactions and DAOs inside `:core:database`. Repositories map to domain models. Store ordinary display preferences in DataStore. Keep retention choices, checkpoints, consent and pending work in the protected database. WorkManager receives opaque references only. Keep identifiers, values and secrets out of diagnostics.
- Prefer integer primary keys for local joins. Use opaque random UUIDs for identities that must survive retries or cross an interface. Keep Health Connect identifiers, source metadata and local row IDs on the phone. A change of account cannot reassign a profile, database or queue.

## Offline entities

A child belongs to one parent on each named relationship unless stated otherwise. A parent can have zero or more children. Each listed unique key applies within one profile. Use [Room foreign keys](https://developer.android.com/reference/androidx/room/ForeignKey) with matching parent primary or unique keys. Enforce the store, recipient and destination together with the referenced identity wherever separate IDs could otherwise disagree.

### Imports and measurements

| Entity | Parent and identity | What must survive an update |
| --- | --- | --- |
| `LocalProfile` | One root per database. Stable local ID independent of sign-in. | Reporting zone, enabled imports, category retention rules, applied cutoffs and an optional wearer-managed [previous appointment date](visit-reports.md#reporting-periods). |
| `SourceStore` | LocalProfile owns each distinct source database or installation. Unique local store identity. | Maintain the same scope on token expiry. A confirmed new store gets its own scope. Reconcile uncertain continuity before combining history. |
| `DataSource` | SourceStore owns each writer. Unique store and writer identity. | Preserve the origin. Keep missing device and method metadata unknown. Distinct writers can report the same instant. |
| `ImportCheckpoint` | SourceStore owns at most one checkpoint per record type. | Initial page progress, changes token, equivalent readable interval, last attempt, successful reconciliation and latest observation. |
| `MeasurementRecord` | DataSource must match the store. Unique `(storeId, recordType, sourceRecordId)`. | Shared header with source version when supplied, local input version, instant or interval, original offsets, device, method, import time and quality. Retain original and canonical scalar or interval values and units where applicable, with the normalization version. |
| `MeasurementSample` | MeasurementRecord owns an ordered series. Unique `(recordId, sampleIndex)`. | Preserve actual timestamp, original and canonical values, units, normalization version and quality. Replace the entire series in one transaction. |
| `SleepSession` | Zero or one per matching MeasurementRecord. The record ID is both primary key and foreign key. | Preserve session-specific context and the parent interval independently of stage availability. |
| `SleepStage` | SleepSession owns its stages. Unique `(sessionId, stageIndex)`. | Keep stage type and start and end instants. Check positive intervals and containment. Flag gaps or conflicts without filling them. |

A synthetic series of 100 heart rate readings has one MeasurementRecord and 100 MeasurementSample rows. An update with 98 samples leaves 98 children. A repeated timestamp alone can never identify a duplicate. Validate type-specific children in the same transaction as their header. Cascade only to owned payloads or obsolete join rows after collecting the affected dates.

Use the [measurement contract](health-data.md#measurement-contract). Original and normalized fields share the same protection, correction and retention rules. Identical representations need only one stored value. Recompute from the original fields on a normalization rule change when still available. Keep independent quality flags and reasons. Never persist an unnecessary vendor payload.

Schema 3 adds an ordered `SampleRow` child of `RecordRow` for the [additional measurements](health-data.md#wearable-readings-on-the-phone) and nullable summaries for daily stage times and grouped readings. A point uses the same instant at both ends. Series preserve each sample time. Blood pressure keeps its second value in the same row and skin changes retain an optional baseline. The 2 to 3 migration leaves old fields and saved selections intact. Existing sleep summaries can recover a breakdown from retained intervals only while the session count, time, source and retention state still agree.

The new daily groups keep the latest value or actual pressure pair, count and descriptive statistics under **Daily summaries**. A single reading can therefore be visible as that day's result. Keep first and last observation times in the separate `sampleTimes` field in the same group order. The detail cutoff removes those times along with the raw points and interval data. Reopening a report after expiry must keep the timestamp fields blank. The phone explains the two choices before a retention change.

### Wearer input and daily results

| Entity | Parent and identity | What to keep |
| --- | --- | --- |
| `ManualEntry` | LocalProfile owns a stable entry UUID. | Keep a cuff reading's systolic and diastolic values together with original and canonical units and values, normalization version, time, method and context. Correct this entry only. |
| `JournalEntry` | LocalProfile owns a stable entry UUID. | Event time, entry time, context, symptoms and notes. Keep free text local. |
| `DayState` | LocalProfile owns one state per `(metric, reportingZone, localDate)`. | Monotonic input version, dirty status and last assigned summary revision. A day awaiting repair can have no result. |
| `DailySummary` | Zero or one current result per DayState, enforced by a unique day reference. | Typed result or explicit gap, units, coverage, quality reasons, method, source policy, rule versions, input version, local summary revision and calculation time. |
| `SummaryInput` | Joins DailySummary and MeasurementRecord. Unique `(summaryId, recordId)`. | Record the exact input version used for each known contributor. A record can affect multiple days. Look up affected results in either direction. |

Manual readings and journal entries supply separate report context. For sleep, select one writer, allocate sessions to the date they end and withhold unresolved overlaps. Keep session duration distinct from time asleep. Apply the [reporting zone and inclusion rules](data-and-sync.md#which-values-count).

Keep the [daily statistics](health-data.md#daily-rules) together as one logical result per day key. Preserve separate groups within the heart rate result for each comparable source, method and context. Never pool them into a single series. A retained summary can keep counts and elapsed spans without storing expired sample timestamps. Keep session times with the session. Do not duplicate symptom text in a daily result. Review physical field mappings with the Room schema.

For combined steps, use the [Health Connect aggregate](https://developer.android.com/health-and-fitness/health-connect/aggregate-data). Save the query interval, method, applicable source policy and available origins with the result. A phone can contribute. Never invent SummaryInput links or sum raw rows into the aggregate. Requery affected dates on correction and refresh visible dates to catch changes in source priority. An empty set of links cannot establish a zero. See [evidence A14, S07 to S10](../research/evidence.csv). [Physical device checks](../research/README.md#what-to-verify-on-the-actual-devices) remain open.

### Optional watch

| Entity | Parent and identity | Durable acknowledgement |
| --- | --- | --- |
| `CheckInEvent` | LocalProfile owns each event. Enforce uniqueness within a pairing for both event ID and sequence number. | Preserve original watch instant and offset, event kind and first phone receipt time. Commit the event and replay state together before acknowledging. Reject conflicting reuse. |

For the first trial, store one active binding and its [minimal replay state](wear-os.md#commit-and-recovery) with the encrypted LocalProfile. With one event in flight, keep the last committed sequence, ID and protected fingerprint through deletion or expiry of the corresponding mark. An identical retry gets the original acknowledgement while present or a removed outcome after erasure. Reject older sequences. Retiring the binding invalidates its requests and clears its replay state. Existing history can outlive pairing. This approach preserves the 25-entity design pending schema tests.

The [separate encrypted watch queue](wear-os.md#pairing-and-privacy) owns only pending marks. Release each item after its verified outcome. Explain the possible Google relay before pairing. The wearer can separately save a JournalEntry from the marked time on the phone. Do not automatically copy, export or cascade-delete an independent note.

## Optional publishing entities

Keep [versioned decisions](privacy-and-publishing.md#versioned-decisions) with the encrypted profile for local choices and with the applicable `SharingPolicy` or `Grant` revision for online choices. Preserve the original destination and request time in `PendingControl` until confirmation. Verify live permissions separately. Discard expired handoff state without keeping the exported content.

Only the phone's outgoing approvals belong here. A person viewing another wearer's data uses the [browser session](api.md#browser). Saved permission state is never sufficient authority to release a key.

### Approval and recipients

| Entity | Parent and identity | Constraint |
| --- | --- | --- |
| `SharingPolicy` | LocalProfile owns a destination identified by trusted host, owner account and upload generation. | One active destination. Store policy version, primary phone registration, reporting zone and status. Retain a retired destination while a control is pending. |
| `PolicyScope` | One metric and record kind per SharingPolicy version. | Approved dates, chosen retention and effective cutoff. Separate summaries from samples. Deny unspecified pairs. |
| `TrustedDevice` | LocalProfile pins a browser under its host, recipient account and device identity. | Keep verified public keys and verification state. A server directory change cannot replace an approved key. |
| `Grant` | SharingPolicy owns an outgoing grant identified by its host grant ID and version. | Record the intended recipient, status and expiry. Track a new version on approval changes. |
| `GrantScope` | One metric and kind per Grant version. | A date range can narrow publishing permission. It cannot enable a missing policy scope. |
| `GrantDevice` | Joins a Grant version and TrustedDevice. Unique per pair. | Match host and recipient on both sides. Removing one approval leaves unrelated grants intact. |

Versioned references must resolve to the exact approved version. Invalidate stale children atomically on replacement. Never redirect work to a new host, phone generation, account or recipient key. Check the [live authorization rules](access-and-operations.md#authorization-decisions) again on the server.

### Revisions and delivery

| Entity | Parent and identity | Constraint |
| --- | --- | --- |
| `PublicationState` | SharingPolicy owns each metric, kind and reporting date in its generation. Identify a specific revision by this tuple plus revision number. | One current revision per tuple. Preserve the highest assigned revision across deletion and lost responses. Track operation, acknowledgement and protected record key reference. Keep summary and sample sequences independent. |
| `KeyRelease` | Joins one exact PublicationState revision and one GrantDevice approval. Unique per pair. | Match destination, grant version and recipient. Record wrap status and protected envelope for that binding only. Invalidate obsolete releases. |
| `SyncOutbox` | SharingPolicy owns a delivery ID unique within the destination and generation. | Operation, policy version, immutable encrypted request, attempt state, next retry and acknowledgement. Never mutate bytes under a used delivery ID. |
| `OutboxItem` | Joins SyncOutbox and an exact PublicationState revision. Unique position per batch. | Preserve input order and per-item outcome. A key batch item also identifies its exact KeyRelease. Match destination and operation. |
| `PendingControl` | Belongs to the original SharingPolicy destination, keyed by an opaque action ID. | Durable restriction, revocation or removal with target, required version and confirmation state. Store no readings. Process ahead of publishing. |

Retain only the revision metadata needed for active references, retries and protection against stale writes. A superseded revision cannot issue new keys. A missing sharing key leaves a protected pending revision reference. Create an immutable batch only when encryption and current authorization succeed. An approved withdrawal must survive disabling publishing, local cleanup and an unreachable old host. Restrict deletion of referenced parents. A raw record or summary must never own a pending removal through a cascading foreign key.

## Transactions and repair

1. **Start a read.** Serialize imports per profile, store and type. Check read permission and the allowed interval. Capture a changes token for one type before paging. A [Health Connect deletion](https://developer.android.com/health-and-fitness/health-connect/sync-data) may supply only an ID.
2. **Commit one page.** Find the previous scoped record, interval and linked results before replacing or deleting it. Combine old and new affected dates, including the applicable sleep end dates. Increment each affected DayState input version, mark it dirty and invalidate its cached result, dependent links and stale delivery work. Save the record changes, affected states and checkpoint together. A failed transaction advances none of them. An exact replay leaves versions unchanged.
3. **Rebuild outside the write transaction.** Read the required inputs and versions consistently. Run source queries and calculations without holding a database write lock. Check the input and [rule versions](health-data.md#versioning-and-correction), selected writer, reporting zone and local retention at commit. A changed sharing policy affects only the delivery decision. Discard a stale result and leave newer work pending. Atomically save the current summary, known input links and eligible publication work. Show a gap while a day is dirty or unverifiable. Never publish an uncertain numeric result.
4. **Repair missing history.** Follow [token renewal and reconciliation](data-and-sync.md#local-import-and-repair). Reconcile only a fully readable, equivalent scope. An unresolved ID requires repair of potentially affected dates. Loss of permission suspends new reads, uploads and key releases for that metric. It leaves withdrawal available. Inaccessibility alone cannot establish deletion.
5. **Deliver after commit.** Recover pending work from the database on restart. Process controls first. Recheck the current destination, policy, permission and revision before sending. Apply [batch outcomes by position](api.md#concurrent-changes-and-delivery-retries) only to the referenced version. Before wrapping an acknowledged current revision, also check the local pin, live grant, scope, expiry and device. A delayed response cannot restore a cancelled approval. The host independently verifies registration, revision and server-side authorization. Only the phone can check its local pin and Health Connect permission.

**Synthetic correction.** Monday's combined step total of 5,200 was uploaded but the response was lost. A correction triggers a fresh aggregate of 4,800. Invalidate the first revision, deliver the higher revision under a new delivery ID if eligible and issue fresh wraps only after acknowledgement. A late receipt for 5,200 cannot authorize its key. If the original result is known to be invalid and cannot be replaced, queue an authenticated removal even if the original delivery outcome is unknown. Track it until confirmed.

## Local retention

Offer configurable retention by category on the phone. These starting choices are independent of the [hosted windows](database.md#rolling-windows). Shortening local history alone cannot revoke a caregiver, delete a hosted copy or recall a report.

| Category | Trial default | Cleanup rule |
| --- | --- | --- |
| Daily summaries, manual measurements, journal and symptoms, sleep sessions, acknowledged phone check-ins | Until the wearer deletes them | Support shorter choices per category. Respect source corrections, source deletions and explicit erasure. |
| Timed heart rate samples, detailed activity intervals, additional raw readings, sleep stages and their daily breakdowns | 12 calendar months | Remove expired detail and label it. Keep a still-valid session duration and separately retained daily statistics. A correction after expiry may invalidate a summary whose inputs can no longer be reconstructed. |
| Temporary report files | Through the handoff or controlled expiry | Revoke access and remove private staging files. Sweep abandoned files after interruption. |
| Pending deliveries | Until acknowledged, superseded, invalidated or withdrawn | Retire obsolete bytes and keys. Stalled retries remain visible. Never retain expired detail inside a queued payload. |
| Restrictions and removals | Until confirmed or explicitly resolved | Preserve the original destination and action independently of data cleanup. Explain unresolved remote access before a local wipe. |

Use the profile's reporting zone and calendar dates. Preview the first retained date, categories, affected reports and any pending sharing work before shortening history. For a 12-month choice on December 14, 2026, retain detail from December 14, 2025 onward. Use sample instants for timed readings and session end dates for stages. For cross-boundary activity, remove expired detail without inventing a partial count. Preserve only valid daily results. Persist each applied cutoff on LocalProfile, check it on reads, imports and retries, and clean in restartable batches. A longer choice cannot silently restore purged detail. A deliberate backfill requires confirmation and readable data. Publishing any of it requires separate consent.

**Routine expiry.** Mark summaries whose inputs have expired so the report can explain why full detail or recalculation is unavailable. When needed for later ID-only changes, keep a minimal MeasurementRecord header with its scoped ID and affected reporting dates or remaining links. For combined totals, these dates identify windows to query again without asserting a contribution. Remove original and normalized readings, precise times and unused provenance. Keep this sensitive index encrypted and drop it when no local or hosted result or outstanding repair needs it. Bound reimport by the cutoff. Never rebuild an old sample bundle from partial detail. Expiry alone leaves valid, separately authorized hosted results subject to their own windows.

**Source correction or deletion.** Invalidate dependent results even after detail expires. Recompute only when permitted and supported by sufficient inputs. Otherwise show the gap and withdraw any affected invalid publication.

**Explicit local erasure.** Clear selected values, affected cached results, associated links, staged copies and obsolete deliveries. Exclude erased history from automatic reimport. Show the separate remote removal choice. Follow [withdrawal and profile deletion](access-and-operations.md#withdrawal-and-deletion) for unresolved requests. Never claim that local cleanup erases a recipient's copy.

## Journal and report reads

[Decision 136](README.md) separates everyday browsing from report preparation. The overview reads daily results without materializing journal, cuff or watch rows. The [journal query](../../android/core/database/src/main/kotlin/dev/safekin/database/JournalQueries.kt) captures counts, ordered keys and the matching rows in one Room transaction. The phone shows up to ten notes and cuff readings and five watch marks at a time. It orders by event instant, with category and local identifier breaking ties. Each category's retention cutoff applies before counting and paging.

The journal offers the past year or all retained dates. The visit note picker queries only its selected dates, even if they precede the past year. It keeps choices across pages and clears them on a date edit. After a revision change the phone loads a new page and the report rechecks its inputs. A missing selected note stops preparation. A report over the manual entry limit needs a narrower selection. The same limit never blocks opening the phone store.

## Visit snapshot

On demand, read the selected dates, current results, coverage, input availability and wearer-selected context in one consistent snapshot. Use a bounded read transaction to capture the report inputs. Render the visit summary, detailed PDF and CSV from that same snapshot after releasing the transaction. Label the generation time and calculation version. A refresh creates a new snapshot. Follow the [comparison rules](data-and-sync.md#visit-report) and [snapshot consistency checks](visit-reports.md#one-immutable-snapshot) across large reads.

Recheck the selection and its inputs before [sharing or saving](visit-reports.md#file-handoff-and-privacy). Remove invalidated staging files. A temporary URI grant and a saved document have different lifetimes. No report table, automatic upload or permanent in-app archive in the first release. A saved external copy remains outside the database and its cleanup rules.

## Indexes and verification

Index child foreign keys and use the unique keys above. Start with `(recordType, startTime)`, `(recordId, measuredAt)`, reverse `(recordId, summaryId)` for SummaryInput, dirty status and date for DayState, grant and device lookups in both directions, and `(state, nextRetryAt)` for due work. Check query plans for interval overlaps, date ranges and removal paths before adding more indexes.

Export and version [Room schemas](https://developer.android.com/training/data-storage/room/migrating-db-versions). Use MigrationTestHelper for schema checks plus encrypted upgrade tests with the selected Room 2 and SQLCipher versions. Verify every supported upgrade path with populated synthetic data, foreign keys, indexes, cutoffs and outstanding work. Forbid destructive fallback. These are planned checks.

| Exercise | Required evidence |
| --- | --- |
| Isolation and availability | Test separate profile stores and keys, wrong keys, first unlock, a missing sharing key, backup and transfer exclusions and key loss. Confirm offline reporting without a SafeKin request. |
| Import and repair | Interrupt a page, retry a series, overlap two writers, move an interval across midnight, change priorities, delete by ID and race a slow worker. Include a 23-hour day, a 25-hour day and a zone rebuild. |
| Retention and reports | Interrupt cleanup and repeat it. Shorten, then lengthen a window. Reimport, correct and delete after expiry. Check retained sessions, unreproducible summaries, suppressed invalid results, consistent exports and cleanup after cancellation. |
| Delivery | Lose an acknowledgement, revoke offline, change hosts and retire a grant while keys are pending. Test an expired payload in a mixed batch. Rebuild only eligible items with a new ID. Ensure pending removals survive restart and cleanup. |
| Scale | Use 100,000, 1 million, 5 million and 10 million synthetic measurements with both series and intervals. Record encrypted database size, query plans, import, migration, cleanup and report latency, peak memory and battery impact on target phones. Set budgets from measurements. |
