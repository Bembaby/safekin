package dev.safekin.service;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Collections;
import java.util.Set;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Accepts only the two origins of the validated deployment. In staging the gateway secret is checked before
 * anything else, so a caller that bypasses the gateway learns nothing about the protected routes.
 */
final class OriginGuard extends OncePerRequestFilter {
    private static final JsonMapper STRICT =
            JsonMapper.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .build();
    private static final int MAX = 262144;
    private final Deployment deployment;
    private final String webOrigin;
    private final String mobileOrigin;
    private final Clock clock;

    OriginGuard(Deployment deployment, Clock clock) {
        this.deployment = deployment;
        this.webOrigin = deployment.web();
        this.mobileOrigin = deployment.publisher();
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest r, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        // The chain matcher already sends such a request to the unknown path chain. This second check
        // keeps the rule in force if the chains are ever rearranged.
        if (!deployment.admits(r)) {
            Failure.concealed().write(r, response);
            return;
        }
        response.setHeader("Cache-Control", "private, no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader(
                "Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'; base-uri 'none'");
        try {
            check(r);
            if (r.getRequestURI().startsWith("/dashboard/oidc/")) {
                chain.doFilter(r, response);
                return;
            }
            byte[] body = r.getInputStream().readNBytes(MAX + 1);
            if (body.length > MAX) throw Failure.large();
            if (r.getContentType() != null
                    && !r.getContentType().matches("(?i)application/json(; *charset=utf-8)?"))
                throw Failure.media();
            if (body.length > 0) {
                if (!Set.of("PUT", "POST").contains(r.getMethod())) throw Failure.malformed();
                if (r.getContentType() == null) throw Failure.media();
                if (r.getRequestURI().endsWith("/logout") || r.getRequestURI().endsWith("/activity"))
                    throw Failure.malformed();
                try {
                    var text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body));
                    var root = STRICT.readTree(text.toString());
                    if (root == null || !root.isObject()) throw Failure.malformed();
                    validate(root, 0);
                } catch (CharacterCodingException | tools.jackson.core.JacksonException ex) {
                    throw Failure.malformed();
                }
            }
            r.setAttribute("safekin.digest", Bytes.digest(body));
            chain.doFilter(new ReplayableBody(r, body), response);
        } catch (Failure blocked) {
            blocked.write(r, response);
        }
    }

    // Keep alternate JSON forms from being coerced into a different signed operation.
    private static void validate(JsonNode value, int depth) {
        if (depth > 6 || value.isNull() || value.isFloatingPointNumber()) throw Failure.malformed();
        if (value.isArray()) {
            for (var item : value) validate(item, depth + 1);
        } else if (value.isObject()) {
            for (var field : value.properties()) {
                String name = field.getKey();
                var child = field.getValue();
                if (child.isArray() && !Set.of("entries", "metrics", "scopes").contains(name))
                    throw Failure.malformed();
                if (name.endsWith("Id")
                        && (!child.isString()
                                || !child.asString()
                                        .matches("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")))
                    throw Failure.malformed();
                if ("expiresAt".equals(name) && !child.isString()) throw Failure.malformed();
                validate(child, depth + 1);
            }
        }
    }

    private void check(HttpServletRequest r) {
        String path = r.getRequestURI();
        boolean mobile = path.startsWith("/api/v1/");
        boolean auth =
                path.equals("/dashboard/oidc/authorization/keycloak")
                        || path.equals("/dashboard/oidc/callback");
        if (!mobile && !auth && !path.startsWith("/dashboard/api/v1/")) throw Failure.concealed();
        if (!Set.of("GET", "POST", "PUT", "DELETE").contains(r.getMethod())
                || (auth && !"GET".equals(r.getMethod()))) throw Failure.denied();
        if (r.getContentLengthLong() > MAX) throw Failure.large();
        if (r.getHeader("Content-Encoding") != null || r.getHeader("X-HTTP-Method-Override") != null)
            throw Failure.media();
        String host = URI.create(mobile ? mobileOrigin : webOrigin).getRawAuthority();
        if (!host.equals(r.getHeader("Host"))) throw Failure.denied();
        for (String header :
                Set.of(
                        "Authorization",
                        "X-Device-Proof",
                        "If-Match",
                        "X-CSRF-TOKEN",
                        "Origin",
                        "Content-Type",
                        "Sec-Fetch-Site"))
            if (Collections.list(r.getHeaders(header)).size() > 1) throw Failure.malformed();
        if (mobile) {
            if (r.getHeader("Cookie") != null || r.getHeader("Origin") != null) throw Failure.denied();
        } else {
            if (r.getHeader("Authorization") != null) throw Failure.denied();
            if (!auth
                    && (!"GET".equals(r.getMethod()) || r.getHeader("Origin") != null)
                    && !webOrigin.equals(r.getHeader("Origin"))) throw Failure.denied();
            // Cookies ignore ports and SameSite=Lax admits sibling hosts, so a same-site page could
            // otherwise spend a signed-in viewer's challenges with an image tag. Only the app itself
            // calls these routes. A client that sends no fetch metadata still needs the cookie.
            String site = r.getHeader("Sec-Fetch-Site");
            if (!auth && site != null && !"same-origin".equals(site)) throw Failure.denied();
            if (!auth) SessionLimits.check(r, clock.instant());
        }
        if (auth && r.getParameterMap().values().stream().anyMatch(v -> v.length != 1))
            throw Failure.malformed();
        if (auth && path.endsWith("/keycloak") && r.getQueryString() != null) throw Failure.malformed();
        if (!auth && r.getQueryString() != null) {
            if (!path.startsWith("/dashboard/api/v1/grants/") || r.getQueryString().length() > 500)
                throw Failure.malformed();
            Set<String> fields =
                    path.endsWith("/records")
                            ? Set.of("metric", "kind", "from", "to", "limit", "cursor")
                            : Set.of("metric", "kind", "from", "to");
            if (r.getParameterMap().entrySet().stream()
                    .anyMatch(e ->
                            !fields.contains(e.getKey())
                                    || e.getValue().length != 1
                                    || e.getValue()[0].isBlank())) throw Failure.malformed();
        }
    }

    private static final class ReplayableBody extends HttpServletRequestWrapper {
        private final byte[] body;

        ReplayableBody(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return in.read();
                }

                @Override
                public int read(byte[] b, int offset, int len) {
                    return in.read(b, offset, len);
                }

                @Override
                public boolean isFinished() {
                    return in.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException();
                }
            };
        }
    }
}
