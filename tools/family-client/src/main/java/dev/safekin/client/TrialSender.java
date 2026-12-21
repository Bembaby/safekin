package dev.safekin.client;

import static dev.safekin.client.Wire.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.net.URI;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Trial publisher with optional encrypted recovery for one approved test relationship. No screen can type in
 * a reading. Daily values come from one {@link DailySource}: the bundled public fictional visit by default,
 * or daily results an emulator computed from Health Connect records. The client accepts one relationship at a
 * time.
 */
public final class TrialSender implements AutoCloseable {
    public enum Stage {
        SIGN_IN,
        CHOOSE,
        RESUME,
        CONTROLS,
        INVITED,
        COMPARE,
        ACTIVE,
        STOPPED
    }

    public record PendingEdit(String day, String metric, boolean removal) {
        @Override
        public String toString() {
            return "Pending day change";
        }
    }

    public record View(
            Stage stage,
            boolean fresh,
            String invitation,
            String comparison,
            String ownerLabel,
            String viewerLabel,
            String from,
            String to,
            String expires,
            int count,
            boolean steps,
            boolean sleep,
            boolean pendingStop,
            boolean erasing,
            PendingEdit edit) {
        @Override
        public String toString() {
            return "Trial sender, " + stage;
        }
    }

    private final EndpointKeys keys;
    private final Clock clock;
    private final DailySource source;
    private final UploadJournal uploads;
    private DeliveryCheckpoint checkpoint;
    private Login.Session session;
    private String owner;
    private Instant freshUntil = Instant.EPOCH;
    private String invitation;
    private JsonObject policy;
    private JsonArray offered;
    private Instant expires;
    private Pairing candidate;
    private Pairing pin;
    private Stage stage = Stage.SIGN_IN;
    private boolean steps;
    private boolean sleep;
    private final WithdrawalJournal journal;
    private WithdrawalJournal.Pending withdrawal;
    private boolean unsavedWithdrawal;
    private boolean cleanupFailed;
    private int activeVersion;

    public TrialSender(KeyPair proof, KeyPair signing, Clock clock) {
        this(proof, signing, clock, null, null, null, null, new BundledSeries());
    }

    public TrialSender(KeyPair proof, KeyPair signing, Clock clock, WithdrawalJournal journal)
            throws IOException {
        this(
                proof,
                signing,
                clock,
                Objects.requireNonNull(journal),
                journal.read(),
                null,
                null,
                new BundledSeries());
    }

    public static TrialSender recover(
            KeyPair proof, KeyPair signing, Clock clock, WithdrawalJournal journal, UploadJournal uploads)
            throws IOException {
        return recover(proof, signing, clock, journal, uploads, DailySource.bundled());
    }

    /** The source decides what a day holds. It cannot widen the approved metrics or dates. */
    public static TrialSender recover(
            KeyPair proof,
            KeyPair signing,
            Clock clock,
            WithdrawalJournal journal,
            UploadJournal uploads,
            DailySource source)
            throws IOException {
        var restriction = journal.read();
        // Withdrawal takes precedence even if the separate upload file is broken.
        var progress = restriction == null ? DeliveryCheckpoint.read(uploads.read()) : null;
        var sender = new TrialSender(proof, signing, clock, journal, restriction, uploads, progress, source);
        if (progress != null && progress.limit() == null && progress.expired(clock.instant()))
            sender.restrict();
        return sender;
    }

    private TrialSender(
            KeyPair proof,
            KeyPair signing,
            Clock clock,
            WithdrawalJournal journal,
            WithdrawalJournal.Pending previous,
            UploadJournal uploads,
            DeliveryCheckpoint progress,
            DailySource source) {
        this.clock = clock;
        this.source = Objects.requireNonNull(source);
        this.journal = journal;
        this.withdrawal = previous;
        this.uploads = uploads;
        this.checkpoint = progress;
        UUID device = UUID.randomUUID();
        if (previous != null) {
            owner = previous.owner().toString();
            device = previous.device();
        } else if (progress != null) {
            owner = progress.binding().owner();
            device = UUID.fromString(progress.binding().device());
        }
        enrolled = owner != null;
        this.keys = new EndpointKeys(proof, signing, device);
    }

