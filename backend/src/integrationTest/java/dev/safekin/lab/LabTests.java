package dev.safekin.lab;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import dev.safekin.local.TrialDatabase;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class LabTests {
    @Autowired MockMvc mvc;
    @Autowired TrialDatabase cluster;
    @Autowired ObjectMapper json;
    @Autowired JdbcClient db;
    @Autowired TransactionTemplate transaction;

    record Client(MockHttpSession session, String csrf) {}

    private Client client() throws Exception {
        var r = mvc.perform(get("/lab/v1/session")).andExpect(status().isOk()).andReturn();
        return new Client(
                (MockHttpSession) r.getRequest().getSession(),
                json.readTree(r.getResponse().getContentAsString()).get("csrf").asString());
    }

    private final String route = "/lab/v1/grants";
    private final String body =
            """
            {"deliveryId":"%s","metric":"steps","ciphertext":"eyJhbGciOiJkaXIiLCJlbmMiOiJBMjU2R0NNIn0..0123456789abcdef.encrypted.1234567890123456789012"}
            """
                    .formatted(UUID.randomUUID());

    private ResultActions send(Client c, String input) throws Exception {
        return mvc.perform(
                post(route)
                        .session(c.session)
                        .contentType("application/json")
                        .content(input)
                        .header("X-CSRF-TOKEN", c.csrf));
    }

    private String publish(Client c) throws Exception {
        var result = send(c, body).andExpect(status().isOk()).andReturn();
        return route
                + "/"
                + json.readTree(result.getResponse().getContentAsString()).get("grantId").asString();
    }

    @Test
    void isolationReplayAndWithdrawal() throws Exception {
        var a = client();
        var b = client();
        var uri = publish(a);
        assertEquals(uri, publish(a));
        send(a, body.replace("encrypted", "changed")).andExpect(status().isConflict());
        mvc.perform(get(uri).session(b.session)).andExpect(status().isNotFound());
        mvc.perform(delete(uri).session(b.session).header("X-CSRF-TOKEN", b.csrf))
                .andExpect(status().isNotFound());
        mvc.perform(get(uri).session(a.session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metric").value("steps"));
        for (int i = 0; i < 2; i++) {
            mvc.perform(delete(uri).session(a.session).header("X-CSRF-TOKEN", a.csrf))
                    .andExpect(status().isNoContent());
        }
        assertEquals(uri, publish(a));
        mvc.perform(get(uri).session(a.session)).andExpect(status().isNotFound());
    }

    @Test
    void simultaneousRetriesProduceOneReceipt() throws Exception {
        var user = client();
        var receipts = new HashSet<String>();
        try (var pool = Executors.newFixedThreadPool(4)) {
            Callable<String> task = () -> publish(user);
            for (var f : pool.invokeAll(java.util.Collections.nCopies(4, task), 15, TimeUnit.SECONDS)) {
                receipts.add(f.get());
            }
        }
        assertEquals(1, receipts.size());
        UUID grant = UUID.fromString(receipts.iterator().next().substring(route.length() + 1));
        var inspector = JdbcClient.create(cluster.labSource(true));
        assertEquals(
                1,
                inspector
                        .sql("select count(*) from lab.events where grant_id = ? and action = 'published'")
                        .param(grant)
                        .query(Integer.class)
                        .single());
    }

    @Test
    void databaseScopeAndExpiry() throws Exception {
        var user = client();
        String uri = publish(user);
        UUID grant = UUID.fromString(uri.substring(route.length() + 1));
        String owner = user.session.getAttribute("sandbox").toString();
        transaction.executeWithoutResult(status -> {
            assertEquals("safekin_app", db.sql("select current_user").query(String.class).single());
            assertEquals(
                    false,
                    db.sql("select rolsuper or rolbypassrls from pg_roles where rolname=current_user")
                            .query(Boolean.class)
                            .single());
            // Intentionally omit the application owner predicate to exercise the database policy.
            for (String scope : new String[] {"", UUID.randomUUID().toString(), owner}) {
                db.sql("select set_config('lab.owner', ?, true)").param(scope).query(String.class).single();
                int count =
                        db.sql("select count(*) from deliveries where grant_id = ?")
                                .param(grant)
                                .query(Integer.class)
                                .single();
                assertEquals(scope.equals(owner) ? 1 : 0, count);
            }
            assertEquals(
                    1,
                    db.sql(
                                    "update deliveries set expires_at=current_timestamp-interval '1 second' where grant_id=?")
                            .param(grant)
                            .update());
        });
        assertEquals(0, db.sql("select count(*) from deliveries").query(Integer.class).single());
        mvc.perform(get(uri).session(user.session)).andExpect(status().isNotFound());
        assertEquals(uri, publish(user));
        mvc.perform(get(uri).session(user.session)).andExpect(status().isNotFound());
    }

    @Test
    void originAndSize() throws Exception {
        mvc.perform(get("/lab/v1/session").header("Host", "unrelated.example"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/lab/v1/session").header("Origin", "https://unrelated.example"))
                .andExpect(status().isForbidden());
        var user = client();
        send(user, " ".repeat(16385)).andExpect(status().is(413));
        send(user, body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedAt").exists())
                .andExpect(jsonPath("$.expiresAt").exists());
    }

    @Test
    void denyByDefault() throws Exception {
        var c = client();
        mvc.perform(post(route).session(c.session).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/grants").session(c.session)).andExpect(status().isForbidden());
        mvc.perform(get(route + "/" + UUID.randomUUID())).andExpect(status().isForbidden());
        send(c, body.replace("steps", "all")).andExpect(status().isBadRequest());
        send(c, body.replace("}", ",\"notes\":\"private\"}")).andExpect(status().isBadRequest());
        send(c, body.replace("encrypted", "~")).andExpect(status().isBadRequest());
    }
}
