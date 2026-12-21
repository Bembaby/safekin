package dev.safekin.client;

import java.time.Clock;

/** All ordinary builds, including Android, are restricted to the local family lab. */
public final class TrialTargets {
    public static final boolean HOSTED = false;
    static final String ISSUER = "http://localhost:18880/realms/safekin";
    static final String ORIGIN = "http://127.0.0.1:18766";

    private TrialTargets() {}

    static Clock desktopClock() {
        return Clock.systemUTC();
    }
}
