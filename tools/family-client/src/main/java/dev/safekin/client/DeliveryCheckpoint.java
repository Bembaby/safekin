package dev.safekin.client;

import static dev.safekin.client.Wire.*;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * Progress after a deliberate in-person comparison. Only the two requests that still need confirmation are
 * retained. A confirmed checkpoint has a single editable revision pointer. There is no login, invitation,
 * proof, raw measurement or unwrapped content key in this format.
 */
record DeliveryCheckpoint(
        Binding binding, Latest latest, int count, String records, String envelopes, Limit limit) {
    // Absent on ordinary v1 snapshots, so an existing verified journal stays readable.
    enum Limit {
        CONTROLS_ONLY
    }

    DeliveryCheckpoint(Binding binding, Latest latest, int count, String records, String envelopes) {
        this(binding, latest, count, records, envelopes, null);
    }

    boolean expired(Instant now) {
        return !now.isBefore(Instant.parse(binding.expires()));
    }

    DeliveryCheckpoint restrict() {
        return new DeliveryCheckpoint(binding, null, 0, null, null, Limit.CONTROLS_ONLY);
    }

    record Binding(
            String origin,
            String issuer,
            String owner,
            String device,
            String registration,
            String policy,
            String grant,
            String comparison,
            String expires,
            int version) {
        Binding {
            if (!ORIGIN.equals(origin) || !ISSUER.equals(issuer) || version < 2) throw invalid();
            for (String value : List.of(owner, device, grant)) uuid(value);
            for (String value : List.of(registration, policy, comparison))
                if (!value.matches("[A-Za-z0-9_-]{43}")) throw invalid();
            Instant.parse(expires);
        }

        static Binding reviewed(EndpointKeys keys, Pairing pin, JsonObject policy) {
            return new Binding(
                    ORIGIN,
                    ISSUER,
                    pin.owner,
                    keys.device,
                    digest(JSON.toJson(keys.registration())),
                    digest(JSON.toJson(policy)),
                    pin.grant,
                    pin.digest,
                    pin.expiry.toString(),
                    Math.addExact(pin.version, 1));
        }

        void check(EndpointKeys keys, JsonObject current) {
            if (!keys.device.equals(device)
                    || !digest(JSON.toJson(keys.registration())).equals(registration)
                    || !digest(JSON.toJson(current)).equals(policy)) throw Pairing.changed();
        }

        void check(Pairing observed, boolean approved) {
            if (!grant.equals(observed.grant)
                    || !owner.equals(observed.owner)
                    || !comparison.equals(observed.digest)
                    || !expires.equals(observed.expiry.toString())
                    || observed.version != (approved ? version : version - 1)) throw Pairing.changed();
        }

        @Override
        public String toString() {
            return "Reviewed sharing context";
        }
    }

    record Latest(String record, String metric, String day, int revision, boolean deleted) {
        Latest {
            uuid(record);
            if (!Set.of("steps", "sleep").contains(metric) || revision < 1) throw invalid();
            LocalDate.parse(day);
        }

        static Latest of(EndpointKeys.Day day) {
            return new Latest(day.record, day.metric, day.date.toString(), day.revision, day.deleted());
        }

        @Override
        public String toString() {
            return "Editable revision";
        }
    }

    DeliveryCheckpoint {
        Objects.requireNonNull(binding);
        if (limit != null && latest != null) throw invalid();
        if (latest == null) {
            if (count != 0 || records != null || envelopes != null) throw invalid();
        } else {
            if (count < 1 || count > 60) throw invalid();
            if (records != null) checkBatch(records, false, binding);
            if (envelopes != null) checkBatch(envelopes, true, binding);
            if (latest.deleted() && envelopes != null) throw invalid();
            if (records != null && !latest.deleted() && envelopes == null) throw invalid();
        }
    }

    static DeliveryCheckpoint reviewed(EndpointKeys keys, Pairing pin, JsonObject policy) {
        return new DeliveryCheckpoint(Binding.reviewed(keys, pin, policy), null, 0, null, null);
    }

    private static void uuid(String id) {
        if (!UUID.fromString(id).toString().equals(id)) throw invalid();
    }

    private static void checkBatch(String bytes, boolean wraps, Binding binding) {
        if (bytes.length() > 262144 || !StandardCharsets.US_ASCII.newEncoder().canEncode(bytes))
            throw invalid();
        var batch = JSON.fromJson(bytes, JsonObject.class);
        var names = new HashSet<>(Set.of("deliveryId", "phoneId", "generation", "policyVersion", "entries"));
        if (wraps) names.addAll(Set.of("grantVersion", "deviceId"));
        if (!batch.keySet().equals(names)
                || !JSON.toJson(batch).equals(bytes)
                || !binding.device().equals(id(batch, "phoneId"))
                || integer(batch, "policyVersion") < 1) throw invalid();
        id(batch, "deliveryId");
        id(batch, "generation");
        if (wraps) {
            if (integer(batch, "grantVersion") != binding.version()) throw invalid();
            id(batch, "deviceId");
        }
        var entries = batch.getAsJsonArray("entries");
        if (entries.isEmpty() || entries.size() > 60) throw invalid();
        for (var item : entries) {
            var row = item.getAsJsonObject();
            id(row, "recordId");
            if (integer(row, "revision") < 1 || !field(row, "signature").matches("[A-Za-z0-9_.-]+"))
                throw invalid();
            if (wraps) {
                if (!row.keySet().equals(Set.of("recordId", "revision", "wrappedKey", "signature"))
                        || !field(row, "wrappedKey").matches("[A-Za-z0-9_.-]+")) throw invalid();
            } else {
                boolean deleted = "delete".equals(field(row, "operation"));
                var expected =
                        new HashSet<>(
                                Set.of(
                                        "recordId",
                                        "revision",
                                        "metric",
                                        "kind",
                                        "day",
                                        "zone",
                                        "operation",
                                        "format",
                                        "signature"));
                if (!deleted) {
                    expected.add("ciphertext");
                    if (!"upsert".equals(field(row, "operation"))
                            || !field(row, "ciphertext").matches("[A-Za-z0-9_.-]+")) throw invalid();
                }
                if (!row.keySet().equals(expected)
                        || !ZONE.equals(field(row, "zone"))
                        || !"summary".equals(field(row, "kind"))
                        || !"jose-v1".equals(field(row, "format"))
                        || !Set.of("steps", "sleep").contains(field(row, "metric"))) throw invalid();
                LocalDate.parse(field(row, "day"));
            }
        }
    }

    boolean delivered() {
        return latest != null && records == null && envelopes == null;
    }

    void validateTarget(EndpointKeys keys, Pairing grant, JsonObject policy) {
        if (limit != null) throw Pairing.changed();
        binding.check(keys, policy);
        binding.check(grant, true);
        for (String body : new String[] {records, envelopes}) {
            if (body == null) continue;
            var batch = JSON.fromJson(body, JsonObject.class);
            if (!grant.generation.equals(id(batch, "generation"))
                    || integer(batch, "policyVersion") != integer(policy, "version")) throw Pairing.changed();
            if (batch.has("deviceId") && !grant.browser.equals(id(batch, "deviceId")))
                throw Pairing.changed();
        }
    }

    DeliveryCheckpoint acknowledge(JsonObject receipt) throws IOException {
        if (records != null) {
            BatchReceipt.confirm(records, receipt);
            return new DeliveryCheckpoint(binding, latest, count, null, envelopes);
        }
        if (envelopes == null) throw invalid();
        BatchReceipt.confirm(envelopes, receipt);
        return new DeliveryCheckpoint(binding, latest, count, null, null);
    }

    String encode() {
        String result = JSON.toJson(this);
        if (result.length() > UploadJournal.LIMIT) throw invalid();
        return result;
    }

    static DeliveryCheckpoint read(String text) throws IOException {
        if (text == null) return null;
        try {
            if (text.length() > UploadJournal.LIMIT) throw invalid();
            var state = JSON.fromJson(text, DeliveryCheckpoint.class);
            if (!state.encode().equals(text)) throw invalid();
            return state;
        } catch (RuntimeException invalid) {
            throw new IOException("Cannot verify the saved test delivery.");
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid trial delivery checkpoint.");
    }

    @Override
    public String toString() {
        return "Trial delivery progress";
    }
}
