package com.study.kioskadmin;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

/**
 * SharedPreferences store for admin-app credentials & externalized default server URL (FR-05, FR-08).
 */
public class AdminPrefsStore {

    private static final String PREFS = "study_admin_app_prefs";

    private final Context appContext;
    private final SharedPreferences prefs;

    public AdminPrefsStore(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = this.appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String getDefaultServerUrl() {
        return appContext.getString(R.string.default_server_url).trim();
    }

    public String getServerUrl() {
        String stored = prefs.getString("serverUrl", getDefaultServerUrl());
        String normalized = AdminInputValidator.normalizeServerUrl(stored, getDefaultServerUrl());
        return normalized != null ? normalized : getDefaultServerUrl();
    }

    public String getDeviceId() {
        return prefs.getString("deviceId", "");
    }

    public String getPairingCode() {
        return prefs.getString("pairingCode", "");
    }

    public boolean isPaired() {
        return !getDeviceId().isEmpty() && !getPairingCode().isEmpty();
    }

    public boolean savePairing(String deviceId, String pairingCode, String serverUrl) {
        String normalizedUrl = AdminInputValidator.normalizeServerUrl(serverUrl, getDefaultServerUrl());
        if (normalizedUrl == null) return false;
        prefs.edit()
                .putString("deviceId", deviceId == null ? "" : deviceId.trim().toUpperCase(Locale.US))
                .putString("pairingCode", pairingCode == null ? "" : pairingCode.trim().toUpperCase(Locale.US))
                .putString("serverUrl", normalizedUrl)
                .apply();
        return true;
    }

    public boolean saveServerUrl(String serverUrl) {
        String normalizedUrl = AdminInputValidator.normalizeServerUrl(serverUrl, getDefaultServerUrl());
        if (normalizedUrl == null) return false;
        prefs.edit().putString("serverUrl", normalizedUrl).apply();
        return true;
    }

    public void saveCredentials(String deviceId, String pairingCode) {
        prefs.edit()
                .putString("deviceId", deviceId)
                .putString("pairingCode", pairingCode)
                .apply();
    }
}
