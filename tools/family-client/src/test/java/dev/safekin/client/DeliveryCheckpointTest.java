package dev.safekin.client;

import static dev.safekin.client.Wire.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import dev.safekin.client.DeliveryCheckpoint.Binding;
import dev.safekin.client.DeliveryCheckpoint.Latest;
import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DeliveryCheckpointTest {
    private static String next() {
        return UUID.randomUUID().toString();
    }

    private final String device = next(),
            owner = next(),
            grant = next(),
            generation = next(),
            record = next();
    private final Binding binding =
            new Binding(
                    ORIGIN,
                    ISSUER,
                    owner,
                    device,
                    digest("phone"),
                    digest("policy"),
                    grant,
                    digest("comparison"),
                    "2026-12-15T14:00:00Z",
                    2);
    private final Latest head = new Latest(record, "steps", "2026-12-12", 2, false);

    private String batch(boolean wrap, boolean deleted) {
        var row = object("recordId", record, "revision", 2, "signature", "synthetic.proof.signature");
        var b = object("phoneId", device, "generation", generation, "policyVersion", 1, "deliveryId", next());
        if (wrap) {
            b.addProperty("deviceId", next());
            b.addProperty("grantVersion", 2);
            row.addProperty("wrappedKey", "synthetic.encrypted.wrapped.key.tag");
        } else {
            row.addProperty("metric", "steps");
            row.addProperty("kind", "summary");
            row.addProperty("day", "2026-12-12");
            row.addProperty("format", "jose-v1");
            row.addProperty("zone", ZONE);
            row.addProperty("operation", deleted ? "delete" : "upsert");
            if (!deleted) row.addProperty("ciphertext", "synthetic..ciphertext.bytes.tag");
        }
        b.add("entries", JSON.toJsonTree(List.of(row)));
        return JSON.toJson(b);
    }

    private JsonObject receipt(String bytes) {
        return object(
                "deliveryId",
                id(JSON.fromJson(bytes, JsonObject.class), "deliveryId"),
                "applied",
                1,
                "duplicate",
                0,
                "stale",
                0,
                "committedAt",
                "2026-12-15T12:00:00Z",
                "outcomes",
                List.of(object("index", 0, "result", "applied")));
    }

    @Test
    void losingEitherAcknowledgementRetainsExactBytesAndOnlyThePendingHalf() throws Exception {
        var first = new DeliveryCheckpoint(binding, head, 7, batch(false, false), batch(true, false));
        String saved = first.encode();
        var records = DeliveryCheckpoint.read(saved);
        assertFalse(records.delivered());
        assertEquals(first.records(), records.records());
        assertThrows(IOException.class, () -> records.acknowledge(receipt(records.envelopes())));
        assertEquals(saved, records.encode());
        var envelope = DeliveryCheckpoint.read(records.acknowledge(receipt(records.records())).encode());
        assertFalse(envelope.delivered());
        assertNull(envelope.records());
        assertFalse(envelope.encode().contains("ciphertext"));
        assertEquals(first.envelopes(), envelope.envelopes());
        assertThrows(IOException.class, () -> envelope.acknowledge(receipt(records.records())));
        var done = DeliveryCheckpoint.read(envelope.acknowledge(receipt(envelope.envelopes())).encode());
        assertTrue(done.delivered());
        assertEquals(head, done.latest());
        assertFalse(done.encode().contains("signature"));
        assertFalse(done.encode().contains("wrappedKey"));
        assertFalse(done.toString().contains(grant));
        assertFalse(done.binding().toString().contains(device));
    }

    @Test
    void aRemovalNeedsOneReceiptAndCarriesNoNewEnvelope() throws Exception {
        var deleted = new Latest(record, "steps", "2026-12-12", 2, true);
        var removal = new DeliveryCheckpoint(binding, deleted, 6, batch(false, true), null);
        assertFalse(removal.delivered());
        assertTrue(removal.acknowledge(receipt(removal.records())).delivered());
        assertThrows(
                IllegalArgumentException.class,
                () -> new DeliveryCheckpoint(binding, deleted, 6, removal.records(), batch(true, false)));
    }

    @Test
    void refuseOtherHostsUnknownFieldsMissingEntriesAndInvalidProgress() throws Exception {
        var saved = new DeliveryCheckpoint(binding, head, 7, batch(false, false), batch(true, false));
        assertNull(DeliveryCheckpoint.read(null));
        for (String s :
                List.of(
                        "",
                        "{}",
                        "null",
                        saved.encode().replace(ORIGIN, "https://invalid.example"),
                        saved.encode().replace(ISSUER, "https://example.invalid"),
                        saved.encode().replace("ciphertext", "value"),
                        saved.encode().replace("policyVersion", "credential"),
                        saved.encode().replace("registration", "token"),
                        saved.encode().replace("steps", "unknown"),
                        saved.encode().replace("comparison", "caller"),
                        saved.encode().substring(1),
                        "x".repeat(UploadJournal.LIMIT + 1))) {
            assertThrows(IOException.class, () -> DeliveryCheckpoint.read(s));
        }
        assertThrows(
                IllegalArgumentException.class,
                () -> new DeliveryCheckpoint(binding, head, 1, batch(false, false), null));
        var policy = object("version", 1);
        var keys =
                new EndpointKeys(EndpointKeys.temporary(), EndpointKeys.temporary(), UUID.fromString(device));
        assertThrows(TrialException.class, () -> binding.check(keys, policy));
    }

    private static class LocalCopy implements UploadJournal {
        String saved;
        boolean failWrites;

        public String read() {
            return saved;
        }

        public void replace(String expected, String next) throws IOException {
            if (failWrites) throw new IOException("No space.");
            assertTrue(saved.equals(expected));
            saved = next;
        }

        public void discard() {
            fail();
        }
    }

    private TrialSender reopen(LocalCopy uploads, String time) throws Exception {
        var control =
                new WithdrawalJournal() {
                    public Pending read() {
                        return null;
                    }

                    public void save(Pending request) {
                        fail();
                    }

                    public void confirmed(Pending request) {
                        fail();
                    }
                };
        return TrialSender.recover(
                EndpointKeys.temporary(),
                EndpointKeys.temporary(),
                Clock.fixed(java.time.Instant.parse(time), java.time.ZoneOffset.UTC),
                control,
                uploads);
    }

    @Test
    void expiryDropsTheOriginalBodiesBeforeSignInAndDoesNotExtendOnClockRollback() throws Exception {
        var copy = new LocalCopy();
        copy.saved =
                new DeliveryCheckpoint(binding, head, 7, batch(false, false), batch(true, false)).encode();
        String original = copy.saved;
        try (var early = reopen(copy, "2026-12-15T13:59:59Z")) {
            assertTrue(original.equals(copy.saved));
            assertEquals(TrialSender.Stage.SIGN_IN, early.view().stage());
            assertNull(early.view().ownerLabel());
            assertNull(early.view().edit());
            assertThrows(TrialException.class, early::publish);
        }
        try (var due = reopen(copy, binding.expires())) {
            assertEquals(TrialSender.Stage.SIGN_IN, due.view().stage());
            assertFalse(due.cleanupFailed());
            var controls = DeliveryCheckpoint.read(copy.saved);
            assertEquals(DeliveryCheckpoint.Limit.CONTROLS_ONLY, controls.limit());
            assertNull(controls.latest());
            assertNull(controls.records());
            assertNull(controls.envelopes());
            assertEquals(grant, controls.binding().grant());
            assertThrows(TrialException.class, due::publish);
        }
        try (var earlier = reopen(copy, "2026-12-15T13:59:59Z")) {
            assertEquals(DeliveryCheckpoint.Limit.CONTROLS_ONLY, DeliveryCheckpoint.read(copy.saved).limit());
            assertThrows(TrialException.class, earlier::resume);
        }
    }

    @Test
    void offlineCleanupFailureStillOpensARestrictedSender() throws Exception {
        var copy = new LocalCopy();
        copy.saved =
                new DeliveryCheckpoint(binding, head, 7, batch(false, false), batch(true, false)).encode();
        copy.failWrites = true;
        try (var sender = reopen(copy, binding.expires())) {
            assertEquals(TrialSender.Stage.SIGN_IN, sender.view().stage());
            assertTrue(sender.cleanupFailed());
            assertNull(sender.view().edit());
            assertThrows(TrialException.class, sender::publish);
        }
    }

    @Test
    void aPendingRestrictionAlwaysWinsEvenWhenTheDeliveryStoreIsUnreadable() throws Exception {
        var pending =
                new WithdrawalJournal.Pending(
                        UUID.fromString(owner),
                        UUID.fromString(device),
                        WithdrawalJournal.Scope.GRANT,
                        UUID.fromString(grant));
        var withdrawal =
                new WithdrawalJournal() {
                    public Pending read() {
                        return pending;
                    }

                    public void save(Pending request) {
                        fail();
                    }

                    public void confirmed(Pending request) {
                        fail();
                    }
                };
        var uploads =
                new UploadJournal() {
                    public String read() {
                        throw new AssertionError("Upload recovery must be skipped");
                    }

                    public void replace(String old, String next) {
                        fail();
                    }

                    public void discard() {
                        fail();
                    }
                };
        try (var sender =
                TrialSender.recover(
                        EndpointKeys.temporary(),
                        EndpointKeys.temporary(),
                        Clock.systemUTC(),
                        withdrawal,
                        uploads)) {
            assertTrue(sender.view().pendingStop());
            assertEquals(TrialSender.Stage.SIGN_IN, sender.view().stage());
            assertThrows(TrialException.class, sender::resume);
            assertThrows(TrialException.class, sender::publish);
            assertThrows(TrialException.class, () -> sender.prepareChange(false));
        }
    }
}
