package com.study.kioskadmin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Study Kiosk Admin main screen orchestrator.
 * Network, persistence, input validation, and dialogs are separated into dedicated modules (FR-08).
 */
public class MainActivity extends Activity implements AdminDialogs.Callbacks {

    private static final String TAG = "AdminMainActivity";

    private AdminPrefsStore prefsStore;
    private AdminApiClient apiClient;
    private AdminDialogs dialogs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private TextView tvDeviceName, tvPairInfo, tvStatusLine, tvLocationLine;
    private Button btnRefresh, btnPair, btnToggleLock, btnToggleLink, btnForceHome;
    private Button btnSendMsg, btnBedtime, btnRemotePin, btnOpenMap, btnLocateNow;
    private EditText etSearch;
    private LinearLayout layoutAppList;

    private boolean stateLoaded = false;
    private boolean kioskLocked = true;
    private boolean linkBlocked = true;
    private boolean bedtimeEnabled = false;
    private String bedtimeStart = "23:00";
    private String bedtimeEnd = "07:00";
    private boolean hasLocation = false;
    private double lastLat = 0;
    private double lastLng = 0;
    private String lastDeviceName = "학습 기기";
    private final List<JSONObject> apps = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefsStore = new AdminPrefsStore(this);
        apiClient = new AdminApiClient();
        dialogs = new AdminDialogs(this, prefsStore, this);

