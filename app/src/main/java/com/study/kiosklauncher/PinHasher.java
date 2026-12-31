package com.study.kiosklauncher;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Locale;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Pure Java 8 adaptive PIN hashing utility (PBKDF2-HMAC-SHA256, 100,000 iterations, 16-byte salt).
 * Maintains seamless backward compatibility with legacy unsalted SHA-256 hashes for zero-lockout migration.
 */
public final class PinHasher {

    public static final String PREFIX = "pbkdf2_sha256";
    public static final int DEFAULT_ITERATIONS = 100_000;
    public static final int SALT_BYTES = 16;
    public static final int KEY_BITS = 256;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    public static final class VerifyResult {
        public final boolean valid;
        public final boolean needsUpgrade;

        public VerifyResult(boolean valid, boolean needsUpgrade) {
            this.valid = valid;
            this.needsUpgrade = needsUpgrade;
        }
    }

    private PinHasher() {
    }

    public static String hashPin(String pin) {
        if (pin == null) {
            throw new IllegalArgumentException("PIN must not be null");
        }
        byte[] salt = new byte[SALT_BYTES];
        SECURE_RANDOM.nextBytes(salt);
        return hashPinWithSalt(pin, salt, DEFAULT_ITERATIONS);
    }

    public static String hashPinWithSalt(String pin, byte[] salt, int iterations) {
        if (pin == null || salt == null || salt.length < 8 || iterations < 1000) {
            throw new IllegalArgumentException("Invalid PBKDF2 parameters");
        }
        byte[] derived = pbkdf2(pin.toCharArray(), salt, iterations, KEY_BITS);
        return PREFIX + "$" + iterations + "$" + toHex(salt) + "$" + toHex(derived);
    }

    public static boolean isPbkdf2Hash(String storedHash) {
        return storedHash != null && storedHash.startsWith(PREFIX + "$");
    }

    public static VerifyResult verifyPin(String inputPin, String storedHash) {
        if (inputPin == null || storedHash == null || storedHash.isEmpty()) {
            return new VerifyResult(false, false);
        }
        if (isPbkdf2Hash(storedHash)) {
            String[] parts = storedHash.split("\\$");
            if (parts.length != 4) {
                return new VerifyResult(false, false);
            }
            int iterations;
            try {
                iterations = Integer.parseInt(parts[1]);
            } catch (NumberFormatException e) {
                return new VerifyResult(false, false);
            }
            if (iterations < 1000 || iterations > 2_000_000) {
                return new VerifyResult(false, false);
            }
            byte[] salt = fromHex(parts[2]);
            byte[] expected = fromHex(parts[3]);
            if (salt == null || expected == null || salt.length < 8 || expected.length == 0) {
                return new VerifyResult(false, false);
            }
            byte[] actual = pbkdf2(inputPin.toCharArray(), salt, iterations, expected.length * 8);
            boolean ok = MessageDigest.isEqual(actual, expected);
            return new VerifyResult(ok, ok && iterations < DEFAULT_ITERATIONS);
        }

        // Legacy unsalted SHA-256 fallback: verify in constant time and signal upgrade on match.
        byte[] expectedLegacy = fromHex(storedHash);
        if (expectedLegacy == null || expectedLegacy.length != 32) {
            return new VerifyResult(false, false);
        }
        byte[] actualLegacy = sha256Bytes(inputPin);
        boolean ok = MessageDigest.isEqual(actualLegacy, expectedLegacy);
        return new VerifyResult(ok, ok);
    }

    public static String legacySha256(String input) {
        return toHex(sha256Bytes(input));
    }

    private static byte[] sha256Bytes(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static byte[] pbkdf2(char[] password, byte[] salt, int iterations, int keyBits) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, keyBits);
        try {
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return skf.generateSecret(spec).getEncoded();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new IllegalStateException("PBKDF2WithHmacSHA256 unavailable", e);
        } finally {
            spec.clearPassword();
        }
    }

    static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b & 0xff));
        }
        return sb.toString();
    }

    static byte[] fromHex(String hex) {
        if (hex == null || (hex.length() % 2) != 0) {
            return null;
        }
        int len = hex.length() / 2;
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                return null;
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}
