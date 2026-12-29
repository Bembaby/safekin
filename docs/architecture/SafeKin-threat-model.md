# SafeKin threat model

## Executive summary

The highest risks are giving a key to the wrong person, delivering compromised browser code and exposing one family's records to another. End-to-end encryption protects the values held by the service only if the endpoints, pairing and client delivery remain trustworthy. This is a design review dated December 14, 2026. No application code, cryptographic protocol or production deployment has been assessed.

## Hosted synthetic boundary, December 16, 2026

The [hosted exercise](../verification/hosted-staging.md) adds a separate Vercel origin serving the trusted dashboard, a Railway gateway and private Spring, Keycloak and two database services. A second Vercel project serves a fixed tour. Its policy denies network connections and it receives no edge credentials. Public links navigate between sites without a token or shared browser storage. Only the separately built desktop fixture sender reaches the hosted API. The private phone, watch and Health Connect sender cannot publish to these origins.

The edge can observe requests and cookies. Malicious delivered code can read a viewer's decrypted records. A compromised issuer, backup or service operator can expose identity and relationship metadata and affect authorization. The prepared PC displays both login factors together. Enrollment and prior disclosures survive client closure. Limit this deployment to synthetic identities and payloads, protect enrollment and release access, and verify restored revocations before reopening any recovered system. See the [remaining provider checks](security-verification.md#provider-checks-still-open). No production assurance follows from a passing trial.

## Local lab boundary

The [synthetic lab](../../TESTING.md) runs native examples separately from a same-tab browser simulation. Loopback services, operating system accounts and temporary database files share a trusted development machine. Local software, another process with database access or compromised client code could observe or alter the test. Browser encryption covers only fixed sample values in transit through the API. No user identity, independent key distribution, authorized endpoint binding or resistance to a malicious browser delivery server is demonstrated. Keep real data out of the lab.

## Fictional reporting boundary, December 29, 2026

