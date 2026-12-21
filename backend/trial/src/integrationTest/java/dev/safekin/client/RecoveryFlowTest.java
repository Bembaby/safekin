package dev.safekin.client;

import static dev.safekin.client.Wire.*;
import static org.assertj.core.api.Assertions.*;

import dev.safekin.local.RecoveryLab;
import dev.safekin.local.TrialDatabase;
import java.io.IOException;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

/** Never restores into the active trial. Both clusters are made and destroyed by this suite. */
class RecoveryFlowTest extends HouseholdFixture {
    private RecoveryLab live;

    @Override
    TrialDatabase database() throws Exception {
        live = new RecoveryLab(false);
        return live.database();
    }

    @Test
    void restoringAnOlderCopyMustNotResurrectPermissionsKeysOrDelayedUploads() throws Exception {
        var first = new Household();
        var second = new Household();
        var pin = first.pair();
        var independent = second.pair();
        var a = first.record(0, 86421, null);
        var b = second.record(0, 13579, null);
        var delivery = first.batch(a.entry);
        first.phone.post(SEND, delivery, 200);
        second.phone.post(SEND, second.batch(b.entry), 200);
        var path = "/grants/" + pin.grant;
        first.phone.post("/me" + path + "/key-envelopes", first.keys(pin, a), 200);
        second.phone.post(
                "/me/grants/" + independent.grant + "/key-envelopes", second.keys(independent, b), 200);
        var record = path + "/records/" + a.record + first.query;
        var received = first.reader.read(record, 200);
        var invitation = first.offer().text("code");
        assertThat(live.containsOldAccess()).isTrue();

        try (var backup = live.snapshot();
                var target = new RecoveryLab(true)) {
            // Look for match booleans only. The snapshot and cryptographic material stay off stdout.
            assertThat(backup.contains(received.text("ciphertext"))).isTrue();
            assertThat(backup.contains(received.text("wrappedKey"))).isTrue();
            for (var forbidden :
                    List.of(
                            "\"value\":86421",
                            "\"value\":13579",
                            invitation,
                            first.phone.token.getTokenValue(),
                            first.reader.wrapping.getD().toString(),
                            second.reader.proof.getD().toString())) {
                assertThat(backup.contains(forbidden)).isFalse();
            }
            first.phone.remove("/me" + path, 204);
            first.reader.read(record, 404);
            second.reader.remove("/owner/account", 202);
            var current = live.currentState();
            assertThat(current.disabled().contains(UUID.fromString(second.reader.recipient))).isTrue();

            assertThat(target.isolated()).isTrue();
            target.restore(backup);
            assertThat(target.containsOldAccess()).isTrue();
            assertThatThrownBy(target::database).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> target.reconcile(null, false)).isInstanceOf(IllegalStateException.class);
            var mismatch = new RecoveryLab.State(Map.of(), Set.of());
            assertThatThrownBy(() -> target.reconcile(mismatch, false))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> target.reconcile(current, true)).isInstanceOf(IOException.class);
            assertThat(target.isolated()).isTrue();
            assertThat(target.containsOldAccess()).isTrue();
            target.reconcile(current, false);
            assertThat(target.isolated()).isFalse();
            assertThat(target.containsOldAccess()).isFalse();
            assertThatThrownBy(() -> target.restore(backup)).isInstanceOf(IllegalStateException.class);

            try {
                attach(target.database());
                sendRequest(first.phone.raw("GET", "/challenge"), 401);
                sendRequest(first.reader.raw("GET", "/me"), 401);
                sendRequest(second.reader.raw("GET", "/me"), 401);
                var later = Instant.now().plusSeconds(1);
                var reader = new Browser(first.reader.subject, later);
                assertThat(reader.recipient).isEqualTo(first.reader.recipient);
                assertThat(reader.list("/grants").size()).isZero();
                reader.read(record, 404);
                reader.redeem(invitation, 404);
                var phone = new Phone(first.phone.subject, later);
                assertThat(phone.owner).isEqualTo(first.phone.owner);
                phone.get(POLICY, 403);
                phone.enroll();
                assertThat(phone.get(POLICY, 200).one().get("enabled").getAsBoolean()).isFalse();
                phone.post(SEND, delivery, 409);
                var fresh = new Household();
                assertThat(fresh.pair().generation).isEqualTo(fresh.generation);
            } finally {
                detach();
            }
        } finally {
            a.destroy();
            b.destroy();
        }
    }
}
