package dev.safekin.client;

import static dev.safekin.client.Wire.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import java.time.*;
import java.util.*;

final class Pairing {
    /** Prefix of the printed code that both screens draw. */
    static final String PRINTED = "safekin:trial:v1:";

    final String owner;
    final String recipient;
    final String grant;
    final String browser;
    final String generation;
    final String digest;
    final int version;
    final Instant expiry;
    final JsonArray scopes;
    final ECKey wrapping;

    Pairing(
            JsonObject proposal,
            String account,
            String expectedGeneration,
            EndpointKeys keys,
            JsonArray allowed,
            Instant end,
            Instant now)
            throws Exception {
        owner = id(proposal, "ownerId");
        recipient = id(proposal, "recipientId");
        grant = id(proposal, "grantId");
        browser = id(proposal, "deviceId");
        generation = id(proposal, "generation");
        var phone = id(proposal, "phoneId");
        expiry = Instant.parse(field(proposal, "expiresAt"));
        version = integer(proposal, "version");
        scopes = proposal.getAsJsonArray("scopes").deepCopy();
        if (!account.equals(owner)
                || owner.equals(recipient)
                || !expectedGeneration.equals(generation)
                || !keys.device.equals(phone)
                || !keys.publicSigning().equals(proposal.get("phoneSigning"))
                || !ZONE.equals(field(proposal, "zone"))
                || !NOTICE.equals(field(proposal, "notice"))
                || !end.equals(expiry)
                || !now.isBefore(expiry)
                || version <= 0
                || !coverage(scopes).equals(coverage(allowed))) throw changed();
        wrapping = publicKey(proposal.getAsJsonObject("wrappingKey"));
        ECKey proof = publicKey(proposal.getAsJsonObject("proofKey"));
        if (wrapping.equals(proof)) throw changed();
        digest =
                Wire.digest(
                        String.join(
                                "\n",
                                "safekin-pair-v1",
                                ORIGIN,
                                owner,
                                recipient,
                                generation,
                                phone,
                                publicKey(keys.publicSigning()).computeThumbprint().toString(),
                                grant,
                                browser,
                                proof.computeThumbprint().toString(),
                                wrapping.computeThumbprint().toString(),
                                ZONE,
                                coverage(scopes),
                                Long.toString(expiry.getEpochSecond()),
                                NOTICE));
    }

    /** A code as a person typed, pasted or scanned it from the other screen. */
    static String entered(String text) {
        String code = text == null ? "" : text.replaceAll("\\s", "");
        return code.startsWith(PRINTED) ? code.substring(PRINTED.length()) : code;
    }

    static TrialException mismatch() {
        return new TrialException(
                "That is not the code this sender expects. Check every character on the caregiver"
                        + " screen. If the two screens differ, reject the request.");
    }

    static TrialException changed() {
        return new TrialException(
                "The person, keys or dates changed. Stop sharing and review a new invitation.");
    }

    private static ECKey publicKey(JsonObject key) throws Exception {
        if (!key.keySet().equals(Set.of("kty", "crv", "x", "y"))) throw changed();
        var jwk = ECKey.parse(JSON.toJson(key));
        if (jwk.isPrivate() || !Curve.P_256.equals(jwk.getCurve())) throw changed();
        return jwk;
    }

    private static String coverage(JsonArray values) {
        if (values.isEmpty() || values.size() > 2) throw changed();
        var sorted = new TreeSet<String>();
        for (var element : values) {
            var v = element.getAsJsonObject();
            String metric = field(v, "metric");
            if (!Set.of("steps", "sleep").contains(metric) || !"summary".equals(field(v, "kind")))
                throw changed();
            String item =
                    String.join(
                            ":",
                            metric,
                            "summary",
                            LocalDate.parse(field(v, "from")).toString(),
                            LocalDate.parse(field(v, "to")).toString());
            if (!sorted.add(item)) throw changed();
        }
        return String.join(",", sorted);
    }

    boolean covers(EndpointKeys.Day day) {
        for (var raw : scopes) {
            JsonObject scope = raw.getAsJsonObject();
            if (day.metric.equals(field(scope, "metric"))
                    && !day.date.isBefore(LocalDate.parse(field(scope, "from")))
                    && !day.date.isAfter(LocalDate.parse(field(scope, "to")))) return true;
        }
        return false;
    }

    JsonObject confirmation() {
        return object(
                "version",
                version,
                "recipientId",
                recipient,
                "deviceId",
                browser,
                "pairingDigest",
                digest,
                "notice",
                NOTICE);
    }
}
