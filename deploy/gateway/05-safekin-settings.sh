#!/bin/sh
# Runs before Nginx starts (see /docker-entrypoint.d in the official image). The container stops
# here when a setting is missing or has a form that could change the meaning of the rendered
# configuration. A value is never printed, only the name of the variable.
set -eu

fail() {
    echo "safekin-gateway: $1" >&2
    exit 1
}

value_of() {
    eval "printf '%s' \"\${$1:-}\""
}

for name in PORT SAFEKIN_API_HOST SAFEKIN_WEB_HOST SAFEKIN_EDGE_HOST SAFEKIN_AUTH_HOST \
    SAFEKIN_API_UPSTREAM SAFEKIN_IDENTITY_UPSTREAM SAFEKIN_GATEWAY_SECRET SAFEKIN_EDGE_SECRET; do
    [ -n "$(value_of "$name")" ] || fail "missing variable $name"
done

case "$PORT" in
    *[!0-9]*) fail "PORT must be a number" ;;
esac
[ "$PORT" -ge 1024 ] && [ "$PORT" -le 65535 ] || fail "PORT must be between 1024 and 65535"

# Lowercase DNS names with at least two labels. No scheme, port, path or address literal.
for name in SAFEKIN_API_HOST SAFEKIN_WEB_HOST SAFEKIN_EDGE_HOST SAFEKIN_AUTH_HOST; do
    value=$(value_of "$name")
    case "$value" in
        *[!a-z0-9.-]* | .* | *. | -* | *- | *..* | *.-* | *-.*) fail "$name must be a lowercase DNS name" ;;
        *.*[a-z]*) ;;
        *) fail "$name must be a lowercase DNS name" ;;
    esac
    [ "${#value}" -le 253 ] || fail "$name is too long"
done

# The three public names of the API settings must differ. The edge name may equal the API name.
[ "$SAFEKIN_WEB_HOST" != "$SAFEKIN_API_HOST" ] || fail "SAFEKIN_WEB_HOST and SAFEKIN_API_HOST must differ"
[ "$SAFEKIN_WEB_HOST" != "$SAFEKIN_AUTH_HOST" ] || fail "SAFEKIN_WEB_HOST and SAFEKIN_AUTH_HOST must differ"
[ "$SAFEKIN_API_HOST" != "$SAFEKIN_AUTH_HOST" ] || fail "SAFEKIN_API_HOST and SAFEKIN_AUTH_HOST must differ"
[ "$SAFEKIN_EDGE_HOST" != "$SAFEKIN_AUTH_HOST" ] || fail "SAFEKIN_EDGE_HOST and SAFEKIN_AUTH_HOST must differ"
[ "$SAFEKIN_EDGE_HOST" != "$SAFEKIN_WEB_HOST" ] || fail "SAFEKIN_EDGE_HOST and SAFEKIN_WEB_HOST must differ"

# Private targets as name:port, for example api.railway.internal:8080.
for name in SAFEKIN_API_UPSTREAM SAFEKIN_IDENTITY_UPSTREAM; do
    value=$(value_of "$name")
    case "$value" in
        *[!a-z0-9.:-]* | *:*:* | :* | *:) fail "$name must be a private name and a port" ;;
        *:*) ;;
        *) fail "$name must be a private name and a port" ;;
    esac
    case "${value##*:}" in
        *[!0-9]*) fail "$name must end with a port number" ;;
    esac
done

# Letters, digits, hyphen and underscore only, so a secret can never end a quoted Nginx value.
for name in SAFEKIN_GATEWAY_SECRET SAFEKIN_EDGE_SECRET; do
    value=$(value_of "$name")
    case "$value" in
        *[!A-Za-z0-9_-]*) fail "$name may hold letters, digits, hyphens and underscores only" ;;
    esac
    [ "${#value}" -ge 32 ] && [ "${#value}" -le 128 ] || fail "$name needs 32 to 128 characters"
done
[ "$SAFEKIN_GATEWAY_SECRET" != "$SAFEKIN_EDGE_SECRET" ] || fail "the two secrets must differ"

[ -n "${NGINX_LOCAL_RESOLVERS:-}" ] || [ -n "${NGINX_ENTRYPOINT_LOCAL_RESOLVERS:-}" ] \
    || fail "NGINX_ENTRYPOINT_LOCAL_RESOLVERS must be set so private names can be resolved"

# The edge and publisher may use the same DNS name. Their path and secret checks stay separate.
SAFEKIN_PUBLIC_HOSTS="$SAFEKIN_API_HOST $SAFEKIN_AUTH_HOST"
if [ "$SAFEKIN_EDGE_HOST" != "$SAFEKIN_API_HOST" ]; then
    SAFEKIN_PUBLIC_HOSTS="$SAFEKIN_PUBLIC_HOSTS $SAFEKIN_EDGE_HOST"
fi
export SAFEKIN_PUBLIC_HOSTS
set +u
