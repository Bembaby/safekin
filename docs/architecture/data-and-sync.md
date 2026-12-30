# From an observation to a shared day

[Architecture](README.md) · [Android](android.md) · [Local database](android-database.md) · [Health data processing](health-data.md) · [REST API](api.md) · [Access and operations](access-and-operations.md) · [Development standards](../../CONTRIBUTING.md)

The phone owns the measurements. The server holds an encrypted, replaceable view of selected days. It can retain daily summaries and optional detailed sample bundles for different periods. Local import, publishing and each recipient's access are separate decisions. See [PostgreSQL relationships and retention](database.md).

## Local records

The [Android database](android-database.md#offline-entities) defines the local entities and their relationships. Run the same import and repair logic from manual refresh and [background work](android.md#background-work-and-consent).

| Record | Identity | Information to preserve |
| --- | --- | --- |
| Source record | Local wearer, source store, record type and source record ID | Writer, reported device and method, original and canonical values and units, normalization version, instants and original offsets, import time, source version when supplied and quality flags. A series owns its timed samples. |
| Manual entry | Local wearer and random entry ID | Measurement method, units, time and optional context. Corrections target the same entry. |
| Checkpoint | Local wearer, source store and record type | Initial read progress, opaque change token, readable interval, last attempt, last successful reconciliation and most recent measurement time. |
| Daily summary | Metric, reporting date and reporting zone within one local profile | Typed result or explicit gap, units, method, source policy, local input references, rule versions, quality reasons, input version, local summary revision and time calculated. |
| Detail bundle | Metric, reporting zone, date and sample revision | Selected time-stamped readings from a closed day. Preserve individual instants, offsets, units and quality inside the encrypted payload. |
| Delivery queue | Destination, upload policy generation and delivery ID | Record kind, policy version, immutable encrypted batch pending acknowledgement, attempt state and next eligible retry. |

The source store distinguishes a given Health Connect database from a new installation. A repeated import of one record replaces its series as a unit. Two distinct writers can report the same instant. Keep those records distinct. Preserve missing [device metadata](https://developer.android.com/health-and-fitness/health-connect/metadata) as unknown. A manual correction cannot silently rewrite a vendor measurement.

### Local import and repair

1. Check feature availability and individual read permissions. Show unavailable, permission needed, limited history, attempted, failed and up-to-date states separately from the data itself. Ask for background and extended history only when the wearer enables those features. [Android read limits](https://developer.android.com/health-and-fitness/health-connect/read-data)
2. Serialize imports per wearer, store and type. Capture a changes token **before** paging through initial history. Commit each page with its progress and the affected DayState rows. The [phone importer](../../android/core/data/src/main/kotlin/dev/safekin/data/Refresh.kt) rechecks permission after provider calls and before saving results. Resume a transient failure at the committed page. On a rejected continuation, start a fresh scan once. A second rejected continuation requires repair.
3. Replay changes from the captured token. Commit each page of upserts and ID-only deletions with the next token. Skip identical replays. For a change, look up the prior scoped record and SummaryInput links before mutation. Invalidate dates affected by either interval, increment input versions and block outdated deliveries. On deletion, remove the local value and dependent cached results. Keep only the identifiers and revision state needed to reconcile outstanding work. An unresolved deletion triggers reconciliation.
4. Recalculate affected days. Commit a new local result and any permitted work together. Until encryption is possible, keep only a reference to the pending revision in the protected store. Recheck eligibility before preparing a delivery. Check input and calculation versions so a calculation that raced a correction cannot clear the newer work. Exclude invalidated results from reports until repaired. Display an incomplete refresh explicitly.
5. When a token expires, take a fresh token, reread the currently authorized interval and reconcile it before replay. Only infer removal within a fully read, equivalent source and time scope. A lost permission, empty failed page or truncated history cannot prove deletion. Mark any unverifiable range and suppress comparisons there. [Android change tracking](https://developer.android.com/health-and-fitness/health-connect/sync-data)

Check current permissions before each new read and before delivery. When a metric loses permission, halt its imports, queued uploads and wrapped-key deliveries. Keep pending withdrawals eligible. Show what remains locally and on the host, with separate removal controls. If access returns, reconcile the source before offering to resume publication. Changing phone permissions cannot recall previous exports. See [withdrawal and deletion](access-and-operations.md#withdrawal-and-deletion).

[Routine local expiry](android-database.md#local-retention) may preserve a valid daily result with limited supporting detail. A later source correction or deletion invalidates that result. If the phone can no longer rebuild it, show a gap and request removal of any invalid hosted revision. The [transaction rules](android-database.md#transactions-and-repair) also cover a lost acknowledgement.

## Which values count

The [phone processing rules](health-data.md#daily-rules) define how to validate, normalize and reconcile each metric. Keep [quality indicators](health-data.md#quality-and-eligibility) independent. Further daily statistics and experimental analyses stay local. The trial column below limits what can be encrypted for the first sharing trial.

Use a wearer-selected IANA reporting zone, initially the phone's zone. A day begins at local midnight and ends just before the next local midnight. Construct both boundaries separately so the interval can span 23 or 25 hours. Keep original offsets for travel and repeated clock times. A zone change requires an explicit rebuild. Retire the old upload generation before publishing days in the new zone.

| Metric | Local interpretation | First trial |
| --- | --- | --- |
| Steps | Use Health Connect's [activity aggregate](https://developer.android.com/health-and-fitness/health-connect/aggregate-data) for the reporting day. Identify it as combined. A phone can contribute. Check the source mix at setup. Refresh visible totals to catch possible priority changes. Never add the raw rows to the aggregate. | Whole steps for a closed day |
| Sleep session duration | Select one writer. Assign a [sleep session](https://developer.android.com/reference/androidx/health/connect/client/records/SleepSessionRecord) to the date it ends, including naps. Sum nonoverlapping session spans. Flag unresolved overlaps and withhold the total. Label the result as time in recorded sessions, which may include awake time. | Whole seconds in sessions ending that day |
| Heart rate | Show timed samples in bpm with minimum, maximum, median, count and span per comparable source, method and context. Separate exercise and resting records where the source supports it. Three samples over 14 hours do not establish 14 hours of wear. | Local only in the first trial. Synthetic example for detailed sync. |
| Cuff reading | Keep systolic and diastolic together in mmHg, measured time, source and known context. Label manual entry. | Local only |
| Notes and check-ins | Preserve [wearer-marked time, offset and phone receipt time](wear-os.md#delivery-contract). Keep journal text separate. A mark or its absence cannot establish health status. | Local only |

Zero is valid only when reported. Missing, inaccessible, provisional and conflicting values stay distinct. A completed calendar day does not prove continuous wear. Avoid publishing a numeric total for a known incomplete day. Record unknown wear coverage even when a valid reported total exists. See [evidence entries A33 and S07 to S09](../research/evidence.csv).

**Planned sample support.** Only enable a metric after confirming its actual data shape, source, permissions, distribution eligibility and size limits. For example, a synthetic heart rate day can carry irregularly spaced readings and a separately computed summary. Keep observations at their actual times and show missing intervals. Neither a day of samples nor a daily result implies continuous wear. The phone computes the summary before upload. Deleting expired samples never triggers server-side recomputation. If the source itself is corrected or deleted, recompute or withdraw each affected result independently within its own window.

### Visit report

The default [on-demand comparison](health-data.md#historical-comparisons) uses the last seven closed days and the preceding 28 days. These are display defaults, with no diagnostic meaning. Show the selected dates, device or source change, latest successful import, included days over possible days and the reason for each exclusion. Use the median of eligible comparable daily values. For even counts, take the mean of the middle two before display rounding.

As a conservative display rule, require at least 5 of 7 and 20 of 28 comparable days for the default change calculation. For custom windows require at least 70 percent of each window and at least two values per window. Suppress a comparison across an unresolved source, method or incompatible rule change. If the earlier median is zero, show only the absolute difference. Leave the underlying observations visible when a comparison is withheld. Revisit these product defaults after usability testing.

At initial setup the 35-day comparison can exceed the [default 30-day pre-grant history](https://developer.android.com/health-and-fitness/health-connect/read-data). Show the actual coverage. Count a partial boundary day only if its completeness is established. Keep both windows fixed and apply the same thresholds when older history is unavailable.

Use the same [on-demand local snapshot](android-database.md#visit-snapshot) for the visit summary, detailed PDF and CSV. Include a generation time, calculation version and any limits from expired detail. Follow the [wearer-only handoff rules](visit-reports.md#file-handoff-and-privacy). The [seven CSV datasets](visit-reports.md#csv-datasets) use typed fields and controlled labels. Exclude unrestricted text and patient identifiers even when the PDF includes selected notes. The synthetic [visit example](../research/README.md) yields 5,200 versus 3,900 steps, a decrease of 1,300 or 25 percent. A recent window with only four usable days must withhold the change. See [synthetic inputs and expected results](health-data.md#synthetic-acceptance-cases).

## Publishing to Spring Boot

Follow the [Android route inventory and limits](api.md#android) and [concurrency rules](api.md#concurrent-changes-and-delivery-retries). Resolve wearer identity from the authenticated account and active registration. Never trust an arbitrary subject supplied by a mobile client.

Route invitation creation, redemption, approval and revocation through `sharing`. It also coordinates the owner's web commands. The `access` module stores the policy and grant state. The `sync` module accepts encrypted batches and key envelopes only after checking the current policy and, for each key delivery, the intended grant and device. The two paths share the same policy lock.

**Compatibility.** An older summary request without a kind is summary-only. Reject mismatched routes, unknown kinds and ambiguous scopes. Policy updates from an older client cannot reset retention choices or enable detail. Require a current policy version and a client that understands both kinds before changing either window. An owner can still stop all publishing.

### Encrypted delivery

The [local delivery queue](android-database.md#revisions-and-delivery) sends a random delivery ID, registration, policy generation and version, and ordered changes. The server sees the operation, format version, metric, kind (summary or samples), reporting date, zone and revision. The [enrolled endpoints](access-and-operations.md#end-to-end-encryption) alone may read the values, units, quality, calculation version and source category. Precise times and individual readings are confined to the encrypted sample bundle. Exclude free text, device identifiers and vendor source records from both kinds. The host checks identity, scope, bounds and revision. Endpoints check individual observations.

Use one complete encrypted day per detail request. Check the encoded request size before queueing. If the bundle exceeds the trial ceiling, retain it locally, show that the detail is unavailable and keep eligible summaries working. A prior invalid detailed revision requires an authenticated withdrawal even when its replacement cannot be sent. Validate a larger or segmented transport separately before enabling dense streams.

The browser verifies the phone signature against the [independently pinned key](access-and-operations.md#adding-a-caregiver). Bind each encrypted record to the host, wearer, phone generation, format, metric, record kind, day, zone, operation and revision. Authenticate corrections and deletions as well. Use separate signing keys for record authenticity and API device proof. The phone encrypts once per new revision and preserves the exact bytes for retries. The summary and sample bundle have independent keys and revisions. A correction replaces the affected kind with a new key and revision. Never use a public digest of a guessable measurement as an identifier or receipt.

After the encrypted record is acknowledged, the phone can send each approved browser a wrapped key bound to that record, recipient key and grant version. This also supports newly approved access to prior days while the phone retains the keys. Check the locally pinned recipient key, grant scope, expiry and current permission before queuing and sending. A directory update cannot replace the pinned key. Follow the [key separation rules](access-and-operations.md#key-separation). At the server, lock the same policy and check current record kind, current retention window, grant, scope, device, expiry and record revision atomically before accepting a wrap. Apply the same limits and replay rules as summary batches. An exact duplicate is harmless. Reject conflicting bytes for an existing binding. Remove superseded wraps on update, withdrawal, expiry or deletion.

An absent wrap means access is pending or unavailable. Never show a zero or fall back to plaintext. The browser verifies the phone and bound context before displaying a value. Reject unknown versions, substitutions and revisions older than the latest verified state. A new browser cannot detect all omissions or replay from a compromised host without an independently trusted checkpoint. Review first-pair synchronization and freshness evidence before launch.

Use [three time labels](dashboard.md#three-time-labels) for the latest covered reporting day, the host's last accepted change to this view and the browser's last successful access check. A delayed key can unlock an earlier day. It cannot advance the measurement date. A replayed receipt advances none of these times. Leave the cause of a gap unknown unless supported by the authorized data. Keep phone import status local.

### Browser access

Spring MVC serves a separate same-origin JSON interface for the React dashboard under `/dashboard/api/v1/`. Use the [browser session](access-and-operations.md#accounts-and-authorization) exclusively. A recipient can redeem an invitation, list incoming grants and request a date range for one authorized grant. Pending invitations expose no measurements. Keep the wearer's controls on separate owner-authorized routes, including for a person using both views in one session. A browser session cannot call the phone upload API. See the [browser routes](api.md#browser).

Treat a grant identifier as a lookup key. Derive the wearer from the active grant bound to the signed-in recipient and verified browser device. Request one record kind at a time. Intersect the exact metric and kind permission, publishing policy, [rolling window](database.md#rolling-windows) and requested dates before querying. Apply the same conditions to key retrieval, counts and freshness. A summary grant alone never authorizes sample queries. Return only scoped ciphertext, that device's wrapped keys and permitted metadata. Deny unavailable and unrelated grants consistently. Clear old results on a wearer change, logout, expiry or denial, including results from requests still in flight.

Apply the same checks to [SSE and fallback polling](api.md#dashboard-updates). The stream carries only a request to refresh. A correction to an older day or a newly delivered key can change an authorized view without changing its latest date. Suppress hints and marker changes for anything outside that view. Keep the [display deadline](api.md#display-deadline) separate from record changes. Rechecking access alone cannot change a marker or advance the last delivery.

### One transaction per batch

1. Authenticate and lock the wearer's current upload policy. Verify registration, generation, policy version, allowed metric and kind pairs, date bounds and closed days. Check the effective retention window before consulting any receipt, even for retries, delayed key deliveries and corrections. For key deliveries also check the current recipient, grant version, device and record revision before replay. A stale client must reconcile policy and rebuild only still-eligible work.
2. Identify a receipt by wearer, generation and delivery ID. Compare the operation, target and a digest of the exact request bytes. Within the seven-day receipt lifetime, an identical replay returns the original acknowledgement and a reused ID with different content is a conflict. After expiry, per-key revisions still protect the data. Issue a fresh delivery ID for a newly assembled batch.
3. Enforce uniqueness on wearer, generation, metric, record kind and date. A higher revision replaces the current state. Equal revisions with identical encrypted record bytes are harmless. Equal revisions with different bytes conflict. A lower revision is acknowledged as stale and cannot overwrite newer data.
4. A deletion removes the value and retains the latest revision as a tombstone while the key remains publishable. If a previously shared value becomes invalid, withdraw it even when its replacement cannot be computed. A later valid correction requires a higher revision.
5. Commit history, receipt and minimal audit event together. Respond only after commit with counts of applied, duplicate and stale changes plus an outcome for each input index. A receipt alone never proves that a revision can still receive a wrapped key. Reject a malformed or conflicting batch as a whole. Scopes can narrow during retries, so recheck before sending and discard obsolete queue entries.

Follow the [HTTP error and retry rules](api.md#http-responses). Reconcile policy conflicts before rebuilding a delivery. A failed mobile upload never blocks local imports.

### Replay exercise

Use one synthetic wearer, one paired browser, one day and the steps metric. Verify delivery and encrypted state against PostgreSQL. Only the test endpoints can verify the decrypted numbers.

| Action | Expected server state |
| --- | --- |
| Encrypt revision 1 with 5,200 steps and lose the response | One ciphertext row and one committed receipt |
| Replay identical delivery | Same acknowledgement and one row |
| Alter the body but keep the delivery ID | Conflict and unchanged history |
| Send revision 2 with 3,900 steps under a fresh ID | One current ciphertext, old wraps removed. Only the paired client can verify 3,900 after the new wrap arrives. |
| Delete at revision 3, then resend revision 2 under another ID | No value. Revision 3 prevents resurrection. |
| Withdraw publishing, then replay a previously accepted delivery | Access denied before consulting the old receipt |
