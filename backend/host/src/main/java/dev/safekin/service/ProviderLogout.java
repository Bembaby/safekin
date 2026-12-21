package dev.safekin.service;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.stereotype.Component;

/**
 * Ends the identity provider session when a viewer signs out, so nobody else at the same computer can
 * continue it through another client. The local session ends whether or not the provider answers.
 */
@Component
public final class ProviderLogout {
    private static final HttpSessionOAuth2AuthorizedClientRepository CLIENTS =
            new HttpSessionOAuth2AuthorizedClientRepository();
    private final HttpClient http =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(2))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    /** Returns true only when the provider confirmed that its session ended. */
    public boolean end(Authentication auth, HttpServletRequest request) {
        try {
            OAuth2AuthorizedClient client =
                    auth == null ? null : CLIENTS.loadAuthorizedClient("keycloak", auth, request);
            if (client == null || client.getRefreshToken() == null) return false;
            var registration = client.getClientRegistration();
            // RFC 6749 section 2.3.1: both parts are form encoded before the Basic encoding.
            String credentials =
                    encode(registration.getClientId()) + ":" + encode(registration.getClientSecret());
            var logout =
                    HttpRequest.newBuilder(
                                    URI.create(
                                            registration.getProviderDetails().getIssuerUri()
                                                    + "/protocol/openid-connect/logout"))
                            .timeout(Duration.ofSeconds(3))
                            .header(
                                    "Authorization",
                                    "Basic "
                                            + Base64.getEncoder()
                                                    .encodeToString(
                                                            credentials.getBytes(StandardCharsets.UTF_8)))
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            "refresh_token="
                                                    + encode(client.getRefreshToken().getTokenValue())))
                            .build();
            int status = http.send(logout, HttpResponse.BodyHandlers.discarding()).statusCode();
            return status >= 200 && status < 300;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException | RuntimeException unavailable) {
            return false;
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
