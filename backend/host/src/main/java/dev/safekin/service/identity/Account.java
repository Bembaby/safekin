package dev.safekin.service.identity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(schema = "identity", name = "accounts")
class Account {
    @Id private UUID id;

    @Column(name = "principal_hash", nullable = false, length = 43, updatable = false)
    private String principalHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "disabled_at")
    private Instant disabledAt;

    @Column(name = "sessions_closed_at")
    private Instant sessionsClosedAt;

    protected Account() {}

    UUID id() {
        return id;
    }

    boolean accepts(Instant authentication) {
        return disabledAt == null && (sessionsClosedAt == null || authentication.isAfter(sessionsClosedAt));
    }
}