    public static TrialSender desktop() throws GeneralSecurityException, IOException {
        return new TrialSender(
                EndpointKeys.temporary(), EndpointKeys.temporary(), TrialTargets.desktopClock());
    }

    public synchronized Login begin(Login.Callback callback) {
        return new Login(callback, clock);
    }

    public synchronized void complete(Login login, URI callback) throws Exception {
        var replacement = login.exchange(callback);
        if (session != null && !session.sameAccount(replacement)) {
            replacement.logout();
            throw new TrialException("Use the same test account to continue this phone session.");
        }
        var me =
                send(API + "/me", "GET", Map.of("Authorization", "Bearer " + replacement.access()), null)
                        .one();
        if (owner != null && !owner.equals(id(me, "accountId"))) {
            replacement.logout();
            throw Pairing.changed();
        }
        if (session != null) session.clear();
        session = replacement;
        owner = id(me, "accountId");
        freshUntil = Instant.parse(field(me, "assuranceUntil"));
        if (stage == Stage.SIGN_IN)
            stage =
                    checkpoint == null
                            ? Stage.CHOOSE
                            : checkpoint.limit() != null ? Stage.CONTROLS : Stage.RESUME;
    }

    public synchronized View view() {
        boolean compare = candidate != null && (stage == Stage.COMPARE || stage == Stage.ACTIVE);
        PendingEdit edit = null;
        if (stage == Stage.ACTIVE
                && checkpoint != null
                && !checkpoint.delivered()
                && checkpoint.latest() != null
                && checkpoint.latest().revision() > 1) {
            var latest = checkpoint.latest();
            edit = new PendingEdit(latest.day(), latest.metric(), latest.deleted());
        }
        return new View(
                stage,
                clock.instant().isBefore(freshUntil),
                stage == Stage.INVITED ? invitation : null,
                compare ? candidate.digest : null,
                owner == null || stage == Stage.SIGN_IN ? null : owner.substring(0, 8),
                compare ? candidate.recipient.substring(0, 8) : null,
                policy == null ? null : field(policy, "oldestDay"),
                policy == null ? null : field(policy, "latestDay"),
                expires == null ? null : expires.toString(),
                checkpoint != null && checkpoint.delivered() && stage == Stage.ACTIVE
                        ? checkpoint.count()
                        : 0,
                steps,
                sleep,
                withdrawal != null,
                withdrawal != null && withdrawal.scope() == WithdrawalJournal.Scope.PUBLISHING,
                edit);
    }

    private Reply api(String path, String method, String body, String tag) throws Exception {
        if (session == null) throw new TrialException(401);
        String bearer = "Bearer " + session.access();
        var nonce = send(API + "/challenge", "GET", Map.of("Authorization", bearer), null).one();
        var headers = new HashMap<String, String>();
        headers.put("Authorization", bearer);
        headers.put("X-Device-Proof", keys.proof(nonce, path, method, body, tag, clock.instant()));
        if (tag != null) headers.put("If-Match", tag);
        if (body != null) headers.put("Content-Type", "application/json");
        return send(API + path, method, headers, body);
    }

    private Reply get(String path) throws Exception {
        return api(path, "GET", null, null);
    }

    private Reply post(String path, JsonObject body) throws Exception {
        return api(path, "POST", JSON.toJson(body), null);
    }

    private void fresh() {
        if (!clock.instant().isBefore(freshUntil)) throw new TrialException(401);
    }

    private void need(Stage expected) {
        if (stage != expected || withdrawal != null)
            throw new TrialException("Review the current step first.");
    }

    private boolean enrolled;

