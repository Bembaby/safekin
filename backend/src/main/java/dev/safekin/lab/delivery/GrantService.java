package dev.safekin.lab.delivery;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class GrantService {
    private final JdbcClient db;
    private final Clock clock;

    GrantService(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    private void selectScope(UUID owner) {
        db.sql("select set_config('lab.owner', ?, true)")
                .param(owner.toString())
                .query(String.class)
                .single();
    }

    record Receipt(UUID grantId, Instant acceptedAt, Instant expiresAt) {}

    public Receipt publish(UUID owner, Delivery input) {
        selectScope(owner);
        UUID grant = UUID.randomUUID();
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        Instant expiry = now.plus(Duration.ofMinutes(15));
        String digest = fingerprint(input);
        int inserted =
                db.sql(
                                """
                                insert into deliveries(owner_id, delivery_id, grant_id, metric, ciphertext, fingerprint, expires_at)
                                values (?, ?, ?, ?, ?, ?, ?) on conflict (owner_id, delivery_id) do nothing
                                """)
                        .params(
                                owner,
                                input.deliveryId(),
                                grant,
                                input.metric(),
                                input.ciphertext(),
                                digest,
                                Timestamp.from(expiry))
                        .update();
        if (inserted == 1) {
            audit(owner, grant, "published");
            return new Receipt(grant, now, expiry);
        }
        // Only the original bytes may replay. Never restore withdrawn ciphertext.
        return db.sql(
                        """
                        select grant_id, expires_at from deliveries where owner_id = ? and delivery_id = ? and fingerprint = ?
                        """)
                .params(owner, input.deliveryId(), digest)
                .query((rs, row) -> {
                    Instant originalExpiry = rs.getTimestamp(2).toInstant();
                    return new Receipt(
                            rs.getObject(1, UUID.class),
                            originalExpiry.minus(Duration.ofMinutes(15)),
                            originalExpiry);
                })
                .optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT));
    }

    public Delivery read(UUID owner, UUID grant) {
        selectScope(owner);
        return db.sql(
                        """
                        select delivery_id, metric, ciphertext from deliveries
                        where owner_id = ? and grant_id = ? and ciphertext is not null and expires_at > ? for share
                        """)
                .params(owner, grant, Timestamp.from(clock.instant()))
                .query((rs, row) ->
                        new Delivery(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    public void withdraw(UUID owner, UUID grant) {
        selectScope(owner);
        int count =
                db.sql(
                                """
                                update deliveries set ciphertext = null
                                where owner_id = ? and grant_id = ? and ciphertext is not null
                                """)
                        .params(owner, grant)
                        .update();
        if (count == 1) audit(owner, grant, "withdrawn");
        else if (db.sql("select 1 from deliveries where owner_id = ? and grant_id = ?")
                .params(owner, grant)
                .query(Integer.class)
                .optional()
                .isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    private void audit(UUID owner, UUID grant, String action) {
        db.sql("insert into events(owner_id, grant_id, action) values (?, ?, ?)")
                .params(owner, grant, action)
                .update();
    }

    private static String fingerprint(Delivery delivery) {
        try {
            byte[] bytes =
                    (delivery.metric() + "." + delivery.ciphertext()).getBytes(StandardCharsets.US_ASCII);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
