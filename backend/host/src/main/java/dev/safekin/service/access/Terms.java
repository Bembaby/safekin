package dev.safekin.service.access;

import dev.safekin.service.Bytes;
import dev.safekin.service.Failure;
import dev.safekin.service.identity.DeviceKey;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

public final class Terms {
    public static final String NOTICE = "family-trial-v1";
    public static final String METRIC = "steps|sleep";

    private Terms() {}

    public record Scope(
            @NotNull @Pattern(regexp = METRIC) String metric,
            @NotNull @Pattern(regexp = "summary") String kind,
            @NotNull LocalDate from,
            @NotNull LocalDate to) {
        public boolean contains(LocalDate day) {
            return !day.isBefore(from) && !day.isAfter(to);
        }

        public boolean contains(Scope other) {
            return metric.equals(other.metric)
                    && kind.equals(other.kind)
                    && contains(other.from)
                    && contains(other.to);
        }
    }

    public record Policy(
            boolean enabled,
            UUID generation,
            UUID phoneId,
            String zone,
            int version,
            int summaryDays,
            int sampleDays,
            LocalDate oldestDay,
            LocalDate latestDay,
            List<String> metrics,
            int summaryLimit,
            int sampleLimit,
            String notice) {
        public Policy {
            metrics = List.copyOf(metrics);
        }

        public String etag() {
            return "\"policy-" + generation + "-" + version + "\"";
        }
    }

    public record PolicyChange(
            @NotBlank @Size(max = 60) String zone,
            @NotNull @Min(1) @Max(90) Integer summaryDays,
            @NotNull @Min(0) @Max(0) Integer sampleDays,
            @NotNull @Min(0) @Max(90) Integer priorDays,
            @NotNull @Size(min = 1, max = 2) List<@NotNull @Pattern(regexp = METRIC) String> metrics,
            @NotNull @Pattern(regexp = NOTICE) String notice) {}

    public record InviteRequest(
            @NotNull @Size(min = 1, max = 2) List<@NotNull @Valid Scope> scopes,
            @NotNull Instant expiresAt,
            @NotNull @Pattern(regexp = NOTICE) String notice,
            @Positive int policyVersion) {}

    public record Invitation(UUID invitationId, String state, Instant expiresAt, String code) {}

    public record Confirm(
            @Positive int version,
            @NotNull UUID recipientId,
            @NotNull UUID deviceId,
            @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{43}") String pairingDigest,
            @NotNull @Pattern(regexp = NOTICE) String notice) {}

    public record Narrow(
            @NotNull @Size(min = 1, max = 2) List<@NotNull @Valid Scope> scopes,
            @NotNull Instant expiresAt,
            @NotNull @Pattern(regexp = NOTICE) String notice) {}

    public record Grant(
            UUID grantId,
            UUID ownerId,
            UUID recipientId,
            UUID generation,
            UUID phoneId,
            DeviceKey phoneSigning,
            UUID deviceId,
            DeviceKey proofKey,
            DeviceKey wrappingKey,
            List<Scope> scopes,
            String zone,
            Instant expiresAt,
            int version,
            String state,
            String notice,
            LocalDate oldestDay,
            LocalDate latestDay) {
        public Grant {
            scopes = List.copyOf(scopes);
        }

        public String etag() {
            return "\"grant-" + grantId + "-" + version + "\"";
        }

        public String pairingDigest(String host) {
            String coverage =
                    scopes.stream()
                            .sorted(Comparator.comparing(Scope::metric))
                            .map(s -> String.join(":", s.metric, s.kind, s.from.toString(), s.to.toString()))
                            .collect(Collectors.joining(","));
            return Bytes.digest(
                    String.join(
                            "\n",
                            "safekin-pair-v1",
                            host,
                            ownerId.toString(),
                            recipientId.toString(),
                            generation.toString(),
                            phoneId.toString(),
                            phoneSigning.fingerprint(),
                            grantId.toString(),
                            deviceId.toString(),
                            proofKey.fingerprint(),
                            wrappingKey.fingerprint(),
                            zone,
                            coverage,
                            Long.toString(expiresAt.getEpochSecond()),
                            notice));
        }
    }

    public static void match(String supplied, String expected) {
        if (!expected.equals(supplied)) throw Failure.precondition(supplied == null);
    }

    static LocalDate later(LocalDate a, LocalDate b) {
        return a == null || b.isAfter(a) ? b : a;
    }

    static LocalDate earlier(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }
}
