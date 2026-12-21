# Staging identity

Keycloak 26.8.2 in production mode with its own PostgreSQL database. The service has no public domain. The [gateway](../gateway/README.md) forwards the public paths of the `safekin` realm only. The admin console, the master realm, metrics and health are not reachable from outside.

## Realm

[`safekin-realm.json`](safekin-realm.json) is the same realm that the local trial builds in `infra/local/Identity.ps1`, with these differences:

| Setting | Local trial | Staging file |
| --- | --- | --- |
| Users | Four generated accounts with password and code | None in the normal image. Use a separate first-start import for a fresh trial. |
| `safekin-web` secret | Generated at each start | `${SAFEKIN_WEB_SECRET}`, read from the environment at import |
| `safekin-web` redirect | `http://127.0.0.1:4173/dashboard/oidc/callback` | `${SAFEKIN_WEB_ORIGIN}/dashboard/oidc/callback` |
| `safekin-android` redirects | App scheme and a loopback port for the desktop publisher | `http://127.0.0.1:18882/authorize` only, for the synthetic desktop sender |
| Browser flow name | SafeKin local MFA | SafeKin MFA |

Unchanged: required password and one time code, references `pwd` and `otp` for the `amr` claim, `acr` mapping, audience `safekin-api`, scope `safekin.publish`, PKCE with S256 on both clients, no direct grants, no registration, access tokens of 300 seconds, sessions of 15 minutes idle and 8 hours at most, refresh tokens that cannot be reused.

The import runs at the first start only. Keycloak skips it when the realm exists, so a later change to the file needs a deliberate migration and not a restart.

## Production mode

The [Dockerfile](Dockerfile) builds an optimized image with `KC_DB=postgres` and `KC_HEALTH_ENABLED=true` and starts `kc.sh start --optimized --import-realm`. These runtime options come from the environment. The names were checked against the Keycloak 26.8 guides for [configuration](https://www.keycloak.org/server/all-config), [hostname](https://www.keycloak.org/server/hostname), [reverse proxy](https://www.keycloak.org/server/reverseproxy) and [containers](https://www.keycloak.org/server/containers).

| Variable | Value | Purpose |
| --- | --- | --- |
| `KC_HOSTNAME` | `https://auth.example.test` | Fixed public issuer origin. Production mode refuses to start without a hostname. |
| `KC_HTTP_ENABLED` | `true` | TLS ends at the platform edge. The gateway reaches Keycloak over the private network. |
| `KC_HTTP_PORT` | `8080` | Port the gateway targets. |
| `KC_PROXY_HEADERS` | `xforwarded` | Trust the forwarding headers. The gateway writes them from fixed values and drops every client value. |
| `KC_DB_URL`, `KC_DB_USERNAME`, `KC_DB_PASSWORD` | Identity database | External database, separate from the family database. |
| `PORT` | `9000` | Railway probes the private management listener. The gateway still uses 8080. |
| `SAFEKIN_WEB_ORIGIN`, `SAFEKIN_WEB_SECRET` | Web origin and client secret | Read once by the realm import. The API gets the same secret. |

Health is served on the management port 9000 (`/health/ready`), never on the public port.

Staging uses the superuser of the identity database for Keycloak. A dedicated least-privilege login for Keycloak is a step for the production review.

## Initial synthetic enrollment

The running image imports the [user-free realm](safekin-realm.json). Registration is disabled. Do not recreate the live realm, remove its database or reuse a bootstrap image to reset a sender. Use the [prepared Windows flow](../../docs/verification/hosted-staging.md) for an existing deployment.

For a separate empty synthetic installation, run `node deploy/identity/prepare-synthetic.mjs <empty-directory>` at the repository root. The directory must exist outside the checkout. The generated file refers to startup variables only. In a separate first-start build context place that file at the path of the imported realm. For each of WEARER, CAREGIVER, NEIGHBOR and RELATIVE, supply private `SAFEKIN_STAGING_<ROLE>_PASSWORD` and `SAFEKIN_STAGING_<ROLE>_SEED` values at runtime. Use unrelated synthetic credentials and a protected local provisioner. The 30-second, six-digit TOTP uses SHA-256. Do not add credentials to the image, Git, build arguments, command history or browser assets.

Once imported, replace the first-start image with the standard one, remove all enrollment variables and test a fresh password and code login. Additional disposable identities require a separate controlled setup step. The hosted exercise used temporary administrative access restricted to the identity container, then removed it. No permanent administrator, user seed or registration path is part of this deployment. Account hashes and OTP material in the identity database and provider history still require protection. Never use this arrangement for personal accounts.

## Checks and limits

On December 16 Railway ran the optimized image on its own private PostgreSQL service. Both clients completed staged authentication. The dashboard required fresh credentials after sign-out and the gateway did not publish the admin console. A small dedicated mount keeps identity deployments sequential. A redeploy can interrupt sign-in. The identity database is authoritative. Exercise restoration, least-privilege access and operator recovery separately before release.
