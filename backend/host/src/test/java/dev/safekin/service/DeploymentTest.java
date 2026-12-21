package dev.safekin.service;

import static org.assertj.core.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class DeploymentTest {
    private static final String WEB = "https://app.example.test";
    private static final String API = "https://api.example.test";
    private static final String ISSUER = "https://auth.example.test/realms/safekin";
    private static final String SECRET = "synthetic-gateway-secret-0123456789abcdef";

    /** The settings shipped in application.properties plus the local launcher's pins. */
    static MockEnvironment loopback() {
        return new MockEnvironment()
                .withProperty("server.address", "127.0.0.1")
                .withProperty("safekin.web-origin", "http://127.0.0.1:4173")
                .withProperty("safekin.publisher-origin", "http://127.0.0.1:18766")
                .withProperty("safekin.issuer", "http://localhost:18880/realms/safekin");
    }

    private static Map<String, String> staging() {
        var settings = new HashMap<String, String>();
        settings.put("safekin.deployment", "staging");
        settings.put("safekin.web-origin", WEB);
        settings.put("safekin.publisher-origin", API);
        settings.put("safekin.issuer", ISSUER);
        settings.put("safekin.gateway-secret", SECRET);
        settings.put("server.address", "0.0.0.0");
        settings.put("server.forward-headers-strategy", "none");
        settings.put("management.server.address", "127.0.0.1");
        settings.put("server.servlet.session.cookie.name", "__Host-safekin");
        settings.put("server.servlet.session.cookie.secure", "true");
        settings.put("server.servlet.session.cookie.http-only", "true");
        settings.put("server.servlet.session.cookie.same-site", "lax");
        settings.put("server.servlet.session.cookie.path", "/");
        return settings;
    }

    private static Deployment with(String name, String value) {
        var settings = staging();
        if (value == null) settings.remove(name);
        else settings.put(name, value);
        return Deployment.of(settings::get);
    }

    private static MockHttpServletRequest request(String... gateway) {
        var request = new MockHttpServletRequest("GET", "/api/v1/me");
        for (String value : gateway) request.addHeader(Deployment.GATEWAY_HEADER, value);
        return request;
    }

    @Test
    void aMissingModeKeepsTheExactLoopbackPinsAndNeedsNoGatewayHeader() {
        for (String mode : new String[] {null, "loopback"}) {
            var settings = loopback();
            if (mode != null) settings.setProperty("safekin.deployment", mode);
            var local = Deployment.of(settings::getProperty);
            assertThat(local.staging()).isFalse();
            assertThat(local.web()).isEqualTo("http://127.0.0.1:4173");
            assertThat(local.publisher()).isEqualTo("http://127.0.0.1:18766");
            assertThat(local.issuer()).isEqualTo("http://localhost:18880/realms/safekin");
            assertThat(local.admits(request())).isTrue();
            assertThat(local.admits(request("anything", "repeated"))).isTrue();
        }
        var changes =
                Map.of(
                        "server.address", "0.0.0.0",
                        "safekin.web-origin", "http://localhost:4173",
                        "safekin.publisher-origin", "http://127.0.0.1:18765",
                        "safekin.issuer", "http://127.0.0.1:18880/realms/safekin");
        changes.forEach((name, value) -> {
            var settings = loopback();
            settings.setProperty(name, value);
            assertThatThrownBy(() -> Deployment.of(settings::getProperty))
                    .as(name)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Only the loopback trial has been reviewed");
        });
        // Valid staging origins are still refused while the mode is loopback.
        var hosted = staging();
        hosted.remove("safekin.deployment");
        assertThatThrownBy(() -> Deployment.of(hosted::get)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void onlyTheTwoReviewedModesExist() {
        for (String mode :
                List.of("production", "prod", "STAGING", "Loopback", "", " ", "staging ", "demo")) {
            var settings = staging();
            settings.put("safekin.deployment", mode);
            assertThatThrownBy(() -> Deployment.of(settings::get))
                    .as("mode [%s]", mode)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Unknown safekin.deployment value");
        }
    }

    @Test
    void stagingAcceptsSeparateHttpsDnsOriginsAndAnyBindAddress() {
        var hosted = Deployment.of(staging()::get);
        assertThat(hosted.staging()).isTrue();
        assertThat(hosted.web()).isEqualTo(WEB);
        assertThat(hosted.publisher()).isEqualTo(API);
        assertThat(hosted.issuer()).isEqualTo(ISSUER);
        assertThat(with("server.address", "127.0.0.1").staging()).isTrue();
        assertThat(with("safekin.web-origin", "https://safekin-trial.example-pages.test").staging()).isTrue();
        assertThat(with("safekin.issuer", "https://xn--idp-9la.example.test/realms/safekin").staging())
                .isTrue();
        assertThat(with("safekin.gateway-secret", "x".repeat(32)).staging()).isTrue();
    }

    @Test
    void stagingRejectsEveryOtherOriginShape() {
        var origins =
                List.of(
                        "http://app.example.test",
                        "HTTPS://app.example.test",
                        "https://App.example.test",
                        "https://app.example.test:443",
                        "https://app.example.test:8443",
                        "https://user@app.example.test",
                        "https://user:secret@app.example.test",
                        "https://app.example.test/",
                        "https://app.example.test/family",
                        "https://app.example.test?x=1",
                        "https://app.example.test#top",
                        "https://app.example.test.",
                        "https://localhost",
                        "https://localhost.localdomain",
                        "https://app.localhost",
                        "https://localhost.example.test",
                        "https://intranet",
                        "https://127.0.0.1",
                        "https://127.1",
                        "https://2130706433",
                        "https://0x7f.0.0.1",
                        "https://0x7f.0x0.0x0.0x1",
                        "https://10.0.0.5",
                        "https://203.0.113.9",
                        "https://[::1]",
                        "https://[2001:db8::1]",
                        "https://app_1.example.test",
                        "https://-app.example.test",
                        "https://app-.example.test",
                        "https://app..example.test",
                        "https://" + "a".repeat(64) + ".example.test",
                        "https://" + ("a".repeat(60) + ".").repeat(4) + "example.test",
                        "https://app.example.test\n",
                        " https://app.example.test",
                        "//app.example.test",
                        "app.example.test",
                        "");
        for (String name : List.of("safekin.web-origin", "safekin.publisher-origin")) {
            for (String origin : origins)
                assertThatThrownBy(() -> with(name, origin))
                        .as(name + " [" + origin + "]")
                        .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> with(name, null)).isInstanceOf(IllegalStateException.class);
        }
        for (String origin : origins)
            assertThatThrownBy(
                            () -> with("safekin.issuer", origin.isEmpty() ? "" : origin + "/realms/safekin"))
                    .as("issuer [" + origin + "]")
                    .isInstanceOf(IllegalStateException.class);
        for (String issuer :
                List.of(
                        "https://auth.example.test",
                        "https://auth.example.test/",
                        "https://auth.example.test/realms/safekin/",
                        "https://auth.example.test/realms/master",
                        "https://auth.example.test/realms/SafeKin",
                        "https://auth.example.test/auth/realms/safekin",
                        "https://auth.example.test/realms/safekin?x=1",
                        "https://auth.example.test/realms/safekin#x",
                        "http://localhost:18880/realms/safekin"))
            assertThatThrownBy(() -> with("safekin.issuer", issuer))
                    .as(issuer)
                    .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> with("safekin.issuer", null)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void stagingNeedsThreeDifferentHosts() {
        assertThatThrownBy(() -> with("safekin.publisher-origin", WEB))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> with("safekin.issuer", WEB + "/realms/safekin"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> with("safekin.issuer", API + "/realms/safekin"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void stagingNeedsALongGatewaySecretAndRejectsWeakenedServerSettings() {
        for (String secret : new String[] {null, "", "x".repeat(31), "x".repeat(257), "with space " + SECRET})
            assertThatThrownBy(() -> with("safekin.gateway-secret", secret))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageNotContaining(SECRET);
        var weakened =
                Map.of(
                        "server.forward-headers-strategy", "native",
                        "management.server.address", "0.0.0.0",
                        "server.servlet.session.cookie.name", "JSESSIONID",
                        "server.servlet.session.cookie.secure", "false",
                        "server.servlet.session.cookie.http-only", "false",
                        "server.servlet.session.cookie.same-site", "none",
                        "server.servlet.session.cookie.path", "/dashboard");
        weakened.forEach((name, value) -> {
            assertThatThrownBy(() -> with(name, value)).as(name).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> with(name, null)).as(name).isInstanceOf(IllegalStateException.class);
        });
        assertThat(with("server.forward-headers-strategy", "NONE").staging()).isTrue();
    }

    @Test
    void stagingAdmitsExactlyOneMatchingGatewayHeader() {
        var hosted = Deployment.of(staging()::get);
        assertThat(hosted.admits(request(SECRET))).isTrue();
        assertThat(hosted.admits(request())).isFalse();
        assertThat(hosted.admits(request(""))).isFalse();
        assertThat(hosted.admits(request(SECRET, SECRET))).isFalse();
        assertThat(hosted.admits(request(SECRET, "other"))).isFalse();
        assertThat(hosted.admits(request(SECRET + "," + SECRET))).isFalse();
        assertThat(hosted.admits(request(SECRET.toUpperCase()))).isFalse();
        assertThat(hosted.admits(request(SECRET.substring(1)))).isFalse();
        assertThat(hosted.admits(request(SECRET + " "))).isFalse();
        assertThat(hosted.admits(request("x".repeat(32)))).isFalse();
    }

    @Test
    void theOriginGuardConcealsARequestBeforeItMarksAProtectedRoute() throws Exception {
        var guard =
                new OriginGuard(Deployment.of(staging()::get), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        var response = new MockHttpServletResponse();
        guard.doFilter(request("wrong"), response, (q, s) -> fail("The chain must not continue"));
        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getContentAsString()).contains("\"code\":\"unavailable\"");
        assertThat(response.getHeaderNames()).containsExactlyInAnyOrder("Content-Type", "Cache-Control");
        // With the secret the usual checks still run: this request has no matching Host header.
        var admitted = new MockHttpServletResponse();
        guard.doFilter(request(SECRET), admitted, (q, s) -> fail("The chain must not continue"));
        assertThat(admitted.getStatus()).isEqualTo(403);
        assertThat(admitted.getHeader("Content-Security-Policy")).isNotNull();
    }
}
