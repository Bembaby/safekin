// SafeKin synthetic staging on Railway, as Infrastructure as Code.
//
// Railway reads this file only through its CLI, on the machine of the person who runs it:
//   cd deploy/railway
//   npm ci
//   railway config plan     (preview, changes nothing)
//   railway config apply    (asks before it changes the project)
// The older railway.json and railway.toml format is deprecated. New services cannot use it and
// Railway stops reading it on 2027-01-01, so it is not used here.
//
// Nothing in this file names a real host, account, repository or secret. The public names and the
// repository come from the environment of the person who runs the CLI. Secrets are generated on
// Railway or kept as they were set there. See ../README.md for every variable and the order of the
// first deployment.

import { defineRailway, github, image, preserve, project, service, volume } from "railway/iac";

declare const process: { env: Record<string, string | undefined> };

/** A lowercase DNS name such as api.example.test, read from the planning environment. */
function hostName(variable: string): string {
  const value = process.env[variable] ?? "";
  if (!/^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z][a-z0-9-]{0,61}[a-z0-9]$/.test(value)) {
    throw new Error(`Set ${variable} to a lowercase DNS name before planning.`);
  }
  return value;
}

// Letters and digits only, so every generated value passes the checks of the API, the gateway and
// the database role setup.
const secret = '${{secret(48, "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789")}}';
const servicePort = "8080";
const region = "us-east4-eqdc4a";
const pg = "ghcr.io/railwayapp-templates/postgres-ssl:18@sha256:902cb64b3f2837c2f00454a5d47de1c89d98831b05e09e3661885821d5ec87c2";

// Both are private image services with named volumes. Keep the exact attachment names so a
// config plan can never substitute a new, empty database by changing a helper's default name.
function database(name: "familydb" | "identitydb") {
  const data = volume(name + "-staging", { sizeMB: 2048, region });
  const instance = service(name, {
    source: image(pg),
    volumeMounts: { "/var/lib/postgresql/data": { ...data, backupSchedules: ["DAILY"] } },
    env: {
      POSTGRES_USER: "postgres",
      POSTGRES_PASSWORD: { generator: secret },
      POSTGRES_DB: "railway",
      PGDATA: "/var/lib/postgresql/data/pgdata",
      PGHOST: "${{RAILWAY_PRIVATE_DOMAIN}}",
      PGPORT: "5432",
      PGUSER: "${{POSTGRES_USER}}",
      PGPASSWORD: "${{POSTGRES_PASSWORD}}",
      PGDATABASE: "${{POSTGRES_DB}}",
      DATABASE_URL: "postgresql://${{PGUSER}}:${{POSTGRES_PASSWORD}}@${{RAILWAY_PRIVATE_DOMAIN}}:5432/${{PGDATABASE}}",
      SSL_CERT_DAYS: "820",
    },
  });
  return { instance, data };
}

