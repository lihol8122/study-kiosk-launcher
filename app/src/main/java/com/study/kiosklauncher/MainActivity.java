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
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {

    private static class AppEntry {
        String packageName;
        String label;
        Drawable icon;
    }

    private KioskManager kioskManager;
    private final Handler clockHandler = new Handler(Looper.getMainLooper());
    private final Runnable clockRunnable = new Runnable() {
        @Override
        public void run() {
            updateClock();
            clockHandler.postDelayed(this, 15000);
        }
    };

    private LinearLayout layoutHeaderTitle;
    private TextView tvClock;
    private TextView tvDate;
    private TextView tvLockBadge;
    private TextView tvLinkBadge;
    private GridView gridApps;
    private LinearLayout layoutEmpty;

    private final List<AppEntry> allowedApps = new ArrayList<>();
    private AppGridAdapter gridAdapter;

    private int titleTapCount = 0;
    private long firstTapTime = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        kioskManager = new KioskManager(this);
        bindViews();
        setupListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (kioskManager.isDeviceOwner() && kioskManager.isKioskEnabledPref()) {
            kioskManager.enableKioskMode(this);
        }
        updateBadges();
        loadAllowedApps();
        updateClock();
        clockHandler.removeCallbacks(clockRunnable);
        clockHandler.postDelayed(clockRunnable, 15000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        clockHandler.removeCallbacks(clockRunnable);
    }

    @Override
    public void onBackPressed() {
        // Launcher home should never exit on Back button
    }

    private void bindViews() {
        layoutHeaderTitle = findViewById(R.id.layoutHeaderTitle);
        tvClock = findViewById(R.id.tvClock);
        tvDate = findViewById(R.id.tvDate);
        tvLockBadge = findViewById(R.id.tvLockBadge);
        tvLinkBadge = findViewById(R.id.tvLinkBadge);
        gridApps = findViewById(R.id.gridApps);
        layoutEmpty = findViewById(R.id.layoutEmpty);

        gridAdapter = new AppGridAdapter();
        gridApps.setAdapter(gridAdapter);
    }

    private void setupListeners() {
        gridApps.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < allowedApps.size()) {
                    launchApp(allowedApps.get(position).packageName);
                }
            }
        });

        // Admin trigger 1: Tap clock/title 5 times within 3 seconds
        layoutHeaderTitle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                long now = System.currentTimeMillis();
                if (now - firstTapTime > 3000) {
                    titleTapCount = 1;
                    firstTapTime = now;
                } else {
                    titleTapCount++;
                    if (titleTapCount >= 5) {
                        titleTapCount = 0;
                        showAdminPinDialog();
                    }
                }
            }
        });

        // Admin trigger 2: Long press lock badge
        tvLockBadge.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showAdminPinDialog();
                return true;
            }
        });
    }

    private void updateClock() {
        Date now = new Date();
        SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.KOREA);
        SimpleDateFormat dateFmt = new SimpleDateFormat("M월 d일 (E) · 학습 전용 런처", Locale.KOREA);
        tvClock.setText(timeFmt.format(now));
        tvDate.setText(dateFmt.format(now));
    }

    private void updateBadges() {
        if (kioskManager.isDeviceOwner()) {
            if (kioskManager.isKioskEnabledPref()) {
                tvLockBadge.setText("🔒 잠금 중");
                tvLockBadge.setTextColor(Color.parseColor("#6EE7B7"));
            } else {
                tvLockBadge.setText("🔓 잠금 해제됨");
                tvLockBadge.setTextColor(Color.parseColor("#FCD34D"));
            }
        } else {
            tvLockBadge.setText("일반 모드");
            tvLockBadge.setTextColor(Color.parseColor("#CBD5E1"));
        }

        if (kioskManager.isDeviceOwner() && kioskManager.isKioskEnabledPref() && kioskManager.isLinkBlockingEnabled()) {
            tvLinkBadge.setText("🚫 외부 링크 차단 중");
            tvLinkBadge.setTextColor(Color.parseColor("#93C5FD"));
        } else if (kioskManager.isLinkBlockingEnabled()) {
            tvLinkBadge.setText("🔗 링크 차단 설정됨");
            tvLinkBadge.setTextColor(Color.parseColor("#94A3B8"));
        } else {
            tvLinkBadge.setText("🔗 링크 차단 꺼짐");
            tvLinkBadge.setTextColor(Color.parseColor("#FCA5A5"));
        }
    }

    // ==================== App Whitelist Loading & Launching ====================

    private List<AppEntry> queryAllLaunchableApps() {
        PackageManager pm = getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);

        List<ResolveInfo> resolveInfos = pm.queryIntentActivities(mainIntent, 0);
        Map<String, AppEntry> dedup = new HashMap<>();
        String myPkg = getPackageName();

        for (ResolveInfo ri : resolveInfos) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg == null || pkg.equals(myPkg)) continue;
            if (dedup.containsKey(pkg)) continue;

            AppEntry entry = new AppEntry();
            entry.packageName = pkg;
            CharSequence labelCs = ri.loadLabel(pm);
            entry.label = labelCs != null ? labelCs.toString() : pkg;
            entry.icon = ri.loadIcon(pm);
            dedup.put(pkg, entry);
        }

        List<AppEntry> list = new ArrayList<>(dedup.values());
        Collections.sort(list, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return list;
    }

    private void loadAllowedApps() {
        Set<String> allowedSet = kioskManager.getAllowedPackages();
        List<AppEntry> allApps = queryAllLaunchableApps();

        allowedApps.clear();
        for (AppEntry app : allApps) {
            if (allowedSet.contains(app.packageName)) {
                allowedApps.add(app);
            }
        }

        gridAdapter.notifyDataSetChanged();
        if (allowedApps.isEmpty()) {
            gridApps.setVisibility(View.GONE);
            layoutEmpty.setVisibility(View.VISIBLE);
        } else {
            gridApps.setVisibility(View.VISIBLE);
            layoutEmpty.setVisibility(View.GONE);
        }
    }

    private void launchApp(String packageName) {
        try {
            Intent launchIntent = getPackageManager().getLaunchIntentForPackage(packageName);
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launchIntent);
            } else {
                Toast.makeText(this, "앱을 실행할 수 없습니다.", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "실행 중 오류가 발생했습니다.", Toast.LENGTH_SHORT).show();
        }
    }

    private class AppGridAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return allowedApps.size();
        }

        @Override
        public Object getItem(int position) {
            return allowedApps.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = LayoutInflater.from(MainActivity.this)
                        .inflate(R.layout.item_app_tile, parent, false);
            }
            AppEntry app = allowedApps.get(position);
            ImageView ivIcon = v.findViewById(R.id.ivAppIcon);
            TextView tvLabel = v.findViewById(R.id.tvAppLabel);
            ivIcon.setImageDrawable(app.icon);
            tvLabel.setText(app.label);
            return v;
        }
    }

    // ==================== Admin PIN & Menu ====================

    private void showAdminPinDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("관리자 PIN 입력 (초기값: 1234)");
        input.setPadding(dp(20), dp(14), dp(20), dp(14));

        new AlertDialog.Builder(this)
                .setTitle("관리자 인증")
                .setView(input)
                .setPositiveButton("확인", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String pin = input.getText().toString().trim();
                        if (kioskManager.verifyPin(pin)) {
                            showAdminMenuDialog();
                        } else {
                            Toast.makeText(MainActivity.this, "PIN 번호가 일치하지 않습니다.", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showAdminMenuDialog() {
        final boolean isOwner = kioskManager.isDeviceOwner();
        final boolean isLocked = kioskManager.isKioskEnabledPref();
        final boolean linkBlocked = kioskManager.isLinkBlockingEnabled();
        final int allowedCount = kioskManager.getAllowedPackages().size();

        final List<String> items = new ArrayList<>();
        items.add("📱 허용할 앱 선택 (" + allowedCount + "개 허용됨)");
        items.add(linkBlocked ? "🚫 외부 하이퍼링크 차단: 켜짐 (눌러서 끄기)" : "🔗 외부 하이퍼링크 차단: 꺼짐 (눌러서 켜기)");

        if (isOwner) {
            items.add(isLocked ? "🔓 잠금 일시 해제 (관리자 모드)" : "🔒 완전 잠금 다시 켜기");
            items.add("🏠 원래 런처로 나가기");
            items.add("⌨️ 키보드 설정 (쿼티 / 천지인)");
            items.add("📶 Wi-Fi 설정 열기");
            items.add("📡 NFC 설정 열기 (교통카드)");
            items.add("🔑 관리자 PIN 번호 변경");
            items.add("⚠️ Device Owner 해제 (앱 삭제 준비)");
        } else {
            items.add("🏠 원래 런처로 나가기");
            items.add("⌨️ 키보드 설정 (쿼티 / 천지인)");
            items.add("📋 완전 잠금(Device Owner) ADB 명령어 보기");
            items.add("📶 Wi-Fi 설정 열기");
            items.add("📡 NFC 설정 열기 (교통카드)");
            items.add("🔑 관리자 PIN 번호 변경");
        }

        new AlertDialog.Builder(this)
                .setTitle(isOwner ? "관리자 메뉴 (Device Owner 활성)" : "관리자 메뉴 (일반 모드)")
                .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String selected = items.get(which);
                        if (selected.startsWith("📱")) {
                            showAppPickerDialog();
                        } else if (selected.startsWith("🚫") || selected.startsWith("🔗")) {
                            boolean next = !linkBlocked;
                            kioskManager.setLinkBlockingEnabled(next);
                            if (isOwner) {
                                kioskManager.applyLinkBlockingPolicy();
                            }
                            updateBadges();
                            Toast.makeText(MainActivity.this,
                                    next ? "외부 하이퍼링크 차단이 켜졌습니다." : "외부 하이퍼링크 차단이 꺼졌습니다.",
                                    Toast.LENGTH_SHORT).show();
                        } else if (selected.startsWith("🔓")) {
                            kioskManager.disableKioskMode(MainActivity.this);
                            updateBadges();
                            Toast.makeText(MainActivity.this,
                                    "잠금이 일시 해제되었습니다.",
                                    Toast.LENGTH_LONG).show();
                        } else if (selected.startsWith("🔒")) {
                            kioskManager.enableKioskMode(MainActivity.this);
                            updateBadges();
                            Toast.makeText(MainActivity.this,
                                    "완전 잠금 모드가 활성화되었습니다.",
                                    Toast.LENGTH_SHORT).show();
                        } else if (selected.startsWith("🏠")) {
                            exitToSystemLauncher(isOwner);
                        } else if (selected.startsWith("⌨️")) {
                            openKeyboardSettings(isOwner);
                        } else if (selected.startsWith("📶")) {
                            if (isOwner) {
                                kioskManager.disableKioskMode(MainActivity.this);
                                updateBadges();
                            }
                            startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
                        } else if (selected.startsWith("📡")) {
                            if (isOwner) {
                                kioskManager.disableKioskMode(MainActivity.this);
                                updateBadges();
                            }
                            startActivity(new Intent(Settings.ACTION_NFC_SETTINGS));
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

    private void exitToSystemLauncher(boolean isOwner) {
        if (isOwner) {
            kioskManager.disableKioskMode(MainActivity.this);
            updateBadges();
        }
        try {
            PackageManager pm = getPackageManager();
            Intent homeIntent = new Intent(Intent.ACTION_MAIN);
            homeIntent.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> launchers = pm.queryIntentActivities(homeIntent, 0);
            String myPkg = getPackageName();
            for (ResolveInfo ri : launchers) {
                if (ri.activityInfo != null && !myPkg.equals(ri.activityInfo.packageName)) {
                    Intent launch = new Intent(Intent.ACTION_MAIN);
                    launch.addCategory(Intent.CATEGORY_HOME);
                    launch.setComponent(new ComponentName(
                            ri.activityInfo.packageName, ri.activityInfo.name));
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(launch);
                    finish();
                    return;
                }
            }
        } catch (Exception ignored) {
        }
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        } catch (Exception ignored) {
        }
        finish();
    }

    private void showAppPickerDialog() {
        final List<AppEntry> allApps = queryAllLaunchableApps();
        final Set<String> selectedSet = new HashSet<>(kioskManager.getAllowedPackages());

        // Sort so currently allowed apps appear first
        Collections.sort(allApps, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                boolean aAllowed = selectedSet.contains(a.packageName);
                boolean bAllowed = selectedSet.contains(b.packageName);
                if (aAllowed != bAllowed) {
                    return aAllowed ? -1 : 1;
                }
                return a.label.compareToIgnoreCase(b.label);
            }
        });

        final List<AppEntry> filteredApps = new ArrayList<>(allApps);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(12), dp(16), dp(4));

        final EditText etFilter = new EditText(this);
        etFilter.setHint("앱 이름 또는 패키지명 검색...");
        etFilter.setSingleLine(true);
        etFilter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        etFilter.setPadding(dp(12), dp(10), dp(12), dp(10));
        etFilter.setBackgroundResource(R.drawable.bg_app_tile);
        LinearLayout.LayoutParams filterParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        filterParams.setMargins(0, 0, 0, dp(10));
        etFilter.setLayoutParams(filterParams);
        container.addView(etFilter);

        ListView listView = new ListView(this);
        LinearLayout.LayoutParams listParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(360));
        listView.setLayoutParams(listParams);
        container.addView(listView);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("허용할 앱 선택")
                .setView(container)
                .setPositiveButton("저장 (" + selectedSet.size() + "개)", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        kioskManager.setAllowedPackages(selectedSet);
                        if (kioskManager.isDeviceOwner() && kioskManager.isKioskEnabledPref()) {
                            kioskManager.enableKioskMode(MainActivity.this);
                        }
                        loadAllowedApps();
                        updateBadges();
                        Toast.makeText(MainActivity.this,
                                selectedSet.size() + "개 앱이 허용 목록에 저장되었습니다.",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("취소", null)
                .create();

        final BaseAdapter pickerAdapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return filteredApps.size();
            }

            @Override
            public Object getItem(int position) {
                return filteredApps.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout row;
                ImageView ivIcon;
                TextView tvName;
                TextView tvPkg;
                CheckBox cb;

                if (convertView == null) {
                    row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(4), dp(8), dp(4), dp(8));

                    ivIcon = new ImageView(MainActivity.this);
                    LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(36), dp(36));
                    iconParams.setMargins(0, 0, dp(10), 0);
                    ivIcon.setLayoutParams(iconParams);
                    ivIcon.setTag("icon");
                    row.addView(ivIcon);

                    LinearLayout textCol = new LinearLayout(MainActivity.this);
                    textCol.setOrientation(LinearLayout.VERTICAL);
                    textCol.setLayoutParams(new LinearLayout.LayoutParams(
                            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                    tvName = new TextView(MainActivity.this);
                    tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                    tvName.setTextColor(Color.parseColor("#0F172A"));
                    tvName.setMaxLines(1);
                    tvName.setTag("name");
                    textCol.addView(tvName);

                    tvPkg = new TextView(MainActivity.this);
                    tvPkg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                    tvPkg.setTextColor(Color.parseColor("#64748B"));
                    tvPkg.setMaxLines(1);
                    tvPkg.setTag("pkg");
                    textCol.addView(tvPkg);

                    row.addView(textCol);

                    cb = new CheckBox(MainActivity.this);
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

                AppEntry app = filteredApps.get(position);
                ivIcon.setImageDrawable(app.icon);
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
                AppEntry app = filteredApps.get(position);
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
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String q = s.toString().trim().toLowerCase(Locale.ROOT);
                filteredApps.clear();
                for (AppEntry app : allApps) {
                    if (q.isEmpty()
                            || app.label.toLowerCase(Locale.ROOT).contains(q)
                            || app.packageName.toLowerCase(Locale.ROOT).contains(q)) {
                        filteredApps.add(app);
                    }
                }
                pickerAdapter.notifyDataSetChanged();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        dialog.show();
    }

    private void openKeyboardSettings(boolean isOwner) {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                String defaultIme = Settings.Secure.getString(
                        getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
                for (InputMethodInfo imi : imm.getEnabledInputMethodList()) {
                    if (imi.getId().equals(defaultIme) && imi.getSettingsActivity() != null) {
                        Intent intent = new Intent(Intent.ACTION_MAIN);
                        intent.setComponent(new ComponentName(imi.getPackageName(), imi.getSettingsActivity()));
                        startActivity(intent);
                        return;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        if (isOwner) {
            kioskManager.disableKioskMode(MainActivity.this);
            updateBadges();
        }
        startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
    }

    private void showChangePinDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("새 PIN 번호 (4자리 이상 숫자)");
        input.setPadding(dp(20), dp(14), dp(20), dp(14));

        new AlertDialog.Builder(this)
                .setTitle("관리자 PIN 변경")
                .setView(input)
                .setPositiveButton("저장", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String newPin = input.getText().toString().trim();
                        if (newPin.length() < 4) {
                            Toast.makeText(MainActivity.this, "PIN은 4자리 이상 입력해 주세요.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        kioskManager.setPin(newPin);
                        Toast.makeText(MainActivity.this, "관리자 PIN이 변경되었습니다.", Toast.LENGTH_SHORT).show();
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

        new AlertDialog.Builder(this)
                .setTitle("Device Owner 설정 방법")
                .setMessage(msg)
                .setPositiveButton("확인", null)
                .show();
    }

    private void confirmClearDeviceOwner() {
        new AlertDialog.Builder(this)
                .setTitle("Device Owner 해제")
                .setMessage("완전 잠금 권한을 해제하시겠습니까?\n해제 후에는 일반 앱처럼 삭제할 수 있습니다.")
                .setPositiveButton("해제", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        boolean ok = kioskManager.clearDeviceOwner(MainActivity.this);
                        updateBadges();
                        Toast.makeText(MainActivity.this,
                                ok ? "Device Owner가 해제되었습니다." : "해제에 실패했습니다.",
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }
}
