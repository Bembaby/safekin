package dev.safekin.service;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.security.oauth2.core.ClaimAccessor;
import org.springframework.security.oauth2.jwt.Jwt;

/** Keycloak contract for the isolated password and TOTP realm. */
public final class Assurance {
    // The provider redirects right after the password and code, so a new session needs a sign-in
    // from moments ago. An older time means a provider session was reused.
    static final long SIGN_IN_SECONDS = 120;

    private Assurance() {}

    /** A new dashboard session needs a sign-in that just happened, not a provider session left open. */
    public static Instant freshSignIn(ClaimAccessor token, Instant now) {
        Instant time = authenticatedAt(token, now);
        if (time.isBefore(now.minusSeconds(SIGN_IN_SECONDS))) throw Failure.unauthorized();
        return time;
    }

    public static Instant authenticatedAt(ClaimAccessor token, Instant now) {
        try {
            Object methods = token.getClaim("amr");
            Instant time = token.getClaimAsInstant("auth_time");
            if (!"1".equals(token.getClaimAsString("acr"))
                    || !(methods instanceof Collection<?> amr)
                    || !amr.containsAll(List.of("pwd", "otp"))
                    || time == null
                    || time.isAfter(now.plusSeconds(5))
                    || now.isBefore(Instant.EPOCH)
                    || token.getClaimAsString("sub") == null
                    || token.getClaimAsString("sub").isBlank()) throw Failure.unauthorized();
            return time;
        } catch (RuntimeException invalid) {
            throw Failure.unauthorized();
        }
    }

    static boolean validPublisher(Jwt jwt, Instant now) {
        try {
            Instant start = jwt.getIssuedAt();
            Instant end = jwt.getExpiresAt();
            var authenticated = authenticatedAt(jwt, now);
            return start != null
                    && end != null
                    && !start.isAfter(now.plusSeconds(5))
                    && now.isBefore(end)
                    && end.isAfter(start)
                    && !end.isAfter(start.plusSeconds(300))
                    && !authenticated.isAfter(start.plusSeconds(5))
                    && jwt.getAudience().equals(List.of("safekin-api"))
                    && "Bearer".equals(jwt.getClaimAsString("typ"))
                    && "safekin-android".equals(jwt.getClaimAsString("azp"))
                    && List.of(jwt.getClaimAsString("scope").split(" ")).contains("safekin.publish");
        } catch (RuntimeException invalid) {
            return false;
        }
    }
}
