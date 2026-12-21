package dev.safekin.trial;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.google.gson.JsonParser;
import dev.safekin.local.BareDatabase;
import dev.safekin.local.TrialDatabase;
import dev.safekin.roles.DatabaseRoles;
import dev.safekin.service.Bytes;
import dev.safekin.service.HostApplication;
import dev.safekin.service.SchemaJob;
import dev.safekin.service.TestSessions;
import java.net.URI;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

/**
 * Starts the service the way a hosted synthetic trial would: a database where only the superuser exists, the
 * one-off bootstrap and migration jobs, then the staging profile with runtime credentials only. Every name
 * here is fictional and every port is ephemeral and bound to loopback.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StagingDeploymentTest {
    private static final String WEB = "https://app.example.test";
    private static final String API = "https://api.example.test";
    private static final String ISSUER = "https://auth.example.test/realms/safekin";
    private static final String GATEWAY = "X-SafeKin-Gateway";
    private final String secret = Bytes.token();
    private final String migrator = Bytes.token();
    private final String runtime = Bytes.token();
    private BareDatabase database;
    private ConfigurableApplicationContext app;
    private MockMvc api;
    private int port;
    private int management;

    private Map<String, String> jobSettings() {
        var settings = new HashMap<String, String>();
        settings.put("SAFEKIN_DB_URL", database.url());
        settings.put("SAFEKIN_DB_SUPERUSER", database.superuser());
        settings.put("SAFEKIN_DB_SUPERUSER_PASSWORD", database.superuserPassword());
        settings.put("SAFEKIN_DB_MIGRATOR_PASSWORD", migrator);
        settings.put("SAFEKIN_DB_APP_PASSWORD", runtime);
        return settings;
    }

    /** The variables the staging profile reads, passed as arguments in place of a process environment. */
    private Map<String, String> hosted() {
        var settings = new TreeMap<String, String>();
        settings.put("spring.profiles.active", "staging");
        settings.put("PORT", "0");
        settings.put("SAFEKIN_WEB_ORIGIN", WEB);
        settings.put("SAFEKIN_API_ORIGIN", API);
        settings.put("SAFEKIN_ISSUER", ISSUER);
        settings.put("SAFEKIN_WEB_SECRET", Bytes.token());
        settings.put("SAFEKIN_GATEWAY_SECRET", secret);
        settings.put("SAFEKIN_DB_URL", database.url());
        settings.put("SAFEKIN_DB_APP_PASSWORD", runtime);
        // The profile binds every interface for the container. A test stays on loopback.
        settings.put("server.address", "127.0.0.1");
        settings.put("management.server.port", String.valueOf(management));
        return settings;
    }

    private static ConfigurableApplicationContext launch(Map<String, String> settings) {
        var arguments = settings.entrySet().stream().map(e -> "--" + e.getKey() + "=" + e.getValue());
        return new SpringApplication(HostApplication.class).run(arguments.toArray(String[]::new));
    }

    private static int run(String job, Map<String, String> settings, List<String> report) {
        return SchemaJob.run(job, settings::get, report::add);
    }

    @BeforeAll
    void start() throws Exception {
        database = new BareDatabase();
        var report = new ArrayList<String>();
        assertThat(run("bootstrap", jobSettings(), report)).isZero();
        assertThat(run("migrate", jobSettings(), report)).isZero();
        assertThat(report).contains("Migrations applied: 4", "SafeKin migrate finished.");
        try (var free = new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            management = free.getLocalPort();
        }
        app = launch(hosted());
        port = Integer.parseInt(app.getEnvironment().getProperty("local.server.port"));
        api = MockMvcBuilders.webAppContextSetup((WebApplicationContext) app).apply(springSecurity()).build();
    }

    @AfterAll
    void stop() throws Exception {
        try {
            if (app != null) app.close();
        } finally {
            if (database != null) database.close();
        }
    }

    private static Map<String, Object> claims(String subject) {
        return Map.of(
                "iss",
                ISSUER,
                "sub",
                subject,
                "acr",
                "1",
                "amr",
                List.of("pwd", "otp"),
                "auth_time",
                Instant.now().truncatedTo(ChronoUnit.SECONDS));
    }

    private MockHttpServletRequestBuilder phone(String method, String path) {
        return phone(method, path, URI.create(API).getAuthority());
    }

    private MockHttpServletRequestBuilder phone(String method, String path, String host) {
        var now = Instant.now();
        Jwt token =
                Jwt.withTokenValue(Bytes.token())
                        .header("alg", "RS256")
                        .issuedAt(now)
                        .expiresAt(now.plusSeconds(300))
                        .claims(c -> c.putAll(claims("synthetic-wearer")))
                        .audience(List.of("safekin-api"))
                        .claim("azp", "safekin-android")
                        .claim("typ", "Bearer")
                        .claim("scope", "openid safekin.publish")
                        .build();
        return request(HttpMethod.valueOf(method), URI.create("/api/v1" + path))
                .header("Host", host)
                .with(jwt().jwt(token));
    }

    private MockHttpServletRequestBuilder browser(String method, String path, MockHttpSession session) {
        return browser(method, path, session, URI.create(WEB).getAuthority());
    }

    private MockHttpServletRequestBuilder browser(
            String method, String path, MockHttpSession session, String host) {
        return request(HttpMethod.valueOf(method), URI.create("/dashboard/api/v1" + path))
                .session(session)
                .header("Host", host)
                .with(oidcLogin().idToken(t -> t.claims(c -> c.putAll(claims("synthetic-caregiver")))));
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder builder, int expected)
            throws Exception {
        var response = api.perform(builder).andReturn().getResponse();
        assertThat(response.getStatus()).as("HTTP status").isEqualTo(expected);
        assertThat(response.getHeader("Cache-Control")).contains("no-store");
        return response;
    }

    private static String code(MockHttpServletResponse response) throws Exception {
        return JsonParser.parseString(response.getContentAsString())
                .getAsJsonObject()
                .get("code")
                .getAsString();
    }

    /** Header names and values of a response, without the random request reference in the body. */
    private static Map<String, List<String>> shape(MockHttpServletResponse response) {
        var headers = new TreeMap<String, List<String>>();
        for (String name : response.getHeaderNames()) headers.put(name, response.getHeaders(name));
        headers.put(":status", List.of(String.valueOf(response.getStatus())));
        return headers;
    }

    @Test
    void aCallerWithoutTheGatewaySecretSeesTheSameAnswerAsForAnUnknownPath() throws Exception {
        var session = TestSessions.signedIn(Instant.now());
        var unknown = send(request(HttpMethod.GET, URI.create("/not-a-route")), 404);
        assertThat(code(unknown)).isEqualTo("unavailable");
        List<MockHttpServletRequestBuilder> withoutSecret =
                List.of(
                        phone("GET", "/me"),
                        phone("GET", "/challenge"),
                        phone("POST", "/me/devices").contentType("application/json").content("{}"),
                        phone("GET", "/not-a-route"),
                        phone("GET", "/me").header(GATEWAY, ""),
                        phone("GET", "/me").header(GATEWAY, "wrong-" + secret),
                        phone("GET", "/me").header(GATEWAY, secret.toLowerCase() + "x"),
                        phone("GET", "/me").header(GATEWAY, secret, secret),
                        phone("GET", "/me").header(GATEWAY, secret + "," + secret),
                        phone("GET", "/me", "127.0.0.1:18766"),
                        phone("DELETE", "/me"),
                        browser("GET", "/me", session),
                        browser("GET", "/grants", session).header(GATEWAY, "wrong-" + secret),
                        browser("POST", "/activity", session).header("Origin", WEB),
                        request(HttpMethod.GET, URI.create("/dashboard/oidc/authorization/keycloak"))
                                .header("Host", URI.create(WEB).getAuthority()),
                        request(HttpMethod.GET, URI.create("/dashboard/oidc/callback?state=a&code=b"))
                                .header("Host", URI.create(WEB).getAuthority()),
                        request(HttpMethod.GET, URI.create("/dashboard/")));
        for (var builder : withoutSecret) {
            var concealed = send(builder, 404);
            assertThat(code(concealed)).isEqualTo("unavailable");
            assertThat(shape(concealed)).isEqualTo(shape(unknown));
            assertThat(concealed.getHeader("Set-Cookie")).isNull();
            assertThat(concealed.getHeader("Location")).isNull();
        }
        // The firewall would call these malformed. Without the secret they are concealed like the same
        // form of an unknown path.
        var rejected = send(request(HttpMethod.GET, URI.create("/not-a-route;x")), 404);
        for (var builder :
                List.of(
                        phone("GET", "/me;extra=1"),
                        phone("GET", "/me;extra=1").header(GATEWAY, "wrong-" + secret),
                        request(HttpMethod.GET, URI.create("/dashboard/api/v1/me;x")))) {
            var concealed = send(builder, 404);
            assertThat(code(concealed)).isEqualTo("unavailable");
            assertThat(shape(concealed)).isEqualTo(shape(rejected));
        }
        // The same requests with the secret reach the normal checks.
        assertThat(code(send(phone("GET", "/me;extra=1").header(GATEWAY, secret), 400)))
                .isEqualTo("malformed");
        send(phone("GET", "/not-a-route").header(GATEWAY, secret), 404);
        send(request(HttpMethod.GET, URI.create("/not-a-route")).header(GATEWAY, secret), 404);
    }

    @Test
    void theGatewaySecretDoesNotReplaceHostOriginOrCredentialChecks() throws Exception {
        var account = send(phone("GET", "/me").header(GATEWAY, secret), 200);
        assertThat(account.getContentAsString()).contains("accountId");
        send(phone("GET", "/challenge").header(GATEWAY, secret), 200);
        // The gateway rebuilds the canonical Host. Any other value is refused, whatever a forwarding
        // header claims.
        for (String host :
                List.of("app.example.test", "api.example.test:443", "127.0.0.1:18766", "API.example.test"))
            send(phone("GET", "/me", host).header(GATEWAY, secret), 403);
        send(
                phone("GET", "/me", "internal.example.test")
                        .header(GATEWAY, secret)
                        .header("X-Forwarded-Host", "api.example.test")
                        .header("Forwarded", "host=api.example.test;proto=https"),
                403);
        send(
                request(HttpMethod.GET, URI.create("/api/v1/me"))
                        .header("Host", "api.example.test")
                        .header(GATEWAY, secret),
                401);
        send(phone("GET", "/me").header(GATEWAY, secret).header("Cookie", "other=synthetic"), 403);
        send(phone("GET", "/me").header(GATEWAY, secret).header("Origin", WEB), 403);

        var session = TestSessions.signedIn(Instant.now());
        var profile = send(browser("GET", "/me", session).header(GATEWAY, secret), 200);
        String csrf =
                JsonParser.parseString(profile.getContentAsString())
                        .getAsJsonObject()
                        .get("csrfToken")
                        .getAsString();
        send(
                browser("POST", "/activity", session)
                        .header(GATEWAY, secret)
                        .header("Origin", WEB)
                        .header("X-CSRF-TOKEN", csrf),
                204);
        for (String origin :
                List.of(
                        "https://other.example.test",
                        "http://app.example.test",
                        "https://app.example.test:443",
                        "http://127.0.0.1:4173",
                        "null"))
            send(
                    browser("POST", "/activity", session)
                            .header(GATEWAY, secret)
                            .header("Origin", origin)
                            .header("X-CSRF-TOKEN", csrf),
                    403);
        send(browser("POST", "/activity", session).header(GATEWAY, secret).header("X-CSRF-TOKEN", csrf), 403);
        send(browser("POST", "/activity", session).header(GATEWAY, secret).header("Origin", WEB), 403);
        send(browser("GET", "/me", session, "api.example.test").header(GATEWAY, secret), 403);
        send(
                browser("GET", "/me", session, "127.0.0.1:4173")
                        .header(GATEWAY, secret)
                        .header("X-Forwarded-Host", "app.example.test"),
                403);
        for (String site : List.of("cross-site", "same-site", "none"))
            send(browser("GET", "/me", session).header(GATEWAY, secret).header("Sec-Fetch-Site", site), 403);
        send(
                browser("GET", "/me", session)
                        .header(GATEWAY, secret)
                        .header("Sec-Fetch-Site", "same-origin"),
                200);
        send(browser("GET", "/me", session).header(GATEWAY, secret).header("Authorization", "Bearer x"), 403);
        // Sign-in starts only on the canonical web host and keeps the public https callback.
        var signIn =
                api.perform(
                                request(HttpMethod.GET, URI.create("/dashboard/oidc/authorization/keycloak"))
                                        .header("Host", "app.example.test")
                                        .header(GATEWAY, secret))
                        .andReturn()
                        .getResponse();
        assertThat(signIn.getStatus()).isEqualTo(302);
        assertThat(signIn.getHeader("Location"))
                .startsWith(ISSUER + "/protocol/openid-connect/auth?")
                .contains("redirect_uri=https://app.example.test/dashboard/oidc/callback")
                .contains("code_challenge_method=S256")
                .contains("prompt=login");
        send(
                request(HttpMethod.GET, URI.create("/dashboard/oidc/authorization/keycloak"))
                        .header("Host", "api.example.test")
                        .header(GATEWAY, secret),
                403);
    }

    @Test
    void aPlatformProbeGetsABareStatusOnTheServicePortWithoutTheGatewayHeader() throws Exception {
        for (String path : List.of("/livez", "/readyz")) {
            // Railway documents this Host header for its deployment health check.
            var probe = RawHttp.exchange(port, "GET", path, "healthcheck.railway.app");
            assertThat(probe.status()).as(path).isEqualTo(200);
            assertThat(probe.body()).isEqualTo("{\"status\":\"UP\"}");
            assertThat(probe.headers().get("Cache-Control")).contains("no-store");
            assertThat(probe.headers()).doesNotContainKeys("Set-Cookie", "Server", "X-Application-Context");
            // Denied forms of the new paths: other methods, a query, a suffix and a second segment.
            for (String method : List.of("POST", "PUT", "DELETE", "HEAD", "OPTIONS"))
                assertThat(
                                RawHttp.exchange(
                                                port,
                                                method,
                                                path,
                                                "healthcheck.railway.app",
                                                "Content-Length: 0")
                                        .status())
                        .as(method + " " + path)
                        .isEqualTo(404);
            for (String other : List.of(path + "?details=true", path + "/", path + "/db", path + ".json"))
                assertThat(RawHttp.exchange(port, "GET", other, "healthcheck.railway.app").status())
                        .as(other)
                        .isEqualTo(404);
        }
        var viaMock = send(request(HttpMethod.GET, URI.create("/readyz")), 200);
        assertThat(viaMock.getContentAsString()).isEqualTo("{\"status\":\"UP\"}");
    }

    @Test
    void metricsAndActuatorDetailsStayOffTheServicePort() throws Exception {
        for (String path :
                List.of(
                        "/actuator",
                        "/actuator/prometheus",
                        "/actuator/health",
                        "/actuator/health/readiness",
                        "/actuator/health/liveness",
                        "/actuator/env",
                        "/actuator/metrics",
                        "/prometheus",
                        "/metrics",
                        "/health")) {
            for (String[] headers : new String[][] {{}, {GATEWAY + ": " + secret}}) {
                var reply = RawHttp.exchange(port, "GET", path, "api.example.test", headers);
                assertThat(reply.status()).as(path).isEqualTo(404);
                assertThat(reply.body()).contains("\"code\":\"unavailable\"").doesNotContain("jvm_", "UP");
            }
            send(request(HttpMethod.GET, URI.create(path)).header(GATEWAY, secret), 404);
        }
        // The private path still works: loopback only, on the separate management port.
        assertThat(app.getEnvironment().getProperty("management.server.address")).isEqualTo("127.0.0.1");
        var metrics = RawHttp.exchange(management, "GET", "/actuator/prometheus", "127.0.0.1:" + management);
        assertThat(metrics.status()).isEqualTo(200);
        assertThat(metrics.body()).contains("safekin_telemetry_dropped");
        assertThat(RawHttp.exchange(management, "GET", "/actuator/env", "127.0.0.1:" + management).status())
                .isEqualTo(404);
        // The real connector applies the same gateway rule as the mock dispatcher.
        assertThat(RawHttp.exchange(port, "GET", "/api/v1/challenge", "api.example.test").status())
                .isEqualTo(404);
        assertThat(
                        RawHttp.exchange(
                                        port,
                                        "GET",
                                        "/api/v1/challenge",
                                        "api.example.test",
                                        GATEWAY + ": " + secret)
                                .status())
                .isEqualTo(401);
        assertThat(
                        RawHttp.exchange(
                                        port,
                                        "GET",
                                        "/api/v1/challenge",
                                        "api.example.test",
                                        GATEWAY + ": " + secret,
                                        GATEWAY + ": " + secret)
                                .status())
                .isEqualTo(404);
        assertThat(
                        RawHttp.exchange(
                                        port,
                                        "GET",
                                        "/api/v1/challenge",
                                        "other.example.test",
                                        GATEWAY + ": " + secret)
                                .status())
                .isEqualTo(403);
    }

    private Map<String, String> without(String name) {
        var settings = hosted();
        settings.remove(name);
        settings.put("management.server.port", "0");
        return settings;
    }

    @Test
    void startupStopsWhenARequiredVariableIsMissingOrTheModeIsNotReviewed() {
        for (String name :
                List.of(
                        "PORT",
                        "SAFEKIN_WEB_ORIGIN",
                        "SAFEKIN_API_ORIGIN",
                        "SAFEKIN_ISSUER",
                        "SAFEKIN_WEB_SECRET",
                        "SAFEKIN_GATEWAY_SECRET",
                        "SAFEKIN_DB_URL",
                        "SAFEKIN_DB_APP_PASSWORD"))
            assertThatThrownBy(() -> launch(without(name)).close())
                    .as(name)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Missing required variable " + name);
        var unknown = without("unused");
        unknown.put("safekin.deployment", "production");
        assertThatThrownBy(() -> launch(unknown).close())
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasRootCauseMessage("Unknown safekin.deployment value");
        var short_ = without("unused");
        short_.put("SAFEKIN_GATEWAY_SECRET", "too-short");
        assertThatThrownBy(() -> launch(short_).close())
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasStackTraceContaining("Staging requires safekin.gateway-secret");
        var trusting = without("unused");
        trusting.put("server.forward-headers-strategy", "framework");
        assertThatThrownBy(() -> launch(trusting).close())
                .hasStackTraceContaining("Staging requires server.forward-headers-strategy=none");
    }

    @Test
    void loopbackModeStillRejectsNonLoopbackSettings() throws Exception {
        try (var local = new TrialDatabase()) {
            var settings = new TreeMap<String, String>();
            local.properties().forEach((name, value) -> settings.put(name, value.toString()));
            settings.put("server.port", "0");
            settings.put("management.server.port", "0");
            settings.put("safekin.web-secret", Bytes.token());
            settings.put("safekin.gateway-secret", secret);
            settings.put("safekin.web-origin", WEB);
            settings.put("safekin.publisher-origin", API);
            settings.put("safekin.issuer", ISSUER);
            for (String mode : new String[] {null, "loopback"}) {
                if (mode != null) settings.put("safekin.deployment", mode);
                assertThatThrownBy(() -> launch(settings).close())
                        .hasRootCauseInstanceOf(IllegalStateException.class)
                        .hasRootCauseMessage("Only the loopback trial has been reviewed");
            }
            settings.put("safekin.web-origin", "http://127.0.0.1:4173");
            settings.put("safekin.publisher-origin", "http://127.0.0.1:18766");
            settings.put("safekin.issuer", "http://localhost:18880/realms/safekin");
            settings.put("server.address", "0.0.0.0");
            assertThatThrownBy(() -> launch(settings).close())
                    .hasRootCauseMessage("Only the loopback trial has been reviewed");
        }
    }

    private static List<String> roles(java.sql.Connection connection) throws SQLException {
        var rows = new ArrayList<String>();
        try (var statement = connection.createStatement();
                var result =
                        statement.executeQuery(
                                """
                                select rolname, rolsuper, rolinherit, rolcreaterole, rolcreatedb, rolcanlogin,
                                    rolreplication, rolbypassrls, rolconnlimit, rolconfig is null,
                                    has_database_privilege(rolname, current_database(), 'CONNECT'),
                                    has_database_privilege(rolname, current_database(), 'CREATE'),
                                    pg_get_userbyid((select nspowner from pg_namespace where nspname = 'migrations'))
                                from pg_roles where rolname in ('safekin_app', 'safekin_migrator') order by 1
                                """)) {
            int columns = result.getMetaData().getColumnCount();
            while (result.next()) {
                var row = new StringBuilder();
                for (int i = 1; i <= columns; i++) row.append(result.getString(i)).append('|');
                rows.add(row.toString());
            }
        }
        return rows;
    }

    @Test
    void theHostedBootstrapYieldsTheSameRolesAsTheLocalClusterAndCanRunAgain() throws Exception {
        List<String> hostedRoles;
        try (var admin =
                DriverManager.getConnection(
                        database.url(), database.superuser(), database.superuserPassword())) {
            hostedRoles = roles(admin);
        }
        assertThat(hostedRoles)
                .containsExactly(
                        "safekin_app|f|t|f|f|t|f|f|-1|t|t|f|safekin_migrator|",
                        "safekin_migrator|f|t|f|f|t|f|f|-1|t|t|t|safekin_migrator|");
        try (var local = new TrialDatabase()) {
            var settings = local.properties();
            try (var owner =
                    DriverManager.getConnection(
                            (String) settings.get("spring.flyway.url"),
                            DatabaseRoles.MIGRATOR,
                            (String) settings.get("spring.flyway.password"))) {
                assertThat(roles(owner)).isEqualTo(hostedRoles);
            }
        }
        // Neither login works without its password and the public role has no way in.
        for (String user : List.of("safekin_app", "safekin_migrator", "postgres"))
            assertThatThrownBy(() -> DriverManager.getConnection(database.url(), user, ""))
                    .isInstanceOf(SQLException.class);
        // A second run on a separate database replaces both passwords and keeps the attributes.
        try (var second = new BareDatabase()) {
            var settings = new HashMap<String, String>();
            settings.put("SAFEKIN_DB_URL", second.url());
            settings.put("SAFEKIN_DB_SUPERUSER", second.superuser());
            settings.put("SAFEKIN_DB_SUPERUSER_PASSWORD", second.superuserPassword());
            settings.put("SAFEKIN_DB_MIGRATOR_PASSWORD", migrator);
            settings.put("SAFEKIN_DB_APP_PASSWORD", runtime);
            var report = new ArrayList<String>();
            assertThat(run("bootstrap", settings, report)).isZero();
            assertThat(run("migrate", settings, report)).isZero();
            String rotated = Bytes.token();
            settings.put("SAFEKIN_DB_APP_PASSWORD", rotated);
            assertThat(run("bootstrap", settings, report)).isZero();
            assertThat(run("migrate", settings, report)).isZero();
            assertThat(report).contains("Migrations applied: 4", "Migrations applied: 0");
            assertThatThrownBy(() -> DriverManager.getConnection(second.url(), "safekin_app", runtime))
                    .isInstanceOf(SQLException.class);
            try (var admin =
                            DriverManager.getConnection(
                                    second.url(), second.superuser(), second.superuserPassword());
                    var current = DriverManager.getConnection(second.url(), "safekin_app", rotated)) {
                assertThat(roles(admin)).isEqualTo(hostedRoles);
                assertThat(current.isValid(5)).isTrue();
            }
            // The migration login is not a superuser, so it cannot run the bootstrap.
            settings.put("SAFEKIN_DB_SUPERUSER", "safekin_migrator");
            settings.put("SAFEKIN_DB_SUPERUSER_PASSWORD", migrator);
            report.clear();
            assertThat(run("bootstrap", settings, report)).isOne();
            assertThat(report).containsExactly("Role setup needs the database superuser");
        }
    }

    @Test
    void jobsRefuseMissingWeakOrMisplacedInputsWithoutEchoingThem() {
        for (String name : jobSettings().keySet()) {
            var settings = jobSettings();
            settings.remove(name);
            var report = new ArrayList<String>();
            assertThat(run("bootstrap", settings, report)).as(name).isOne();
            assertThat(report).containsExactly("Missing required variable " + name);
        }
        var cases =
                Map.of(
                        "SAFEKIN_DB_APP_PASSWORD", "short",
                        "SAFEKIN_DB_MIGRATOR_PASSWORD", "has'quote-0123456789-0123456789-0123456789",
                        "SAFEKIN_DB_URL", "jdbc:postgresql://user:pw@127.0.0.1/postgres");
        cases.forEach((name, value) -> {
            var settings = jobSettings();
            settings.put(name, value);
            var report = new ArrayList<String>();
            assertThat(run("bootstrap", settings, report)).as(name).isOne();
            assertThat(String.join(" ", report)).doesNotContain(value, migrator, runtime);
        });
        var same = jobSettings();
        same.put("SAFEKIN_DB_APP_PASSWORD", migrator);
        var report = new ArrayList<String>();
        assertThat(run("bootstrap", same, report)).isOne();
        assertThat(report).containsExactly("The two database logins need different passwords");
        report.clear();
        var wrong = jobSettings();
        wrong.put("SAFEKIN_DB_MIGRATOR_PASSWORD", Bytes.token());
        assertThat(run("migrate", wrong, report)).isOne();
        assertThat(report)
                .containsExactly("Migration failed. The schema history was left as the database reports it.");
        report.clear();
        wrong.put("SAFEKIN_DB_SUPERUSER_PASSWORD", Bytes.token());
        assertThat(run("bootstrap", wrong, report)).isOne();
        assertThat(report).containsExactly("Database error 28P01 during SafeKin bootstrap.");
        report.clear();
        assertThat(run("deploy", jobSettings(), report)).isOne();
        assertThat(report).containsExactly("SAFEKIN_JOB must be bootstrap or migrate");
    }

    private void context(JdbcTemplate sql, String name, Object value) {
        sql.queryForObject("select set_config(?,?,true)", String.class, "sk." + name, value.toString());
    }

    private UUID wearer(JdbcTemplate sql, LocalDate day) {
        UUID owner = UUID.randomUUID();
        UUID phone = UUID.randomUUID();
        UUID generation = UUID.randomUUID();
        String principal = Bytes.token();
        context(sql, "principal", principal);
        sql.update(
                "insert into identity.accounts(id,principal_hash,created_at) values(?,?,now())",
                owner,
                principal);
        context(sql, "actor", owner);
        context(sql, "owner", owner);
        sql.update(
                """
                insert into identity.phone_registrations(id,owner_id,proof_key,signing_key,registered_at)
                values(?,?,?,?,now())
                """,
                phone,
                owner,
                Bytes.token(),
                Bytes.token());
        sql.update(
                """
                insert into access.upload_policies(owner_id,phone_id,generation,version,zone,summary_days,summary_floor,
                    sample_days,notice,changed_at)
                values(?,?,?,1,'America/New_York',7,?,0,'family-trial-v1',now())
                """,
                owner,
                phone,
                generation,
                day.minusDays(30));
        sql.update(
                """
                insert into history.daily_records(owner_id,generation,record_id,revision,metric,kind,report_day,zone,
                    operation,format,ciphertext,signature,changed_at)
                values(?,?,?,1,'steps','summary',?,'America/New_York','upsert','jose-v1',?,?,now())
                """,
                owner,
                generation,
                UUID.randomUUID(),
                day,
                Bytes.token(),
                Bytes.token());
        return owner;
    }

    @Test
    void theRuntimeLoginStillCannotReadAnotherWearerOrChangeTheSchema() {
        var sql = app.getBean(JdbcTemplate.class);
        var tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
        assertThat(sql.queryForObject("select current_user", String.class)).isEqualTo("safekin_app");
        LocalDate day = LocalDate.now().minusDays(1);
        UUID first = tx.execute(s -> wearer(sql, day));
        UUID second = tx.execute(s -> wearer(sql, day));
        String records = "select count(*) from history.daily_records";
        tx.executeWithoutResult(s -> {
            context(sql, "actor", first);
            context(sql, "owner", first);
            assertThat(sql.queryForObject(records, Integer.class)).isOne();
            assertThat(sql.queryForObject("select owner_id from history.daily_records", UUID.class))
                    .isEqualTo(first);
            assertThat(sql.queryForObject("select count(*) from access.upload_policies", Integer.class))
                    .isOne();
            // Naming the other wearer as owner is not enough without a live grant.
            context(sql, "owner", second);
            assertThat(sql.queryForObject(records, Integer.class)).isZero();
            assertThat(sql.update("delete from history.daily_records")).isZero();
            assertThat(
                            sql.update(
                                    "update history.daily_records set report_day = report_day where owner_id = ?",
                                    second))
                    .isZero();
        });
        tx.executeWithoutResult(s -> {
            assertThat(sql.queryForObject(records, Integer.class)).isZero();
            assertThat(sql.queryForObject("select count(*) from identity.accounts", Integer.class)).isZero();
        });
        tx.executeWithoutResult(s -> {
            context(sql, "actor", second);
            context(sql, "owner", second);
            assertThat(sql.queryForObject("select owner_id from history.daily_records", UUID.class))
                    .isEqualTo(second);
        });
        for (String statement :
                List.of(
                        "create table identity.probe(id integer)",
                        "create schema probe",
                        "alter table history.daily_records disable row level security",
                        "drop policy own_records on history.daily_records",
                        "select count(*) from migrations.flyway_schema_history",
                        "select count(*) from audit.audit_events",
                        "set role safekin_migrator",
                        "alter role safekin_app bypassrls"))
            assertThatThrownBy(() -> sql.execute(statement))
                    .as(statement)
                    .isInstanceOf(DataAccessException.class);
    }
}
