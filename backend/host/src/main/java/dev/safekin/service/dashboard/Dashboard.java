package dev.safekin.service.dashboard;

import dev.safekin.service.access.Decision;
import dev.safekin.service.access.GrantAccess;
import dev.safekin.service.access.Terms.Scope;
import dev.safekin.service.audit.Trail;
import dev.safekin.service.history.Encrypted.*;
import dev.safekin.service.history.History;
import dev.safekin.service.identity.Identity;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class Dashboard {
    record View(UUID grant, Scope scope) {}

    record Stream(
            Identity.StreamPermit permit,
            View view,
            UUID owner,
            UUID device,
            String marker,
            Instant checkBy) {}

    record Refresh(String marker, Instant checkBy) {}

    private final Identity identity;
    private final GrantAccess grants;
    private final History history;
    private final Trail audit;

    Dashboard(Identity identity, GrantAccess grants, History history, Trail audit) {
        this.identity = identity;
        this.grants = grants;
        this.history = history;
        this.audit = audit;
    }

    Page page(View view, String cursor, int limit) {
        var actor = identity.reader();
        var decision = grants.read(actor, view.grant(), view.scope(), Decision.Use.PAGE);
        var result = history.page(decision, cursor, limit);
        audit.record(actor.id(), Trail.Event.READ_PAGE);
        decision.require(Decision.Use.PAGE);
        return result;
    }

    SharedRecord record(View view, UUID id) {
        var actor = identity.reader();
        var decision = grants.read(actor, view.grant(), view.scope(), Decision.Use.RECORD);
        var result = history.record(decision, id);
        audit.record(actor.id(), Trail.Event.READ_RECORD);
        decision.require(Decision.Use.RECORD);
        return result;
    }

    Freshness freshness(View view) {
        var actor = identity.reader();
        var decision = grants.read(actor, view.grant(), view.scope(), Decision.Use.FRESHNESS);
        var result = history.freshness(decision);
        audit.record(actor.id(), Trail.Event.CHECKED_ACCESS);
        decision.require(Decision.Use.FRESHNESS);
        return result;
    }

    Stream open(View view) {
        var actor = identity.reader();
        var d = grants.read(actor, view.grant(), view.scope(), Decision.Use.STREAM);
        String marker = history.streamMarker(d);
        audit.record(actor.id(), Trail.Event.STREAM_OPEN);
        d.require(Decision.Use.STREAM);
        return new Stream(identity.subscribe(actor), view, d.owner(), actor.device(), marker, d.recheckBy());
    }

    Refresh reconcile(Stream subscription) {
        var actor = identity.resume(subscription.permit());
        var view = subscription.view();
        var d = grants.read(actor, view.grant(), view.scope(), Decision.Use.STREAM);
        return new Refresh(history.streamMarker(d), d.recheckBy());
    }
}
