package dev.safekin.service.access;

import dev.safekin.service.Bytes;
import dev.safekin.service.Failure;
import dev.safekin.service.access.Terms.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
class Agreements {
    record Offer(
            UUID id,
            UUID owner,
            List<Scope> scopes,
            Instant expiry,
            Instant grantExpiry,
            int policyVersion) {}

    record Link(
            UUID id,
            UUID owner,
            UUID recipient,
            int version,
            String state,
            Instant expiry,
            Instant pendingUntil,
            UUID browser,
            boolean approved) {
        boolean live(Instant now) {
            return now.isBefore(expiry)
                    && (("pending".equals(state) && now.isBefore(pendingUntil) && !approved)
                            || ("active".equals(state) && approved));
        }
    }

    private final JdbcTemplate sql;
    private final JsonMapper mapper;

    Agreements(JdbcTemplate sql, JsonMapper mapper) {
        this.sql = sql;
        this.mapper = mapper;
    }

    Invitation invite(UUID owner, InviteRequest offer, Instant now) {
        if (invitations(owner, now).size() >= 32) throw Failure.limited();
        var id = UUID.randomUUID();
        var code = Bytes.token();
        var expires = now.plusSeconds(900);
        sql.update(
                """
                insert into access.invitations(id,owner_id,digest,proposed_scopes,expires_at,grant_expires_at,policy_version,notice,state)
                values (?,?,?,?::jsonb,?,?,?,?,'open')
                """,
                id,
                owner,
                Bytes.digest(code),
                mapper.writeValueAsString(offer.scopes()),
                Timestamp.from(expires),
                Timestamp.from(offer.expiresAt()),
                offer.policyVersion(),
                offer.notice());
        return new Invitation(id, "open", expires, code);
    }

    List<Invitation> invitations(UUID owner, Instant now) {
        return sql.query(
                """
                select id,state,expires_at from access.invitations where owner_id=? and expires_at>?
                order by expires_at desc limit 32
                """,
                (r, i) ->
                        new Invitation(
                                r.getObject(1, UUID.class),
                                r.getString(2),
                                r.getTimestamp(3).toInstant(),
                                null),
                owner,
                Timestamp.from(now));
    }

    void cancel(UUID owner, UUID id) {
        sql.update(
                """
                update access.invitations set state='cancelled',digest=null where owner_id=? and id=? and state='open'
                """,
                owner,
                id);
    }

    void cancelAll(UUID owner) {
        sql.update("delete from access.invitations where owner_id=?", owner);
    }

    Offer resolve(String digest, Instant now) {
        return sql
                .query(
                        """
                        select id,owner_id,proposed_scopes,expires_at,grant_expires_at,policy_version
                        from access.invitations where digest=? and state='open' and expires_at>?
                        """,
                        (r, i) ->
                                new Offer(
                                        r.getObject(1, UUID.class),
                                        r.getObject(2, UUID.class),
                                        List.of(mapper.readValue(r.getString(3), Scope[].class)),
                                        r.getTimestamp(4).toInstant(),
                                        r.getTimestamp(5).toInstant(),
                                        r.getInt(6)),
                        digest,
                        Timestamp.from(now))
                .stream()
                .findFirst()
                .orElseThrow(Failure::concealed);
    }

    UUID consume(Offer offer, UUID recipient, UUID device, Instant now) {
        int count =
                sql.update(
                        """
                        update access.invitations set state='redeemed',digest=null
                        where id=? and owner_id=? and state='open' and expires_at>?
                        """,
                        offer.id,
                        offer.owner,
                        Timestamp.from(now));
        if (count != 1) throw Failure.concealed();
        UUID id = UUID.randomUUID();
        sql.update(
                """
                insert into access.access_grants(id,owner_id,recipient_id,version,state,expires_at,pending_until,notice,changed_at)
                values (?,?,?,1,'pending',?,?,?,?)
                """,
                id,
                offer.owner,
                recipient,
                Timestamp.from(offer.grantExpiry),
                Timestamp.from(offer.expiry),
                Terms.NOTICE,
                Timestamp.from(now));
        sql.update(
                """
                insert into access.grant_devices(owner_id,grant_id,grant_version,recipient_id,device_id)
                values(?,?,1,?,?)
                """,
                offer.owner,
                id,
                recipient,
                device);
        insertScopes(offer.owner, id, 1, offer.scopes);
        return id;
    }

    private void insertScopes(UUID owner, UUID id, int version, List<Scope> scopes) {
        for (Scope scope : scopes)
            sql.update(
                    """
                    insert into access.grant_scopes(owner_id,grant_id,grant_version,metric,kind,first_day,last_day)
                    values (?,?,?,?,?,?,?)
                    """,
                    owner,
                    id,
                    version,
                    scope.metric(),
                    scope.kind(),
                    scope.from(),
                    scope.to());
    }

