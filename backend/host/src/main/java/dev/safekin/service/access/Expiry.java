package dev.safekin.service.access;

import dev.safekin.service.Failure;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** A locked retention decision can dispose of old rows only in the transaction that issued it. */
public final class Expiry {
    private final UUID owner;
    private final UUID generation;
    private final LocalDate oldest;
    private final Instant now;
    private final int retired;

    Expiry(Policies.State policy, Instant now, int retired) {
        this.owner = policy.owner();
        this.generation = policy.generation();
        this.oldest = policy.oldest(now);
        this.now = now;
        this.retired = retired;
        TransactionSynchronizationManager.bindSynchronizedResource(Expiry.class, this);
    }

    public void requireCurrent() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.getResource(Expiry.class) != this)
            throw Failure.denied();
    }

    public UUID owner() {
        requireCurrent();
        return owner;
    }

    public UUID generation() {
        requireCurrent();
        return generation;
    }

    public LocalDate oldest() {
        requireCurrent();
        return oldest;
    }

    public Instant checkedAt() {
        requireCurrent();
        return now;
    }

    public int retired() {
        requireCurrent();
        return retired;
    }
}
