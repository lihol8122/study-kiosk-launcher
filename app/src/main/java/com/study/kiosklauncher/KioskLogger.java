package com.study.kiosklauncher;

import android.util.Log;

/**
 * Structured lightweight logger for Android with secret redaction (SECURITY-03, SECURITY-15).
 */
public final class KioskLogger {

    private KioskLogger() {
    }

    public static String redact(String message) {
        if (message == null) return "";
        String out = message.replaceAll("(?i)(setpin:)\\S+", "$1[REDACTED]");
        out = out.replaceAll("(?i)(pairingCode[\"']?\\s*[:=]\\s*[\"']?)[^\"'\\s,}]+", "$1[REDACTED]");
        out = out.replaceAll("(?i)(pin[\"']?\\s*[:=]\\s*[\"']?)[^\"'\\s,}]+", "$1[REDACTED]");
        out = out.replaceAll("(?i)(Bearer\\s+)\\S+", "$1[REDACTED]");
        return out;
    }

    public static void i(String tag, String method, String message) {
        Log.i(tag, "[" + method + "] " + redact(message));
    }

    public static void w(String tag, String method, String message, Throwable t) {
        String safe = "[" + method + "] " + redact(message);
        if (t != null) {
            Log.w(tag, safe + " (" + t.getClass().getSimpleName() + ")");
        } else {
            Log.w(tag, safe);
        }
    }

    public static void e(String tag, String method, String message, Throwable t) {
        String safe = "[" + method + "] " + redact(message);
        if (t != null) {
            Log.e(tag, safe + " (" + t.getClass().getSimpleName() + ")");
        } else {
            Log.e(tag, safe);
        }
    }
}
