package dev.safekin.client;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class LoginTest {
    private static final String ISSUER = URLEncoder.encode(Wire.ISSUER, StandardCharsets.UTF_8);
    private static final String CODE = "fictional-authorization-code";

    private static String reply(Login request, Login.Callback type) {
        var state =
                Arrays.stream(request.authorization().getRawQuery().split("&"))
                        .filter(part -> part.startsWith("state="))
                        .findFirst()
                        .orElseThrow();
        return type.address + "?" + state + "&session_state=test&iss=" + ISSUER + "&code=" + CODE;
    }

    @Test
    void invalidReturnsCannotConsumeThePendingLogin() {
        for (var type : Login.Callback.values()) {
            var request = new Login(type, Clock.systemUTC());
            var valid = reply(request, type);
            assertFalse(request.matches(null));
            for (var invalid :
                    List.of(
                            valid.replace("state=", "state=other"),
                            valid.replace(ISSUER, "not-the-issuer"),
                            valid.replace(CODE, "short"),
                            valid.replace(CODE, "a".repeat(1025)),
                            valid.replace(CODE, CODE + "%20"),
                            valid + "#fragment",
                            valid + "&other=extra",
                            valid + "&error=denied",
                            valid + "&%73tate=duplicate",
                            valid + "&code=" + CODE,
                            valid + "&iss=" + ISSUER,
                            valid + "&",
                            valid + "&" + "b".repeat(3072),
                            valid.replace("/authorize?", "/wrong?"),
                            reply(new Login(type, Clock.systemUTC()), type))) {
                URI value = URI.create(invalid);
                assertFalse(request.matches(value));
                var error = assertThrows(TrialException.class, () -> request.validate(value));
                assertFalse(error.getMessage().contains(CODE));
            }
            var expected = URI.create(valid);
            assertTrue(request.matches(expected));
            assertEquals(CODE, request.validate(expected));
            assertFalse(request.matches(expected));
            assertThrows(TrialException.class, () -> request.validate(expected));
        }
    }

    @Test
    void callbackMustMatchTheTransportAndTheThreeMinuteDeadline() {
        var clock =
                new Clock() {
                    Instant now = Instant.parse("2026-12-01T10:00:00Z");

                    public Instant instant() {
                        return now;
                    }

                    public ZoneOffset getZone() {
                        return ZoneOffset.UTC;
                    }

                    public Clock withZone(java.time.ZoneId zone) {
                        throw new UnsupportedOperationException();
                    }
                };
        var request = new Login(Login.Callback.EMULATOR, clock);
        assertFalse(request.matches(URI.create(reply(request, Login.Callback.DESKTOP))));
        var result = URI.create(reply(request, Login.Callback.EMULATOR));
        clock.now = clock.now.plus(Duration.ofSeconds(179));
        assertTrue(request.matches(result));
        clock.now = clock.now.plusSeconds(1);
        assertFalse(request.matches(result));
        assertThrows(TrialException.class, () -> request.validate(result));
    }
}
