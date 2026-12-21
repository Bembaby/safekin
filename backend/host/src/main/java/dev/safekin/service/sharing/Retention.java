package dev.safekin.service.sharing;

import dev.safekin.service.access.RetentionPolicy;
import dev.safekin.service.audit.Trail;
import dev.safekin.service.history.History;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** A single failing policy cannot hold the other owners' locks or prevent their cleanup. */
@Service
class Retention implements Runnable {
    private final RetentionPolicy policies;
    private final RetireOwner retire;
    private final MeterRegistry meters;

    Retention(RetentionPolicy policies, RetireOwner retire, MeterRegistry meters) {
        this.policies = policies;
        this.retire = retire;
        this.meters = meters;
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1H")
    @Override
    public void run() {
        UUID cursor = null;
        boolean failed = false;
        try {
            while (true) {
                var page = policies.page(cursor);
                if (page.isEmpty()) break;
                for (var owner : page) {
                    try {
                        retire.apply(owner);
                    } catch (RuntimeException failure) {
                        failed = true;
                    }
                }
                cursor = page.getLast();
            }
        } catch (RuntimeException unavailable) {
            failed = true;
        }
        // No identifiers, dates, row counts, exception messages or other request material.
        meters.counter("safekin.retention.runs", "outcome", failed ? "incomplete" : "complete").increment();
    }
}

@Service
class RetireOwner {
    private final RetentionPolicy policies;
    private final History history;
    private final Trail trail;
    private final ApplicationEventPublisher events;

    RetireOwner(RetentionPolicy policies, History history, Trail trail, ApplicationEventPublisher events) {
        this.policies = policies;
        this.history = history;
        this.trail = trail;
        this.events = events;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, timeout = 15)
    public void apply(UUID owner) {
        policies.lock(owner)
                .ifPresent(expiry -> {
                    int count = history.expire(expiry);
                    events.publishEvent(expiry);
                    if (count > 0 || expiry.retired() > 0) trail.record(owner, Trail.Event.EXPIRED);
                });
    }
}
