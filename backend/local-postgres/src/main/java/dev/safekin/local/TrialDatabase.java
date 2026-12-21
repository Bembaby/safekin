package dev.safekin.local;

import static dev.safekin.local.LoopbackCluster.password;

import dev.safekin.roles.DatabaseRoles;
import java.io.IOException;
import java.util.Map;
import javax.sql.DataSource;
import org.postgresql.ds.PGSimpleDataSource;

/** A different local cluster and three independent, unguessable passwords on every run. */
public final class TrialDatabase implements AutoCloseable {
    private final LoopbackCluster postgres;
    private final String migrator = password();
    private final String application = password();

    public TrialDatabase() throws Exception {
        this(new LoopbackCluster());
    }

    TrialDatabase(LoopbackCluster postgres) throws Exception {
        this.postgres = postgres;
        try (var c = postgres.bootstrap().getConnection()) {
            // The hosted bootstrap runs the same definition. Both values are generated here, never
            // request input.
            DatabaseRoles.create(c, migrator, application);
        } catch (Exception ex) {
            postgres.close();
            throw ex;
        }
    }

    public DataSource labSource(boolean migration) {
        var source = new PGSimpleDataSource();
        source.setServerNames(new String[] {"127.0.0.1"});
        source.setPortNumbers(new int[] {postgres.port()});
        source.setDatabaseName("postgres");
        source.setUser(migration ? DatabaseRoles.MIGRATOR : DatabaseRoles.APPLICATION);
        source.setPassword(migration ? migrator : application);
        source.setCurrentSchema(migration ? "migrations" : "lab");
        return source;
    }

    public Map<String, Object> properties() {
        var url = "jdbc:postgresql://127.0.0.1:" + postgres.port() + "/postgres";
        return Map.of(
                "spring.datasource.url",
                url,
                "spring.datasource.username",
                DatabaseRoles.APPLICATION,
                "spring.datasource.password",
                application,
                "spring.flyway.url",
                url,
                "spring.flyway.user",
                DatabaseRoles.MIGRATOR,
                "spring.flyway.password",
                migrator);
    }

    @Override
    public void close() throws IOException {
        postgres.close();
    }
}
