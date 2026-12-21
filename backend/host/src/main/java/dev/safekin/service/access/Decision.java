package dev.safekin.service.access;

import dev.safekin.service.Failure;
import dev.safekin.service.access.Terms.*;
import dev.safekin.service.identity.Actor;
import dev.safekin.service.identity.DeviceKey;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A capability tied to one authenticated operation while the issuer holds the database lock. */
public final class Decision {
    public enum Use {
        PUBLISH,
        WRAP,
        PAGE,
        RECORD,
        FRESHNESS,
        STREAM,
        REVOKE,
        ERASE,
        TRIM
    }

    private final Actor actor;
    private final Use use;
    private final UUID owner;
    private final Policy policy;
    private final Grant grant;
    private final DeviceKey signing;
    private final List<Scope> scopes;
    private final Clock clock;
    private final Instant checked;
    private final Instant until;
    private final UUID grantId;

    Decision(
            Actor actor,
            Use use,
            UUID owner,
            Policy policy,
            Grant grant,
            UUID grantId,
            DeviceKey signing,
            List<Scope> scopes,
            Clock clock,
            Instant checked,
            Instant until) {
        this.actor = actor;
        this.use = use;
        this.owner = owner;
        this.policy = policy;
        this.grant = grant;
        this.grantId = grantId;
        this.signing = signing;
        this.scopes = List.copyOf(scopes);
        this.clock = clock;
        this.checked = checked;
        this.until = until;
    }

    public void require(Use expected) {
        actor.requireCurrent();
        if (use != expected || !clock.instant().isBefore(until)) throw Failure.concealed();
    }

    public void requireDay(String metric, String kind, LocalDate day) {
        require(use);
        if (scopes.stream()
                .noneMatch(s -> s.metric().equals(metric) && s.kind().equals(kind) && s.contains(day)))
            throw Failure.invalid();
    }

    public UUID owner() {
        return owner;
    }

    public Policy policy() {
        return policy;
    }

    public Grant grant() {
        return grant;
    }

    public UUID grantId() {
        return grantId;
    }

    public com.nimbusds.jose.jwk.ECKey verificationKey() {
        return signing.jwk();
    }

    public String recipientFingerprint() {
        return grant.wrappingKey().fingerprint();
    }

    public List<Scope> scopes() {
        return scopes;
    }

    public Instant checkedAt() {
        return checked;
    }

    public Instant recheckBy() {
        return until;
    }

    public UUID recipient() {
        return actor.id();
    }
}
