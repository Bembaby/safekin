package dev.safekin.service.sync;

import dev.safekin.service.history.Encrypted.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

final class Delivery {
    record Summary(
            @NotNull UUID deliveryId,
            @NotNull UUID phoneId,
            @NotNull UUID generation,
            @Positive int policyVersion,
            @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid Entry> entries) {}

    record Keys(
            @NotNull UUID deliveryId,
            @NotNull UUID phoneId,
            @NotNull UUID generation,
            @Positive int policyVersion,
            @Positive int grantVersion,
            @NotNull UUID deviceId,
            @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid Envelope> entries) {}

    record Outcome(int index, Result result) {}

    record Receipt(
            UUID deliveryId,
            int applied,
            int duplicate,
            int stale,
            List<Outcome> outcomes,
            Instant committedAt) {
        Receipt {
            outcomes = List.copyOf(outcomes);
        }

        static Receipt from(UUID id, List<Result> results, Instant time) {
            return new Receipt(
                    id,
                    java.util.Collections.frequency(results, Result.applied),
                    java.util.Collections.frequency(results, Result.duplicate),
                    java.util.Collections.frequency(results, Result.stale),
                    IntStream.range(0, results.size()).mapToObj(i -> new Outcome(i, results.get(i))).toList(),
                    time);
        }
    }

    private Delivery() {}
}
