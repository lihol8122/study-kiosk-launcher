package com.study.kiosklauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Controls PIN verification dialogs, local admin menu, app picker, timer config, and cloud pairing UI.
 * Extracted from MainActivity to separate admin UI from launcher home grid (FR-07).
 */
public class AdminMenuController {

    private static final String TAG = "AdminMenuController";

    public interface Host {
        List<MainActivity.AppEntry> getAllowedApps();
        List<MainActivity.AppEntry> queryAllLaunchableApps();
        Drawable iconOf(MainActivity.AppEntry app);
        boolean isDarkTheme();
        void updateBadges();
        void loadAllowedApps();
        void triggerCloudSync(boolean showToast, boolean includeLocation);
        String formatRemaining(long ms);
    }

    private final Activity activity;
    private final KioskManager kioskManager;
    private final CloudSyncManager cloudSyncManager;
    private final Host host;

    public AdminMenuController(Activity activity, KioskManager kioskManager,
                               CloudSyncManager cloudSyncManager, Host host) {
        this.activity = activity;
        this.kioskManager = kioskManager;
        this.cloudSyncManager = cloudSyncManager;
        this.host = host;
    }

    public void showAdminPinDialog() {
        promptPinForAction(new Runnable() {
            @Override
            public void run() {
                showAdminMenuDialog();
            }
        });
    }

