package dev.safekin.service;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import java.util.Comparator;
import java.util.stream.Stream;

public final class SessionLimits {
    private static final String START = "sk.login";
    private static final String ACTIVE = "sk.active";

    private SessionLimits() {}

    static void login(HttpSession session, Instant now) {
        session.setAttribute(START, now);
        session.setAttribute(ACTIVE, now);
    }

    public static void activity(HttpServletRequest request, Instant now) {
        HttpSession s = request.getSession(false);
        if (!now.isBefore(deadline(s))) throw Failure.unauthorized();
        s.setAttribute(ACTIVE, now);
    }

    static void check(HttpServletRequest request, Instant now) {
        HttpSession s = request.getSession(false);
        if (s != null && !now.isBefore(deadline(s))) {
            s.invalidate();
            throw Failure.unauthorized();
        }
    }

    public static Instant deadline(HttpSession s) {
        try {
            if (s == null
                    || !(s.getAttribute(START) instanceof Instant initial)
                    || !(s.getAttribute(ACTIVE) instanceof Instant last)) return Instant.EPOCH;
            return Stream.of(initial.plusSeconds(28800), last.plusSeconds(900))
                    .min(Comparator.naturalOrder())
                    .orElseThrow();
        } catch (IllegalStateException invalidated) {
            return Instant.EPOCH;
        }
    }
}
