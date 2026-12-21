package dev.safekin.client;

import static org.junit.jupiter.api.Assertions.*;

import dev.safekin.client.WithdrawalJournal.Pending;
import dev.safekin.client.WithdrawalJournal.Scope;
import java.io.IOException;
import java.time.Clock;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WithdrawalJournalTest {
    private final UUID wearer = UUID.randomUUID();
    private final UUID phone = UUID.randomUUID();
    private final UUID grant = UUID.randomUUID();
    private final Pending one = new Pending(wearer, phone, Scope.GRANT, grant);
    private final Pending all = new Pending(wearer, phone, Scope.PUBLISHING, null);

    private record ReadOnlyJournal(Pending pending) implements WithdrawalJournal {
        @Override
        public Pending read() throws IOException {
            if (pending == null) throw new IOException("Cannot read protected state.");
            return pending;
        }

        @Override
        public void save(Pending request) {
            fail("No signed-in owner.");
        }

        @Override
        public void confirmed(Pending request) {
            fail("No server confirmation.");
        }
    }

    @Test
    void theJournalCanSelectOnlyAnExactGrantOrThePublishingPolicy() {
        assertEquals("/me/grants/" + grant, one.path());
        assertEquals("/me/upload-policy", all.path());
        assertEquals("Pending withdrawal", one.toString());
        assertThrows(IllegalArgumentException.class, () -> new Pending(wearer, phone, Scope.GRANT, null));
        assertThrows(
                IllegalArgumentException.class, () -> new Pending(wearer, phone, Scope.PUBLISHING, grant));
        assertThrows(NullPointerException.class, () -> new Pending(null, phone, Scope.GRANT, grant));
    }

    @Test
    void recoveryCannotPublishChangeScopeOrSendBeforeOwnerAuthentication() throws Exception {
        for (Pending request : new Pending[] {one, all}) {
            var journal = new ReadOnlyJournal(request);
            try (var sender =
                    new TrialSender(
                            EndpointKeys.temporary(), EndpointKeys.temporary(), Clock.systemUTC(), journal)) {
                var view = sender.view();
                assertTrue(view.pendingStop());
                assertEquals(TrialSender.Stage.SIGN_IN, view.stage());
                assertEquals(request == all, view.erasing());
                assertNull(view.invitation());
                assertNull(view.comparison());
                assertEquals(0, view.count());
                assertThrows(TrialException.class, () -> sender.invite(true, false, 7));
                assertThrows(TrialException.class, sender::publish);
                assertThrows(TrialException.class, () -> sender.revise(false));
                assertThrows(TrialException.class, () -> sender.approve("unrelated"));
                var grantError = assertThrows(TrialException.class, sender::revoke);
                var policyError = assertThrows(TrialException.class, sender::stopAll);
                assertEquals(request == one ? 401 : 0, grantError.status());
                assertEquals(request == all ? 401 : 0, policyError.status());
                assertEquals(view, sender.view());
            }
            assertSame(request, journal.read());
        }
    }

    @Test
    void unreadableStateBlocksNewPublishing() {
        assertThrows(
                IOException.class,
                () ->
                        new TrialSender(
                                EndpointKeys.temporary(),
                                EndpointKeys.temporary(),
                                Clock.systemUTC(),
                                new ReadOnlyJournal(null)));
    }
}
