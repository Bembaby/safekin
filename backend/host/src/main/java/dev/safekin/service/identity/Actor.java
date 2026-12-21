package dev.safekin.service.identity;

import dev.safekin.service.Failure;
import java.time.Instant;
import java.util.UUID;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Only Identity can issue a verified principal. Active for the issuing transaction alone. */
public final class Actor {
    public enum Client {
        PHONE,
        BROWSER
    }

    private final Client client;
    private final UUID id;
    private final UUID device;
    private final Instant authentication;
    private final Instant deadline;
    private final String credential;
    private final Object transaction;

    Actor(
            UUID id,
            Client client,
            UUID device,
            Instant authentication,
            Instant deadline,
            String credential,
            Object transaction) {
        this.id = id;
        this.client = client;
        this.device = device;
        this.authentication = authentication;
        this.deadline = deadline;
        this.credential = credential;
        this.transaction = transaction;
    }

    Actor onDevice(UUID deviceId) {
        return new Actor(id, client, deviceId, authentication, deadline, credential, transaction);
    }

    public void requireCurrent() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.getResource(Actor.class) != transaction)
            throw Failure.denied();
    }

    public UUID id() {
        requireCurrent();
        return id;
    }

    public UUID device() {
        requireCurrent();
        if (device == null) throw Failure.denied();
        return device;
    }

    public Client client() {
        return client;
    }

    public Instant deadline() {
        return deadline;
    }

    public Instant freshUntil() {
        return authentication.plusSeconds(300);
    }

    public void requireFresh(Instant now) {
        if (!now.isBefore(freshUntil())) throw Failure.reauthenticate();
    }

    String credential() {
        return credential;
    }
}
