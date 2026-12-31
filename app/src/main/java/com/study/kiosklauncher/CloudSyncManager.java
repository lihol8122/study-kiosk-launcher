package com.study.kiosklauncher;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CloudSyncManager {

    private static final String TAG = "CloudSyncManager";
    private static final int CONNECT_TIMEOUT_MS = 8_000;
    private static final int READ_TIMEOUT_MS = 10_000;

    private static final String PREFS_NAME = "study_cloud_sync_prefs";
    private static final String KEY_SERVER_URL = "server_url";
    private static final String KEY_DEVICE_ID = "device_id";
    private static final String KEY_PAIRING_CODE = "pairing_code";
    private static final String KEY_LAST_NONCE = "last_nonce";
    private static final String KEY_LOCAL_SEQ = "local_policy_seq";
    private static final String KEY_PUSHED_SEQ = "local_policy_pushed_seq";

    public static class AppSyncItem {
        public String packageName;
        public String label;
    }

    public interface SyncListener {
        void onSyncSuccess(boolean kioskLocked, boolean linkBlocked, String commandNote, String forceHomePkg, boolean requestLocate, String remoteMessage);
        void onSyncError(String message);
    }

    private final Context appContext;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile Location latestLocation = null;
    private volatile int consecutiveFailures = 0;

    public CloudSyncManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = this.appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public String getDefaultServerUrl() {
        return appContext.getString(R.string.default_server_url).trim();
    }

    public String getServerUrl() {
        String defUrl = getDefaultServerUrl();
        String u = prefs.getString(KEY_SERVER_URL, defUrl);
        if (u == null || !TimePolicyCalculator.isAllowedServerUrl(u)) {
            return defUrl;
        }
        return u.trim();
    }

    public long getNextSyncDelayMs() {
        return TimePolicyCalculator.computeSyncBackoffMs(consecutiveFailures);
    }

    public String getDeviceId() {
        return prefs.getString(KEY_DEVICE_ID, "");
    }

    public String getPairingCode() {
        return prefs.getString(KEY_PAIRING_CODE, "");
    }

    public boolean isConfigured() {
        return !getDeviceId().isEmpty() && !getPairingCode().isEmpty();
    }

    public boolean saveCredentials(String serverUrl, String deviceId, String pairingCode) {
        String cleanUrl = (serverUrl == null || serverUrl.trim().isEmpty())
                ? getDefaultServerUrl() : serverUrl.trim().replaceAll("/+$", "");
        if (!TimePolicyCalculator.isAllowedServerUrl(cleanUrl)) {
            KioskLogger.w(TAG, "saveCredentials", "Rejected non-HTTPS server URL", null);
            return false;
        }
        String cleanId = deviceId == null ? "" : deviceId.trim().toUpperCase(Locale.US);
        String prevId = getDeviceId();
        SharedPreferences.Editor ed = prefs.edit()
                .putString(KEY_SERVER_URL, cleanUrl)
                .putString(KEY_DEVICE_ID, cleanId)
                .putString(KEY_PAIRING_CODE, pairingCode == null ? "" : pairingCode.trim().toUpperCase(Locale.US));
        if (!cleanId.equals(prevId)) {
            ed.remove(KEY_LAST_NONCE);
            // Freshly paired: start from the server's policy rather than uploading earlier local edits
            ed.putLong(KEY_PUSHED_SEQ, prefs.getLong(KEY_LOCAL_SEQ, 0L));
        }
        ed.apply();
        consecutiveFailures = 0;
        return true;
    }

    /**
     * Call after the on-device admin menu changes policy (allowed apps, limits, lock, link blocking).
     * The next sync then uploads the phone's values instead of letting the server copy overwrite them.
     */
    public void markLocalPolicyChanged() {
        synchronized (prefs) {
            prefs.edit().putLong(KEY_LOCAL_SEQ, prefs.getLong(KEY_LOCAL_SEQ, 0L) + 1L).apply();
        }
    }

    public void clearCredentials() {
        prefs.edit()
                .remove(KEY_DEVICE_ID)
                .remove(KEY_PAIRING_CODE)
                .remove(KEY_LAST_NONCE)
                .apply();
    }

    private int readBatteryPct() {
        try {
            IntentFilter ifilter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent batteryStatus = appContext.registerReceiver(null, ifilter);
            if (batteryStatus == null) return -1;
            int level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level >= 0 && scale > 0) {
                return Math.round((level * 100f) / scale);
            }
        } catch (Exception e) {
            KioskLogger.w(TAG, "readBatteryPct", "Failed to read battery level", e);
        }
        return -1;
    }

    public void requestFreshLocation(final Runnable onUpdated) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                final boolean[] delivered = new boolean[]{false};
                final Runnable deliverOnce = new Runnable() {
                    @Override
                    public void run() {
                        if (!delivered[0]) {
                            delivered[0] = true;
                            if (onUpdated != null) {
                                onUpdated.run();
                            }
                        }
                    }
                };

                try {
                    final LocationManager lm = (LocationManager) appContext.getSystemService(Context.LOCATION_SERVICE);
                    if (lm == null) {
                        deliverOnce.run();
                        return;
                    }

                    final LocationListener listener = new LocationListener() {
                        @Override
                        public void onLocationChanged(Location location) {
                            if (location != null) {
                                latestLocation = location;
                                try {
                                    lm.removeUpdates(this);
                                } catch (Exception e) {
                                    KioskLogger.w(TAG, "requestFreshLocation", "Failed to remove location updates", e);
                                }
                                deliverOnce.run();
                            }
                        }

                        @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
                        @Override public void onProviderEnabled(String provider) {}
                        @Override public void onProviderDisabled(String provider) {}
                    };

                    boolean requested = false;
                    if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                        lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0L, 0f, listener, Looper.getMainLooper());
                        requested = true;
                    }
                    if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper());
                        requested = true;
                    }

                    if (requested) {
                        mainHandler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    lm.removeUpdates(listener);
                                } catch (Exception e) {
                                    KioskLogger.w(TAG, "requestFreshLocation", "Failed to remove timed-out listener", e);
                                }
                                deliverOnce.run();
                            }
                        }, 10_000L);
                    } else {
                        deliverOnce.run();
                    }
                } catch (SecurityException e) {
                    KioskLogger.w(TAG, "requestFreshLocation", "Location permission denied", e);
                    deliverOnce.run();
                } catch (Exception e) {
                    KioskLogger.w(TAG, "requestFreshLocation", "Location request error", e);
                    deliverOnce.run();
                }
            }
        });
    }

    private JSONObject readBestLocationJson() {
        try {
            Location best = latestLocation;
            LocationManager lm = (LocationManager) appContext.getSystemService(Context.LOCATION_SERVICE);
            if (lm != null) {
                String[] providers = new String[]{
                        LocationManager.GPS_PROVIDER,
                        LocationManager.NETWORK_PROVIDER,
                        LocationManager.PASSIVE_PROVIDER
                };
                for (String provider : providers) {
                    try {
                        Location candidate = lm.getLastKnownLocation(provider);
                        if (candidate == null) continue;
                        if (best == null || candidate.getTime() > best.getTime()) {
                            best = candidate;
                        }
                    } catch (SecurityException e) {
                        KioskLogger.w(TAG, "readBestLocationJson", "Permission denied for " + provider, e);
                    } catch (Exception e) {
                        KioskLogger.w(TAG, "readBestLocationJson", "Provider read failed for " + provider, e);
                    }
                }
            }

            if (best == null) return null;
            latestLocation = best;

            SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            iso.setTimeZone(TimeZone.getTimeZone("UTC"));

            JSONObject obj = new JSONObject();
            obj.put("lat", best.getLatitude());
            obj.put("lng", best.getLongitude());
            obj.put("accuracy", best.hasAccuracy() ? Math.round(best.getAccuracy()) : 0);
            obj.put("updatedAt", iso.format(new Date(best.getTime() > 0 ? best.getTime() : System.currentTimeMillis())));
            return obj;
        } catch (Exception e) {
            return null;
        }
    }

    public void syncNow(final List<AppSyncItem> installedApps, final String currentAppLabel,
                        final boolean includeLocation, final KioskManager km, final SyncListener listener) {
        if (!isConfigured()) {
            if (listener != null) listener.onSyncError("원격 기기 정보가 설정되지 않았습니다.");
            return;
        }

        executor.execute(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                try {
                    Set<String> allowed = km.getAllowedPackages();
                    JSONArray appsArr = new JSONArray();
                    for (AppSyncItem item : installedApps) {
                        JSONObject obj = new JSONObject();
                        obj.put("packageName", item.packageName);
                        obj.put("label", item.label);
                        obj.put("allowed", allowed.contains(item.packageName));
                        obj.put("sessionLimitMin", km.getSessionLimitMinutes(item.packageName));
                        int dailyMin = km.getAppLimitMinutes(item.packageName);
                        obj.put("dailyLimitMin", dailyMin);
                        obj.put("bgAudio", km.isBgAudioCountEnabled(item.packageName));
                        long remMs = dailyMin > 0 ? km.getRemainingMs(item.packageName) : -1L;
                        obj.put("remainingSec", remMs >= 0 ? (int) (remMs / 1000L) : -1);
                        obj.put("usedSec", km.getUsedSecToday(item.packageName));
                        appsArr.put(obj);
                    }

                    long lastNonce = prefs.getLong(KEY_LAST_NONCE, 0L);
                    final long sentSeq = prefs.getLong(KEY_LOCAL_SEQ, 0L);
                    final boolean pushLocal = sentSeq != prefs.getLong(KEY_PUSHED_SEQ, 0L);
                    JSONObject payload = new JSONObject();
                    payload.put("deviceId", getDeviceId());
                    payload.put("pairingCode", getPairingCode());
                    if (pushLocal) {
                        payload.put("pushLocal", true);
                        payload.put("kioskLocked", km.isKioskIntended());
                        payload.put("linkBlocked", km.isLinkBlockingEnabled());
                    }
                    payload.put("appliedNonce", lastNonce);
                    payload.put("batteryPct", readBatteryPct());
                    payload.put("currentApp", currentAppLabel == null ? "" : currentAppLabel);
                    if (includeLocation) {
                        JSONObject locJson = readBestLocationJson();
                        if (locJson != null) {
                            payload.put("location", locJson);
                        }
                    }
                    payload.put("installedApps", appsArr);

                    String serverUrl = getServerUrl();
                    if (!TimePolicyCalculator.isAllowedServerUrl(serverUrl)) {
                        consecutiveFailures++;
                        if (listener != null) listener.onSyncError("보안 정책상 HTTPS 서버 주소만 허용됩니다.");
                        return;
                    }
                    URL url = new URL(serverUrl + "/api/device/sync");
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                    conn.setReadTimeout(READ_TIMEOUT_MS);
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");

                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
                    }

                    int code = conn.getResponseCode();
                    java.io.InputStream bodyStream = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
                    StringBuilder sb = new StringBuilder();
                    if (bodyStream != null) {
                        try (BufferedReader reader = new BufferedReader(
                                new InputStreamReader(bodyStream, StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = reader.readLine()) != null) {
                                sb.append(line);
                            }
                        }
                    }

                    JSONObject res;
                    try {
                        res = new JSONObject(sb.toString());
                    } catch (Exception parseError) {
                        consecutiveFailures++;
                        KioskLogger.w(TAG, "syncNow", "Failed to parse sync response HTTP " + code, parseError);
                        if (listener != null) listener.onSyncError("동기화 실패 (" + code + ")");
                        return;
                    }
                    if (code != HttpURLConnection.HTTP_OK || !res.optBoolean("ok", false)) {
                        consecutiveFailures++;
                        String err = res.optString("error", "동기화 실패 (" + code + ")");
                        if (listener != null) listener.onSyncError(err);
                        return;
                    }
                    consecutiveFailures = 0;

                    // If the admin menu changed something while this request was in flight, the response is
                    // already stale: keep the local values and let the next sync push them.
                    final boolean localChangedDuringSync;
                    synchronized (prefs) {
                        localChangedDuringSync = prefs.getLong(KEY_LOCAL_SEQ, 0L) != sentSeq;
                        if (pushLocal) {
                            prefs.edit().putLong(KEY_PUSHED_SEQ, sentSeq).apply();
                        }
                    }

                    JSONArray remoteApps = res.optJSONArray("apps");
                    if (!localChangedDuringSync && remoteApps != null && remoteApps.length() > 0) {
                        Set<String> nextAllowed = new HashSet<>();
                        for (int i = 0; i < remoteApps.length(); i++) {
                            JSONObject a = remoteApps.optJSONObject(i);
                            if (a == null) continue;
                            String pkg = a.optString("packageName", "");
                            if (pkg.isEmpty()) continue;

                            if (a.optBoolean("allowed", false)) {
                                nextAllowed.add(pkg);
                            }
                            int sMin = a.optInt("sessionLimitMin", 0);
                            if (sMin != km.getSessionLimitMinutes(pkg)) {
                                km.setSessionLimitMinutes(pkg, sMin);
                            }
                            int dMin = a.optInt("dailyLimitMin", 0);
                            if (dMin != km.getAppLimitMinutes(pkg)) {
                                km.setAppLimitMinutes(pkg, dMin);
                            }
                            boolean bg = a.optBoolean("bgAudio", false);
                            if (bg != km.isBgAudioCountEnabled(pkg)) {
                                km.setBgAudioCountEnabled(pkg, bg);
                            }
                        }
                        km.setAllowedPackages(nextAllowed);
                    }

                    km.setBedtimeConfig(
                            res.optBoolean("bedtimeEnabled", false),
                            res.optString("bedtimeStart", "23:00"),
                            res.optString("bedtimeEnd", "07:00"));

                    long serverNonce = res.optLong("commandNonce", 0L);
                    if (serverNonce < lastNonce) {
                        lastNonce = 0L;
                    }
                    String cmd = res.optString("pendingCommand", "");
                    String commandNote = "";
                    String forceHome = null;
                    boolean requestLocate = false;
                    String remoteMessage = null;
                    if (serverNonce > lastNonce && !cmd.isEmpty()) {
                        // Record the nonce first: a malformed command must never be retried on every sync.
                        prefs.edit().putLong(KEY_LAST_NONCE, serverNonce).apply();
                        RemoteCommandParser.ParsedCommand parsed = RemoteCommandParser.parse(cmd);
                        switch (parsed.type) {
                            case EXTEND:
                                km.extendAppTimeMinutes(parsed.packageName, parsed.minutes);
                                commandNote = parsed.minutes + "분 연장 적용됨";
                                break;
                            case RESET:
                                km.resetAppTimeToday(parsed.packageName);
                                commandNote = "사용 시간 초기화됨";
                                break;
                            case TOAST:
                                remoteMessage = parsed.message;
                                break;
                            case HOME:
                                forceHome = "home";
                                commandNote = "원격 명령으로 런처로 복귀했습니다.";
                                break;
                            case LOCATE:
                                requestLocate = true;
                                break;
                            case SETPIN:
                                km.setPin(parsed.pin);
                                commandNote = "관리자 PIN이 원격으로 변경되었습니다.";
                                break;
                            default:
                                KioskLogger.w(TAG, "syncNow", "Ignored invalid remote command", null);
                                break;
                        }
                    }

                    boolean kioskLocked = res.optBoolean("kioskLocked", true);
                    boolean linkBlocked = res.optBoolean("linkBlocked", true);
                    if (localChangedDuringSync) {
                        kioskLocked = km.isKioskIntended();
                        linkBlocked = km.isLinkBlockingEnabled();
                    } else {
                        km.setLinkBlockingEnabled(linkBlocked);
                    }

                    if (listener != null) {
                        listener.onSyncSuccess(kioskLocked, linkBlocked, commandNote, forceHome, requestLocate, remoteMessage);
                    }
                } catch (Exception e) {
                    consecutiveFailures++;
                    KioskLogger.w(TAG, "syncNow", "Cloud sync failed (attempt " + consecutiveFailures + ")", e);
                    if (listener != null) {
                        listener.onSyncError("네트워크 오류로 동기화에 실패했습니다.");
                    }
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        });
    }
}
