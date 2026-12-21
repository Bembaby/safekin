package dev.safekin.service.history;

import dev.safekin.service.Failure;
import dev.safekin.service.access.Decision;
import dev.safekin.service.access.Expiry;
import dev.safekin.service.history.Encrypted.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class RecordStore {
    private final JdbcTemplate sql;

    RecordStore(JdbcTemplate sql) {
        this.sql = sql;
    }

    Result save(Decision d, Entry e, Instant now) {
        d.require(Decision.Use.PUBLISH);
        d.requireDay(e.metric(), e.kind(), e.day());
        var generation = d.policy().generation();
        var previous =
                sql
                        .query(
                                """
                                select record_id,revision,signature from history.daily_records
                                where owner_id=? and generation=? and metric=? and kind=? and report_day=? for update
                                """,
                                (r, i) -> new Prior(r.getObject(1, UUID.class), r.getInt(2), r.getString(3)),
                                d.owner(),
                                generation,
                                e.metric(),
                                e.kind(),
                                e.day())
                        .stream()
                        .findFirst()
                        .orElse(null);
        if (previous != null) {
            if (!previous.id().equals(e.recordId())) throw Failure.conflict();
            if (previous.revision() > e.revision()) return Result.stale;
            if (previous.revision() == e.revision()) {
                if (!previous.signature().equals(e.signature())) throw Failure.conflict();
                return Result.duplicate;
            }
            // Both the old ciphertext and its envelopes disappear in this transaction.
            sql.update(
                    "delete from history.daily_records where owner_id=? and generation=? and record_id=?",
                    d.owner(),
                    generation,
                    e.recordId());
        }
        sql.update(
                """
                insert into history.daily_records(owner_id,generation,record_id,revision,metric,kind,report_day,zone,operation,
                format,ciphertext,signature,changed_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                d.owner(),
                generation,
                e.recordId(),
                e.revision(),
                e.metric(),
                e.kind(),
                e.day(),
                e.zone(),
                e.operation(),
                e.format(),
                e.ciphertext(),
                e.signature(),
                Timestamp.from(now));
        return Result.applied;
    }

    record Prior(UUID id, int revision, String signature) {}

    String eligible(Decision d, Envelope e) {
        d.require(Decision.Use.WRAP);
        return sql
                .query(
                        """
                        select metric,kind,report_day,signature from history.daily_records
                        where owner_id=? and generation=? and record_id=? and revision=? and operation='upsert'
                        """,
                        (r, i) -> {
                            d.requireDay(r.getString(1), r.getString(2), r.getObject(3, LocalDate.class));
                            return r.getString(4);
                        },
                        d.owner(),
                        d.policy().generation(),
                        e.recordId(),
                        e.revision())
                .stream()
                .findFirst()
                .orElseThrow(Failure::conflict);
    }

    Result deliver(Decision d, Envelope e, Instant now) {
        d.require(Decision.Use.WRAP);
        var g = d.grant();
        String previous =
                sql
                        .query(
                                """
                                select signature from history.key_envelopes where owner_id=? and generation=? and record_id=?
                                and revision=? and grant_id=? and grant_version=? and device_id=?
                                """,
                                (r, i) -> r.getString(1),
                                d.owner(),
                                g.generation(),
                                e.recordId(),
                                e.revision(),
                                g.grantId(),
                                g.version(),
                                g.deviceId())
                        .stream()
                        .findFirst()
                        .orElse(null);
        if (previous != null) {
            if (!previous.equals(e.signature())) throw Failure.conflict();
            return Result.duplicate;
        }
        sql.update(
                """
                insert into history.key_envelopes(owner_id,generation,record_id,revision,grant_id,grant_version,device_id,
                wrapped_key,signature,changed_at) values(?,?,?,?,?,?,?,?,?,?)
                """,
                d.owner(),
                g.generation(),
                e.recordId(),
                e.revision(),
                g.grantId(),
                g.version(),
                g.deviceId(),
                e.wrappedKey(),
                e.signature(),
                Timestamp.from(now));
        return Result.applied;
    }

    int expire(Expiry expiry) {
        return sql.update(
                """
                delete from history.daily_records where owner_id=? and generation=? and report_day<?
                """,
                expiry.owner(),
                expiry.generation(),
                expiry.oldest());
    }

    void trim(Decision d) {
        d.require(Decision.Use.TRIM);
        for (var s : d.scopes())
            sql.update(
                    """
                    delete from history.daily_records where owner_id=? and generation=? and metric=? and kind=? and report_day<?
                    """,
                    d.owner(),
                    d.policy().generation(),
                    s.metric(),
                    s.kind(),
                    s.from());
    }

    void revoke(Decision d) {
        d.require(Decision.Use.REVOKE);
        sql.update(
                "delete from history.key_envelopes where owner_id=? and grant_id=?", d.owner(), d.grantId());
    }

    void erase(Decision d) {
        d.require(Decision.Use.ERASE);
        sql.update("delete from history.daily_records where owner_id=?", d.owner());
    }
}
