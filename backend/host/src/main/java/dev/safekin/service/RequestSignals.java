package dev.safekin.service;

import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/** Bounded local operational signals. Never send a servlet object or a throwable to a logger. */
@Component
final class RequestSignals {
    private static final String ID = RequestSignals.class.getName() + ".id";
    private final MeterRegistry registry;
    private final Clock clock;
    private final Consumer<String> sink;
    private final ThreadPoolExecutor worker;
    private final LongAdder dropped = new LongAdder();
    private final String environment;

    @Autowired
    RequestSignals(
            MeterRegistry registry, Clock clock, @Value("${safekin.deployment:loopback}") String mode) {
        this(registry, clock, LoggerFactory.getLogger("safekin.operations")::error, 64, mode);
    }

    RequestSignals(MeterRegistry registry, Clock clock, Consumer<String> sink, int capacity) {
        this(registry, clock, sink, capacity, "loopback");
    }

    private RequestSignals(
            MeterRegistry registry, Clock clock, Consumer<String> sink, int capacity, String mode) {
        // Only two fixed labels exist. A configured value never reaches the log line.
        this.environment = "staging".equals(mode) ? "staging" : "local";
        this.registry = registry;
        this.clock = clock;
        this.sink = sink;
        worker =
                new ThreadPoolExecutor(
                        1,
                        1,
                        0,
                        TimeUnit.SECONDS,
                        new ArrayBlockingQueue<>(capacity),
                        Thread.ofPlatform().daemon().name("safekin-operations").factory());
        FunctionCounter.builder("safekin.telemetry.dropped", dropped, LongAdder::doubleValue)
                .description("Unavailable local operational measurements and error events")
                .register(registry);
    }

    @PreDestroy
    void stop() {
        worker.shutdown();
        try {
            if (!worker.awaitTermination(1, TimeUnit.SECONDS)) dropped.add(worker.shutdownNow().size());
        } catch (InterruptedException interrupted) {
            dropped.add(worker.shutdownNow().size());
            Thread.currentThread().interrupt();
        }
    }

    static UUID reference(HttpServletRequest request) {
        return request.getAttribute(ID) instanceof UUID ref ? ref : UUID.randomUUID();
    }

    OncePerRequestFilter filter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(
                    HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws IOException, ServletException {
                UUID id = UUID.randomUUID();
                request.setAttribute(ID, id);
                long start = System.nanoTime();
                boolean complete = false;
                try {
                    chain.doFilter(request, response);
                    complete = true;
                } finally {
                    // For an event stream this measures initial dispatch through handoff.
                    try {
                        observe(
                                operation(request),
                                complete ? response.getStatus() : 500,
                                id,
                                System.nanoTime() - start);
                    } catch (RuntimeException ignored) {
                        dropped.increment();
                    }
                }
            }
        };
    }

    // Only known MVC templates and fixed constants can select a label. No URI or query fallback.
    private static String operation(HttpServletRequest request) {
        var match = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (!(match instanceof String pattern)) return "ingress";
        boolean deletion = "DELETE".equals(request.getMethod());
        return switch (pattern) {
            case "/api/v1/me/summary-batches", "/api/v1/me/sample-batches" -> "publish";
            case "/api/v1/me/grants/{grant}/key-envelopes" -> "deliver_keys";
            case "/api/v1/me/grants/{id}", "/dashboard/api/v1/owner/grants/{id}" ->
                    deletion ? "revoke" : "grant";
            case "/api/v1/me/upload-policy", "/dashboard/api/v1/owner/upload-policy" ->
                    deletion ? "stop_publishing" : "policy";
            case "/api/v1/me", "/dashboard/api/v1/owner/account" -> deletion ? "erase" : "account";
            case "/api/v1/me/devices/{id}", "/dashboard/api/v1/owner/devices/{id}" -> "remove_device";
            case "/api/v1/me/invitations",
                    "/api/v1/me/invitations/{id}",
                    "/dashboard/api/v1/invitations/redeem",
                    "/api/v1/me/grants/{id}/approve" ->
                    "pair";
            case "/dashboard/api/v1/grants/{grant}/events" -> "open_stream";
            case "/dashboard/api/v1/grants/{grant}/records",
                    "/dashboard/api/v1/grants/{grant}/records/{id}",
                    "/dashboard/api/v1/grants/{grant}/freshness" ->
                    "view";
            case "/api/v1/challenge",
                    "/dashboard/api/v1/challenge",
                    "/dashboard/api/v1/me",
                    "/dashboard/api/v1/activity",
                    "/dashboard/api/v1/logout",
                    "/api/v1/me/devices",
                    "/dashboard/api/v1/owner/devices" ->
                    "account";
            case "/api/v1/me/grants", "/dashboard/api/v1/grants", "/dashboard/api/v1/owner/grants" -> "grant";
            default -> "other";
        };
    }

    private static String outcome(int status) {
        if (status >= 500) return "error";
        return switch (status) {
            case 429 -> "limited";
            case 401, 403, 404 -> "denied";
            default -> status >= 400 ? "rejected" : status >= 300 ? "redirect" : "success";
        };
    }

    private void observe(String operation, int status, UUID id, long nanos) {
        try {
            Timer.builder("safekin.requests")
                    .description("Initial dispatch to response or asynchronous handoff")
                    .tags("operation", operation, "outcome", outcome(status))
                    .register(registry)
                    .record(nanos, TimeUnit.NANOSECONDS);
        } catch (RuntimeException ignored) {
            dropped.increment();
        }
        if (status < 500) return;
        // Freeze a small allowlisted event before crossing the thread boundary. A full queue rejects
        // immediately. Required security auditing stays in the request's database transaction.
        var event =
                new Incident(
                        clock.instant(),
                        environment,
                        operation,
                        id,
                        status,
                        TimeUnit.NANOSECONDS.toMillis(nanos));
        worker.execute(() -> {
            try {
                sink.accept(event.json());
            } catch (RuntimeException ignored) {
                dropped.increment();
            }
        });
    }

    private record Incident(
            Instant time, String environment, String operation, UUID requestId, int status, long durationMs) {
        String json() {
            return String.format(
                    Locale.ROOT,
                    """
                    {"time":"%s","level":"ERROR","environment":"%s","operation":"%s","requestId":"%s","status":%d,"durationMs":%d,"errorCode":"%s"}\
                    """,
                    time,
                    environment,
                    operation,
                    requestId,
                    status,
                    durationMs,
                    status == 503 ? "temporarily_unavailable" : "request_failed");
        }
    }
}
