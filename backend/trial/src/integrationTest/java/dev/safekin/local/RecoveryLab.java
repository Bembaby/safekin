package dev.safekin.local;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.postgresql.PGConnection;

/** Test-only recovery of a synthetic, in-memory logical copy. No external target or input path. */
public final class RecoveryLab implements AutoCloseable {
    private static final List<String> TABLES =
            List.of(
                    "identity.accounts",
                    "identity.phone_registrations",
                    "identity.browser_devices",
                    "access.upload_policies",
                    "access.policy_metrics",
                    "access.invitations",
                    "access.access_grants",
                    "access.grant_scopes",
                    "access.grant_devices",
                    "history.daily_records",
                    "history.key_envelopes",
                    "sync.delivery_receipts",
                    "audit.audit_events");
    private final LoopbackCluster server;
    private final TrialDatabase database;
    private final boolean destination;
    private boolean ready;
    private boolean restored;

    public RecoveryLab(boolean destination) throws Exception {
        this.destination = destination;
        server = new LoopbackCluster();
        database = new TrialDatabase(server);
        if (destination) {
            try (var c = server.bootstrap().getConnection();
                    var s = c.createStatement()) {
                s.execute("REVOKE CONNECT ON DATABASE postgres FROM safekin_app");
                Flyway.configure()
                        .dataSource(database.labSource(true))
                        .defaultSchema("migrations")
                        .createSchemas(false)
                        .cleanDisabled(true)
                        .load()
                        .migrate();
                verifyTables(c);
            } catch (Exception failed) {
                database.close();
                throw failed;
            }
        }
    }

    public TrialDatabase database() {
        if (destination && !ready) throw new IllegalStateException("Recovery is still in quarantine.");
        return database;
    }

    public boolean isolated() throws SQLException {
        try (var c = database.labSource(false).getConnection()) {
            return false;
        } catch (SQLException e) {
            if (!"42501".equals(e.getSQLState())) throw e;
            return true;
        }
    }

    private static void verifyTables(Connection c) throws Exception {
        try (var s = c.createStatement();
                var rows =
                        s.executeQuery(
                                """
                                select schemaname || '.' || tablename from pg_tables
                                where schemaname not in ('information_schema','pg_catalog','migrations')
                                  and schemaname not like 'pg_temp_%'
                                """)) {
            var names = new HashSet<String>();
            while (rows.next()) names.add(rows.getString(1));
            if (!names.equals(Set.copyOf(TABLES)))
                throw new IllegalStateException("Review the recovery table list.");
        }
    }

    public static final class Snapshot implements AutoCloseable {
        private final Map<String, byte[]> bytes = new LinkedHashMap<>();
        private final Map<String, Long> rows = new LinkedHashMap<>();

        private Snapshot() {}

        public boolean contains(String text) {
            return bytes.values().stream()
                    .anyMatch(data -> new String(data, StandardCharsets.ISO_8859_1).contains(text));
        }

        @Override
        public void close() {
            bytes.values().forEach(b -> Arrays.fill(b, (byte) 0));
            bytes.clear();
            rows.clear();
        }
    }

    public Snapshot snapshot() throws Exception {
        if (destination) throw new IllegalStateException();
        var snapshot = new Snapshot();
        try (var c = server.bootstrap().getConnection()) {
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            c.setReadOnly(true);
            c.setAutoCommit(false);
            verifyTables(c);
            var copy = c.unwrap(PGConnection.class).getCopyAPI();
            for (String table : TABLES) {
                var output = new ByteArrayOutputStream();
                long rows = copy.copyOut("COPY " + table + " TO STDOUT (FORMAT binary)", output);
                snapshot.rows.put(table, rows);
                snapshot.bytes.put(table, output.toByteArray());
            }
            c.commit();
            return snapshot;
        } catch (Exception error) {
            snapshot.close();
            throw error;
        }
    }

    public void restore(Snapshot snapshot) throws Exception {
        if (!destination
                || ready
                || restored
                || !isolated()
                || !snapshot.bytes.keySet().equals(Set.copyOf(TABLES)))
            throw new IllegalStateException("The copy must be complete and the destination isolated.");
        try (var c = server.bootstrap().getConnection()) {
            c.setAutoCommit(false);
            var copy = c.unwrap(PGConnection.class).getCopyAPI();
            for (String table : TABLES) {
                var input = new ByteArrayInputStream(snapshot.bytes.get(table));
                long rows = copy.copyIn("COPY " + table + " FROM STDIN (FORMAT binary)", input);
                if (rows != snapshot.rows.get(table)) throw new IllegalStateException("Row count mismatch.");
            }
            c.commit();
            restored = true;
        }
    }

