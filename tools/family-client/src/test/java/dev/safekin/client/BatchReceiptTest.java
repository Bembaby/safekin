package dev.safekin.client;

import static dev.safekin.client.Wire.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BatchReceiptTest {
    private final String delivery = UUID.randomUUID().toString();
    private final String request =
            JSON.toJson(object("deliveryId", delivery, "entries", List.of(object(), object())));

    private JsonObject receipt() {
        return object(
                "deliveryId",
                delivery,
                "committedAt",
                "2026-12-15T12:00:00Z",
                "applied",
                1,
                "duplicate",
                1,
                "stale",
                0,
                "outcomes",
                List.of(object("index", 1, "result", "applied"), object("index", 0, "result", "duplicate")));
    }

    @Test
    void oneCompleteResultForEachInputRegardlessOfOrder() {
        assertDoesNotThrow(() -> BatchReceipt.confirm(request, receipt()));
        var replay = receipt();
        replay.addProperty("applied", 0);
        replay.addProperty("duplicate", 2);
        replay.getAsJsonArray("outcomes").get(0).getAsJsonObject().addProperty("result", "duplicate");
        assertDoesNotThrow(() -> BatchReceipt.confirm(request, replay));
    }

    @Test
    void rejectMissingUnknownInconsistentAndUnboundFields() {
        var fields = receipt().keySet();
        for (String key : fields) {
            var bad = receipt();
            bad.remove(key);
            assertThrows(IOException.class, () -> BatchReceipt.confirm(request, bad));
        }
        for (var entry :
                object(
                                "deliveryId",
                                UUID.randomUUID().toString(),
                                "committedAt",
                                "invalid",
                                "applied",
                                2,
                                "duplicate",
                                -1,
                                "stale",
                                1,
                                "extra",
                                "fictional-private-marker",
                                "outcomes",
                                List.of(object("index", 1, "result", "applied")))
                        .entrySet()) {
            var bad = receipt();
            bad.add(entry.getKey(), entry.getValue());
            assertThrows(IOException.class, () -> BatchReceipt.confirm(request, bad));
        }
        var strings = receipt();
        strings.addProperty("stale", "0");
        assertThrows(IOException.class, () -> BatchReceipt.confirm(request, strings));
    }

    @Test
    void rejectRepeatedIndicesOrHiddenStaleOutcomesEvenIfTotalsLookRight() {
        for (var row :
                List.of(
                        object("index", 0, "result", "applied"),
                        object("index", 2, "result", "applied"),
                        object("index", 1, "result", "stale"),
                        object("index", 1, "result", "other"),
                        object("index", "1", "result", "applied"),
                        object("index", 1, "result", "applied", "value", 42))) {
            var bad = receipt();
            bad.getAsJsonArray("outcomes").set(0, row);
            assertThrows(IOException.class, () -> BatchReceipt.confirm(request, bad));
        }
    }
}
