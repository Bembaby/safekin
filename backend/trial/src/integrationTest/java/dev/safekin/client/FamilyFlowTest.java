package dev.safekin.client;

import static dev.safekin.client.Wire.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class FamilyFlowTest extends HouseholdFixture {
    @Test
    void separatePrincipalsNeedTheRightCredentialAndFreshAuthentication() throws Exception {
        var phone = new Phone();
        var owner = new Browser(phone.subject, Instant.now());
        var viewer = new Browser();
        assertThat(owner.recipient).isEqualTo(phone.owner).isNotEqualTo(viewer.recipient);
        sendRequest(owner.raw("POST", "/activity"), 403);
        sendRequest(owner.raw("POST", "/activity").header("X-CSRF-TOKEN", viewer.csrfToken), 403);
        owner.call("POST", "/activity", null, false, 204);
        sendRequest(owner.raw("GET", "/me").header("Authorization", "Bearer synthetic"), 403);
        // Only the app's own pages may call the dashboard routes, also for a plain read.
        for (String site : List.of("same-site", "cross-site", "none", "Same-Origin"))
            sendRequest(owner.raw("GET", "/challenge").header("Sec-Fetch-Site", site), 403);
        sendRequest(owner.raw("GET", "/me").header("Sec-Fetch-Site", "same-origin", "same-origin"), 400);
        sendRequest(owner.raw("GET", "/challenge").header("Sec-Fetch-Site", "same-origin"), 200);
        sendRequest(phone.raw("GET", "/me").header("Sec-Fetch-Site", "cross-site"), 200);
        sendRequest(phone.raw("GET", "/me").header("Cookie", "other=synthetic"), 403);
        phone.get("/me/devices", 403);
        phone.enroll();
        assertThat(owner.list("/owner/devices").size()).isOne();
        assertThat(viewer.list("/owner/devices").size()).isZero();
        var stale = new Browser(phone.subject, Instant.now().minusSeconds(301));
        stale.remove("/owner/devices/" + phone.keys.device, 401);
        owner.remove("/owner/devices/" + phone.keys.device, 204);
        sendRequest(phone.raw("GET", "/challenge"), 401);
        sendRequest(owner.raw("GET", "/me"), 401);
        owner.call("POST", "/logout", null, false, 204);
        assertThat(owner.session.isInvalid()).isTrue();
    }

    @Test
    void aGrantCannotBeReadBeforeApprovalOrAfterRevocation() throws Exception {
        var h = new Household();
        var pin = h.pair();
        String view = "/grants/" + pin.grant;
        var unrelated = new Browser();
        unrelated.read(view + "/records" + h.query, 404);
        h.reader.read(view + "/records" + h.query.replace("steps", "sleep"), 404);
        h.reader.read(view + "/freshness" + h.query.replace("summary", "samples"), 404);
        h.reader.read(view + "/records" + h.query + "&kind=summary", 400);
        var before = h.reader.read(view + "/freshness" + h.query, 200);
        // A clock up to a minute off still signs. The one-use challenge, not the issue time, gives
        // freshness.
        String fresh = view + "/freshness" + h.query;
        for (long skew : List.of(-55L, 55L))
            sendRequest(
                    h.reader
                            .raw("GET", fresh)
                            .header("X-Device-Proof", h.reader.proof("GET", fresh, null, skew)),
                    200);
        for (long skew : List.of(-65L, 65L))
            sendRequest(
                    h.reader
                            .raw("GET", fresh)
                            .header("X-Device-Proof", h.reader.proof("GET", fresh, null, skew)),
                    403);
        Duration life =
                Duration.between(
                        Instant.parse(before.text("checkedAt")), Instant.parse(before.text("recheckBy")));
        assertThat(life).isPositive().isLessThanOrEqualTo(Duration.ofSeconds(60));
        assertThat(h.reader.read(view + "/records" + h.query, 200).one().getAsJsonArray("items")).isEmpty();
        h.phone.remove("/me" + view, 204);
        h.phone.remove("/me" + view, 204);
        h.reader.read(view + "/records" + h.query, 404);
        h.reader.read(view + "/freshness" + h.query, 404);
    }

    @Test
    void retriesAreBoundToTheExactInputAndConflictsRollBackTheWholeBatch() throws Exception {
        var h = new Household();
        var first = h.record(0, 3100, null);
        var prior = h.record(1, 2900, null);
        var job = h.batch(first.entry);
        var receipt = h.phone.post(SEND, job, 200);
        assertThat(receipt.count("applied")).isOne();
        assertThat(receipt.body().equals(h.phone.post(SEND, job, 200).body())).isTrue();
        var reused = h.batch(prior.entry);
        reused.addProperty("deliveryId", field(job, "deliveryId"));
        h.phone.post(SEND, reused, 409);
        var changed = first.entry.deepCopy();
        changed.addProperty("revision", 4);
        h.phone.post(SEND, h.batch(changed), 422);
        h.phone.post(SEND, h.batch(first.entry, first.entry), 422);
        h.phone.post(SEND, h.batch(prior.entry, h.record(0, 9999, null).entry), 409);
        assertThat(h.phone.post(SEND, h.batch(prior.entry), 200).count("applied")).isOne();
        assertThat(h.phone.post(SEND, h.batch(first.entry), 200).count("duplicate")).isOne();
        var correction = h.record(0, 4300, first);
        h.phone.post(SEND, h.batch(correction.entry), 200);
        assertThat(h.phone.post(SEND, h.batch(first.entry), 200).count("stale")).isOne();
        h.phone.post("/me/sample-batches", object(), 422);
        var shorter = h.phone.put(POLICY, configuration(2, 0), h.policy.tag(), 200);
        h.phone.put(POLICY, configuration(40, 0), h.policy.tag(), 412);
        var longer = h.phone.put(POLICY, configuration(90, 0), shorter.tag(), 200);
        assertThat(longer.text("oldestDay")).isEqualTo(shorter.text("oldestDay"));
        h.phone.post(SEND, job, 409);
        h.phone.remove(POLICY, 202);
        h.phone.post(SEND, job, 409);
    }

    @Test
    void onlyTheApprovedDeviceCanReadAnEnvelopeAndOldKeysCannotReappearAfterDeletion() throws Exception {
        var h = new Household();
        var pin = h.pair();
        var day = h.record(0, 7400, null);
        var prior = h.record(1, 6100, null);
        String view = "/grants/" + pin.grant;
        String wraps = "/me" + view + "/key-envelopes";
        String rows = view + "/records" + h.query;
        String row = view + "/records/" + day.record + h.query;
        String freshness = view + "/freshness" + h.query;
        h.phone.post(SEND, h.batch(day.entry, prior.entry), 200);
        var locked = h.reader.read(row, 200);
        assertThat(locked.one().has("wrappedKey")).isFalse();
        assertThat(locked.one().has("value")).isFalse();
        var page = h.reader.read(rows + "&limit=1", 200);
        var next = rows + "&limit=1&cursor=" + page.text("nextCursor");
        var last = h.reader.read(next, 200);
        assertThat(last.one().has("nextCursor")).isFalse();
        assertThat(last.one().get("items").equals(page.one().get("items"))).isFalse();
        var marker = h.reader.read(freshness, 200);
        var envelope = h.keys(pin, day, prior);
        var delivery = h.phone.post(wraps, envelope, 200);
        assertThat(delivery.count("applied")).isEqualTo(2);
        assertThat(h.phone.post(wraps, envelope, 200).body().equals(delivery.body())).isTrue();
        h.reader.read(next, 409);
        var updated = h.reader.read(freshness, 200);
        assertThat(updated.text("marker")).isNotEqualTo(marker.text("marker"));
        assertThat(updated.text("latestCoveredDay")).isEqualTo(marker.text("latestCoveredDay"));
        var ready = h.reader.read(row, 200);
        assertThat(ready.text("ciphertext").equals(field(day.entry, "ciphertext"))).isTrue();
        assertThat(ready.one().has("wrapSignature")).isTrue();
        var wrapped = com.nimbusds.jose.JWEObject.parse(ready.text("wrappedKey"));
        wrapped.decrypt(new com.nimbusds.jose.crypto.ECDHDecrypter(h.reader.wrapping));
        var value = com.nimbusds.jose.JWEObject.parse(ready.text("ciphertext"));
        value.decrypt(new com.nimbusds.jose.crypto.DirectDecrypter(wrapped.getPayload().toBytes()));
        assertThat(
                        integer(
                                com.google.gson.JsonParser.parseString(value.getPayload().toString())
                                        .getAsJsonObject(),
                                "value"))
                .isEqualTo(7400);
        var sibling = new Browser(h.reader.subject, Instant.now());
        sibling.read(row, 404);
        h.phone.post(SEND, h.batch(h.record(0, null, day).entry), 200);
        h.phone.post(wraps, envelope, 409);
        var tombstone = h.reader.read(row, 200);
        assertThat(tombstone.text("operation")).isEqualTo("delete");
        assertThat(tombstone.one().keySet()).doesNotContain("wrappedKey", "ciphertext", "wrapSignature");
        h.phone.remove("/me" + view, 204);
        h.phone.post(wraps, envelope, 404);
    }

    @Test
    void aCommittedChangeSendsAnEmptyHintAndRevocationClosesTheLiveStream() throws Exception {
        var h = new Household();
        var pin = h.pair();
        String view = "/grants/" + pin.grant;
        String path = view + "/events" + h.query;
        var request =
                h.reader
                        .raw("GET", path)
                        .header("X-Device-Proof", h.reader.proof("GET", path, null))
                        .accept("text/event-stream");
        var stream = api.perform(request).andReturn();
        var response = stream.getResponse();
        assertThat(stream.getRequest().isAsyncStarted()).isTrue();
        assertThat(response.getHeader("X-Accel-Buffering")).isEqualTo("no");
        assertThat(response.getHeader("Cache-Control")).contains("no-store");
        var day = h.record(0, 7821, null);
        h.phone.post(SEND, h.batch(day.entry), 200);
        org.awaitility.Awaitility.await()
                .atMost(Duration.ofSeconds(8))
                .untilAsserted(() -> {
                    var frames = response.getContentAsString().replace("\r\n", "\n");
                    assertThat(frames.length()).isPositive();
                    assertThat(frames.contains("refresh"))
                            .as("refresh received in %d bytes", frames.length())
                            .isTrue();
                });
        h.phone.remove("/me" + view, 204);
        assertThat(stream.getAsyncResult(8000)).isNull();
        // Accept the optional single space after a field colon in the EventSource wire format.
        String frames = response.getContentAsString().replace("\r\n", "\n").replace(": ", ":");
        assertThat(frames.contains("event:refresh\ndata:{}\n\n")).isTrue();
        assertThat(
                        frames.lines()
                                .allMatch(l ->
                                        List.of("", ":connected", ":alive", "event:refresh", "data:{}")
                                                .contains(l)))
                .isTrue();
        h.reader.read(view + "/records" + h.query, 404);
    }

    @Test
    void reducingScopeRemovesOldKeyMaterialAndClosingTheViewerRetiresTheRelationship() throws Exception {
        var h = new Household();
        var cancelled = h.offer();
        h.phone.remove(OFFER + "/" + cancelled.text("invitationId"), 204);
        h.reader.redeem(cancelled.text("code"), 404);
        var pin = h.pair();
        var latest = h.record(0, 2222, null);
        var prior = h.record(3, 1111, null);
        h.phone.post(SEND, h.batch(prior.entry, latest.entry), 200);
        String view = "/grants/" + pin.grant;
        String grant = "/me" + view;
        String wrap = grant + "/key-envelopes";
        var job = h.keys(pin, latest, prior);
        h.phone.post(wrap, job, 200);
        String etag = h.phone.get(grant, 200).tag();
        var scope =
                object(
                        "metric",
                        "steps",
                        "kind",
                        "summary",
                        "from",
                        h.last.toString(),
                        "to",
                        h.last.toString());
        var replacement =
                object("scopes", List.of(scope), "expiresAt", h.expires.toString(), "notice", NOTICE);
        h.phone.put(grant, replacement, null, 428);
        h.phone.put(grant, replacement, "\"old\"", 412);
        var narrowed = h.phone.put(grant, replacement, etag, 200);
        h.phone.put(grant, replacement, etag, 412);
        replacement.add("scopes", h.scopes);
        h.phone.put(grant, replacement, narrowed.tag(), 422);
        h.phone.post(wrap, job, 404);
        h.reader.read(view + "/records" + h.query, 404);
        var today =
                h.reader.read(
                        view
                                + "/records"
                                + h.query.replace(h.last.minusDays(6).toString(), h.last.toString()),
                        200);
        var records = today.one().getAsJsonArray("items");
        assertThat(records.size()).isOne();
        assertThat(records.get(0).getAsJsonObject().has("wrappedKey")).isFalse();
        h.reader.remove("/owner/account", 202);
        sendRequest(h.reader.raw("GET", "/me"), 401);
        assertThat(h.phone.get("/me/grants", 200).size()).isZero();
        h.phone.post(wrap, job, 404);
    }

    @Test
    void aProofIsBoundToItsBodyTargetSessionAndSignedVersion() throws Exception {
        var h = new Household();
        String replay = h.phone.proof("GET", POLICY, null, null);
        sendRequest(h.phone.raw("GET", POLICY).header("X-Device-Proof", replay), 200);
        sendRequest(h.phone.raw("GET", POLICY).header("X-Device-Proof", replay), 403);
        String moved = h.phone.proof("GET", POLICY, null, null);
        sendRequest(h.phone.raw("GET", "/me/grants").header("X-Device-Proof", moved), 403);
        var policy = JSON.toJson(configuration(21, 0));
        String tag = h.policy.tag();
        String other = h.phone.proof("PUT", POLICY, policy, "\"other\"");
        sendRequest(
                h.phone
                        .raw("PUT", POLICY)
                        .contentType("application/json")
                        .content(policy)
                        .header("If-Match", tag)
                        .header("X-Device-Proof", other),
                403);
        var edited = h.phone.proof("PUT", POLICY, policy, tag);
        sendRequest(
                h.phone
                        .raw("PUT", POLICY)
                        .contentType("application/json")
                        .content(policy + " ")
                        .header("If-Match", tag)
                        .header("X-Device-Proof", edited),
                403);
        var second = new Phone(h.phone.subject, Instant.now());
        String borrowed = h.phone.proof("GET", POLICY, null, null);
        sendRequest(second.raw("GET", POLICY).header("X-Device-Proof", borrowed), 403);
        assertThat(h.phone.get(POLICY, 200).tag()).isEqualTo(tag);
    }

    @Test
    void failedEnvelopeRemovalOrAuditMustRollBackWithdrawalBeforeRetry() throws Exception {
        var family = new Household();
        var pin = family.pair();
        var day = family.record(0, 4100, null);
        var view = "/grants/" + pin.grant;
        var record = view + "/records/" + day.record + family.query;
        family.phone.post(SEND, family.batch(day.entry), 200);
        family.phone.post("/me" + view + "/key-envelopes", family.keys(pin, day), 200);
        var before = family.reader.read(record, 200);
        long errors = requests("revoke", "error");
        long successes = requests("revoke", "success");
        assertThat(before.one().has("wrappedKey")).isTrue();
        try (var c = migrations().getConnection();
                var s = c.createStatement()) {
            // Inject database faults only into this disposable integration fixture.
            s.execute(
                    """
                    create function migrations.fail_withdrawal() returns trigger language plpgsql as $body$
                    begin
                        raise exception using errcode='40001', message='simulated rollback';
                    end;
                    $body$
                    """);
            try {
                for (boolean audit : List.of(false, true)) {
                    s.execute(
                            audit
                                    ? """
                                    create trigger test_revoke before insert on audit.audit_events for each row
                                    when (new.event='REVOKED') execute function migrations.fail_withdrawal()
                                    """
                                    : """
                                    create trigger test_revoke before delete on history.key_envelopes
                                    for each row execute function migrations.fail_withdrawal()
                                    """);
                    try {
                        var problem = family.phone.remove("/me" + view, 503);
                        assertThat(problem.text("code")).isEqualTo("temporarily_unavailable");
                        var current = family.reader.read(record, 200);
                        assertThat(current.text("wrappedKey").equals(before.text("wrappedKey"))).isTrue();
                        assertThat(current.text("ciphertext").equals(before.text("ciphertext"))).isTrue();
                    } finally {
                        s.execute(
                                audit
                                        ? "drop trigger test_revoke on audit.audit_events"
                                        : "drop trigger test_revoke on history.key_envelopes");
                    }
                }
                family.phone.remove("/me" + view, 204);
                family.phone.remove("/me" + view, 204);
                family.reader.read(record, 404);
                assertThat(requests("revoke", "error")).isEqualTo(errors + 2);
                assertThat(requests("revoke", "success")).isEqualTo(successes + 2);
                try (var count =
                        c.prepareStatement(
                                "select count(*) from audit.audit_events where actor_id=? and event='REVOKED'")) {
                    count.setObject(1, java.util.UUID.fromString(family.phone.owner));
                    try (var rows = count.executeQuery()) {
                        assertThat(rows.next()).isTrue();
                        assertThat(rows.getInt(1)).isOne();
                    }
                }
            } finally {
                s.execute("drop function migrations.fail_withdrawal()");
            }
        } finally {
            day.destroy();
        }
    }
}
