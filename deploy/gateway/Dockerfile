# SafeKin staging gateway: the single public entry on the Railway side.
#
# Build context: the repository root (see /.dockerignore).
#   docker build -f deploy/gateway/Dockerfile -t safekin-gateway .
#
# Use the verified multi-platform digest as well as the release tag.
FROM nginx:1.30.9-alpine-slim@sha256:2192246648c6f5e77d39051cc572201eca0eb006a4bad0347eeab4768415b682
# The entrypoint renders the templates into conf.d as the unprivileged user.
RUN rm -f /etc/nginx/conf.d/default.conf && chown -R 101:101 /etc/nginx/conf.d
COPY deploy/gateway/nginx.conf /etc/nginx/nginx.conf
COPY deploy/gateway/templates/ /etc/nginx/templates/
# Source this validation step so envsubst sees the deduplicated list of public names.
COPY --chmod=0755 deploy/gateway/05-safekin-settings.sh /docker-entrypoint.d/05-safekin-settings.envsh
# Only these names are substituted in the templates. Nginx variables such as $host stay untouched.
ENV NGINX_ENVSUBST_FILTER="^(PORT|SAFEKIN_[A-Z_]+|NGINX_LOCAL_RESOLVERS)$" \
    NGINX_ENTRYPOINT_LOCAL_RESOLVERS=1 \
    NGINX_ENTRYPOINT_QUIET_LOGS=1
USER 101:101
