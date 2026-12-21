package dev.safekin.service.identity;

import dev.safekin.service.Failure;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Single-instance trial limits. Revocation has its own budget even after a noisy read loop. */
@Component
final class Budget {
    private record Bucket(UUID id, String kind) {}

    private final Map<Bucket, Integer> requests = new HashMap<>();
    private long minute = -1;
    private final Clock clock;

    Budget(Clock clock) {
        this.clock = clock;
    }

    synchronized void count(UUID account, String method, String path) {
        long window = clock.instant().getEpochSecond() / 60;
        if (window != minute) {
            minute = window;
            requests.clear();
        }
        String kind =
                "DELETE".equals(method)
                        ? "withdraw"
                        : path.endsWith("/redeem")
                                ? "redeem"
                                : path.endsWith("/invitations") && "POST".equals(method) ? "invite" : "other";
        int max =
                switch (kind) {
                    case "withdraw" -> 60;
                    case "redeem", "invite" -> 8;
                    default -> 360;
                };
        if (requests.size() > 8192 || requests.merge(new Bucket(account, kind), 1, Integer::sum) > max)
            throw Failure.limited();
    }
}
