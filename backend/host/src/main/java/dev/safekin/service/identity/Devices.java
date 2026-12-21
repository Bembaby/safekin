package dev.safekin.service.identity;

import dev.safekin.service.Failure;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class Devices {
    private final JdbcTemplate sql;

    Devices(JdbcTemplate sql) {
        this.sql = sql;
    }

    void context(String key, Object value) {
        sql.queryForObject("select set_config(?,?,true)", String.class, "sk." + key, value.toString());
    }

    Identity.Phone activePhone(UUID owner) {
        return sql
                .query(
                        """
                        select id,proof_key,signing_key,registered_at from identity.phone_registrations
                        where owner_id=? and disabled_at is null
                        """,
                        (r, i) ->
                                new Identity.Phone(
                                        r.getObject(1, UUID.class),
                                        DeviceKey.restore(r.getString(2)),
                                        DeviceKey.restore(r.getString(3)),
                                        r.getTimestamp(4).toInstant()),
                        owner)
                .stream()
                .findFirst()
                .orElse(null);
    }

    Identity.Browser activeBrowser(UUID owner, UUID device) {
        return sql
                .query(
                        """
                        select id,proof_key,wrapping_key,registered_at from identity.browser_devices
                        where owner_id=? and id=? and disabled_at is null
                        """,
                        (r, i) ->
                                new Identity.Browser(
                                        r.getObject(1, UUID.class),
                                        DeviceKey.restore(r.getString(2)),
                                        DeviceKey.restore(r.getString(3)),
                                        r.getTimestamp(4).toInstant()),
                        owner,
                        device)
                .stream()
                .findFirst()
                .orElse(null);
    }

    List<Identity.Device> list(UUID id) {
        return sql.query(
                """
                select id,'phone',registered_at from identity.phone_registrations where owner_id=? and disabled_at is null
                union all
                select id,'browser',registered_at from identity.browser_devices where owner_id=? and disabled_at is null
                order by registered_at limit 32
                """,
                (r, i) ->
                        new Identity.Device(
                                r.getObject(1, UUID.class), r.getString(2), r.getTimestamp(3).toInstant()),
                id,
                id);
    }

    void register(UUID owner, UUID id, DeviceKey proof, DeviceKey signing, Instant now) {
        if (activePhone(owner) != null || activeBrowser(owner, id) != null) throw Failure.conflict();
        sql.update(
                """
                insert into identity.phone_registrations(owner_id,id,proof_key,signing_key,registered_at) values(?,?,?,?,?)
                """,
                owner,
                id,
                proof.storage(),
                signing.storage(),
                Timestamp.from(now));
    }

    boolean bind(UUID owner, UUID id, DeviceKey proof, DeviceKey wrapping, Instant now) {
        var existing = activeBrowser(owner, id);
        if (existing != null) {
            if (!proof.equals(existing.proofKey()) || !wrapping.equals(existing.wrappingKey()))
                throw Failure.conflict();
            return false;
        }
        var active = list(owner);
        if (active.size() >= 31 || active.stream().anyMatch(d -> d.deviceId().equals(id)))
            throw Failure.conflict();
        sql.update(
                """
                insert into identity.browser_devices(owner_id,id,proof_key,wrapping_key,registered_at) values(?,?,?,?,?)
                """,
                owner,
                id,
                proof.storage(),
                wrapping.storage(),
                Timestamp.from(now));
        return true;
    }

    void disable(UUID owner, UUID device, Instant instant) {
        Timestamp now = Timestamp.from(instant);
        int changed =
                sql.update(
                        "update identity.browser_devices set disabled_at=? where id=? and owner_id=? and disabled_at is null",
                        now,
                        device,
                        owner);
        changed +=
                sql.update(
                        "update identity.phone_registrations set disabled_at=? where id=? and owner_id=? and disabled_at is null",
                        now,
                        device,
                        owner);
        if (changed > 0)
            sql.update("update identity.accounts set sessions_closed_at=? where id=?", now, owner);
    }

    void close(UUID owner, Instant instant) {
        Timestamp now = Timestamp.from(instant);
        sql.update(
                "update identity.browser_devices set disabled_at=? where owner_id=? and disabled_at is null",
                now,
                owner);
        sql.update(
                "update identity.phone_registrations set disabled_at=? where owner_id=? and disabled_at is null",
                now,
                owner);
        sql.update(
                "update identity.accounts set disabled_at=?, sessions_closed_at=? where id=?",
                now,
                now,
                owner);
    }
}
