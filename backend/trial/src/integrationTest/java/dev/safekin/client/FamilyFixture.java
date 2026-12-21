package dev.safekin.client;

import static dev.safekin.client.Wire.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import dev.safekin.local.TrialDatabase;
import dev.safekin.service.HostApplication;
import dev.safekin.service.TestSessions;
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * The fixture supplies post-login principals. All requests still pass the real security chains, validation,
 * transactions, database roles, nonce store, proof and signature verification. The local Keycloak suite
 * independently checks token exchange, MFA and session creation.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class FamilyFixture {
    static final String WEB = "http://127.0.0.1:4173";
    static final String BROWSER = "/dashboard/api/v1";
    private TrialDatabase db;
    private ConfigurableApplicationContext context;
    MockMvc api;

    @BeforeAll
    void start() throws Exception {
        db = database();
        attach(db);
    }

    TrialDatabase database() throws Exception {
        return new TrialDatabase();
    }

    javax.sql.DataSource migrations() {
        return db.labSource(true);
    }

    long requests(String operation, String outcome) {
        return context
                .getBean(io.micrometer.core.instrument.MeterRegistry.class)
                .find("safekin.requests")
                .tags("operation", operation, "outcome", outcome)
                .timers()
                .stream()
                .mapToLong(io.micrometer.core.instrument.Timer::count)
                .sum();
    }

    void detach() {
        if (context != null) context.close();
        context = null;
        api = null;
    }

    void attach(TrialDatabase selected) {
        detach();
        var app = new SpringApplication(HostApplication.class);
        var props = new HashMap<>(selected.properties());
        props.put("safekin.issuer", ISSUER);
        props.put("safekin.web-origin", WEB);
        props.put("safekin.publisher-origin", ORIGIN);
        props.put("safekin.web-secret", encode(secret()));
        app.setDefaultProperties(props);
        context = app.run("--server.port=0", "--management.server.port=0");
        api =
                MockMvcBuilders.webAppContextSetup((WebApplicationContext) context)
                        .apply(springSecurity())
                        .build();
    }

    @AfterAll
    void shutdown() throws Exception {
        try {
            detach();
        } finally {
            if (db != null) db.close();
        }
    }

    static String id() {
        return UUID.randomUUID().toString();
    }

    private static Map<String, Object> claims(String account, Instant when) {
        return Map.of(
                "iss", ISSUER, "sub", account, "acr", "1", "amr", List.of("pwd", "otp"), "auth_time", when);
    }

    record Result(JsonElement body, String tag) {
        JsonObject one() {
            return body.getAsJsonObject();
        }

        String text(String key) {
            return field(one(), key);
        }

        int count(String key) {
            return integer(one(), key);
        }

        int size() {
            return body.getAsJsonArray().size();
        }

        @Override
        public String toString() {
            return "Response content withheld";
        }
    }

    Result sendRequest(MockHttpServletRequestBuilder builder, int expected) throws Exception {
        var response = api.perform(builder).andReturn().getResponse();
        assertThat(response.getStatus()).as("HTTP status").isEqualTo(expected);
        assertThat(response.getHeader("Cache-Control")).contains("no-store");
        var body = response.getContentAsString();
        if (expected == 204) assertThat(body.isEmpty()).isTrue();
        var result = new Result(JsonParser.parseString(body), response.getHeader("ETag"));
        if (expected >= 400) {
            assertThat(result.count("status")).isEqualTo(expected);
            assertThat(result.text("code")).isNotBlank();
            assertThat(result.one().keySet())
                    .containsExactlyInAnyOrder("type", "title", "status", "code", "requestId");
        }
        return result;
    }

    class Phone {
        final EndpointKeys keys;
        final String subject;
        final Jwt token;
        final String owner;

        Phone() throws Exception {
            this(id(), Instant.now());
        }

        Phone(String subject, Instant authAt) throws Exception {
            this.subject = subject;
            keys = new EndpointKeys(EndpointKeys.temporary(), EndpointKeys.temporary());
            var now = Instant.now();
            token =
                    Jwt.withTokenValue(encode(secret()))
                            .header("alg", "RS256")
                            .issuedAt(now)
                            .expiresAt(now.plusSeconds(300))
                            .claims(c -> c.putAll(claims(subject, authAt)))
                            .audience(List.of("safekin-api"))
                            .claim("azp", "safekin-android")
                            .claim("typ", "Bearer")
                            .claim("scope", "openid safekin.publish")
                            .build();
            owner = sendRequest(raw("GET", "/me"), 200).text("accountId");
        }

        MockHttpServletRequestBuilder raw(String method, String path) {
            return request(HttpMethod.valueOf(method), URI.create("/api/v1" + path))
                    .header("Host", URI.create(ORIGIN).getAuthority())
                    .with(jwt().jwt(token));
        }

        String proof(String method, String path, String content, String tag) throws Exception {
            var challenge = sendRequest(raw("GET", "/challenge"), 200).one();
            return keys.proof(challenge, path, method, content, tag, Instant.now());
        }

        Result call(String method, String path, JsonObject body, String tag, int status) throws Exception {
            var request = raw(method, path);
            String content = body == null ? null : JSON.toJson(body);
            if (content != null) request.contentType("application/json").content(content);
            if (tag != null) request.header("If-Match", tag);
            request.header("X-Device-Proof", proof(method, path, content, tag));
            return sendRequest(request, status);
        }

        Result get(String path, int code) throws Exception {
            return call("GET", path, null, null, code);
        }

        Result post(String path, JsonObject body, int code) throws Exception {
            return call("POST", path, body, null, code);
        }

        Result put(String path, JsonObject body, String tag, int code) throws Exception {
            return call("PUT", path, body, tag, code);
        }

        Result remove(String path, int code) throws Exception {
            return call("DELETE", path, null, null, code);
        }

        void enroll() throws Exception {
            post("/me/devices", keys.registration(), 201);
        }
    }

    class Browser {
        final String subject;
        final Instant signedIn;
        final MockHttpSession session;
        final ECKey proof;
        final ECKey wrapping;
        final String device = id();
        final String recipient;
        final String csrfToken;

        Browser() throws Exception {
            this(id(), Instant.now());
        }

        Browser(String subject, Instant authAt) throws Exception {
            this.subject = subject;
            signedIn = authAt.truncatedTo(ChronoUnit.SECONDS);
            session = TestSessions.signedIn(Instant.now());
            proof = new ECKeyGenerator(Curve.P_256).generate();
            wrapping = new ECKeyGenerator(Curve.P_256).generate();
            var profile = sendRequest(raw("GET", "/me"), 200);
            recipient = profile.text("accountId");
            csrfToken = profile.text("csrfToken");
        }

        MockHttpServletRequestBuilder raw(String method, String path) {
            var request =
                    request(HttpMethod.valueOf(method), URI.create(BROWSER + path))
                            .session(session)
                            .header("Host", URI.create(WEB).getAuthority())
                            .with(
                                    oidcLogin()
                                            .idToken(
                                                    t -> t.claims(c -> c.putAll(claims(subject, signedIn)))));
            if (!method.equals("GET")) request.header("Origin", WEB);
            return request;
        }

        String proof(String method, String path, String data) throws Exception {
            return proof(method, path, data, 0);
        }

        /** A proof whose issue time is {@code skew} seconds off the service clock. */
        String proof(String method, String path, String data, long skew) throws Exception {
            var nonce = sendRequest(raw("GET", "/challenge"), 200).text("nonce");
            var payload =
                    object(
                            "nonce",
                            nonce,
                            "aud",
                            WEB,
                            "method",
                            method,
                            "target",
                            BROWSER + path,
                            "digest",
                            digest(Objects.toString(data, "")),
                            "deviceId",
                            device,
                            "iat",
                            Instant.now().getEpochSecond() + skew);
            var token =
                    new JWSObject(
                            new JWSHeader.Builder(JWSAlgorithm.ES256)
                                    .type(new JOSEObjectType("safekin-proof+jwt"))
                                    .build(),
                            new Payload(JSON.toJson(payload)));
            token.sign(new ECDSASigner(proof));
            return token.serialize();
        }

        Result call(String method, String path, JsonObject body, boolean sign, int status) throws Exception {
            var request = raw(method, path);
            String data = body == null ? null : JSON.toJson(body);
            if (data != null) request.contentType("application/json").content(data);
            if (!method.equals("GET")) request.header("X-CSRF-TOKEN", csrfToken);
            if (sign) request.header("X-Device-Proof", proof(method, path, data));
            return sendRequest(request, status);
        }

        Result redeem(String code, int status) throws Exception {
            return call(
                    "POST",
                    "/invitations/redeem",
                    object(
                            "code",
                            code,
                            "notice",
                            NOTICE,
                            "deviceId",
                            device,
                            "proofKey",
                            proof.toPublicJWK().toJSONObject(),
                            "wrappingKey",
                            wrapping.toPublicJWK().toJSONObject()),
                    true,
                    status);
        }

        Result read(String path, int code) throws Exception {
            return call("GET", path, null, true, code);
        }

        Result list(String path) throws Exception {
            return sendRequest(raw("GET", path), 200);
        }

        Result remove(String path, int status) throws Exception {
            return call("DELETE", path, null, false, status);
        }
    }
}