    public void promptPinForAction(final Runnable onVerified) {
        long lockedMs = kioskManager.getPinLockRemainingMs();
        if (lockedMs > 0L) {
            Toast.makeText(activity, pinLockMessage(lockedMs), Toast.LENGTH_LONG).show();
            return;
        }
        final EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint(kioskManager.isDefaultPin() ? "관리자 PIN 입력 (초기값: 1234)" : "관리자 PIN 입력");
        input.setPadding(dp(20), dp(14), dp(20), dp(14));

        new AlertDialog.Builder(activity)
                .setTitle("관리자 인증")
                .setView(input)
                .setPositiveButton("확인", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String pin = input.getText().toString().trim();
                        if (kioskManager.verifyPin(pin)) {
                            onVerified.run();
                        } else {
                            long nowLockedMs = kioskManager.getPinLockRemainingMs();
                            Toast.makeText(activity,
                                    nowLockedMs > 0L ? pinLockMessage(nowLockedMs) : "PIN 번호가 일치하지 않습니다.",
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private String pinLockMessage(long remainingMs) {
        long sec = (remainingMs + 999L) / 1000L;
        String wait = sec >= 60L ? ((sec + 59L) / 60L) + "분" : sec + "초";
        return "PIN을 여러 번 틀렸습니다. " + wait + " 후 다시 시도해 주세요.";
    }

    private void showAdminMenuDialog() {
        final boolean isOwner = kioskManager.isDeviceOwner();
        final boolean isLocked = kioskManager.isKioskEnabledPref();
        final boolean linkBlocked = kioskManager.isLinkBlockingEnabled();
        final int allowedCount = kioskManager.getAllowedPackages().size();

        final List<String> items = new ArrayList<>();
        if (isOwner) {
            items.add(isLocked ? "🔒 완전 잠금: 켜짐 (눌러서 끄기)" : "🔓 완전 잠금: 꺼짐 (눌러서 켜기)");
        } else {
            items.add(isLocked ? "🔒 완전 잠금(미등록): 켜짐 · 설정/안내" : "🔓 완전 잠금(미등록): 꺼짐 · 설정/안내");
        }
        items.add("📱 허용할 앱 선택 (" + allowedCount + "개 허용됨)");
        items.add("⏱️ 앱별 시간 제한 / 연장");
        items.add(cloudSyncManager.isConfigured()
                ? "☁️ 원격 관리 연결됨 (" + cloudSyncManager.getDeviceId() + ")"
                : "☁️ 원격 관리 연결 설정");
        items.add(linkBlocked ? "🚫 외부 하이퍼링크 차단: 켜짐 (눌러서 끄기)" : "🔗 외부 하이퍼링크 차단: 꺼짐 (눌러서 켜기)");

        items.add("🏠 원래 런처로 나가기");
        items.add("⌨️ 키보드 설정 (쿼티 / 천지인)");
        if (!isOwner) {
            items.add("📋 완전 잠금(Device Owner) ADB 명령어 보기");
        }
        items.add("📶 Wi-Fi 설정 열기");
        items.add("📡 NFC 설정 열기 (교통카드)");
        items.add("🖥️ 화면 설정 열기 (자동 꺼짐)");
        items.add("📍 위치 설정 열기 (GPS)");
        items.add("🔑 관리자 PIN 번호 변경");
        if (isOwner) {
            items.add("⚠️ Device Owner 해제 (앱 삭제 준비)");
        }

        new AlertDialog.Builder(activity)
                .setTitle(isOwner ? "관리자 메뉴 (Device Owner 활성)" : "관리자 메뉴 (일반 모드)")
                .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String selected = items.get(which);
                        if (selected.startsWith("🔒") || selected.startsWith("🔓")) {
                            handleToggleKiosk(isOwner, isLocked);
                        } else if (selected.startsWith("📱")) {
                            showAppPickerDialog();
                        } else if (selected.startsWith("⏱️")) {
                            showTimerAppListDialog();
                        } else if (selected.startsWith("☁️")) {
                            showCloudConfigDialog();
                        } else if (selected.startsWith("🚫") || selected.startsWith("🔗")) {
                            handleToggleLinkBlock(isOwner, linkBlocked);
                        } else if (selected.startsWith("🏠")) {
                            exitToSystemLauncher(isOwner);
                        } else if (selected.startsWith("⌨️")) {
                            openKeyboardSettings(isOwner);
                        } else if (selected.startsWith("📶")) {
                            openSystemSettings(Settings.ACTION_WIFI_SETTINGS, isOwner);
                        } else if (selected.startsWith("📡")) {
                            openSystemSettings(Settings.ACTION_NFC_SETTINGS, isOwner);
                        } else if (selected.startsWith("🖥️")) {
                            openSystemSettings(Settings.ACTION_DISPLAY_SETTINGS, isOwner);
                        } else if (selected.startsWith("📍")) {
                            openSystemSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS, isOwner);
                        } else if (selected.startsWith("🔑")) {
                            showChangePinDialog();
                        } else if (selected.startsWith("📋")) {
                            showAdbHelpDialog();
                        } else if (selected.startsWith("⚠️")) {
                            confirmClearDeviceOwner();
                        }
                    }
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    private void handleToggleKiosk(boolean isOwner, boolean isLocked) {
        if (isOwner) {
            if (isLocked) {
                kioskManager.disableKioskMode(activity);
                Toast.makeText(activity, "완전 잠금이 꺼졌습니다.", Toast.LENGTH_LONG).show();
            } else {
                kioskManager.enableKioskMode(activity);
                Toast.makeText(activity, "완전 잠금이 켜졌습니다.", Toast.LENGTH_SHORT).show();
            }
            cloudSyncManager.markLocalPolicyChanged();
            host.updateBadges();
        } else {
            kioskManager.setKioskEnabledPref(!isLocked);
            cloudSyncManager.markLocalPolicyChanged();
            host.updateBadges();
            showAdbHelpDialog();
        }
    }

    private void handleToggleLinkBlock(boolean isOwner, boolean linkBlocked) {
        boolean next = !linkBlocked;
        kioskManager.setLinkBlockingEnabled(next);
        cloudSyncManager.markLocalPolicyChanged();
        if (isOwner) {
            kioskManager.applyLinkBlockingPolicy();
        }
        host.updateBadges();
        Toast.makeText(activity,
                next ? "외부 하이퍼링크 차단이 켜졌습니다." : "외부 하이퍼링크 차단이 꺼졌습니다.",
                Toast.LENGTH_SHORT).show();
    }

    private void openSystemSettings(String action, boolean isOwner) {
        if (isOwner) {
            kioskManager.disableKioskModeTemporarily(activity);
            host.updateBadges();
        }
        try {
            activity.startActivity(new Intent(action));
        } catch (Exception e) {
            KioskLogger.w(TAG, "openSystemSettings", "Unable to open settings action " + action, e);
            if (isOwner && kioskManager.isRelockPending()) {
                kioskManager.enableKioskMode(activity);
                host.updateBadges();
            }
            Toast.makeText(activity, "이 기기에서 열 수 없는 설정 화면입니다.", Toast.LENGTH_SHORT).show();
        }
    }

    private void exitToSystemLauncher(boolean isOwner) {
        if (isOwner) {
            kioskManager.disableKioskMode(activity);
            cloudSyncManager.markLocalPolicyChanged();
            host.updateBadges();
        }
        try {
            PackageManager pm = activity.getPackageManager();
            Intent homeIntent = new Intent(Intent.ACTION_MAIN);
            homeIntent.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> launchers = pm.queryIntentActivities(homeIntent, 0);
            String myPkg = activity.getPackageName();
            for (ResolveInfo ri : launchers) {
                if (ri.activityInfo != null && !myPkg.equals(ri.activityInfo.packageName)) {
                    Intent launch = new Intent(Intent.ACTION_MAIN);
                    launch.addCategory(Intent.CATEGORY_HOME);
                    launch.setComponent(new ComponentName(
                            ri.activityInfo.packageName, ri.activityInfo.name));
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    activity.startActivity(launch);
                    activity.finish();
                    return;
                }
            }
        } catch (Exception e) {
            KioskLogger.w(TAG, "exitToSystemLauncher", "Failed launching fallback home", e);
        }
        try {
            activity.startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        } catch (Exception e) {
            KioskLogger.w(TAG, "exitToSystemLauncher", "Failed opening home settings", e);
        }
        activity.finish();
    }

    private void showCloudConfigDialog() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(14), dp(20), dp(8));

        final EditText etDeviceId = new EditText(activity);
        etDeviceId.setHint("기기 ID (예: A1B2)");
        etDeviceId.setText(cloudSyncManager.getDeviceId());
        etDeviceId.setSingleLine(true);
        layout.addView(etDeviceId);

        final EditText etCode = new EditText(activity);
        etCode.setHint("페어링 코드 (6자리 영문/숫자)");
        etCode.setText(cloudSyncManager.getPairingCode());
        etCode.setSingleLine(true);
        layout.addView(etCode);

        final EditText etUrl = new EditText(activity);
        etUrl.setHint("관리자 서버 주소 (https://...)");
        etUrl.setText(cloudSyncManager.getServerUrl());
        etUrl.setSingleLine(true);
        layout.addView(etUrl);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle("☁️ 원격 관리 연결")
                .setView(layout)
                .setPositiveButton("저장 및 동기화", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        boolean saved = cloudSyncManager.saveCredentials(
                                etUrl.getText().toString(),
                                etDeviceId.getText().toString(),
                                etCode.getText().toString());
                        if (!saved) {
                            Toast.makeText(activity, "보안 정책상 https:// 서버 주소만 허용됩니다.", Toast.LENGTH_LONG).show();
                            return;
                        }
                        host.triggerCloudSync(true, false);
                        cloudSyncManager.requestFreshLocation(new Runnable() {
                            @Override
                            public void run() {
                                host.triggerCloudSync(false, true);
                            }
                        });
                    }
                })
                .setNegativeButton("닫기", null);

