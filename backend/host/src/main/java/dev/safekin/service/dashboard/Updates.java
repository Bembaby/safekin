package dev.safekin.service.dashboard;

import dev.safekin.service.Failure;
import dev.safekin.service.history.Encrypted.Changed;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** A hint carries no identifiers, reason or data. No database resource lives as long as the stream. */
@Component
final class Updates {
    private final Set<Connection> connections = ConcurrentHashMap.newKeySet();
    private final Dashboard dashboard;
    private final Clock clock;

    Updates(Dashboard dashboard, Clock clock) {
        this.dashboard = dashboard;
        this.clock = clock;
    }

    synchronized SseEmitter start(Dashboard.Stream stream) {
        for (var old : connections) if (stream.permit().replaces(old.source.permit())) old.close();
        if (connections.size() >= 64
                || connections.stream().filter(c -> c.source.device().equals(stream.device())).count() >= 4)
            throw Failure.limited();
        var c = new Connection(stream);
        connections.add(c);
        c.emitter.onCompletion(c::forget);
        c.emitter.onTimeout(c::close);
        c.emitter.onError(ignored -> c.forget());
        try {
            c.emitter.send(SseEmitter.event().comment("connected"));
        } catch (IOException failed) {
            c.forget();
            throw Failure.busy();
        }
        return c.emitter;
    }

    @TransactionalEventListener
    void committed(Changed change) {
        for (var c : connections) if (c.source.owner().equals(change.owner())) c.dirty.set(true);
    }

    @Scheduled(fixedDelay = 500)
    void reconcile() {
        var now = clock.instant();
        for (var c : connections) {
            if (!now.isBefore(c.checkBy)) {
                c.close();
                continue;
            }
            if (!c.dirty.get() && now.isBefore(c.next)) continue;
            if (c.writing.compareAndSet(false, true))
                Thread.ofVirtual().name("family-hint").start(c::refresh);
        }
    }

    private final class Connection {
        final SseEmitter emitter = new SseEmitter(180_000L);
        final Dashboard.Stream source;
        final AtomicBoolean writing = new AtomicBoolean();
        final AtomicBoolean dirty = new AtomicBoolean(true);
        volatile Instant next = Instant.EPOCH;
        volatile Instant checkBy;
        String marker;

        Connection(Dashboard.Stream source) {
            this.source = source;
            this.marker = source.marker();
            this.checkBy = source.checkBy();
        }

        void refresh() {
            try {
                dirty.set(false);
                var result = dashboard.reconcile(source);
                Instant now = clock.instant();
                if (!connections.contains(this) || !now.isBefore(result.checkBy())) {
                    close();
                    return;
                }
                checkBy = result.checkBy();
                if (!result.marker().equals(marker)) {
                    emitter.send(SseEmitter.event().name("refresh").data("{}"));
                    marker = result.marker();
                } else if (!now.isBefore(next)) {
                    emitter.send(SseEmitter.event().comment("alive"));
                }
                next = now.plusSeconds(12);
            } catch (IOException transport) {
                forget();
            } catch (RuntimeException ended) {
                close();
            } finally {
                writing.set(false);
            }
        }

        void close() {
            if (connections.remove(this)) emitter.complete();
        }

        void forget() {
            connections.remove(this);
        }
    }
}
