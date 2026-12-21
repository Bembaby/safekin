package dev.safekin.local;

import java.io.IOException;

/**
 * A new disposable loopback cluster in the state of a managed database before role setup: only the superuser
 * exists. It lets tests run the hosted bootstrap. Never accepts a URL or an existing directory.
 */
public final class BareDatabase implements AutoCloseable {
    private final LoopbackCluster postgres = new LoopbackCluster();

    public BareDatabase() throws Exception {}

    public String url() {
        return "jdbc:postgresql://127.0.0.1:" + postgres.port() + "/postgres";
    }

    public String superuser() {
        return "postgres";
    }

    public String superuserPassword() {
        return postgres.superuserPassword();
    }

    @Override
    public void close() throws IOException {
        postgres.close();
    }
}
