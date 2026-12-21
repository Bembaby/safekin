# Access, privacy and hosting

Follow the [accessibility requirements](ui-and-accessibility.md) for authentication and revocation. Assess an accessible camera-free pairing path against the same identity, proximity and key verification requirements before enabling it. The loopback exercise provides no pairing capability.

[Architecture](README.md) · [Dashboard](dashboard.md) · [REST API](api.md) · [Data and sync](data-and-sync.md) · [Security verification](security-verification.md) · [Development standards](../../CONTRIBUTING.md)

The wearer controls three independent permissions for import and online sharing. Each starts off. A local-only installation needs no SafeKin account, host, analytics service or caregiver.

| Decision | Enforced by | What it permits |
| --- | --- | --- |
| Read a measurement | Android permission and the wearer's in-app import selection | Read selected records into this local profile. |
| Publish selected records | Phone queue and current server upload policy | Store approved encrypted summaries or sample bundles with separate retention windows. Detail starts off. |
| Give someone access | Phone approval of a browser key and a separate live grant | Read only the intersection of the grant, current upload policy, permitted metric and kind, paired device, retention window and requested range. |

Only the wearer can prepare a [visit report](visit-reports.md) on the phone. Showing it needs no caregiver grant. A separate, deliberate action after preview can share a file temporarily or save it to a chosen location. A receiving app may retain a copy and a document provider may store it online. Hosted encryption, retention and revocation do not control those copies. Follow the [file handoff rules](visit-reports.md#file-handoff-and-privacy). Never attach reports to routine notifications.

## Hosted and self-hosted service

The planned SafeKin-operated service is internet-facing and may host unrelated families. The unit of isolation is one wearer, including when the same person cares for two people. An administrator can operate the service without any caregiver grants. Provide no support impersonation or general-purpose health record viewer. Treat privileged infrastructure access as a separate risk.

Self-hosting uses the same access model under a different operator. Bind the approved HTTPS origin, issuer, subject, device registration and queue together. Stop deliveries to the old host before a switch. Keep a pending withdrawal addressed to the original host until confirmed and identify it to the wearer. If unreachable, make clear the original host may still retain data. Never silently fall back to another service.

## Accounts and authorization

The [approved security decisions](README.md#architecture-decisions) cover managed and self-hosted sharing. The account proves who signed in. The grant determines what that person can request. Only a separately approved endpoint holds the private key needed to open its records. Local use requires none of these online steps.

### One account in both roles

An account can be the owner of its own profile and a recipient on any number of other profiles. Resolve authority for each request from the authenticated account, operation and selected grant. Avoid a global wearer or caregiver flag. A role switch in the UI changes the view only.

- **Sharing my history.** Only the owner controls outgoing invitations, paired recipients and grants for their profile. An invitation conveys no authority until the owner approves it. Keep each recipient's scope and key envelopes separate.
- **Viewing someone else's history.** Each incoming grant permits reads for that wearer on approved browsers. It gives no right to edit, invite, revoke another viewer or pass access on. Receiving history requires no upload of the recipient's own records.
- **Sharing in both directions.** Require separate invitations, approvals, device verification and keys for each direction. Never infer access from a reverse grant or a shared contact. Do not combine permissions across grants to satisfy one request.
- **Stopping sharing.** Revoking one grant removes its device bindings and wrapped keys only. Turning off publishing ends all outgoing access to this wearer's history and preserves incoming grants. Account deletion ends both directions and preserves other accounts and grants between them.

### Sign-in and request checks

Use [Keycloak](https://www.keycloak.org/docs/latest/server_admin/) for OpenID Connect (OIDC) in both deployments. Register Android and the web application as separate clients. Pin the trusted issuer. Bind accounts by issuer and stable subject. Test a consistent subject mapping across both clients before onboarding. Never link identities by email or display name.

Require multifactor authentication for all online accounts. Prefer a passkey with verified user presence and local user verification, such as a PIN or biometric. Check the actual verification result. If it does not satisfy the required assurance, require another factor or deny access. Administrators must use phishing-resistant authentication. A synced passkey may work on a second computer. Keep device approval and decryption keys separate from that sign-in. [NIST guidance on syncable authenticators](https://pages.nist.gov/800-63-4/sp800-63b.html)

- **Android** uses the system browser, authorization code flow, PKCE with S256, validated redirects and state. A public client ships no secret. Keep tokens in protected app storage. Use short-lived JWT access tokens, rotating refresh tokens with reuse detection and a sign-out path that clears local credentials. On detected refresh token reuse, revoke the affected token family and require a new sign-in. [RFC 8252](https://www.rfc-editor.org/rfc/rfc8252.html) · [OAuth security practice](https://www.rfc-editor.org/rfc/rfc9700.html)
- **Mobile API** under `/api/v1/` uses a stateless Spring Security filter chain for bearer authentication. Verify the [access token signature, issuer, audience and lifetime](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html), then enforce scope, ownership and proof of the registered device key. Reject ID tokens and cookie authentication on these routes. Only the [registration ceremony](api.md#android) can establish a new phone without the prior credential.
- **Dashboard** uses `/dashboard/api/v1/` on Spring Boot as the same-origin backend for React. Spring Security handles OIDC login, rotates the session at sign-in and keeps OAuth tokens server-side. Use a host-only Secure, HttpOnly session cookie with an appropriate SameSite policy, idle and absolute expiry. Require [CSRF protection](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html) on state changes and refresh the CSRF token after login and logout. Apply private, no-store responses to sensitive pages, JSON and event streams. Load scripts from the application origin with a restrictive content security policy. Never persist health values in browser storage, URLs, analytics or service worker caches. See the [session cookie trial](deployment.md#session-cookie-and-mobile-jwt) for the initial single-instance design and restart behavior.
- **All entry points** deny unmatched operations. A role permits entering a workflow. Each service must also establish access to that particular wearer's records. Apply the authorized metric, kind, retention and date bounds in the database query, including counts, pagination, freshness, event subscriptions, refresh hints and error paths. [OWASP authorization guidance](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html) Use the [route and credential matrix](api.md#contracts-and-access) for filter coverage.

### Session limits

Use these initial settings in synthetic trials. Verify them with the deployed provider, real filters, an idle browser and a phone that loses connectivity. Adjust them using security and usability evidence.

| Control | Starting setting | Enforcement |
| --- | --- | --- |
| Android access token | 5 minutes | Reject revoked registrations even before the token expires. Rotate refresh tokens on use. |
| Dashboard idle timeout | 15 minutes | Only deliberate user activity counts. Polls, SSE traffic and reconnects cannot keep a session alive. |
| Dashboard absolute timeout | 8 hours | End the session even if active. Require a new sign-in. |
| Sensitive action | Authentication within 5 minutes | Check both required assurance and age for the same actor and operation. |
| Invitation | 15 minutes | Consume once. Expire unused codes and limit failed attempts. |
| Caregiver grant | 30 days by default | Require an explicit expiry. Never automatically renew or widen a grant. |

Require fresh authentication for enrollment, phone replacement, caregiver approval, wider access, longer retention, stopping all publishing through web recovery and online account deletion. Bind confirmation to the exact pending operation and version. If the person, device or scope changes, require a new confirmation. An authenticated owner can revoke a grant or stop publishing from the registered phone even with an outdated policy version.

Verify the provider's authentication context (`acr`) and time (`auth_time`) using validated evidence for the current session or access token. Configure and test the Keycloak assurance mapping. Missing, stale or insufficient evidence requires a new challenge. Token issuance or refresh alone cannot satisfy it. Keep ID tokens off the Android API. The [dashboard freshness checks](api.md#dashboard-updates) cannot extend these limits. [OAuth step-up authentication](https://www.rfc-editor.org/rfc/rfc9470.html)

### Authorization decisions

| Model | Question | Enforcement |
| --- | --- | --- |
| Role-based access control (RBAC) | Which operational functions may the actor use? | Separate administration and support from family access. No administrative role grants a family view. |
| Relationship-based access control (ReBAC) | Whose records may the actor request? | Resolve ownership for owner operations. For a caregiver require one active grant from the wearer to the authenticated recipient. |
| Attribute-based access control (ABAC) | What is allowed right now? | Check operation, verified device, metric, kind, dates, zone, retention, expiry, grant version and policy revision. Check phone registration and generation for publishing. |

Spring Security checks the route and credentials. Within the application transaction, `identity` verifies the actor and device and `access` issues a decision for that operation. `history` applies its bounds in the query. Enforce [row security](database.md#logical-model) on wearer-owned rows as another isolation check. Never reuse a decision across requests or infer current grants from token roles. A failed check must disclose no private result, including an event hint or metadata. [OWASP authorization guidance](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html)

## End-to-end encryption

**Required property.** Only the originating phone and individually approved caregiver devices may decrypt shared values. An operator with the application database, server secrets, server backups and identity-provider credentials must have no key capable of decrypting stored measurements. Keep ordinary TLS, disk and backup encryption as additional layers. Never send plaintext to support, telemetry or a server-side chart renderer.

**Approved design.** Use an established, independently reviewed protocol and maintained libraries. The phone authenticates its records and encrypts each metric, record kind, day and revision with a fresh independent content key. It retains the keys it needs locally and can wrap a key for each eligible browser. A wrap is a copy of the content key encrypted for a specific recipient. The phone checks its own approved device list and scope before releasing any wrap. The server cannot add a trusted key. Never distribute a master key spanning different dates, metrics, record kinds or people. See the [delivery contract](data-and-sync.md#encrypted-delivery).

**What remains visible.** The server sees account relationships, public device keys, grants, metric categories, record kinds, retention choices, reporting days, zone, revisions, deletion markers, traffic sizes and times. These can reveal sensitive patterns. Minimize them, disclose them before enrollment and protect them in storage and logs. Evaluate more opaque routing before adding a particularly sensitive category.

### Key separation

Keep each key dedicated to one purpose. The algorithms and storage mechanisms below remain candidates for testing. Select maintained implementations after [independent protocol review](security-verification.md#identity-and-encryption).

| Purpose | Candidate and required property |
| --- | --- |
| Local data | A random SQLCipher database key per [local profile](android-database.md#storage-boundary) on each installation, protected with [Android Keystore](https://developer.android.com/privacy-and-security/keystore). Prefer hardware-backed protection where supported. Test key loss, background work and locked devices. |
| Shared records | Evaluate AES-256-GCM with one fresh content key per revision. Prevent [nonce reuse](https://www.rfc-editor.org/rfc/rfc5116.html#section-5.2). Retry immutable ciphertext. Authenticate the record context and deletion operations. |
| Sender authenticity | Verify digital signatures using the independently pinned phone signing key. Bind records, withdrawals and key envelopes to their intended context and reject substitutions. |
| Device proof | Use a distinct proof key for the registered installation or browser. Bind proof to the current request, session or token, origin and a replay defense. A device ID or a registered public key by itself proves no possession. |
| Key delivery | Evaluate [HPKE](https://www.rfc-editor.org/rfc/rfc9180.html) for an individual recipient's wrapped content key. Bind the grant version, approved browser key and exact record revision. Keep private unwrapping keys on the device. |
| Browser storage | Evaluate non-extractable Web Crypto private keys with local unlock. Clear decrypted values and temporary content keys when the view closes. Losing the pairing keys requires verification again. |
| Transport | Target [TLS 1.3](https://www.rfc-editor.org/rfc/rfc8446.html) on the public proxy. Keep transport keys independent of all endpoint keys. |

Neither a passkey nor a device proof key doubles as a content decryption key. Rotate by purpose. Stop using a compromised key, disable its bindings and require new verification before any replacement receives envelopes. Past ciphertext and wraps may become readable if an old recipient private key leaks. HPKE alone cannot guarantee replay protection or forward secrecy after recipient compromise. Enforce [revision and freshness checks](data-and-sync.md#encrypted-delivery) independently. [HPKE security limitations](https://www.rfc-editor.org/rfc/rfc9180.html#section-9.7)

### Viewer integrity

The [caregiver dashboard](dashboard.md#key-custody-and-delivery) keeps only one person's results in an active view. Evaluate non-extractable browser keys in IndexedDB with local unlock and a dedicated worker. Test the proof and unwrapping keys separately across accounts and browser profiles. Authorize a small set of worker operations. Reject stale replies even when a person is selected again. Private key storage and worker isolation require independent review.

The web origin serves a reviewed static bundle through a release process isolated from the API runtime. Restrict backend routes to expected paths, types and headers. Keep executable assets, HTML, service worker scope and security policy outside the API's control. Protect bundle promotion with separate credentials, review and artifact verification. A self-host operator may control both roles. A malicious client update, compromised proxy or unsafe browser can capture decrypted values. Encryption alone cannot prevent that. See [Web Cryptography security considerations](https://www.w3.org/TR/webcrypto/#security-considerations). A separately signed desktop viewer is a future option. Review its signing, update and key storage boundaries before offering it.

**Independent review.** Assess key generation, storage, rotation, algorithm and version negotiation, nonce safety, sender authentication, replay, device proof, key deletion and recovery against the [OWASP key management guidance](https://cheatsheetseries.owasp.org/cheatsheets/Key_Management_Cheat_Sheet.html). Require Android and browser interoperability tests before accepting a protocol. Fail closed on unsupported clients or unverifiable keys.

### Adding a caregiver

1. The wearer previews the host, intended recipient, metrics, record kinds, retention windows, start and end dates, and automatic expiry. Issue a random one-time invitation. Store only its digest. Expire it after 15 minutes and rate-limit unsuccessful attempts.
2. The caregiver signs in. The browser generates separate keys for device proof and receiving encrypted content keys. Atomically consume the invitation and bind the pending request to the signed-in account and both public keys. Keep private keys on the device and invitation codes out of URLs and logs. Show no history while pending.
3. In the first release, verify both endpoints in person through an authenticated QR exchange independent of the server directory. Confirm the person, phone, browser, host, intended keys and scope. Both endpoints must verify the same pairing context and pin each other's keys. Cancel on a mismatch or incomplete verification. Never silently trust a replacement from the directory.
4. After fresh owner authentication, approve the grant and release only in-scope wrapped keys. Use the [grant lifetime](#session-limits) with explicit expiry. No automatic renewal or broadening. A new browser, cleared browser storage or changed key requires new verification. A password reset cannot enroll a device or recover keys.
5. On each read, check the account, paired device proof, grant, expiry and scope using server time. Record the decision. An unrelated resource and an unavailable resource must be indistinguishable. On someone else's profile a recipient cannot edit, invite, generate or export reports or reshare through SafeKin.

**Later remote pairing.** An independently confirmed security code could support people in different locations. Keep it disabled until a reviewed protocol binds both endpoints and the pairing context, limits attempts and resists substitution. The invitation itself cannot serve as that confirmation.

### Lost devices and recovery

A wearer can withdraw their own grant or remove a browser from their own sharing. Preserve the browser's other relationships. A caregiver can disable a lost browser across their own account through authenticated device controls. Invalidate that device’s sessions, authorizations and pending key deliveries.

Require the phone to confirm current grants before releasing new wrapped keys. Each new revision uses a new key, including after revocation. Previously received ciphertext and keys, screenshots or copies cannot be recalled. A compromised server can withhold revocation messages, so an online owner action cannot guarantee delivery to an offline phone. Show the phone's last confirmed policy and provide a way to stop sharing directly on it.

**First release.** Require re-pairing after losing a device or its keys. Recover account control through the identity provider. Require verified multifactor sign-in before activating a replacement. An email link alone can never restore access. Send independent security notices for account recovery and new devices to a previously verified channel. Exclude health values, grant details, credentials and pairing codes. [NIST account recovery guidance](https://pages.nist.gov/800-63-4/sp800-63b.html)

Support can disable access but cannot decrypt records or recreate a lost key. Rebuild only from authorized local history. Loss of the only phone can permanently lose manual notes and readings.

**Later backup option.** Review a separate encrypted backup of local history with a recovery secret held exclusively by the user. Require a restore trial and an explanation of irreversible secret loss. Never escrow a universal key or restore trusted devices, active grants, sessions or queued uploads from a backup.

### Replacing the primary phone

Require fresh owner authentication before registration, replacement or widening a policy. Bind registration to the account and active installation. Verify possession of the installation's device proof key and keep only public verification material on the server. A registration ID or bearer token alone cannot authorize a registered phone operation.

On replacement, retire the old phone credential and upload generation, close outgoing grants, remove their wrapped keys, cancel outgoing invitations and create a fresh device identity. Start with publishing off. Preserve independent incoming grants on unaffected devices. Pair recipients again before sharing any rebuilt history. The old phone can be unreachable throughout this operation. Its local copies remain on that phone. Explain that remote revocation cannot erase them. Check that an old queued upload fails even if its bearer token is still valid.

## Withdrawal and deletion

| Action | Local effect | Server effect |
| --- | --- | --- |
| Revoke a caregiver | Stop wrapping for all their devices and drop pending wraps. Mark pending until acknowledged. | Invalidate the grant and remove its wraps. The next authorization check must fail, including in an existing session. Other grants are unchanged. |
| Change [phone retention](android-database.md#local-retention) | Preview the local cutoff. Remove expired detail and stale queued copies. Retain controls for the original destination. | No change to existing hosted windows or permissions. Offer separate hosted controls. |
| Reduce hosted retention or stop detail | Drop affected pending records and keys. Mark the change pending until the host confirms. | Recheck the [effective window](database.md#rolling-windows), bump the policy version and immediately deny affected reads, writes and key requests. Retire disabled detail scopes and their wraps. Preserve other kinds. |
| Narrow other publishing permissions | Stop obsolete queue entries immediately. Confirm the new scope before sending replacements. | Rotate the upload generation, reject old batches, hide old rows immediately and rebuild from the authorized phone. Invalidate grants that no longer fit. |
| Turn off publishing | Cancel data deliveries. Keep a separate durable control request until acknowledged. | Disable this wearer's generation and outgoing grants, cancel pending outgoing invitations, reject late deliveries and remove published history, wraps and receipts. Preserve access received from other wearers. |
| Delete an online account | Request deletion in the app or through an independent web page. Explain what remains locally. | Require fresh authentication. End sessions and grants in both roles, retire registrations and invitations, deny further access and erase associated data on the disclosed schedule. Preserve unrelated wearers' accounts. Include identity-provider data, backups and any required retention exceptions in the procedure. |
| Delete a local profile | Offer remote deletion first. Warn about outstanding requests before erasing keys, tokens, queued work and local records. | A local wipe alone cannot change a remote server. Provide an authenticated owner recovery page to revoke or delete remotely after phone loss. |

An offline phone cannot immediately revoke a grant on a remote server. Show **“Pending. Your caregiver may still have access.”** Prioritize policy requests when connectivity returns. Let the wearer sign in through the host's owner controls independently. Separate owner controls from the read-only caregiver view. Never report success before server confirmation.

Serialize policy mutations and batch acceptance on the same wearer policy row. Recheck the current scope after obtaining the lock. The [sharing transaction](README.md#revoking-one-grant) coordinates revocation, key removal and audit. If a key delivery commits first, withdrawal must still remove its result. If withdrawal commits first, reject the old delivery without applying it. A response already delivered or in flight may outlive revocation. Remove protected content from the screen when a refresh is denied. Already downloaded copies and screenshots cannot be recalled.

End affected [dashboard streams](api.md#dashboard-updates) after committed withdrawal. Deny subsequent reads even if the browser misses the disconnect. An expired [display deadline](api.md#display-deadline) requires clearing protected content until access is confirmed again. Deleting one grant leaves reverse and unrelated subscriptions intact. Logout sends a generic invalidation to other tabs. Never send names, record references, keys or health values between tabs.

## Storage and trust boundaries

| Boundary | Design and proof required |
| --- | --- |
| Phone | Use a separate random database key per profile on this installation protected by [Android Keystore](https://developer.android.com/privacy-and-security/keystore). Start with [SQLCipher for Android and Room 2](https://github.com/sqlcipher/sqlcipher-android). Prove migration, locked-device handling and key loss on supported devices. Defer protected work until the first unlock after a restart. Follow [unattended work restrictions](android.md#security-during-unattended-work). |
| Recovery | Exclude private data, secrets, exports and pending work from [cloud backup and device transfer](https://developer.android.com/identity/data/autobackup). Test both paths. A lost key can mean lost notes. Reimport only still-authorized history. Never silently replace an unreadable database. |
| Report files | Share only the confirmed content through a narrowly scoped read grant. Save only to a chosen document. Clear private staging on completion or expiry. Test [report isolation](security-verification.md#visit-report-exports) independently of hosted access. |
| Watch handoff | Disclose the possible Google relay and [verify both installations](wear-os.md#pairing-and-privacy). Protect pending events, pairing keys and sequence state independently of the phone. Target one approved profile, verify the durable outcome before cleanup and reject replay after unlink. Keep server credentials off the watch. |
| Network | Display the selected host before enrollment. Require trusted HTTPS for remote use. Reject cleartext, certificate bypasses and redirects to untrusted hosts. Disclose vendor sync and the optional watch relay separately. |
| Host | Store ciphertext, recipient-specific wrapped keys and minimal metadata. Keep endpoint private keys and readable values out of the service and backups. Use encrypted storage and backups, separate database roles for migrations and runtime, and private network access to PostgreSQL. |
| Logs | Keep values, dates of observations, personal identifiers, tokens, request bodies, export contents and raw query strings out of operational logs and traces. Use counters for failures, latency, stale queues and retry counts, with bounded labels. [OWASP logging guidance](https://cheatsheetseries.owasp.org/cheatsheets/Logging_Cheat_Sheet.html) |
| Security audit | Store opaque actor and wearer references, decision, action, time and policy revision separately under restricted access. Never include measurement values. Treat these events as sensitive. A failed required audit write aborts the protected operation. |

## Operating the optional host

The [hosted trial](deployment.md#network-and-credentials) uses Railway for Spring Boot and Vercel for the dashboard with synthetic data. The mobile path goes directly to the Railway gateway. Review the session cookie, callback and metadata exposure of every browser hop. Keep deployment credentials and traffic separate between [environments](deployment.md#four-environments).

The local and self-hosted Docker Compose reference has a TLS reverse proxy, one Spring Boot container, Keycloak and PostgreSQL with separate application and provider databases and roles. Only the proxy accepts public traffic. Give the provider its own hostname. Keep admin, Actuator and database interfaces private. Use mounted secrets, a non-root application image and pinned releases. The host can be offline without affecting the phone's existing report.

Allow streaming only on the authorized events route. Disable buffering and caching there, bound idle connections and slow writes, and release stream resources on disconnect. Keep raw paths, query strings, session secrets and event contents out of proxy logs. Test reconnects through the deployed proxy and reserve capacity for owner withdrawals.

**Wearer-controlled history.** Apply the [rolling retention windows](database.md#rolling-windows) independently to summaries and optional sample bundles. Advertise the host limits, show the effective dates before enrollment and recheck them on every access. The host may limit retention but cannot widen an existing choice. Extending retention never enables sample sharing or widens a grant. When detail is disabled, require new authorization before publishing it or reissuing recipient scopes.

**Proposed cleanup schedule.** Expiry denies access immediately on the server. Remove retired ciphertext and its envelopes from live storage within 24 hours. Keep deletion markers while a key remains publishable. Remove delivery receipts after seven days. Retain restricted audit events for 90 days and encrypted daily backups for at most 30 days. Explain these separate lifetimes to the wearer. Monitor cleanup lag and retry failures without exposing health metadata. A grant expiring ends that recipient's access, independently of the wearer's storage choice. Check every provider schedule and archive against the [backup limits](deployment.md#backup-and-recovery).

**Recovery rehearsal.** Restore a synthetic backup to an isolated network. Verify the migration version, data integrity and account mapping. Keep sharing disabled, invalidate old sessions, registrations, invitations and grants, and discard restored ciphertext and wrapped keys before reopening. Reconcile deletions, disabled kinds and per-kind cutoffs with a separately protected record of withdrawals and policy changes. If the current policy cannot be recovered, keep publishing disabled. Require fresh pairing, wearer authorization and a rebuild of still-eligible days from the phone. A backup taken before revocation must never reopen access. Prove that both an old session and a delayed batch fail. Record the restore duration and lost interval.

**Failure handling.** Follow the [incident procedures](observability.md#incident-procedures) and [signal access rules](observability.md#signals-and-access). Suspend protected sharing when access or delivery is unsafe. Preserve authenticated withdrawals and deletions wherever verification and durable recording remain possible. A failed required audit write leaves the operation unconfirmed. Reconcile outstanding requests before reopening. A functioning server says nothing about whether a watch is delivering data.

## Release boundary

**Google Play.** The first release is for US adults aged 18 or older. Apply the [consent and privacy controls](privacy-and-publishing.md#consent-decisions) and [submission requirements](privacy-and-publishing.md#google-play-submission) to each released artifact. Reconcile the permissions and data declarations with observed behavior.

**Remote access.** The [family sharing review](privacy-and-publishing.md#family-sharing-review) must resolve each transfer, human reader and the classification of recurring adult monitoring. Review one-time file exports separately. Reading Health Connect records, inviting a relative or choosing another host cannot authorize that flow by itself. See [research entries S14, S24 and S29 to S38](../research/evidence.csv).

**Hosted launch.** Use synthetic data until the [security verification plan](security-verification.md) has evidence for each relevant control. Record who can decrypt stored values, select the operating regions and name an incident contact. Verify account removal, restore and withdrawal with unrelated families. Allow a local-only release to proceed independently when its own checks pass. The [production review](deployment.md#production-review) requires evidence for the actual providers, transfers, agreements, logging and backup settings.
