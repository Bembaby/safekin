package dev.safekin.service.sharing;

import dev.safekin.service.access.GrantAccess;
import dev.safekin.service.access.PoliciesAccess;
import dev.safekin.service.access.Terms.*;
import dev.safekin.service.audit.Trail;
import dev.safekin.service.history.History;
import dev.safekin.service.identity.Actor;
import dev.safekin.service.identity.Identity;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class FamilyService {
    record Erasure(Instant disabledAt, boolean liveDataRemoved) {}

    private final Identity identity;
    private final PoliciesAccess policy;
    private final GrantAccess grants;
    private final History history;
    private final Trail trail;
    private final Clock clock;

    FamilyService(
            Identity identity,
            PoliciesAccess policy,
            GrantAccess grants,
            History history,
            Trail trail,
            Clock clock) {
        this.identity = identity;
        this.policy = policy;
        this.grants = grants;
        this.history = history;
        this.trail = trail;
        this.clock = clock;
    }

    Policy current() {
        return policy.current(identity.publisher());
    }

    Policy configure(String etag, PolicyChange change) {
        var actor = identity.publisher();
        var updated = policy.configure(actor, etag, change);
        history.trim(updated);
        trail.record(actor.id(), Trail.Event.POLICY_CHANGED);
        return updated.policy();
    }

    Invitation invite(InviteRequest change) {
        var actor = identity.publisher();
        var invitation = grants.invite(actor, change);
        trail.record(actor.id(), Trail.Event.INVITED);
        return invitation;
    }

    List<Invitation> invitations() {
        return grants.invitations(identity.publisher());
    }

    void cancel(UUID id) {
        var actor = identity.publisher();
        grants.cancel(actor, id);
        trail.record(actor.id(), Trail.Event.CANCELLED);
    }

    Grant redeem(FamilyController.Redeem request) {
        var actor = identity.bindBrowser(request.deviceId(), request.proofKey(), request.wrappingKey());
        var grant = grants.redeem(actor, request.code());
        trail.record(actor.id(), Trail.Event.REDEEMED);
        return grant;
    }

    List<Grant> outgoing() {
        return grants.list(identity.owner(), false);
    }

    List<Grant> incoming() {
        return grants.list(identity.browserSession(), true);
    }

    Grant outgoing(UUID id) {
        return grants.outgoing(identity.publisher(), id);
    }

    Grant approve(UUID id, Confirm request) {
        var actor = identity.publisher();
        var approved = grants.approve(actor, id, request);
        trail.record(actor.id(), Trail.Event.APPROVED);
        return approved;
    }

    Grant narrow(UUID id, String etag, Narrow request) {
        var actor = identity.publisher();
        history.removeWraps(grants.beforeNarrow(actor, id, etag, request));
        var result = grants.finishNarrow(actor, id, etag, request);
        trail.record(actor.id(), Trail.Event.RESTRICTED);
        return result;
    }

    void revoke(UUID id) {
        var actor = identity.owner();
        grants.revoke(actor, id)
                .ifPresent(d -> {
                    history.removeWraps(d);
                    grants.unbind(d);
                    trail.record(actor.id(), Trail.Event.REVOKED);
                });
    }

    private void stop(Actor actor) {
        policy.beginStop(actor)
                .ifPresent(d -> {
                    history.erase(d);
                    policy.finishStop(d);
                    trail.record(actor.id(), Trail.Event.PUBLISHING_STOPPED);
                });
    }

    Erasure stop() {
        stop(identity.owner());
        return new Erasure(clock.instant(), true);
    }

    Erasure delete() {
        var actor = identity.owner();
        actor.requireFresh(clock.instant());
        stop(actor);
        grants.retireIncoming(actor, null);
        identity.close(actor);
        return new Erasure(clock.instant(), true);
    }

    void disable(UUID device) {
        var actor = identity.owner();
        actor.requireFresh(clock.instant());
        var found = identity.registered(actor).stream().filter(d -> device.equals(d.deviceId())).findFirst();
        if (found.isEmpty()) return;
        if ("phone".equals(found.get().type())) stop(actor);
        else grants.retireIncoming(actor, device);
        identity.disable(actor, device);
    }
}
