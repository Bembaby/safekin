package dev.safekin.client;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Supplies the daily values one sender may publish. The sender never invents a value. A day without a usable
 * value stays a gap and nothing is sent for it.
 */
public interface DailySource {
    /** Where a value came from and which rule produced it. Browsers reject any other label. */
    enum Origin {
        /** The packaged fictional series. */
        BUNDLED("synthetic", "trial-v1"),
        /** Daily results computed on an emulator from records read through Health Connect. */
        HEALTH_CONNECT_EMULATOR("health-connect-emulator", "phone-daily-v1");

        final String source;
        final String calculation;

        Origin(String source, String calculation) {
            this.source = source;
            this.calculation = calculation;
        }
    }

    /** One value the wearer can review before it is encrypted. */
    record Planned(String metric, LocalDate day, int value) {
        @Override
        public String toString() {
            return "Planned daily value";
        }
    }

    /** The packaged fictional visit. It needs no phone records. */
    static DailySource bundled() {
        return new BundledSeries();
    }

    Origin origin();

    /**
     * Values for consecutive closed days starting at {@code first}, in day order. Steps are whole steps.
     * Sleep is whole seconds. A null element means no usable value.
     */
    List<Integer> window(String metric, LocalDate first, int days) throws IOException;

    /**
     * The value to send as the next revision of a day that was already published, or null when the source has
     * no usable value for that day now.
     */
    Integer revised(String metric, LocalDate day, int publishedRevision) throws IOException;

    /** Reads every offered metric once and drops gaps. A malformed answer stops the delivery. */
    static List<Planned> plan(DailySource source, List<String> metrics, LocalDate first, int days)
            throws IOException {
        var planned = new ArrayList<Planned>();
        for (String metric : metrics) {
            unit(metric);
            var values = source.window(metric, first, days);
            if (values == null || values.size() != days)
                throw new IOException("The daily source returned a different date range.");
            for (int n = 0; n < days; n++) {
                Integer value = values.get(n);
                if (value == null) continue;
                planned.add(new Planned(metric, first.plusDays(n), checked(value)));
            }
        }
        return List.copyOf(planned);
    }

    /** The current value for one published day. An absent value is never sent as zero. */
    static int current(DailySource source, String metric, LocalDate day, int publishedRevision)
            throws IOException {
        unit(metric);
        Integer value = source.revised(metric, day, publishedRevision);
        if (value == null)
            throw new TrialException("That day has no usable value now. Remove the day instead.");
        return checked(value);
    }

    static String unit(String metric) {
        return switch (metric) {
            case "steps" -> "steps";
            case "sleep" -> "seconds";
            default -> throw new IllegalArgumentException();
        };
    }

    private static int checked(int value) throws IOException {
        if (value < 0) throw new IOException("The daily source returned a negative value.");
        return value;
    }
}
