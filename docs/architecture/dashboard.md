# Caregiver dashboard

The [local exercise](../../TESTING.md) has two entrances. The walkthrough at `/` simulates two roles in one tab. The [family trial](family-trial.md) at `/family` uses separate synthetic accounts, a paired browser and signed, encrypted summaries. Neither entrance can read the private phone. Production views must satisfy the [focus and content removal requirements](ui-and-accessibility.md#watch-and-dashboard), including after a context switch or failed authorization.

[Decisions 45 to 54](README.md#architecture-decisions) · [Dashboard tab in the system map](system-map.html) · [Browser API](api.md#browser) · [Pairing](access-and-operations.md#adding-a-caregiver) · [Verification](security-verification.md#caregiver-dashboard)

**Approved design, December 14, 2026. Local trial, December 15, 2026.** A caregiver can use a paired computer to see what one person has shared, when the records were collected and where the history has gaps. The wearer can keep the phone entirely local. The browser needs an online authorization check to display protected data. Hosted sharing remains a separate release decision.

The phone computes and signs the results. Spring Boot authorizes each operation and delivers scoped ciphertext. The paired browser verifies and decrypts the approved records. A dashboard session gives no right to edit another person's data, invite a recipient, generate a visit report or export a file.

## What the caregiver sees

| Area | Behavior |
| --- | --- |
| Overview | Lead with the selected person, measurement, unit, latest readable value and its own date. Include coverage, source, reporting zone and the three time labels below. |
| Health history | Offer 7, 14, 30 and 90 days, 6 and 12 calendar months and custom dates. Show the effective dates permitted by the grant, publishing policy and rolling retention. Keep unavailable days visible within that interval. |
| Family members | List incoming relationships with minimal status. Select one person at a time. Pending invitations expose no history. Never combine grants or preload another person's records. |
| Access and device security | Explain approved metrics, record kinds, dates, expiration and the current browser's pairing status. Offer sign-out and a path to the account's own lost-device controls. |
| Account and recovery | Clear the caregiver view before entering owner controls. Allow authorized recovery, withdrawal or deletion for the signed-in account under [owner rules](access-and-operations.md#lost-devices-and-recovery). Recovery requires no access to anyone's measurements. |

An account may receive and give access independently. The person selector changes the incoming grant. It cannot change who owns an outgoing grant. In-person QR verification and explicit wearer approval on the phone precede the first protected read. New browser profiles and lost keys require new pairing.

### History and coverage

Start with one selected metric per view. A wearer sharing both initial metrics can have a steps option and a sleep option. Selecting another metric opens a separately checked view. Keep one active subscription per view. Avoid a household grid and speculative requests for other scopes.

| First encrypted trial | Display |
| --- | --- |
| Combined daily steps | Whole steps for closed days. Use daily bars and identify that phone steps can contribute. |
| Sleep session duration | Format the supplied seconds as elapsed time. Assign sessions to the day they end in the wearer's zone. Explain that recorded sessions may include naps and time awake. |

Follow the [measurement rules](data-and-sync.md#which-values-count). Preserve the phone's reporting day across time zones. Keep zero distinct from missing or partial coverage. Leave gaps in the chart. A missing total cannot explain what happened on the watch. [Samsung documents variable sync timing](https://developer.samsung.com/health/health-connect-faq.html). Actual device behavior is [unverified](../research/README.md#what-to-verify-on-the-actual-devices).

Keep heart rate, cuff readings, check-ins and notes local in the initial trial. Review additional metrics individually. Later sample timelines require an explicit metric and sample grant, independent retention and keys. A summary-only viewer receives no indication of sample availability, counts, timestamps or changes. The browser can order permitted points and format units. Keep clinical classifications, alerts, predictions and new health calculations out of the dashboard.

Use the same validated rows for charts and [equivalent numerical tables](https://www.w3.org/WAI/tutorials/images/complex/). Include headings, axis labels, units, dates, source and gap text. Make filters, tables, chart alternatives and errors operable by keyboard and screen reader. Preserve focus on an ordinary refresh. On access loss, move focus to a neutral explanation. Avoid color-only status, hover-only details and announcements of sensitive values. Target [WCAG 2.2 AA](https://www.w3.org/TR/WCAG22/).

### Three time labels

| Label | Meaning |
| --- | --- |
| Latest covered day | Latest reporting date covered by the authorized data. An older readable value always carries its own date if a newer day's key is unavailable. |
| Last change received | When the host last accepted a relevant change for this view. An older date may have been corrected. |
| Browser last checked | When this browser last completed a successful authorized freshness check. A heartbeat, failed retry or open connection never advances it. |

Use specific states such as “Partial coverage”, “No recorded data”, “Waiting for access key”, “Unable to verify” and “Connection interrupted”. A missing wrap can leave an authorized record unreadable. A failed signature or context check blocks the record. Never substitute an earlier revision or a zero. After denial remove the protected view and give the same neutral message for a missing, unrelated or revoked resource.

## Frontend boundaries

Build a static React application with Vite, strict TypeScript and [React Router in Declarative Mode](https://reactrouter.com/start/modes). Spring MVC handles the same-origin session and API. A separate frontend server and server rendering add deployment and plaintext handling risks without a requirement for either. Keep route names generic. Do not put a selected person, view filters, identifiers, values or invitation codes into navigation URLs, page titles or browser history state.

The local viewer uses CSS Modules, [shared design tokens](ui-and-accessibility.md#visual-language), native controls and written labels in place of icons. Its [daily chart](../../web/src/shared/charts/Daily.tsx) uses SVG and an equivalent HTML table. A zero has a ring. Each kind of gap has a different symbol and text. Arrow keys, Home, End or a deliberate tap inspect a day. Pointer movement alone never announces a reading. A correction or withdrawal clears the old announcement. Locking or losing access removes both the chart and the table. Keep a single web lockfile.

| Location under `web/src/` | Responsibility |
| --- | --- |
| `app/` | Wire routes, providers, adapters, error boundaries and view lifetime. |
| `features/authentication/` | Sign-in, current session and reauthentication. |
| `features/pairing/` | Invitation redemption, QR verification and pending approval. |
| `features/people/` | Incoming relationships and deliberate person selection. |
| `features/dashboard/` | Overview, coverage and freshness labels. |
| `features/history/` | Scoped periods, history pages and authorized detail. |
| `features/access/` | Incoming permissions, expiry and device status. |
| `features/recovery/` | Separate owner actions with fresh authentication where required. |
| `core/api/` | Generated browser types, scoped Fetch requests, Zod validation and safe errors. |
| `core/security/` | Endpoint key handles, proof, signature verification and decryption. |
| `core/session/` | Session state, active view identity, deadlines and cleanup. |
| `core/updates/` | One scoped SSE subscription, reconciliation and fallback polling. |
| `shared/ui/` | Accessible controls and layout. |
| `shared/charts/` | Render typed display rows and matching tables. |
| `testing/` | Synthetic responses, clocks, delayed requests and test adapters. Exclude fixtures from production. |

Features expose small public interfaces. Enforce import boundaries and reject cycles in CI. The application composes features. A feature may use core interfaces and shared components. Keep core independent of React and feature internals. UI components cannot access key handles, construct protected requests or import another feature's internals. Charts receive presentation rows only.

Generate TypeScript types from the dashboard OpenAPI 3.1 contract. Validate responses at runtime with Zod, including limits, identifiers, dates, discriminators, versions and Problem Details. Validate decrypted payloads separately, including the metric, units, quality and expected shape. Accept compatible optional fields without passing them through to the UI. Reject unknown security semantics. Keep transport objects separate from display models. Verify validators against common fixtures and fail CI on generated type drift.

## Lifetime of a protected view

Use React Context for narrow session and controller interfaces and `useReducer` for explicit transitions. Keep component state local. Use one disposable controller per active view in each tab. A global store or general-purpose query cache would add another copy to find and invalidate. Never retain the previous person's data while a new view loads.

1. **Establish the session.** Spring Security handles Keycloak login and holds OAuth tokens. Use the host-only Secure, HttpOnly session cookie and [CSRF protections](access-and-operations.md#sign-in-and-request-checks). An authenticated but unpaired browser may redeem an invitation or enter authorized recovery. Protected history stays locked.
2. **Open one view.** Require pairing and local unlock. Bind a fresh in-memory view identity to the current host, session, account, browser, grant, approved scope, metric, kind and date range. Derive the wearer from the grant on the server. Use one request sequence per refresh so late results cannot replace newer ones, even when switching away and back to the same person.
3. **Subscribe and read.** Follow the [SSE and REST sequence](api.md#dashboard-updates). Subscribe first, then fetch scoped freshness and bounded pages. Reconcile changes during a read before publishing mixed revisions. Prove device possession on each protected call. Recheck access and the current view identity after asynchronous work and before displaying any result.
4. **Verify and render.** Check the pinned phone signature, context, version, revision and wrapped key binding. Decrypt locally, validate and retain only the rows required for this view. An invalidation removes obsolete rows, including when replacement keys have yet to arrive.
5. **Refresh or suspend.** A generic signal prompts an authorized read. Coalesce repeated signals. Reconcile periodically even on a healthy stream. On transport failure recheck through REST and use bounded fallback polling. Observe the [access deadline](api.md#display-deadline) independently of polling. A denied request stops retries.
6. **Close and clear.** On a switch, scope change, logout, denial, expiry or suspension, hide the old view immediately and invalidate its identity. Close streams, abort reads, cancel timers and dispose of temporary keys, workers and display rows. Reset the [React subtree](https://react.dev/learn/preserving-and-resetting-state) including chart tooltips, tables and accessibility text. Ignore late pages, stream events and worker replies. Preserve unrelated grants.

Handle a [hidden document](https://developer.mozilla.org/en-US/docs/Web/API/Document/visibilitychange_event), page exit and [history restoration](https://developer.mozilla.org/en-US/docs/Web/API/Window/pageshow_event). Stop protected work while hidden. Start a new check before showing anything on resume, including after a back or forward navigation. Send only a generic invalidation across tabs on logout or account change. Each tab clears independently and trusts only the next server check. A missed notification cannot extend access.

## Key custody and delivery

Evaluate a dedicated Web Worker for signature checks, unwrapping, decryption and validation. Accept a bounded set of typed operations bound to the current view. Return only validated presentation fields or safe error codes. Stop the worker when its view closes. The worker can keep expensive work away from rendering. Hostile same-origin code may still request operations or capture displayed values.

| Material | Storage rule |
| --- | --- |
| OAuth and refresh tokens | Spring Boot only. Never return them to React. |
| Device proof and recipient private keys | Evaluate distinct non-extractable Web Crypto keys in IndexedDB with reviewed local unlock. Bind key selection to the approved host, account and device. Scope phone pins to the verified relationship. |
| Trial revision evidence | Keep revision numbers and hashes inside the encrypted pairing entry. Confirm each displayed range against the latest local evidence. Apply the [paired browser limitations](family-trial.md#revision-checks-on-a-paired-browser). |
| Health values, decrypted rows and temporary content keys | Active memory only. No persistent health cache, query persistence, service worker or offline history. |
| Preferences | Only non-sensitive display settings such as theme may persist separately. |

Keep pairing keys distinct from short-lived content keys. Re-pair after key loss. Review local unlock, isolation on a shared browser, protocol interoperability and trusted revision checkpoints before launch. A new client cannot establish freshness against a malicious host from that host's responses alone. [Web Crypto](https://www.w3.org/TR/webcrypto/#security-considerations) cannot guarantee hardware protection, secure erasure or safety from injected scripts. Follow the [key separation and recovery design](access-and-operations.md#key-separation). Keep real sharing disabled until independent review.

Publish the reviewed static bundle and worker assets through the [trusted web origin](access-and-operations.md#viewer-integrity) using separate release credentials. Restrict executable content, worker and connection sources with CSP, block framing and serve expected content types. Use private, no-store responses for sensitive content. Exclude third-party scripts, analytics, session replay, plaintext debugging and production health snapshots. No clipboard, export or onward sharing action for received measurements. A recipient can still make an external copy. Exercise the [Vercel and Railway browser path](deployment.md#browser-edge-trial) in staging. Keep the public demonstration separate from authenticated staging and production.

## Acceptance evidence

Run the [dashboard security exercises](security-verification.md#caregiver-dashboard) with synthetic data through the packaged client and real security filters. Type-check independently of [Vite transpilation](https://vite.dev/guide/features.html). Use ESLint and Prettier, Vitest for state transitions and clocks, React Testing Library for controls and view cleanup, Playwright for isolated browser sessions and axe-core alongside manual keyboard and screen reader checks. Exercise both the compiled bundle and the deployed proxy configuration.

Use a fixed clock on December 8, 2026 in America/New_York. In this synthetic exercise Alex permits steps and Casey permits sleep. The [daily fixture](health-data.md#synthetic-acceptance-cases) supplies Alex's December 1 through 7 values. The chart and table show six usable days, a December 4 gap and 3,800 steps on December 7. Correct December 2 from 3,600 to 5,600. The last change advances and the covered day stays December 7. A browser check alone advances only the check time. Switch to Casey during the correction and reject the late result. Revoke Alex's grant and confirm Casey remains available.

Require evidence for [hosted launch and Google Play eligibility](access-and-operations.md#release-boundary). The planned [public demo](deployment.md#four-environments) must use isolated synthetic data with no production credentials or authentication bypass.