    List<Scope> scopes(Link grant) {
        return sql.query(
                """
                select metric,kind,first_day,last_day from access.grant_scopes
                where owner_id=? and grant_id=? and grant_version=? order by metric
                """,
                (r, i) ->
                        new Scope(
                                r.getString(1),
                                r.getString(2),
                                r.getObject(3, LocalDate.class),
                                r.getObject(4, LocalDate.class)),
                grant.owner,
                grant.id,
                grant.version);
    }

    List<UUID> outgoing(UUID owner) {
        return sql.query(
                """
                select id from access.access_grants where owner_id=? and state<>'revoked' order by id limit 32
                """,
                (r, i) -> r.getObject(1, UUID.class),
                owner);
    }

    List<UUID> incoming(UUID recipient, UUID device) {
        return sql.query(
                """
                select g.id from access.access_grants g join access.grant_devices d on g.id=d.grant_id
                where g.recipient_id=? and g.state<>'revoked' and (?::uuid is null or d.device_id=?)
                order by g.owner_id limit 32
                """,
                (r, i) -> r.getObject(1, UUID.class),
                recipient,
                device,
                device);
    }

    Link find(UUID grant) {
        return sql
                .query(
                        """
                        select g.id,g.owner_id,g.recipient_id,g.version,g.state,g.expires_at,g.pending_until,d.device_id,d.approved_at
                        from access.access_grants g join access.grant_devices d on d.grant_id=g.id and d.grant_version=g.version
                        where g.id=? and g.state<>'revoked'
                        """,
                        (r, i) ->
                                new Link(
                                        r.getObject(1, UUID.class),
                                        r.getObject(2, UUID.class),
                                        r.getObject(3, UUID.class),
                                        r.getInt(4),
                                        r.getString(5),
                                        r.getTimestamp(6).toInstant(),
                                        r.getTimestamp(7).toInstant(),
                                        r.getObject(8, UUID.class),
                                        r.getTimestamp(9) != null),
                        grant)
                .stream()
                .findFirst()
                .orElse(null);
    }

    void approve(Link link, Instant now) {
        if (sql.update(
                        """
                        update access.access_grants set state='active',version=version+1,changed_at=?
                        where owner_id=? and id=? and state='pending' and version=? and pending_until>? and expires_at>?
                        """,
                        Timestamp.from(now),
                        link.owner,
                        link.id,
                        link.version,
                        Timestamp.from(now),
                        Timestamp.from(now))
                != 1) throw Failure.conflict();
        if (sql.update(
                        """
                        update access.grant_devices set approved_at=? where owner_id=? and grant_id=? and grant_version=? and device_id=?
                        """,
                        Timestamp.from(now),
                        link.owner,
                        link.id,
                        link.version + 1,
                        link.browser)
                != 1) throw Failure.conflict();
    }

    void narrow(Link link, Narrow change, Instant now) {
        sql.update("delete from access.grant_scopes where owner_id=? and grant_id=?", link.owner, link.id);
        if (sql.update(
                        """
                        update access.access_grants set version=version+1,expires_at=?,changed_at=?
                        where owner_id=? and id=? and state='active' and version=?
                        """,
                        Timestamp.from(change.expiresAt()),
                        Timestamp.from(now),
                        link.owner,
                        link.id,
                        link.version)
                != 1) throw Failure.conflict();
        insertScopes(link.owner, link.id, link.version + 1, change.scopes());
    }

    void invalidate(UUID owner, UUID grant, Instant now) {
        sql.update(
                "update access.access_grants set state='revoked',changed_at=? where owner_id=? and id=? and state<>'revoked'",
                Timestamp.from(now),
                owner,
                grant);
    }

    void unbind(UUID owner, UUID grant) {
        sql.update("delete from access.grant_devices where owner_id=? and grant_id=?", owner, grant);
        sql.update("delete from access.grant_scopes where owner_id=? and grant_id=?", owner, grant);
    }

    int retire(UUID owner, Instant now) {
        int retired =
                sql.update(
                        """
                        delete from access.access_grants where owner_id=? and (state='revoked' or expires_at<=?
                            or (state='pending' and pending_until<=?))
                        """,
                        owner,
                        Timestamp.from(now),
                        Timestamp.from(now));
        return retired
                + sql.update(
                        "delete from access.invitations where owner_id=? and expires_at<=?",
                        owner,
                        Timestamp.from(now));
    }
}
