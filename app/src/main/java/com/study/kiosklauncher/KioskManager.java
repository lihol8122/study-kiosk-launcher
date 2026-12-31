package com.study.kiosklauncher;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.UserManager;
import android.provider.Settings;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class KioskManager {

    private static final String TAG = "KioskManager";
    private static final String PREFS_NAME = "study_launcher_prefs";
    private static final String KEY_PIN_HASH = "admin_pin_hash";
    private static final String KEY_KIOSK_ACTIVE = "kiosk_active";
    private static final String KEY_ALLOWED_APPS = "allowed_packages";
    private static final String KEY_BLOCK_LINKS = "block_links_active";
    private static final String KEY_ACTIVE_PKG = "timer_active_pkg";
    private static final String KEY_ACTIVE_START_MS = "timer_active_start_ms";
    private static final String KEY_RELOCK_PENDING = "relock_on_resume";
    private static final String KEY_PIN_FAIL_COUNT = "pin_fail_count";
    private static final String KEY_PIN_LOCK_UNTIL = "pin_lock_until_ms";
    private static final String DEFAULT_PIN = "1234";
    private static final int PIN_FREE_ATTEMPTS = 5;
    private static final long PIN_LOCK_BASE_MS = 30_000L;
    private static final long PIN_LOCK_MAX_MS = 15 * 60_000L;

    private static final String[] USER_RESTRICTIONS = new String[]{
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA
    };

    private static final String[] KNOWN_BROWSERS = new String[]{
            "com.android.chrome",
            "com.sec.android.app.sbrowser",
            "org.mozilla.firefox",
            "com.microsoft.emmx",
            "com.naver.whale",
            "com.opera.browser",
            "com.android.browser"
    };

    private final Context context;
    private final DevicePolicyManager dpm;
    private final ComponentName adminComponent;
    private final SharedPreferences prefs;

    public KioskManager(Context context) {
        this.context = context.getApplicationContext();
        this.dpm = (DevicePolicyManager) this.context.getSystemService(Context.DEVICE_POLICY_SERVICE);
        this.adminComponent = KioskDeviceAdminReceiver.getComponentName(this.context);
        this.prefs = this.context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public boolean isDeviceOwner() {
        return dpm != null && dpm.isDeviceOwnerApp(context.getPackageName());
    }

    public boolean isInLockTaskMode() {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return false;
        return am.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE;
    }

    public boolean isKioskEnabledPref() {
        return prefs.getBoolean(KEY_KIOSK_ACTIVE, true);
    }

    public void setKioskEnabledPref(boolean enabled) {
        prefs.edit().putBoolean(KEY_KIOSK_ACTIVE, enabled).apply();
    }

    /**
     * Kiosk was switched off only so a system settings screen could be opened from the admin menu.
     * It is switched back on automatically the next time the launcher comes to the foreground.
     */
    public boolean isRelockPending() {
        return prefs.getBoolean(KEY_RELOCK_PENDING, false);
    }

    public void setRelockPending(boolean pending) {
        prefs.edit().putBoolean(KEY_RELOCK_PENDING, pending).apply();
    }

    /** The lock state the admin actually wants (ignores a temporary unlock for settings). */
    public boolean isKioskIntended() {
        return isKioskEnabledPref() || isRelockPending();
    }

    public boolean isLinkBlockingEnabled() {
        return prefs.getBoolean(KEY_BLOCK_LINKS, true);
    }

    public void setLinkBlockingEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_BLOCK_LINKS, enabled).apply();
    }

    public boolean isDarkTheme() {
        return prefs.getBoolean("dark_theme", true);
    }

    public void setDarkTheme(boolean dark) {
        prefs.edit().putBoolean("dark_theme", dark).apply();
    }

    public Set<String> getAllowedPackages() {
        Set<String> stored = prefs.getStringSet(KEY_ALLOWED_APPS, null);
        if (stored == null) {
            return new HashSet<>();
        }
        return new HashSet<>(stored);
    }

    public void setAllowedPackages(Set<String> packages) {
        prefs.edit().putStringSet(KEY_ALLOWED_APPS, new HashSet<>(packages)).apply();
    }

    public List<String> getAppOrder() {
        String raw = prefs.getString("app_order_list", "");
        List<String> order = new ArrayList<>();
        if (!raw.isEmpty()) {
            for (String s : raw.split("\\|")) {
                if (!s.trim().isEmpty()) {
                    order.add(s.trim());
                }
            }
        }
        return order;
    }

    public void saveAppOrder(List<String> orderedPackages) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < orderedPackages.size(); i++) {
            if (i > 0) sb.append("|");
            sb.append(orderedPackages.get(i));
        }
        prefs.edit().putString("app_order_list", sb.toString()).apply();
    }

    // ==================== App Time Limit & Extension ====================

    private String todayKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    public int getAppLimitMinutes(String pkg) {
        return prefs.getInt("limit_min_" + pkg, 0); // 0 = unlimited (daily total)
    }

    public void setAppLimitMinutes(String pkg, int minutes) {
        SharedPreferences.Editor ed = prefs.edit();
        ed.putInt("limit_min_" + pkg, Math.max(0, minutes));
        if (minutes <= 0) {
            ed.remove("rem_ms_" + pkg);
            ed.remove("rem_date_" + pkg);
        } else {
            ed.putLong("rem_ms_" + pkg, minutes * 60_000L);
            ed.putString("rem_date_" + pkg, todayKey());
        }
        ed.apply();
    }

    public int getSessionLimitMinutes(String pkg) {
        return prefs.getInt("session_limit_min_" + pkg, 0); // 0 = unlimited (single session)
    }

    public void setSessionLimitMinutes(String pkg, int minutes) {
        prefs.edit().putInt("session_limit_min_" + pkg, Math.max(0, minutes)).apply();
    }

    public boolean isBgAudioCountEnabled(String pkg) {
        return prefs.getBoolean("bg_audio_" + pkg, false);
    }

    public void setBgAudioCountEnabled(String pkg, boolean enabled) {
        prefs.edit().putBoolean("bg_audio_" + pkg, enabled).apply();
    }

    public long getEffectiveLaunchMs(String pkg) {
        int dailyMin = getAppLimitMinutes(pkg);
        int sessionMin = getSessionLimitMinutes(pkg);
        long dailyMs = dailyMin > 0 ? getRemainingMs(pkg) : Long.MAX_VALUE;
        return TimePolicyCalculator.computeEffectiveLaunchMs(sessionMin, dailyMin, dailyMs);
    }

    public long getRemainingMs(String pkg) {
        int limitMin = getAppLimitMinutes(pkg);
        if (limitMin <= 0) return Long.MAX_VALUE;

        String today = todayKey();
        String savedDate = prefs.getString("rem_date_" + pkg, "");
        if (!today.equals(savedDate)) {
            long resetMs = limitMin * 60_000L;
            prefs.edit()
                    .putLong("rem_ms_" + pkg, resetMs)
                    .putString("rem_date_" + pkg, today)
                    .apply();
            return resetMs;
        }
        return Math.max(0L, prefs.getLong("rem_ms_" + pkg, limitMin * 60_000L));
    }

    public void setRemainingMs(String pkg, long ms) {
        prefs.edit()
                .putLong("rem_ms_" + pkg, Math.max(0L, ms))
                .putString("rem_date_" + pkg, todayKey())
                .apply();
    }

    public void extendAppTimeMinutes(String pkg, int extraMinutes) {
        long current = getRemainingMs(pkg);
        if (current == Long.MAX_VALUE) return;
        long extra = Math.max(-1440, Math.min(1440, extraMinutes)) * 60_000L;
        setRemainingMs(pkg, current + extra);
    }

    public void resetAppTimeToday(String pkg) {
        int limitMin = getAppLimitMinutes(pkg);
        if (limitMin > 0) {
            setRemainingMs(pkg, limitMin * 60_000L);
        }
    }

    public boolean isAppTimeExpired(String pkg) {
        return getAppLimitMinutes(pkg) > 0 && getRemainingMs(pkg) <= 0L;
    }

    public int getUsedSecToday(String pkg) {
        String today = todayKey();
        String savedDate = prefs.getString("used_date_" + pkg, "");
        if (!today.equals(savedDate)) {
            return 0;
        }
        return Math.max(0, prefs.getInt("used_sec_" + pkg, 0));
    }

    public void addUsedSecToday(String pkg, int deltaSec) {
        if (deltaSec <= 0) return;
        int cur = getUsedSecToday(pkg);
        prefs.edit()
                .putInt("used_sec_" + pkg, cur + deltaSec)
                .putString("used_date_" + pkg, todayKey())
                .apply();
    }

    public boolean isBedtimeEnabled() {
        return prefs.getBoolean("bedtime_enabled", false);
    }

    public String getBedtimeStart() {
        return prefs.getString("bedtime_start", "23:00");
    }

    public String getBedtimeEnd() {
        return prefs.getString("bedtime_end", "07:00");
    }

    public void setBedtimeConfig(boolean enabled, String start, String end) {
        // A malformed time would silently switch the bedtime lock off, so keep the previous valid value instead.
        SharedPreferences.Editor ed = prefs.edit().putBoolean("bedtime_enabled", enabled);
        if (TimePolicyCalculator.parseHhmmToMinutes(start) >= 0) ed.putString("bedtime_start", start.trim());
        if (TimePolicyCalculator.parseHhmmToMinutes(end) >= 0) ed.putString("bedtime_end", end.trim());
        ed.apply();
    }

    public boolean isInBedtimeWindow() {
        if (!isBedtimeEnabled()) return false;
        try {
            java.util.Calendar cal = java.util.Calendar.getInstance();
            int nowMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE);
            return TimePolicyCalculator.isInBedtimeWindow(true, getBedtimeStart(), getBedtimeEnd(), nowMin);
        } catch (Exception e) {
            KioskLogger.w(TAG, "isInBedtimeWindow", "Failed to evaluate bedtime window", e);
            return false;
        }
    }

    public void startTimedSession(String pkg) {
        prefs.edit()
                .putString(KEY_ACTIVE_PKG, pkg)
                .putLong(KEY_ACTIVE_START_MS, System.currentTimeMillis())
                .apply();
    }

    public String getActiveTimedPkg() {
        return prefs.getString(KEY_ACTIVE_PKG, null);
    }

    public void stopTimedSessionAndDeduct() {
        String activePkg = prefs.getString(KEY_ACTIVE_PKG, null);
        long startMs = prefs.getLong(KEY_ACTIVE_START_MS, 0L);
        prefs.edit()
                .remove(KEY_ACTIVE_PKG)
                .remove(KEY_ACTIVE_START_MS)
                .apply();

        if (activePkg != null && startMs > 0L) {
            long elapsed = Math.max(0L, System.currentTimeMillis() - startMs);
            addUsedSecToday(activePkg, (int) (elapsed / 1000L));
            if (getAppLimitMinutes(activePkg) > 0) {
                long rem = getRemainingMs(activePkg);
                if (rem != Long.MAX_VALUE) {
                    setRemainingMs(activePkg, Math.max(0L, rem - elapsed));
                }
            }
        }
    }

    // ==================== Kiosk / Device Owner ====================

    public void updateLockTaskWhitelist() {
        if (!isDeviceOwner() || !isKioskEnabledPref()) return;
        try {
            String pkg = context.getPackageName();
            Set<String> allowed = getAllowedPackages();
            Set<String> lockPackages = new LinkedHashSet<>();
            lockPackages.add(pkg);

            for (String appPkg : allowed) {
                if (!isAppTimeExpired(appPkg)) {
                    lockPackages.add(appPkg);
                }
            }

            if (lockPackages.contains("com.samsung.android.spay")
                    || lockPackages.contains("com.samsung.android.spaymini")) {
                lockPackages.add("com.samsung.android.spayfw");
                lockPackages.add("com.osp.app.signin");
                lockPackages.add("com.samsung.android.authfw");
                lockPackages.add("com.samsung.android.samsungpass");
            }

            // Gemini (com.google.android.apps.bard) runs its UI inside the Google App shell
            if (lockPackages.contains("com.google.android.apps.bard")) {
                lockPackages.add("com.google.android.googlequicksearchbox");
                lockPackages.add("com.google.android.gms");
                lockPackages.add("com.google.android.tts");
            }

            String imePkg = getDefaultImePackage();
            if (imePkg != null && !imePkg.isEmpty()) {
                lockPackages.add(imePkg);
            }

            dpm.setLockTaskPackages(adminComponent, lockPackages.toArray(new String[0]));
        } catch (Exception e) {
            KioskLogger.w(TAG, "updateLockTaskWhitelist", "Failed to update LockTask packages", e);
        }
    }

    public void forceStopAppIfOwner(String pkg) {
        if (!isDeviceOwner() || pkg == null || pkg.equals(context.getPackageName())) return;
        try {
            dpm.setApplicationHidden(adminComponent, pkg, true);
            dpm.setApplicationHidden(adminComponent, pkg, false);
        } catch (Exception e) {
            KioskLogger.w(TAG, "forceStopAppIfOwner", "Failed to cycle app hidden state for " + pkg, e);
        }
    }

    public void enableKioskMode(Activity activity) {
        prefs.edit().putBoolean(KEY_KIOSK_ACTIVE, true).remove(KEY_RELOCK_PENDING).apply();
        if (!isDeviceOwner()) {
            return;
        }
        try {
            String pkg = context.getPackageName();
            updateLockTaskWhitelist();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                dpm.setLockTaskFeatures(adminComponent,
                        DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS
                                | DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO);
                // Keep status bar system info (clock, battery, signal) visible; LockTask still blocks pull-down shade & quick settings
                dpm.setStatusBarDisabled(adminComponent, false);
            } else {
                dpm.setStatusBarDisabled(adminComponent, true);
            }
            try {
                // Follow the device's original AOD and lockscreen settings
                dpm.setKeyguardDisabled(adminComponent, false);
                // Ensure auto screen-off respects phone's display timeout even when plugged into USB/charger
                dpm.setGlobalSetting(adminComponent, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, "0");
                // Auto-grant location permissions so remote location tracking works seamlessly
                dpm.setPermissionGrantState(adminComponent, pkg,
                        android.Manifest.permission.ACCESS_FINE_LOCATION,
                        DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED);
                dpm.setPermissionGrantState(adminComponent, pkg,
                        android.Manifest.permission.ACCESS_COARSE_LOCATION,
                        DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED);
                if (Build.VERSION.SDK_INT >= 33) {
                    // Android 13+: without this the remote admin message notification is silently dropped
                    dpm.setPermissionGrantState(adminComponent, pkg,
                            "android.permission.POST_NOTIFICATIONS",
                            DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED);
                }
            } catch (Exception e) {
                KioskLogger.w(TAG, "enableKioskMode", "Optional device policy setup failed", e);
            }

            for (String restriction : USER_RESTRICTIONS) {
                try {
                    dpm.addUserRestriction(adminComponent, restriction);
                } catch (Exception e) {
                    KioskLogger.w(TAG, "enableKioskMode", "Failed to add user restriction " + restriction, e);
                }
            }

            IntentFilter homeFilter = new IntentFilter(Intent.ACTION_MAIN);
            homeFilter.addCategory(Intent.CATEGORY_HOME);
            homeFilter.addCategory(Intent.CATEGORY_DEFAULT);
            dpm.addPersistentPreferredActivity(
                    adminComponent,
                    homeFilter,
                    new ComponentName(pkg, MainActivity.class.getName())
            );

            applyLinkBlockingPolicy();

            if (!isInLockTaskMode()) {
                activity.startLockTask();
            }
        } catch (Exception e) {
            KioskLogger.e(TAG, "enableKioskMode", "Failed to enable kiosk mode", e);
        }
    }

    public void applyLinkBlockingPolicy() {
        if (!isDeviceOwner()) return;
        String pkg = context.getPackageName();
        boolean block = isLinkBlockingEnabled() && isKioskEnabledPref();

        try {
            dpm.clearPackagePersistentPreferredActivities(adminComponent, pkg);
        } catch (Exception e) {
            KioskLogger.w(TAG, "applyLinkBlockingPolicy", "Failed to clear preferred activities", e);
        }

        if (isKioskEnabledPref()) {
            try {
                IntentFilter homeFilter = new IntentFilter(Intent.ACTION_MAIN);
                homeFilter.addCategory(Intent.CATEGORY_HOME);
                homeFilter.addCategory(Intent.CATEGORY_DEFAULT);
                dpm.addPersistentPreferredActivity(
                        adminComponent,
                        homeFilter,
                        new ComponentName(pkg, MainActivity.class.getName())
                );
            } catch (Exception e) {
                KioskLogger.w(TAG, "applyLinkBlockingPolicy", "Failed to set persistent home activity", e);
            }
        }

        if (block) {
            for (String scheme : new String[]{"http", "https"}) {
                try {
                    IntentFilter webFilter = new IntentFilter(Intent.ACTION_VIEW);
                    webFilter.addCategory(Intent.CATEGORY_DEFAULT);
                    webFilter.addCategory(Intent.CATEGORY_BROWSABLE);
                    webFilter.addDataScheme(scheme);
                    dpm.addPersistentPreferredActivity(
                            adminComponent,
                            webFilter,
                            new ComponentName(pkg, LinkBlockerActivity.class.getName())
                    );
                } catch (Exception e) {
                    KioskLogger.w(TAG, "applyLinkBlockingPolicy", "Failed to set link blocker for " + scheme, e);
                }
            }

            Set<String> allowed = getAllowedPackages();
            for (String browserPkg : KNOWN_BROWSERS) {
                if (!allowed.contains(browserPkg)) {
                    try {
                        dpm.setApplicationHidden(adminComponent, browserPkg, true);
                    } catch (Exception e) {
                        KioskLogger.w(TAG, "applyLinkBlockingPolicy", "Failed to hide browser " + browserPkg, e);
                    }
                }
            }
        } else {
            for (String browserPkg : KNOWN_BROWSERS) {
                try {
                    dpm.setApplicationHidden(adminComponent, browserPkg, false);
                } catch (Exception e) {
                    KioskLogger.w(TAG, "applyLinkBlockingPolicy", "Failed to unhide browser " + browserPkg, e);
                }
            }
        }
    }

    /** Switches kiosk off just long enough to use a system settings screen; see {@link #isRelockPending()}. */
    public void disableKioskModeTemporarily(Activity activity) {
        boolean wasIntended = isKioskIntended();
        disableKioskMode(activity);
        if (wasIntended) {
            setRelockPending(true);
        }
    }

    public void disableKioskMode(Activity activity) {
        prefs.edit().putBoolean(KEY_KIOSK_ACTIVE, false).remove(KEY_RELOCK_PENDING).apply();
        try {
            if (isInLockTaskMode()) {
                activity.stopLockTask();
            }
        } catch (Exception e) {
            KioskLogger.w(TAG, "disableKioskMode", "Failed to stopLockTask", e);
        }

        if (!isDeviceOwner()) {
            return;
        }

        try {
            dpm.setStatusBarDisabled(adminComponent, false);
            try {
                dpm.setKeyguardDisabled(adminComponent, false);
            } catch (Exception e) {
                KioskLogger.w(TAG, "disableKioskMode", "Failed to re-enable keyguard", e);
            }
            for (String restriction : USER_RESTRICTIONS) {
                try {
                    dpm.clearUserRestriction(adminComponent, restriction);
                } catch (Exception e) {
                    KioskLogger.w(TAG, "disableKioskMode", "Failed to clear restriction " + restriction, e);
                }
            }
            dpm.clearPackagePersistentPreferredActivities(adminComponent, context.getPackageName());
            dpm.setLockTaskPackages(adminComponent, new String[]{});

            for (String browserPkg : KNOWN_BROWSERS) {
                try {
                    dpm.setApplicationHidden(adminComponent, browserPkg, false);
                } catch (Exception e) {
                    KioskLogger.w(TAG, "disableKioskMode", "Failed to unhide browser " + browserPkg, e);
                }
            }
        } catch (Exception e) {
            KioskLogger.e(TAG, "disableKioskMode", "Failed to disable kiosk mode", e);
        }
    }

    public boolean clearDeviceOwner(Activity activity) {
        disableKioskMode(activity);
        if (!isDeviceOwner()) {
            return false;
        }
        try {
            dpm.clearDeviceOwnerApp(context.getPackageName());
            return true;
        } catch (Exception e) {
            KioskLogger.e(TAG, "clearDeviceOwner", "Failed to clear Device Owner", e);
            return false;
        }
    }

    public boolean isDefaultPin() {
        return prefs.getString(KEY_PIN_HASH, null) == null;
    }

    /** Milliseconds until another PIN attempt is accepted; 0 when not locked out. */
    public long getPinLockRemainingMs() {
        long until = prefs.getLong(KEY_PIN_LOCK_UNTIL, 0L);
        long remaining = until - System.currentTimeMillis();
        if (remaining <= 0L) return 0L;
        // Guards against the clock having been moved backwards while a lockout was running
        return Math.min(remaining, PIN_LOCK_MAX_MS);
    }

    /**
     * Checks the admin PIN with PBKDF2-HMAC-SHA256 (auto-upgrading legacy unsalted SHA-256 hashes).
     * After {@value #PIN_FREE_ATTEMPTS} consecutive wrong attempts each further miss locks PIN entry
     * for 30s, 1min, 2min ... up to 15min.
     */
    public boolean verifyPin(String pin) {
        if (pin == null || getPinLockRemainingMs() > 0L) return false;
        String storedHash = prefs.getString(KEY_PIN_HASH, null);
        boolean ok;
        if (storedHash == null) {
            ok = DEFAULT_PIN.equals(pin);
        } else {
            PinHasher.VerifyResult result = PinHasher.verifyPin(pin, storedHash);
            ok = result.valid;
            if (ok && result.needsUpgrade) {
                prefs.edit().putString(KEY_PIN_HASH, PinHasher.hashPin(pin)).apply();
                KioskLogger.i(TAG, "verifyPin", "Upgraded legacy PIN hash to PBKDF2-HMAC-SHA256");
            }
        }
        if (ok) {
            clearPinLockout();
            return true;
        }
        int fails = prefs.getInt(KEY_PIN_FAIL_COUNT, 0) + 1;
        SharedPreferences.Editor ed = prefs.edit().putInt(KEY_PIN_FAIL_COUNT, fails);
        if (fails >= PIN_FREE_ATTEMPTS) {
            int shift = Math.min(fails - PIN_FREE_ATTEMPTS, 10);
            long lockMs = Math.min(PIN_LOCK_MAX_MS, PIN_LOCK_BASE_MS << shift);
            ed.putLong(KEY_PIN_LOCK_UNTIL, System.currentTimeMillis() + lockMs);
        }
        ed.apply();
        return false;
    }

    private void clearPinLockout() {
        prefs.edit().remove(KEY_PIN_FAIL_COUNT).remove(KEY_PIN_LOCK_UNTIL).apply();
    }

    public void setPin(String newPin) {
        prefs.edit()
                .putString(KEY_PIN_HASH, PinHasher.hashPin(newPin))
                .remove(KEY_PIN_FAIL_COUNT)
                .remove(KEY_PIN_LOCK_UNTIL)
                .apply();
    }

    public void resetPinToDefault() {
        prefs.edit()
                .remove(KEY_PIN_HASH)
                .remove(KEY_PIN_FAIL_COUNT)
                .remove(KEY_PIN_LOCK_UNTIL)
                .apply();
    }

    public String getAdbCommand() {
        return "adb shell dpm set-device-owner "
                + context.getPackageName() + "/.KioskDeviceAdminReceiver";
    }

    public String getDefaultImePackage() {
        try {
            String imeId = Settings.Secure.getString(
                    context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            if (imeId != null && imeId.contains("/")) {
                return imeId.substring(0, imeId.indexOf('/'));
            }
        } catch (Exception e) {
            KioskLogger.w(TAG, "getDefaultImePackage", "Failed to query default IME", e);
        }
        return null;
    }
}