    /**
     * What the source would send for these choices right now. This only reads. Nothing is encrypted or sent,
     * and the values are read again when a delivery is prepared.
     */
    public synchronized List<DailySource.Planned> preview(boolean shareSteps, boolean shareSleep, int days)
            throws IOException {
        if ((!shareSteps && !shareSleep) || !Set.of(7, 14, 30).contains(days))
            throw new TrialException("Choose at least one summary.");
        var metrics = new ArrayList<String>();
        if (shareSteps) metrics.add("steps");
        if (shareSleep) metrics.add("sleep");
        var today = clock.instant().atZone(ZoneId.of(ZONE)).toLocalDate();
        return DailySource.plan(source, metrics, today.minusDays(days), days);
    }

    public synchronized void invite(boolean shareSteps, boolean shareSleep, int days) throws Exception {
        need(Stage.CHOOSE);
        fresh();
        // Check before enrolling a phone or opening a policy that would have nothing to deliver.
        if (preview(shareSteps, shareSleep, days).isEmpty())
            throw new TrialException("No usable day to send. Check the phone records first.");
        if (!enrolled) {
            var device = post("/me/devices", keys.registration()).one();
            if (!keys.device.equals(id(device, "deviceId"))) throw Pairing.changed();
            enrolled = true;
        }
        var metrics = new JsonArray();
        if (shareSteps) metrics.add("steps");
        if (shareSleep) metrics.add("sleep");
        var current = get("/me/upload-policy");
        if (!current.one().get("enabled").getAsBoolean()) {
            var selected =
                    object(
                            "summaryDays",
                            days,
                            "sampleDays",
                            0,
                            "priorDays",
                            days,
                            "zone",
                            ZONE,
                            "metrics",
                            metrics,
                            "notice",
                            NOTICE);
            policy = api("/me/upload-policy", "PUT", JSON.toJson(selected), current.tag()).one();
        } else policy = current.one();
        choices(shareSteps, shareSleep, days);
        issue();
    }

    private void choices(boolean shareSteps, boolean shareSleep, int days) {
        if ((!shareSteps && !shareSleep) || !Set.of(7, 14, 30).contains(days)) throw Pairing.changed();
        var metrics = new JsonArray();
        if (shareSteps) metrics.add("steps");
        if (shareSleep) metrics.add("sleep");
        var today = clock.instant().atZone(ZoneId.of(ZONE)).toLocalDate();
        if (!field(policy, "phoneId").equals(keys.device)
                || !ZONE.equals(field(policy, "zone"))
                || !NOTICE.equals(field(policy, "notice"))
                || !policy.get("enabled").getAsBoolean()
                || integer(policy, "summaryDays") != days
                || integer(policy, "sampleDays") != 0
                || !field(policy, "oldestDay").equals(today.minusDays(days).toString())
                || !field(policy, "latestDay").equals(today.minusDays(1).toString())
                || !new HashSet<>(policy.getAsJsonArray("metrics").asList())
                        .equals(new HashSet<>(metrics.asList()))) throw Pairing.changed();
        steps = shareSteps;
        sleep = shareSleep;
        offered = new JsonArray();
        for (var metric : metrics)
            offered.add(
                    object(
                            "metric",
                            metric.getAsString(),
                            "kind",
                            "summary",
                            "from",
                            field(policy, "oldestDay"),
                            "to",
                            field(policy, "latestDay")));
    }

    private void issue() throws Exception {
        expires = clock.instant().truncatedTo(ChronoUnit.SECONDS).plusSeconds(3600);
        var issued =
                post(
                                "/me/invitations",
                                object(
                                        "scopes",
                                        offered,
                                        "expiresAt",
                                        expires.toString(),
                                        "policyVersion",
                                        integer(policy, "version"),
                                        "notice",
                                        NOTICE))
                        .one();
        invitation = field(issued, "code");
        if (!invitation.matches("[A-Za-z0-9_-]{43}")) throw Pairing.changed();
        id(issued, "invitationId");
        stage = Stage.INVITED;
    }

