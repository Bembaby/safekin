package dev.safekin.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

public final class Bytes {
    private static final SecureRandom RANDOM = new SecureRandom();

    private Bytes() {}

    public static String token() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return encode(bytes);
    }

    public static String digest(String text) {
        return digest(text.getBytes(StandardCharsets.UTF_8));
    }

    public static String digest(byte[] value) {
        try {
            return encode(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    public static String encode(byte[] value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }

    /** Allow only the canonical unpadded form of each compact ES256 segment. */
    public static boolean signed(String compact) {
        if (compact == null) return false;
        String[] parts = compact.split("\\.", -1);
        if (parts.length != 3 || parts[2].length() != 86) return false;
        try {
            for (var part : parts) {
                if (part.isEmpty() || !encode(Base64.getUrlDecoder().decode(part)).equals(part)) return false;
            }
            return true;
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    public static boolean equal(String first, String second) {
        return first != null
                && second != null
                && MessageDigest.isEqual(
                        first.getBytes(StandardCharsets.UTF_8), second.getBytes(StandardCharsets.UTF_8));
    }
}
