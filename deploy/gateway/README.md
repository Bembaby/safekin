# Staging gateway

One Nginx process is the only service with a public domain on the Railway side. It separates three route groups. In staging, the API and Vercel upstream share one name and the issuer uses a second. The gateway forwards only allow-listed routes. Everything else gets a 404 from the gateway and never reaches a private service.

| Name | Callers | Routes | Private target |
| --- | --- | --- | --- |
| `SAFEKIN_API_HOST` | Phones | `/api/v1/` | API |
| `SAFEKIN_EDGE_HOST` | Vercel only | `/dashboard/api/v1/`, `/dashboard/oidc/authorization/keycloak`, `/dashboard/oidc/callback` | API |
| `SAFEKIN_AUTH_HOST` | Browsers, phones and the API | `/realms/safekin/protocol/openid-connect/`, `/realms/safekin/login-actions/`, `/realms/safekin/.well-known/openid-configuration`, `/resources/` | Keycloak |
| any other name | Platform probe | `/healthz` | none |

The web client itself is served by Vercel under `SAFEKIN_WEB_HOST`. The gateway never serves that name. It only sends it to the API as the canonical Host of dashboard requests.

## Rules

- **Paths.** Routes are case-sensitive expressions. A path with an encoded character, a `;` parameter, a backslash, a parent segment or an empty segment is refused before routing. The private service receives the path and query exactly as sent.
- **Request headers are an allow-list.** The API receives Accept, Authorization, Content-Type, Cookie, Origin, If-Match, Sec-Fetch-Site, X-CSRF-TOKEN, X-Device-Proof, Content-Encoding and X-HTTP-Method-Override. Keycloak receives Accept, Accept-Language, Authorization, Content-Type, Cookie, Origin and User-Agent. Every other header is dropped, including any `X-SafeKin-Gateway`, `X-SafeKin-Edge`, `X-Forwarded-*`, `Forwarded` or `X-Real-IP` header from a client or an earlier proxy.
- **Canonical Host and gateway secret.** The gateway sets `Host` from its own settings and adds `X-SafeKin-Gateway` with `SAFEKIN_GATEWAY_SECRET`. The API conceals every protected route without that header and still checks the exact Host and Origin.
- **Forwarding headers for Keycloak** are written from fixed values: the issuer name, `https` and port 443. Keycloak trusts them because no client value can reach it.
- **Dashboard updates.** `GET /dashboard/api/v1/grants/{grant}/events` is not buffered and may stay open for 240 seconds between writes. The API sends a comment about every 12 seconds and ends each stream after 180 seconds.
- **No cache.** Nginx stores nothing. An answer written by the gateway itself carries `Cache-Control: no-store`. An answer of a private service keeps its own header.
- **Logs.** The access log holds time, a route label, method, status, upstream status, size and duration. It never holds a path, a query string, a cookie, an authorization header or a client address. The error log is limited to startup failures because Nginx error messages quote the request line.
- **Limits.** Bodies up to 262144 bytes and headers up to 16 KB, the same limits as the API.

## How Vercel is authenticated

This implements the mechanism Vercel documents under [restricting your origin to Vercel traffic](https://vercel.com/docs/routing/rewrites).

1. The owner creates one random value of 32 to 128 letters, digits, hyphens or underscores and stores it twice: as `SAFEKIN_EDGE_SECRET` on the gateway service and as `SAFEKIN_EDGE_SECRET` in the Vercel project.
2. [`web/vercel.json`](../../web/vercel.json) proxies the dashboard routes to `SAFEKIN_GATEWAY_ORIGIN`. On those routes Vercel deletes any `x-safekin-edge` and `x-safekin-gateway` header from the visitor and then sets `x-safekin-edge` from its environment variable.
3. On `SAFEKIN_EDGE_HOST` the gateway forwards a dashboard route only when the request carries exactly one `X-SafeKin-Edge` header with the exact value. A missing, wrong, repeated or differently cased value gets the same 404 as an unknown path.
4. The edge secret is never passed on. The API receives the separate gateway secret.

Limits of this mechanism: the comparison in Nginx is exact but not constant-time, the secret is shared by every Vercel deployment that has the variable, and a rotation needs a short window in which the old value is refused. The live staging route succeeded and a direct dashboard request without the secret returned 404. Visitor header variations, preview isolation and rotation still need separate checks.

`SAFEKIN_EDGE_HOST` may equal `SAFEKIN_API_HOST` when the plan allows fewer public names. The dashboard routes then still need the edge secret and the phone routes do not.

## Settings

The container stops before Nginx starts when one of these is missing or malformed. Only the name of the variable is printed.

| Variable | Form |
| --- | --- |
| `PORT` | Listening port, 1024 to 65535. Railway routes the public domains to it. |
| `SAFEKIN_API_HOST`, `SAFEKIN_WEB_HOST`, `SAFEKIN_EDGE_HOST`, `SAFEKIN_AUTH_HOST` | Lowercase DNS names. Web, API and issuer names differ. The edge name differs from the web and issuer names. |
| `SAFEKIN_API_UPSTREAM`, `SAFEKIN_IDENTITY_UPSTREAM` | Private name and port, for example `api.railway.internal:8080`. Resolved at request time, IPv4 only. |
| `SAFEKIN_GATEWAY_SECRET`, `SAFEKIN_EDGE_SECRET` | 32 to 128 letters, digits, hyphens or underscores. The two differ. |

## Check the routes without Docker

[`check-routes.mjs`](check-routes.mjs) renders the templates the way the container entrypoint does, starts an Nginx binary on a free loopback port in front of two stub services and a stub resolver, and sends raw requests. It needs Node 22 or newer and an Nginx binary, for example the Windows build of the same release from nginx.org.

```
node deploy/gateway/check-routes.mjs <path to the nginx binary>
```

The last recorded run passed 451 of 451 checks with Nginx 1.30.9 for Windows. These are local route tests. The [separate hosted exercise](../../docs/verification/hosted-staging.md) used the deployed image and the Railway private resolver.

## Not included

Rate and connection limits are not set here: the gateway sees the address of the platform edge, not of the caller, and the header that names the caller is unverified. Add limits after the provider behavior has been measured.
