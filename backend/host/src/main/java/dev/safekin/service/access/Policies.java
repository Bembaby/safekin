package dev.safekin.service.access;

import dev.safekin.service.Failure;
import dev.safekin.service.access.Terms.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class Policies {
    record State(
            UUID owner,
            UUID phone,
            UUID generation,
            int version,
            String zone,
            int days,
            LocalDate floor,
            Map<String, LocalDate> metrics) {
        LocalDate today(Instant now) {
            return now.atZone(ZoneId.of(zone)).toLocalDate();
        }

        LocalDate oldest(Instant now) {
            return Terms.later(floor, today(now).minusDays(days));
        }

        Policy view(Instant now) {
            return new Policy(
                    days > 0,
                    generation,
                    phone,
                    zone,
                    version,
                    days,
                    0,
                    oldest(now),
                    today(now).minusDays(1),
                    metrics.keySet().stream().sorted().toList(),
                    90,
                    0,
                    Terms.NOTICE);
        }

        List<Scope> allowed(Instant now) {
            return metrics.entrySet().stream()
                    .map(e ->
                            new Scope(
                                    e.getKey(),
                                    "summary",
                                    Terms.later(e.getValue(), oldest(now)),
                                    today(now).minusDays(1)))
                    .toList();
        }

        Instant midnight(Instant now) {
            return today(now).plusDays(1).atStartOfDay(ZoneId.of(zone)).toInstant();
        }
    }

    private final JdbcTemplate sql;

    Policies(JdbcTemplate sql) {
        this.sql = sql;
    }

    void context(String name, Object value) {
        sql.queryForObject("select set_config(?,?,true)", String.class, "sk." + name, value.toString());
    }

    void initialize(UUID owner, UUID phone, Instant now) {
        context("owner", owner);
        sql.update(
                """
                insert into access.upload_policies(owner_id,phone_id,generation,version,zone,summary_days,sample_days,notice,changed_at)
                values(?,?,?,1,'UTC',0,0,?,?) on conflict (owner_id) do nothing
                """,
                owner,
                phone,
                UUID.randomUUID(),
                Terms.NOTICE,
                Timestamp.from(now));
        sql.update(
                """
                update access.upload_policies set phone_id=?,version=version+1,generation=?,changed_at=?
                where owner_id=? and phone_id<>? and summary_days=0
                """,
                phone,
                UUID.randomUUID(),
                Timestamp.from(now),
                owner,
                phone);
    }

    State lock(UUID owner) {
        context("owner", owner);
        var metrics = new TreeMap<String, LocalDate>();
        var state =
                sql
                        .query(
                                """
                                select phone_id,generation,version,zone,summary_days,summary_floor
                                from access.upload_policies where owner_id=? for update
                                """,
                                (r, i) ->
                                        new State(
                                                owner,
                                                r.getObject(1, UUID.class),
                                                r.getObject(2, UUID.class),
                                                r.getInt(3),
                                                r.getString(4),
                                                r.getInt(5),
                                                r.getObject(6, LocalDate.class),
                                                metrics),
                                owner)
                        .stream()
                        .findFirst()
                        .orElse(null);
        if (state != null)
            sql.query(
                    "select metric,first_day from access.policy_metrics where owner_id=? and enabled",
                    (org.springframework.jdbc.core.RowCallbackHandler)
                            r -> metrics.put(r.getString(1), r.getObject(2, LocalDate.class)),
                    owner);
        return state;
    }

    State require(UUID owner) {
        var state = lock(owner);
        if (state == null) throw Failure.concealed();
        return state;
    }

    void replace(State previous, PolicyChange request, Instant now) {
        if (!ZoneId.getAvailableZoneIds().contains(request.zone())
                || request.priorDays() > request.summaryDays()
                || new HashSet<>(request.metrics()).size() != request.metrics().size()
                || (previous.floor() != null
                        && (!request.zone().equals(previous.zone()) || request.priorDays() > 0)))
            throw Failure.invalid();
        var today = now.atZone(ZoneId.of(request.zone())).toLocalDate();
        LocalDate floor =
                previous.floor() == null
                        ? (request.priorDays() == 0
                                ? today.plusDays(1)
                                : today.minusDays(request.priorDays()))
                        : Terms.later(previous.oldest(now), today.minusDays(request.summaryDays()));
        sql.update(
                """
                update access.upload_policies set version=version+1,zone=?,summary_days=?,summary_floor=?,notice=?,changed_at=?
                where owner_id=?
                """,
                request.zone(),
                request.summaryDays(),
                floor,
                request.notice(),
                Timestamp.from(now),
                previous.owner());
        for (String metric : request.metrics()) {
            LocalDate metricFloor =
                    previous.floor() == null
                            ? floor
                            : previous.metrics().getOrDefault(metric, today.plusDays(1));
            sql.update(
                    """
                    insert into access.policy_metrics(owner_id,metric,kind,first_day,enabled) values(?,?,'summary',?,true)
                    on conflict(owner_id,metric,kind) do update set enabled=true,first_day=greatest(access.policy_metrics.first_day,excluded.first_day)
                    """,
                    previous.owner(),
                    metric,
                    Terms.later(metricFloor, floor));
        }
    }

    void stop(State p, Instant now) {
        sql.update("delete from access.policy_metrics where owner_id=?", p.owner());
        sql.update(
                """
                update access.upload_policies set generation=?,version=version+1,summary_days=0,
                    summary_floor=?,changed_at=? where owner_id=?
                """,
                UUID.randomUUID(),
                p.floor() == null ? null : Terms.later(p.floor(), p.today(now).plusDays(1)),
                Timestamp.from(now),
                p.owner());
    }
}