    private Pairing verify(JsonObject request) throws Exception {
        return new Pairing(request, owner, id(policy, "generation"), keys, offered, expires, clock.instant());
    }

    public synchronized boolean review() throws Exception {
        need(Stage.INVITED);
        var requests = get("/me/grants").many();
        if (requests.isEmpty()) return false;
        if (requests.size() != 1) throw Pairing.changed();
        var grant = requests.get(0).getAsJsonObject();
        if (!field(grant, "state").equals("pending")) throw Pairing.changed();
        candidate = verify(grant);
        invitation = null;
        stage = Stage.COMPARE;
        return true;
    }

    /** Length of a complete pairing code. */
    public static final int CODE_LENGTH = 43;

    /** The pairing code inside text a person typed, pasted or scanned from the other screen. */
    public static String code(String entered) {
        return Pairing.entered(entered);
    }

    /**
     * Approves only when the code the caregiver screen displayed equals the one this sender computed. The
     * caller must take the argument from the other device, never from {@link View}.
     */
    public synchronized void approve(String fromCaregiverScreen) throws Exception {
        need(Stage.COMPARE);
        fresh();
        if (!candidate.digest.equals(Pairing.entered(fromCaregiverScreen))) throw Pairing.mismatch();
        String path = "/me/grants/" + candidate.grant;
        var pendingGrant = get(path).one();
        var latest = verify(pendingGrant);
        if (!"pending".equals(field(pendingGrant, "state"))
                || !candidate.digest.equals(latest.digest)
                || latest.version != candidate.version) throw Pairing.changed();
        var reviewed = DeliveryCheckpoint.reviewed(keys, candidate, policy);
        if (checkpoint == null) persist(reviewed);
        else if (!checkpoint.equals(reviewed)) throw Pairing.changed();
        // A lost approval response requires another read. Never infer approval from stored intent.
        stage = Stage.RESUME;
        var result = post(path + "/approve", candidate.confirmation()).one();
        var active = verify(result);
        if (!active.digest.equals(candidate.digest)
                || !"active".equals(field(result, "state"))
                || active.version != candidate.version + 1) throw Pairing.changed();
        pin = active;
        activeVersion = active.version;
        stage = Stage.ACTIVE;
        publish();
    }

    private void authorize() throws Exception {
        need(Stage.ACTIVE);
        reconcile(false);
    }

    /** Checking the saved state never sends a delivery or approves a pending invitation. */
    public synchronized void resume() throws Exception {
        need(Stage.RESUME);
        fresh();
        reconcile(true);
    }

    private void reconcile(boolean restoring) throws Exception {
        if (checkpoint == null || checkpoint.limit() != null) throw Pairing.changed();
        if (uploads != null && (journal.read() != null || !checkpoint.encode().equals(uploads.read())))
            throw new IOException("The saved sharing action changed. Reopen the sender.");
        if (checkpoint.expired(clock.instant())) {
            restrict();
            throw Pairing.changed();
        }
        var binding = checkpoint.binding();
        JsonObject current;
        JsonObject result;
        try {
            current = get("/me/upload-policy").one();
            result = get("/me/grants/" + binding.grant()).one();
        } catch (TrialException failure) {
            if (failure.status() == 403 || failure.status() == 404) restrict();
            throw failure;
        }
        // A network outage or expired login keeps the original bytes. A different policy,
        // recipient, proof key, scope, version or validity window ends delivery eligibility.
        try {
            binding.check(keys, current);
            if (restoring) {
                policy = current;
                var metrics = policy.getAsJsonArray("metrics").asList();
                choices(
                        metrics.contains(new com.google.gson.JsonPrimitive("steps")),
                        metrics.contains(new com.google.gson.JsonPrimitive("sleep")),
                        integer(policy, "summaryDays"));
                expires = Instant.parse(binding.expires());
            }
            var compared = verify(result);
            switch (field(result, "state")) {
                case "active" -> {
                    checkpoint.validateTarget(keys, compared, current);
                    pin = compared;
                    activeVersion = compared.version;
                    stage = Stage.ACTIVE;
                }
                case "pending" -> {
                    if (!restoring || checkpoint.latest() != null) throw Pairing.changed();
                    binding.check(compared, false);
                    stage = Stage.COMPARE;
                }
                default -> throw Pairing.changed();
            }
            candidate = compared;
        } catch (TrialException changed) {
            restrict();
            throw changed;
        }
    }

