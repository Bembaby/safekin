package dev.safekin.service.audit;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Trail {
    public enum Event {
        ENROLLED,
        DEVICE_DISABLED,
        BROWSER_REGISTERED,
        POLICY_CHANGED,
        PUBLISHING_STOPPED,
        ACCOUNT_CLOSED,
        INVITED,
        CANCELLED,
        REDEEMED,
        APPROVED,
        RESTRICTED,
        REVOKED,
        EXPIRED,
        RECORDS_ACCEPTED,
        ENVELOPES_ACCEPTED,
        CHECKED_ACCESS,
        READ_PAGE,
        READ_RECORD,
        STREAM_OPEN
    }

    private final JdbcTemplate sql;
    private final Clock clock;

    Trail(JdbcTemplate sql, Clock clock) {
        this.sql = sql;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID actor, Event event) {
        sql.update(
                "insert into audit.audit_events(id,actor_id,event,happened_at) values (?,?,?,?)",
                UUID.randomUUID(),
                actor,
                event.name(),
                Timestamp.from(clock.instant()));
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString = "PT6H")
    void trim() {
        sql.execute("select audit.prune()");
    }
}