        if (cloudSyncManager.isConfigured()) {
            builder.setNeutralButton("연결 해제", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    cloudSyncManager.clearCredentials();
                    Toast.makeText(activity, "원격 관리 연결이 해제되었습니다.", Toast.LENGTH_SHORT).show();
                }
            });
        }
        builder.show();
    }

    private void showTimerAppListDialog() {
        final List<MainActivity.AppEntry> allowedApps = host.getAllowedApps();
        if (allowedApps.isEmpty()) {
            Toast.makeText(activity, "먼저 '허용할 앱 선택'에서 앱을 추가해 주세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] rows = new String[allowedApps.size()];
        for (int i = 0; i < allowedApps.size(); i++) {
            MainActivity.AppEntry app = allowedApps.get(i);
            int dailyMin = kioskManager.getAppLimitMinutes(app.packageName);
            int sessionMin = kioskManager.getSessionLimitMinutes(app.packageName);
            String sessionStr = sessionMin > 0 ? "1회 " + sessionMin + "분" : "1회 무제한";
            String dailyStr = dailyMin > 0
                    ? "총 " + dailyMin + "분 (남음 " + host.formatRemaining(kioskManager.getRemainingMs(app.packageName)) + ")"
                    : "총 무제한";
            rows[i] = app.label + "\n" + sessionStr + " · " + dailyStr;
        }
        new AlertDialog.Builder(activity)
                .setTitle("시간 제한 설정 / 연장할 앱 선택")
                .setItems(rows, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        showAppTimerConfigDialog(allowedApps.get(which));
                    }
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    public void showAppTimerConfigDialog(final MainActivity.AppEntry app) {
        final int dailyLimit = kioskManager.getAppLimitMinutes(app.packageName);
        final int sessionLimit = kioskManager.getSessionLimitMinutes(app.packageName);
        final boolean bgAudio = kioskManager.isBgAudioCountEnabled(app.packageName);
        final List<String> opts = new ArrayList<>();
        if (dailyLimit > 0) {
            opts.add("➕ 일일 총 시간 +5분 연장");
            opts.add("➕ 일일 총 시간 +10분 연장");
            opts.add("➕ 일일 총 시간 +30분 연장");
            opts.add("🔄 오늘 사용 시간 초기화 (" + dailyLimit + "분)");
        }
        opts.add("⏳ 1회 연속 사용 시간 설정 (현재: " + (sessionLimit > 0 ? sessionLimit + "분" : "무제한") + ")");
        opts.add("📅 일일 총 사용 시간 설정 (현재: " + (dailyLimit > 0 ? dailyLimit + "분" : "무제한") + ")");
        opts.add(bgAudio ? "🎵 백그라운드 재생 카운트: 켜짐 (음악앱용)" : "🎵 백그라운드 재생 카운트: 꺼짐 (눌러서 켜기)");

        String title = app.label + (dailyLimit > 0
                ? " (남음: " + host.formatRemaining(kioskManager.getRemainingMs(app.packageName)) + ")"
                : "");

        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setItems(opts.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String choice = opts.get(which);
                        if (choice.startsWith("➕ 일일 총 시간 +5분")) {
                            kioskManager.extendAppTimeMinutes(app.packageName, 5);
                        } else if (choice.startsWith("➕ 일일 총 시간 +10분")) {
                            kioskManager.extendAppTimeMinutes(app.packageName, 10);
                        } else if (choice.startsWith("➕ 일일 총 시간 +30분")) {
                            kioskManager.extendAppTimeMinutes(app.packageName, 30);
                        } else if (choice.startsWith("🔄")) {
                            kioskManager.resetAppTimeToday(app.packageName);
                        } else if (choice.startsWith("⏳")) {
                            showMinutesPickerDialog(app, true);
                            return;
                        } else if (choice.startsWith("📅")) {
                            showMinutesPickerDialog(app, false);
                            return;
                        } else if (choice.startsWith("🎵")) {
                            kioskManager.setBgAudioCountEnabled(app.packageName, !bgAudio);
                        }
                        cloudSyncManager.markLocalPolicyChanged();
                        kioskManager.updateLockTaskWhitelist();
                        host.loadAllowedApps();
                        Toast.makeText(activity, app.label + " 시간 설정이 반영되었습니다.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    private void showMinutesPickerDialog(final MainActivity.AppEntry app, final boolean isSessionLimit) {
        final int[] presets = isSessionLimit
                ? new int[]{0, 1, 2, 3, 5, 10, 15, 20, 30}
                : new int[]{0, 5, 10, 15, 20, 30, 45, 60, 90, 120};
        final String[] labels = new String[presets.length + 1];
        for (int i = 0; i < presets.length; i++) {
            labels[i] = presets[i] == 0 ? "♾️ 무제한" : presets[i] + "분";
        }
        labels[presets.length] = "⌨️ 직접 입력 (분)";

        new AlertDialog.Builder(activity)
                .setTitle(app.label + (isSessionLimit ? " · 1회 연속 사용 시간" : " · 일일 총 사용 시간"))
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == presets.length) {
                            showCustomMinutesInput(app, isSessionLimit);
                            return;
                        }
                        int min = presets[which];
                        if (isSessionLimit) {
                            kioskManager.setSessionLimitMinutes(app.packageName, min);
                        } else {
                            kioskManager.setAppLimitMinutes(app.packageName, min);
                        }
                        cloudSyncManager.markLocalPolicyChanged();
                        kioskManager.updateLockTaskWhitelist();
                        host.loadAllowedApps();
                        Toast.makeText(activity,
                                app.label + (isSessionLimit ? " 1회 연속 " : " 일일 총 ")
                                        + (min == 0 ? "무제한" : min + "분") + " 설정됨",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showCustomMinutesInput(final MainActivity.AppEntry app, final boolean isSessionLimit) {
        final EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint("분 단위 숫자 입력 (예: 7)");
        input.setPadding(dp(20), dp(14), dp(20), dp(14));

        new AlertDialog.Builder(activity)
                .setTitle(isSessionLimit ? "1회 연속 사용 시간 (분)" : "일일 총 사용 시간 (분)")
                .setView(input)
                .setPositiveButton("저장", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String raw = input.getText().toString().trim();
                        if (raw.isEmpty()) return;
                        try {
                            int min = Math.min(1440, Integer.parseInt(raw));
                            if (isSessionLimit) {
                                kioskManager.setSessionLimitMinutes(app.packageName, min);
                            } else {
                                kioskManager.setAppLimitMinutes(app.packageName, min);
                            }
                            cloudSyncManager.markLocalPolicyChanged();
                            kioskManager.updateLockTaskWhitelist();
                            host.loadAllowedApps();
                            Toast.makeText(activity,
                                    app.label + " " + (min <= 0 ? "무제한" : min + "분") + " 설정됨",
                                    Toast.LENGTH_SHORT).show();
                        } catch (NumberFormatException e) {
                            Toast.makeText(activity, "올바른 숫자를 입력해 주세요.", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showAppPickerDialog() {
        final List<MainActivity.AppEntry> allApps = host.queryAllLaunchableApps();
        final Set<String> selectedSet = new HashSet<>(kioskManager.getAllowedPackages());
        final boolean isDark = host.isDarkTheme();

        Collections.sort(allApps, new Comparator<MainActivity.AppEntry>() {
            @Override
            public int compare(MainActivity.AppEntry a, MainActivity.AppEntry b) {
                boolean aAllowed = selectedSet.contains(a.packageName);
                boolean bAllowed = selectedSet.contains(b.packageName);
                if (aAllowed != bAllowed) return aAllowed ? -1 : 1;
                return a.label.compareToIgnoreCase(b.label);
            }
        });

        final List<MainActivity.AppEntry> filteredApps = new ArrayList<>(allApps);

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(12), dp(16), dp(4));

        final EditText etFilter = new EditText(activity);
        etFilter.setHint("앱 이름 또는 패키지명 검색...");
        etFilter.setTextColor(Color.parseColor(isDark ? "#F1F5F9" : "#0F172A"));
        etFilter.setHintTextColor(Color.parseColor(isDark ? "#64748B" : "#94A3B8"));
        etFilter.setSingleLine(true);
        etFilter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        etFilter.setPadding(dp(12), dp(10), dp(12), dp(10));
        etFilter.setBackgroundResource(isDark ? R.drawable.bg_app_tile : R.drawable.bg_app_tile_light);
        LinearLayout.LayoutParams filterParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        filterParams.setMargins(0, 0, 0, dp(10));
        etFilter.setLayoutParams(filterParams);
        container.addView(etFilter);

        ListView listView = new ListView(activity);
        listView.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(360)));
        container.addView(listView);

        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("허용할 앱 선택")
                .setView(container)
                .setPositiveButton("저장 (" + selectedSet.size() + "개)", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        kioskManager.setAllowedPackages(selectedSet);
                        cloudSyncManager.markLocalPolicyChanged();
                        if (kioskManager.isDeviceOwner() && kioskManager.isKioskEnabledPref()) {
                            kioskManager.enableKioskMode(activity);
                        }
                        host.loadAllowedApps();
                        host.updateBadges();
                        Toast.makeText(activity,
                                selectedSet.size() + "개 앱이 허용 목록에 저장되었습니다.",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("취소", null)
                .create();

        final BaseAdapter pickerAdapter = new BaseAdapter() {
            @Override public int getCount() { return filteredApps.size(); }
            @Override public Object getItem(int position) { return filteredApps.get(position); }
            @Override public long getItemId(int position) { return position; }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout row;
                ImageView ivIcon;
                TextView tvName;
                TextView tvPkg;
                CheckBox cb;

                if (convertView == null) {
                    row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(4), dp(8), dp(4), dp(8));

                    ivIcon = new ImageView(activity);
                    LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(36), dp(36));
                    iconParams.setMargins(0, 0, dp(10), 0);
                    ivIcon.setLayoutParams(iconParams);
                    ivIcon.setTag("icon");
                    row.addView(ivIcon);

                    LinearLayout textCol = new LinearLayout(activity);
                    textCol.setOrientation(LinearLayout.VERTICAL);
                    textCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                    tvName = new TextView(activity);
                    tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                    tvName.setTextColor(Color.parseColor(isDark ? "#F1F5F9" : "#0F172A"));
                    tvName.setMaxLines(1);
                    tvName.setTag("name");
                    textCol.addView(tvName);

                    tvPkg = new TextView(activity);
                    tvPkg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                    tvPkg.setTextColor(Color.parseColor(isDark ? "#94A3B8" : "#64748B"));
                    tvPkg.setMaxLines(1);
                    tvPkg.setTag("pkg");
                    textCol.addView(tvPkg);

                    row.addView(textCol);

                    cb = new CheckBox(activity);
                    cb.setFocusable(false);
                    cb.setClickable(false);
                    cb.setTag("cb");
                    row.addView(cb);
                } else {
                    row = (LinearLayout) convertView;
                    ivIcon = row.findViewWithTag("icon");
                    tvName = row.findViewWithTag("name");
                    tvPkg = row.findViewWithTag("pkg");
                    cb = row.findViewWithTag("cb");
                }

                MainActivity.AppEntry app = filteredApps.get(position);
                ivIcon.setImageDrawable(host.iconOf(app));
                tvName.setText(app.label);
                tvPkg.setText(app.packageName);
                cb.setChecked(selectedSet.contains(app.packageName));
                return row;
            }
        };

        listView.setAdapter(pickerAdapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                MainActivity.AppEntry app = filteredApps.get(position);
                if (selectedSet.contains(app.packageName)) {
                    selectedSet.remove(app.packageName);
                } else {
                    selectedSet.add(app.packageName);
                }
                pickerAdapter.notifyDataSetChanged();
                android.widget.Button posBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                if (posBtn != null) {
                    posBtn.setText("저장 (" + selectedSet.size() + "개)");
                }
            }
        });

        etFilter.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String q = s.toString().trim().toLowerCase(Locale.ROOT);
                filteredApps.clear();
                for (MainActivity.AppEntry app : allApps) {
                    if (q.isEmpty()
                            || app.label.toLowerCase(Locale.ROOT).contains(q)
                            || app.packageName.toLowerCase(Locale.ROOT).contains(q)) {
                        filteredApps.add(app);
                    }
                }
                pickerAdapter.notifyDataSetChanged();
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        dialog.show();
    }

    private void openKeyboardSettings(boolean isOwner) {
        try {
            InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                String defaultIme = Settings.Secure.getString(
                        activity.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
                for (InputMethodInfo imi : imm.getEnabledInputMethodList()) {
                    if (imi.getId().equals(defaultIme) && imi.getSettingsActivity() != null) {
                        Intent intent = new Intent(Intent.ACTION_MAIN);
                        intent.setComponent(new ComponentName(imi.getPackageName(), imi.getSettingsActivity()));
                        activity.startActivity(intent);
                        return;
                    }
                }
            }
        } catch (Exception e) {
            KioskLogger.w(TAG, "openKeyboardSettings", "Failed opening direct IME settings", e);
        }
        openSystemSettings(Settings.ACTION_INPUT_METHOD_SETTINGS, isOwner);
    }

    private void showChangePinDialog() {
        final EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("새 PIN 번호 (4자리 이상 숫자)");
        input.setPadding(dp(20), dp(14), dp(20), dp(14));

        new AlertDialog.Builder(activity)
                .setTitle("관리자 PIN 변경")
                .setView(input)
                .setPositiveButton("저장", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String newPin = input.getText().toString().trim();
                        if (!RemoteCommandParser.isValidPin(newPin)) {
                            Toast.makeText(activity, "PIN은 4~16자리 숫자로 입력해 주세요.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        kioskManager.setPin(newPin);
                        Toast.makeText(activity, "관리자 PIN이 변경되었습니다.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showAdbHelpDialog() {
        String msg = "완전 잠금(Device Owner)을 활성화하려면:\n\n"
                + "1. 기존 Device Owner 앱이 있다면 먼저 해제\n"
                + "2. 폰 설정 > 계정에서 Google/Samsung 계정 모두 제거\n"
                + "3. 개발자 옵션에서 'USB 디버깅' 켜기\n"
                + "4. PC와 USB 연결 후 아래 명령어 1회 실행:\n\n"
                + kioskManager.getAdbCommand();

        new AlertDialog.Builder(activity)
                .setTitle("Device Owner 설정 방법")
                .setMessage(msg)
                .setPositiveButton("확인", null)
                .show();
    }

    private void confirmClearDeviceOwner() {
        new AlertDialog.Builder(activity)
                .setTitle("Device Owner 해제")
                .setMessage("완전 잠금 권한을 해제하시겠습니까?\n해제 후에는 일반 앱처럼 삭제할 수 있습니다.")
                .setPositiveButton("해제", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        boolean ok = kioskManager.clearDeviceOwner(activity);
                        cloudSyncManager.markLocalPolicyChanged();
                        host.updateBadges();
                        Toast.makeText(activity,
                                ok ? "Device Owner가 해제되었습니다." : "해제에 실패했습니다.",
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, activity.getResources().getDisplayMetrics());
    }
}
