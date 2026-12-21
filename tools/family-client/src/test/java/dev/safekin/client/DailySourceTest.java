package dev.safekin.client;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.crypto.DirectDecrypter;
import dev.safekin.client.DailySource.Origin;
import dev.safekin.client.DailySource.Planned;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DailySourceTest {
    private static final LocalDate FIRST = LocalDate.parse("2026-12-01");

    /** A phone store with one fixed answer per metric. */
    private record Fixed(Origin origin, List<Integer> steps, List<Integer> sleep, Integer now)
            implements DailySource {
        @Override
        public List<Integer> window(String metric, LocalDate first, int days) {
            return "steps".equals(metric) ? steps : sleep;
        }

        @Override
        public Integer revised(String metric, LocalDate day, int publishedRevision) {
            return now;
        }
    }

    private static Fixed phone(List<Integer> steps, List<Integer> sleep, Integer now) {
        return new Fixed(Origin.HEALTH_CONNECT_EMULATOR, steps, sleep, now);
    }

    @Test
    void aMissingDayStaysAGapAndAReportedZeroIsSent() throws Exception {
        var source = phone(Arrays.asList(4200, null, 0), Arrays.asList(null, 25200, null), null);
        assertEquals(
                List.of(
                        new Planned("steps", FIRST, 4200),
                        new Planned("steps", FIRST.plusDays(2), 0),
                        new Planned("sleep", FIRST.plusDays(1), 25200)),
                DailySource.plan(source, List.of("steps", "sleep"), FIRST, 3));
        var empty = phone(Arrays.asList(null, null, null), null, null);
        assertTrue(DailySource.plan(empty, List.of("steps"), FIRST, 3).isEmpty());
    }

    @Test
    void aSourceCannotChangeTheDateRangeMetricOrSign() {
        var shorter = phone(List.of(1, 2), List.of(), null);
        assertThrows(IOException.class, () -> DailySource.plan(shorter, List.of("steps"), FIRST, 3));
        var missing = phone(null, null, null);
        assertThrows(IOException.class, () -> DailySource.plan(missing, List.of("steps"), FIRST, 3));
        var negative = phone(Arrays.asList(1, -1, 2), null, -5);
        assertThrows(IOException.class, () -> DailySource.plan(negative, List.of("steps"), FIRST, 3));
        assertThrows(IOException.class, () -> DailySource.current(negative, "steps", FIRST, 1));
        assertThrows(
                IllegalArgumentException.class, () -> DailySource.plan(negative, List.of("heart"), FIRST, 3));
    }

    @Test
    void aCorrectionUsesTheCurrentValueAndNeverTurnsAnAbsentDayIntoZero() throws Exception {
        assertEquals(4570, DailySource.current(phone(null, null, 4570), "steps", FIRST, 1));
        assertEquals(0, DailySource.current(phone(null, null, 0), "steps", FIRST, 1));
        var gone =
                assertThrows(
                        TrialException.class,
                        () -> DailySource.current(phone(null, null, null), "steps", FIRST, 1));
        assertTrue(gone.getMessage().contains("Remove the day"));
    }

    @Test
    void theBundledSeriesKeepsItsOrderUnitsGapsAndFictionalCorrections() throws Exception {
        var bundled = new BundledSeries();
        assertEquals(Origin.BUNDLED, bundled.origin());
        var month = bundled.window("steps", FIRST, 30);
        var week = bundled.window("steps", FIRST, 7);
        assertEquals(30, month.size());
        assertEquals(month.subList(23, 30), week);
        var sleep = bundled.window("sleep", FIRST, 30);
        assertTrue(sleep.contains(null));
        assertTrue(sleep.stream().filter(v -> v != null).allMatch(v -> v % 60 == 0 && v > 3600));
        assertEquals(4902, bundled.revised("steps", FIRST, 2));
        assertEquals(25201, bundled.revised("sleep", FIRST, 1));
        assertThrows(IOException.class, () -> bundled.window("steps", FIRST, 0));
        assertThrows(IOException.class, () -> bundled.window("steps", FIRST, 36));
    }

    @Test
    void theEncryptedDayNamesItsOriginAndTheDefaultRemainsTheBundledLabel() throws Exception {
        var keys = new EndpointKeys(EndpointKeys.temporary(), EndpointKeys.temporary(), UUID.randomUUID());
        String owner = UUID.randomUUID().toString();
        String generation = UUID.randomUUID().toString();
        var phone = keys.seal(owner, generation, "sleep", FIRST, 25200, null, Origin.HEALTH_CONNECT_EMULATOR);
        var opened = open(phone);
        assertEquals("health-connect-emulator", opened.get("source").getAsString());
        assertEquals("phone-daily-v1", opened.get("calculation").getAsString());
        assertEquals("seconds", opened.get("unit").getAsString());
        assertEquals(25200, opened.get("value").getAsInt());
        assertEquals("complete", opened.get("quality").getAsString());
        assertEquals(5, opened.size());
        var bundled = open(keys.seal(owner, generation, "steps", FIRST, 4200, null));
        assertEquals("synthetic", bundled.get("source").getAsString());
        assertEquals("trial-v1", bundled.get("calculation").getAsString());
        var latest = DeliveryCheckpoint.Latest.of(phone);
        var corrected = keys.correct(owner, generation, latest, 26100, Origin.HEALTH_CONNECT_EMULATOR);
        assertEquals(2, corrected.revision);
        assertEquals("health-connect-emulator", open(corrected).get("source").getAsString());
        var removed = keys.correct(owner, generation, latest, null, Origin.HEALTH_CONNECT_EMULATOR);
        assertTrue(removed.deleted());
        assertFalse(removed.entry.has("ciphertext"));
    }

    @Test
    void everyEncryptedDayHasOneLengthWhateverItsValueOrOrigin() throws Exception {
        var keys = new EndpointKeys(EndpointKeys.temporary(), EndpointKeys.temporary(), UUID.randomUUID());
        String owner = UUID.randomUUID().toString();
        String generation = UUID.randomUUID().toString();
        for (var origin : Origin.values())
            for (String metric : List.of("steps", "sleep"))
                for (int value : new int[] {0, 9, 999, 1000, 25200, Integer.MAX_VALUE}) {
                    var day = keys.seal(owner, generation, metric, FIRST, value, null, origin);
                    String[] parts = day.entry.get("ciphertext").getAsString().split("\\.", -1);
                    assertEquals(171, parts[3].length());
                    assertEquals(value, open(day).get("value").getAsInt());
                }
        assertThrows(IllegalArgumentException.class, () -> EndpointKeys.padded("x".repeat(129)));
        assertThrows(IllegalArgumentException.class, () -> EndpointKeys.padded("\u00e9"));
    }

    @Test
    void aPreviewReadsTheSameClosedDaysThePolicyWillCoverAndSendsNothing() throws Exception {
        var seen = new ArrayList<String>();
        DailySource recording =
                new DailySource() {
                    @Override
                    public Origin origin() {
                        return Origin.HEALTH_CONNECT_EMULATOR;
                    }

                    @Override
                    public List<Integer> window(String metric, LocalDate first, int days) {
                        seen.add(metric + " " + first + " " + days);
                        return Arrays.asList(null, null, null, null, null, null, 6100);
                    }

                    @Override
                    public Integer revised(String metric, LocalDate day, int publishedRevision) {
                        return null;
                    }
                };
        // 03:30 UTC is still December 15 in New York, so the newest closed day is December 14.
        var clock = Clock.fixed(Instant.parse("2026-12-16T03:30:00Z"), ZoneOffset.UTC);
        try (var sender =
                TrialSender.recover(
                        EndpointKeys.temporary(),
                        EndpointKeys.temporary(),
                        clock,
                        new NoWithdrawal(),
                        new NoUpload(),
                        recording)) {
            var planned = sender.preview(true, false, 7);
            assertEquals(List.of(new Planned("steps", LocalDate.parse("2026-12-14"), 6100)), planned);
            assertEquals(List.of("steps 2026-12-08 7"), seen);
            assertThrows(TrialException.class, () -> sender.preview(false, false, 7));
            assertThrows(TrialException.class, () -> sender.preview(true, true, 10));
            assertEquals(TrialSender.Stage.SIGN_IN, sender.view().stage());
        }
    }

    private static JsonObject open(EndpointKeys.Day day) throws Exception {
        var field = EndpointKeys.Day.class.getDeclaredField("contentKey");
        field.setAccessible(true);
        var jwe = JWEObject.parse(day.entry.get("ciphertext").getAsString());
        assertEquals("safekin-day+jwe", jwe.getHeader().getType().getType());
        jwe.decrypt(new DirectDecrypter((byte[]) field.get(day)));
        return Wire.JSON.fromJson(jwe.getPayload().toString(), JsonObject.class);
    }

    /** Empty local journals, as on a first start. */
    private static final class NoWithdrawal implements WithdrawalJournal {
        @Override
        public Pending read() {
            return null;
        }

        @Override
        public void save(Pending request) {
            throw new AssertionError();
        }

        @Override
        public void confirmed(Pending request) {
            throw new AssertionError();
        }
    }

    private static final class NoUpload implements UploadJournal {
        @Override
        public String read() {
            return null;
        }

        @Override
        public void replace(String expected, String replacement) {
            throw new AssertionError();
        }

        @Override
        public void discard() {
            throw new AssertionError();
        }
    }
}
