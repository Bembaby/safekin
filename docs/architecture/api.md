# REST API and dashboard updates

[Architecture](README.md) · [Dashboard](dashboard.md) · [Data and sync](data-and-sync.md) · [Access and operations](access-and-operations.md) · [Verification](security-verification.md#api-and-dashboard-updates)

**Design accepted, implementation pending.** Android works offline. If a wearer enables sharing, the phone sends encrypted records to Spring Boot over HTTPS. A caregiver's browser fetches the approved view through REST. Server-Sent Events (SSE) tell an open dashboard when to check again. Polling covers interruptions. Neither transport establishes when a watch took a reading or guarantees a timely alert.

## Contracts and access

Define separate [OpenAPI 3.1](https://spec.openapis.org/oas/v3.1.2.html) contracts for Android and the dashboard in `contracts/` before implementing the routes. Include operation IDs, authentication, headers, bounds, success and failure schemas, synthetic examples and the event format. Test stream behavior separately. The inventory below sets the v1 design. Exact schema fields, device proofs and operational limits still need validation.

| Surface | Client and authority | Boundary |
| --- | --- | --- |
| `/api/v1/` | Android, JWT bearer access token from authorization code flow with PKCE | Stateless. Verify signature, issuer, audience, lifetime, scope, registration and phone proof. Reject ID tokens and cookie authentication. |
| `/dashboard/api/v1/` | Same-origin React and TypeScript client, server-managed OIDC session | Host-only Secure, HttpOnly cookie, SameSite policy and CSRF protection for mutations. Keep OAuth tokens server-side. Require paired device proof for protected reads and streams. |
| `/actuator/` | Authorized operators on private infrastructure | Keep management off the public proxy. Expose only required operations. |

The [deployment design](deployment.md#network-and-credentials) keeps the Android gateway separate from the browser origin. In the hosted trial Vercel serves the client and rewrites only approved web paths to Nginx on Railway. Verify the [cookie and JWT split](deployment.md#session-cookie-and-mobile-jwt), canonical external request, host-only cookie and cache controls through the real edge. Reject credentials from the other client.

Use separate [Spring Security filter chains](https://docs.spring.io/spring-security/reference/servlet/configuration/java.html) and deny unmatched requests by default. Explicitly allow the necessary sign-in and callback paths. Reject ambiguous credentials. Apply [object authorization](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html) on every operation, including retries, pages, headers, counts, key retrieval and event delivery. A UUID locates an object. Only the authenticated actor's current permissions authorize an action.

Use Keycloak for both clients and enforce the [session limits and reauthentication rules](access-and-operations.md#session-limits). An authenticated session can redeem an invitation or use authorized recovery controls without possessing a paired browser key. It cannot read records, receive envelopes or subscribe to health updates without pairing. A synced passkey cannot satisfy device proof.

Require a separate, replay-resistant proof of possession for registered phone operations and paired browser reads. Bind it to the current credential, host, operation, resource, query and request body where present. An exact delivery retry can use fresh proof without changing the encrypted body or delivery ID. Define the proof and challenge format in the contracts after independent review. Never put proof in a URL.

### Android

Paths are relative to `/api/v1`. Resolve the owner from the authenticated identity. A fresh owner sign-in can bootstrap registration without an existing phone credential. Limit this exception to enrollment and the [replacement procedure](access-and-operations.md#replacing-the-primary-phone). Require proof of the new installation key. This grants no access to prior devices' keys or records.

| Method and path | Behavior |
| --- | --- |
| `GET /me` | Return the signed-in account's minimal profile and capabilities. |
| `GET /me/devices` · `POST /me/devices` | List manageable devices or register the primary phone after fresh authentication. |
| `DELETE /me/devices/{deviceId}` | Withdraw authorization for a device belonging to this account. Remove affected bindings, sessions and pending key deliveries. |
| `GET /me/upload-policy` | Return effective limits, supported metric and kind pairs, selected windows, date bounds, zone, registration, generation and policy version. Include a strong ETag even for the initial disabled policy. |
| `PUT /me/upload-policy` | Replace the wearer's choices conditionally. Require fresh authentication to widen access. Never silently expand grants. |
| `DELETE /me/upload-policy` | Stop publishing, end outgoing access and request remote erasure. Preserve incoming grants. |
| `POST /me/summary-batches` | One atomic encrypted delivery, up to 100 distinct daily keys and 256 KiB. |
| `POST /me/sample-batches` | One complete encrypted sample day or its authenticated deletion. Separate opt-in. Trial limit of 256 KiB. |
| `POST /me/invitations` · `GET /me/invitations` | Create a scoped invitation or list status. Reveal the short-lived code once. Store only its digest. |
| `DELETE /me/invitations/{invitationId}` | Cancel an outstanding invitation. Revoke a resulting grant separately if already redeemed. |
| `GET /me/grants` · `GET /me/grants/{grantId}` | List outgoing requests and grants or read one with its current ETag. |
| `POST /me/grants/{grantId}/approve` | After fresh authentication and [in-person QR verification](access-and-operations.md#adding-a-caregiver), confirm the exact pending recipient, device, metric and kind pairs, dates and expiry. |
| `PUT /me/grants/{grantId}` | Replace approved scope conditionally. Allow removal of a browser from this grant alone. Require fresh authentication for expansion, verify new devices in person and invalidate obsolete wraps. A revoked grant stays closed. |
| `POST /me/grants/{grantId}/key-envelopes` | Deliver up to 100 wrapped keys within 256 KiB for current records, grant version and approved device. |
| `DELETE /me/grants/{grantId}` | Revoke this outgoing grant and remove its key envelopes in one transaction. |
| `DELETE /me` | After fresh authentication, disable the online account in both roles and request erasure on the disclosed schedule. Local data remains separate. |

### Browser

Paths are relative to `/dashboard/api/v1`. A caregiver can read only incoming grants on an approved device. A person in both roles must enter an independent owner workflow to change their own sharing.

[Visit reports and exports](visit-reports.md) are wearer actions on Android. Neither API offers a report, export or file download operation. Browser access cannot authorize those actions.

For a history page, freshness check or event stream, request one metric and kind with inclusive reporting dates. Intersect them with the live grant, device binding, policy and [rolling window](database.md#rolling-windows). Derive the wearer from that grant. Never combine permissions across grants. A record lookup must independently satisfy the same checks.

| Method and path | Behavior |
| --- | --- |
| `GET /me` · `GET /grants` | Return session identity or incoming grants with minimal status. Pending requests expose no history. |
| `POST /invitations/redeem` | Atomically consume the single-use code from the body and bind the signed-in account to the browser's public keys for device proof and key delivery. Wait for independent pairing and wearer approval. |
| `GET /grants/{grantId}/records` | Return a bounded page for one metric, one kind and a date range. |
| `GET /grants/{grantId}/records/{recordId}` | Recheck the record against the selected grant. Return authorized ciphertext, permitted metadata and only this device's matching wrapped key when available. |
| `GET /grants/{grantId}/freshness` | Return permitted coverage and last accepted change for the view, plus an opaque change marker and [access timing](#display-deadline). Change the marker for corrections, removals and newly available keys, even on older days. Key delivery alone never advances the measurement date. |
| `GET /grants/{grantId}/events` | Open one authorized SSE stream for the selected view. |
| `GET /owner/grants` · `GET /owner/devices` | List outgoing access and manageable devices for recovery. Exclude history and decryption material. |
| `DELETE /owner/grants/{grantId}` · `DELETE /owner/devices/{deviceId}` | Revoke an outgoing grant or disable a lost device belonging to this account after owner verification. |
| `DELETE /owner/upload-policy` · `DELETE /owner/account` | Stop publishing or request account deletion independently of the phone. Require fresh owner authentication. |

Owner controls cannot upload, approve a new key or decrypt records. Removing someone else's browser from one wearer's sharing must leave that browser's unrelated grants intact. Disabling one's own lost device invalidates its sessions and bindings across that account.

## REST conventions

- Use HTTPS, JSON, plural resource collections, lowercase hyphenated path segments, camelCase properties and opaque UUIDs for public IDs. Use ISO 8601 instants with an explicit offset, calendar dates for reporting days and an IANA reporting zone.
- Use dedicated request and response DTOs. Keep JPA entities internal. Apply body and collection limits before expensive work, then Bean Validation and transactional domain checks. Reject unknown request fields, unsupported kinds and ambiguous scopes. Preserve the [legacy summary rule](data-and-sync.md#publishing-to-spring-boot).
- Page by stable reporting day and record ID using a bounded limit and an opaque cursor tied to the caller, device, grant, filters and effective scope. Reauthorize each page. On a changed scope, discard the cursor and restart within current bounds. Never expose out-of-scope totals.
- Keep credentials, device proofs, invitations, keys and health values out of URLs. Treat route identifiers and filters as sensitive metadata. Log route templates and opaque request IDs only, with no raw paths, queries, bodies, event contents or auth headers. Send `Cache-Control: private, no-store` on sensitive responses.
- Keep compatible response additions optional. Require clients to ignore unknown optional response fields and fail closed on unsupported security semantics. Version breaking changes under a new major prefix with a migration plan. Version calculation rules and encrypted formats separately.

### Concurrent changes and delivery retries

For policy and grant replacements, require the exact strong ETag in [If-Match](https://www.rfc-editor.org/rfc/rfc9110.html#section-13.1.1). Compare against the same resource under the policy lock. Check the pending grant version in the approval body against the reviewed scope and device. Never automatically reapply an old expansion after a conflict. An authenticated owner can always withdraw access without fetching a newer version first. Keep withdrawals pending until confirmed, even on older clients.

For record and key batches, use a random delivery ID, generation, policy version and immutable bytes. Follow the [transaction rules](data-and-sync.md#one-transaction-per-batch). Check current authorization, retention and, for wraps, current grant, device and record revision **before** returning a receipt. Within seven days an identical authorized replay returns the original result. A changed target or body under that ID conflicts. The receipt proves a past commit and cannot authorize a key release.

Return counts and one outcome per input index (`applied`, `duplicate` or `stale`) after commit. Roll back the entire batch on a conflict or validation failure. A stale outcome cannot trigger wrapping. After receipt expiry, reconcile revisions and use a fresh ID for rebuilt work. Repeating a withdrawal by the same authorized owner is safe. Reconcile uncertain invitation creation, redemption and approval through current state before another attempt.

### HTTP responses

Return 200 for reads and batch acknowledgements, 201 with a safe Location for a created resource, and 204 for completed operations without a body. Acknowledge scheduled erasure with 202 only after access is disabled and the request is durable. Explain what remains and when it expires.

Use [RFC 9457 Problem Details](https://www.rfc-editor.org/rfc/rfc9457.html) as `application/problem+json` before a response starts. Include `type`, `title`, `status`, a stable machine-readable `code` and an opaque `requestId`. Use the same error format for Spring MVC validation and Spring Security rejections. Omit rejected values, credentials, identifying details, internal exceptions and stack traces. Match the HTTP status. Keep concealed failures indistinguishable.

| Status | Client behavior |
| --- | --- |
| 400 malformed · 413 too large · 415 unsupported media · 422 invalid content | Correct the request. Keep oversized detail local and show the gap. |
| 401 authentication required | Android may renew an expired token once. A challenge for stronger or more recent authentication requires interactive sign-in. Never replay a sensitive change silently. End an invalid browser session and clear the view. |
| 403 forbidden · 404 missing or concealed | Stop. Use the same 404 for unrelated, missing and revoked caregiver resources. Never fall back to polling after authorization fails. |
| 409 conflicting delivery, revision or state | Reconcile the current policy, grant or delivery. Never reuse a delivery ID for changed bytes. |
| 412 stale precondition · [428 missing precondition](https://www.rfc-editor.org/rfc/rfc6585.html#section-3) | Read the current resource and ask the owner to review the change again. |
| [429 rate limited](https://www.rfc-editor.org/rfc/rfc6585.html#section-4) · 503 unavailable | Honor Retry-After. Back off with jitter on retryable operations. |
| 500 unexpected failure | Show a generic failure and request ID. Reconcile uncertain changes before retry. |

Retry timeouts and transient failures only for safe reads, repeatable withdrawals and exact batch retries. Use capped exponential backoff with jitter and respect longer server delays. After five failed mobile delivery attempts, mark delivery stalled and offer manual retry. Preserve pending withdrawal controls and keep local imports working. Limit work by network, account and device with reserved capacity for withdrawals.

## Dashboard updates

**Option B.** The `dashboard` module owns SSE, freshness and scoped reads. The stream carries a single generic refresh signal. Exclude identifiers, dates, counts, metric names, values, ciphertext, keys and reasons. Even timing can disclose a change. A sample-only update must leave a summary-only viewer's stream and freshness marker unchanged.

1. **Open the view.** Check the session, paired browser proof, grant and requested metric, kind and date bounds. Bind the subscription to that session, device, grant and view. Subscribe first, then read the authorized view through REST. Coalesce hints during a read and recheck afterward so a racing change is observed.
2. **After commit.** React to committed changes through public `access` and `history` events within the application. Recheck live authorization and whether the permitted view changed before signaling. Do not signal rollbacks, duplicate deliveries or changes outside the view. Hold no database transaction or pooled database connection open for a stream.
3. **Refresh.** React fetches freshness and any changed records through the normal authorization path. Replace invalidated pages, verify and decrypt locally. Separate the latest covered day from delivery time. A heartbeat, connection or receipt replay can never advance either.
4. **Recover.** On transport interruption, recheck through REST and use bounded polling while the view is active. Stop on denial. Background polls, reconnects and heartbeats must never extend the idle session lifetime. Back off reconnects. Reauthorize on each open, stop fallback polling when streaming resumes and reconcile even if no event arrives. No event replay log is required. Use an independent periodic freshness check to catch a lost hint or a change on another instance.
5. **Stop.** On revocation, session loss, expiry or a change to the authorized scope, close affected streams and invalidate the view. Recheck at grant and retention deadlines even without writes. Clear decrypted state on denial, loss of valid authorization, logout, device or wearer change. On tab suspension, hide protected content and stop background work. Cancel outstanding work and ignore late responses from the old view. Recheck before showing a resumed tab. Already delivered copies cannot be recalled.

**Proposed implementation for testing.** Use [Spring MVC SseEmitter](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-async.html) with `text/event-stream`. If device proof requires a request header, use [streaming Fetch](https://developer.mozilla.org/en-US/docs/Web/API/Fetch_API/Using_Fetch#streaming_the_response_body) with an SSE parser. The [EventSource constructor](https://html.spec.whatwg.org/multipage/server-sent-events.html#the-eventsource-interface) has no custom-header option. Keep device proof out of URLs. Final pairing and recovery protocols require independent review.

Start trials with a 30-second fallback poll and a 60-second maximum between successful access checks, shortened by known expiry or retention boundaries. Hide protected content when that interval lapses without confirmation. Heartbeats cannot renew access. Test timings under load and with suspended tabs. Bound connections, lifetime and pending writes, coalesce hints and disconnect slow readers. Disable proxy buffering and caching on this route. Once streaming has started, close on failure and obtain the next status through an authorized request.

### Display deadline

Use the existing scoped freshness response for the [active browser view](dashboard.md#lifetime-of-a-protected-view). Include two required UTC instants in the planned browser contract. Field names are proposed for contract testing.

| Field | Rule |
| --- | --- |
| `checkedAt` | Server time of the successful authorization decision for this exact session, browser, grant, scope and date range. |
| `recheckBy` | Exclusive deadline to confirm access again. Use the earliest of the maximum check interval after `checkedAt`, session idle or absolute expiry, grant expiry and the next relevant policy or retention cutoff. |

Start with at most 60 seconds. Neither field is a measurement time or a change marker. A check with unchanged records can return new timing without changing the marker or generating an event. Only an authorized freshness response for the current request can renew display time. Record pages, key deliveries, successful stream opens and heartbeats cannot renew it. Enforce current permissions on every operation regardless of a prior deadline.

- Check freshness before displaying the view. Schedule the next check early enough to finish before the deadline. Count the server interval conservatively from the start of the request, including time in transit. Cap it locally at the trial maximum and any earlier known expiry. A delayed response must never start a fresh full interval on arrival.
- Compare both instants with the service clock, not the computer clock alone. The trial browser estimates the difference from the `Date` header of each challenge response under [decision 160](README.md#architecture-decisions).
- Reject missing, invalid, nonpositive, expired or superseded timing. Ignore a late response from an older request. Recheck at display and resume boundaries as well as on a timer. If time becomes uncertain, hide and reauthorize. Account for [suspended clocks](https://developer.mozilla.org/en-US/docs/Web/API/Performance/now#ticking_during_sleep) and system time changes.
- Clear immediately on known denial, logout, invalidation of authority or tab suspension. With a transport interruption, identify the interruption and hide at the deadline if still unconfirmed. An instruction to delay retries never extends display time. Reopen only after a successful scoped check. No offline browser history.
- A display deadline bounds the intended behavior of a cooperating viewer. It cannot retract a copy already delivered or prove that a compromised server has disclosed all current changes.
