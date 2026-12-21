# Infrastructure, deployment and operations

[Decisions 55 to 65](README.md#architecture-decisions) · [Hosting and Delivery tabs](system-map.html) · [Sessions and access](access-and-operations.md) · [Release exercises](security-verification.md#deployment-and-recovery) · [Development standards](../../CONTRIBUTING.md)

**Design approved December 14, 2026. Synthetic hosting exercised December 16.** Two Vercel projects separate the public tour and authenticated dashboard. The only hosted sender uses the fictional desktop fixture. No private phone sends data. Real sharing stays disabled until the [production review](#production-review) passes for the actual providers and data flows. The offline phone has an independent release path.

## Four environments

| Environment | Purpose | Isolation |
| --- | --- | --- |
| Local | Build and test offline behavior and the optional service. | Use Docker Compose with disposable fixtures, local credentials and a development issuer. |
| Staging | Exercise the entire client, identity, gateway and database path with synthetic families. | Use dedicated provider projects, domains, issuer, clients, keys, stores, backups and release credentials. |
| Demo | Let recruiters explore a fixed fictional history, a correction and loss of access. | Use a separate fixture-only deployment. No family enrollment, real imports, production login, production network access or authentication bypass. |
| Production | Serve approved families after release authorization. | Separate infrastructure, credentials, identities, monitoring and backups. Deny access from previews, the demo and staging. |

Keep pull request previews disposable and synthetic. Never send production credentials, session redirects, copies of production databases or real health data to a preview. A public demo can use fixed scenarios. Staging must exercise real authentication, authorization and encryption with test identities. The demo cannot serve as evidence of those controls.

Keep Docker Compose as the local and self-hosted reference. Supply a TLS gateway, reviewed static files, the same Spring image, Keycloak and PostgreSQL. Document clean install, upgrade, secrets, monitoring, backup and recovery with the first deliverable in `deploy/`. Preserve [host selection and withdrawal](access-and-operations.md#hosted-and-self-hosted-service) across deployments. No automatic forwarding of queued records or credentials to a new operator.

## Network and credentials

The following names are illustrative. Each environment has its own explicit host and redirect allowlists.

| Public origin | Allowed traffic | Destination |
| --- | --- | --- |
| `safekin.example` | Product information and privacy disclosures | Static site with no family session |
| `demo.safekin.example` | Synthetic demonstration only | Isolated demo |
| `app.safekin.example` | React bundle and worker, dashboard API and required sign-in, callback and logout paths | Vercel serves reviewed assets and proxies approved server paths over HTTPS to the Railway Nginx gateway |
| `api.safekin.example` | Android operations under `/api/v1/` | Railway gateway directly, outside the Vercel path |
| `auth.safekin.example` | Public Keycloak sign-in, discovery and protocol routes | Railway gateway to Keycloak |

Use a dedicated gateway origin for Vercel's upstream. Require the gateway to authenticate that upstream path, strip untrusted forwarding headers and reconstruct the canonical public origin. Match the external host, intended client and exact route. Test that a direct call to the upstream cannot bypass the edge policy. Do not rely on the obscurity of the upstream name or an arbitrary forwarded header. The staging files implement the secret request header that Vercel documents for [restricting an origin to Vercel traffic](https://vercel.com/docs/routing/rewrites), described in the [gateway notes](../../deploy/gateway/README.md#how-vercel-is-authenticated). Verify it in staging. If it cannot meet these conditions, change the routing before launch.

Only Nginx accepts public traffic on the Railway side. Keep one Spring Boot service, Keycloak, PostgreSQL 18, the migration job and monitoring on the [private network](https://docs.railway.com/networking/private-networking). No public database TCP proxy, admin console, Actuator, Prometheus or Grafana. Follow [Keycloak proxy guidance](https://www.keycloak.org/server/reverseproxy) for the issuer, trusted forwarding headers and private management port. Use separate application and identity databases and roles. Bound request sizes, rates, concurrent streams, timeouts and connection pools. Reserve capacity for withdrawal and deletion.

### Session cookie and mobile JWT

| Client | Credential | Additional checks |
| --- | --- | --- |
| React | Same-origin Spring MVC session. Trial cookie `__Host-safekin` with Secure, HttpOnly, Path=/, no Domain and SameSite=Lax subject to callback testing. | Spring holds OAuth tokens. Rotate the session at login. Require CSRF protection on mutations, paired browser proof on protected reads and current permission for each view. |
| Android | Short-lived JWT access token from the system browser authorization code flow with PKCE. Send as a bearer token to the mobile API. | Check signature, issuer, audience, expiry, scope, registration, proof and live policy. Rotate refresh tokens and detect reuse. |

Use the separate [security filter chains](api.md#contracts-and-access). Reject mixed credentials, browser bearer access to dashboard routes and cookie authentication on the mobile API. Keep the approved [session limits](access-and-operations.md#session-limits). Neither credential supplies decryption keys. Client proof must survive the gateway without changing what the endpoint signed.

Start with one Spring instance and in-memory dashboard sessions. A restart or deployment can interrupt streams and require a new sign-in. Clear the browser view and reauthorize. Do not count reconnects as deliberate user activity. Review shared session storage, cross-instance revocation and event delivery before adding replicas. Keep the modular application and avoid extra infrastructure until availability or load measurements justify it.

### Browser edge trial

- Allow only the dashboard API and required session routes to reach Spring through [external rewrites](https://vercel.com/docs/routing/rewrites). [`web/vercel.json`](../../web/vercel.json) lists exactly those routes and answers every other `/dashboard` path with 404. Preserve the public callback origin and host-only cookie. Keep application HTML, script and worker assets, security policy and routing configuration under separate web release authority. Reject unexpected content types and redirects. No fallback to the React shell for API errors.
- Explicitly disable rewrite caching on protected paths and use `Cache-Control: private, no-store`. Test two unrelated sessions through the deployed edge. Verify the origin, cookie rotation, CSRF validation, device proof, redirects, errors, logout and cleared state after a restart.
- Disable buffering on the events route. Vercel lists a [120-second external proxy timeout](https://vercel.com/docs/limits#proxied-request-timeout). Measure first delivery, sustained events beyond that interval, forced disconnects and recovery. Do not infer streaming behavior from the published limit. Reconcile through [authorized REST and polling](api.md#dashboard-updates). A transport timeout never extends the [display deadline](api.md#display-deadline).
- The app origin receives its session cookie even on static paths. Vercel can handle that cookie, callbacks, device proofs, request paths, dates, ciphertext and wrapped keys. Railway handles gateway and service traffic. Inspect [Vercel runtime logs](https://vercel.com/docs/logs/runtime) and [Railway network logs](https://docs.railway.com/observability/logs) separately from application logs. Keep raw identifiers and queries out of operational logs. If a provider retains disallowed fields, change the flow or provider before sending real data.

## Staging files

Use the [deployment notes](../../deploy/README.md) for the configuration and the [hosted guide](../verification/hosted-staging.md) for current links and evidence. The [dashboard](https://safekin-staging.vercel.app/family) and [static walkthrough](https://safekin-demo.vercel.app/) are separate Vercel projects. Only the staging project has the gateway routing credentials. Its root redirects to the walkthrough. The public project has no proxy, backend, family worker or shared login. Its CSP denies network connections. The two sites have explicit navigation links.

| Part | File | What it does |
| --- | --- | --- |
| Deployment mode | [`Deployment.java`](../../backend/host/src/main/java/dev/safekin/service/Deployment.java), [`application-staging.properties`](../../backend/host/src/main/resources/application-staging.properties) | `safekin.deployment` is `loopback` (default, the local trial, unchanged) or `staging`. Any other value stops startup. There is no production mode. Staging requires three different `https` DNS origins, a gateway secret of at least 32 characters, untrusted forwarding headers, the loopback management port and the `__Host-safekin` cookie settings. A missing variable stops startup and is named. |
| Gateway rule in the API | [`WebSecurity.java`](../../backend/host/src/main/java/dev/safekin/service/WebSecurity.java) | In staging a request to `/api/v1/**` or `/dashboard/**` without exactly one matching `X-SafeKin-Gateway` header is handled by the chain for unknown paths, before any other check. The exact Host and Origin checks still apply behind the gateway. |
| Platform probe | Same files | In staging only, `GET /livez` and `GET /readyz` answer a bare status on the service port without the gateway header. Prometheus and health details stay on the loopback management port. |
| Database logins | [`DatabaseRoles.java`](../../backend/database-roles/src/main/java/dev/safekin/roles/DatabaseRoles.java), [`SchemaJob.java`](../../backend/host/src/main/java/dev/safekin/service/SchemaJob.java) | One-off jobs in the API image create `safekin_migrator` and `safekin_app` on a managed PostgreSQL 18 server that starts with a superuser only, then apply the migrations. The local cluster uses the same role definition. The running API holds the runtime login only and never migrates. |
| API image | [`deploy/api/Dockerfile`](../../deploy/api/Dockerfile), [`.dockerignore`](../../.dockerignore) | Multi-stage build on Java 25, non-root runtime, context limited to the backend build. |
| Gateway | [`deploy/gateway/`](../../deploy/gateway/README.md) | Three route groups on two or three names, request header allow-list, canonical Host, gateway secret, edge secret check for Vercel, unbuffered events route, no cache, logs without paths or credentials. |
| Identity | [`deploy/identity/`](../../deploy/identity/README.md) | Keycloak 26.8.2 in production mode behind the gateway and the `safekin` realm without users or secrets. |
| Railway | [`deploy/railway/`](../../deploy/railway/README.md) | Infrastructure as Code for six services and three named volumes, every variable with its readers and the order of the first deployment. Railway lists `railway.json` and `railway.toml` as deprecated and stops reading them on 2027-01-01, so that format is not used. |
| Browser bundle | [`origins.ts`](../../web/src/core/api/origins.ts), [`vite.config.ts`](../../web/vite.config.ts) | The dashboard names the web origin and the phone API origin in every proof, pairing digest and record check. A staging build reads both from `VITE_SAFEKIN_WEB_ORIGIN` and `VITE_SAFEKIN_PUBLISHER_ORIGIN` and applies the same origin rules as the API. One value alone, or any other shape, stops the build. A normal build with neither is the loopback trial. Explicit demo mode forbids both and builds only the walkthrough. Nothing at run time can change them. |
| Vercel | [`web/vercel.json`](../../web/vercel.json) | Proxies only the dashboard API and the two sign-in routes to the gateway with the edge secret, maps `/family` to `family.html`, repeats the headers and content security policy of the local preview and disables rewrite caching on dashboard paths. |

**Checked on a development machine.** These results come from the [backend suites](../../backend/trial/src/integrationTest/java/dev/safekin/trial/StagingDeploymentTest.java), the [packaged jar test](../../backend/trial/src/integrationTest/java/dev/safekin/trial/PackagedHostTest.java), the [gateway route check](../../deploy/gateway/check-routes.mjs) and a private Keycloak 26.8.2 process. All of them use loopback, free ports and synthetic values.

- The validation matrix of both modes, and that loopback still rejects every non-loopback setting.
- In staging: concealed answers without, with a wrong and with a repeated gateway header, identical to the answer for an unknown path. Host and Origin denials with the correct header. No trust in forwarded host headers. The probe answers and their denied forms. No Prometheus or Actuator path on the service port.
- The packaged jar runs both database jobs and serves staging from environment variables only, with the hardened cookie on a plain HTTP hop.
- The bootstrap yields the same role attributes as the local cluster, the four migrations apply, and row level security still denies a cross-wearer read through `safekin_app`. The runtime login cannot change the schema or read the migration history.
- The gateway routes, header rules, edge secret, private name lookup, unbuffered events and log content against Nginx 1.30.9 for Windows.
- The realm import, issuer, client rules and a sign-in with password and code on Keycloak 26.8.2.
- The Vercel file against the published schema and the Railway file against the types of the pinned package.
- A bundle built with placeholder staging origins holds them in the page and both workers. A build with one origin or a port produced no output.

### Hosted synthetic path

**Observed on December 16, 2026.** The [standalone demo](../../deploy/demo/vercel.json) uses only a tab-local fixture. Railway built the gateway, API, schema and Keycloak images. Two private PostgreSQL 18 services use separate volumes. The schema job finished before API use. The gateway accepts the bearer API and the secret-protected Vercel upstream on one Railway name. A second gateway name exposes selected realm paths. The browser origin, bearer origin and issuer remain distinct. The infrastructure plan matched the running configuration after deployment. No automatic deploy from Git is enabled.

The [staging desktop target](../../backend/publisher/src/staging/java) fixes these origins at compile time. The ordinary desktop and emulator builds retain loopback. The private Android packages have no hosted sender. A browser performs authorization code with PKCE, returning to one desktop loopback redirect. A bounded issuer clock sample over HTTPS accounts for small PC offsets without changing the PC clock or widening token validity. The desktop encrypts only fixture summaries using temporary keys. A new desktop process needs a fresh enrollment. Both sides verify pairing before a caregiver can read anything.

The [hosted checks](../verification/hosted-staging.md#what-was-checked) exercised the callback, cookie rotation, separate test users, pairing, publication, correction, withdrawal, revocation and sign-out on the live path. A view remained open past 125 seconds. Production limits, guarantees about forwarding or logs, backup expiry, disaster recovery, long-running reliability and preview isolation are still [open exercises](security-verification.md#provider-checks-still-open).

The Docker Compose reference for local and self-hosted use is not part of these files yet.

## Build and release

Use the [verification schedule](testing.md#when-checks-run) for pull requests, nightly regression and release candidates. Record [release evidence](testing.md#evidence-and-defects) separately for the phone, watch and hosting. The service steps below apply when releasing the service. Keep sharing disabled for a local-only release.

1. **Check contributions.** Use GitHub-hosted runners for public fork pull requests, a read-only token, no deployment credentials and no trusted cache writes. Use the repository's GitHub-owned action allowlist and full commit SHA pins. Never execute fork code in a privileged workflow or promote artifacts from an untrusted run. Follow [GitHub secure use](https://docs.github.com/en/actions/reference/security/secure-use).
2. **Check the proposed merge.** Run the [affected suites](../../CONTRIBUTING.md#evidence-required-for-a-change), contract compatibility, dependency and secret scanning, static analysis and documentation checks. Contract changes exercise all clients and Spring. Plan one always-reported required check that fails for failed, cancelled or unexpectedly missing jobs. Require it on main once it reports reliably. The owner reviews and merges through a pull request.
3. **Package the reviewed commit.** Build the API, web assets and Android bundles separately from protected main. Record commit, locked dependencies, artifact digests, provenance, signatures, software bills of materials and compatibility evidence. Verify before promotion. Keep the Android upload key and Google Play release authority apart from the web and API jobs.
4. **Exercise the candidate.** Use the same reviewed artifacts with isolated configuration. In staging, run a fresh install, upgrade, two-family authorization and revocation checks, edge streaming, rollback and a synthetic restore. Verify production-specific routing on a restricted candidate with no family traffic. Record which artifact and configuration were checked. A rebuild needs fresh verification.
5. **Approve the release.** A merge does not deploy to production. Disable automatic production promotion. Restrict deployment jobs to protected refs and [protected environments](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments). The repository owner reviews the exact artifact identifiers and evidence before release. Keep production secrets unavailable until approval. Serialize changes per environment.
6. **Roll out in order.** Run compatible Flyway changes once with a dedicated migration identity. Deploy the verified API image by digest from GitHub Container Registry. Check readiness, previous-client compatibility, denial paths and withdrawal. Promote the independently verified web build. Use a [staged production deployment](https://vercel.com/docs/deployments/promoting-a-deployment) with automatic domain assignment off. Promoting a preview can rebuild it. Smoke-test the public routes and keep Android distribution separate.

### Runtime and secrets

Use a [multi-stage Docker build](https://docs.docker.com/build/building/best-practices/) with a pinned Java 25 builder and minimal non-root runtime. Copy the application artifact only. Exclude local data, reports, credentials and developer files from the build context. Scan the final image. Set CPU, memory and shutdown limits. On shutdown stop accepting new work, finish or roll back transactions, close streams and allow authorized reconnects.

Use separate credentials for web asset promotion, gateway changes, API deployment, Android signing, migrations, application queries, Keycloak, monitoring and backup recovery. A server release credential must have no ability to publish the viewer or change its routes. Give each job only its own credentials. Prefer short-lived workload identity where supported. Otherwise use scoped, rotatable secrets. Inject runtime secrets through protected provider configuration or mounted secret files. Never put them in source, build arguments, layers, frontend variables, logs or test artifacts. Endpoint private keys remain on approved devices.

### Rollback

Keep the last verified compatible API digest and web deployment ID. Stop rollout on failed checks. Restore the compatible component, or issue a forward fix if a schema or security change makes rollback unsafe. Use additive migrations and retire old schema fields only after older clients are supported through the transition. Never rewind the database to roll back code. Recheck grants, revocations, sessions and pairing after rollback.

## Monitoring and response

Follow the [observability and incident response design](observability.md) for decisions 78 to 89. Use private Spring Boot Actuator, Micrometer, Prometheus, Grafana and Alertmanager. Keep liveness independent of external services. Readiness checks the ability to serve safe traffic. Check the public routes and notification delivery independently of the hosting environment.

| Signal | Operator action |
| --- | --- |
| Availability, latency, error rate, CPU, memory, JVM garbage collection, threads and database pool saturation | Check capacity, compare with the previous release and pause rollout on regression. |
| Failed authentication, rejected access, throttling and withdrawal delays | Investigate aggregate changes and protect capacity for revocation. |
| Failed uploads, stale revisions, queue age, open streams, reconnects and polling fallback | Check the gateway, backpressure and client compatibility. These signals describe service operation only. |
| Purge lag, backup age, failed archives and last successful restore exercise | Escalate missed deadlines and verify recovery before relying on the affected copies. |

Use bounded metric labels. Limit opaque request IDs to [sanitized diagnostics](observability.md#structured-logging) and support errors. Keep audit events and recovery records separate. Exercise [emergency suspension](observability.md#emergency-suspension) independently of the application and verify the fallback contact, evidence handling and conditions for reopening. A monitoring failure alone cannot establish an access failure.

## Backup and recovery

The initial recovery point objective (RPO) is **24 hours**. Measure how much recent recoverable service state would be lost. The recovery time objective (RTO) is **4 hours** to restore safe service. Test both quarterly and before release tags. Track the time to re-pair and rebuild individual histories separately. These targets cannot override withdrawal or deletion. The phone retains the canonical history. A server backup cannot recover local-only notes or private endpoint keys.

- Encrypt daily backups of both databases and limit recoverable copies to **30 days**. Keep backup access and encryption keys separate from ordinary runtime access. Verify deletion of expired copies, manual snapshots, archives and exports. Apply the existing [live cleanup, receipt and audit deadlines](access-and-operations.md#operating-the-optional-host) independently.
- Railway lists [snapshot retention](https://docs.railway.com/volumes/backups) of 6 days for daily backups, 27 days for weekly backups and 89 days for monthly backups. Inspect defaults on both databases. Disable the monthly schedule before use and check existing copies separately. Evaluate [point-in-time recovery](https://docs.railway.com/volumes/point-in-time-recovery) only after verifying retention for base backups and transaction logs, plus the isolation of the restore destination.
- Restore into quarantine with access and outbound messages disabled. Verify schema and account mappings. Reconcile erasures, withdrawals, disabled record kinds and retention cutoffs from a separately protected, current record. If that record cannot be trusted, keep sharing disabled even beyond the recovery target.
- Invalidate old sessions, registrations, grants and invitations. Discard restored encrypted history and wrapped keys. Confirm old clients, delayed batches and revoked viewers fail. Reopen only after the [recovery exercise](security-verification.md#deployment-and-recovery) passes. Require fresh pairing, explicit wearer approval and a rebuild from eligible local records.

### Local recovery exercise

The [PostgreSQL exercise](../../backend/trial/src/integrationTest/java/dev/safekin/client/RecoveryFlowTest.java) uses two disposable loopback clusters. A test fixture takes a repeatable-read snapshot of the application tables with [binary COPY](https://www.postgresql.org/docs/18/sql-copy.html). The fixture keeps that snapshot in memory. The active test database then processes a grant withdrawal and a different account's removal. The destination blocks the runtime role from connecting while the older copy is present.

[Reconciliation](../../backend/trial/src/integrationTest/java/dev/safekin/local/RecoveryLab.java) compares the restored principals with a current mapping supplied by the test, carries forward disabled accounts, retires previous authority and discards all shared history and keys, including unaffected families' history. Missing input, a mapping mismatch or a failed cleanup leaves the destination closed. Only a verified transaction permits a runtime connection. The API must reject old sessions, invitations and delayed uploads. Fresh pairing can proceed after recovery.

The fixture cannot establish trust in an independent deletion record. It skips provider snapshots, transaction logs, Keycloak restoration, encrypted backup storage and timing objectives. Both clusters are temporary. The interactive lab is never a restore target.

## Production review

Require [provider logging verification](observability.md#provider-verification) and [incident exercises](security-verification.md#operations-exercises) on the actual service paths using isolated synthetic data. Resolve exposures, verify retention and rehearse escalation before enabling real enrollment.

The architecture selects providers for synthetic use. The following published terms and controls need a separate decision for real sharing.

| Check | Evidence needed before enrollment |
| --- | --- |
| Railway | The [published data processing addendum](https://railway.com/legal/dpa) lists no sensitive or special-category data in Exhibit A. Establish whether the exact records, metadata, identity, support, logs and backups are permitted under the applicable agreement. The December 16 reading is in [S39 to S42](../research/evidence.csv). |
| Vercel | The [published data processing addendum](https://vercel.com/legal/dpa) restricts sensitive and special-category customer data. Its [terms](https://vercel.com/legal/terms) require prior written approval for covered HIPAA information. Review the proxy and session path as well as static delivery. The December 16 reading is in [S43 to S46](../research/evidence.csv). |
| SafeKin | Document regions, recipients, readable metadata, retention, incident response and processor terms. Obtain the [family sharing determination](privacy-and-publishing.md#family-sharing-review) for the exact deployment and complete [independent security review](security-verification.md#release-decision). |

Do not infer HIPAA applicability or provider approval from encryption. If terms or technical controls cannot support a flow, keep it disabled and review a different route or host. Update the threat model and map before changing the boundary.
