package dev.safekin.client;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonNull;
import dev.safekin.client.Wire.Reply;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class WithdrawalResponseTest {
    private static final String CONTROL = "private, no-store";
    private static final String POLICY = "/me/upload-policy";
    private static final String TIME = "2026-12-01T15:00:00Z";

    @Test
    void grantWithdrawalNeedsTheDocumentedPrivateResponse() throws Exception {
        String path = "/me/grants/00000000-0000-4000-8000-000000000001";
        var empty = new Reply(204, JsonNull.INSTANCE, null);
        Wire.verifyApiResponse(path, "DELETE", empty, CONTROL);
        assertThrows(IOException.class, () -> Wire.verifyApiResponse(path, "DELETE", empty, "no-cache"));
        assertThrows(IOException.class, () -> Wire.verifyApiResponse(path, "DELETE", empty, null));
        assertThrows(
                IOException.class,
                () -> Wire.verifyApiResponse(path, "DELETE", new Reply(200, Wire.object(), null), CONTROL));
        assertThrows(IOException.class, () -> Wire.verifyApiResponse(POLICY, "DELETE", empty, CONTROL));
    }

    @Test
    void aQueuedRequestAloneCannotConfirmThatPublishedDataWasRemoved() throws Exception {
        var valid = Wire.object("disabledAt", TIME, "liveDataRemoved", true);
        for (String path : new String[] {POLICY, "/me"}) {
            Wire.verifyApiResponse(path, "DELETE", new Reply(202, valid, null), CONTROL);
            for (var data :
                    java.util.List.of(
                            JsonNull.INSTANCE,
                            Wire.object(),
                            Wire.object("disabledAt", TIME),
                            Wire.object("disabledAt", TIME, "liveDataRemoved", "true"),
                            Wire.object("disabledAt", TIME, "liveDataRemoved", false),
                            Wire.object("disabledAt", "tomorrow", "liveDataRemoved", true))) {
                assertThrows(
                        IOException.class,
                        () -> Wire.verifyApiResponse(path, "DELETE", new Reply(202, data, null), CONTROL));
            }
        }
    }

    @Test
    void enrollmentAndInvitationNeedCreatedStatuses() throws Exception {
        for (String path : new String[] {"/me/devices", "/me/invitations"}) {
            Wire.verifyApiResponse(path, "POST", new Reply(201, Wire.object(), null), CONTROL);
            assertThrows(
                    IOException.class,
                    () -> Wire.verifyApiResponse(path, "POST", new Reply(200, Wire.object(), null), CONTROL));
        }
        Wire.verifyApiResponse("/me/summary-batches", "POST", new Reply(200, Wire.object(), null), CONTROL);
    }
}
