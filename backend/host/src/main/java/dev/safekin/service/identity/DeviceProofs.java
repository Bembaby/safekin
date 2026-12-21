package dev.safekin.service.identity;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import dev.safekin.service.Bytes;
import dev.safekin.service.Failure;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@Component
final class DeviceProofs {
    record Challenge(String nonce, String audience, Instant expiresAt) {}

    private record Pending(String credential, Instant expiry) {}

    private record Signed(
            String nonce,
            String aud,
            String method,
            String target,
            String digest,
            UUID deviceId,
            long iat,
            UUID streamId,
            String ifMatch) {}

    private static final JsonMapper STRICT =
            JsonMapper.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .enable(
                            DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                            DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                    .disable(tools.jackson.databind.MapperFeature.ALLOW_COERCION_OF_SCALARS)
                    .build();
    private final Clock clock;
    private final String mobile;
    private final String web;
    private final Map<String, Pending> used = new HashMap<>();

    DeviceProofs(
            Clock clock,
            @Value("${safekin.publisher-origin}") String mobile,
            @Value("${safekin.web-origin}") String web) {
        this.clock = clock;
        this.mobile = mobile;
        this.web = web;
    }

    synchronized Challenge issue(Actor actor) {
        Instant now = clock.instant();
        used.values().removeIf(value -> !now.isBefore(value.expiry()));
        if (used.size() >= 4096
                || used.values().stream().filter(v -> v.credential.equals(actor.credential())).count() >= 16)
            throw Failure.limited();
        String nonce = Bytes.token();
        var expiry = now.plusSeconds(60);
        used.put(nonce, new Pending(actor.credential(), expiry));
        return new Challenge(nonce, audience(actor), expiry);
    }

    private String audience(Actor actor) {
        return actor.client() == Actor.Client.PHONE ? mobile : web;
    }

    private synchronized Pending take(String nonce) {
        return used.remove(nonce);
    }

    Actor verify(Actor actor, HttpServletRequest request, UUID expected, DeviceKey key) {
        try {
            String raw = request.getHeader("X-Device-Proof");
            if (raw == null || raw.length() > 2400 || !Bytes.signed(raw)) throw Failure.denied();
            JWSObject proof = JWSObject.parse(raw);
            var header = proof.getHeader();
            if (!header.getIncludedParams().equals(Set.of("alg", "typ"))
                    || !"safekin-proof+jwt".equals(header.getType().toString())
                    || !JWSAlgorithm.ES256.equals(header.getAlgorithm())
                    || !proof.verify(new ECDSAVerifier(key.jwk()))) throw Failure.denied();
            STRICT.readTree(header.toBase64URL().decode());
            var payload = STRICT.readTree(proof.getPayload().toBytes());
            if (!payload.isObject() || !payload.path("iat").isIntegralNumber()) throw Failure.denied();
            for (var field : payload.properties())
                if (!field.getKey().equals("iat") && !field.getValue().isString()) throw Failure.denied();
            Signed signed = STRICT.treeToValue(payload, Signed.class);
            if (!Objects.equals(signed.ifMatch(), request.getHeader("If-Match"))
                    || (signed.ifMatch() != null
                            && (signed.ifMatch().isEmpty()
                                    || signed.ifMatch().length() > 128
                                    || !"PUT".equals(request.getMethod())
                                    || actor.client() != Actor.Client.PHONE))) throw Failure.denied();
            Instant now = clock.instant();
            String target =
                    request.getRequestURI()
                            + (request.getQueryString() == null ? "" : "?" + request.getQueryString());
            var pending = take(signed.nonce());
            if (pending == null
                    || !Bytes.equal(pending.credential(), actor.credential())
                    || !now.isBefore(pending.expiry())
                    || signed.iat() < now.getEpochSecond() - 60
                    // The one-use challenge and its expiry give freshness. The issue time only has to be
                    // plausible, so a phone or laptop clock up to a minute off still works.
                    || signed.iat() > now.getEpochSecond() + 60
                    || !audience(actor).equals(signed.aud())
                    || !request.getMethod().equals(signed.method())
                    || !target.equals(signed.target())
                    || !expected.equals(signed.deviceId())
                    || !Bytes.equal((String) request.getAttribute("safekin.digest"), signed.digest()))
                throw Failure.denied();
            if (signed.streamId() != null) {
                if (actor.client() != Actor.Client.BROWSER || !request.getRequestURI().endsWith("/events"))
                    throw Failure.denied();
                request.setAttribute("safekin.stream", signed.streamId());
            }
            return actor.onDevice(expected);
        } catch (Exception rejected) {
            throw Failure.denied();
        }
    }

    UUID claimedDevice(HttpServletRequest request) {
        try {
            String proof = request.getHeader("X-Device-Proof");
            if (proof == null || proof.length() > 2400) throw Failure.denied();
            var signed = STRICT.readValue(JWSObject.parse(proof).getPayload().toBytes(), Signed.class);
            return Objects.requireNonNull(signed.deviceId());
        } catch (Exception malformed) {
            throw Failure.denied();
        }
    }
}
