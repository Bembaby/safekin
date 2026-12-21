package dev.safekin.service.access;

import dev.safekin.service.Bytes;
import dev.safekin.service.Failure;
import dev.safekin.service.access.Terms.*;
import dev.safekin.service.identity.Actor;
import dev.safekin.service.identity.Identity;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class GrantAccess {
    private final Policies policies;
    private final PoliciesAccess access;
    private final Agreements links;
    private final Identity identity;
    private final Clock clock;
    private final String host;

    GrantAccess(
            Policies policies,
            PoliciesAccess access,
            Agreements links,
            Identity identity,
            Clock clock,
            @Value("${safekin.publisher-origin}") String host) {
        this.policies = policies;
        this.access = access;
        this.links = links;
        this.identity = identity;
        this.clock = clock;
        this.host = host;
    }

    private void validate(Policies.State p, List<Scope> scopes, Instant expires, Instant now) {
        if (p.days() == 0
                || !expires.isAfter(now)
                || expires.isAfter(now.plus(30, ChronoUnit.DAYS))
                || expires.getNano() != 0
                || scopes.stream().map(Scope::metric).distinct().count() != scopes.size())
            throw Failure.invalid();
        for (var scope : scopes) {
            var floor = p.metrics().get(scope.metric());
            if (floor == null
                    || !"summary".equals(scope.kind())
                    || scope.from().isBefore(Terms.later(floor, p.oldest(now)))
                    || scope.to().isBefore(scope.from())
                    || scope.to().isAfter(expires.atZone(ZoneId.of(p.zone())).toLocalDate()))
                throw Failure.invalid();
        }
    }

    public Invitation invite(Actor actor, InviteRequest request) {
        var p = access.publisher(actor);
        var now = clock.instant();
        if (request.policyVersion() != p.version()) throw Failure.conflict();
        validate(p, request.scopes(), request.expiresAt(), now);
        links.retire(actor.id(), now);
        if (links.outgoing(actor.id()).size()
                        + links.invitations(actor.id(), now).stream()
                                .filter(v -> "open".equals(v.state()))
                                .count()
                >= 32) throw Failure.limited();
        return links.invite(actor.id(), request, now);
    }

    public List<Invitation> invitations(Actor actor) {
        return links.invitations(actor.id(), clock.instant());
    }

    public void cancel(Actor actor, UUID invitation) {
        access.publisher(actor);
        links.cancel(actor.id(), invitation);
    }

    public Grant redeem(Actor actor, String code) {
        if (actor.client() != Actor.Client.BROWSER) throw Failure.denied();
        String hash = Bytes.digest(code);
        policies.context("invitation", hash);
        var proposal = links.resolve(hash, clock.instant());
        if (actor.id().equals(proposal.owner())) throw Failure.concealed();
        var p = policies.require(proposal.owner());
        Instant now = clock.instant();
        if (proposal.policyVersion() != p.version() || !proposal.grantExpiry().isAfter(now))
            throw Failure.concealed();
        if (links.incoming(actor.id(), null).size() >= 32) throw Failure.limited();
        validate(p, proposal.scopes(), proposal.grantExpiry(), now);
        UUID grant = links.consume(proposal, actor.id(), actor.device(), now);
        return view(actor, p, links.find(grant));
    }

    private Grant view(Actor actor, Policies.State p, Agreements.Link g) {
        Instant now = clock.instant();
        if (g == null
                || !g.live(now)
                || !g.owner().equals(p.owner())
                || p.days() == 0
                || !(actor.id().equals(g.owner()) || actor.id().equals(g.recipient())))
            throw Failure.concealed();
        policies.context("recipient", g.recipient());
        var browser = identity.browser(g.recipient(), g.browser());
        var phone = identity.phone(p.owner());
        if (!phone.id().equals(p.phone())) throw Failure.concealed();
        return new Grant(
                g.id(),
                p.owner(),
                g.recipient(),
                p.generation(),
                p.phone(),
                phone.signingKey(),
                browser.id(),
                browser.proofKey(),
                browser.wrappingKey(),
                links.scopes(g),
                p.zone(),
                g.expiry(),
                g.version(),
                g.state(),
                Terms.NOTICE,
                p.oldest(now),
                p.today(now).minusDays(1));
    }

    public Grant outgoing(Actor actor, UUID id) {
        var p = access.publisher(actor);
        return view(actor, p, links.find(id));
    }

    public List<Grant> list(Actor actor, boolean incoming) {
        if (incoming && actor.client() != Actor.Client.BROWSER) throw Failure.denied();
        var ids = incoming ? links.incoming(actor.id(), null) : links.outgoing(actor.id());
        var result = new ArrayList<Grant>();
        for (var id : ids) {
            var link = links.find(id);
            if (link == null || !link.live(clock.instant())) continue;
            var p = policies.require(link.owner());
            var locked = links.find(id);
            if (locked != null && locked.live(clock.instant())) result.add(view(actor, p, locked));
        }
        return List.copyOf(result);
    }

    public Grant approve(Actor actor, UUID id, Confirm request) {
        var p = access.publisher(actor);
        var link = links.find(id);
        var selected = view(actor, p, link);
        Instant now = clock.instant();
        actor.requireFresh(now);
        if (!"pending".equals(selected.state())
                || selected.version() != request.version()
                || !selected.recipientId().equals(request.recipientId())
                || !selected.deviceId().equals(request.deviceId())
                || !Bytes.equal(selected.pairingDigest(host), request.pairingDigest()))
            throw Failure.conflict();
        validate(p, selected.scopes(), selected.expiresAt(), now);
        links.approve(link, now);
        return view(actor, p, links.find(id));
    }

    public Decision beforeNarrow(Actor actor, UUID id, String etag, Narrow change) {
        var p = access.publisher(actor);
        var current = view(actor, p, links.find(id));
        Terms.match(etag, current.etag());
        validate(p, change.scopes(), change.expiresAt(), clock.instant());
        if (!"active".equals(current.state())
                || change.expiresAt().isAfter(current.expiresAt())
                || change.scopes().stream()
                        .anyMatch(s -> current.scopes().stream().noneMatch(old -> old.contains(s))))
            throw Failure.invalid();
        return access.cleanup(actor, Decision.Use.REVOKE, p, id);
    }

    public Grant finishNarrow(Actor actor, UUID id, String etag, Narrow change) {
        beforeNarrow(actor, id, etag, change);
        links.narrow(links.find(id), change, clock.instant());
        return outgoing(actor, id);
    }

    public Optional<Decision> revoke(Actor actor, UUID grant) {
        var p = policies.lock(actor.id());
        var found = links.find(grant);
        if (p == null || found == null || !found.owner().equals(actor.id())) return Optional.empty();
        links.invalidate(actor.id(), grant, clock.instant());
        return Optional.of(access.cleanup(actor, Decision.Use.REVOKE, p, grant));
    }

    public void unbind(Decision withdrawal) {
        withdrawal.require(Decision.Use.REVOKE);
        links.unbind(withdrawal.owner(), withdrawal.grantId());
    }

    public void retireIncoming(Actor actor, UUID device) {
        for (var id : links.incoming(actor.id(), device)) {
            var initial = links.find(id);
            if (initial == null) continue;
            policies.require(initial.owner());
            var latest = links.find(id);
            if (latest == null
                    || !actor.id().equals(latest.recipient())
                    || (device != null && !device.equals(latest.browser()))) continue;
            links.invalidate(latest.owner(), id, clock.instant());
            // Deleting the exact binding cascades through the composite FK to that browser's wraps only.
            links.unbind(latest.owner(), id);
        }
    }

    public Decision wrap(
            Actor actor,
            UUID phone,
            UUID generation,
            int version,
            UUID grant,
            int grantVersion,
            UUID device) {
        var p = access.publisher(actor);
        access.checkDelivery(p, phone, generation, version);
        var current = view(actor, p, links.find(grant));
        if (!"active".equals(current.state())
                || !device.equals(current.deviceId())
                || grantVersion != current.version()) throw Failure.concealed();
        Instant now = clock.instant();
        return new Decision(
                actor,
                Decision.Use.WRAP,
                p.owner(),
                p.view(now),
                current,
                grant,
                current.phoneSigning(),
                effective(p, current, now),
                clock,
                now,
                access.end(p, actor, current, now));
    }

    private List<Scope> effective(Policies.State p, Grant grant, Instant now) {
        List<Scope> coverage = new ArrayList<>();
        for (var scope : grant.scopes())
            for (var bound : p.allowed(now))
                if (bound.metric().equals(scope.metric()) && bound.kind().equals(scope.kind())) {
                    var from = Terms.later(scope.from(), bound.from());
                    var to = Terms.earlier(scope.to(), bound.to());
                    if (!to.isBefore(from)) coverage.add(new Scope(scope.metric(), scope.kind(), from, to));
                }
        return coverage;
    }

    public Decision read(Actor actor, UUID grant, Scope filter, Decision.Use use) {
        if (actor.client() != Actor.Client.BROWSER
                || !Set.of(
                                Decision.Use.PAGE,
                                Decision.Use.RECORD,
                                Decision.Use.FRESHNESS,
                                Decision.Use.STREAM)
                        .contains(use)) throw Failure.denied();
        var initial = links.find(grant);
        if (initial == null
                || !actor.id().equals(initial.recipient())
                || !actor.device().equals(initial.browser())) throw Failure.concealed();
        var p = policies.require(initial.owner());
        var current = view(actor, p, links.find(grant));
        var now = clock.instant();
        if (!"active".equals(current.state())
                || !actor.device().equals(current.deviceId())
                || filter.to().isBefore(filter.from())
                || effective(p, current, now).stream().noneMatch(s -> s.contains(filter)))
            throw Failure.concealed();
        policies.context("device", actor.device());
        policies.context("generation", p.generation());
        policies.context("grant", grant);
        policies.context("grant_version", current.version());
        policies.context("local_day", p.today(now));
        policies.context("first", filter.from());
        policies.context("last", filter.to());
        policies.context("metric", filter.metric());
        return new Decision(
                actor,
                use,
                p.owner(),
                p.view(now),
                current,
                grant,
                current.phoneSigning(),
                List.of(filter),
                clock,
                now,
                access.end(p, actor, current, now));
    }
}
