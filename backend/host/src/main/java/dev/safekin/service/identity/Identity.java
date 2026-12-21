package dev.safekin.service.identity;

import dev.safekin.service.Assurance;
import dev.safekin.service.Bytes;
import dev.safekin.service.Failure;
import dev.safekin.service.SessionLimits;
import dev.safekin.service.audit.Trail;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.ClaimAccessor;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class Identity {
    public record Device(UUID deviceId, String type, Instant registeredAt) {}

    public record Phone(UUID id, DeviceKey proofKey, DeviceKey signingKey, Instant registeredAt) {}

    public record Browser(UUID id, DeviceKey proofKey, DeviceKey wrappingKey, Instant registeredAt) {}

    private final Accounts accounts;
    private final Devices devices;
    private final DeviceProofs proofs;
    private final HttpServletRequest request;
    private final Clock clock;
    private final Trail trail;
    private final Budget budget;

    Identity(
            Accounts accounts,
            Devices devices,
            DeviceProofs proofs,
            HttpServletRequest request,
            Clock clock,
            Trail trail,
            Budget budget) {
        this.accounts = accounts;
        this.devices = devices;
        this.proofs = proofs;
        this.request = request;
        this.clock = clock;
        this.trail = trail;
        this.budget = budget;
    }

    private Actor authenticate(
            ClaimAccessor claims, Actor.Client client, Instant deadline, String credential) {
        var now = clock.instant();
        Instant auth = Assurance.authenticatedAt(claims, now);
        if (!now.isBefore(deadline)) throw Failure.unauthorized();
        String hash = Bytes.digest(claims.getClaimAsString("iss") + "\n" + claims.getClaimAsString("sub"));
        devices.context("principal", hash);
        accounts.registerIfNew(UUID.randomUUID(), hash, now);
        var account = accounts.findByPrincipalHash(hash);
        if (account == null || !account.accepts(auth)) throw Failure.unauthorized();
        var scope = new Object();
        TransactionSynchronizationManager.bindSynchronizedResource(Actor.class, scope);
        devices.context("actor", account.id());
        return new Actor(account.id(), client, null, auth, deadline, credential, scope);
    }

    private Actor principal() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) throw Failure.unauthorized();
        var actor =
                switch (auth.getPrincipal()) {
                    case Jwt jwt ->
                            authenticate(
                                    jwt,
                                    Actor.Client.PHONE,
                                    jwt.getExpiresAt(),
                                    Bytes.digest(jwt.getTokenValue()));
                    case OidcUser oidc -> {
                        HttpSession s = request.getSession(false);
                        if (s == null) throw Failure.unauthorized();
                        yield authenticate(
                                oidc.getIdToken(),
                                Actor.Client.BROWSER,
                                SessionLimits.deadline(s),
                                Bytes.digest(s.getId()));
                    }
                    default -> throw Failure.unauthorized();
                };
        budget.count(actor.id(), request.getMethod(), request.getRequestURI());
        return actor;
    }

    public Actor browserSession() {
        Actor actor = principal();
        if (actor.client() != Actor.Client.BROWSER) throw Failure.denied();
        return actor;
    }

    public Actor publisher() {
        Actor actor = principal();
        if (actor.client() != Actor.Client.PHONE) throw Failure.denied();
        var phone = devices.activePhone(actor.id());
        if (phone == null) throw Failure.denied();
        return proofs.verify(actor, request, phone.id(), phone.proofKey());
    }

    public Actor owner() {
        if (request.getRequestURI().startsWith("/api/v1/")) return publisher();
        var actor = browserSession();
        if ("DELETE".equals(request.getMethod())) actor.requireFresh(clock.instant());
        return actor;
    }

    public Actor reader() {
        Actor actor = browserSession();
        Browser browser = devices.activeBrowser(actor.id(), proofs.claimedDevice(request));
        if (browser == null) throw Failure.concealed();
        return proofs.verify(actor, request, browser.id(), browser.proofKey());
    }

    public Actor bindBrowser(UUID id, DeviceKey proof, DeviceKey wrapping) {
        Actor actor = browserSession();
        actor.requireFresh(clock.instant());
        if (proof.equals(wrapping)) throw Failure.invalid();
        Actor bound = proofs.verify(actor, request, id, proof);
        if (devices.bind(actor.id(), id, proof, wrapping, clock.instant()))
            trail.record(actor.id(), Trail.Event.BROWSER_REGISTERED);
        return bound;
    }

    public Device register(UUID id, DeviceKey proof, DeviceKey signing) {
        Actor actor = principal();
        if (actor.client() != Actor.Client.PHONE) throw Failure.denied();
        Instant now = clock.instant();
        actor.requireFresh(now);
        if (proof.equals(signing)) throw Failure.invalid();
        proofs.verify(actor, request, id, proof);
        devices.register(actor.id(), id, proof, signing, now);
        trail.record(actor.id(), Trail.Event.ENROLLED);
        return new Device(id, "phone", now);
    }

    public Phone phone(UUID owner) {
        Phone phone = devices.activePhone(owner);
        if (phone == null) throw Failure.concealed();
        return phone;
    }

    public Browser browser(UUID recipient, UUID id) {
        Browser browser = devices.activeBrowser(recipient, id);
        if (browser == null) throw Failure.concealed();
        return browser;
    }

    public List<Device> registered(Actor actor) {
        return devices.list(actor.id());
    }

    public void disable(Actor actor, UUID device) {
        actor.requireFresh(clock.instant());
        devices.disable(actor.id(), device, clock.instant());
        trail.record(actor.id(), Trail.Event.DEVICE_DISABLED);
    }

    public void close(Actor actor) {
        actor.requireFresh(clock.instant());
        devices.close(actor.id(), clock.instant());
        trail.record(actor.id(), Trail.Event.ACCOUNT_CLOSED);
    }

    public static final class StreamPermit {
        private final HttpSession session;
        private final String sessionHash;
        private final OidcUser user;
        private final UUID account;
        private final UUID browser;
        private final UUID channel;

        public boolean replaces(StreamPermit other) {
            return browser.equals(other.browser)
                    && channel.equals(other.channel)
                    && Bytes.equal(sessionHash, other.sessionHash);
        }

        private StreamPermit(HttpSession session, OidcUser user, Actor actor, UUID channel) {
            this.channel = channel == null ? UUID.randomUUID() : channel;
            this.session = session;
            this.sessionHash = actor.credential();
            this.user = user;
            this.account = actor.id();
            this.browser = actor.device();
        }
    }

    public StreamPermit subscribe(Actor actor) {
        if (actor.client() != Actor.Client.BROWSER) throw Failure.denied();
        var user = (OidcUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return new StreamPermit(
                request.getSession(false), user, actor, (UUID) request.getAttribute("safekin.stream"));
    }

    public Actor resume(StreamPermit permit) {
        var session = permit.session;
        var deadline = SessionLimits.deadline(session);
        if (!clock.instant().isBefore(deadline)
                || !Bytes.equal(permit.sessionHash, Bytes.digest(session.getId())))
            throw Failure.unauthorized();
        var actor =
                authenticate(permit.user.getIdToken(), Actor.Client.BROWSER, deadline, permit.sessionHash);
        if (!actor.id().equals(permit.account) || devices.activeBrowser(actor.id(), permit.browser) == null)
            throw Failure.denied();
        return actor.onDevice(permit.browser);
    }

    @Transactional
    public DeviceProofs.Challenge challenge() {
        return proofs.issue(principal());
    }

    @Transactional
    public Profile profile(String csrf) {
        var actor = principal();
        boolean browser = actor.client() == Actor.Client.BROWSER;
        return new Profile(
                actor.id(), actor.freshUntil(), browser ? csrf : null, browser ? actor.deadline() : null);
    }

    record Profile(UUID accountId, Instant assuranceUntil, String csrfToken, Instant sessionUntil) {}
}
