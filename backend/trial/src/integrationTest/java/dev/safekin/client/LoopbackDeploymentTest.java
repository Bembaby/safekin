package dev.safekin.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/** The staging additions must not change the loopback trial: no gateway rule and no probe paths. */
class LoopbackDeploymentTest extends FamilyFixture {
    private static final String GATEWAY = "X-SafeKin-Gateway";

    @Test
    void theGatewayHeaderMeansNothingOnLoopback() throws Exception {
        var phone = new Phone();
        var browser = new Browser();
        for (String value : List.of("", "synthetic", "synthetic-gateway-secret-0123456789abcdef")) {
            assertThat(sendRequest(phone.raw("GET", "/me").header(GATEWAY, value), 200).text("accountId"))
                    .isEqualTo(phone.owner);
            assertThat(sendRequest(browser.raw("GET", "/me").header(GATEWAY, value), 200).text("accountId"))
                    .isEqualTo(browser.recipient);
        }
        sendRequest(phone.raw("GET", "/me").header(GATEWAY, "first", "second"), 200);
        // The header neither opens a denied request nor changes its answer.
        sendRequest(phone.raw("GET", "/me").header(GATEWAY, "synthetic").header("Origin", WEB), 403);
        sendRequest(browser.raw("POST", "/activity").header(GATEWAY, "synthetic"), 403);
        assertThat(
                        sendRequest(phone.raw("GET", "/me;extra=1").header(GATEWAY, "synthetic"), 400)
                                .text("code"))
                .isEqualTo("malformed");
        assertThat(sendRequest(phone.raw("GET", "/me;extra=1"), 400).text("code")).isEqualTo("malformed");
    }

    @Test
    void theProbePathsDoNotExistOnLoopback() throws Exception {
        for (String path :
                List.of(
                        "/livez",
                        "/readyz",
                        "/actuator/health",
                        "/actuator/health/readiness",
                        "/actuator/prometheus"))
            for (String method : List.of("GET", "POST")) {
                var plain = request(HttpMethod.valueOf(method), URI.create(path));
                assertThat(sendRequest(plain, 404).text("code")).as(path).isEqualTo("unavailable");
                var marked =
                        request(HttpMethod.valueOf(method), URI.create(path)).header(GATEWAY, "synthetic");
                assertThat(sendRequest(marked, 404).text("code")).as(path).isEqualTo("unavailable");
            }
    }
}