    public record State(Map<UUID, String> mappings, Set<UUID> disabled) {
        public State {
            mappings = Map.copyOf(mappings);
            disabled = Set.copyOf(disabled);
        }

        @Override
        public String toString() {
            return "Test identity state withheld";
        }
    }

    private static State accounts(Connection c) throws Exception {
        var mappings = new HashMap<UUID, String>();
        var disabled = new HashSet<UUID>();
        try (var s = c.createStatement();
                var rows =
                        s.executeQuery(
                                "select id,principal_hash,disabled_at is not null from identity.accounts")) {
            while (rows.next()) {
                var id = rows.getObject(1, UUID.class);
                mappings.put(id, rows.getString(2));
                if (rows.getBoolean(3)) disabled.add(id);
            }
        }
        return new State(mappings, disabled);
    }

    // The authoritative record in this exercise comes from the still-current, separate source.
    public State currentState() throws Exception {
        if (destination) throw new IllegalStateException();
        try (var c = server.bootstrap().getConnection()) {
            return accounts(c);
        }
    }

    public boolean containsOldAccess() throws Exception {
        try (var c = server.bootstrap().getConnection();
                var s = c.createStatement();
                var rows =
                        s.executeQuery(
                                """
                                select exists(select from access.access_grants where state='active')
                                   and exists(select from history.key_envelopes)
                                   and exists(select from history.daily_records)
                                   and exists(select from access.invitations where state='open')
                                   and exists(select from sync.delivery_receipts)
                                """)) {
            return rows.next() && rows.getBoolean(1);
        }
    }

    public void reconcile(State current, boolean interrupt) throws Exception {
        if (!destination || ready || !restored || !isolated() || current == null) {
            throw new IllegalStateException("A separate current identity record is required.");
        }
        try (var c = server.bootstrap().getConnection();
                var s = c.createStatement()) {
            c.setAutoCommit(false);
            try {
                var saved = accounts(c);
                if (!current.mappings.equals(saved.mappings)
                        || !current.disabled.containsAll(saved.disabled)
                        || !current.mappings.keySet().containsAll(current.disabled)) {
                    throw new IllegalStateException("Identity state does not reconcile.");
                }
                // Retire every old relationship, even those that still appear active in the copy.
                s.execute(
                        """
                        truncate table history.key_envelopes,history.daily_records,sync.delivery_receipts,
                           access.grant_devices,access.grant_scopes,access.access_grants,access.invitations,
                           access.policy_metrics,access.upload_policies restrict
                        """);
                s.execute(
                        "update identity.phone_registrations set disabled_at=now() where disabled_at is null");
                s.execute("update identity.browser_devices set disabled_at=now() where disabled_at is null");
                s.execute("update identity.accounts set sessions_closed_at=now()");
                try (var retire =
                        c.prepareStatement("update identity.accounts set disabled_at=now() where id=?")) {
                    for (var id : current.disabled) {
                        retire.setObject(1, id);
                        if (retire.executeUpdate() != 1) throw new IllegalStateException();
                    }
                }
                if (interrupt) throw new IOException("Simulated interrupted recovery");
                for (String table : TABLES) {
                    if (table.startsWith("access.")
                            || table.startsWith("history.")
                            || table.startsWith("sync.")) {
                        try (var rows = s.executeQuery("select exists(select from " + table + ")")) {
                            if (!rows.next() || rows.getBoolean(1)) throw new IllegalStateException();
                        }
                    }
                }
                try (var counts =
                        s.executeQuery(
                                """
                                select not exists(select from identity.phone_registrations where disabled_at is null)
                                   and not exists(select from identity.browser_devices where disabled_at is null)
                                   and not exists(select from identity.accounts where sessions_closed_at is null)
                                """)) {
                    if (!counts.next() || !counts.getBoolean(1) || !accounts(c).equals(current)) {
                        throw new IllegalStateException("Unexpected retained authority.");
                    }
                }
                s.execute("GRANT CONNECT ON DATABASE postgres TO safekin_app");
                c.commit();
                ready = true;
            } catch (Exception error) {
                c.rollback();
                throw error;
            }
        }
    }

    @Override
    public void close() throws IOException {
        database.close();
    }
}
