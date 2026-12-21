package dev.safekin.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;

class ProviderLogoutTest {
    private static final String PATH = "/realms/safekin/protocol/openid-connect/logout";
    private final List<String> received = new ArrayList<>();
    private final TestingAuthenticationToken viewer = new TestingAuthenticationToken("synthetic", null);
    private HttpServer provider;
    private int answer = 204;

    @BeforeEach
    void start() throws Exception {
        provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext(
                PATH,
                exchange -> {
                    received.add(
                            exchange.getRequestMethod()
                                    + " "
                                    + exchange.getRequestHeaders().getFirst("Authorization")
                                    + " "
                                    + exchange.getRequestHeaders().getFirst("Content-Type")
                                    + " "
                                    + new String(
                                            exchange.getRequestBody().readAllBytes(),
                                            StandardCharsets.UTF_8));
                    exchange.sendResponseHeaders(answer, -1);
                    exchange.close();
                });
        provider.start();
    }

    @AfterEach
    void stop() {
        provider.stop(0);
    }

    private MockHttpServletRequest signedIn(String refresh) {
        var issuer = "http://127.0.0.1:" + provider.getAddress().getPort() + "/realms/safekin";
        var registration =
                ClientRegistration.withRegistrationId("keycloak")
                        .clientId("safekin-web")
                        .clientSecret("synthetic-web-secret-0123456789abcdef")
                        .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .redirectUri("http://127.0.0.1:4173/dashboard/oidc/callback")
                        .scope("openid")
                        .issuerUri(issuer)
                        .authorizationUri(issuer + "/protocol/openid-connect/auth")
                        .tokenUri(issuer + "/protocol/openid-connect/token")
                        .build();
        var now = Instant.now();
        var access =
                new OAuth2AccessToken(
                        OAuth2AccessToken.TokenType.BEARER, "synthetic-access", now, now.plusSeconds(300));
        var client =
                new OAuth2AuthorizedClient(
                        registration,
                        "synthetic",
                        access,
                        refresh == null ? null : new OAuth2RefreshToken(refresh, now));
        var request = new MockHttpServletRequest();
        new HttpSessionOAuth2AuthorizedClientRepository()
                .saveAuthorizedClient(client, viewer, request, new MockHttpServletResponse());
        return request;
    }

    @Test
    void signOutAsksTheProviderToEndTheSessionWithTheClientCredentials() {
        assertThat(new ProviderLogout().end(viewer, signedIn("synthetic+refresh/token"))).isTrue();
        var basic =
                Base64.getEncoder()
                        .encodeToString(
                                "safekin-web:synthetic-web-secret-0123456789abcdef"
                                        .getBytes(StandardCharsets.UTF_8));
        assertThat(received)
                .containsExactly(
                        "POST Basic "
                                + basic
                                + " application/x-www-form-urlencoded refresh_token=synthetic%2Brefresh%2Ftoken");
    }

    @Test
    void aRefusalOrMissingProviderStillLetsTheLocalSignOutFinish() {
        answer = 400;
        assertThat(new ProviderLogout().end(viewer, signedIn("synthetic-refresh"))).isFalse();
        assertThat(received).hasSize(1);
        var request = signedIn("synthetic-refresh");
        provider.stop(0);
        assertThat(new ProviderLogout().end(viewer, request)).isFalse();
    }

    @Test
    void withoutAProviderSessionNothingIsSent() {
        assertThat(new ProviderLogout().end(viewer, signedIn(null))).isFalse();
        assertThat(new ProviderLogout().end(viewer, new MockHttpServletRequest())).isFalse();
        assertThat(new ProviderLogout().end(null, signedIn("synthetic-refresh"))).isFalse();
        assertThat(received).isEmpty();
    }
}
