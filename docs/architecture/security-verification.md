# Security verification before hosted sharing

Verify accessible authentication and revocation with keyboard, magnification and screen readers. Check the [UX criteria](ui-and-accessibility.md#verification-and-release) on denial, recovery and timeout. [Lab tests](../../TESTING.md) use simulated roles and cannot clear hosted sharing.

[Threat model](SafeKin-threat-model.md) · [Access and operations](access-and-operations.md) · [Deployment](deployment.md) · [API design](api.md) · [Delivery contract](data-and-sync.md) · [Contributing](../../CONTRIBUTING.md)

**Local testing, December 15, 2026.** The [verification record](../verification/README.md) describes the synthetic checks that have run, including [logical restore](deployment.md#local-recovery-exercise). These release criteria still require independent evidence for the actual clients and hosts. Local reporting must work with hosted sync disabled. Use synthetic fixtures for every check.

## What a reviewer should require

Use [OWASP ASVS 5.0.0](https://owasp.org/www-project-application-security-verification-standard/) Level 2 as the proposed application baseline. Review Level 3 requirements for sensitive records, authentication, cryptography and key management. Track the applicable versioned requirements, test evidence, reviewer, exceptions and remediation owner for each release. This checklist does not establish ASVS compliance.

For each protected operation use the [authorization matrix](testing.md#authorization-matrix) to document who may perform it, on whose records, with which device, under what grant and until when. Include both an authorized example and an example that must fail. Apply checks to the production proxy, identity provider, Spring Security filters and PostgreSQL roles in an isolated test environment. Link the [release evidence](testing.md#evidence-and-defects) to the applicable threats and control IDs below.

## Release checks

| ID | Required design | Acceptance evidence |
| --- | --- | --- |
| S1. Account isolation | Deny unmatched endpoints. Enforce decisions in the service and scoped queries. Keep operational roles separate from family access. Use a non-owner database role without row security bypass. Enforce [PostgreSQL row security](https://www.postgresql.org/docs/18/ddl-rowsecurity.html) as a second boundary for wearer-owned data. | Run the family exercise below with real filters, transaction-scoped wearer context and reused pool connections. Missing context must fail closed. Verify background jobs separately. |
| S2. Account takeover | Prefer user-verified passkeys in Keycloak. Require multifactor sign-in for all online accounts. Require phishing-resistant administrator authentication. Reauthenticate for pairing, widening access, device replacement and deletion. Separate browser sessions from mobile bearer tokens. | Run the [identity exercises](#identity-and-encryption) plus expired, wrong-audience and wrong-issuer cases, cross-client credential rejection, recovery, logout and lost-device tests. Verify a stolen account alone cannot obtain a decryption key. [NIST authentication guidance](https://pages.nist.gov/800-63-4/sp800-63b.html) |
| S3. Encrypted delivery | Verify both endpoints in person by QR. Separate proof, signing, wrapping and storage keys. Keep private keys on approved devices. Use a reviewed protocol and independent review of the implementation. | Verify Android-to-browser test vectors, substituted keys, modified records, wrong recipient, rollback, cleared storage, rotation and recovery. Inspect synthetic database and backup contents for readable values or private keys. Test server-only compromise independently from malicious client delivery. |
| S4. Browser trust | Deliver static assets independently from API writes. Use a restrictive [content security policy](https://cheatsheetseries.owasp.org/cheatsheets/Content_Security_Policy_Cheat_Sheet.html), same-origin requests, CSRF checks, no third-party scripts, no persistent health cache and short sessions. | Verify bundle provenance, response types and headers. Reject untrusted origins and missing CSRF tokens. Exercise stale tabs, back navigation, suspended sessions, account changes and responses arriving after logout. Test the supported browser key store and local unlock procedure in the [dashboard exercises](#caregiver-dashboard). |
| S5. Data integrity | Recheck grants inside transactions, including on retries and wrapped-key delivery. Retire previous phone generations, stale revisions and key envelopes. | Test the [replay exercise](data-and-sync.md#replay-exercise), concurrent policy changes, stale writes, grant narrowing, expiry, offline revocation and restoration of a pre-revocation backup. |
| S6. Abuse and availability | Limit requests per account, device and network. Bound bodies, batches, date ranges, page sizes, query time, concurrency and retries. Reserve capacity for revocation and deletion. Expose no management endpoints publicly. | Demonstrate bounded rejection under synthetic overload with no cross-family starvation. Test outages, safe backoff and offline local reports. Track aggregate failures and delivery lag without measurements. |
| S7. Privacy and response | Keep health content, tokens and key material out of logs, URLs, errors and traces. Restrict audit access. Separate infrastructure credentials by role and environment. | Trace a synthetic marker through all sinks, exercise account deletion and retention deadlines, rehearse suspending sharing, rotating credentials, restoring service and assessing notification duties. Verify service staff cannot browse health records. |
| S8. Supply chain | Review dependency changes and artifact provenance. Protect the API image, static bundle and Android signing process separately. Maintain a software bill of materials, scan releases and patch supported versions. | Confirm external contributions lack secrets and deployment credentials. Verify the release commit, dependency locks, signatures, upgrade and rollback in isolation. Verify release isolation and rollback in the [deployment exercises](#deployment-and-recovery). |
| S9. Dashboard updates | Scope subscriptions and polling to the current session, approved device and allowed view. Keep hints generic. | Run the [API and dashboard exercises](#api-and-dashboard-updates) through the deployed proxy. Verify timing isolation, disconnects and expiry with no writes. |
| S10. Android application | Separate foreground access, background imports and publishing. Protect local records, exports and pending work across restart and permission loss. | Run the [Android exercises](android.md#acceptance-exercises) and [local database checks](android-database.md#indexes-and-verification). Include profile isolation, encrypted upgrades, first unlock, backup and transfer exclusion, deleted inputs after expiry, expired exports, offline revocation and the [Wear OS exercises](#wear-os-exercises) when a companion is included. |
| S11. Report exports | Only the wearer can generate and release selected content. Confine temporary file permissions and keep notes out of CSV. | Complete the [handoff tests](#visit-report-exports) before enabling exports in the local app, independently of hosted launch. |

## Wear OS exercises

Use synthetic marks and separate test profiles. Repeat for supported combinations of watch and phone versions. Keep published results free of timestamps, pairing identifiers and device secrets.

| Boundary | Evidence required |
| --- | --- |
| Pairing | Present two available watches and a replacement phone. Require approval on both endpoints. Discovery, a matching package or a copied identifier alone cannot authorize delivery. Verify local revocation on a lost watch and rejection of an old pairing after migration. |
| Local storage | Verify encrypted pending state, backup and transfer exclusions, protected keys, reboot before unlock, storage exhaustion and interrupted writes. No plaintext fallback, discarded older mark or premature success. |
| Request and reply | Verify target, version, authenticity, size, type and sequence. Test a forged success, a late reply for a previous event and mismatched content under a used ID. No unauthorized profile change or queue cleanup. |
| Ordering | Race delivery against deletion and unlink. Crash before and after commit, lose the reply and reconnect. Verify one insert or none, no resurrection after expiry and a distinct removed response. |
| Exposure | Check paths, notifications, inactive displays, diagnostics, backups, hosted traffic and report exports for synthetic markers. Verify declaration of the possible Google relay. Follow the [physical release tests](wear-os.md#release-evidence). |

## Visit report exports

Use two local test profiles, a caregiver browser and synthetic markers distinct to each profile. Run alongside the [report acceptance cases](visit-reports.md#acceptance-evidence).

1. Generate an offline report. Verify the absence of SafeKin network requests and report operations in the browser and both APIs. A caregiver with their own profile cannot export the other person's history through SafeKin.
2. Switch profile, change the selection, correct a measurement, expire detail or erase a note after preview. Require a fresh preview. Verify that excluded data is absent from visible content, PDF metadata, hidden text, CSV cells, filenames, logs, notifications and backup artifacts.
3. Share only the selected file. Verify that the chosen app can read it during the authorized handoff. Deny other files, write access, directory grants and new opens after expiry. Check cancellation, delayed reads, interruption and cleanup after restart. External intents cannot initiate export or supply a trusted profile or arbitrary file path.
4. Exercise local and cloud-backed document destinations, picker cancellation, insufficient space and partial writes. Show the retention warning and any unresolved partial copy. Demonstrate that sweeping private staging never deletes an intentional saved copy.
5. Inspect each CSV as parsed data and in supported spreadsheet readers. Test delimiters, quotes, line breaks, Unicode and formula-like labels with inert synthetic fixtures. Reject uncontrolled text. Preserve numeric values, units, offsets, paired readings and explicit gaps.

## Two-family exercise

1. Create two unrelated synthetic wearers, two independent viewers, one caregiver authorized by both wearers and an operator without a family grant. Pair a different browser for each viewer. Give the shared caregiver steps for one wearer and sleep for the other.
2. Verify each permitted result alongside denied reads of the opposite metric, other dates, unrelated grants, other device keys and unrelated counts or delivery times. Include invitation, replacement, deletion, policy and key-delivery operations. Check that an operator sees no family view.
3. Switch people while an earlier response is pending. Verify that the previous person's name, chart, values and decryption state never appear under the new profile. Repeat after logout and browser history navigation.
4. Revoke one grant while the browser is open and an upload is pending. After commit, the next protected request and pending key release must fail. Check that the second person's grant still works. Previously decrypted copies remain outside server control.
5. Restore a pre-revocation backup while disconnected. Verify old sessions, invitations, devices and queued deliveries cannot restore access. Require fresh pairing and publish only newly authorized history.

## One person in both roles

Use synthetic accounts and independently paired devices. Alex shares steps with Sam and Jo. Casey shares steps with Sam. First prove Alex cannot read Sam's sleep and Jo cannot read Casey's steps. Then Sam separately shares sleep with Alex.

1. With one Sam account, verify outgoing permissions show Sam's sharing with Alex and incoming permissions list Alex and Casey. Reject attempts to manage Alex's recipients from Sam's account. Jo gains no rights to Sam's records.
2. Revoke Alex's grant to Sam while a wrapped key is pending. Simulate a failed key removal and a failed audit write in separate runs. Assert full rollback, no success acknowledgement and a pending withdrawal. Retry successfully and verify a repeated request is safe.
3. Verify Sam's open session and delayed key delivery lose access to Alex's steps. Confirm Jo retains Alex's steps, Alex retains Sam's sleep and Sam retains Casey's steps. Check each query and its returned key envelopes.
4. Disable Sam's publishing. Alex loses Sam's sleep and Sam retains Casey's steps. Delete Sam's account and verify incoming and outgoing access ends while Alex's grant to Jo survives.

## Retention and detail

Use a fixed server clock, synthetic encrypted summaries and irregular sample times. Exercise the [rolling windows](database.md#rolling-windows) through both managed and self-hosted deployments. Record the allowed dates, accepted revisions and removal outcome without logging health values.

| Case | Required evidence |
| --- | --- |
| Legacy client or existing grant | Missing record kind on the original summary route means summary only. An existing grant cannot request samples, envelopes, counts or detail freshness. Unknown kinds fail closed. |
| One day, two kinds | Publish both kinds for the same metric and date. Verify distinct revisions and keys. A summary key cannot open detail. Replacing a sample bundle retires its prior wraps. A changed summary requires its own correction. |
| Separate recipients | Allow one browser summaries and another both kinds. The first has no access to detailed records or metadata, even on an already open session. Withdrawing detail leaves summary permissions intact. |
| Midnight boundary | With the server on December 14, 2026 in the reporting zone, allow December 7 detail under a seven-day setting. Advance to December 15. Deny that detail, keep its eligible summary and reject a late retry even with a prior receipt. Repeat across 23-hour and 25-hour days. |
| Shorten while offline | Show pending on the phone. After confirmation, reject a queued upload and a pending key release for an excluded day. Race the policy write against delivery and verify both commit orders. A delayed purge cannot extend access. |
| Lengthen or change hosts | Raise a window before cleanup runs. Previously excluded dates stay blocked. A host cap reduction applies immediately. A later increase cannot silently restore access, including after a host switch or backup restore. |
| Disabled or oversized detail | Turning off detail blocks samples and their keys. Old grants never regain detail automatically. An oversized day stays local with a visible gap. Its authorized summary can still sync. |
| Cleanup and recovery | Demonstrate live purge within the proposed 24 hours, separate receipt and backup deadlines, and no recovery of expired records or device grants. Verify the phone's local visit report is unchanged. |

## API and dashboard updates

Run the [REST and SSE design](api.md) with two synthetic families, one recipient with summary access and another with separate sample access. Use a controlled server clock. Record pass or fail without saving credentials, real records or identifiable request paths.

| Exercise | Acceptance criteria |
| --- | --- |
| Contract and identity | Validate both OpenAPI documents, examples and client compatibility. Reject swapped or mixed credentials, missing CSRF on browser changes, invalid device proof, unknown operations and public management traffic. First registration cannot bypass pairing. |
| Scope and errors | Try a record ID and page cursor from a different grant. Verify no counts, key envelopes, headers or error details reveal other records. Compare missing and revoked responses. Check Problem Details, request IDs and redacted logs. |
| Concurrent edits | Two clients read one policy ETag. Narrow permissions first. Require 412 for the stale replacement and 428 for a missing precondition. Repeat for grant scope. An outdated client can still revoke. |
| Lost acknowledgement | Commit a mixed batch and lose the reply. Verify identical outcomes by input index on authorized retry. Reject a changed body. Reject obsolete key deliveries after a correction, expiry or grant withdrawal even with a matching receipt. |
| Event isolation | Update only samples. A summary viewer sees no hint or marker change. Test unrelated families, out-of-range dates, duplicates and rollback. Inspect stream frames for excluded metadata. Correct an older authorized day and add a key later. Both changes must become visible on refresh. |
| Connection loss | Change data during initial subscription, drop a hint, stop streaming at the proxy and reconnect. Confirm REST reconciliation, bounded polling and a single active subscription. A reconnect alone never advances the last delivery time. |
| Withdrawal and expiry | Revoke with an open stream and a delayed page response. Deny further requests, close the stream, discard the late result and clear the view. Repeat while polling, offline, with a suspended tab and at the retention boundary without a write. A denial must stop retries. Automatic traffic cannot keep an idle session alive. Other grants stay usable after a single-grant withdrawal. |
| Capacity and cleanup | Exercise slow readers, dropped connections and throttling. Verify bounded memory, no database connection held between events, release on timeout, Retry-After handling and capacity for revocation under load. |

## Caregiver dashboard

Use the [packaged web client](dashboard.md#acceptance-evidence), deployed proxy and two synthetic families. Run these exercises for S1, S3, S4, S7 and S9 alongside the [API exercises](#api-and-dashboard-updates). Use a controlled clock and independent browser profiles. Record the browser, build and test outcome without retaining private payloads or key material.

| Exercise | Required evidence |
| --- | --- |
| Switch during a read | Delay a page, a stream update and a worker reply for Alex. Select Casey and then Alex again. Old results cannot populate either new view. Inspect chart, table, tooltips and accessibility tree. |
| Revoke while open | Commit a withdrawal during a read. Check the next request is denied, the affected stream closes, retries stop and protected content clears. No distinction between missing, unrelated and revoked resources. |
| Second computer | Use the same synced passkey in a fresh profile. Confirm pairing is required before records, keys, freshness or streams become available. Repeat after clearing browser keys. |
| Restore a page | Hide a tab, use back and forward navigation, restore a closed tab and resume after system sleep. Inspect the first visible frame. Require new authorization before showing any records. |
| Network loss and expiry | Drop the connection before grant expiry, a retention cutoff and the idle timeout. The earliest [display deadline](api.md#display-deadline) wins even if Retry-After exceeds it. A response checked at 09:00:00 and due at 09:00:20 that arrives at 09:00:15 has at most five seconds left. Test missing timing, delayed timers and clock changes. |
| Late correction | Apply the December 2 correction in the [dashboard fixture](dashboard.md#acceptance-evidence). Delay the old page and old key. Never restore the older value. Verify all three time labels, a missing day, a reported zero and a deletion. |
| Verification failure | Exercise bad signatures, mismatched wraps, a missing wrap, invalid units, unsupported security versions, a malformed response and a worker crash. Reject unsafe content without logging values or disclosing out-of-scope metadata. |
| Independent relationships | Revoke Alex's grant and keep Casey's usable. Repeat for a reverse grant, a different browser and a summary viewer during a sample-only change. A caregiver can never invoke report generation or change another person's sharing. |
| Logout across tabs | Sign out in another tab, restart with another account and simulate a missed invalidation. No old session can fetch data. Each tab clears on notification, denial or deadline and independently checks before resume. No sensitive inter-tab messages. |
| Data leakage | Trace unique synthetic values through both households, browser storage, navigation, caches, logs, errors and network captures. Inspect the static bundle and worker origins, CSP, framing, response types and deployment permissions. Only the authorized endpoint may display the intended values. |

Run screen reader, keyboard, focus, zoom and contrast checks alongside axe-core. Compare every chart with its table and test an interrupted refresh, device unlock, a lost key and access loss without a mouse. No browser may silently downgrade key protection. Validate the selected worker implementation, key custody and interoperability on each supported browser before enabling real records.

## Identity and encryption

Use a synthetic wearer, two recipients, two browser profiles per recipient and a replacement phone. Exercise the [approved trust boundaries](access-and-operations.md#accounts-and-authorization) against Keycloak, Spring Security, PostgreSQL and the independently delivered client. Keep signing and decryption keys out of fixtures committed to the repository. Generate disposable test keys or use published non-secret test vectors.

| Exercise | Required evidence |
| --- | --- |
| Multifactor sign-in | Confirm both OIDC clients resolve one issuer and subject consistently. A matching email from another issuer confers no access. Test a user-verified passkey and missing user verification. Weak authentication fails the administrator policy. |
| Authentication age | Advance a controlled clock across the five-minute limit. A refreshed token or resumed session with old, missing or insufficient authentication evidence cannot approve a grant, expand access, replace a phone or delete an account. An altered pending request needs new confirmation. |
| Tokens and sessions | Verify five-minute access token expiry, rotation and reuse detection. Revoke the affected refresh token family on reuse. Enforce 15 minutes idle and eight hours absolute in separate runs. Polls, events and reconnects never keep an idle dashboard open. |
| New computer | Sign in with the same synced passkey in another browser profile. Deny records, wraps, freshness and events. Test a reused or expired invitation, incomplete QR exchange, substituted proof or wrapping key, wrong host and mismatched recipient. Verify neither endpoint silently accepts a changed key. |
| Valid pairing | Verify both pinned identities and the exact approved scope. Check a protected read with valid proof, then with only a cookie, a copied device ID, a replay or proof for a different operation. A stolen mobile token without the registered key cannot publish. |
| Cryptography | Test interoperable phone and browser vectors for signatures, encrypted records, wrapped keys and deletions. Reject wrong context, tampering and rollback. Confirm corrections use a new key and a retry preserves ciphertext. Review nonce safety, key rotation and exposure if a recipient private key is lost. |
| Browser loss | Remove one device from one grant. Its unrelated grants and other browsers remain valid. Disable that lost device as its owner and verify all its sessions, bindings, streams and pending wraps end. Notify an independently verified channel on new enrollment and recovery. |
| Phone loss | Recover the account with the old phone offline. An email link alone cannot activate a replacement. Confirm a fresh registration starts with sharing off, stale deliveries fail and old keys stay unavailable. Preserve unrelated incoming grants. Pair recipients again before sending new records. |
| Host compromise | Inspect a synthetic server backup and provider credentials for decryption capability. Verify the phone rejects an unapproved directory key. Independently verify that API release credentials cannot publish scripts, HTML or security policy. Document the residual risk of a compromised web release. |

Keep remote pairing, user-held encrypted backup and a signed desktop viewer outside the first release. Each needs its own design, threat review and verification before enablement.

## Deployment and recovery

Exercise the [hosting design](deployment.md) with synthetic identities and distinct markers for two unrelated families. These checks extend S2, S4, S5, S6, S7, S8 and S9. Record the tested commit, artifact digests, environment, routing and backup policy versions, observed results and unresolved risks. Use sanitized evidence.

| Exercise | Pass condition |
| --- | --- |
| Environment isolation | A fork, preview, demo client and staging account cannot read production resources, call production callbacks or obtain deployment credentials. The public demo cannot enroll a family or accept uploads. The Compose installation passes a clean install and upgrade. |
| Browser edge | Test same-origin login, callback, cookie scope and rotation, logout, CSRF, proof binding and concealed errors through Vercel and Nginx. Reuse the same URL across unrelated sessions. No protected response is cached or served across viewers. Reject direct upstream access and untrusted forwarding headers. |
| Private services | Only the expected gateway paths are reachable. Android JWTs bypass Vercel. Deny swapped credentials. Verify private Keycloak administration, PostgreSQL, Actuator and dashboards. Runtime roles cannot migrate schemas or access the other database. |
| Streaming and restart | Measure first event delivery and ongoing behavior across the documented proxy timeout. Simulate buffering, loss, a Spring restart and a missed hint. Prove the [display deadline](api.md#display-deadline) still clears the view. Reauthorize after restart. Withdrawals remain available under load. |
| Release authority | A failed or missing mandatory job blocks the change. A merge alone cannot publish. Reject a mismatched digest and untrusted artifact. An API deployment cannot change the web bundle, worker, gateway policy or Android signature. Verify owner approval identifies the actual artifacts. |
| Rollback | Stop after a failed migration or readiness check. Test the previous compatible client and image, then a forward fix. No withdrawal, erasure or retention change is undone. |
| Monitoring and privacy | Trigger an outage after startup, database pressure and a failed backup. Verify monitoring detects them. Inspect provider logs, proxy, application, traces and alerts for synthetic markers, full paths, queries, credentials and sensitive labels. Unresolved provider exposure blocks real use. |
| Backup inventory | For application and identity stores, measure the oldest recoverable daily, weekly, manual and archived copy, including transaction logs. No copy exceeds 30 days. Verify scheduled removal and document any control outside the operator's reach. |
| Recovery drill | Back up before a revocation, retention reduction and account deletion. Restore in quarantine. Reconcile a current, independent record of these changes. Retire restored access and discard shared history and wraps. Reject previous sessions, device proofs, invitations and delayed writes. Repeat with an unavailable withdrawal record and confirm sharing stays disabled. |

Run the drill quarterly and before a release tag. Record the interval between the incident and the latest usable recovery point, and the time from outage to a safe, tested service. Compare with the [24-hour and four-hour objectives](deployment.md#backup-and-recovery). Report delayed pairing and history rebuild separately. Preserve a working offline report throughout. A missed objective requires investigation and a repeat exercise. Never reopen access to meet the clock.

### Staging files: local evidence

The [staging files](deployment.md#staging-files) were checked on a development machine with loopback addresses, free ports and synthetic values. These local checks preceded the [first hosted exercise](#first-hosted-exercise) and are listed separately.

| Local check | What it showed |
| --- | --- |
| [`DeploymentTest`](../../backend/host/src/test/java/dev/safekin/service/DeploymentTest.java) | Only `loopback` and `staging` exist. Staging refuses plain HTTP, ports, paths, address literals, single labels, shared hosts, a short gateway secret and weakened server settings. Exactly one matching gateway header is admitted. |
| [`StagingDeploymentTest`](../../backend/trial/src/integrationTest/java/dev/safekin/trial/StagingDeploymentTest.java) | A request without, with a wrong or with a repeated gateway header gets the answer of an unknown path, also for a URL the firewall rejects. The correct header does not replace the Host, Origin, credential or CSRF checks. A dashboard request whose `Sec-Fetch-Site` is `cross-site`, `same-site` or `none` is refused, and the sign-in redirect asks the realm for `prompt=login`. `/livez` and `/readyz` answer a bare status and refuse other methods, queries and suffixes. Prometheus and Actuator are absent from the service port. A missing variable, an unknown mode and a weakened setting stop startup. The bootstrap roles equal the local roles, the migrations apply and `safekin_app` cannot read another wearer or change the schema. |
| [`LoopbackDeploymentTest`](../../backend/trial/src/integrationTest/java/dev/safekin/client/LoopbackDeploymentTest.java) | The gateway header means nothing on loopback and the probe paths do not exist there. |
| [`PackagedHostTest`](../../backend/trial/src/integrationTest/java/dev/safekin/trial/PackagedHostTest.java) | The packaged jar runs the database jobs and serves staging as a separate process from environment variables only. Its output holds no secret. |
| [`check-routes.mjs`](../../deploy/gateway/check-routes.mjs) | Against Nginx 1.30.9: only the listed routes pass on each name, client forwarding and secret headers are dropped, the edge secret is required exactly once and case-sensitively, the events route is not buffered, and the access log holds no path, query, credential or address. |
| [`origins.test.ts`](../../web/src/core/api/origins.test.ts) and a bundle built with placeholder names | The dashboard accepts two different https DNS origins under the same rules as the API and is the loopback trial when a build names neither. One origin alone, a port, a path, an address literal, a single label or a loopback name stops the build before any file is written. The built page and both workers hold the named phone API origin. |
| Private Keycloak 26.8.2 process | The realm imports with the fixed issuer, refuses a wrong redirect, a missing PKCE challenge and direct grants, and issues `acr` 1 with `amr` `pwd` and `otp` after a sign-in with both methods. |

### First hosted exercise

On December 16 the [deployment record](../verification/hosted-staging.md#what-was-checked) added provider evidence to the local checks. A synthetic wearer and paired browser completed the deployed flow. An unrelated session saw no grant. The gateway denied direct dashboard access without its edge secret. Account responses were private and uncached in the samples. Sign-in rotated the session cookie. A live view exceeded 125 seconds. The test also exercised correction, a signed withdrawal, replay refusal, revocation and fresh authentication after sign-out. Selected failures were simulated in the browser. The public walkthrough was tested separately without API traffic.

### Provider checks still open

The table is the full acceptance matrix. Repeat sampled successes for each candidate with synthetic identities. Partial evidence above does not cover every header variant, forbidden origin, proxy limit, failover or recovery case.

| Check | Pass condition |
| --- | --- |
| Direct gateway access | A dashboard route on the edge name without the edge secret, with a wrong one and with two gets 404. A visitor who sends `x-safekin-edge` or `x-safekin-gateway` through Vercel gains nothing. A preview deployment cannot reach the gateway. |
| Private services | `api`, `identity`, `schema` and both databases have no public domain and no TCP proxy. `/actuator`, `/livez`, `/readyz`, `/admin/` and `/realms/master/` return 404 on every public name. |
| Forwarding headers | A request with forged `X-Forwarded-*`, `Forwarded` and `Host` values through Vercel and directly to the gateway reaches the API with the canonical Host only. Record which headers each provider adds. |
| Sign-in | Each fictional account signs in through Vercel, the gateway and Keycloak. The callback lands on the web name, the cookie is `__Host-safekin` with Secure, HttpOnly, SameSite=Lax, Path=/ and no Domain, and it rotates at login. A second sign-in asks for the password again. After Sign out, the realm asks for the password before it issues another code. |
| Bundle origins | The deployed page and both workers hold the staging web name and phone API name. A signed-in fictional caregiver creates an unlock phrase and receives a challenge that the dashboard accepts. A bundle built for other names refuses it. |
| Cache | The same dashboard URL in two unrelated sessions never returns the other session's answer. Every dashboard answer carries `private, no-store` and no provider cache header reports a hit. |
| Events | Measure the first event, a stream beyond 120 seconds, a forced disconnect and recovery. The display deadline clears the view when the stream is cut. |
| Health | Each service becomes healthy through its probe. A failed readiness check keeps the previous deployment in place. |
| Database logins | On the managed server the two logins have the attributes the local test asserts. The API runs with `safekin_app` only. The superuser reference is gone from `schema` after bootstrap. |
| Images | Each image builds from the pinned digests, runs as a non-root user and contains no source, test data or credential. |
| Logs | Railway and Vercel logs for a synthetic session hold no query string, cookie, authorization header, device proof or record identifier. |

## Operations exercises

These checks extend S1, S3 to S10 and the [monitoring design](observability.md). Use synthetic environments and disposable markers. Record the tested configuration, observations and reviewer. Repeat after changes to providers, instrumentation, access controls or escalation routes.

| Exercise | Required evidence |
| --- | --- |
| Local and browser privacy | Open a local report, simulate a crash and restart. Observe zero SafeKin traffic. Cancel and complete a diagnostic export. Only explicitly approved codes and versions leave the phone. Check the browser for persistent diagnostics, session replay and decrypted data in error reports. |
| Field and retention checks | Trigger validation, authentication, unexpected exception and streaming failures. Verify final log fields, bounded metric labels and absence of markers from errors, traces, alerts and provider copies at every hop. Verify role isolation and expiry for each [record class](observability.md#signals-and-access). Unresolved provider capture blocks enrollment. |
| Probe independence | Deny public management access. Interrupt PostgreSQL without breaking process liveness. Fail the main route with management still healthy. Confirm external detection and distinguish missing probe samples from failed requests. |
| Alert delivery | Cross threshold boundaries and test low traffic. Confirm grouping, notification and receipt. Stop the primary alert route, simulate a missing responder and verify the independent fallback. Keep sensitive payloads out of notifications. |
| Different failure modes | Interrupt log delivery and Grafana. Confirm bounded buffering and continued safe operations. Fail a required audit write separately. Confirm rollback and pending status. Simulate systemic withdrawal failure and verify immediate escalation. |
| Independent suspension | Exercise the private pause with the application or ordinary sign-in impaired. Test direct and proxied traffic, open streams, pending uploads, retry, key release and new approvals. Restart and roll back while paused. Confirm no bypass or automatic reopening. |
| Recovery and evidence | Try both available and unavailable owner controls. Verify no false success. Withhold the current recovery record and keep sharing closed. Reconcile outstanding controls, prove denied and unrelated reads, then require authorization to resume. Review the incident timeline, impact assessment, notification decision and restricted evidence expiry. |

## Privacy and distribution exercises

Run the applicable [US release checks](privacy-and-publishing.md#release-evidence) against each candidate with synthetic profiles. Retain a sanitized outcome for each case. A declaration or design document alone cannot pass an exercise.

| Exercise | Expected result |
| --- | --- |
| Eligibility and control | Try an ineligible user, an existing installation and direct browser enrollment. A helper or invited relative cannot approve on the wearer's behalf. No account, identifier upload or permission prompt precedes the appropriate choice. |
| Decline and revoke reads | Approve steps only. Decline sleep, heart rate, history and background reads. Revoke steps in Android during a refresh and restart. Denied data is never read after revocation takes effect. Explain partial history. Manual entries and offline reports remain usable. |
| Change a decision | Upgrade with a new purpose, longer window, new host, additional category or different recipient. Old approvals cannot expand access. Verify the applicable notice and decision revisions. No local permission history leaves the device. |
| Revoke offline | Revoke a grant offline with a key delivery pending. Switch hosts, restart and reconnect. Show pending until durable confirmation from the original host. Reject late deliveries and the old browser's next read. Preserve unrelated grants. |
| Handoffs | Cancel an export, change the selected report after preview and decline diagnostics. No transfer occurs. Verify separate approvals for the exact permitted files. Explain which copies the wearer can no longer recall. |
| Requests and erasure | Test access, correction, export, refusal and appeal. Uninstall and request account deletion via the web. Verify both grant directions, identity-provider erasure, downstream handling and backup expiry. Restore an older copy and confirm no access returns. |
| Real release traffic | Compare signed phone and watch artifacts, manifests, dependencies, network behavior and processor records with the inventory. Check local setup, crash, background work, permission denial, relay and export separately. No SafeKin service traffic occurs in local mode. |
| Store review | Verify US availability, adult settings, publisher, public notices, device claims, target levels, signing and declarations. Follow the submitted instructions from a clean installation with synthetic data. No test shortcut can reach production records. |
| Unapproved routes | Try deep links, retries, an older client, a different host and remote configuration against a local release. None can enroll real users or connect health records to the synthetic service. Require separate evidence for watch, file and caregiver routes. |
| Incident deadlines | Rehearse a disclosure to a wrong recipient with 499 and 500 synthetic people. Vary their state distribution to separate federal and media thresholds. Record applicability, discovery, the shortest deadline, decision owner and notification path without contacting anyone. |


## Internal protocol review

**December 16, 2026.** An AI assistant read the sender library, the browser security code, the Spring service and the row policies and wrote a findings report. It ran one small experiment outside the repository. It did not run the system, test a physical device or review third-party libraries. It found no way for one account, grant or wearer to reach another's rows, and no way for the service to swap, re-target or roll back a record that a paired browser had already verified. It does not replace the independent review that S3 and the [release decision](#release-decision) require.

| Finding | Severity | Status |
| --- | --- | --- |
| F1. Each endpoint confirmed its own pairing code to itself, so only a person reading 43 characters stood between a hostile service and a substituted key | High | Changed in the trial. Each endpoint now takes the code from the other screen and refuses a mismatch. See [two-way code entry](family-trial.md#two-way-code-entry). The authenticated QR exchange is still required. |
| F2. Ciphertext length revealed the digit count of every shared value | Medium | Changed. Sender, service and browser enforce one 128-byte payload. Metric, day, timing and relationship stay visible to the host. |
| F3. A re-encoded or high-S signature could hide a verified day until the next revision | Low | Changed. The browser refuses a non-canonical signature and records its checkpoint over the signed content. |
| F4. Dashboard sign-out leaves the identity provider session alive | Low | Changed. Each dashboard sign-in sends `prompt=login`, and Spring refuses an authentication time more than two minutes old. Sign out first ends the realm session with the refresh token Spring holds, then clears the local session. The [caregiver exercise](../../web/trial/verify-ui.mjs) checks both against the local realm. |
| F5. A same-site page can spend a signed-in viewer's challenge slots | Low | Changed. The service refuses any dashboard API request whose `Sec-Fetch-Site` header is present and is not `same-origin`, and treats a repeated header as malformed. The two sign-in routes are exempt because the realm redirects to them. A client that sends no fetch metadata still needs the session cookie. |
| F6. Global in-memory caps let a few accounts starve everyone, including withdrawals | Low, hosted only | Open. Make each cap per account or device and keep withdrawal outside any shared ceiling. |
| F7. Two row policies are broader than the queries that use them | Note | Changed. [Migration V4](../../backend/host/src/main/resources/db/migration/V4__recipient_scopes_and_key_versions.sql) limits a recipient to the scopes of a grant addressed to it, and a key envelope to the grant version set for the transaction. |
| F8. Clock windows assume the phone, browser and service share one clock | Note | Changed for the browser. It measures the service clock from the `Date` header of each challenge response and uses the difference for its proof time, the challenge lifetime check and the display deadline. The service accepts a proof issue time up to a minute either side. Both senders still use their own clock, so a phone or desktop sender must stay within about a minute. |
| F9. Android keys have no hardware, user-presence or attestation requirement, and sign-in returns on a custom scheme | Note | Open. Decide before a physical device. |
| F10. Body parsing and session creation happen before authentication with no application limit | Note | Open. Needs per-address limits at the proxy. |
| F11. Narrowing a grant changes the pairing digest, so the browser pin stops matching | Note | Open. Latent until the sender can narrow. |
| F12. Browser storage keeps the device identity and salt in the clear and survives sign-out | Note | Open. Review the unlock phrase rules and derivation cost. |

The review also restated five accepted limits that the design already records: no freshness evidence for a first response or a withheld removal, full trust in the delivered web bundle, revocation that depends on the service, row security that trusts the application, and no rollback protection for a copied phone journal or restored browser profile.

F6 and F10 matter once a host serves many accounts or allows sign-up. The [staging realm](../../deploy/identity/safekin-realm.json) keeps sign-up off. Before any real record, F6, F9 to F12 and those limits need a decision, the [family sharing review](privacy-and-publishing.md#family-sharing-review) needs a written platform answer, and an independent reviewer has to examine the protocol, pairing, key storage, recovery and deployment.

## Release decision

Block hosted use with real records while any isolation, key custody, pairing, recovery, rollback or client delivery question could expose health values. Obtain independent application and cryptography review, remediate and retest material findings, and document residual risks and an incident contact. Verify the [provider agreements and actual data paths](deployment.md#production-review) alongside [distribution eligibility](access-and-operations.md#release-boundary). A passing build alone is insufficient.

Review the [OWASP multi-tenant guidance](https://cheatsheetseries.owasp.org/cheatsheets/Multi_Tenant_Security_Cheat_Sheet.html) when changing identity, query scope or database roles. Repeat the relevant tests for each release and after changes to the hosting environment.
