package dev.safekin.service.history;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.nimbusds.jose.EncryptionMethod;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWEAlgorithm;
import com.nimbusds.jose.JWEHeader;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.DirectEncrypter;
import dev.safekin.service.Failure;
import java.security.SecureRandom;
import org.junit.jupiter.api.Test;

class AuthenticityTest {
    @Test
    void anEncryptedDayIsAcceptedOnlyAtTheOneFixedLength() throws Exception {
        String accepted = day(128);
        assertDoesNotThrow(() -> Authenticity.checkJwe(accepted, false));
        for (int bytes : new int[] {1, 104, 127, 129, 1024}) {
            String other = day(bytes);
            assertThrows(Failure.class, () -> Authenticity.checkJwe(other, false));
        }
        // A day is never accepted in place of a wrapped key.
        assertThrows(Failure.class, () -> Authenticity.checkJwe(accepted, true));
    }

    private static String day(int bytes) throws Exception {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        var jwe =
                new JWEObject(
                        new JWEHeader.Builder(JWEAlgorithm.DIR, EncryptionMethod.A256GCM)
                                .type(new JOSEObjectType("safekin-day+jwe"))
                                .build(),
                        new Payload("x".repeat(bytes)));
        jwe.encrypt(new DirectEncrypter(key));
        return jwe.serialize();
    }
}
