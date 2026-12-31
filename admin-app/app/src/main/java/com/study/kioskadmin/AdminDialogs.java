package com.study.kioskadmin;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.json.JSONObject;

/**
 * Dialog controllers extracted from admin-app MainActivity (FR-08).
 */
public class AdminDialogs {

    private static final String TAG = "AdminDialogs";
    private static final int MAX_MESSAGE_LENGTH = 180;

    public interface Callbacks {
        void onPairSaved();
        void onCreateDeviceRequested(String deviceName);
        void onSendCommand(String command);
        void onSendUpdate(JSONObject changes);
        void onAppSettingsSaved(JSONObject app);
    }

    private final Activity activity;
    private final AdminPrefsStore prefsStore;
    private final Callbacks callbacks;

    public AdminDialogs(Activity activity, AdminPrefsStore prefsStore, Callbacks callbacks) {
        this.activity = activity;
        this.prefsStore = prefsStore;
        this.callbacks = callbacks;
    }

    public void showPairDialog() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(8));

        final EditText etId = new EditText(activity);
        etId.setHint("기기 ID (예: A1B2)");
        etId.setText(prefsStore.getDeviceId());
        etId.setSingleLine(true);
        box.addView(etId);

        final EditText etCode = new EditText(activity);
        etCode.setHint("페어링 코드 (6자리)");
        etCode.setText(prefsStore.getPairingCode());
        etCode.setSingleLine(true);
        box.addView(etCode);

        final EditText etUrl = new EditText(activity);
        etUrl.setHint("서버 주소 (https://...)");
        etUrl.setText(prefsStore.getServerUrl());
        etUrl.setSingleLine(true);
        box.addView(etUrl);

        new AlertDialog.Builder(activity)
                .setTitle("학습 기기 연결")
                .setView(box)
                .setPositiveButton("연결 및 불러오기", (d, w) -> {
                    String id = etId.getText().toString().trim();
                    String code = etCode.getText().toString().trim();
                    String server = etUrl.getText().toString().trim();
                    if (!AdminInputValidator.isValidDeviceId(id) || !AdminInputValidator.isValidPairingCode(code)) {
                        Toast.makeText(activity, "기기 ID 또는 페어링 코드 형식이 올바르지 않습니다.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (!prefsStore.savePairing(id, code, server)) {
                        Toast.makeText(activity, "보안 정책상 https:// 서버 주소만 허용됩니다.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    callbacks.onPairSaved();
                })
                .setNeutralButton("➕ 새 기기 발급", (d, w) -> {
                    String server = etUrl.getText().toString().trim();
                    if (!server.isEmpty() && !prefsStore.saveServerUrl(server)) {
                        Toast.makeText(activity, "보안 정책상 https:// 서버 주소만 허용됩니다.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    showCreateDeviceDialog();
                })
                .setNegativeButton("취소", null)
                .show();
    }

    public void showCreateDeviceDialog() {
        final EditText input = new EditText(activity);
        input.setHint("기기 이름 (예: 학습 기기)");
        input.setText("학습 기기");
        input.setSingleLine(true);
        input.setPadding(dp(20), dp(14), dp(20), dp(14));

        new AlertDialog.Builder(activity)
                .setTitle("➕ 새 학습 기기 발급")
                .setMessage("새 기기 ID와 페어링 코드를 바로 발급합니다.")
                .setView(input)
                .setPositiveButton("발급하기", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) name = "학습 기기";
                    callbacks.onCreateDeviceRequested(name);
                })
                .setNegativeButton("취소", null)
                .show();
    }

    public void showSendMessageDialog() {
        final EditText input = new EditText(activity);
        input.setHint("학습 기기 화면에 띄울 알림 메시지...");
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_MESSAGE_LENGTH)});
        input.setPadding(dp(20), dp(14), dp(20), dp(14));
        new AlertDialog.Builder(activity)
                .setTitle("💬 원격 알림 보내기")
                .setView(input)
                .setPositiveButton("전송", (d, w) -> {
                    String msg = input.getText().toString().trim();
                    if (!msg.isEmpty()) {
                        callbacks.onSendCommand("toast:" + msg);
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    public void showBedtimeDialog(boolean bedtimeEnabled, String bedtimeStart, String bedtimeEnd) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(8));

        final CheckBox cb = new CheckBox(activity);
        cb.setText("야간 취침 시간 자동 잠금 사용");
        cb.setChecked(bedtimeEnabled);
        box.addView(cb);

        final EditText etStart = new EditText(activity);
        etStart.setHint("시작 시간 (예: 23:00)");
        etStart.setText(bedtimeStart);
        box.addView(etStart);

        final EditText etEnd = new EditText(activity);
        etEnd.setHint("종료 시간 (예: 07:00)");
        etEnd.setText(bedtimeEnd);
        box.addView(etEnd);

        new AlertDialog.Builder(activity)
                .setTitle("🌙 야간 취침 잠금 설정")
                .setView(box)
                .setPositiveButton("저장", (d, w) -> {
                    String start = etStart.getText().toString().trim();
                    String end = etEnd.getText().toString().trim();
                    if (!AdminInputValidator.isValidHhmm(start) || !AdminInputValidator.isValidHhmm(end)) {
                        Toast.makeText(activity, "시간은 HH:MM 형식(예: 23:00)으로 입력해 주세요.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    try {
                        JSONObject changes = new JSONObject();
                        changes.put("bedtimeEnabled", cb.isChecked());
                        changes.put("bedtimeStart", start);
                        changes.put("bedtimeEnd", end);
                        callbacks.onSendUpdate(changes);
                    } catch (Exception e) {
                        AdminLogger.w(TAG, "showBedtimeDialog", "Failed building bedtime JSON", e);
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    public void showRemotePinDialog() {
        final EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("새 관리자 PIN (4~16자리 숫자)");
        input.setPadding(dp(20), dp(14), dp(20), dp(14));
        new AlertDialog.Builder(activity)
                .setTitle("🔑 원격 관리자 PIN 변경")
                .setView(input)
                .setPositiveButton("변경", (d, w) -> {
                    String pin = input.getText().toString().trim();
                    if (!AdminInputValidator.isValidPin(pin)) {
                        Toast.makeText(activity, "PIN은 4~16자리 숫자로 입력해 주세요.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    callbacks.onSendCommand("setpin:" + pin);
                })
                .setNegativeButton("취소", null)
                .show();
    }

    public void showAppControlDialog(final JSONObject app) {
        final String label = app.optString("label", "");
        final String pkg = app.optString("packageName", "");
        final int sessionMin = app.optInt("sessionLimitMin", 0);
        final int dailyMin = app.optInt("dailyLimitMin", 0);
        final boolean bgAudio = app.optBoolean("bgAudio", false);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(8));

        final EditText etSession = new EditText(activity);
        etSession.setInputType(InputType.TYPE_CLASS_NUMBER);
        etSession.setHint("1회 연속 시간(분, 0=무제한)");
        etSession.setText(String.valueOf(sessionMin));
        box.addView(etSession);

        final EditText etDaily = new EditText(activity);
        etDaily.setInputType(InputType.TYPE_CLASS_NUMBER);
        etDaily.setHint("일일 총 시간(분, 0=무제한)");
        etDaily.setText(String.valueOf(dailyMin));
        box.addView(etDaily);

        final CheckBox cbBg = new CheckBox(activity);
        cbBg.setText("🎵 백그라운드 재생 카운트 (음악앱용)");
        cbBg.setChecked(bgAudio);
        box.addView(cbBg);

        new AlertDialog.Builder(activity)
                .setTitle(label + " 설정 / 연장")
                .setView(box)
                .setPositiveButton("저장", (d, w) -> {
                    try {
                        app.put("allowed", true);
                        app.put("sessionLimitMin", Math.max(0, Math.min(1440, parseIntSafe(etSession.getText().toString()))));
                        app.put("dailyLimitMin", Math.max(0, Math.min(1440, parseIntSafe(etDaily.getText().toString()))));
                        app.put("bgAudio", cbBg.isChecked());
                        callbacks.onAppSettingsSaved(app);
                    } catch (Exception e) {
                        AdminLogger.w(TAG, "showAppControlDialog", "Failed updating app JSON", e);
                    }
                })
                .setNeutralButton("+10분 연장", (d, w) -> callbacks.onSendCommand("extend:" + pkg + ":10"))
                .setNegativeButton("시간 초기화", (d, w) -> callbacks.onSendCommand("reset:" + pkg))
                .show();
    }

    private int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, activity.getResources().getDisplayMetrics());
    }
}
