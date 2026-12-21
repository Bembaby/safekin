package dev.safekin.publisher;

import dev.safekin.client.TrialSender;
import dev.safekin.client.UploadJournal;
import dev.safekin.client.WithdrawalJournal;
import java.io.IOException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.util.Objects;

/** Local integration fixture. Fail the first checkpoint write after each server acknowledgement. */
final class InterruptedWrites implements UploadJournal {
    private String saved;
    private String interrupted;
    private int writes;
    private PendingRestriction restriction = new PendingRestriction();

    private static final class PendingRestriction implements WithdrawalJournal {
        private Pending pending;

        public Pending read() {
            return pending;
        }

        public void save(Pending request) {
            pending = request;
        }

        public void confirmed(Pending request) {
            if (!request.equals(pending)) throw new AssertionError("Expected an exact restriction");
            pending = null;
        }
    }

    private static KeyPair pair() throws Exception {
        var generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return generator.generateKeyPair();
    }

    TrialSender start() throws Exception {
        return TrialSender.recover(pair(), pair(), Clock.systemUTC(), restriction, this);
    }

    @Override
    public String read() {
        return saved;
    }

    @Override
    public void replace(String expected, String replacement) throws IOException {
        if (!Objects.equals(expected, saved)) throw new AssertionError("Unexpected checkpoint");
        if (interrupted != null) {
            if (!interrupted.equals(replacement)) throw new AssertionError("Replayed checkpoint changed");
            interrupted = null;
        } else if (writes == 2 || writes == 3) {
            interrupted = replacement;
            throw new InterruptedConfirmation();
        }
        writes++;
        saved = replacement;
    }

    @Override
    public void discard() {
        if (restriction.read() == null) throw new AssertionError("Restriction must be durable first");
        saved = null;
    }

    private static final class InterruptedConfirmation extends IOException {}

    void confirmAfterInterruptedWrites(TrialSender sender, String fingerprint) throws Exception {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                if (attempt == 0) sender.approve(fingerprint);
                else sender.publish();
                throw new AssertionError("Expected interrupted confirmation");
            } catch (InterruptedConfirmation expected) {
                if (sender.view().count() != 0 || interrupted == null)
                    throw new AssertionError("Reported success too early");
                try {
                    sender.prepareChange(false);
                    throw new AssertionError("Edited an in-flight request");
                } catch (dev.safekin.client.TrialException waiting) {
                    if (waiting.status() != 0) throw waiting;
                }
            }
        }
        sender.publish();
        if (interrupted != null
                || writes != 4
                || sender.view().count() <= 0
                || saved.contains("ciphertext")
                || saved.contains("wrappedKey")) throw new AssertionError("Missing final confirmation");
        System.out.println("Both interrupted local confirmations replayed successfully");
    }
}
