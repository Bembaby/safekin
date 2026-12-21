package dev.safekin.client;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.stream.Collectors;

final class Wire {
    static final String ISSUER = TrialTargets.ISSUER;
    static final String IDP = ISSUER + "/protocol/openid-connect";
    static final String ORIGIN = TrialTargets.ORIGIN;
    static final String API = ORIGIN + "/api/v1";
    static final String NOTICE = "family-trial-v1";
    static final String ZONE = "America/New_York";
    static final Gson JSON =
            new GsonBuilder().setStrictness(Strictness.STRICT).disableHtmlEscaping().create();
    private static final SecureRandom RANDOM = new SecureRandom();

    private Wire() {}

    static byte[] secret() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    static String encode(byte[] value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }

    static String digest(String text) {
        try {
            return encode(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static String form(Map<String, String> params) {
        return params.entrySet().stream()
                .map(e -> escape(e.getKey()) + "=" + escape(e.getValue()))
                .collect(Collectors.joining("&"));
    }

    private static String escape(String raw) {
        return URLEncoder.encode(raw, StandardCharsets.UTF_8);
    }

    static JsonObject object(Object... pairs) {
        JsonObject o = new JsonObject();
        for (int i = 0; i < pairs.length; i += 2) o.add((String) pairs[i], JSON.toJsonTree(pairs[i + 1]));
        return o;
    }

    static String field(JsonObject obj, String name) {
        var e = obj.get(name);
        if (e == null
                || !e.isJsonPrimitive()
                || !e.getAsJsonPrimitive().isString()
                || e.getAsString().isEmpty())
            throw new TrialException("A required response field is missing. Start the trial again.");
        return e.getAsString();
    }

    static String id(JsonObject obj, String name) {
        String raw = field(obj, name);
        String id = UUID.fromString(raw).toString();
        if (!id.equals(raw)) throw new TrialException("Invalid resource identifier.");
        return id;
    }

    static int integer(JsonObject o, String name) {
        return o.getAsJsonPrimitive(name).getAsBigDecimal().intValueExact();
    }

    record Reply(int status, JsonElement data, String tag) {
        JsonObject one() {
            return data.getAsJsonObject();
        }

        JsonArray many() {
            return data.getAsJsonArray();
        }
    }

    static void verifyApiResponse(String path, String method, Reply reply, String cacheControl)
            throws IOException {
        if (cacheControl == null
                || Arrays.stream(cacheControl.split(","))
                        .noneMatch(value -> "no-store".equalsIgnoreCase(value.trim()))) {
            throw new IOException("Missing response privacy directive");
        }
        boolean removal = method.equals("DELETE") && Set.of("/me", "/me/upload-policy").contains(path);
        boolean created = method.equals("POST") && Set.of("/me/devices", "/me/invitations").contains(path);
        int expected = removal ? 202 : method.equals("DELETE") ? 204 : created ? 201 : 200;
        if (reply.status() != expected) throw new IOException("Unexpected API result");
        if (removal) {
            JsonElement receipt = reply.data();
            if (receipt == null || !receipt.isJsonObject()) throw new IOException("Missing removal receipt");
            var result = receipt.getAsJsonObject();
            var removed = result.get("liveDataRemoved");
            if (removed == null
                    || !removed.isJsonPrimitive()
                    || !removed.getAsJsonPrimitive().isBoolean()
                    || !removed.getAsBoolean()) throw new IOException("Unconfirmed removal");
            try {
                java.time.Instant.parse(field(result, "disabledAt"));
            } catch (RuntimeException invalid) {
                throw new IOException("Invalid removal receipt time");
            }
        }
    }

    static Reply send(String url, String method, Map<String, String> headers, String body)
            throws IOException {
        var uri = URI.create(url);
        if (!url.startsWith(API + "/") && !url.startsWith(IDP + "/"))
            throw new IOException("Untrusted origin");
        var conn = (HttpURLConnection) uri.toURL().openConnection(Proxy.NO_PROXY);
        try {
            conn.setConnectTimeout(4500);
            conn.setReadTimeout(12000);
            conn.setRequestMethod(method);
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept", "application/json, application/problem+json");
            headers.forEach(conn::setRequestProperty);
            // Android's HttpURLConnection otherwise adds a form media type to an empty DELETE.
            if (method.equals("DELETE") && url.startsWith(API + "/")) {
                if (body != null) throw new IOException("Withdrawal must have no body");
                conn.setRequestProperty("Content-Type", "application/json");
            }
            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                if (bytes.length > 262144) throw new TrialException("The test batch exceeds its size limit.");
                conn.setFixedLengthStreamingMode(bytes.length);
                conn.setDoOutput(true);
                try (var out = conn.getOutputStream()) {
                    out.write(bytes);
                }
            }
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) throw new TrialException(status);
            Reply response;
            if (status == 204) {
                response = new Reply(status, JsonNull.INSTANCE, null);
            } else {
                if (conn.getContentType() == null
                        || !conn.getContentType().matches("(?i)application/json(; *charset=utf-8)?"))
                    throw new IOException("Invalid content type");
                try (var stream = conn.getInputStream()) {
                    byte[] bytes = stream.readNBytes(262145);
                    if (bytes.length > 262144) throw new IOException("Response too large");
                    response =
                            new Reply(
                                    status,
                                    JSON.fromJson(
                                            StandardCharsets.UTF_8
                                                    .newDecoder()
                                                    .decode(java.nio.ByteBuffer.wrap(bytes))
                                                    .toString(),
                                            JsonElement.class),
                                    conn.getHeaderField("ETag"));
                }
            }
            if (url.startsWith(API + "/")) {
                verifyApiResponse(
                        url.substring(API.length()), method, response, conn.getHeaderField("Cache-Control"));
            }
            return response;
        } finally {
            conn.disconnect();
        }
    }
}
