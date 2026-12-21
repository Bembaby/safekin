package dev.safekin.trial;

import dev.safekin.local.TrialDatabase;
import dev.safekin.service.HostApplication;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import org.springframework.boot.SpringApplication;
import org.springframework.context.event.ContextClosedEvent;

/** Local-only adapter. No test identity, database or password can be selected by an API request. */
public final class FamilyTrial {
    public static void main(String[] args) throws Exception {
        String secret = System.getenv("SAFEKIN_TRIAL_SECRET");
        if (args.length != 0 || secret == null || secret.isBlank())
            throw new IllegalArgumentException("Use Test-Family.cmd");
        var db = new TrialDatabase();
        try {
            var settings = new HashMap<>(db.properties());
            settings.put("safekin.issuer", "http://localhost:18880/realms/safekin");
            settings.put("safekin.web-origin", "http://127.0.0.1:4173");
            settings.put("safekin.publisher-origin", "http://127.0.0.1:18766");
            settings.put("safekin.web-secret", secret);
            SpringApplication spring = new SpringApplication(HostApplication.class);
            spring.setDefaultProperties(settings);
            spring.setAddCommandLineProperties(false);
            var app = spring.run();
            app.addApplicationListener(event -> {
                if (event instanceof ContextClosedEvent closed && closed.getApplicationContext() == app) {
                    try {
                        db.close();
                    } catch (Exception ignored) {
                        System.err.println("Trial cluster did not close cleanly.");
                    }
                }
            });
            String run = System.getenv("SAFEKIN_LAB_CONTROL");
            if (run == null || run.isBlank()) return;
            Path signal = Path.of(run, "stop-" + ProcessHandle.current().pid());
            Thread.ofVirtual()
                    .name("family-shutdown")
                    .start(() -> {
                        try {
                            while (app.isActive() && !Files.isRegularFile(signal)) Thread.sleep(500);
                            if (app.isActive()) app.close();
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                    });
        } catch (Exception failure) {
            db.close();
            throw failure;
        }
    }

    private FamilyTrial() {}
}
