package com.study.kioskadmin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final String DEFAULT_SERVER = "https://study-kiosk-admin-15362103157.asia-southeast1.run.app";
    private static final String PREFS = "study_admin_app_prefs";

    private SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private TextView tvDeviceName, tvPairInfo, tvStatusLine, tvLocationLine;
    private Button btnRefresh, btnPair, btnToggleLock, btnToggleLink, btnForceHome;
    private Button btnSendMsg, btnBedtime, btnRemotePin, btnOpenMap, btnLocateNow;
    private EditText etSearch;
    private LinearLayout layoutAppList;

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
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);

        bindViews();
        setupListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePairInfoLabel();
        if (isPaired()) {
            fetchDevice();
        }
    }

    private void updatePairInfoLabel() {
        String id = prefs.getString("deviceId", "");
        String code = prefs.getString("pairingCode", "");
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
        btnPair.setOnClickListener(v -> showPairDialog());

        btnToggleLock.setOnClickListener(v -> {
            if (!ensurePaired()) return;
            kioskLocked = !kioskLocked;
            updatePolicy(null, null);
        });

        btnToggleLink.setOnClickListener(v -> {
            if (!ensurePaired()) return;
            linkBlocked = !linkBlocked;
            updatePolicy(null, null);
        });

        btnForceHome.setOnClickListener(v -> {
            if (!ensurePaired()) return;
            updatePolicy(null, "home");
        });

        btnSendMsg.setOnClickListener(v -> {
            if (!ensurePaired()) return;
            showSendMessageDialog();
        });

        btnBedtime.setOnClickListener(v -> {
            if (!ensurePaired()) return;
            showBedtimeDialog();
        });

        btnRemotePin.setOnClickListener(v -> {
            if (!ensurePaired()) return;
            showRemotePinDialog();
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
            updatePolicy(null, "locate");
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
            try {
                Intent web = new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/maps?q=" + coord));
                startActivity(web);
            } catch (Exception ex) {
                Toast.makeText(this, "지도 앱을 열 수 없습니다.", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private boolean isPaired() {
        return !prefs.getString("deviceId", "").isEmpty() && !prefs.getString("pairingCode", "").isEmpty();
    }

    private boolean ensurePaired() {
        if (!isPaired()) {
            showPairDialog();
            return false;
        }
        return true;
    }

    private void showPairDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(8));

        final EditText etId = new EditText(this);
        etId.setHint("기기 ID (예: TARGET-XXXX)");
        etId.setText(prefs.getString("deviceId", ""));
        etId.setSingleLine(true);
        box.addView(etId);

        final EditText etCode = new EditText(this);
        etCode.setHint("페어링 코드 (6자리)");
        etCode.setText(prefs.getString("pairingCode", ""));
        etCode.setSingleLine(true);
        box.addView(etCode);

        final EditText etUrl = new EditText(this);
        etUrl.setHint("서버 주소");
        etUrl.setText(prefs.getString("serverUrl", DEFAULT_SERVER));
        etUrl.setSingleLine(true);
        box.addView(etUrl);

        new AlertDialog.Builder(this)
                .setTitle("학습 기기 연결")
                .setView(box)
                .setPositiveButton("연결 및 불러오기", (d, w) -> {
                    prefs.edit()
                            .putString("deviceId", etId.getText().toString().trim().toUpperCase(Locale.US))
                            .putString("pairingCode", etCode.getText().toString().trim().toUpperCase(Locale.US))
                            .putString("serverUrl", etUrl.getText().toString().trim().replaceAll("/+$", ""))
                            .apply();
                    updatePairInfoLabel();
                    fetchDevice();
                })
                .setNeutralButton("➕ 새 기기 발급", (d, w) -> {
                    String server = etUrl.getText().toString().trim().replaceAll("/+$", "");
                    if (!server.isEmpty()) {
                        prefs.edit().putString("serverUrl", server).apply();
                    }
                    showCreateDeviceDialog();
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showCreateDeviceDialog() {
        final EditText input = new EditText(this);
        input.setHint("기기 이름 (예: 학습 기기)");
        input.setText("학습 기기");
        input.setSingleLine(true);
        input.setPadding(dp(20), dp(14), dp(20), dp(14));

        new AlertDialog.Builder(this)
                .setTitle("➕ 새 학습 기기 발급")
                .setMessage("새 기기 ID(TARGET-XXXX)와 페어링 코드를 바로 발급합니다.")
                .setView(input)
                .setPositiveButton("발급하기", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) name = "학습 기기";
                    createNewDevice(name);
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void createNewDevice(final String deviceName) {
        executor.execute(() -> {
            try {
                JSONObject req = new JSONObject();
                req.put("deviceName", deviceName);
                JSONObject res = postJson("/api/admin/create", req);
                runOnUiThread(() -> {
                    if (!res.optBoolean("ok", false)) {
                        Toast.makeText(this, res.optString("error", "발급 실패"), Toast.LENGTH_LONG).show();
                        return;
                    }
                    String newId = res.optString("deviceId", "");
                    String newCode = res.optString("pairingCode", "");
                    prefs.edit()
                            .putString("deviceId", newId)
                            .putString("pairingCode", newCode)
                            .apply();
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
                runOnUiThread(() -> Toast.makeText(this, "발급 오류: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void showSendMessageDialog() {
        final EditText input = new EditText(this);
        input.setHint("구형폰 화면에 띄울 알림 메시지...");
        input.setPadding(dp(20), dp(14), dp(20), dp(14));
        new AlertDialog.Builder(this)
                .setTitle("💬 원격 알림 보내기")
                .setView(input)
                .setPositiveButton("전송", (d, w) -> {
                    String msg = input.getText().toString().trim();
                    if (!msg.isEmpty()) {
                        updatePolicy(null, "toast:" + msg);
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showBedtimeDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(8));

        final CheckBox cb = new CheckBox(this);
        cb.setText("야간 취침 시간 자동 잠금 사용");
        cb.setChecked(bedtimeEnabled);
        box.addView(cb);

        final EditText etStart = new EditText(this);
        etStart.setHint("시작 시간 (예: 23:00)");
        etStart.setText(bedtimeStart);
        box.addView(etStart);

        final EditText etEnd = new EditText(this);
        etEnd.setHint("종료 시간 (예: 07:00)");
        etEnd.setText(bedtimeEnd);
        box.addView(etEnd);

        new AlertDialog.Builder(this)
                .setTitle("🌙 야간 취침 잠금 설정")
                .setView(box)
                .setPositiveButton("저장", (d, w) -> {
                    bedtimeEnabled = cb.isChecked();
                    bedtimeStart = etStart.getText().toString().trim();
                    bedtimeEnd = etEnd.getText().toString().trim();
                    updatePolicy(null, null);
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showRemotePinDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint("새 관리자 PIN (4자리 이상)");
        input.setPadding(dp(20), dp(14), dp(20), dp(14));
        new AlertDialog.Builder(this)
                .setTitle("🔑 원격 관리자 PIN 변경")
                .setView(input)
                .setPositiveButton("변경", (d, w) -> {
                    String pin = input.getText().toString().trim();
                    if (pin.length() < 4) {
                        Toast.makeText(this, "4자리 이상 입력해 주세요.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    updatePolicy(null, "setpin:" + pin);
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void fetchDevice() {
        executor.execute(() -> {
            try {
                JSONObject req = new JSONObject();
                req.put("deviceId", prefs.getString("deviceId", ""));
                req.put("pairingCode", prefs.getString("pairingCode", ""));
                JSONObject res = postJson("/api/admin/device", req);

                runOnUiThread(() -> {
                    if (!res.optBoolean("ok", false)) {
                        Toast.makeText(this, res.optString("error", "조회 실패"), Toast.LENGTH_LONG).show();
                        return;
                    }
                    kioskLocked = res.optBoolean("kioskLocked", true);
                    linkBlocked = res.optBoolean("linkBlocked", true);
                    bedtimeEnabled = res.optBoolean("bedtimeEnabled", false);
                    bedtimeStart = res.optString("bedtimeStart", "23:00");
                    bedtimeEnd = res.optString("bedtimeEnd", "07:00");

                    int bat = res.optInt("batteryPct", -1);
                    String curApp = res.optString("currentApp", "");
                    String name = res.optString("deviceName", prefs.getString("deviceId", ""));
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
                        long upd = loc.optLong("updatedAt", 0);
                        String timeStr = upd > 0
                                ? new SimpleDateFormat("HH:mm", Locale.KOREA).format(new Date(upd))
                                : "";
                        String accStr = acc > 0 ? " (±" + Math.round(acc) + "m)" : "";
                        String locText = String.format(Locale.US, "📍 %.5f, %.5f%s%s",
                                lastLat, lastLng, accStr, timeStr.isEmpty() ? "" : " · " + timeStr);
                        tvLocationLine.setText(locText);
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
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "연결 오류: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void updatePolicy(JSONArray updatedApps, String command) {
        executor.execute(() -> {
            try {
                JSONObject req = new JSONObject();
                req.put("deviceId", prefs.getString("deviceId", ""));
                req.put("pairingCode", prefs.getString("pairingCode", ""));
                req.put("kioskLocked", kioskLocked);
                req.put("linkBlocked", linkBlocked);
                req.put("bedtimeEnabled", bedtimeEnabled);
                req.put("bedtimeStart", bedtimeStart);
                req.put("bedtimeEnd", bedtimeEnd);
                if (updatedApps != null) req.put("apps", updatedApps);
                if (command != null && !command.isEmpty()) req.put("command", command);

                JSONObject res = postJson("/api/admin/update", req);
                runOnUiThread(() -> {
                    if (res.optBoolean("ok", false)) {
                        Toast.makeText(this, command != null ? "원격 명령 전송 완료!" : "설정이 저장되었습니다.", Toast.LENGTH_SHORT).show();
                        fetchDevice();
                    } else {
                        Toast.makeText(this, res.optString("error", "저장 실패"), Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "오류: " + e.getMessage(), Toast.LENGTH_SHORT).show());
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

        android.widget.ScrollView sv = new android.widget.ScrollView(this) {
            @Override
            public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
                int action = ev.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_DOWN
                        || action == android.view.MotionEvent.ACTION_MOVE) {
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                } else if (action == android.view.MotionEvent.ACTION_UP
                        || action == android.view.MotionEvent.ACTION_CANCEL) {
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                }
                return super.dispatchTouchEvent(ev);
            }
        };
        sv.setBackgroundColor(Color.parseColor("#151F30"));
        sv.setVerticalScrollBarEnabled(true);
        sv.setScrollbarFadingEnabled(false);
        int maxH = Math.min(dp(260), Math.max(dp(72), items.size() * dp(64)));
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, maxH));

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(8), 0, dp(8), 0);

        for (JSONObject app : items) {
            addAppRow(inner, app);
        }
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

        col.setOnClickListener(v -> showAppControlDialog(app));
        row.addView(col);

        final CheckBox cb = new CheckBox(this);
        cb.setChecked(app.optBoolean("allowed", false));
        cb.setOnCheckedChangeListener((CompoundButton buttonView, boolean isChecked) -> {
            try {
                app.put("allowed", isChecked);
                JSONArray arr = new JSONArray();
                for (JSONObject o : apps) arr.put(o);
                updatePolicy(arr, null);
            } catch (Exception ignored) {
            }
        });
        row.addView(cb);

        target.addView(row);

        View div = new View(this);
        div.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1));
        div.setBackgroundColor(Color.parseColor("#334155"));
        target.addView(div);
    }

    private void showAppControlDialog(final JSONObject app) {
        final String label = app.optString("label", "");
        final String pkg = app.optString("packageName", "");
        final int sessionMin = app.optInt("sessionLimitMin", 0);
        final int dailyMin = app.optInt("dailyLimitMin", 0);
        final boolean bgAudio = app.optBoolean("bgAudio", false);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(8));

        final EditText etSession = new EditText(this);
        etSession.setInputType(InputType.TYPE_CLASS_NUMBER);
        etSession.setHint("1회 연속 시간(분, 0=무제한)");
        etSession.setText(String.valueOf(sessionMin));
        box.addView(etSession);

        final EditText etDaily = new EditText(this);
        etDaily.setInputType(InputType.TYPE_CLASS_NUMBER);
        etDaily.setHint("일일 총 시간(분, 0=무제한)");
        etDaily.setText(String.valueOf(dailyMin));
        box.addView(etDaily);

        final CheckBox cbBg = new CheckBox(this);
        cbBg.setText("🎵 백그라운드 재생 카운트 (음악앱용)");
        cbBg.setChecked(bgAudio);
        box.addView(cbBg);

        new AlertDialog.Builder(this)
                .setTitle(label + " 설정 / 연장")
                .setView(box)
                .setPositiveButton("저장", (d, w) -> {
                    try {
                        app.put("allowed", true);
                        app.put("sessionLimitMin", Math.max(0, parseIntSafe(etSession.getText().toString())));
                        app.put("dailyLimitMin", Math.max(0, parseIntSafe(etDaily.getText().toString())));
                        app.put("bgAudio", cbBg.isChecked());
                        JSONArray arr = new JSONArray();
                        for (JSONObject o : apps) arr.put(o);
                        updatePolicy(arr, null);
                    } catch (Exception ignored) {
                    }
                })
                .setNeutralButton("+10분 연장", (d, w) -> updatePolicy(null, "extend:" + pkg + ":10"))
                .setNegativeButton("시간 초기화", (d, w) -> updatePolicy(null, "reset:" + pkg))
                .show();
    }

    private int parseIntSafe(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }

    private String fmtSec(int sec) {
        if (sec <= 0) return "0초";
        int m = sec / 60;
        int s = sec % 60;
        if (m > 0 && s > 0) return m + "분 " + s + "초";
        if (m > 0) return m + "분";
        return s + "초";
    }

    private JSONObject postJson(String path, JSONObject body) throws Exception {
        String base = prefs.getString("serverUrl", DEFAULT_SERVER);
        URL url = new URL(base + path);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        int code = conn.getResponseCode();
        BufferedReader br = new BufferedReader(new InputStreamReader(
                code >= 400 ? conn.getErrorStream() : conn.getInputStream(), StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        conn.disconnect();
        return new JSONObject(sb.toString());
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
