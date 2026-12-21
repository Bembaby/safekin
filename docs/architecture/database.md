# PostgreSQL relationships and retention

[Architecture](README.md) · [Delivery contract](data-and-sync.md) · [Access and deletion](access-and-operations.md) · [Security checks](security-verification.md#retention-and-detail)

**Decision, December 14, 2026.** Keep longer-term daily summaries and optional shorter-term detail. Wearers choose the remote window for each kind within the selected host's limits. The phone remains the source of truth. The layout, limits and example durations below are proposals for review before implementation.

Use separate application and Keycloak databases and dedicated runtime roles. Run Flyway under a separate migration identity. Inventory snapshots, transaction logs and restored copies for both databases under [backup and recovery](deployment.md#backup-and-recovery). A database restore must never reinstate permission to publish or read.

## Two kinds of history

| Kind | Encrypted contents for one metric and reporting day | Proposed starting setting |
| --- | --- | --- |
| Summary | Phone-calculated daily result, unit, quality, source category and calculation version | Offer 90 closed days when the wearer opts into summaries |
| Samples | A bounded collection of approved readings with individual timestamps, offsets, units, source categories and quality | Off by default. Offer 30 closed days when explicitly enabled |

Both kinds start off. The host publishes supported metrics, maximum days for each kind and payload limits before enrollment. Offer only valid combinations. Display the actual dates, operator, affected recipients and deletion schedule before confirmation. The wearer can select fewer days, disable either kind or choose longer periods within host limits. A year is possible only if the host offers it. No hosted setting changes the local history or report.

Upload permission and recipient permission are independent. A grant carries explicit metric and kind pairs, each with its own date range. Granting a daily summary never reveals the samples behind it. Sharing samples never creates a summary scope. A recipient can infer trends from samples they receive, so explain that before approval. Review each metric separately. Keep the first trial limited to the existing summary scopes.

## Logical model

Use one SafeKin database and a separate identity-provider database. Five schemas own 13 proposed tables. The sharing module coordinates transactions and the dashboard requests scoped results. Neither needs its own copy of the data. Flyway owns the schema history. Modules exchange identifiers through their public interfaces and keep JPA entities internal.

| Table | Relationship and invariant |
| --- | --- |
| `identity.accounts` | One internal ID per unique Keycloak issuer and subject. An account can appear on either side of a grant. |
| `identity.phone_registrations` | Many registrations per account over time, at most one active primary phone per wearer. Bind separate public keys for device proof and record signatures. |
| `identity.browser_devices` | A recipient can have multiple browsers. Keep distinct public keys for proof and receiving wrapped keys. Require fresh pairing on replacement. |
| `access.upload_policies` | One current policy per publishing wearer. Bind the active phone, generation, zone, policy version, chosen windows and earliest permitted days. Serialize changes and deliveries on this row. |
| `access.policy_metrics` | One authorized metric and record kind per policy entry, with date bounds. Exclude unspecified pairs. |
| `access.invitations` | Single-use invitation digest, owner, proposed scope, expiry and redemption state. Redemption alone grants no access. |
| `access.access_grants` | Wearer and recipient reference distinct accounts. Propose at most one active grant per directed pair, with its own version and expiry. |
| `access.grant_scopes` | One metric and record kind per scope for a grant version. Check both scope dates and current publishing limits. |
| `access.grant_devices` | One approval per grant version and verified browser. Match the browser owner to the grant recipient. Removing this binding leaves unrelated grants intact. |
| `history.daily_records` | One current revision per wearer, generation, metric, kind and reporting date. Contains ciphertext or a deletion marker. |
| `history.key_envelopes` | One wrapped key per exact record revision and approved grant version and browser. Match the wearer on both sides. |
| `sync.delivery_receipts` | Unique wearer, generation and delivery ID. Bind the operation, target and exact request bytes. Retries cannot refresh retention. |
| `audit.audit_events` | Restricted event trail with opaque references, operation, outcome and time. No health values, sample times or keys. |

Use [composite foreign keys](https://www.postgresql.org/docs/18/ddl-constraints.html) to bind each envelope to a matching wearer and record revision and to a matching wearer, grant version and approved browser. Remove obsolete envelopes in the same transaction as a correction or withdrawal. Use state checks for current authorization, time and scope on every read and write.

Enforce [PostgreSQL row security](https://www.postgresql.org/docs/18/ddl-rowsecurity.html) on wearer-owned records alongside the [application decision](access-and-operations.md#authorization-decisions). Use a non-owner runtime role without superuser or row security bypass privileges. Set authorized context inside each transaction and deny access if it is absent. Check reads and proposed writes. Test pooled connection reuse, relationship queries, cleanup and jobs with their actual roles. Database policy limits accidental cross-family queries. An attacker controlling the application can still set context or copy ciphertext.

Store no passkey secrets, endpoint private keys or readable content keys in SafeKin tables. Keep login factors under the identity provider's control. Recovered data must never reestablish device trust.

Bind the [approved purpose, scope and notice version](privacy-and-publishing.md#versioned-decisions) to the relevant `access.upload_policies` and `access.access_grants` revisions. Keep only restricted references, timing and outcomes in `audit.audit_events`. Recheck current authority inside the transaction. An old decision or audit entry cannot authorize a delivery.


## Physical storage proposal

Start with one encrypted bundle per metric, kind and closed day. A summary and detailed readings for the same day use separate rows, keys, revisions and permissions. A permitted browser can open one day and inspect individual readings. The database can index the reporting date without seeing sample timestamps. This trades smaller indexes for downloading and replacing a whole day's detail on a correction.

Use a unique index on the logical record key above. Page histories by wearer, generation, metric, kind and day. Index envelopes for grant revocation and device removal. Measure cleanup and query plans using synthetic dense days before adding indexes or partitioning. Validate that the largest supported detail day fits the [delivery limit](data-and-sync.md#encrypted-delivery). If it cannot, keep it local, show the gap and review bounded multi-part delivery before enabling that metric. Never truncate or silently reduce sampling.

## Rolling windows

See [unattended expiry](family-trial.md#unattended-expiry) for the tested local implementation and its operational limits.

For each record kind use the smaller of the wearer's chosen days and the host maximum. A disabled kind has no eligible days. Use the server clock and the policy's reporting zone. For local date D and N days, include dates from D minus N through yesterday. Intersect with policy dates for storage. For a viewer, also intersect with grant dates, expiry, device approval and the requested interval. Use calendar dates across clock changes. A late import or correction keeps its original day.

On first enablement, preview the oldest included day and require an explicit choice before uploading prior days. Otherwise start with the first full day after enrollment. A later change of phone, host, generation or reporting zone must not silently reset earlier exclusions. Preserve the prior cutoff where available. Where it cannot be established, start with future full days and keep older records local.

**Synthetic example.** On December 14, 2026, a 30-day summary window includes November 14 through December 13. A seven-day detail window includes December 7 through 13. On December 15, the December 7 samples expire while that day's summary can remain visible. A three-day detail choice on December 14 would instead start on December 11.

| Change | Required behavior |
| --- | --- |
| The day rolls over | Exclude expired days on reads, retries and key delivery even if cleanup is late. Remove expired ciphertext and envelopes from live storage within the proposed 24-hour cleanup window. |
| Shorten a window or disable detail | Stop affected phone deliveries immediately. On server confirmation, advance the earliest allowed day for that kind, update policy version and deny out-of-window access. Preserve unrelated summaries and incoming grants. Show pending while offline. |
| Lengthen a window | Require fresh wearer approval. Retain still-eligible records longer. Never revive expired rows, broaden a recipient's scope or automatically backfill old days. |
| The host changes limits | Apply decreases immediately on the server. Show the effective limit on the phone. Increases leave prior choices and previously excluded days intact. |
| Revoke a recipient | Remove that grant's envelopes for both kinds. Preserve the wearer's records and other recipients' valid approvals. |

Persist a separate earliest allowed day for each kind within a generation. At every policy or host-limit change, first account for the **previous** effective window as of that change, then apply the new cutoff. The earliest allowed day can only move forward. Disabling a kind closes all previously eligible days. Check the moving cutoff as well as this stored date on every operation. Serialize changes with deliveries and cleanup. Recheck the policy version before deleting a batch. Keep host limit revisions available until their effects are applied to every affected policy.

Previously downloaded copies cannot be recalled. Disclose [backup retention and recovery](access-and-operations.md#operating-the-optional-host) separately. Restoring a backup cannot reinstate expired data or old grants.
