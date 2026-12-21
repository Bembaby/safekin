package dev.safekin.client;

import static dev.safekin.client.Wire.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.List;

abstract class HouseholdFixture extends FamilyFixture {
    static final String POLICY = "/me/upload-policy";
    static final String OFFER = "/me/invitations";
    static final String SEND = "/me/summary-batches";

    JsonObject configuration(int retention, int previous) {
        return object(
                "zone",
                ZONE,
                "summaryDays",
                retention,
                "sampleDays",
                0,
                "priorDays",
                previous,
                "metrics",
                List.of("steps", "sleep"),
                "notice",
                NOTICE);
    }

    final class Household {
        final Phone phone;
        final Browser reader;
        final Result policy;
        final String generation;
        final LocalDate last;
        final Instant expires = Instant.now().plusSeconds(3500).truncatedTo(ChronoUnit.SECONDS);
        final JsonArray scopes = new JsonArray();
        final String query;

        Household() throws Exception {
            phone = new Phone();
            reader = new Browser();
            phone.enroll();
            var empty = phone.get(POLICY, 200);
            assertThat(empty.one().get("enabled").getAsBoolean()).isFalse();
            policy = phone.put(POLICY, configuration(30, 14), empty.tag(), 200);
            generation = policy.text("generation");
            last = LocalDate.parse(policy.text("latestDay"));
            scopes.add(
                    object(
                            "metric",
                            "steps",
                            "kind",
                            "summary",
                            "from",
                            last.minusDays(6).toString(),
                            "to",
                            last.toString()));
            query = "?metric=steps&kind=summary&from=" + last.minusDays(6) + "&to=" + last;
        }

        Result offer() throws Exception {
            return phone.post(
                    OFFER,
                    object(
                            "scopes",
                            scopes,
                            "expiresAt",
                            expires.toString(),
                            "policyVersion",
                            policy.count("version"),
                            "notice",
                            NOTICE),
                    201);
        }

        JsonObject batch(JsonObject... entries) {
            return object(
                    "deliveryId",
                    id(),
                    "phoneId",
                    phone.keys.device,
                    "generation",
                    generation,
                    "policyVersion",
                    policy.count("version"),
                    "entries",
                    entries);
        }

        EndpointKeys.Day record(int daysAgo, Integer value, EndpointKeys.Day prior) throws Exception {
            return phone.keys.seal(phone.owner, generation, "steps", last.minusDays(daysAgo), value, prior);
        }

        Pairing pair() throws Exception {
            var invite = offer();
            var listed = phone.get(OFFER, 200);
            assertThat(listed.size()).isPositive();
            for (var row : listed.body().getAsJsonArray())
                assertThat(row.getAsJsonObject().has("code")).isFalse();
            String code = invite.text("code");
            var pending = reader.redeem(code, 201);
            new Browser().redeem(code, 404);
            String grant = pending.text("grantId");
            reader.read("/grants/" + grant + "/records" + query, 404);
            var review = phone.get("/me/grants/" + grant, 200);
            var pin =
                    new Pairing(
                            review.one(),
                            phone.owner,
                            generation,
                            phone.keys,
                            scopes,
                            expires,
                            Instant.now());
            var changed = pin.confirmation();
            changed.addProperty("recipientId", id());
            phone.post("/me/grants/" + grant + "/approve", changed, 409);
            var active = phone.post("/me/grants/" + grant + "/approve", pin.confirmation(), 200);
            assertThat(active.text("state")).isEqualTo("active");
            assertThat(reader.list("/grants").size()).isOne();
            return new Pairing(
                    active.one(), phone.owner, generation, phone.keys, scopes, expires, Instant.now());
        }

        JsonObject keys(Pairing pin, EndpointKeys.Day... days) throws Exception {
            JsonObject[] sealed = new JsonObject[days.length];
            for (int i = 0; i < days.length; i++) sealed[i] = phone.keys.wrap(days[i], pin, pin.version);
            var job = batch(sealed);
            job.addProperty("grantVersion", pin.version);
            job.addProperty("deviceId", pin.browser);
            return job;
        }
    }
}
