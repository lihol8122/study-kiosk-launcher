package com.study.kiosklauncher;

/**
 * Pure Java 8 policy calculator for app time limits, bedtime windows, sync backoff, and HTTPS URLs.
 */
public final class TimePolicyCalculator {

    public static final long BASE_SYNC_INTERVAL_MS = 20_000L;
    public static final long MAX_SYNC_BACKOFF_MS = 300_000L;
    public static final int MAX_LIMIT_MINUTES = 1440;

    private TimePolicyCalculator() {
    }

    public static long computeEffectiveLaunchMs(int sessionLimitMin, int dailyLimitMin, long remainingDailyMs) {
        long dailyMs = dailyLimitMin > 0 ? Math.max(0L, remainingDailyMs) : Long.MAX_VALUE;
        long sessionMs = sessionLimitMin > 0
                ? Math.min(sessionLimitMin, MAX_LIMIT_MINUTES) * 60_000L
                : Long.MAX_VALUE;
        return Math.min(dailyMs, sessionMs);
    }

    public static long computeRemainingDailyMs(int dailyLimitMin, long usedTodayMs) {
        if (dailyLimitMin <= 0) {
            return Long.MAX_VALUE;
        }
        long totalMs = Math.min(dailyLimitMin, MAX_LIMIT_MINUTES) * 60_000L;
        long used = Math.max(0L, usedTodayMs);
        return Math.max(0L, totalMs - used);
    }

    public static int parseHhmmToMinutes(String hhmm) {
        if (hhmm == null) return -1;
        String trimmed = hhmm.trim();
        String[] parts = trimmed.split(":");
        if (parts.length != 2 || parts[1].length() != 2) return -1;
        try {
            int h = Integer.parseInt(parts[0]);
            int m = Integer.parseInt(parts[1]);
            if (h < 0 || h > 23 || m < 0 || m > 59) return -1;
            return h * 60 + m;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static boolean isInBedtimeWindow(boolean enabled, String startHhmm, String endHhmm, int currentMinuteOfDay) {
        if (!enabled || currentMinuteOfDay < 0 || currentMinuteOfDay >= 24 * 60) {
            return false;
        }
        int startMin = parseHhmmToMinutes(startHhmm);
        int endMin = parseHhmmToMinutes(endHhmm);
        if (startMin < 0 || endMin < 0 || startMin == endMin) {
            return false;
        }
        if (startMin < endMin) {
            return currentMinuteOfDay >= startMin && currentMinuteOfDay < endMin;
        }
        return currentMinuteOfDay >= startMin || currentMinuteOfDay < endMin;
    }

    public static long computeSyncBackoffMs(int consecutiveFailures) {
        if (consecutiveFailures <= 0) {
            return BASE_SYNC_INTERVAL_MS;
        }
        int shift = Math.min(consecutiveFailures, 4);
        long delay = BASE_SYNC_INTERVAL_MS << shift;
        return Math.min(MAX_SYNC_BACKOFF_MS, delay);
    }

    /** Enforces HTTPS-only server URLs (SECURITY-01). */
    public static boolean isAllowedServerUrl(String url) {
        if (url == null) return false;
        String trimmed = url.trim();
        if (!trimmed.startsWith("https://")) return false;
        if (trimmed.length() <= "https://".length() || trimmed.length() > 512) return false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (Character.isWhitespace(c) || c < 0x21) return false;
        }
        String rest = trimmed.substring("https://".length());
        int slashIdx = rest.indexOf('/');
        String host = slashIdx >= 0 ? rest.substring(0, slashIdx) : rest;
        return !host.isEmpty() && !host.startsWith(".") && !host.endsWith(".");
    }
}
