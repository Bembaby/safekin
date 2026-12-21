package dev.safekin.service.access;

import dev.safekin.service.Failure;
import dev.safekin.service.access.Terms.*;
import dev.safekin.service.identity.Actor;
import dev.safekin.service.identity.Identity;
import java.time.*;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The policy row serializes writes, key releases and changes to the sharing boundary. */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class PoliciesAccess {
    public record PublishingStopped(UUID owner, UUID generation) {}

    private final Policies policies;
    private final Agreements links;
    private final Identity identity;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    PoliciesAccess(
            Policies policies,
            Agreements links,
            Identity identity,
            Clock clock,
            ApplicationEventPublisher events) {
        this.policies = policies;
        this.links = links;
        this.identity = identity;
        this.clock = clock;
        this.events = events;
    }

    Policies.State publisher(Actor actor) {
        if (actor.client() != Actor.Client.PHONE) throw Failure.denied();
        policies.initialize(actor.id(), actor.device(), clock.instant());
        var p = policies.require(actor.id());
        if (!p.phone().equals(actor.device())) throw Failure.denied();
        return p;
    }

    public Policy current(Actor actor) {
        return publisher(actor).view(clock.instant());
    }

    public Decision configure(Actor actor, String etag, PolicyChange change) {
        var previous = publisher(actor);
        var now = clock.instant();
        Terms.match(etag, previous.view(now).etag());
        if (change.summaryDays() > previous.days()
                || !previous.metrics().keySet().containsAll(change.metrics())) actor.requireFresh(now);
        // Removing a metric rotates the generation. Stop first to review and restart with a clean boundary.
        if (!change.metrics().containsAll(previous.metrics().keySet())) throw Failure.conflict();
        policies.replace(previous, change, now);
        links.cancelAll(actor.id());
        return cleanup(actor, Decision.Use.TRIM, policies.require(actor.id()), null);
    }

    public Decision publish(Actor actor, UUID phone, UUID generation, int version) {
        var p = publisher(actor);
        checkDelivery(p, phone, generation, version);
        var now = clock.instant();
        return new Decision(
                actor,
                Decision.Use.PUBLISH,
                actor.id(),
                p.view(now),
                null,
                null,
                identity.phone(actor.id()).signingKey(),
                p.allowed(now),
                clock,
                now,
                end(p, actor, null, now));
    }

    void checkDelivery(Policies.State p, UUID phone, UUID generation, int version) {
        if (!p.phone().equals(phone)
                || !p.generation().equals(generation)
                || p.version() != version
                || p.days() == 0) throw Failure.conflict();
    }

    Instant end(Policies.State state, Actor actor, Grant grant, Instant now) {
        Instant deadline =
                Collections.min(List.of(now.plusSeconds(60), actor.deadline(), state.midnight(now)));
        return grant != null && grant.expiresAt().isBefore(deadline) ? grant.expiresAt() : deadline;
    }

    Decision cleanup(Actor actor, Decision.Use use, Policies.State p, UUID grant) {
        Instant now = clock.instant();
        return new Decision(
                actor,
                use,
                p.owner(),
                p.view(now),
                null,
                grant,
                null,
                p.allowed(now),
                clock,
                now,
                actor.deadline());
    }

    public Optional<Decision> beginStop(Actor actor) {
        var p = policies.lock(actor.id());
        if (p == null || p.days() == 0) return Optional.empty();
        links.cancelAll(actor.id());
        for (UUID id : links.outgoing(actor.id())) {
            links.invalidate(actor.id(), id, clock.instant());
            links.unbind(actor.id(), id);
        }
        return Optional.of(cleanup(actor, Decision.Use.ERASE, p, null));
    }

    public void finishStop(Decision decision) {
        decision.require(Decision.Use.ERASE);
        var p = policies.require(decision.owner());
        if (!p.generation().equals(decision.policy().generation())) throw Failure.conflict();
        events.publishEvent(new PublishingStopped(p.owner(), p.generation()));
        policies.stop(p, clock.instant());
    }
}
