package dev.safekin.service;

import dev.safekin.roles.DatabaseRoles;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;

/**
 * One-off database work for a hosted environment, selected by SAFEKIN_JOB instead of starting the web
 * service. Each job reads only its own credentials from the environment and prints fixed messages.
 */
public final class SchemaJob {
    private SchemaJob() {}

    /** Returns the process exit code. Zero means the job finished. */
    public static int run(String job, UnaryOperator<String> environment, Consumer<String> report) {
        try {
            switch (job) {
                case "bootstrap" -> bootstrap(environment);
                case "migrate" -> report.accept("Migrations applied: " + migrate(environment));
                default -> throw new Missing("SAFEKIN_JOB must be bootstrap or migrate");
            }
            report.accept("SafeKin " + job + " finished.");
            return 0;
        } catch (Missing | DatabaseRoles.Refused refused) {
            report.accept(refused.getMessage());
        } catch (SQLException failed) {
            // The driver text can name a host or a role. Report the standard state code only.
            report.accept("Database error " + failed.getSQLState() + " during SafeKin " + job + ".");
        } catch (FlywayException failed) {
            report.accept("Migration failed. The schema history was left as the database reports it.");
        }
        return 1;
    }

    private static void bootstrap(UnaryOperator<String> environment) throws SQLException {
        var login = new Properties();
        login.setProperty("user", need(environment, "SAFEKIN_DB_SUPERUSER"));
        login.setProperty("password", need(environment, "SAFEKIN_DB_SUPERUSER_PASSWORD"));
        String migrator = need(environment, "SAFEKIN_DB_MIGRATOR_PASSWORD");
        String application = need(environment, "SAFEKIN_DB_APP_PASSWORD");
        try (var connection = DriverManager.getConnection(url(environment), login)) {
            DatabaseRoles.create(connection, migrator, application);
        }
    }

    // The same settings the local service uses: a dedicated history schema that this job never creates,
    // and no clean command.
    private static int migrate(UnaryOperator<String> environment) {
        return Flyway.configure()
                .dataSource(
                        url(environment),
                        DatabaseRoles.MIGRATOR,
                        need(environment, "SAFEKIN_DB_MIGRATOR_PASSWORD"))
                .defaultSchema(DatabaseRoles.HISTORY_SCHEMA)
                .createSchemas(false)
                .cleanDisabled(true)
                .load()
                .migrate()
                .migrationsExecuted;
    }

    private static String url(UnaryOperator<String> environment) {
        String url = need(environment, "SAFEKIN_DB_URL");
        // Credentials travel in their own variables so a URL in a log line stays harmless.
        if (!url.startsWith("jdbc:postgresql://") || url.contains("password=") || url.contains("@"))
            throw new Missing("SAFEKIN_DB_URL must be a jdbc:postgresql URL without credentials");
        return url;
    }

    private static String need(UnaryOperator<String> environment, String name) {
        String value = environment.apply(name);
        if (value == null || value.isBlank()) throw new Missing("Missing required variable " + name);
        return value;
    }

    private static final class Missing extends RuntimeException {
        Missing(String message) {
            super(message, null, false, false);
        }
    }
}
