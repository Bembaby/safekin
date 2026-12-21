package dev.safekin.service.history;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import dev.safekin.service.Bytes;
import dev.safekin.service.Failure;
import dev.safekin.service.access.Decision;
import dev.safekin.service.history.Encrypted.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;

/** The host verifies the sending public key and outer binding only. It never opens a JWE. */
@Component
final class Authenticity {
    private final String host;
    private static final JsonMapper STRICT =
            JsonMapper.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .build();

    Authenticity(@Value("${safekin.publisher-origin}") String host) {
        this.host = host;
    }

    void entry(Decision decision, Entry item) {
        decision.require(Decision.Use.PUBLISH);
        decision.requireDay(item.metric(), item.kind(), item.day());
        var p = decision.policy();
        if (!p.zone().equals(item.zone())
                || !item.operation().equals(item.ciphertext() == null ? "delete" : "upsert"))
            throw Failure.invalid();
        if (item.ciphertext() != null) checkJwe(item.ciphertext(), false);
        var value =
                String.join(
                        "\n",
                        "safekin-record-v1",
                        host,
                        decision.owner().toString(),
                        p.phoneId().toString(),
                        p.generation().toString(),
                        item.recordId().toString(),
                        item.format(),
                        item.metric(),
                        item.kind(),
                        item.day().toString(),
                        item.zone(),
                        item.operation(),
                        Integer.toString(item.revision()),
                        Bytes.digest(Objects.toString(item.ciphertext(), "")));
        verify(decision, item.signature(), "safekin-record+jws", value);
    }

    void envelope(Decision decision, Envelope wrap, String recordSignature) {
        decision.require(Decision.Use.WRAP);
        var grant = decision.grant();
        checkJwe(wrap.wrappedKey(), true);
        var value =
                String.join(
                        "\n",
                        "safekin-key-v1",
                        host,
                        grant.ownerId().toString(),
                        grant.phoneId().toString(),
                        grant.generation().toString(),
                        wrap.recordId().toString(),
                        Integer.toString(wrap.revision()),
                        Bytes.digest(recordSignature),
                        grant.grantId().toString(),
                        Integer.toString(grant.version()),
                        grant.recipientId().toString(),
                        grant.deviceId().toString(),
                        decision.recipientFingerprint(),
                        Bytes.digest(wrap.wrappedKey()));
        verify(decision, wrap.signature(), "safekin-key+jws", value);
    }

    private void verify(Decision d, String signature, String type, String expected) {
        try {
            if (!Bytes.signed(signature)) throw Failure.invalid();
            var object = JWSObject.parse(signature);
            var header = object.getHeader();
            STRICT.readTree(header.toBase64URL().decode());
            if (!header.getIncludedParams().equals(Set.of("alg", "typ"))
                    || !type.equals(header.getType().toString())
                    || !JWSAlgorithm.ES256.equals(header.getAlgorithm())
                    || !Bytes.equal(object.getPayload().toString(), expected)
                    || !object.verify(new ECDSAVerifier(d.verificationKey()))) throw Failure.invalid();
        } catch (Exception ex) {
            throw Failure.invalid();
        }
    }

    /** A day payload is padded to 128 bytes. A stored length must say nothing about a value. */
    private static final int DAY_CIPHERTEXT = 171;

    static void checkJwe(String compact, boolean wrapping) {
        try {
            String[] parts = compact.split("\\.", -1);
            if (parts.length != 5
                    || !parts[1].isEmpty()
                    || parts[2].length() != 16
                    || parts[3].isEmpty()
                    || parts[4].length() != 22) throw Failure.invalid();
            for (String part : parts)
                if (!Bytes.encode(Base64.getUrlDecoder().decode(part)).equals(part)) throw Failure.invalid();
            STRICT.readTree(Base64.getUrlDecoder().decode(parts[0]));
            var header = JWEObject.parse(compact).getHeader();
            if (!EncryptionMethod.A256GCM.equals(header.getEncryptionMethod())) throw Failure.invalid();
            if (wrapping) {
                if (!header.getIncludedParams().equals(Set.of("alg", "enc", "typ", "epk"))
                        || !"safekin-key+jwe".equals(header.getType().toString())
                        || !JWEAlgorithm.ECDH_ES.equals(header.getAlgorithm())
                        || !(header.getEphemeralPublicKey() instanceof ECKey ephemeral)
                        || !Curve.P_256.equals(ephemeral.getCurve())
                        || ephemeral.isPrivate()
                        || !ephemeral.toJSONObject().keySet().equals(Set.of("kty", "crv", "x", "y"))
                        || parts[3].length() != 43) throw Failure.invalid();
            } else if (!header.getIncludedParams().equals(Set.of("alg", "enc", "typ"))
                    || !"safekin-day+jwe".equals(header.getType().toString())
                    || !JWEAlgorithm.DIR.equals(header.getAlgorithm())
                    || parts[3].length() != DAY_CIPHERTEXT) throw Failure.invalid();
        } catch (Exception invalid) {
            throw Failure.invalid();
        }
    }
}
