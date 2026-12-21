package dev.safekin.service;

import static org.assertj.core.api.Assertions.*;

import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.jwt.Jwt;

class IdentityBoundaryTest {
    private static final Instant NOW = Instant.parse("2026-11-01T05:51:00Z");

    private Jwt token(Consumer<Jwt.Builder> change) {
        var builder =
                Jwt.withTokenValue(Bytes.token())
                        .header("alg", "RS256")
                        .subject("synthetic")
                        .claim("acr", "1")
                        .claim("amr", List.of("pwd", "otp"))
                        .issuedAt(NOW)
                        .expiresAt(NOW.plusSeconds(300))
                        .claim("auth_time", NOW.minusSeconds(10))
                        .audience(List.of("safekin-api"))
                        .claim("typ", "Bearer")
                        .claim("azp", "safekin-android")
                        .claim("scope", "openid safekin.publish");
        change.accept(builder);
        return builder.build();
    }

    @Test
    void aDashboardSessionStartsOnlyFromASignInThatJustHappened() {
        assertThat(Assurance.freshSignIn(token(t -> {}), NOW)).isEqualTo(NOW.minusSeconds(10));
        var limit = token(t -> t.claim("auth_time", NOW.minusSeconds(Assurance.SIGN_IN_SECONDS)));
        assertThat(Assurance.freshSignIn(limit, NOW)).isEqualTo(NOW.minusSeconds(Assurance.SIGN_IN_SECONDS));
        // A provider session left open by someone else carries the time of their sign-in.
        var reused = token(t -> t.claim("auth_time", NOW.minusSeconds(Assurance.SIGN_IN_SECONDS + 1)));
        assertThatThrownBy(() -> Assurance.freshSignIn(reused, NOW)).isInstanceOf(Failure.class);
        assertThat(Assurance.authenticatedAt(reused, NOW)).isBefore(NOW);
        var single = token(t -> t.claim("amr", List.of("pwd")));
        assertThatThrownBy(() -> Assurance.freshSignIn(single, NOW)).isInstanceOf(Failure.class);
    }

    @Test
    void aPublisherTokenMustHaveBothFactorsAndAnExactAudienceAndLifetime() {
        var valid = token(t -> {});
        assertThat(Assurance.validPublisher(valid, NOW)).isTrue();
        assertThat(Assurance.validPublisher(valid, NOW.plusSeconds(299))).isTrue();
        assertThat(Assurance.validPublisher(valid, NOW.plusSeconds(300))).isFalse();
        assertThat(Assurance.authenticatedAt(valid, NOW)).isEqualTo(NOW.minusSeconds(10));
        List<Consumer<Jwt.Builder>> invalid =
                List.of(
                        t -> t.subject(" "),
                        t -> t.claim("amr", List.of("pwd")),
                        t -> t.claim("amr", "pwd otp"),
                        t -> t.claim("acr", "0"),
                        t -> t.claim("auth_time", NOW.plusSeconds(6)),
                        t -> t.claim("auth_time", "bad"),
                        t -> t.issuedAt(NOW.plusSeconds(6)),
                        t -> t.expiresAt(NOW.plusSeconds(301)),
                        t -> t.audience(List.of("safekin-api", "other")),
                        t -> t.claim("typ", "ID"),
                        t -> t.claim("azp", "safekin-web"),
                        t -> t.claim("scope", "openid safekin.publish.extra"));
        for (var change : invalid) assertThat(Assurance.validPublisher(token(change), NOW)).isFalse();
        for (var claim :
                List.of("sub", "auth_time", "amr", "acr", "iat", "exp", "azp", "typ", "aud", "scope"))
            assertThat(Assurance.validPublisher(token(t -> t.claims(c -> c.remove(claim))), NOW))
                    .as("missing " + claim)
                    .isFalse();
    }

    @Test
    void aRefreshedTokenCannotMakeAnEarlierLoginRecent() {
        var token = token(t -> t.claim("auth_time", NOW.minusSeconds(480)));
        assertThat(Assurance.validPublisher(token, NOW)).isTrue();
        assertThat(Assurance.authenticatedAt(token, NOW)).isEqualTo(NOW.minusSeconds(480));
    }

    @Test
    void onlyDeliberateActivityResetsIdleTimeAndItNeverExtendsTheAbsoluteDeadline() {
        var request = new MockHttpServletRequest();
        var session = new MockHttpSession();
        request.setSession(session);
        SessionLimits.login(session, NOW);
        for (int i = 0; i < 900; i += 10) SessionLimits.check(request, NOW.plusSeconds(i));
        assertThat(SessionLimits.deadline(session)).isEqualTo(NOW.plusSeconds(900));
        for (int i = 840; i < 28800; i += 840) SessionLimits.activity(request, NOW.plusSeconds(i));
        assertThat(SessionLimits.deadline(session)).isEqualTo(NOW.plusSeconds(28800));
        SessionLimits.check(request, NOW.plusSeconds(28799));
        assertThatThrownBy(() -> SessionLimits.check(request, NOW.plusSeconds(28800)))
                .isInstanceOf(Failure.class);
        assertThat(session.isInvalid()).isTrue();
        assertThat(SessionLimits.deadline(session)).isEqualTo(Instant.EPOCH);
    }

    @Test
    void invalidOrExpiredSessionsCannotBeRevivedByPostingActivity() {
        var request = new MockHttpServletRequest();
        assertThatThrownBy(() -> SessionLimits.activity(request, NOW)).isInstanceOf(Failure.class);
        var session = new MockHttpSession();
        assertThat(SessionLimits.deadline(session)).isEqualTo(Instant.EPOCH);
        request.setSession(session);
        SessionLimits.login(session, NOW);
        assertThatThrownBy(() -> SessionLimits.activity(request, NOW.plusSeconds(900)))
                .isInstanceOf(Failure.class);
        assertThatThrownBy(() -> SessionLimits.check(request, NOW.plusSeconds(900)))
                .isInstanceOf(Failure.class);
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void noProductionOrWildcardBindingIsAcceptedForThisTrial() {
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var wildcard = DeploymentTest.loopback();
        wildcard.setProperty("server.address", "0.0.0.0");
        assertThatThrownBy(() -> new WebSecurity(wildcard, clock)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new WebSecurity(DeploymentTest.loopback(), clock).clients(""))
                .isInstanceOf(IllegalStateException.class);
        var production = DeploymentTest.loopback();
        production.setProperty("safekin.deployment", "production");
        assertThatThrownBy(() -> new WebSecurity(production, clock))
                .isInstanceOf(IllegalStateException.class);
    }
}
