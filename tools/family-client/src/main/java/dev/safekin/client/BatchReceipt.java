package dev.safekin.client;

import static dev.safekin.client.Wire.*;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.time.Instant;
import java.util.Set;

/** Receipt validation precedes every durable cursor change, including an identical replay. */
final class BatchReceipt {
    private BatchReceipt() {}

    static void confirm(String bytes, JsonObject response) throws IOException {
        try {
            var request = JSON.fromJson(bytes, JsonObject.class);
            int size = request.getAsJsonArray("entries").size();
            var results = response.getAsJsonArray("outcomes");
            if (size < 1
                    || size > 100
                    || results.size() != size
                    || !response.keySet()
                            .equals(
                                    Set.of(
                                            "deliveryId",
                                            "committedAt",
                                            "applied",
                                            "duplicate",
                                            "stale",
                                            "outcomes"))
                    || !id(request, "deliveryId").equals(id(response, "deliveryId"))
                    || number(response, "stale") != 0) throw invalid();
            Instant.parse(field(response, "committedAt"));
            var seen = new boolean[size];
            int applied = 0;
            for (var item : results) {
                var row = item.getAsJsonObject();
                if (!row.keySet().equals(Set.of("index", "result"))) throw invalid();
                int index = number(row, "index");
                if (index < 0 || index >= size || seen[index]) throw invalid();
                seen[index] = true;
                switch (field(row, "result")) {
                    case "applied" -> applied++;
                    case "duplicate" -> {}
                    default -> throw invalid();
                }
            }
            if (number(response, "applied") != applied || number(response, "duplicate") != size - applied)
                throw invalid();
        } catch (RuntimeException malformed) {
            throw invalid();
        }
    }

    private static int number(JsonObject object, String name) throws IOException {
        if (!object.getAsJsonPrimitive(name).isNumber()) throw invalid();
        return integer(object, name);
    }

    private static IOException invalid() {
        return new IOException("No matching delivery confirmation.");
    }
}