export default defineRailway(() => {
  const webHost = hostName("SAFEKIN_WEB_HOST");
  const apiHost = hostName("SAFEKIN_API_HOST");
  const authHost = hostName("SAFEKIN_AUTH_HOST");
  // The name Vercel uses for the gateway. It may be the generated Railway domain of the gateway.
  const edgeHost = hostName("SAFEKIN_EDGE_HOST");
  if (new Set([webHost, apiHost, authHost]).size !== 3 || edgeHost === webHost || edgeHost === authHost) {
    throw new Error("The web, API and issuer names must differ. The edge name may only equal the API name.");
  }

  // owner/name of the repository, for example example-owner/safekin. Without it the services are
  // created without a source and the repository is connected in the dashboard.
  const repository = process.env.SAFEKIN_REPOSITORY;
  const source = repository
    ? { source: github(repository, { branch: process.env.SAFEKIN_BRANCH ?? "main" }) }
    : {};
  const dockerfile = (file: string) => ({ builder: "DOCKERFILE" as const, dockerfilePath: file });

  // Set SAFEKIN_SCHEMA_JOB=bootstrap for the one run that creates the two database logins. Any
  // later plan without it removes the superuser reference from the job again.
  const bootstrap = process.env.SAFEKIN_SCHEMA_JOB === "bootstrap";

  // Two separate PostgreSQL services on the private network. No TCP proxy and no public domain.
  // Daily backups only: add no weekly or monthly schedule (see docs/architecture/deployment.md).
  const { instance: familyDatabase, data: familyData } = database("familydb");
  const { instance: identityDatabase, data: identityData } = database("identitydb");
  const familyJdbc = "jdbc:postgresql://${{familydb.PGHOST}}:${{familydb.PGPORT}}/${{familydb.PGDATABASE}}";
  const identityJdbc =
    "jdbc:postgresql://${{identitydb.PGHOST}}:${{identitydb.PGPORT}}/${{identitydb.PGDATABASE}}";

  // One-off job in the API image. It runs to completion and is never restarted. It is the only
  // holder of the migration password and, during bootstrap, of the superuser reference.
  const schema = service("schema", {
    ...source,
    build: dockerfile("deploy/api/Dockerfile"),
    deploy: { restartPolicyType: "NEVER" },
    env: {
      SAFEKIN_JOB: bootstrap ? "bootstrap" : "migrate",
      SAFEKIN_DB_URL: familyJdbc,
      SAFEKIN_DB_MIGRATOR_PASSWORD: { generator: secret },
      SAFEKIN_DB_APP_PASSWORD: { generator: secret },
      ...(bootstrap
        ? {
            SAFEKIN_DB_SUPERUSER: familyDatabase.env.PGUSER,
            SAFEKIN_DB_SUPERUSER_PASSWORD: familyDatabase.env.PGPASSWORD,
          }
        : {}),
    },
  });

  // Keycloak in production mode. Private: the gateway forwards the public realm paths only.
  // A volume forces a single active deployment during a restart. Keycloak state is in identitydb.
  const identitySingleton = volume("identity-singleton", { sizeMB: 128, region });
  const identity = service("identity", {
    ...source,
    build: dockerfile("deploy/identity/Dockerfile"),
    volumeMounts: { "/var/lib/safekin/identity": identitySingleton },
    // Railway probes the port named PORT. Keycloak serves health on its management port.
    healthcheck: "/health/ready",
    healthcheckTimeout: 300,
    deploy: { restartPolicyType: "ON_FAILURE", restartPolicyMaxRetries: 3 },
    env: {
      PORT: "9000",
      KC_HOSTNAME: `https://${authHost}`,
      KC_HTTP_ENABLED: "true",
      KC_HTTP_PORT: servicePort,
      KC_PROXY_HEADERS: "xforwarded",
      KC_DB_URL: identityJdbc,
      KC_DB_USERNAME: identityDatabase.env.PGUSER,
      KC_DB_PASSWORD: identityDatabase.env.PGPASSWORD,
      KC_LOG_LEVEL: "warn,org.keycloak.events:off",
      KC_DB_POOL_MAX_SIZE: "15",
      KC_HTTP_POOL_MAX_THREADS: "32",
      JAVA_OPTS_KC_HEAP: "-Xms128m -Xmx512m",
      JAVA_TOOL_OPTIONS: "-XX:ActiveProcessorCount=2",
      // Read by the realm import: the redirect origin and the secret of the safekin-web client.
      SAFEKIN_WEB_ORIGIN: `https://${webHost}`,
      SAFEKIN_WEB_SECRET: { generator: secret },
    },
  });

  // The family API. Private: only the gateway can reach it and only with the gateway secret.
  const api = service("api", {
    ...source,
    build: dockerfile("deploy/api/Dockerfile"),
    healthcheck: "/readyz",
    healthcheckTimeout: 180,
    // One instance: dashboard sessions are held in memory.
    replicas: 1,
    deploy: { restartPolicyType: "ON_FAILURE", restartPolicyMaxRetries: 3 },
    env: {
      SPRING_PROFILES_ACTIVE: "staging",
      JAVA_TOOL_OPTIONS: "-XX:ActiveProcessorCount=2 -Xms96m -Xmx384m",
      PORT: servicePort,
      SAFEKIN_WEB_ORIGIN: `https://${webHost}`,
      SAFEKIN_API_ORIGIN: `https://${apiHost}`,
      SAFEKIN_ISSUER: `https://${authHost}/realms/safekin`,
      SAFEKIN_WEB_SECRET: identity.env.SAFEKIN_WEB_SECRET,
      SAFEKIN_GATEWAY_SECRET: { generator: secret },
      SAFEKIN_DB_URL: familyJdbc,
      SAFEKIN_DB_APP_PASSWORD: schema.env.SAFEKIN_DB_APP_PASSWORD,
    },
  });

  // The single public entry. The API and issuer names are custom domains of this service. The edge
  // name can be its generated Railway domain, which this file cannot declare.
  const gateway = service("gateway", {
    ...source,
    build: dockerfile("deploy/gateway/Dockerfile"),
    healthcheck: "/healthz",
    healthcheckTimeout: 60,
    deploy: { restartPolicyType: "ON_FAILURE", restartPolicyMaxRetries: 3 },
    domains: [...new Set([apiHost, authHost, edgeHost])]
      .filter((name) => !name.endsWith(".up.railway.app"))
      .map((domain) => ({ domain, port: Number(servicePort) })),
    env: {
      PORT: servicePort,
      SAFEKIN_API_HOST: apiHost,
      SAFEKIN_WEB_HOST: webHost,
      SAFEKIN_EDGE_HOST: edgeHost,
      SAFEKIN_AUTH_HOST: authHost,
      SAFEKIN_API_UPSTREAM: "${{api.RAILWAY_PRIVATE_DOMAIN}}:" + servicePort,
      SAFEKIN_IDENTITY_UPSTREAM: "${{identity.RAILWAY_PRIVATE_DOMAIN}}:" + servicePort,
      SAFEKIN_GATEWAY_SECRET: api.env.SAFEKIN_GATEWAY_SECRET,
      // The same value is set by the owner on Vercel, so it cannot be generated and hidden here.
      SAFEKIN_EDGE_SECRET: preserve(),
    },
  });

  return project("safekin-staging", {
    resources: [familyData, identityData, familyDatabase, identityDatabase, identitySingleton, schema, identity, api, gateway],
    variables: { ignore: ["RAILWAY_*"] },
  });
});
