# Railway staging project

[`.railway/railway.ts`](.railway/railway.ts) describes the [synthetic staging deployment](../../docs/verification/hosted-staging.md) as [Railway Infrastructure as Code](https://docs.railway.com/infrastructure-as-code). On December 16, 2026, `railway config plan` matched the active configuration. A plan is read-only. This exercise used direct deployments from reviewed file sets. No Git integration or automatic release is enabled.

The older `railway.json` and `railway.toml` format is not used. Railway lists it as deprecated, does not accept it for new services and stops reading it on 2027-01-01.

## Services

| Service | Source | Public domain | Private port | Health check | Restart |
| --- | --- | --- | --- | --- | --- |
| `gateway` | [`deploy/gateway/Dockerfile`](../gateway/Dockerfile) | API and edge on one name, issuer on a second | 8080 | `/healthz` | On failure |
| `api` | [`deploy/api/Dockerfile`](../api/Dockerfile) | No | 8080 | `/readyz` | On failure |
| `identity` | [`deploy/identity/Dockerfile`](../identity/Dockerfile) | No | 8080, health on 9000 | `/health/ready` | On failure |
| `schema` | [`deploy/api/Dockerfile`](../api/Dockerfile) with `SAFEKIN_JOB` | No | none | none | Never |
| `familydb` | Pinned PostgreSQL 18 image | No, and no TCP proxy | 5432 | Service status | Platform |
| `identitydb` | Pinned PostgreSQL 18 image | No, and no TCP proxy | 5432 | Service status | Platform |

The two PostgreSQL services use separate 2 GiB named volumes in `us-east4-eqdc4a` with daily backup schedules. The 128 MiB identity mount at `/var/lib/safekin/identity` keeps Keycloak deployments sequential. It holds no application state. Identity data lives on `identitydb`. Allow for interrupted sign-in on identity redeploy. Protect volumes from deletion, replacement, resizing or accidental reassignment. Verify actual backup contents, expiry and restore independently.

## Names

| Planning variable | Current public name |
| --- | --- |
| `SAFEKIN_WEB_HOST` | `safekin-staging.vercel.app` |
| `SAFEKIN_API_HOST` and `SAFEKIN_EDGE_HOST` | `gateway-staging-bf50d916.up.railway.app` |
| `SAFEKIN_AUTH_HOST` | `gateway-staging-3eaea18d.up.railway.app` |

Only the gateway receives public domains on Railway. Both generated names target port 8080. They are attached on the platform and skipped by the custom-domain declaration. An optional distinct edge name would need a matching Vercel configuration. The demo at `safekin-demo.vercel.app` has no Railway settings. No custom domain or paid DNS purchase was needed.

## Variables

**Planning environment.** These are read from the shell of the person who runs the CLI. They are not secrets and are not stored by this folder.

| Variable | Meaning |
| --- | --- |
| `SAFEKIN_WEB_HOST`, `SAFEKIN_API_HOST`, `SAFEKIN_AUTH_HOST`, `SAFEKIN_EDGE_HOST` | The four names, lowercase, without scheme. Planning stops when one is missing or two of the first three are equal. |
| `SAFEKIN_REPOSITORY`, `SAFEKIN_BRANCH` | Optional `owner/name` and branch of the repository. Leave both unset for direct source uploads. |
| `SAFEKIN_SCHEMA_JOB` | Set to `bootstrap` for the one plan that creates the database logins. Leave it unset otherwise. |

**Service variables.** "Generated" means Railway creates the value at the first apply and keeps it. "Owner" means the owner types the value into the Railway dashboard and the file keeps whatever is there. No value is ever written into the repository.

| Variable | Origin | `gateway` | `api` | `identity` | `schema` |
| --- | --- | --- | --- | --- | --- |
| `PORT` | File | 8080 | 8080 | 9000, health probe only | |
| `SAFEKIN_API_HOST`, `SAFEKIN_WEB_HOST`, `SAFEKIN_EDGE_HOST`, `SAFEKIN_AUTH_HOST` | Planning environment | reads | | | |
| `SAFEKIN_API_UPSTREAM`, `SAFEKIN_IDENTITY_UPSTREAM` | Private names of `api` and `identity` | reads | | | |
| `SAFEKIN_EDGE_SECRET` | **Owner**, same value in the Vercel project | reads | | | |
| `SAFEKIN_GATEWAY_SECRET` | Generated on `api` | reads | reads | | |
| `SPRING_PROFILES_ACTIVE` | File, `staging` | | reads | | |
| `SAFEKIN_WEB_ORIGIN` | Planning environment | | reads | reads | |
| `SAFEKIN_API_ORIGIN`, `SAFEKIN_ISSUER` | Planning environment | | reads | | |
| `SAFEKIN_WEB_SECRET` | Generated on `identity` | | reads | reads | |
| `SAFEKIN_DB_URL` | Private address of `familydb`, no credentials | | reads | | reads |
| `SAFEKIN_DB_APP_PASSWORD` | Generated on `schema` | | reads | | reads |
| `SAFEKIN_DB_MIGRATOR_PASSWORD` | Generated on `schema` | | | | reads |
| `SAFEKIN_JOB` | File, `migrate` or `bootstrap` | | | | reads |
| `SAFEKIN_DB_SUPERUSER`, `SAFEKIN_DB_SUPERUSER_PASSWORD` | `familydb`, during bootstrap only | | | | reads |
| `KC_HOSTNAME`, `KC_HTTP_ENABLED`, `KC_HTTP_PORT`, `KC_PROXY_HEADERS`, `KC_LOG_LEVEL` | File | | | reads | |
| `KC_DB_URL`, `KC_DB_USERNAME`, `KC_DB_PASSWORD` | `identitydb` | | | reads | |
| `KC_DB_POOL_MAX_SIZE`, `KC_HTTP_POOL_MAX_THREADS`, `JAVA_OPTS_KC_HEAP`, `JAVA_TOOL_OPTIONS` | File, resource limits | | | reads | |

The running API never holds the migration password or a superuser password. The gateway holds no database value. The family database password of the superuser stays on `familydb`, except on `schema` while `SAFEKIN_SCHEMA_JOB=bootstrap` is planned.

**Vercel project** (root directory `web`): `SAFEKIN_GATEWAY_ORIGIN` is `https://` followed by the edge name, and `SAFEKIN_EDGE_SECRET` is the same value as on the gateway. Neither may have a `VITE_` prefix, so neither reaches the browser bundle. Give both to the one environment that serves the staging web name, not to previews. The same environment also needs the two public origins that the dashboard binds into its proofs: `VITE_SAFEKIN_WEB_ORIGIN` is `https://` followed by the web name and `VITE_SAFEKIN_PUBLISHER_ORIGIN` is `https://` followed by the phone API name. These two are meant to reach the bundle. They must equal `SAFEKIN_WEB_ORIGIN` and `SAFEKIN_API_ORIGIN` of the API exactly, or the dashboard refuses every challenge and pairing. A build with only one of them, or with a port or path, stops.

Keep the edge and gateway secrets separate. Do not print rendered variables, log the plan with secret values or rotate a referenced database password without a coordinated database change. A change to the imported client secret must be coordinated with the identity database and API. Existing realm imports are skipped at startup.

## Deployment order

1. Verify the linked project and staging environment in a trusted shell. Run `npm ci` and `npm run check` here. Set the four planning names. Leave repository, branch and bootstrap settings unset for the current deployment. Run `railway config plan` and inspect the proposed diff. Stop if a volume or service would be replaced unexpectedly. Applying a changed plan is a separate write.
2. For a **fresh** environment, start private databases first. Set `SAFEKIN_SCHEMA_JOB=bootstrap` only for the initial role setup. Check that the job succeeded, unset the flag and remove both superuser references on the migration job before proceeding. Do not bootstrap the live database to test the script.
3. Build `schema` and `api` from the same reviewed repository-relative Java build context. Run the migration job to completion before rolling out the API. A successful, stopped job is expected. The long-running API must use its application login only.
4. Start [identity](../identity/README.md) on the private network and verify its management probe. For a new realm only, use an isolated first-start input. Remove all setup variables and replace the temporary image with the standard build. Never publish the management port or point a public domain directly at Keycloak.
5. Start the API and [gateway](../gateway/README.md). Keep repository root as the Docker build context for the three Dockerfiles. Verify the two names, TLS and probes. Deploy the [two Vercel targets](../README.md#rebuild-the-two-frontends-separately) separately. Check the running configuration again and run the [synthetic acceptance checks](../../docs/architecture/security-verification.md#provider-checks-still-open).
6. Keep the running project under cost review. Stopping a local lab does not stop hosted services or billing. Before retiring staging, revoke active access, remove deployment credentials and account for both volumes, snapshots and provider retention. Never reuse a provisioning deployment as a rollback.

## Verification

The pinned IaC types and `npm run check` passed. The active project contains six services and three volumes. The two private database services use the pinned PostgreSQL 18 image. The gateway accepts a shared API and edge host only. The web origin, API origin and issuer must remain distinct. Separate restore exercises are still required.
