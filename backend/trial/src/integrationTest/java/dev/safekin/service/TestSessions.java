package dev.safekin.service;

import java.time.Instant;
import org.springframework.mock.web.MockHttpSession;

/** Test-only stand-in for the clock state set by a completed OpenID login. */
public final class TestSessions {
    private TestSessions() {}

    public static MockHttpSession signedIn(Instant now) {
        var session = new MockHttpSession();
        SessionLimits.login(session, now);
        return session;
    }
}
