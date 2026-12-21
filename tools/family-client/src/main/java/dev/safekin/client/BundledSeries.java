package dev.safekin.client;

import static dev.safekin.client.Wire.JSON;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** The packaged fictional visit, remapped so its last value lands on the last day of the window. */
final class BundledSeries implements DailySource {
    @Override
    public Origin origin() {
        return Origin.BUNDLED;
    }

    @Override
    public List<Integer> window(String metric, LocalDate first, int days) throws IOException {
        try (InputStream in = BundledSeries.class.getResourceAsStream("/visit.json")) {
            if (in == null) throw new TrialException("Missing synthetic visit fixture.");
            var fixture =
                    JSON.fromJson(new String(in.readAllBytes(), StandardCharsets.UTF_8), JsonObject.class);
            boolean sleep = "sleep".equals(metric);
            var values = fixture.getAsJsonArray(sleep ? "sleepMinutes" : "steps");
            if (days < 1 || days > values.size()) throw new IOException("Unsupported synthetic range.");
            var window = new ArrayList<Integer>(days);
            for (int n = 0; n < days; n++) {
                var item = values.get(values.size() - days + n);
                window.add(item.isJsonNull() ? null : Math.multiplyExact(item.getAsInt(), sleep ? 60 : 1));
            }
            return window;
        }
    }

    /** A fictional correction that differs for every revision. */
    @Override
    public Integer revised(String metric, LocalDate day, int publishedRevision) {
        return Math.addExact("steps".equals(metric) ? 4900 : 25200, publishedRevision);
    }
}
