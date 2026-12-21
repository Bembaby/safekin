package dev.safekin.service.history;

import dev.safekin.service.Bytes;
import dev.safekin.service.Failure;
import dev.safekin.service.access.Decision;
import dev.safekin.service.history.Encrypted.*;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class ScopedReads {
    private static final String BOUNDS =
            """
            from history.daily_records r left join history.key_envelopes k
            on k.owner_id=r.owner_id and k.generation=r.generation and k.record_id=r.record_id and k.revision=r.revision
            and k.grant_id=:grant and k.grant_version=:version and k.device_id=:device
            where r.owner_id=:owner and r.generation=:generation and r.metric=:metric and r.kind=:kind
            and r.report_day between :first and :last
            """;
    private static final String RECORDS =
            """
            select r.record_id,r.metric,r.kind,r.report_day,r.zone,r.revision,r.operation,r.format,r.ciphertext,r.signature,
            k.wrapped_key,k.signature as wrap_signature
            """
                    + BOUNDS;
    private final NamedParameterJdbcTemplate sql;
    // Short-lived cursors and change markers are deliberately invalid after a restart.
    private final SecretKeySpec markerKey =
            new SecretKeySpec(Base64.getUrlDecoder().decode(Bytes.token()), "HmacSHA256");

    ScopedReads(NamedParameterJdbcTemplate sql) {
        this.sql = sql;
    }

    private MapSqlParameterSource query(Decision d) {
        var s = d.scopes().getFirst();
        var g = d.grant();
        return new MapSqlParameterSource()
                .addValue("owner", d.owner())
                .addValue("generation", g.generation())
                .addValue("grant", g.grantId())
                .addValue("version", g.version())
                .addValue("device", g.deviceId())
                .addValue("metric", s.metric())
                .addValue("kind", s.kind())
                .addValue("first", s.from())
                .addValue("last", s.to());
    }

    private SharedRecord item(ResultSet r, int index) throws SQLException {
        return new SharedRecord(
                r.getObject("record_id", UUID.class),
                r.getString("metric"),
                r.getString("kind"),
                r.getObject("report_day", LocalDate.class),
                r.getString("zone"),
                r.getInt("revision"),
                r.getString("operation"),
                r.getString("format"),
                r.getString("ciphertext"),
                r.getString("signature"),
                r.getString("wrapped_key"),
                r.getString("wrap_signature"));
    }

    SharedRecord record(Decision d, UUID record) {
        d.require(Decision.Use.RECORD);
        return sql
                .query(RECORDS + " and r.record_id=:record", query(d).addValue("record", record), this::item)
                .stream()
                .findFirst()
                .orElseThrow(Failure::concealed);
    }

    Page page(Decision d, String cursor, int limit) {
        d.require(Decision.Use.PAGE);
        if (limit < 1 || limit > 31) throw Failure.invalid();
        var summary = summary(d);
        var start = d.scopes().getFirst().from();
        if (cursor != null) {
            LocalDate date = null;
            // There is exactly one record per day for this scope. No cursor exposes its date.
            for (var day = start; !day.isAfter(d.scopes().getFirst().to()); day = day.plusDays(1))
                if (Bytes.equal(cursor, seal(summary.marker() + "|" + day + "|" + limit))) date = day;
            if (date == null) throw Failure.conflict();
            start = date;
        }
        var records =
                sql.query(
                        RECORDS + " and r.report_day>=:start order by r.report_day,r.record_id limit :limit",
                        query(d).addValue("start", start).addValue("limit", limit + 1),
                        this::item);
        if (records.size() <= limit) return new Page(records, null, summary.marker());
        return new Page(
                records.subList(0, limit),
                seal(summary.marker() + "|" + records.getLast().day() + "|" + limit),
                summary.marker());
    }

    Freshness summary(Decision d) {
        var rows =
                sql.query(
                        """
                        select r.record_id,r.revision,r.report_day,r.operation,k.signature is not null,greatest(r.changed_at,k.changed_at)
                        """
                                + BOUNDS
                                + " order by r.report_day,r.record_id",
                        query(d),
                        (r, i) ->
                                new Metadata(
                                        r.getObject(1, UUID.class),
                                        r.getInt(2),
                                        r.getObject(3, LocalDate.class),
                                        r.getString(4),
                                        r.getBoolean(5),
                                        r.getTimestamp(6).toInstant()));
        Instant last = null;
        LocalDate latest = null;
        var g = d.grant();
        var scope = d.scopes().getFirst();
        StringBuilder changes =
                new StringBuilder()
                        .append(d.owner())
                        .append('|')
                        .append(g.generation())
                        .append('|')
                        .append(d.recipient())
                        .append('|')
                        .append(g.grantId())
                        .append('|')
                        .append(g.deviceId())
                        .append('|')
                        .append(g.version())
                        .append('|')
                        .append(d.policy().version())
                        .append('|')
                        .append(scope.metric())
                        .append('|')
                        .append(scope.kind())
                        .append('|')
                        .append(scope.from())
                        .append('|')
                        .append(scope.to());
        for (var row : rows) {
            changes.append('|')
                    .append(row.id())
                    .append(':')
                    .append(row.revision())
                    .append(':')
                    .append(row.available());
            if (last == null || row.changed().isAfter(last)) last = row.changed();
            if ("upsert".equals(row.operation())) latest = row.day();
        }
        return new Freshness(d.checkedAt(), d.recheckBy(), latest, last, seal(changes.toString()));
    }

    private record Metadata(
            UUID id, int revision, LocalDate day, String operation, boolean available, Instant changed) {}

    private String seal(String input) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(markerKey);
            return Bytes.encode(mac.doFinal(input.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
