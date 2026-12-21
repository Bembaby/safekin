package dev.safekin.client;

import java.io.IOException;
import java.net.Proxy;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import javax.net.ssl.HttpsURLConnection;

/** Only the separate desktop staging build can send the bundled fictional summaries here. */
public final class TrialTargets {
    public static final boolean HOSTED = true;
    static final String ISSUER = "https://gateway-staging-3eaea18d.up.railway.app/realms/safekin";
    static final String ORIGIN = "https://gateway-staging-bf50d916.up.railway.app";

    private TrialTargets() {}

    // Only adjust this process. Use an uncached, fixed TLS destination before any sign-in.
    // Refuse stale or slow samples and large clock errors. Token verification stays unchanged.
    static Clock desktopClock() throws IOException {
        var source = URI.create(ISSUER + "/protocol/openid-connect/certs");
        var conn = (HttpsURLConnection) source.toURL().openConnection(Proxy.NO_PROXY);
        conn.setInstanceFollowRedirects(false);
        conn.setUseCaches(false);
        conn.setConnectTimeout(4000);
        conn.setReadTimeout(4000);
        conn.setRequestProperty("Cache-Control", "no-cache");
        conn.setRequestProperty("Accept", "application/json");
        var clock = Clock.systemUTC();
        long start = clock.millis();
        try {
            int status = conn.getResponseCode();
            long delay = clock.millis() - start;
            long date = conn.getDate();
            long delta = date + 500 - (start + delay / 2);
            if (status != 200
                    || date <= 0
                    || delay < 0
                    || delay > 4000
                    || conn.getHeaderFieldLong("Age", 0) != 0
                    || Math.abs(delta) > 60000)
                throw new IOException("Check the computer clock and connection to the trial.");
            return Clock.offset(clock, Duration.ofMillis(delta));
        } finally {
            conn.disconnect();
        }
    }
}
