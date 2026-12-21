package dev.safekin.service.access;

import dev.safekin.service.Failure;
import dev.safekin.service.identity.Actor;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class RetentionPolicy {
    private final Policies policies;
    private final Agreements links;
    private final Clock clock;
    private final JdbcTemplate sql;

    RetentionPolicy(Policies policies, Agreements links, Clock clock, JdbcTemplate sql) {
        this.policies = policies;
        this.links = links;
        this.clock = clock;
        this.sql = sql;
    }

    private void begin() {
        if (TransactionSynchronizationManager.hasResource(Actor.class)
                || TransactionSynchronizationManager.hasResource(Expiry.class)) throw Failure.denied();
        policies.context("maintenance", "expire");
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public List<UUID> page(UUID after) {
        begin();
        return sql.query(
                """
                select owner_id from access.upload_policies
                where (?::uuid is null or owner_id > ?) order by owner_id limit 64
                """,
                (r, i) -> r.getObject(1, UUID.class),
                after,
                after);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Expiry> lock(UUID owner) {
        begin();
        var p = policies.lock(owner);
        if (p == null) return Optional.empty();
        var now = clock.instant();
        policies.context("generation", p.generation());
        policies.context("oldest", p.oldest(now));
        policies.context("checked_at", now);
        if (p.days() > 0 && p.floor() != null && p.floor().isBefore(p.oldest(now))) {
            // Persist the moving floor so a later increase cannot recover an excluded day.
            if (sql.update(
                            """
                            update access.upload_policies set summary_floor=?
                            where owner_id=? and generation=? and version=? and summary_floor<?
                            """,
                            p.oldest(now),
                            owner,
                            p.generation(),
                            p.version(),
                            p.oldest(now))
                    != 1) throw Failure.conflict();
        }
        return Optional.of(new Expiry(p, now, links.retire(owner, now)));
    }
}
