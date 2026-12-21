package dev.safekin.trial;

import static org.assertj.core.api.Assertions.*;

import dev.safekin.local.TrialDatabase;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;

class TrialDatabaseTest {
    @Test
    void localSuperuserAndBothRolesRequireAuthentication() throws Exception {
        try (var db = new TrialDatabase()) {
            var props = db.properties();
            String url = (String) props.get("spring.datasource.url");
            for (String user : new String[] {"postgres", "safekin_app", "safekin_migrator"}) {
                assertThatThrownBy(() -> DriverManager.getConnection(url, user, ""))
                        .isInstanceOf(SQLException.class);
            }
            try (var c =
                            DriverManager.getConnection(
                                    url, "safekin_app", (String) props.get("spring.datasource.password"));
                    var s = c.createStatement();
                    var r =
                            s.executeQuery(
                                    "select not (rolsuper or rolbypassrls or rolcreatedb or rolcreaterole) from pg_roles where rolname=current_user")) {
                assertThat(r.next() && r.getBoolean(1)).isTrue();
            }
        }
    }
}