    private void restrict() {
        var next = checkpoint.restrict();
        try {
            persist(next);
        } catch (IOException unavailable) {
            cleanupFailed = true;
        } finally {
            // A local cleanup failure cannot unlock a write path or hide withdrawal controls.
            checkpoint = next;
            if (stage != Stage.SIGN_IN) stage = Stage.CONTROLS;
            candidate = null;
            pin = null;
            offered = null;
            policy = null;
            expires = null;
            steps = false;
            sleep = false;
        }
    }

    private void persist(DeliveryCheckpoint next) throws IOException {
        if (uploads != null) {
            if (journal.read() != null) throw new IOException("Retry the pending withdrawal first.");
            uploads.replace(checkpoint == null ? null : checkpoint.encode(), next.encode());
        }
        checkpoint = next;
    }

    private void prepareDays() throws Exception {
        var entries = new ArrayList<EndpointKeys.Day>();
        try {
            var metrics = new ArrayList<String>();
            for (var scope : offered) metrics.add(field(scope.getAsJsonObject(), "metric"));
            var planned =
                    DailySource.plan(
                            source,
                            metrics,
                            LocalDate.parse(field(policy, "oldestDay")),
                            integer(policy, "summaryDays"));
            String primary = steps ? "steps" : "sleep";
            DeliveryCheckpoint.Latest latest = null;
            boolean pinned = false;
            for (var item : planned) {
                var day =
                        keys.seal(
                                owner,
                                pin.generation,
                                item.metric(),
                                item.day(),
                                item.value(),
                                null,
                                source.origin());
                entries.add(day);
                // Prefer the newest day of the first shared summary as the one editable day.
                if (item.metric().equals(primary)) {
                    latest = DeliveryCheckpoint.Latest.of(day);
                    pinned = true;
                } else if (!pinned) latest = DeliveryCheckpoint.Latest.of(day);
            }
            if (latest == null) throw new TrialException("No usable day to send.");
            prepare(entries, latest, entries.size());
        } finally {
            entries.forEach(EndpointKeys.Day::destroy);
        }
    }

    private String batch(JsonArray entries, boolean wrap) {
        var request =
                object(
                        "deliveryId",
                        UUID.randomUUID().toString(),
                        "phoneId",
                        keys.device,
                        "generation",
                        pin.generation,
                        "policyVersion",
                        integer(policy, "version"),
                        "entries",
                        entries);
        if (wrap) {
            request.addProperty("grantVersion", activeVersion);
            request.addProperty("deviceId", pin.browser);
        }
        return JSON.toJson(request);
    }

    private void prepare(List<EndpointKeys.Day> days, DeliveryCheckpoint.Latest latest, int count)
            throws Exception {
        var records = new JsonArray();
        var envelopes = new JsonArray();
        for (var day : days) {
            if (!pin.covers(day)) throw Pairing.changed();
            records.add(day.entry);
            if (!day.deleted()) envelopes.add(keys.wrap(day, pin, activeVersion));
        }
        var prepared =
                new DeliveryCheckpoint(
                        checkpoint.binding(),
                        latest,
                        count,
                        batch(records, false),
                        envelopes.isEmpty() ? null : batch(envelopes, true));
        prepared.validateTarget(keys, pin, policy);
        persist(prepared);
    }

