# Keycloak for the synthetic staging trial, in production mode behind the gateway.
#
# Build context: the repository root (see /.dockerignore).
#   docker build -f deploy/identity/Dockerfile -t safekin-identity .
#
# Use the verified multi-platform digest as well as the release tag.
FROM quay.io/keycloak/keycloak:26.8.2@sha256:8671e6d0c04be1cbad611282a4f01180c548af08a2b028686b00245e90c24406 AS build
# Build options. They are fixed in the image so the server can start with --optimized.
ENV KC_DB=postgres
ENV KC_HEALTH_ENABLED=true
RUN /opt/keycloak/bin/kc.sh build

FROM quay.io/keycloak/keycloak:26.8.2@sha256:8671e6d0c04be1cbad611282a4f01180c548af08a2b028686b00245e90c24406
COPY --from=build /opt/keycloak/ /opt/keycloak/
# The realm holds no user and no secret. Its two placeholders are read from the environment at import.
COPY deploy/identity/safekin-realm.json /opt/keycloak/data/import/safekin-realm.json
# The base image already runs as the unprivileged user 1000.
ENTRYPOINT ["/opt/keycloak/bin/kc.sh"]
CMD ["start", "--optimized", "--import-realm"]
