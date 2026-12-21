package dev.safekin.client;

import static dev.safekin.client.Wire.*;

import com.google.gson.JsonObject;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.DirectEncrypter;
import com.nimbusds.jose.crypto.ECDHEncrypter;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.*;
import java.util.*;

final class EndpointKeys {
    private final KeyPair proof;
    private final KeyPair signing;
    final String device;

    EndpointKeys(KeyPair proof, KeyPair signing) {
        this(proof, signing, UUID.randomUUID());
    }

    EndpointKeys(KeyPair proof, KeyPair signing, UUID device) {
        this.device = device.toString();
        if (proof.getPublic().equals(signing.getPublic()))
            throw new IllegalArgumentException("Use independent keys");
        this.proof = proof;
        this.signing = signing;
    }

    static KeyPair temporary() throws GeneralSecurityException {
        KeyPairGenerator keys = KeyPairGenerator.getInstance("EC");
        keys.initialize(new ECGenParameterSpec("secp256r1"));
        return keys.generateKeyPair();
    }

    private static JsonObject publicKey(KeyPair pair) {
        var jwk = new ECKey.Builder(Curve.P_256, (ECPublicKey) pair.getPublic()).build();
        return JSON.toJsonTree(jwk.toJSONObject()).getAsJsonObject();
    }

    JsonObject registration() {
        return object("deviceId", device, "proofKey", publicKey(proof), "signingKey", publicKey(signing));
    }

    JsonObject publicSigning() {
        return publicKey(signing);
    }

    private String sign(KeyPair pair, String type, String value) throws JOSEException {
        var jws =
                new JWSObject(
                        new JWSHeader.Builder(JWSAlgorithm.ES256).type(new JOSEObjectType(type)).build(),
                        new Payload(value));
        jws.sign(new ECDSASigner(pair.getPrivate(), Curve.P_256));
        return jws.serialize();
    }

    String proof(JsonObject challenge, String path, String method, String body, String ifMatch, Instant now)
            throws JOSEException {
        if (!ORIGIN.equals(field(challenge, "audience"))
                || !now.isBefore(Instant.parse(field(challenge, "expiresAt"))))
            throw new TrialException("The API challenge is no longer valid.");
        var payload =
                object(
                        "nonce",
                        field(challenge, "nonce"),
                        "aud",
                        ORIGIN,
                        "method",
                        method,
                        "target",
                        "/api/v1" + path,
                        "digest",
                        digest(Objects.toString(body, "")),
                        "deviceId",
                        device,
                        "iat",
                        now.getEpochSecond());
        if (ifMatch != null) payload.addProperty("ifMatch", ifMatch);
        return sign(proof, "safekin-proof+jwt", JSON.toJson(payload));
    }

    /** Every day payload has one size, so stored lengths say nothing about a value. */
    static final int PAYLOAD_BYTES = 128;

    static String padded(String json) {
        if (!json.chars().allMatch(c -> c >= 0x20 && c < 0x7f) || json.length() > PAYLOAD_BYTES)
            throw new IllegalArgumentException("Unsupported day payload.");
        return json + " ".repeat(PAYLOAD_BYTES - json.length());
    }

    static final class Day {
        final JsonObject entry;
        final LocalDate date;
        final String metric;
        final String record;
        final int revision;
        private byte[] contentKey;

        Day(JsonObject entry, LocalDate date, String metric, String record, int revision, byte[] key) {
            this.entry = entry;
            this.date = date;
            this.metric = metric;
            this.record = record;
            this.revision = revision;
            this.contentKey = key;
        }

        boolean deleted() {
            return contentKey == null;
        }

        void destroy() {
            if (contentKey != null) Arrays.fill(contentKey, (byte) 0);
            contentKey = null;
        }
    }

    Day seal(String owner, String generation, String metric, LocalDate day, Integer value, Day previous)
            throws JOSEException {
        return seal(owner, generation, metric, day, value, previous, DailySource.Origin.BUNDLED);
    }

