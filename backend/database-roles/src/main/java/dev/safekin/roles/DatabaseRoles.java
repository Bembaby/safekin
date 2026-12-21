package dev.safekin.roles;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.regex.Pattern;
import org.postgresql.PGConnection;

/**
 * The single definition of the two database logins. The disposable local cluster and the one-time hosted
 * bootstrap both call it, so their roles cannot drift. A superuser runs it once per database. Running it
 * again restores the attributes and replaces both passwords.
 */
public final class DatabaseRoles {
    /** Owns every object and the migration history. Never used by the running service. */
    public static final String MIGRATOR = "safekin_migrator";

    /** Runtime login. Row level security applies to it and it cannot change the schema. */
    public static final String APPLICATION = "safekin_app";

    public static final String HISTORY_SCHEMA = "migrations";
    private static final String ATTRIBUTES =
            "login nosuperuser nocreatedb nocreaterole nobypassrls noreplication";
    private static final Pattern PASSWORD = Pattern.compile("[A-Za-z0-9_-]{32,128}");

    private DatabaseRoles() {}

    /** Thrown with a fixed message. A password or connection detail never appears in it. */
    public static final class Refused extends RuntimeException {
        private Refused(String message) {
            super(message, null, false, false);
        }
    }

    public static boolean acceptable(String password) {
        return password != null && PASSWORD.matcher(password).matches();
    }

    public static void create(Connection superuser, String migrator, String application) throws SQLException {
        if (!acceptable(migrator) || !acceptable(application))
            throw new Refused(
                    "Each database password needs 32 to 128 letters, digits, hyphens or underscores");
        if (migrator.equals(application))
            throw new Refused("The two database logins need different passwords");
        // The migrations and the row level security tests run on PostgreSQL 18. An older managed
        // server is refused here instead of being found out by a later statement.
        if (superuser.getMetaData().getDatabaseMajorVersion() < 18)
            throw new Refused("Role setup needs PostgreSQL 18 or newer");
        boolean automatic = superuser.getAutoCommit();
        superuser.setAutoCommit(false);
        try (Statement sql = superuser.createStatement()) {
            if (!flag(sql, "select rolsuper from pg_roles where rolname = current_user"))
                throw new Refused("Role setup needs the database superuser");
            // Identifiers are quoted by the server. Passwords never enter a statement as clear text.
            String database = text(sql, "select quote_ident(current_database())");
            for (String role : List.of(MIGRATOR, APPLICATION)) {
                if (!flag(sql, "select exists (select 1 from pg_roles where rolname = '" + role + "')"))
                    sql.execute("create role " + role + " " + ATTRIBUTES);
                sql.execute("alter role " + role + " " + ATTRIBUTES);
                sql.execute("alter role " + role + " reset all");
            }
            if (flag(
                    sql,
                    "select exists (select 1 from pg_auth_members m join pg_roles r on r.oid in (m.member,"
                            + " m.roleid) where r.rolname in ('"
                            + MIGRATOR
                            + "','"
                            + APPLICATION
                            + "'))"))
                throw new Refused("Remove role memberships of the SafeKin logins before setup");
            var driver = superuser.unwrap(PGConnection.class);
            driver.alterUserPassword(MIGRATOR, migrator.toCharArray(), "scram-sha-256");
            driver.alterUserPassword(APPLICATION, application.toCharArray(), "scram-sha-256");
            sql.execute("revoke all on database " + database + " from public");
            sql.execute("revoke all on schema public from public");
            sql.execute("grant connect, create on database " + database + " to " + MIGRATOR);
            sql.execute("grant connect on database " + database + " to " + APPLICATION);
            sql.execute("create schema if not exists " + HISTORY_SCHEMA + " authorization " + MIGRATOR);
            if (!flag(
                    sql,
                    "select pg_get_userbyid(nspowner) = '"
                            + MIGRATOR
                            + "' from pg_namespace where nspname = '"
                            + HISTORY_SCHEMA
                            + "'")) throw new Refused("The migration history has an unexpected owner");
            superuser.commit();
        } catch (SQLException | RuntimeException failed) {
            superuser.rollback();
            throw failed;
        } finally {
            superuser.setAutoCommit(automatic);
        }
    }

    private static boolean flag(Statement sql, String query) throws SQLException {
        try (var rows = sql.executeQuery(query)) {
            return rows.next() && rows.getBoolean(1);
        }
    }

    private static String text(Statement sql, String query) throws SQLException {
        try (var rows = sql.executeQuery(query)) {
            rows.next();
            return rows.getString(1);
        }
    }
}
