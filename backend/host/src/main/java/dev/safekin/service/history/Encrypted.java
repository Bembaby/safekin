package dev.safekin.service.history;

import dev.safekin.service.access.Terms;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;

public final class Encrypted {
    private Encrypted() {}

    public record Entry(
            @NotNull UUID recordId,
            @NotNull @Pattern(regexp = Terms.METRIC) String metric,
            @NotNull @Pattern(regexp = "summary") String kind,
            @NotNull LocalDate day,
            @NotNull @Size(min = 1, max = 60) String zone,
            @Positive int revision,
            @NotNull @Pattern(regexp = "upsert|delete") String operation,
            @NotNull @Pattern(regexp = "jose-v1") String format,
            @Size(min = 1, max = 12288) String ciphertext,
            @NotNull @Size(min = 10, max = 18000) String signature) {}

    public record Envelope(
            @NotNull UUID recordId,
            @Positive int revision,
            @NotNull @Size(min = 10, max = 3072) String wrappedKey,
            @NotNull @Size(min = 10, max = 18000) String signature) {}

    public record SharedRecord(
            UUID recordId,
            String metric,
            String kind,
            LocalDate day,
            String zone,
            int revision,
            String operation,
            String format,
            String ciphertext,
            String signature,
            String wrappedKey,
            String wrapSignature) {}

    public record Page(List<SharedRecord> items, String nextCursor, String marker) {
        public Page {
            items = List.copyOf(items);
        }
    }

    public record Freshness(
            Instant checkedAt,
            Instant recheckBy,
            LocalDate latestCoveredDay,
            Instant lastChangedAt,
            String marker) {}

    public record Changed(UUID owner) {}

    public enum Result {
        applied,
        duplicate,
        stale
    }
}