    Day seal(
            String owner,
            String generation,
            String metric,
            LocalDate day,
            Integer value,
            Day previous,
            DailySource.Origin origin)
            throws JOSEException {
        if (previous != null && (!previous.date.equals(day) || !previous.metric.equals(metric)))
            throw new IllegalArgumentException();
        return sealRevision(
                owner,
                generation,
                metric,
                day,
                value,
                previous == null ? UUID.randomUUID().toString() : previous.record,
                previous == null ? 1 : Math.addExact(previous.revision, 1),
                origin);
    }

    Day correct(
            String owner,
            String generation,
            DeliveryCheckpoint.Latest previous,
            Integer value,
            DailySource.Origin origin)
            throws JOSEException {
        return sealRevision(
                owner,
                generation,
                previous.metric(),
                LocalDate.parse(previous.day()),
                value,
                previous.record(),
                Math.addExact(previous.revision(), 1),
                origin);
    }

    private Day sealRevision(
            String owner,
            String generation,
            String metric,
            LocalDate day,
            Integer value,
            String recordId,
            int revision,
            DailySource.Origin origin)
            throws JOSEException {
        String operation = value == null ? "delete" : "upsert";
        JsonObject entry =
                object(
                        "recordId",
                        recordId,
                        "metric",
                        metric,
                        "kind",
                        "summary",
                        "day",
                        day.toString(),
                        "zone",
                        ZONE,
                        "revision",
                        revision,
                        "operation",
                        operation,
                        "format",
                        "jose-v1");
        byte[] contentKey = null;
        String compact = "";
        if (value != null) {
            String unit = DailySource.unit(metric);
            JsonObject payload =
                    object(
                            "value",
                            value,
                            "unit",
                            unit,
                            "source",
                            origin.source,
                            "quality",
                            "complete",
                            "calculation",
                            origin.calculation);
            contentKey = secret();
            var jwe =
                    new JWEObject(
                            new JWEHeader.Builder(JWEAlgorithm.DIR, EncryptionMethod.A256GCM)
                                    .type(new JOSEObjectType("safekin-day+jwe"))
                                    .build(),
                            new Payload(padded(JSON.toJson(payload))));
            jwe.encrypt(new DirectEncrypter(contentKey));
            compact = jwe.serialize();
            entry.addProperty("ciphertext", compact);
        }
        String text =
                String.join(
                        "\n",
                        "safekin-record-v1",
                        ORIGIN,
                        owner,
                        device,
                        generation,
                        recordId,
                        "jose-v1",
                        metric,
                        "summary",
                        day.toString(),
                        ZONE,
                        operation,
                        Integer.toString(revision),
                        digest(compact));
        entry.addProperty("signature", sign(signing, "safekin-record+jws", text));
        return new Day(entry, day, metric, recordId, revision, contentKey);
    }

    JsonObject wrap(Day day, Pairing pin, int version) throws Exception {
        if (day.deleted() || !pin.covers(day))
            throw new TrialException("This day is outside the reviewed scope.");
        var jwe =
                new JWEObject(
                        new JWEHeader.Builder(JWEAlgorithm.ECDH_ES, EncryptionMethod.A256GCM)
                                .type(new JOSEObjectType("safekin-key+jwe"))
                                .build(),
                        new Payload(day.contentKey));
        jwe.encrypt(new ECDHEncrypter(pin.wrapping));
        String sealed = jwe.serialize();
        String binding =
                String.join(
                        "\n",
                        "safekin-key-v1",
                        ORIGIN,
                        pin.owner,
                        device,
                        pin.generation,
                        day.record,
                        Integer.toString(day.revision),
                        digest(field(day.entry, "signature")),
                        pin.grant,
                        Integer.toString(version),
                        pin.recipient,
                        pin.browser,
                        pin.wrapping.computeThumbprint().toString(),
                        digest(sealed));
        return object(
                "recordId",
                day.record,
                "revision",
                day.revision,
                "wrappedKey",
                sealed,
                "signature",
                sign(signing, "safekin-key+jws", binding));
    }
}
