package dev.safekin.service.sync;

import dev.safekin.service.Bytes;
import dev.safekin.service.Failure;
import dev.safekin.service.access.Decision;
import dev.safekin.service.access.Expiry;
import dev.safekin.service.access.PoliciesAccess;
import dev.safekin.service.sync.Delivery.Receipt;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Repository
class Receipts {
    private final JdbcTemplate sql;
    private final JsonMapper mapper;
    private final Clock clock;

    Receipts(JdbcTemplate sql, JsonMapper mapper, Clock clock) {
        this.sql = sql;
        this.mapper = mapper;
        this.clock = clock;
    }

    Receipt previous(Decision d, UUID id, String digest) {
        var now = Timestamp.from(clock.instant());
        sql.update("delete from sync.delivery_receipts where owner_id=? and expires_at<=?", d.owner(), now);
        return sql
                .query(
                        """
                        select digest,result from sync.delivery_receipts where owner_id=? and generation=? and delivery_id=? and expires_at>?
                        """,
                        (r, i) -> {
                            if (!Bytes.equal(digest, r.getString(1))) throw Failure.conflict();
                            return mapper.readValue(r.getString(2), Receipt.class);
                        },
                        d.owner(),
                        d.policy().generation(),
                        id,
                        now)
                .stream()
                .findFirst()
                .orElse(null);
    }

    void save(Decision d, String digest, Receipt response) {
        sql.update(
                """
                insert into sync.delivery_receipts(owner_id,generation,delivery_id,digest,result,expires_at)
                values(?,?,?,?,?::jsonb,?)
                """,
                d.owner(),
                d.policy().generation(),
                response.deliveryId(),
                digest,
                mapper.writeValueAsString(response),
                Timestamp.from(response.committedAt().plus(7, ChronoUnit.DAYS)));
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void expire(Expiry expiry) {
        sql.update(
                """
                delete from sync.delivery_receipts where owner_id=? and generation=? and expires_at<=?
                """,
                expiry.owner(),
                expiry.generation(),
                Timestamp.from(expiry.checkedAt()));
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void stopped(PoliciesAccess.PublishingStopped stop) {
        sql.update(
                "delete from sync.delivery_receipts where owner_id=? and generation=?",
                stop.owner(),
                stop.generation());
    }
}
