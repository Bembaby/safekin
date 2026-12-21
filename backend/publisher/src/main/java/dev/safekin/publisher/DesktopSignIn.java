package dev.safekin.publisher;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.safekin.client.Login;
import dev.safekin.client.TrialSender;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Only the local browser gets the authorization request. It never appears on the command line. */
final class DesktopSignIn implements AutoCloseable {
    private static final String ADDRESS = "127.0.0.1:18882";
    static final String START = "http://" + ADDRESS + "/start";
    private final HttpServer callback;
    private final ArrayBlockingQueue<URI> received = new ArrayBlockingQueue<>(1);
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean accepted = new AtomicBoolean();
    private final Login login;
    private final TrialSender sender;

    DesktopSignIn(TrialSender sender) throws IOException {
        this.sender = sender;
        login = sender.begin(Login.Callback.DESKTOP);
        callback = HttpServer.create(new InetSocketAddress("127.0.0.1", 18882), 1);
        callback.createContext("/", this::dispatch);
        callback.start();
    }

    static boolean validRequest(String method, Headers headers, URI target) {
        return "GET".equals(method)
                && !target.isAbsolute()
                && target.getRawAuthority() == null
                && target.getRawFragment() == null
                && List.of(ADDRESS).equals(headers.get("Host"))
                && !headers.containsKey("Origin")
                && !headers.containsKey("Transfer-Encoding")
                && (!headers.containsKey("Content-Length")
                        || List.of("0").equals(headers.get("Content-Length")));
    }

    static boolean browserStart(Headers headers, URI target) {
        return "/start".equals(target.toASCIIString())
                && !headers.containsKey("Referer")
                && (!headers.containsKey("Sec-Fetch-Site")
                        || List.of("none").equals(headers.get("Sec-Fetch-Site")))
                && (!headers.containsKey("Sec-Fetch-Dest")
                        || List.of("document").equals(headers.get("Sec-Fetch-Dest")));
    }

    private void dispatch(HttpExchange exchange) throws IOException {
        try (exchange) {
            var reply = exchange.getResponseHeaders();
            reply.set("Content-Type", "text/plain; charset=utf-8");
            reply.set("Cache-Control", "no-store");
            reply.set("Referrer-Policy", "no-referrer");
            reply.set("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
            reply.set("X-Content-Type-Options", "nosniff");
            var headers = exchange.getRequestHeaders();
            var requested = exchange.getRequestURI();
            boolean valid = validRequest(exchange.getRequestMethod(), headers, requested);
            if (valid && browserStart(headers, requested) && started.compareAndSet(false, true)) {
                reply.set("Location", login.authorization().toASCIIString());
                exchange.sendResponseHeaders(302, -1);
                return;
            }
            URI redirect =
                    valid
                                    && started.get()
                                    && "/authorize".equals(requested.getRawPath())
                                    && requested.getRawQuery() != null
                                    && requested.getRawQuery().length() <= 3072
                            ? URI.create("http://" + ADDRESS + requested.toASCIIString())
                            : null;
            boolean verified =
                    redirect != null && login.matches(redirect) && accepted.compareAndSet(false, true);
            var message =
                    (verified
                                    ? "Return to the SafeKin test sender to check the sign-in. You can close this wearer window."
                                    : "Request rejected.")
                            .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(verified ? 200 : 400, message.length);
            try {
                exchange.getResponseBody().write(message);
            } finally {
                if (verified) received.offer(redirect);
            }
        }
    }

    void complete() throws Exception {
        URI response = received.poll(180, TimeUnit.SECONDS);
        if (response == null) throw new IOException("Sign-in expired");
        sender.complete(login, response);
    }

    @Override
    public void close() {
        callback.stop(0);
    }
}
