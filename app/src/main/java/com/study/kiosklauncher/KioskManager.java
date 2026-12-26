package com.study.kiosklauncher;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.UserManager;
import android.provider.Settings;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class KioskManager {

    private static final String PREFS_NAME = "study_launcher_prefs";
    private static final String KEY_PIN_HASH = "admin_pin_hash";
    private static final String KEY_KIOSK_ACTIVE = "kiosk_active";
    private static final String KEY_ALLOWED_APPS = "allowed_packages";
    private static final String KEY_BLOCK_LINKS = "block_links_active";
    private static final String DEFAULT_PIN = "1234";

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

    public boolean isLinkBlockingEnabled() {
        return prefs.getBoolean(KEY_BLOCK_LINKS, true);
    }

    public void setLinkBlockingEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_BLOCK_LINKS, enabled).apply();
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

    public void enableKioskMode(Activity activity) {
        setKioskEnabledPref(true);
        if (!isDeviceOwner()) {
            return;
        }
        try {
            String pkg = context.getPackageName();

            // Build LockTask whitelist: launcher + allowed apps + default keyboard
            Set<String> allowed = getAllowedPackages();
            Set<String> lockPackages = new LinkedHashSet<>();
            lockPackages.add(pkg);
            lockPackages.addAll(allowed);

            // Include Samsung Pay framework/auth helpers if Samsung Pay is whitelisted
            if (allowed.contains("com.samsung.android.spay")
                    || allowed.contains("com.samsung.android.spaymini")) {
                lockPackages.add("com.samsung.android.spayfw");
                lockPackages.add("com.osp.app.signin");
                lockPackages.add("com.samsung.android.authfw");
                lockPackages.add("com.samsung.android.samsungpass");
            }

            String imePkg = getDefaultImePackage();
            if (imePkg != null && !imePkg.isEmpty()) {
                lockPackages.add(imePkg);
            }

            dpm.setLockTaskPackages(adminComponent, lockPackages.toArray(new String[0]));

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                dpm.setLockTaskFeatures(adminComponent, DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS);
            }

            dpm.setStatusBarDisabled(adminComponent, true);
            try {
                dpm.setKeyguardDisabled(adminComponent, true);
            } catch (Exception ignored) {
            }

            for (String restriction : USER_RESTRICTIONS) {
                try {
                    dpm.addUserRestriction(adminComponent, restriction);
                } catch (Exception ignored) {
                }
            }

            // Set this launcher as the persistent default Home screen
            IntentFilter homeFilter = new IntentFilter(Intent.ACTION_MAIN);
            homeFilter.addCategory(Intent.CATEGORY_HOME);
            homeFilter.addCategory(Intent.CATEGORY_DEFAULT);
            dpm.addPersistentPreferredActivity(
                    adminComponent,
                    homeFilter,
                    new ComponentName(pkg, MainActivity.class.getName())
            );

            // Apply or clear global hyperlink blocking
            applyLinkBlockingPolicy();

            if (!isInLockTaskMode()) {
                activity.startLockTask();
            }
        } catch (Exception ignored) {
        }
    }

    public void applyLinkBlockingPolicy() {
        if (!isDeviceOwner()) return;
        String pkg = context.getPackageName();
        boolean block = isLinkBlockingEnabled() && isKioskEnabledPref();

        try {
            dpm.clearPackagePersistentPreferredActivities(adminComponent, pkg);
        } catch (Exception ignored) {
        }

        // Re-apply Home launcher preference if kiosk is active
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
            } catch (Exception ignored) {
            }
        }

        if (block) {
            // Pin LinkBlockerActivity as persistent default handler for http & https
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
                } catch (Exception ignored) {
                }
            }

            // Hide known browsers unless explicitly whitelisted
            Set<String> allowed = getAllowedPackages();
            for (String browserPkg : KNOWN_BROWSERS) {
                if (!allowed.contains(browserPkg)) {
                    try {
                        dpm.setApplicationHidden(adminComponent, browserPkg, true);
                    } catch (Exception ignored) {
                    }
                }
            }
        } else {
            // Restore hidden browsers
            for (String browserPkg : KNOWN_BROWSERS) {
                try {
                    dpm.setApplicationHidden(adminComponent, browserPkg, false);
                } catch (Exception ignored) {
                }
            }
        }
    }

    public void disableKioskMode(Activity activity) {
        setKioskEnabledPref(false);
        try {
            if (isInLockTaskMode()) {
                activity.stopLockTask();
            }
        } catch (Exception ignored) {
        }

        if (!isDeviceOwner()) {
            return;
        }

        try {
            dpm.setStatusBarDisabled(adminComponent, false);
            try {
                dpm.setKeyguardDisabled(adminComponent, false);
            } catch (Exception ignored) {
            }
            for (String restriction : USER_RESTRICTIONS) {
                try {
                    dpm.clearUserRestriction(adminComponent, restriction);
                } catch (Exception ignored) {
                }
            }
            dpm.clearPackagePersistentPreferredActivities(adminComponent, context.getPackageName());
            dpm.setLockTaskPackages(adminComponent, new String[]{});

            // Restore hidden browsers when unlocked
            for (String browserPkg : KNOWN_BROWSERS) {
                try {
                    dpm.setApplicationHidden(adminComponent, browserPkg, false);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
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
            return false;
        }
    }

    public boolean verifyPin(String pin) {
        if (pin == null) return false;
        String storedHash = prefs.getString(KEY_PIN_HASH, null);
        if (storedHash == null) {
            return DEFAULT_PIN.equals(pin);
        }
        return storedHash.equals(sha256(pin));
    }

    public void setPin(String newPin) {
        prefs.edit().putString(KEY_PIN_HASH, sha256(newPin)).apply();
    }

    public void resetPinToDefault() {
        prefs.edit().remove(KEY_PIN_HASH).apply();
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
        } catch (Exception ignored) {
        }
        return null;
    }

    private String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return input;
        }
    }
}
