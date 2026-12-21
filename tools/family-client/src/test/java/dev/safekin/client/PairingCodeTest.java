package dev.safekin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PairingCodeTest {
    private static final String CODE = "Ab3-_Zy9".repeat(5) + "Q1w";

    @Test
    void aTypedPastedOrScannedCodeIsReadWithoutChangingAnyCharacter() {
        assertEquals(TrialSender.CODE_LENGTH, CODE.length());
        assertEquals(CODE, TrialSender.code(CODE));
        assertEquals(CODE, TrialSender.code(" " + CODE.replaceAll("(.{4})", "$1 ") + "\n"));
        assertEquals(CODE, TrialSender.code("safekin:trial:v1:" + CODE));
        assertEquals("", TrialSender.code(null));
        // Case and look-alike characters are never folded. A near miss stays a mismatch.
        assertEquals(CODE.toLowerCase(), TrialSender.code(CODE.toLowerCase()));
    }
}
