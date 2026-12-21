package dev.safekin.lab;

import dev.safekin.local.TrialDatabase;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.flyway.autoconfigure.FlywayDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;

/** Disposable synthetic exercise. There are no production controllers in this build. */
@SpringBootApplication
public class LocalApplication {
    public static void main(String[] args) {
        var app = SpringApplication.run(LocalApplication.class, args);
        String control = System.getenv("SAFEKIN_LAB_CONTROL");
        if (control == null || control.isBlank()) return;
        // A local stop file lets Spring close the PostgreSQL child even on Windows.
        // No remote actuator endpoint and no forced termination of the JVM.
        Path signal = Path.of(control, "stop-" + ProcessHandle.current().pid());
        Thread.ofVirtual()
                .name("lab-shutdown")
                .start(() -> {
                    try {
                        while (app.isActive() && !Files.isRegularFile(signal)) {
                            Thread.sleep(500);
                        }
                        if (app.isActive()) app.close();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                });
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean(destroyMethod = "close")
    TrialDatabase database(Environment env) throws Exception {
        if (!"127.0.0.1".equals(env.getRequiredProperty("server.address"))) {
            throw new IllegalStateException("The local exercise requires a loopback address");
        }
        return new TrialDatabase();
    }

    @Bean
    @Primary
    DataSource dataSource(TrialDatabase db) {
        return db.labSource(false);
    }

    @Bean(defaultCandidate = false)
    @FlywayDataSource
    DataSource migrationSource(TrialDatabase db) {
        return db.labSource(true);
    }
}
