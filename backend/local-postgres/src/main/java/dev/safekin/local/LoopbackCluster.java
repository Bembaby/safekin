package dev.safekin.local;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.Base64;
import javax.sql.DataSource;

/** Owns one new disposable cluster. Never accepts a URL or an existing data directory. */
final class LoopbackCluster implements AutoCloseable {
    private final EmbeddedPostgres postgres;
    private final String admin = password();

    LoopbackCluster() throws Exception {
        var file = Files.createTempFile("sk-bootstrap-", ".tmp");
        try {
            Files.writeString(file, admin + "\n");
            postgres =
                    EmbeddedPostgres.builder()
                            .setServerConfig("listen_addresses", "127.0.0.1")
                            .setServerConfig("log_min_error_statement", "panic")
                            .setServerConfig("log_min_messages", "panic")
                            .setServerConfig("password_encryption", "scram-sha-256")
                            .setLocaleConfig("pwfile", file.toString())
                            .setConnectConfig("password", admin)
                            .setDataDirectoryCustomizer(dir -> {
                                try {
                                    Files.writeString(
                                            dir.toPath().resolve("pg_hba.conf"),
                                            "host all all 127.0.0.1/32 scram-sha-256\n");
                                } catch (IOException ex) {
                                    throw new UncheckedIOException(ex);
                                }
                            })
                            .start();
        } finally {
            Files.deleteIfExists(file);
        }
    }

    DataSource bootstrap() {
        return postgres.getPostgresDatabase();
    }

    int port() {
        return postgres.getPort();
    }

    String superuserPassword() {
        return admin;
    }

    static String password() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    @Override
    public void close() throws IOException {
        postgres.close();
    }
}
