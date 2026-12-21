package dev.safekin.service;

import static org.assertj.core.api.Assertions.*;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.ServletException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;
import tools.jackson.databind.json.JsonMapper;

class RequestSignalsTest {
    private static final String MARKER = "fictional-private-marker";
    private static final String WITHDRAW = "/api/v1/me/grants/{id}";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-15T11:00:00Z"), ZoneOffset.UTC);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final ArrayBlockingQueue<String> captured = new ArrayBlockingQueue<>(4);
    private RequestSignals signals = new RequestSignals(meters, CLOCK, captured::add, 4);

    @AfterEach
    void close() {
        signals.stop();
        meters.close();
    }

    private MockHttpServletRequest request() {
        var req = new MockHttpServletRequest("DELETE", "/api/v1/me/grants/" + MARKER);
        req.setQueryString("from=" + MARKER);
        req.addHeader("X-Request-ID", MARKER);
        req.addHeader("X-Device-Proof", MARKER);
        req.addHeader("Authorization", "Bearer " + MARKER);
        req.addHeader("Cookie", "test=" + MARKER);
        req.setContent(MARKER.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return req;
    }

    private MockHttpServletResponse failed(String pattern) throws Exception {
        var req = request();
        var reply = new MockHttpServletResponse();
        signals.filter()
                .doFilter(
                        req,
                        reply,
                        (r, s) -> {
                            req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, pattern);
                            Failure.busy().write(req, reply);
                        });
        return reply;
    }

    private double dropped() {
        return meters.get("safekin.telemetry.dropped").functionCounter().count();
    }

    @Test
    void failureAndEventShareOneRandomReferenceButNoRequestData() throws Exception {
        var json = JsonMapper.builder().build();
        var reply = failed(WITHDRAW);
        var body = json.readTree(reply.getContentAsString());
        String id = body.get("requestId").asString();
        assertThat(UUID.fromString(id).version()).isEqualTo(4);
        assertThat(reply.getStatus()).isEqualTo(503);
        assertThat(reply.getHeader("Retry-After")).isEqualTo("60");
        var line = captured.poll(3, TimeUnit.SECONDS);
        assertThat(line).isNotNull().doesNotContain(MARKER, "Bearer", "/api/", "\n", "\r");
        var event = json.readTree(line);
        assertThat(event.properties().stream().map(java.util.Map.Entry::getKey))
                .containsExactlyInAnyOrder(
                        "time",
                        "environment",
                        "level",
                        "operation",
                        "requestId",
                        "status",
                        "durationMs",
                        "errorCode");
        assertThat(event.get("requestId").asString()).isEqualTo(id);
        assertThat(event.get("time").asString()).isEqualTo(CLOCK.instant().toString());
        assertThat(event.get("status").asInt()).isEqualTo(503);
        assertThat(event.get("operation").asString()).isEqualTo("revoke");
        assertThat(event.get("errorCode").asString()).isEqualTo(body.get("code").asString());
        assertThat(event.get("durationMs").asLong()).isNotNegative();
        failed(MARKER);
        var unknown = captured.poll(3, TimeUnit.SECONDS);
        assertThat(unknown).doesNotContain(id, MARKER);
        assertThat(json.readTree(unknown).get("operation").asString()).isEqualTo("other");
        for (var timer : meters.find("safekin.requests").timers()) {
            assertThat(timer.getId().getTags())
                    .extracting(io.micrometer.core.instrument.Tag::getKey)
                    .containsExactlyInAnyOrder("operation", "outcome");
            assertThat(timer.getId().toString()).doesNotContain(id, MARKER);
        }
        assertThat(dropped()).isZero();
    }

    @Test
    void countDenialsAndNormalDispatchWithoutLoggingAnIdentifier() throws Exception {
        int[] statuses = {204, 302, 400, 401, 403, 404, 429};
        for (int code : statuses) {
            var response = new MockHttpServletResponse();
            signals.filter().doFilter(request(), response, (r, s) -> response.setStatus(code));
            assertThat(response.getStatus()).isEqualTo(code);
        }
        assertThat(meters.find("safekin.requests").timers()).hasSize(5);
        assertThat(
                        meters.get("safekin.requests")
                                .tags("operation", "ingress", "outcome", "denied")
                                .timer()
                                .count())
                .isEqualTo(3);
        assertThat(captured).isEmpty();
        assertThat(dropped()).isZero();
    }

    @Test
    void aBlockedOrFailingSinkDoesNotDelayWithdrawalOrChangeItsResponse() throws Exception {
        signals.stop();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var both = new CountDownLatch(2);
        // Give this separate sink a fresh registry so the dropped counter has a single owner.
        var fresh = new SimpleMeterRegistry();
        try {
            var blocked =
                    new RequestSignals(
                            fresh,
                            CLOCK,
                            message -> {
                                entered.countDown();
                                try {
                                    if (!release.await(5, TimeUnit.SECONDS))
                                        throw new IllegalStateException("blocked");
                                } catch (InterruptedException ex) {
                                    Thread.currentThread().interrupt();
                                } finally {
                                    both.countDown();
                                }
                                throw new IllegalStateException(MARKER);
                            },
                            1);
            signals = blocked;
            try {
                assertThat(failed(WITHDRAW).getStatus()).isEqualTo(503);
                assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
                assertThat(failed(WITHDRAW).getStatus()).isEqualTo(503);
                assertThat(failed(WITHDRAW).getStatus()).isEqualTo(503);
                var counter = fresh.get("safekin.telemetry.dropped").functionCounter();
                assertThat(counter.count()).isOne();
                var response = new MockHttpServletResponse();
                blocked.filter().doFilter(request(), response, (r, s) -> response.setStatus(204));
                assertThat(response.getStatus()).isEqualTo(204);
                release.countDown();
                assertThat(both.await(2, TimeUnit.SECONDS)).isTrue();
                blocked.stop();
                assertThat(counter.count()).isEqualTo(3);
            } finally {
                release.countDown();
                blocked.stop();
            }
        } finally {
            fresh.close();
        }
    }

    @Test
    void brokenMetricsAndAnExceptionalDispatchDoNotExposeExceptionText() throws Exception {
        signals.stop();
        var fresh = new SimpleMeterRegistry();
        try {
            fresh.config()
                    .meterFilter(
                            new MeterFilter() {
                                @Override
                                public Meter.Id map(Meter.Id id) {
                                    if (id.getName().equals("safekin.requests"))
                                        throw new IllegalStateException(MARKER);
                                    return id;
                                }
                            });
            signals = new RequestSignals(fresh, CLOCK, captured::add, 4);
            var thrown = new ServletException(MARKER);
            assertThatThrownBy(() ->
                            signals.filter()
                                    .doFilter(
                                            request(),
                                            new MockHttpServletResponse(),
                                            (r, s) -> {
                                                throw thrown;
                                            }))
                    .isSameAs(thrown);
            var line = captured.poll(3, TimeUnit.SECONDS);
            assertThat(line).contains("request_failed").doesNotContain(MARKER, "ServletException");
            assertThat(fresh.get("safekin.telemetry.dropped").functionCounter().count()).isOne();
        } finally {
            signals.stop();
            fresh.close();
        }
    }
}
