# SafeKin family API for the synthetic staging trial.
#
# Build context: the repository root (see /.dockerignore).
#   docker build -f deploy/api/Dockerfile -t safekin-api .
#
# Use the verified multi-platform digest as well as the release tag.
FROM eclipse-temurin:25-jdk-noble@sha256:0538ad255ad3893e3598b0b46f0314ae258481d483428c28f0ec3743602ac210 AS build
WORKDIR /workspace
COPY backend/ backend/
COPY tools/family-client/build.gradle.kts tools/family-client/build.gradle.kts
# The wrapper checks the Gradle download against the checksum in gradle-wrapper.properties.
RUN cd backend && sh ./gradlew --no-daemon :host:bootJar

FROM eclipse-temurin:25-jre-noble@sha256:4d4dcd22a86e89648ddee73ca484ae307df38d26c33a7475fe0b0458d2da2c0e
RUN useradd --system --uid 10001 --user-group --no-create-home --shell /usr/sbin/nologin safekin
WORKDIR /app
COPY --from=build /workspace/backend/host/build/libs/safekin-host.jar /app/safekin-host.jar
USER 10001:10001
# The staging profile reads every origin and secret from the environment and stops when one is
# missing. The same image runs the one-off schema jobs when SAFEKIN_JOB is bootstrap or migrate.
ENV SPRING_PROFILES_ACTIVE=staging
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/safekin-host.jar"]
