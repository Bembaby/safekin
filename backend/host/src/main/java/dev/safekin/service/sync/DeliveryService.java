package dev.safekin.service.sync;

import dev.safekin.service.Bytes;
import dev.safekin.service.Failure;
import dev.safekin.service.access.GrantAccess;
import dev.safekin.service.access.PoliciesAccess;
import dev.safekin.service.audit.Trail;
import dev.safekin.service.history.History;
import dev.safekin.service.identity.Identity;
import dev.safekin.service.sync.Delivery.*;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class DeliveryService {
    private final Identity identity;
    private final PoliciesAccess policies;
    private final GrantAccess grants;
    private final History history;
    private final Receipts receipts;
    private final Trail audit;
    private final Clock clock;

    DeliveryService(
            Identity identity,
            PoliciesAccess policies,
            GrantAccess grants,
            History history,
            Receipts receipts,
            Trail audit,
            Clock clock) {
        this.identity = identity;
        this.policies = policies;
        this.grants = grants;
        this.history = history;
        this.receipts = receipts;
        this.audit = audit;
        this.clock = clock;
    }

    Receipt publish(Summary request, String rawHash) {
        var actor = identity.publisher();
        var d = policies.publish(actor, request.phoneId(), request.generation(), request.policyVersion());
        var digest = Bytes.digest("summary\n" + rawHash);
        var previous = receipts.previous(d, request.deliveryId(), digest);
        if (previous != null) {
            history.checkEntries(d, request.entries());
            return previous;
        }
        var values = history.publish(d, request.entries());
        var receipt = Receipt.from(request.deliveryId(), values, clock.instant());
        receipts.save(d, digest, receipt);
        audit.record(actor.id(), Trail.Event.RECORDS_ACCEPTED);
        return receipt;
    }

    Receipt deliver(UUID grant, Keys request, String rawHash) {
        var actor = identity.publisher();
        var d =
                grants.wrap(
                        actor,
                        request.phoneId(),
                        request.generation(),
                        request.policyVersion(),
                        grant,
                        request.grantVersion(),
                        request.deviceId());
        var digest = Bytes.digest("keys\n" + grant + "\n" + rawHash);
        var previous = receipts.previous(d, request.deliveryId(), digest);
        if (previous != null) {
            history.checkEnvelopes(d, request.entries());
            return previous;
        }
        var values = history.deliver(d, request.entries());
        var receipt = Receipt.from(request.deliveryId(), values, clock.instant());
        receipts.save(d, digest, receipt);
        audit.record(actor.id(), Trail.Event.ENVELOPES_ACCEPTED);
        return receipt;
    }

    void rejectDetail() {
        identity.publisher();
        throw Failure.invalid();
    }
}