The [reporting lab](../../reporting/README.md#decision-164) has no link to Keycloak, the encrypted store, the phone or the caregiver browser. Its disposable database has no published port. A local operator controls the Docker daemon, credentials and code. Treat anyone with that access as trusted for these fictional files. The loopback codes grant either status or status plus report reads. They expire with the disposable volumes. Recreate the lab after a disclosure.

An arbitrary file could hide private data under a fictional label. Match the approved bytes before parsing, store only the permitted fields and compare the result with the packaged file before display. The fake provider sees totals and provenance, never daily rows. Its output cannot add free text. Application logs carry a fresh reference and a fixed outcome only. The [release checks](security-verification.md#release-checks) still apply to any proposed new route.

The [proposed AWS rehearsal](../../infra/reporting/README.md) adds an operator, two IAM-authorized routes, separate execution roles, two private S3 buckets and CloudWatch. It has no connection to the Compose lab. A mistaken upload would reach S3 before validation. Limit writes to reviewed operators, use only the four fixtures and check provider retention before enabling any deployment. Direct invocation permissions could bypass the gateway identity check. Test that boundary and inspect log contents with fictional examples in an approved sandbox.

## Scope and assumptions

- The owner confirmed an internet-facing service for unrelated families, individual caregiver accounts, explicit wearer approval and end-to-end encryption. Include stolen accounts, malicious users, compromised servers and copied backups.
- Scope covers the Android phone, optional Wear OS companion, React dashboard, Spring Boot service, identity provider, proxy, PostgreSQL, operations and release pipeline. Self-hosters may control several roles at once. The [hosted trial](deployment.md) uses synthetic records. Vercel serves the web bundle and proxies dashboard sessions to the Railway gateway. Assess both providers and their operational metadata before enabling real sharing.
- Exclude the internals of Samsung, Google, the operating systems and medical interpretation. Their outputs and trust boundaries still matter. An unlocked or compromised endpoint can expose its own data.
- [Decisions 15 to 20](README.md#architecture-decisions) select Keycloak, in-person QR pairing, fresh pairing after device loss and independent delivery of React. Open questions include the exact cryptographic protocol, supported key stores, offline freshness evidence, operating regions and production capacity. No release with real shared data until [verification](security-verification.md) resolves the applicable risks.

## System model

### Primary components

The [phone](README.md#how-measurements-travel) owns the history and computations. The [seven server modules](README.md#spring-boot-module-boundaries) authorize access and relay encrypted records. Sharing coordinates a grant change, access enforces its scope and history removes only the affected wrapped keys. The [browser](data-and-sync.md#browser-access) verifies and decrypts records. CI builds the clients and API from reviewed source with separate deployment authority.

### Data flows and trust boundaries

- Watch and vendor stores → phone. Keep Health Connect observations separate from [encrypted pending marks](wear-os.md#pairing-and-privacy). Treat a reachable device as untrusted until both installations and the profile binding are verified. Google may relay the request and response. Serialize commit, deletion and unlinking. Reject stale replies, restored pairings and replay after erasure.
- Android storage → background work. Keep protected records out of worker arguments, logs and automatic transfers. After restart wait for first unlock. Recheck authority before delivery and keep pending withdrawals independent of permission to read.
- [Local history](android-database.md#storage-boundary) → [wearer-selected report](visit-reports.md#file-handoff-and-privacy) → receiving app or document provider. Recheck the preview before release. Grant temporary read access to selected files only. A saved destination may sync online. Copies outside SafeKin can persist beyond cleanup and revocation.
- Phone → caregiver device. An authenticated in-person QR exchange verifies both endpoints and binds their distinct public keys to the intended pairing. Private keys stay local. Invitations and synced passkeys alone confer no record access.
- Android → proxy → Spring. HTTPS, OIDC authorization code with PKCE, scoped access token, current registration and device proof. Bound request size and rate. Check summary and sample scopes separately, including retention, ciphertext format, generation and revision. Precise sample times stay encrypted. Kind, bundle size and traffic timing can still reveal activity patterns.
- Browser → Vercel → Railway gateway → Spring. Reviewed static assets, same-origin HTTPS, server-managed OIDC session, CSRF checks and paired device proof. Limit invitation attempts, queries, event streams and concurrent reads. Recheck the selected view for every hint, reconnect and poll. The web edge can observe cookies, callback traffic, paths and request metadata. Authenticate the gateway path, enforce no-store responses and verify provider logs. Android API traffic bypasses Vercel.
- [Browser key storage and worker](dashboard.md#key-custody-and-delivery) → active React view. Verify context and restrict messages to the active request. Release only validated fields to the view. Treat delivered scripts as trusted code capable of seeing plaintext. Browser suspension, history restoration, account switches and late callbacks can outlive authorization. Cross-tab invalidation carries no health data.
- API → PostgreSQL and restricted audit storage. Limit database roles and query scope. Encrypt network links across hosts. Keep backups isolated. Metadata remains sensitive.
- Phone → wearer-selected diagnostic recipient. Require a separate preview and explicit handoff of sanitized codes and software versions. Keep local activity and automatic crash uploads outside this path.
- Service → [private monitoring](observability.md#signals-and-access) → responder. Bound metric labels and review final log and notification fields. A provider can capture request details before application filtering. Check provider copies, visibility, drains and expiry separately. An external probe needs no family credentials.
- Responder → [emergency suspension](observability.md#emergency-suspension) → gateway and application. Separate pause authority from telemetry access and reopening. Protect the independent withdrawal record against stale restores and administrative changes. Exercise loss of both the normal alert channel and normal sign-in.
- Keycloak → Spring. Validate issuer, subject, audience and authentication evidence. Recovery can restore account control. The identity provider never holds keys that decrypt a stored measurement. Send independent recovery and device notices without health information.
- CI → release systems → clients. Separate untrusted submissions from signing, packaging and deployment. The static bundle and host configuration are trusted inputs to every browser session. Keep fork jobs, public demo and staging separate from production. Verify the reviewed commit and require owner promotion. Separate gateway, web, image, migration and Android signing authority.

### Diagram

The diagram shows synthetic staging. The Docker Compose reference serves reviewed web assets from its own gateway. No production data flow is approved by this diagram.

```mermaid
flowchart LR
  subgraph Devices
    Watch -->|supported observations| SamsungHealth[Samsung Health]
    Watch -->|mark time| Queue[Encrypted pending marks on watch]
    SamsungHealth --> HealthConnect[Health Connect]
    HealthConnect -->|permitted reads| Phone
    Phone <-->|in-person QR verification| Browser
  end
  Queue -->|targeted request| DataLayer[Wear OS Data Layer]
  DataLayer -->|possible Google relay| Phone
  Phone -->|authenticated outcome| DataLayer
  DataLayer -->|match pending event| Queue
  Phone -->|wearer confirms temporary read| Recipient[Receiving app]
  Phone -->|wearer saves a copy| Destination[Local or cloud document provider]
  Phone -->|explicit diagnostic handoff| Support[Chosen recipient]
  subgraph Delivery
    WebRelease[Web release] -->|reviewed assets| Edge[Vercel]
    Edge -->|web client and authorized responses| Browser
  end
  subgraph Service
    Phone -->|JWT and encrypted updates| Gateway[Railway Nginx]
    Browser -->|session and proof| Edge
    Edge -->|approved proxy routes| Gateway
    Gateway --> Spring
    APIRelease[API release] -->|verified image| Spring
    Spring --> Keycloak
    Gateway -->|public identity routes| Keycloak
    Keycloak --> IdentityDB[Identity database]
    IdentityDB --> Backups
    Spring -->|ciphertext and metadata| Database
    Database --> Backups
    Spring --> Audit
    Spring -->|ciphertext, wraps and generic hints| Gateway
    Gateway -->|no-store responses| Edge
  end
  subgraph Operations
    Spring -->|aggregate metrics| Metrics[Prometheus]
    Metrics --> Dashboards[Private Grafana]
    Metrics --> Alerts[Alertmanager]
    Alerts -->|sanitized alert| Responder
    Responder -->|private pause| Suspend[Sharing suspension]
    Suspend --> Gateway
    Suspend --> Spring
    Spring -->|verified controls| Recovery[Independent recovery record]
  end
  Probe[External monitor] -->|synthetic check| Edge
  Probe -->|synthetic check| Gateway
  Probe -->|independent fallback| Responder
```

## Assets and security objectives

| Asset | Why it matters | Security objective |
| --- | --- | --- |
| Readings, notes, reports and local history | Disclosure affects privacy. Incorrect observations may mislead a family. | Confidentiality, integrity, offline availability |
| Private keys, sessions and recovery factors | Control who can read, enroll or disable a device | Confidentiality, integrity |
| Pairings, grants, dates and record revisions | Reveal family relationships and govern authority and freshness | Confidentiality, integrity |
| Logs, backups and audit evidence | May disclose activity or restore withdrawn permissions | Confidentiality, integrity, recoverability |
| Client artifacts, deployment identities and infrastructure | A client release can reach many endpoints. Outages can delay revocation. | Integrity, availability, secret protection |

## Attacker model

Consider an anonymous visitor, a signed-in stranger, a former caregiver, an account thief, a person with a shared computer, an untrusted contributor and an operator with privileged access. Model compromise of the API, database, identity provider and browser delivery separately. Assume no ability to defeat sound cryptography or control both independently verified endpoints by default. A compromised API can still omit records or refuse deletion. A hostile web delivery system can act inside the user's browser.

## Entry points and attack surfaces

| Surface | How reached | Trust boundary | Notes | Evidence |
| --- | --- | --- | --- | --- |
| Health Connect, watch events and manual entry | Phone APIs and entry UI | Vendors and users to local store | Delayed data, duplicates, private records | [Local records](data-and-sync.md#local-records) |
| Visit report handoff | Preview, share sheet or document picker | Phone to recipient or storage provider | Stale scope, retained copies, unsafe spreadsheet content | [Report checks](security-verification.md#visit-report-exports) |
| Mobile policy, batch and key endpoints | Authenticated HTTPS | Phone to service | Scope, retries and key delivery | [Mobile routes](data-and-sync.md#publishing-to-spring-boot) |
| Sign-in, pairing and account recovery | Browser, phone and identity provider | Person to account to device | Expiry and key identity | [Pairing](access-and-operations.md#adding-a-caregiver) |
| Dashboard and owner controls | Web bundle and session requests | Browser to proxy and API | Worker replies, display deadlines, device proof and ownership | [Browser exercises](security-verification.md#caregiver-dashboard) |
| Storage, cleanup, restore, logs and administration | Internal roles and operator procedures | Service to privileged systems | Retention and prior grants | [Operations](access-and-operations.md#operating-the-optional-host) |
| Diagnostic handoff, monitoring, alerts and suspension | Wearer confirmation, synthetic checks and separate operator roles | Device to recipient, provider to responder, responder to service | Diagnostic disclosure, missing signals, unauthorized pause or premature reopening | [Operations exercises](security-verification.md#operations-exercises) |
| Pull requests, dependencies and distribution | Source repository and release process | Contributors to build and signing roles | Untrusted changes and client integrity | [Release standards](../../CONTRIBUTING.md#pull-requests-and-releases) |

## Top abuse paths

1. The service confuses incoming and outgoing grants or treats sharing as reciprocal → dates, membership or encrypted records cross account boundaries. Test [one person in both roles](security-verification.md#one-person-in-both-roles).
2. A recovered account, synced passkey or refreshed token is mistaken for verified device approval → future keys reach the wrong browser.
3. A compromised web release runs in an approved browser → decrypted records can leave the device.
4. A former caregiver retains access after a policy change → new key envelopes arrive despite withdrawal.
5. A database copy or diagnostic record leaves the service → sensitive metadata or accidentally logged content becomes visible.
6. A restored backup or delayed submission supersedes a correction → the dashboard misrepresents old data as current.
7. A shared browser or lost phone retains readable information → another person sees records.
8. Excessive traffic consumes service capacity → withdrawals stall and the remote history ages.
9. A summary permission is used for a detailed request, or an old delivery arrives after a policy change → private timelines or expired metadata become visible.
10. A stream survives a permission change or signals activity outside the approved view → a viewer learns private activity patterns or keeps seeing a stale view.
11. A recipient private key is compromised after envelopes have been copied → historical ciphertext for that key can become readable despite later revocation.
12. An export includes an unchecked note, stale information or another profile's file → a receiving app or destination keeps a copy outside the wearer's control.

## Threat model table

Likelihood estimates describe exposure under the proposed architecture, before implementation evidence. Critical marks a release blocker with potentially broad disclosure or irreversible key exposure.

| Threat ID | Threat source | Prerequisites | Threat action | Impact | Impacted assets | Existing controls (evidence) | Gaps | Recommended mitigations | Detection ideas | Likelihood | Impact severity | Priority |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| TM-001 | Unrelated user | Valid account | Scope crosses wearers | Family data disclosed | Grants, records | Design only, S1 | No isolation tests | Transaction-scoped checks and row policies | Denial counts, synthetic isolation tests | Medium, many reads | High, cross-family | Critical |
| TM-002 | Account thief or directory operator | Stolen session or changed directory | Unauthorized pairing | New keys reach a stranger | Device keys | Design only, S2 and S3 | Protocol undecided | Mutual QR verification, distinct proof keys, MFA and fresh approval | New device notices, pairing failure counts | Medium, recovery is exposed | High, ongoing access | Critical |
| TM-003 | Release or proxy compromise | Delivery authority | Replace trusted client | Plaintext exposure across users | Web bundle, records | Owner-only branch updates verified on GitHub | No release chain yet | Independent promotion, restrictive origin and reviewed artifacts | Deployment audit and digest verification | Medium, privileged channel | High, many users | Critical |
| TM-004 | Former viewer | Prior grant | Retain future access | Continued disclosure | Key envelopes | Design only, S5 | Stale queue and session races | Transactional withdrawal and fresh record keys | Audit rejected stale deliveries | Medium, intermittent links | High, privacy loss | High |
| TM-005 | Insider or backup loss | Storage access | Expose metadata or secrets | Sensitive inference | Backups, logs | Design only, S3 and S7 | Provider logs and backup schedules unverified | No server decryption key, redact and minimize | Backup inventory and provider log checks | Medium, several copies | High, many people | High |
| TM-006 | Faulty or hostile service | Old state available | Reintroduce withdrawn or stale state | Misleading history | Revisions, permissions | Design only, S5 | First-device freshness open | Verify signed context, independent checkpoints, isolated recovery and withdrawal reconciliation | Record revision regressions without values | Medium, retries expected | High, invalid state | High |
| TM-007 | Local observer | Lost or shared device | Read retained state | Personal disclosure or history loss | Local data, keys | Design only, S4 and S10 | Device protection unverified | Profile keys, local unlock, export cleanup, tab invalidation, view cleanup and re-pairing after key loss | Session inventory and device loss drill | Medium, shared devices | High, personal history | High |
| TM-008 | Excessive requests | Internet reachability | Exhaust shared resources | Delayed withdrawals | Capacity | Design only, S6 | Limits untested | Quotas, bounded work and reserved control capacity | Queue age, rejection rates and latency | High, public access | Medium, local mode survives | High |
| TM-009 | Stale client or overprivileged viewer | Older policy or summary grant | Cross record kinds or revive expired days | Unapproved detailed history exposed | Samples, wraps, metadata | [Design checks](security-verification.md#retention-and-detail) | No enforcement tested | Independent keys, per-kind authorization and cutoff checks before reads and retries | Aggregate cleanup lag and denial counts | Medium, policy changes and offline devices | High, sensitive timelines | High |
| TM-010 | Recipient or former recipient | Open stream or polling client | Infer restricted updates or retain a view after revocation | Sensitive activity or stale records exposed | Event timing, browser state | Design only, S9 | Streaming and proxy untested | Scope hints, reauthorize, reject stale worker results and enforce display deadlines | Synthetic isolation checks, aggregate disconnect and rejection counts | Medium, long sessions | High, private activity | High |
| TM-011 | Holder of a compromised recipient key | Matching old wraps and ciphertext | Recover past content keys | Historical disclosure | Recipient private key, stored history | [Key separation design](access-and-operations.md#key-separation) | No guarantee of forward secrecy for old envelopes | Minimize retention, protect keys, stop new releases and pair again | Device loss reports and rotation drills. Offline decryption may leave no signal. | Medium, requires key and copies | High, past records | High |
| TM-012 | Unintended reader or receiving app | Local export or stale preview | Obtain extra data or retain a readable copy | Irreversible personal disclosure | Report, temporary files and saved copies | Design only, S11 | Android handoff untested | Exact preview, profile and revision checks, narrow read grants and cleanup | Synthetic markers and grant expiry checks | Medium, deliberate handoff | High, sensitive content | High |

## Criticality calibration

- **Critical** includes cross-family record access, key substitution and a compromised client release. Any one blocks hosted launch.
- **High** includes an old grant surviving restore, a leaked metadata backup or prolonged loss of revocation.
- **Medium** includes a bounded retry backlog or a temporary chart outage with clear freshness information and working withdrawal.
- **Low** includes a cosmetic label error outside health data or a redundant, non-sensitive status event.

## Focus paths for security review

| Path | Why it matters | Related threat IDs |
| --- | --- | --- |
| [Architecture](README.md) | Check which modules can issue decisions and release data. | TM-001, TM-004 |
| [Android exercises](android.md#acceptance-exercises) | Check unlock, permission changes, pending deliveries, private exports and watch replay. | TM-004, TM-005, TM-007, TM-009 |
| [Watch verification](security-verification.md#wear-os-exercises) | Check unauthorized replacement, stale replies, queue or backup loss and pairing removal during delivery. | TM-005, TM-007 |
| [Report handoff](visit-reports.md#file-handoff-and-privacy) | Verify preview scope, external copies, typed CSV cells and temporary file isolation. | TM-007, TM-012 |
| [Consent and privacy](privacy-and-publishing.md#versioned-decisions) | Test a helper attempting to enroll themselves, stale consent after a host switch, a pending withdrawal and an unapproved transfer. | TM-001, TM-004, TM-005, TM-009, TM-012 |
| [Access and operations](access-and-operations.md) | Review enrollment, trust, client delivery, recovery and retention. | TM-002, TM-003, TM-005, TM-007 |
| [Data contract](data-and-sync.md) | Check wrapped key release, deletion, retry and stale state. | TM-001, TM-004, TM-006 |
| [Database and retention](database.md) | Check record identity, date boundaries, host limits and cleanup. | TM-004, TM-005, TM-006, TM-009 |
| [API and dashboard updates](api.md) | Review credential separation, concurrency, stream timing and polling after loss of access. | TM-001, TM-004, TM-008, TM-010 |
| [Caregiver dashboard](dashboard.md) | Verify independent client delivery, pinned keys, worker isolation limits, stale responses, timeouts and account switches. | TM-001, TM-003, TM-006, TM-007, TM-010, TM-011 |
| [Deployment and recovery](security-verification.md#deployment-and-recovery) | Verify provider logging, gateway identity, isolated release authority, rollback, backup retention and withdrawal after restore. | TM-003, TM-004, TM-005, TM-006, TM-008, TM-010 |
| [Incident response](observability.md#incident-procedures) | Check diagnostic exports, provider copies, notification access, independent suspension, recovery authority and loss of monitoring. | TM-003, TM-004, TM-005, TM-006, TM-008, TM-012 |
| [Identity and encryption](security-verification.md#identity-and-encryption) | Test authentication freshness, pairing, key custody and recovery. | TM-002, TM-003, TM-007, TM-011 |
| [Security verification](security-verification.md) | Map each proposed control to release evidence. | TM-001 through TM-012 |
| [Contributing](../../CONTRIBUTING.md) | Protect builds, changes and dependency upgrades. | TM-003 |

**Review checklist.** Account for every listed entry point and boundary, distinguish runtime and build authority, verify assumptions against each release, and replace planned controls with links to tested evidence. Revisit this model when adding metrics, endpoints, alternative hosts or recovery methods.