        bindViews();
        setupListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePairInfoLabel();
        if (prefsStore.isPaired()) {
            fetchDevice();
        }
    }

    @Override
    public void onPairSaved() {
        stateLoaded = false;
        updatePairInfoLabel();
        fetchDevice();
    }

    @Override
    public void onCreateDeviceRequested(String deviceName) {
        createNewDevice(deviceName);
    }

    @Override
    public void onSendCommand(String command) {
        sendCommand(command);
    }

    @Override
    public void onSendUpdate(JSONObject changes) {
        sendUpdate(changes, false);
    }

    @Override
    public void onAppSettingsSaved(JSONObject app) {
        sendUpdate(fields("apps", appsAsJsonArray()), false);
    }

    private void updatePairInfoLabel() {
        String id = prefsStore.getDeviceId();
        String code = prefsStore.getPairingCode();
        if (!id.isEmpty() && !code.isEmpty()) {
            tvPairInfo.setText("🆔 " + id + "  ·  페어링 코드: " + code);
        } else {
            tvPairInfo.setText("우측 상단 [⚙️ 연결]에서 새 기기를 발급하거나 연결하세요.");
        }
    }

    private void bindViews() {
        tvDeviceName = findViewById(R.id.tvDeviceName);
        tvPairInfo = findViewById(R.id.tvPairInfo);
        tvStatusLine = findViewById(R.id.tvStatusLine);
        tvLocationLine = findViewById(R.id.tvLocationLine);
        btnRefresh = findViewById(R.id.btnRefresh);
        btnPair = findViewById(R.id.btnPair);
        btnToggleLock = findViewById(R.id.btnToggleLock);
        btnToggleLink = findViewById(R.id.btnToggleLink);
        btnForceHome = findViewById(R.id.btnForceHome);
        btnSendMsg = findViewById(R.id.btnSendMsg);
        btnBedtime = findViewById(R.id.btnBedtime);
        btnRemotePin = findViewById(R.id.btnRemotePin);
        btnOpenMap = findViewById(R.id.btnOpenMap);
        btnLocateNow = findViewById(R.id.btnLocateNow);
        etSearch = findViewById(R.id.etSearch);
        layoutAppList = findViewById(R.id.layoutAppList);
    }

    private void setupListeners() {
        btnRefresh.setOnClickListener(v -> fetchDevice());
        btnPair.setOnClickListener(v -> dialogs.showPairDialog());

        btnToggleLock.setOnClickListener(v -> {
            if (!ensureLoaded()) return;
            sendUpdate(fields("kioskLocked", !kioskLocked), false);
        });

        btnToggleLink.setOnClickListener(v -> {
            if (!ensureLoaded()) return;
            sendUpdate(fields("linkBlocked", !linkBlocked), false);
        });

        btnForceHome.setOnClickListener(v -> {
            if (!ensurePaired()) return;
            sendCommand("home");
        });

        btnSendMsg.setOnClickListener(v -> {
            if (!ensurePaired()) return;
            dialogs.showSendMessageDialog();
        });

        btnBedtime.setOnClickListener(v -> {
            if (!ensureLoaded()) return;
            dialogs.showBedtimeDialog(bedtimeEnabled, bedtimeStart, bedtimeEnd);
        });

        btnRemotePin.setOnClickListener(v -> {
            if (!ensurePaired()) return;
            dialogs.showRemotePinDialog();
        });

        btnOpenMap.setOnClickListener(v -> {
            if (!ensurePaired()) return;
            if (!hasLocation) {
                Toast.makeText(this, "아직 수신된 위치 정보가 없습니다. [📍 위치 새로고침]을 눌러 주세요.", Toast.LENGTH_LONG).show();
                return;
            }
            openLocationOnMap();
        });

        btnLocateNow.setOnClickListener(v -> {
            if (!ensurePaired()) return;
            sendCommand("locate");
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderApps(); }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    private void openLocationOnMap() {
        String coord = String.format(Locale.US, "%.6f,%.6f", lastLat, lastLng);
        String label = Uri.encode(lastDeviceName);
        try {
            Intent geo = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("geo:" + coord + "?q=" + coord + "(" + label + ")"));
            startActivity(geo);
        } catch (Exception e) {
            AdminLogger.w(TAG, "openLocationOnMap", "Falling back to web maps", e);
            try {
                Intent web = new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/maps?q=" + coord));
                startActivity(web);
            } catch (Exception ex) {
                AdminLogger.w(TAG, "openLocationOnMap", "No map app available", ex);
                Toast.makeText(this, "지도 앱을 열 수 없습니다.", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private boolean ensurePaired() {
        if (!prefsStore.isPaired()) {
            dialogs.showPairDialog();
            return false;
        }
        return true;
    }

    private boolean ensureLoaded() {
        if (!ensurePaired()) return false;
        if (!stateLoaded) {
            Toast.makeText(this, "기기 정보를 불러오는 중입니다. 잠시 후 다시 눌러 주세요.", Toast.LENGTH_SHORT).show();
            fetchDevice();
            return false;
        }
        return true;
    }

    private static JSONObject fields(String key, Object value) {
        JSONObject obj = new JSONObject();
        try {
            obj.put(key, value);
        } catch (Exception e) {
            AdminLogger.w(TAG, "fields", "Failed putting JSON field " + key, e);
        }
        return obj;
    }

    private JSONArray appsAsJsonArray() {
        JSONArray arr = new JSONArray();
        for (JSONObject o : apps) arr.put(o);
        return arr;
    }

    private void createNewDevice(final String deviceName) {
        executor.execute(() -> {
            try {
                JSONObject req = new JSONObject();
                req.put("deviceName", deviceName);
                JSONObject res = apiClient.postJson(prefsStore.getServerUrl(), "/api/admin/create", req);
                runOnUiThread(() -> {
                    if (!res.optBoolean("ok", false)) {
                        Toast.makeText(this, res.optString("error", "발급 실패"), Toast.LENGTH_LONG).show();
                        return;
                    }
                    String newId = res.optString("deviceId", "");
                    String newCode = res.optString("pairingCode", "");
                    prefsStore.saveCredentials(newId, newCode);
                    stateLoaded = false;
                    updatePairInfoLabel();
                    fetchDevice();

                    new AlertDialog.Builder(this)
                            .setTitle("✅ 새 기기 발급 완료")
                            .setMessage("학습 기기 런처의 [관리자 메뉴 → 원격 관리 연결 설정]에 아래 번호를 입력하세요.\n\n"
                                    + "기기 ID: " + newId + "\n"
                                    + "페어링 코드: " + newCode)
                            .setPositiveButton("확인", null)
                            .show();
                });
            } catch (Exception e) {
                AdminLogger.w(TAG, "createNewDevice", "Device creation failed", e);
                runOnUiThread(() -> Toast.makeText(this, "발급 중 네트워크 오류가 발생했습니다.", Toast.LENGTH_LONG).show());
            }
        });
    }

    private void fetchDevice() {
        executor.execute(() -> {
            try {
                JSONObject req = new JSONObject();
                req.put("deviceId", prefsStore.getDeviceId());
                req.put("pairingCode", prefsStore.getPairingCode());
                JSONObject res = apiClient.postJson(prefsStore.getServerUrl(), "/api/admin/device", req);

                runOnUiThread(() -> {
                    if (!res.optBoolean("ok", false)) {
                        Toast.makeText(this, res.optString("error", "조회 실패"), Toast.LENGTH_LONG).show();
                        return;
                    }
                    applyDeviceResponse(res);
                });
            } catch (Exception e) {
                AdminLogger.w(TAG, "fetchDevice", "Failed fetching device state", e);
                runOnUiThread(() -> Toast.makeText(this, "서버 연결에 실패했습니다.", Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void applyDeviceResponse(JSONObject res) {
        stateLoaded = true;
        kioskLocked = res.optBoolean("kioskLocked", true);
        linkBlocked = res.optBoolean("linkBlocked", true);
        bedtimeEnabled = res.optBoolean("bedtimeEnabled", false);
        bedtimeStart = res.optString("bedtimeStart", "23:00");
        bedtimeEnd = res.optString("bedtimeEnd", "07:00");

        int bat = res.optInt("batteryPct", -1);
        String curApp = res.optString("currentApp", "");
        String name = res.optString("deviceName", prefsStore.getDeviceId());
        lastDeviceName = name;
        tvDeviceName.setText(name + (kioskLocked ? "  🔒 잠금 중" : "  🔓 해제됨"));

        StringBuilder sb = new StringBuilder();
        if (bat >= 0) sb.append("🔋 ").append(bat).append("%");
        if (!curApp.isEmpty()) {
            if (sb.length() > 0) sb.append("  ·  ");
            sb.append("📱 ").append(curApp);
        }
        if (bedtimeEnabled) {
            if (sb.length() > 0) sb.append("  ·  ");
            sb.append("🌙 ").append(bedtimeStart).append("~").append(bedtimeEnd);
        }
        if (sb.length() == 0) sb.append("온라인 연결됨");
        tvStatusLine.setText(sb.toString());

        JSONObject loc = res.optJSONObject("location");
        if (loc != null && loc.has("lat") && loc.has("lng")) {
            hasLocation = true;
            lastLat = loc.optDouble("lat", 0);
            lastLng = loc.optDouble("lng", 0);
            double acc = loc.optDouble("accuracy", 0);
            String timeStr = formatIsoShort(loc.optString("updatedAt", ""));
            String accStr = acc > 0 ? " (±" + Math.round(acc) + "m)" : "";
            tvLocationLine.setText(String.format(Locale.US, "📍 %.5f, %.5f%s%s",
                    lastLat, lastLng, accStr, timeStr.isEmpty() ? "" : " · " + timeStr));
        } else {
            hasLocation = false;
            tvLocationLine.setText("📍 위치 정보 없음 (기기 GPS 및 위치 권한 확인)");
        }

        btnToggleLock.setText(kioskLocked ? "🔓 잠금 끄기" : "🔒 잠금 켜기");
        btnToggleLock.setBackgroundColor(Color.parseColor(kioskLocked ? "#DC2626" : "#10B981"));
        btnToggleLink.setText(linkBlocked ? "🚫 링크차단:ON" : "🔗 링크차단:OFF");

        apps.clear();
        JSONArray arr = res.optJSONArray("apps");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) apps.add(o);
            }
        }
        Collections.sort(apps, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject a, JSONObject b) {
                int cmp = Boolean.compare(b.optBoolean("allowed", false), a.optBoolean("allowed", false));
                if (cmp != 0) return cmp;
                cmp = Integer.compare(b.optInt("usedSec", 0), a.optInt("usedSec", 0));
                if (cmp != 0) return cmp;
                return a.optString("label", "").compareToIgnoreCase(b.optString("label", ""));
            }
        });
        renderApps();
    }

    private String formatIsoShort(String updRaw) {
        if (updRaw == null || updRaw.length() < 19) return "";
        try {
            SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            iso.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date updDate = iso.parse(updRaw.substring(0, 19));
            if (updDate != null) {
                return new SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(updDate);
            }
        } catch (Exception e) {
            AdminLogger.w(TAG, "formatIsoShort", "Invalid location timestamp", e);
        }
        return "";
    }

    private void sendCommand(String command) {
        sendUpdate(fields("command", command), true);
    }

    private void sendUpdate(final JSONObject changes, final boolean isCommand) {
        executor.execute(() -> {
            try {
                JSONObject req = new JSONObject(changes.toString());
                req.put("deviceId", prefsStore.getDeviceId());
                req.put("pairingCode", prefsStore.getPairingCode());

                JSONObject res = apiClient.postJson(prefsStore.getServerUrl(), "/api/admin/update", req);
                runOnUiThread(() -> {
                    if (res.optBoolean("ok", false)) {
                        Toast.makeText(this, isCommand ? "원격 명령 전송 완료!" : "설정이 저장되었습니다.", Toast.LENGTH_SHORT).show();
                        fetchDevice();
                    } else {
                        Toast.makeText(this, res.optString("error", "저장 실패"), Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                AdminLogger.w(TAG, "sendUpdate", "Failed sending admin update", e);
                runOnUiThread(() -> Toast.makeText(this, "설정 전송 중 오류가 발생했습니다.", Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void renderApps() {
        layoutAppList.removeAllViews();
        String q = etSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<JSONObject> allowedList = new ArrayList<>();
        List<JSONObject> blockedList = new ArrayList<>();

        for (final JSONObject app : apps) {
            String label = app.optString("label", "");
            String pkg = app.optString("packageName", "");
            if (!q.isEmpty() && !label.toLowerCase(Locale.ROOT).contains(q)
                    && !pkg.toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }
            if (app.optBoolean("allowed", false)) {
                allowedList.add(app);
            } else {
                blockedList.add(app);
            }
        }

        if (!allowedList.isEmpty()) {
            addSectionWithScroll("✅ 허용된 앱 (" + allowedList.size() + "개)", "#6EE7B7", allowedList);
        }
        if (!blockedList.isEmpty()) {
            addSectionWithScroll("⛔ 허용되지 않은 앱 (" + blockedList.size() + "개)", "#94A3B8", blockedList);
        }
    }

    private void addSectionWithScroll(String title, String hexColor, List<JSONObject> items) {
        TextView hdr = new TextView(this);
        hdr.setText(title);
        hdr.setTextColor(Color.parseColor(hexColor));
        hdr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        hdr.setTypeface(Typeface.DEFAULT_BOLD);
        hdr.setBackgroundColor(Color.parseColor("#0F172A"));
        hdr.setPadding(dp(10), dp(7), dp(10), dp(7));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(10), 0, 0);
        hdr.setLayoutParams(lp);
        layoutAppList.addView(hdr);

        ScrollView sv = new ScrollView(this) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent ev) {
                int action = ev.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                }
                return super.dispatchTouchEvent(ev);
            }
        };
        sv.setBackgroundColor(Color.parseColor("#151F30"));
        sv.setVerticalScrollBarEnabled(true);
        sv.setScrollbarFadingEnabled(false);
        int maxH = Math.min(dp(260), Math.max(dp(72), items.size() * dp(64)));
        sv.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, maxH));

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(8), 0, dp(8), 0);

        for (JSONObject app : items) addAppRow(inner, app);
        sv.addView(inner);
        layoutAppList.addView(sv);
    }

    private void addAppRow(LinearLayout target, final JSONObject app) {
        String label = app.optString("label", "");

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(this);
        tvTitle.setText(label);
        tvTitle.setTextColor(Color.parseColor("#F1F5F9"));
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(tvTitle);

        int usedSec = app.optInt("usedSec", 0);
        int dailyMin = app.optInt("dailyLimitMin", 0);
        int sessionMin = app.optInt("sessionLimitMin", 0);
        int remSec = app.optInt("remainingSec", -1);

        StringBuilder info = new StringBuilder("⏱ 오늘 " + fmtSec(usedSec) + " 사용");
        if (sessionMin > 0) info.append(" · 1회 ").append(sessionMin).append("분");
        if (dailyMin > 0 && remSec >= 0) info.append(" · 남음 ").append(fmtSec(remSec));

        TextView tvInfo = new TextView(this);
        tvInfo.setText(info.toString());
        tvInfo.setTextColor(Color.parseColor("#60A5FA"));
        tvInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        col.addView(tvInfo);

        col.setOnClickListener(v -> dialogs.showAppControlDialog(app));
        row.addView(col);

        final CheckBox cb = new CheckBox(this);
        cb.setChecked(app.optBoolean("allowed", false));
        cb.setOnCheckedChangeListener((CompoundButton buttonView, boolean isChecked) -> {
            try {
                app.put("allowed", isChecked);
                sendUpdate(fields("apps", appsAsJsonArray()), false);
            } catch (Exception e) {
                AdminLogger.w(TAG, "addAppRow", "Failed toggling allowed state", e);
            }
        });
        row.addView(cb);

        target.addView(row);

        View div = new View(this);
        div.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1));
        div.setBackgroundColor(Color.parseColor("#334155"));
        target.addView(div);
    }

    private String fmtSec(int sec) {
        if (sec <= 0) return "0초";
        int m = sec / 60;
        int s = sec % 60;
        if (m > 0 && s > 0) return m + "분 " + s + "초";
        if (m > 0) return m + "분";
        return s + "초";
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
