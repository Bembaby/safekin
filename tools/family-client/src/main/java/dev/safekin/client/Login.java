package dev.safekin.client;

import static dev.safekin.client.Wire.*;

import com.google.gson.JsonObject;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

/** Code with S256 PKCE only. State, nonce, code and the verifier are never logged or persisted. */
public final class Login {
    public enum Callback {
        DESKTOP("http://127.0.0.1:18882/authorize"),
        EMULATOR("dev.safekin.publisher:/authorize");
        final String address;

        Callback(String address) {
            this.address = address;
        }
    }

    private static final String CLIENT = "safekin-android";
    private final String state = encode(secret());
    private final String nonce = encode(secret());
    private final String verifier = encode(secret());
    private final Callback redirect;
    private final Clock clock;
    private final Instant until;
    private boolean consumed;

    Login(Callback redirect, Clock clock) {
        this.redirect = redirect;
        this.clock = clock;
        this.until = clock.instant().plusSeconds(180);
    }

    public URI authorization() {
        return URI.create(
                IDP
                        + "/auth?"
                        + form(
                                Map.of(
                                        "client_id",
                                        CLIENT,
                                        "scope",
                                        "openid safekin.publish",
                                        "response_type",
                                        "code",
                                        "redirect_uri",
                                        redirect.address,
                                        "state",
                                        state,
                                        "nonce",
                                        nonce,
                                        "code_challenge",
                                        digest(verifier),
                                        "code_challenge_method",
                                        "S256",
                                        "prompt",
                                        "login")));
    }

    /** Ignore unrelated callbacks without ending a pending sign-in or exchanging a code. */
    public synchronized boolean matches(URI reply) {
        try {
            codeForCurrentRequest(reply);
            return true;
        } catch (IllegalArgumentException | TrialException invalid) {
            return false;
        }
    }

    synchronized String validate(URI reply) {
        var code = codeForCurrentRequest(reply);
        consumed = true;
        return code;
    }

    private String codeForCurrentRequest(URI reply) {
        if (consumed
                || reply == null
                || !clock.instant().isBefore(until)
                || reply.getRawFragment() != null
                || !reply.toASCIIString().startsWith(redirect.address + "?")
                || reply.getRawQuery() == null
                || reply.getRawQuery().length() > 3072) throw denied();
        var map = new HashMap<String, String>();
        for (String entry : reply.getRawQuery().split("&", -1)) {
            String[] pair = entry.split("=", 2);
            if (pair.length != 2 || map.put(decode(pair[0]), decode(pair[1])) != null) throw denied();
        }
        if (!Set.of("iss", "state", "session_state", "code").containsAll(map.keySet())
                || !state.equals(map.get("state"))
                || !ISSUER.equals(map.get("iss"))
                || map.containsKey("error")
                || !map.getOrDefault("code", "").matches("[a-zA-Z0-9._~-]{10,1024}")) throw denied();

        return map.get("code");
    }

    private static String decode(String text) {
        return URLDecoder.decode(text, StandardCharsets.UTF_8);
    }

    private static TrialException denied() {
        return new TrialException("The test sign-in could not be verified. Start sign-in again.");
    }

    Session exchange(URI reply) throws Exception {
        String code = validate(reply);
        JsonObject result =
                tokens(
                        Map.of(
                                "grant_type",
                                "authorization_code",
                                "client_id",
                                CLIENT,
                                "code",
                                code,
                                "code_verifier",
                                verifier,
                                "redirect_uri",
                                redirect.address));
        var id = SignedJWT.parse(field(result, "id_token"));
        var header = id.getHeader();
        var now = clock.instant();
        if (!JWSAlgorithm.RS256.equals(header.getAlgorithm())
                || header.getKeyID() == null
                || header.getJWKURL() != null
                || header.getJWK() != null
                || header.getCriticalParams() != null) throw denied();
        var keys = JWKSet.parse(send(IDP + "/certs", "GET", Map.of(), null).one().toString());
        if (!(keys.getKeyByKeyId(header.getKeyID()) instanceof RSAKey key)
                || key.isPrivate()
                || !id.verify(new RSASSAVerifier(key))) throw denied();
        var claims = id.getJWTClaimsSet();
        if (!ISSUER.equals(claims.getIssuer())
                || !List.of(CLIENT).equals(claims.getAudience())
                || !CLIENT.equals(claims.getStringClaim("azp"))
                || !nonce.equals(claims.getStringClaim("nonce"))
                || claims.getSubject() == null
                || claims.getSubject().isEmpty()
                || !"1".equals(claims.getStringClaim("acr"))
                || !claims.getStringListClaim("amr").containsAll(List.of("pwd", "otp"))
                || !now.isBefore(claims.getExpirationTime().toInstant())
                || claims.getIssueTime().toInstant().isAfter(now.plusSeconds(5))
                || claims.getIssueTime().toInstant().isBefore(now.minusSeconds(300))) throw denied();
        return new Session(claims.getSubject(), result, clock);
    }

    private static JsonObject tokens(Map<String, String> fields) throws IOException {
        return send(
                        IDP + "/token",
                        "POST",
                        Map.of("Content-Type", "application/x-www-form-urlencoded"),
                        form(fields))
                .one();
    }

    static final class Session {
        private final Clock clock;
        private final String subject;
        private String access;
        private String refresh;
        private Instant expire;

        Session(String subject, JsonObject result, Clock clock) {
            this.subject = subject;
            this.clock = clock;
            replace(result);
        }

        boolean sameAccount(Session other) {
            return subject.equals(other.subject);
        }

        private void replace(JsonObject fields) {
            if (!"Bearer".equalsIgnoreCase(field(fields, "token_type"))) throw denied();
            access = field(fields, "access_token");
            refresh = field(fields, "refresh_token");
            expire = clock.instant().plusSeconds(Math.min(300, integer(fields, "expires_in")));
        }

        String access() throws IOException {
            if (access == null) throw denied();
            if (!clock.instant().plusSeconds(30).isBefore(expire)) {
                try {
                    replace(
                            tokens(
                                    Map.of(
                                            "grant_type",
                                            "refresh_token",
                                            "client_id",
                                            CLIENT,
                                            "refresh_token",
                                            refresh)));
                } catch (Exception failed) {
                    clear();
                    throw new TrialException(401);
                }
            }
            return access;
        }

        void logout() {
            try {
                if (refresh != null)
                    send(
                            IDP + "/logout",
                            "POST",
                            Map.of("Content-Type", "application/x-www-form-urlencoded"),
                            form(Map.of("client_id", CLIENT, "refresh_token", refresh)));
            } catch (Exception ignored) {
                // The process still forgets its local in-memory credentials.
            } finally {
                clear();
            }
        }

        void clear() {
            access = null;
            refresh = null;
            expire = Instant.EPOCH;
        }
    }
}
