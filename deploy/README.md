# Deployment files for the synthetic staging trial

The [hosted exercise](../docs/verification/hosted-staging.md) went live on December 16, 2026. **Fictional data only.** Two Vercel projects isolate the public walkthrough and the authenticated browser. Railway runs the private services behind an Nginx gateway. See [hosting decisions](../docs/architecture/deployment.md) and [open release checks](../docs/architecture/security-verification.md#provider-checks-still-open). There is no production mode or automatic Git deployment.

| Component | Measured behavior |
| --- | --- |
| [API image](api/Dockerfile) | Railway built the Java 25 image, the schema job finished and the private API served authenticated requests. The normal API runtime has no schema job. |
| [Gateway](gateway/README.md) | The 451 local route cases passed. Live dashboard, issuer and bearer routes were exercised on two public Railway names. |
| [Identity](identity/README.md) | Optimized Keycloak on a separate private PostgreSQL database served password and time-code sign-in. No self-registration. |
| [Railway](railway/README.md) | Six services and three named volumes. The typed configuration matched the live plan after deployment. |
| [Vercel dashboard](../web/vercel.json) | The dashboard build serves the family page and workers. Only the staging project has the edge secret. |
| [Vercel walkthrough](demo/vercel.json) | Static-only build from the demo entry, plus the [privacy policy](../web/privacy.html) at `/privacy` that Google Play and the phone app link to. No family client, proxy or environment variables. |

### Rebuild the two frontends separately

1. In `web` install locked dependencies with `npm ci`. With both `VITE_SAFEKIN_` origins unset, run `npm run build:demo`. The [check](../web/checks/demo.mjs) rejects unexpected files and protected routes, then adds the static headers. Publish only the contents of `web/build/demo` to the separate static project. Never send it the dashboard routing file, tokens or issuer settings.
2. Use the Vite project rooted at `web` for staging. Include the sibling fixture for type checking and enable access to source files outside the root. Set both validated build origins and both server-side routing variables as described in the [Railway notes](railway/README.md#variables). Verify the output has `family.html` and both workers with no walkthrough HTML. The root redirect and the two navigation links name these two specific deployments. Review them if moving either site.
3. Recheck the [hosted exercise](../docs/verification/hosted-staging.md) in clean browser profiles. Changing a dashboard, issuer or bearer origin also requires a matching desktop build, identity configuration and new pairing. Do not forward existing keys, sessions or queued deliveries.

Use only reviewed source inputs per component. Exclude local data, credentials, reports, browser profiles, signing material, dependency trees, prior outputs and all test account files. Railway image contexts use the repository-relative [Dockerfile allow-list](../.dockerignore). All active Dockerfile bases use pinned digests. Rebuild from reviewed inputs before promotion. Never roll back to an identity provisioning image.

## What the API requires in staging

The service starts in one of two reviewed modes. `safekin.deployment=loopback` is the default and is the local trial, unchanged. `safekin.deployment=staging` is selected by the `staging` profile and requires all of the following before the service starts:

- The web origin, the phone API origin and the issuer are `https` URLs with three different lowercase DNS names, no port, no user information and no address literal. The issuer path is `/realms/safekin`.
- `SAFEKIN_GATEWAY_SECRET` has at least 32 characters. Every request to `/api/v1/**` and `/dashboard/**` must carry exactly one `X-SafeKin-Gateway` header with that value. Any other request gets the same answer as an unknown path.
- Forwarded headers stay untrusted, the management port stays on loopback and the session cookie stays `__Host-safekin` with Secure, HttpOnly, SameSite=Lax and Path=/.
- Every variable of the profile is present. A missing one stops startup with `Missing required variable NAME`.

`/livez` and `/readyz` answer a bare status on the service port for the platform probe. Metrics stay on the loopback management port inside the container.

## Database logins

A managed PostgreSQL service starts with a superuser only. The API image contains two one-off jobs, selected by `SAFEKIN_JOB`:

| Job | Needs | Does |
| --- | --- | --- |
| `bootstrap` | `SAFEKIN_DB_URL`, `SAFEKIN_DB_SUPERUSER`, `SAFEKIN_DB_SUPERUSER_PASSWORD`, `SAFEKIN_DB_MIGRATOR_PASSWORD`, `SAFEKIN_DB_APP_PASSWORD` | Creates or repairs `safekin_migrator` and `safekin_app` and the `migrations` schema. Safe to run again. It then also replaces both passwords. |
| `migrate` | `SAFEKIN_DB_URL`, `SAFEKIN_DB_MIGRATOR_PASSWORD` | Applies the Flyway migrations as `safekin_migrator`. |

`SAFEKIN_DB_URL` is a `jdbc:postgresql://host:port/database` URL without credentials. Each password needs 32 to 128 letters, digits, hyphens or underscores, and the two must differ. Passwords are hashed on the client, so a clear password never enters a SQL statement or a server log. The running API holds the `safekin_app` password only and never runs migrations.
