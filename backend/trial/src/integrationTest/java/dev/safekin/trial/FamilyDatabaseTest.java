package dev.safekin.trial;

import static org.assertj.core.api.Assertions.*;

import dev.safekin.local.TrialDatabase;
import dev.safekin.service.Bytes;
import dev.safekin.service.Failure;
import dev.safekin.service.HostApplication;
import dev.safekin.service.access.Expiry;
import dev.safekin.service.access.RetentionPolicy;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.DriverManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Runs the actual security chains and Flyway migrations. All fixture roles use synthetic identities. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FamilyDatabaseTest {
    private TrialDatabase cluster;
    private ConfigurableApplicationContext app;
    private JdbcTemplate sql;
    private TransactionTemplate tx;
    private static final String ZONE = "America/New_York";

    @BeforeAll
    void start() throws Exception {
        cluster = new TrialDatabase();
        var props = new HashMap<>(cluster.properties());
        props.put("safekin.issuer", "http://localhost:18880/realms/safekin");
        props.put("safekin.web-origin", "http://127.0.0.1:4173");
        props.put("safekin.publisher-origin", "http://127.0.0.1:18766");
        props.put("safekin.web-secret", Bytes.token());
        var server = new SpringApplication(HostApplication.class);
        server.setDefaultProperties(props);
        // Use the same physical pooled connection across transactions to exercise scope reset.
        app =
                server.run(
                        "--server.port=0",
                        "--management.server.port=0",
                        "--spring.datasource.hikari.maximum-pool-size=1");
        sql = app.getBean(JdbcTemplate.class);
        tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
    }

    @AfterAll
    void stop() throws Exception {
        try {
            if (app != null) app.close();
        } finally {
            if (cluster != null) cluster.close();
        }
    }

    private record Fixture(
            UUID owner,
            UUID recipient,
            UUID phone,
            UUID device,
            UUID grant,
            UUID generation,
            UUID current,
            UUID previous,
            LocalDate today) {
        Fixture() {
            this(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    LocalDate.now(ZoneId.of(ZONE)));
        }
    }

    private void context(String name, Object value) {
        sql.queryForObject("select set_config(?,?,true)", String.class, "sk." + name, value.toString());
    }

    private int count(String table) {
        return sql.queryForObject("select count(*) from " + table, Integer.class);
    }

    private void account(UUID id) {
        String principal = Bytes.token();
        context("principal", principal);
        sql.update(
                "insert into identity.accounts(id,principal_hash,created_at) values(?,?,now())",
                id,
                principal);
    }

    private void owner(Fixture f) {
        context("actor", f.owner);
        context("owner", f.owner);
    }

    private void viewer(Fixture f) {
        context("actor", f.recipient);
        context("owner", f.owner);
        context("recipient", f.recipient);
        context("grant", f.grant);
        context("grant_version", 2);
        context("device", f.device);
        context("generation", f.generation);
        context("metric", "steps");
        context("local_day", f.today);
        context("first", f.today.minusDays(30));
        context("last", f.today.minusDays(1));
    }

    private void day(Fixture f, UUID id, LocalDate day) {
        sql.update(
                """
                insert into history.daily_records(owner_id,generation,record_id,revision,metric,kind,report_day,zone,
                    operation,format,ciphertext,signature,changed_at)
                values(?,?,?,1,'steps','summary',?,?,'upsert','jose-v1',?,?,now())
                """,
                f.owner,
                f.generation,
                id,
                day,
                ZONE,
                Bytes.token(),
                Bytes.token());
        sql.update(
                """
                insert into history.key_envelopes(owner_id,generation,record_id,revision,grant_id,grant_version,device_id,
                    wrapped_key,signature,changed_at)
                values(?,?,?,1,?,2,?,?,?,now())
                """,
                f.owner,
                f.generation,
                id,
                f.grant,
                f.device,
                Bytes.token(),
                Bytes.token());
    }

    private Fixture seed() {
        var f = new Fixture();
        tx.executeWithoutResult(s -> {
            account(f.owner);
            account(f.recipient);
            context("actor", f.recipient);
            sql.update(
                    """
                    insert into identity.browser_devices(id,owner_id,proof_key,wrapping_key,registered_at)
                    values(?,?,?,?,now())
                    """,
                    f.device,
                    f.recipient,
                    Bytes.token(),
                    Bytes.token());
            owner(f);
            sql.update(
                    """
                    insert into identity.phone_registrations(id,owner_id,proof_key,signing_key,registered_at)
                    values(?,?,?,?,now())
                    """,
                    f.phone,
                    f.owner,
                    Bytes.token(),
                    Bytes.token());
            sql.update(
                    """
                    insert into access.upload_policies(owner_id,phone_id,generation,version,zone,summary_days,summary_floor,
                        sample_days,notice,changed_at)
                    values(?,?,?,1,?,7,?,0,'family-trial-v1',now())
                    """,
                    f.owner,
                    f.phone,
                    f.generation,
                    ZONE,
                    f.today.minusDays(30));
            sql.update(
                    """
                    insert into access.policy_metrics(owner_id,metric,kind,first_day,enabled)
                    values(?,'steps','summary',?,true)
                    """,
                    f.owner,
                    f.today.minusDays(30));
            sql.update(
                    """
                    insert into access.access_grants(id,owner_id,recipient_id,version,state,expires_at,pending_until,notice,changed_at)
                    values(?,?,?,2,'active',now()+interval '1 hour',now()+interval '15 minutes','family-trial-v1',now())
                    """,
                    f.grant,
                    f.owner,
                    f.recipient);
            sql.update(
                    """
                    insert into access.grant_devices(owner_id,grant_id,grant_version,recipient_id,device_id,approved_at)
                    values(?,?,2,?,?,now())
                    """,
                    f.owner,
                    f.grant,
                    f.recipient,
                    f.device);
            sql.update(
                    """
                    insert into access.grant_scopes(owner_id,grant_id,grant_version,metric,kind,first_day,last_day)
                    values(?,?,2,'steps','summary',?,?)
                    """,
                    f.owner,
                    f.grant,
                    f.today.minusDays(20),
                    f.today.minusDays(1));
            day(f, f.current, f.today.minusDays(1));
            day(f, f.previous, f.today.minusDays(8));
            for (int offset : List.of(-3600, 3600)) {
                sql.update(
                        """
                        insert into sync.delivery_receipts(owner_id,generation,delivery_id,digest,result,expires_at)
                        values(?,?,?,?,'{}',?)
                        """,
                        f.owner,
                        f.generation,
                        UUID.randomUUID(),
                        Bytes.token(),
                        Timestamp.from(Instant.now().plusSeconds(offset)));
                sql.update(
                        """
                        insert into access.invitations(id,owner_id,digest,proposed_scopes,expires_at,grant_expires_at,
                            policy_version,notice,state)
                        values(?,?,?,'[{}]',?,now()+interval '1 hour',1,'family-trial-v1','open')
                        """,
                        UUID.randomUUID(),
                        f.owner,
                        Bytes.token(),
                        Timestamp.from(Instant.now().plusSeconds(offset)));
            }
        });
        return f;
    }

    private void assertVisible(int count) {
        assertThat(count("history.daily_records")).isEqualTo(count);
        assertThat(count("history.key_envelopes")).isEqualTo(count);
    }

    @Test
    void blankAndReusedConnectionsSeeNothing() {
        var f = seed();
        tx.executeWithoutResult(s -> {
            owner(f);
            assertVisible(2);
        });
        tx.executeWithoutResult(s -> {
            assertVisible(0);
            assertThat(count("identity.accounts")).isZero();
            assertThat(count("access.access_grants")).isZero();
            assertThat(count("sync.delivery_receipts")).isZero();
            assertThat(count("access.upload_policies")).isZero();
        });
        assertThatThrownBy(() -> count("audit.audit_events")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> sql.execute("delete from audit.audit_events"))
                .isInstanceOf(DataAccessException.class);
        tx.executeWithoutResult(s -> {
            viewer(f);
            assertVisible(1);
            assertThat(sql.update("delete from history.daily_records")).isZero();
            assertThat(sql.update("delete from history.key_envelopes")).isZero();
            assertVisible(1);
        });
        assertVisible(0);
    }

    @Test
    void shortcutsCannotBypassTheApprovedScope() {
        var f = seed();
        var other = seed();
        tx.executeWithoutResult(s -> {
            viewer(f);
            assertVisible(1);
            assertThat(sql.queryForObject("select record_id from history.daily_records", UUID.class))
                    .isEqualTo(f.current);
            for (String name : List.of("grant", "device", "actor", "generation", "recipient", "owner")) {
                context(name, UUID.randomUUID());
                assertVisible(0);
                viewer(f);
            }
            context("actor", other.recipient);
            context("recipient", other.recipient);
            context("device", other.device);
            assertVisible(0);
            viewer(f);
            context("grant_version", 1);
            assertVisible(0);
            viewer(f);
            context("metric", "sleep");
            assertVisible(0);
            viewer(f);
            context("last", f.today.minusDays(2));
            assertVisible(0);
            viewer(f);
            assertVisible(1);
        });
        tx.executeWithoutResult(s -> {
            owner(f);
            sql.update(
                    "update access.access_grants set expires_at=now()-interval '1 second' where id=?",
                    f.grant);
        });
        tx.executeWithoutResult(s -> {
            viewer(f);
            assertVisible(0);
        });
    }

    @Test
    void aRecipientSeesAndWritesOnlyTheScopesOfItsOwnGrant() {
        var f = seed();
        var second = UUID.randomUUID();
        var secondGrant = UUID.randomUUID();
        tx.executeWithoutResult(s -> {
            account(second);
            owner(f);
            sql.update(
                    """
                    insert into access.access_grants(id,owner_id,recipient_id,version,state,expires_at,pending_until,notice,changed_at)
                    values(?,?,?,1,'active',now()+interval '1 hour',now()+interval '15 minutes','family-trial-v1',now())
                    """,
                    secondGrant,
                    f.owner,
                    second);
            sql.update(
                    """
                    insert into access.grant_scopes(owner_id,grant_id,grant_version,metric,kind,first_day,last_day)
                    values(?,?,1,'steps','summary',?,?)
                    """,
                    f.owner,
                    secondGrant,
                    f.today.minusDays(5),
                    f.today.minusDays(1));
        });
        tx.executeWithoutResult(s -> {
            owner(f);
            assertThat(count("access.grant_scopes")).isEqualTo(2);
        });
        tx.executeWithoutResult(s -> {
            viewer(f);
            // A query that forgets its grant filter still returns only this recipient's grant.
            assertThat(sql.queryForList("select grant_id from access.grant_scopes", UUID.class))
                    .containsExactly(f.grant);
            assertThat(sql.update("delete from access.grant_scopes where grant_id=?", secondGrant)).isZero();
            context("actor", second);
            context("recipient", second);
            assertThat(sql.queryForList("select grant_id from access.grant_scopes", UUID.class))
                    .containsExactly(secondGrant);
        });
        assertThatThrownBy(() ->
                        tx.executeWithoutResult(s -> {
                            viewer(f);
                            sql.update(
                                    """
                                    insert into access.grant_scopes(owner_id,grant_id,grant_version,metric,kind,first_day,last_day)
                                    values(?,?,1,'sleep','summary',?,?)
                                    """,
                                    f.owner,
                                    secondGrant,
                                    f.today.minusDays(5),
                                    f.today.minusDays(1));
                        }))
                .isInstanceOf(DataAccessException.class);
        tx.executeWithoutResult(s -> {
            owner(f);
            assertThat(count("access.grant_scopes")).isEqualTo(2);
        });
    }

    @Test
    void aCompositeForeignKeyRejectsAnotherHouseholdsDevice() {
        var f = seed();
        var other = seed();
        assertThatThrownBy(() ->
                        tx.executeWithoutResult(s -> {
                            owner(f);
                            // Remove child references so only the recipient and browser binding can block
                            // this update.
                            assertThat(
                                            sql.update(
                                                    "delete from history.key_envelopes where grant_id=?",
                                                    f.grant))
                                    .isPositive();
                            sql.update(
                                    "update access.grant_devices set device_id=? where grant_id=?",
                                    other.device,
                                    f.grant);
                        }))
                .isInstanceOf(DataAccessException.class)
                .rootCause()
                .isInstanceOfSatisfying(
                        org.postgresql.util.PSQLException.class,
                        ex -> {
                            assertThat(ex.getSQLState()).isEqualTo("23503");
                            assertThat(ex.getServerErrorMessage().getConstraint())
                                    .isEqualTo("grant_devices_recipient_id_device_id_fkey");
                        });
        tx.executeWithoutResult(s -> {
            viewer(f);
            assertVisible(1);
        });
    }

    @Test
    void idleOwnersLoseExpiredRowsButKeepCurrentHistoryAndReceipts() throws Exception {
        var f = seed();
        var expired = seed();
        tx.executeWithoutResult(s -> {
            owner(expired);
            sql.update(
                    "update access.access_grants set expires_at=now()-interval '1 second' where id=?",
                    expired.grant);
        });
        var job = app.getBean("retention", Runnable.class);
        job.run();
        job.run();
        var meters = app.getBean(MeterRegistry.class);
        assertThat(meters.get("safekin.retention.runs").tag("outcome", "complete").counter().count())
                .isGreaterThanOrEqualTo(2.0);
        tx.executeWithoutResult(s -> {
            owner(f);
            assertVisible(1);
            assertThat(count("sync.delivery_receipts")).isOne();
            assertThat(count("access.invitations")).isOne();
            assertThat(
                            sql.queryForObject(
                                    "select summary_floor from access.upload_policies", LocalDate.class))
                    .isEqualTo(f.today.minusDays(7));
            assertThat(sql.queryForObject("select record_id from history.daily_records", UUID.class))
                    .isEqualTo(f.current);
        });
        tx.executeWithoutResult(s -> {
            owner(expired);
            assertThat(count("access.access_grants")).isZero();
            assertThat(count("history.key_envelopes")).isZero();
            assertThat(count("history.daily_records")).isOne();
        });
        var props = cluster.properties();
        try (var c =
                        DriverManager.getConnection(
                                (String) props.get("spring.flyway.url"),
                                "safekin_migrator",
                                (String) props.get("spring.flyway.password"));
                var audit =
                        c.prepareStatement(
                                "select count(*) from audit.audit_events where actor_id=? and event='EXPIRED'")) {
            audit.setObject(1, f.owner);
            try (var r = audit.executeQuery()) {
                assertThat(r.next()).isTrue();
                assertThat(r.getInt(1)).isOne();
            }
        }
    }

    @Test
    void expiryDecisionCannotEscapeOrBeReusedAfterRollback() {
        var f = seed();
        var policy = app.getBean(RetentionPolicy.class);
        var leaked = new AtomicReference<Expiry>();
        tx.executeWithoutResult(s -> {
            leaked.set(policy.lock(f.owner).orElseThrow());
            assertThat(leaked.get().owner()).isEqualTo(f.owner);
            assertThat(count("history.daily_records")).isOne();
            assertThat(sql.queryForObject("select record_id from history.daily_records", UUID.class))
                    .isEqualTo(f.previous);
            assertThat(count("history.key_envelopes")).isZero();
            assertThat(sql.update("delete from history.daily_records")).isOne();
            s.setRollbackOnly();
        });
        assertThatThrownBy(() -> leaked.get().owner()).isInstanceOf(Failure.class);
        tx.executeWithoutResult(s -> {
            owner(f);
            assertThatThrownBy(() -> leaked.get().requireCurrent()).isInstanceOf(Failure.class);
            assertVisible(2);
        });
    }
}
