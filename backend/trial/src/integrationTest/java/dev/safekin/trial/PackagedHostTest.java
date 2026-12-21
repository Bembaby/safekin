package dev.safekin.trial;

import static org.assertj.core.api.Assertions.assertThat;

import dev.safekin.local.BareDatabase;
import dev.safekin.service.Bytes;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs the packaged service jar as a container would: a separate process that gets nothing but environment
 * variables. This covers what the in-process tests cannot: the jar layout, the job switch before Spring
 * starts and the variable names of the staging profile.
 */
class PackagedHostTest {
    private static final String WEB = "https://app.example.test";
    private static final String API = "https://api.example.test";
    private static final String ISSUER = "https://auth.example.test/realms/safekin";
    private final Path jar = Path.of(System.getProperty("safekin.host.jar"));

    @TempDir Path logs;

    private static int free() throws Exception {
        try (var socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    /** Starts the jar with a clean set of variables so nothing leaks in from the machine running the test. */
    private Process start(String name, Map<String, String> variables) throws Exception {
        String launcher = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var builder = new ProcessBuilder(launcher, "-Xmx384m", "-jar", jar.toString());
        builder.environment()
                .keySet()
                .removeIf(key ->
                        key.toUpperCase(java.util.Locale.ROOT)
                                .matches("(SAFEKIN|SPRING|SERVER|MANAGEMENT|LOGGING|JAVA_TOOL|PORT).*"));
        builder.environment().putAll(variables);
        builder.redirectErrorStream(true).redirectOutput(logs.resolve(name + ".txt").toFile());
        return builder.start();
    }

    private String output(String name) throws Exception {
        return Files.readString(logs.resolve(name + ".txt"));
    }

    private int finish(String name, Map<String, String> variables) throws Exception {
        var process = start(name, variables);
        try {
            assertThat(process.waitFor(120, TimeUnit.SECONDS)).as(name + " ended").isTrue();
            return process.exitValue();
        } finally {
            process.destroyForcibly();
        }
    }

    private static Map<String, String> with(Map<String, String> base, String name, String value) {
        var copy = new HashMap<>(base);
        if (value == null) copy.remove(name);
        else copy.put(name, value);
        return copy;
    }

    @Test
    void thePackagedJarRunsTheSchemaJobsAndServesStagingFromEnvironmentVariablesOnly() throws Exception {
        assertThat(jar).isRegularFile();
        String migrator = Bytes.token();
        String runtime = Bytes.token();
        String gateway = Bytes.token();
        try (var database = new BareDatabase()) {
            var job =
                    Map.of(
                            "SAFEKIN_DB_URL", database.url(),
                            "SAFEKIN_DB_SUPERUSER", database.superuser(),
                            "SAFEKIN_DB_SUPERUSER_PASSWORD", database.superuserPassword(),
                            "SAFEKIN_DB_MIGRATOR_PASSWORD", migrator,
                            "SAFEKIN_DB_APP_PASSWORD", runtime);
            assertThat(finish("unknown", with(job, "SAFEKIN_JOB", "deploy"))).isOne();
            assertThat(output("unknown")).contains("SAFEKIN_JOB must be bootstrap or migrate");
            assertThat(finish("early", with(job, "SAFEKIN_JOB", "migrate"))).isOne();
            assertThat(output("early")).contains("Migration failed.").doesNotContain(migrator, runtime);
            assertThat(finish("bootstrap", with(job, "SAFEKIN_JOB", "bootstrap"))).isZero();
            assertThat(output("bootstrap")).contains("SafeKin bootstrap finished.");
            // The migration job needs neither the superuser nor the runtime password.
            var migrate =
                    Map.of(
                            "SAFEKIN_JOB",
                            "migrate",
                            "SAFEKIN_DB_URL",
                            database.url(),
                            "SAFEKIN_DB_MIGRATOR_PASSWORD",
                            migrator);
            assertThat(finish("migrate", migrate)).isZero();
            assertThat(output("migrate")).contains("Migrations applied: 4", "SafeKin migrate finished.");
            assertThat(finish("partial", with(migrate, "SAFEKIN_DB_MIGRATOR_PASSWORD", null))).isOne();
            assertThat(output("partial")).contains("Missing required variable SAFEKIN_DB_MIGRATOR_PASSWORD");

            int port = free();
            int management = free();
            var service = new HashMap<String, String>();
            service.put("SPRING_PROFILES_ACTIVE", "staging");
            service.put("PORT", String.valueOf(port));
            service.put("SAFEKIN_WEB_ORIGIN", WEB);
            service.put("SAFEKIN_API_ORIGIN", API);
            service.put("SAFEKIN_ISSUER", ISSUER);
            service.put("SAFEKIN_WEB_SECRET", Bytes.token());
            service.put("SAFEKIN_GATEWAY_SECRET", gateway);
            service.put("SAFEKIN_DB_URL", database.url());
            service.put("SAFEKIN_DB_APP_PASSWORD", runtime);
            // A container binds every interface and keeps the default management port. This test stays
            // on loopback and on free ports.
            service.put("SERVER_ADDRESS", "127.0.0.1");
            service.put("MANAGEMENT_SERVER_PORT", String.valueOf(management));

            for (String name : List.of("SAFEKIN_GATEWAY_SECRET", "SAFEKIN_DB_APP_PASSWORD", "PORT")) {
                assertThat(finish("without-" + name, with(service, name, null))).as(name).isNotZero();
                assertThat(output("without-" + name)).contains("Missing required variable " + name);
            }
            assertThat(finish("weak", with(service, "SAFEKIN_GATEWAY_SECRET", "too-short"))).isNotZero();
            assertThat(output("weak"))
                    .contains("Staging requires safekin.gateway-secret")
                    .doesNotContain("too-short");
            assertThat(finish("plain", with(service, "SAFEKIN_WEB_ORIGIN", "http://app.example.test")))
                    .isNotZero();
            assertThat(output("plain")).contains("Staging requires").doesNotContain(gateway, runtime);

            var server = start("service", service);
            try {
                RawHttp.Reply ready = null;
                for (int attempt = 0; attempt < 240 && server.isAlive(); attempt++) {
                    try {
                        ready = RawHttp.exchange(port, "GET", "/readyz", "healthcheck.railway.app");
                        if (ready.status() == 200) break;
                    } catch (java.io.IOException notYet) {
                        // The connector is not listening yet.
                    }
                    Thread.sleep(500);
                }
                assertThat(server.isAlive()).as(output("service")).isTrue();
                assertThat(ready).isNotNull();
                assertThat(ready.status()).isEqualTo(200);
                assertThat(ready.body()).isEqualTo("{\"status\":\"UP\"}");
                assertThat(RawHttp.exchange(port, "GET", "/livez", "healthcheck.railway.app").status())
                        .isEqualTo(200);
                assertThat(RawHttp.exchange(port, "GET", "/api/v1/challenge", "api.example.test").status())
                        .isEqualTo(404);
                String header = "X-SafeKin-Gateway: " + gateway;
                assertThat(
                                RawHttp.exchange(port, "GET", "/api/v1/challenge", "api.example.test", header)
                                        .status())
                        .isEqualTo(401);
                assertThat(
                                RawHttp.exchange(port, "GET", "/api/v1/challenge", "app.example.test", header)
                                        .status())
                        .isEqualTo(403);
                var signIn =
                        RawHttp.exchange(
                                port,
                                "GET",
                                "/dashboard/oidc/authorization/keycloak",
                                "app.example.test",
                                header);
                assertThat(signIn.status()).isEqualTo(302);
                assertThat(signIn.headers().get("Location"))
                        .startsWith(ISSUER + "/protocol/openid-connect/auth?");
                // The session cookie keeps its hardened form although this hop is plain HTTP.
                assertThat(signIn.headers().get("Set-Cookie"))
                        .startsWith("__Host-safekin=")
                        .contains("Path=/", "Secure", "HttpOnly", "SameSite=Lax")
                        .doesNotContain("Domain=");
                assertThat(
                                RawHttp.exchange(
                                                port,
                                                "GET",
                                                "/actuator/prometheus",
                                                "api.example.test",
                                                header)
                                        .status())
                        .isEqualTo(404);
                assertThat(
                                RawHttp.exchange(
                                                management,
                                                "GET",
                                                "/actuator/prometheus",
                                                "127.0.0.1:" + management)
                                        .status())
                        .isEqualTo(200);
            } finally {
                server.destroy();
                if (!server.waitFor(20, TimeUnit.SECONDS)) server.destroyForcibly();
            }
            assertThat(output("service")).doesNotContain(gateway, runtime, migrator);
        }
    }
}