    /** Retry with identical delivery IDs and bytes. Each attempt signs a fresh one-use challenge. */
    public synchronized void publish() throws Exception {
        authorize();
        if (checkpoint.delivered()) return;
        if (checkpoint.latest() == null) prepareDays();
        if (checkpoint.records() != null) {
            authorize();
            var receipt = api("/me/summary-batches", "POST", checkpoint.records(), null).one();
            persist(checkpoint.acknowledge(receipt));
        }
        if (checkpoint.envelopes() != null) {
            authorize();
            var receipt =
                    api("/me/grants/" + pin.grant + "/key-envelopes", "POST", checkpoint.envelopes(), null)
                            .one();
            persist(checkpoint.acknowledge(receipt));
        }
    }

    public synchronized void prepareChange(boolean withdraw) throws Exception {
        authorize();
        if (!checkpoint.delivered()) throw new TrialException("Finish the previous delivery first.");
        var old = checkpoint.latest();
        if (old.deleted() && withdraw) throw new TrialException("That day was already withdrawn.");
        Integer value =
                withdraw
                        ? null
                        : Integer.valueOf(
                                DailySource.current(
                                        source, old.metric(), LocalDate.parse(old.day()), old.revision()));
        var changed = keys.correct(owner, pin.generation, old, value, source.origin());
        try {
            int total = checkpoint.count() + (old.deleted() ? 1 : 0) - (withdraw ? 1 : 0);
            prepare(List.of(changed), DeliveryCheckpoint.Latest.of(changed), total);
        } finally {
            changed.destroy();
        }
    }

    public synchronized void revise(boolean withdraw) throws Exception {
        prepareChange(withdraw);
        publish();
    }

    public synchronized void revoke() throws Exception {
        withdraw(WithdrawalJournal.Scope.GRANT);
    }

    public synchronized void stopAll() throws Exception {
        withdraw(WithdrawalJournal.Scope.PUBLISHING);
    }

    public synchronized boolean cleanupFailed() {
        return cleanupFailed;
    }

    public synchronized boolean recoveryUnavailable() {
        return unsavedWithdrawal;
    }

    private void withdraw(WithdrawalJournal.Scope scope) throws Exception {
        if (!enrolled || stage == Stage.STOPPED) throw new TrialException("No active test phone.");
        if (withdrawal != null && withdrawal.scope() != scope) {
            throw new TrialException("Retry the original withdrawal.");
        }
        if (withdrawal == null) {
            boolean one = scope == WithdrawalJournal.Scope.GRANT;
            String grant =
                    checkpoint != null
                            ? checkpoint.binding().grant()
                            : candidate == null ? null : candidate.grant;
            if (one && grant == null) throw new TrialException("No active grant.");
            withdrawal =
                    new WithdrawalJournal.Pending(
                            UUID.fromString(owner),
                            UUID.fromString(keys.device),
                            scope,
                            one ? UUID.fromString(grant) : null);
            // Recovery cannot publish, even if the network is down or the response is lost.
            clearRecords();
        }
        if (session == null) throw new TrialException(401);
        if (journal != null) {
            try {
                journal.save(withdrawal);
                unsavedWithdrawal = false;
            } catch (IOException storage) {
                // A local storage failure must not prevent the immediate online restriction.
                unsavedWithdrawal = true;
            }
        }
        boolean cleared = uploads == null;
        if (uploads != null) {
            try {
                uploads.discard();
                cleared = true;
            } catch (IOException unavailable) {
                // Still send the restriction. Keep the higher priority withdrawal journal for retry.
            }
        }
        api(withdrawal.path(), "DELETE", null, null);
        if (!cleared) throw new IOException("Recheck local cleanup after withdrawal.");
        cleanupFailed = false;
        if (journal != null && !unsavedWithdrawal) journal.confirmed(withdrawal);
        withdrawal = null;
        unsavedWithdrawal = false;
        stage = Stage.STOPPED;
    }

    private void clearRecords() {
        checkpoint = null;
        pin = null;
        candidate = null;
        invitation = null;
    }

    @Override
    public synchronized void close() {
        clearRecords();
        if (session != null) session.logout();
        session = null;
        stage = Stage.STOPPED;
    }
}
