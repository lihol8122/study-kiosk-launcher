package com.study.kioskadmin;

import java.util.Locale;

/**
 * Pure Java 8 input validation utility for admin-app (FR-05, FR-08, SECURITY-01, SECURITY-05).
 */
public final class AdminInputValidator {

    private AdminInputValidator() {
    }

    public static boolean isValidDeviceId(String value) {
        if (value == null) return false;
        String s = value.trim().toUpperCase(Locale.US);
        return s.matches("^[A-Z0-9-]{4,32}$");
    }

    public static boolean isValidPairingCode(String value) {
        if (value == null) return false;
        String s = value.trim().toUpperCase(Locale.US);
        return s.matches("^[A-Z0-9]{4,16}$");
    }

    public static boolean isValidHttpsUrl(String value) {
        if (value == null) return false;
        String s = value.trim();
        if (!s.startsWith("https://") || s.length() <= "https://".length() || s.length() > 512) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c < 0x21) return false;
        }
        String rest = s.substring("https://".length());
        int slash = rest.indexOf('/');
        String host = slash >= 0 ? rest.substring(0, slash) : rest;
        return !host.isEmpty() && !host.startsWith(".") && !host.endsWith(".");
    }

    public static String normalizeServerUrl(String input, String defaultUrl) {
        String raw = (input == null || input.trim().isEmpty()) ? defaultUrl : input.trim();
        if (raw == null) return null;
        String stripped = raw.trim().replaceAll("/+$", "");
        return isValidHttpsUrl(stripped) ? stripped : null;
    }

    public static boolean isValidHhmm(String value) {
        return value != null && value.trim().matches("^([01]?\\d|2[0-3]):[0-5]\\d$");
    }

    public static boolean isValidPin(String value) {
        return value != null && value.trim().matches("^[0-9]{4,16}$");
    }
}
