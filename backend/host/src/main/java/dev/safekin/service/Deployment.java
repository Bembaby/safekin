package dev.safekin.service;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * The two reviewed ways to run this service. Loopback keeps the exact local pins. Staging accepts only
 * synthetic data behind the gateway. There is no production mode.
 */
final class Deployment {
    static final String GATEWAY_HEADER = "X-SafeKin-Gateway";
    static final Set<String> PROBES = Set.of("/livez", "/readyz");
    private static final String LABEL = "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?";
    // At least two labels. The last one starts with a letter, which excludes every numeric address form.
    private static final String HOST = "(?:" + LABEL + "\\.)+[a-z](?:[a-z0-9-]{0,61}[a-z0-9])";
    private static final Pattern ORIGIN = Pattern.compile("https://(" + HOST + ")");
    private static final Pattern ISSUER = Pattern.compile("https://(" + HOST + ")/realms/safekin");
    private static final Pattern SECRET = Pattern.compile("[\\x21-\\x7E]{32,256}");

    private final boolean staging;
    private final String web;
    private final String publisher;
    private final String issuer;
    private final byte[] gateway;

    private Deployment(boolean staging, String web, String publisher, String issuer, byte[] gateway) {
        this.staging = staging;
        this.web = web;
        this.publisher = publisher;
        this.issuer = issuer;
        this.gateway = gateway;
    }

    /** Reads settings by property name. A missing mode means loopback. Rejected values are never echoed. */
    static Deployment of(UnaryOperator<String> setting) {
        String mode = setting.apply("safekin.deployment");
        String web = setting.apply("safekin.web-origin");
        String publisher = setting.apply("safekin.publisher-origin");
        String issuer = setting.apply("safekin.issuer");
        String bind = setting.apply("server.address");
        if (mode == null || mode.equals("loopback")) {
            if (!"127.0.0.1".equals(bind)
                    || !"http://127.0.0.1:4173".equals(web)
                    || !"http://127.0.0.1:18766".equals(publisher)
                    || !"http://localhost:18880/realms/safekin".equals(issuer))
                throw new IllegalStateException("Only the loopback trial has been reviewed");
            return new Deployment(false, web, publisher, issuer, null);
        }
        if (!mode.equals("staging")) throw new IllegalStateException("Unknown safekin.deployment value");
        String webHost = host(ORIGIN, web);
        String publisherHost = host(ORIGIN, publisher);
        String issuerHost = host(ISSUER, issuer);
        if (webHost.equals(publisherHost) || webHost.equals(issuerHost) || publisherHost.equals(issuerHost))
            throw rejected("separate web, API and issuer hosts");
        String secret = setting.apply("safekin.gateway-secret");
        if (secret == null || !SECRET.matcher(secret).matches())
            throw rejected("safekin.gateway-secret of 32 to 256 visible ASCII characters");
        // The gateway is the only caller, so the bind address is free. Forwarding headers from the edge
        // are never trusted and the metrics port stays on loopback.
        require(setting, "server.forward-headers-strategy", "none");
        require(setting, "management.server.address", "127.0.0.1");
        require(setting, "server.servlet.session.cookie.name", "__Host-safekin");
        require(setting, "server.servlet.session.cookie.secure", "true");
        require(setting, "server.servlet.session.cookie.http-only", "true");
        require(setting, "server.servlet.session.cookie.same-site", "lax");
        require(setting, "server.servlet.session.cookie.path", "/");
        return new Deployment(true, web, publisher, issuer, digest(secret));
    }

    private static void require(UnaryOperator<String> setting, String name, String expected) {
        if (!expected.equalsIgnoreCase(setting.apply(name))) throw rejected(name + "=" + expected);
    }

    private static String host(Pattern shape, String value) {
        var match = shape.matcher(value == null ? "" : value);
        if (!match.matches() || match.group(1).length() > 253)
            throw rejected("https DNS origins without a port");
        String host = match.group(1);
        var labels = Set.of(host.split("\\."));
        if (labels.contains("localhost") || host.endsWith(".localdomain"))
            throw rejected("public host names instead of a loopback name");
        return host;
    }

    private static IllegalStateException rejected(String expected) {
        return new IllegalStateException("Staging requires " + expected);
    }

    private static byte[] digest(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    boolean staging() {
        return staging;
    }

    String web() {
        return web;
    }

    String publisher() {
        return publisher;
    }

    String issuer() {
        return issuer;
    }

    /**
     * Loopback has no gateway. In staging exactly one header must equal the shared secret. Both sides are
     * hashed first, so the comparison time depends on neither the content nor the length.
     */
    boolean admits(HttpServletRequest request) {
        if (!staging) return true;
        var values = Collections.list(request.getHeaders(GATEWAY_HEADER));
        return values.size() == 1 && MessageDigest.isEqual(gateway, digest(values.get(0)));
    }
}
