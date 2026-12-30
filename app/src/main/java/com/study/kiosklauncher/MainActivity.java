package com.study.kiosklauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.DragEvent;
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
        ResolveInfo info;
    }

    private final Map<String, Drawable> iconCache = new HashMap<>();

    /** Icons are decoded only for rows that are actually shown (not for every installed app on every sync). */
    private Drawable iconOf(AppEntry app) {
        Drawable cached = iconCache.get(app.packageName);
        if (cached == null && app.info != null) {
            try {
                cached = app.info.loadIcon(getPackageManager());
                iconCache.put(app.packageName, cached);
            } catch (Exception ignored) {
            }
        }
        return cached;
    }

    private KioskManager kioskManager;
    private CloudSyncManager cloudSyncManager;
    private final Handler clockHandler = new Handler(Looper.getMainLooper());
    private final Runnable clockRunnable = new Runnable() {
        @Override
        public void run() {
            updateClock();
            if (cloudSyncManager != null && cloudSyncManager.isConfigured()) {
                syncWithCloud(false, false);
            }
            clockHandler.postDelayed(this, 20000);
        }
    };

    private LinearLayout layoutHeaderTitle;
    private TextView tvClock;
    private TextView tvBattery;
    private TextView tvDate;
    private TextView tvLockBadge;
    private TextView tvLinkBadge;
    private TextView btnThemeToggle;
    private LinearLayout rootLayout;
    private LinearLayout headerLayout;
    private TextView tvEmptyTitle;
    private TextView tvEmptySub;
    private GridView gridApps;
    private LinearLayout layoutEmpty;

    private final android.content.BroadcastReceiver batteryReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateBatteryFromIntent(intent);
        }
    };
    private boolean batteryReceiverRegistered = false;

    private final List<AppEntry> allowedApps = new ArrayList<>();
    private AppGridAdapter gridAdapter;

    private int titleTapCount = 0;
    private long firstTapTime = 0L;
    private int draggedPos = -1;
    private boolean dragMoved = false;
    private AppEntry draggedApp = null;
    private String currentAppLabel = "학습 런처 홈";
    private boolean isDarkTheme = true;
    private boolean initialLocationSent = false;
    private boolean isActivityVisible = false;
    private String pendingRemoteMessage = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        kioskManager = new KioskManager(this);
        isDarkTheme = kioskManager.isDarkTheme();
        setTheme(isDarkTheme ? R.style.AppTheme : R.style.AppThemeLight);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        cloudSyncManager = new CloudSyncManager(this);
        bindViews();
        applyThemeColors();
        setupListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        isActivityVisible = true;
        if (!batteryReceiverRegistered) {
            try {
                Intent sticky = registerReceiver(batteryReceiver, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                batteryReceiverRegistered = true;
                updateBatteryFromIntent(sticky);
            } catch (Exception ignored) {
            }
        }
        String activePkg = kioskManager.getActiveTimedPkg();
        if (activePkg != null && kioskManager.isBgAudioCountEnabled(activePkg) && isMusicPlaying()) {
            // Keep background music countdown active while on launcher
        } else {
            TimerReceiver.cancelTimers(this);
            kioskManager.stopTimedSessionAndDeduct();
            currentAppLabel = "학습 런처 홈";
        }

        // isKioskIntended() also covers a temporary unlock made to open a settings screen: relock on return
        if (kioskManager.isDeviceOwner() && kioskManager.isKioskIntended()) {
            kioskManager.enableKioskMode(this);
        }
        updateBadges();
        loadAllowedApps();
        updateClock();
        if (pendingRemoteMessage != null) {
            String msg = pendingRemoteMessage;
            pendingRemoteMessage = null;
            showRemoteMessageDialog(msg);
        }
        if (cloudSyncManager.isConfigured()) {
            syncWithCloud(false, false);
            if (!initialLocationSent) {
                initialLocationSent = true;
                cloudSyncManager.requestFreshLocation(new Runnable() {
                    @Override
                    public void run() {
                        syncWithCloud(false, true);
                    }
                });
            }
        }
        clockHandler.removeCallbacks(clockRunnable);
        clockHandler.postDelayed(clockRunnable, 20000);
    }

    private boolean isMusicPlaying() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            return am != null && am.isMusicActive();
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        isActivityVisible = false;
        if (batteryReceiverRegistered) {
            try {
                unregisterReceiver(batteryReceiver);
            } catch (Exception ignored) {
            }
            batteryReceiverRegistered = false;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        clockHandler.removeCallbacks(clockRunnable);
    }

    @Override
    public void onBackPressed() {
        // Launcher home should never exit on Back button
    }

    private void bindViews() {
        rootLayout = findViewById(R.id.rootLayout);
        headerLayout = findViewById(R.id.headerLayout);
        layoutHeaderTitle = findViewById(R.id.layoutHeaderTitle);
        tvClock = findViewById(R.id.tvClock);
        tvBattery = findViewById(R.id.tvBattery);
        tvDate = findViewById(R.id.tvDate);
        btnThemeToggle = findViewById(R.id.btnThemeToggle);
        tvLockBadge = findViewById(R.id.tvLockBadge);
        tvLinkBadge = findViewById(R.id.tvLinkBadge);
        tvEmptyTitle = findViewById(R.id.tvEmptyTitle);
        tvEmptySub = findViewById(R.id.tvEmptySub);
        gridApps = findViewById(R.id.gridApps);
        layoutEmpty = findViewById(R.id.layoutEmpty);

        gridAdapter = new AppGridAdapter();
        gridApps.setAdapter(gridAdapter);
    }

    private void updateBatteryFromIntent(Intent intent) {
        if (tvBattery == null || intent == null) return;
        int level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1);
        if (level < 0 || scale <= 0) return;
        int pct = Math.round((level * 100f) / scale);
        int status = intent.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING
                || status == android.os.BatteryManager.BATTERY_STATUS_FULL;
        tvBattery.setText((charging ? "⚡ " : "🔋 ") + pct + "%");
        if (charging) {
            tvBattery.setTextColor(Color.parseColor("#6EE7B7"));
        } else if (pct <= 20) {
            tvBattery.setTextColor(Color.parseColor("#FCA5A5"));
        } else {
            tvBattery.setTextColor(Color.parseColor("#E2E8F0"));
        }
    }

    private void applyThemeColors() {
        if (isDarkTheme) {
            rootLayout.setBackgroundColor(Color.parseColor("#111827"));
            headerLayout.setBackgroundColor(Color.parseColor("#090D16"));
            tvClock.setTextColor(Color.parseColor("#FFFFFF"));
            tvDate.setTextColor(Color.parseColor("#94A3B8"));
            btnThemeToggle.setText("☀️");
            btnThemeToggle.setBackgroundColor(Color.parseColor("#1E293B"));
            tvLockBadge.setBackgroundColor(Color.parseColor("#1E293B"));
            tvEmptyTitle.setTextColor(Color.parseColor("#F1F5F9"));
            tvEmptySub.setTextColor(Color.parseColor("#94A3B8"));
        } else {
            rootLayout.setBackgroundColor(Color.parseColor("#F1F5F9"));
            headerLayout.setBackgroundColor(Color.parseColor("#1E293B"));
            tvClock.setTextColor(Color.parseColor("#FFFFFF"));
            tvDate.setTextColor(Color.parseColor("#CBD5E1"));
            btnThemeToggle.setText("🌙");
            btnThemeToggle.setBackgroundColor(Color.parseColor("#334155"));
            tvLockBadge.setBackgroundColor(Color.parseColor("#334155"));
            tvEmptyTitle.setTextColor(Color.parseColor("#0F172A"));
            tvEmptySub.setTextColor(Color.parseColor("#475569"));
        }
    }

    private void setupListeners() {
        btnThemeToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                kioskManager.setDarkTheme(!isDarkTheme);
                recreate();
            }
        });
        gridApps.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < allowedApps.size()) {
                    launchApp(allowedApps.get(position));
                }
            }
        });

        gridApps.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= allowedApps.size()) return false;
                draggedPos = position;
                dragMoved = false;
                draggedApp = allowedApps.get(position);
                ClipData data = ClipData.newPlainText("app_pos", String.valueOf(position));
                View.DragShadowBuilder shadow = new View.DragShadowBuilder(view);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    view.startDragAndDrop(data, shadow, null, 0);
                } else {
                    view.startDrag(data, shadow, null, 0);
                }
                gridAdapter.notifyDataSetChanged();
                return true;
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
            entry.info = ri;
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
        final List<String> savedOrder = kioskManager.getAppOrder();

        allowedApps.clear();
        for (AppEntry app : allApps) {
            if (allowedSet.contains(app.packageName)) {
                allowedApps.add(app);
            }
        }

        Collections.sort(allowedApps, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                int idxA = savedOrder.indexOf(a.packageName);
                int idxB = savedOrder.indexOf(b.packageName);
                if (idxA != -1 && idxB != -1) return Integer.compare(idxA, idxB);
                if (idxA != -1) return -1;
                if (idxB != -1) return 1;
                return a.label.compareToIgnoreCase(b.label);
            }
        });

        gridAdapter.notifyDataSetChanged();
        if (allowedApps.isEmpty()) {
            gridApps.setVisibility(View.GONE);
            layoutEmpty.setVisibility(View.VISIBLE);
        } else {
            gridApps.setVisibility(View.VISIBLE);
            layoutEmpty.setVisibility(View.GONE);
        }
    }

    private void persistCurrentAppOrder() {
        List<String> order = new ArrayList<>();
        for (AppEntry app : allowedApps) {
            order.add(app.packageName);
        }
        kioskManager.saveAppOrder(order);
    }

    private void launchApp(final AppEntry app) {
        if (kioskManager.isInBedtimeWindow()) {
            new AlertDialog.Builder(this)
                    .setTitle("🌙 야간 취침 잠금 시간")
                    .setMessage("취침 시간(" + kioskManager.getBedtimeStart() + " ~ "
                            + kioskManager.getBedtimeEnd() + ")에는 앱을 실행할 수 없습니다.")
                    .setPositiveButton("관리자 PIN으로 실행", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            promptPinForAction(new Runnable() {
                                @Override
                                public void run() {
                                    launchAppBypassBedtime(app);
                                }
                            });
                        }
                    })
                    .setNegativeButton("닫기", null)
                    .show();
            return;
        }
        launchAppBypassBedtime(app);
    }

    private void launchAppBypassBedtime(final AppEntry app) {
        int dailyMin = kioskManager.getAppLimitMinutes(app.packageName);
        int sessionMin = kioskManager.getSessionLimitMinutes(app.packageName);

        if (dailyMin > 0 && kioskManager.isAppTimeExpired(app.packageName)) {
            new AlertDialog.Builder(this)
                    .setTitle(app.label + " 오늘 사용 시간 종료")
                    .setMessage("설정된 일일 총 사용 시간이 모두 끝났습니다.\n필요한 경우 관리자 PIN을 입력해 시간을 연장할 수 있습니다.")
                    .setPositiveButton("시간 연장 (관리자 PIN)", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            promptPinForAction(new Runnable() {
                                @Override
                                public void run() {
                                    showAppTimerConfigDialog(app);
                                }
                            });
                        }
                    })
                    .setNegativeButton("닫기", null)
                    .show();
            return;
        }

        // A background-audio session of another app may still be counting: book its time before replacing it
        TimerReceiver.cancelTimers(this);
        kioskManager.stopTimedSessionAndDeduct();

        // Always start session so today's usage seconds are tracked even for unlimited apps
        kioskManager.startTimedSession(app.packageName);
        currentAppLabel = app.label;
        if (dailyMin > 0 || sessionMin > 0) {
            long effectiveMs = kioskManager.getEffectiveLaunchMs(app.packageName);
            TimerReceiver.scheduleTimers(this, app.packageName, app.label, effectiveMs);
            TimerOverlayService.start(this, app.label, effectiveMs);
        }

        try {
            Intent launchIntent = getPackageManager().getLaunchIntentForPackage(app.packageName);
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launchIntent);
            } else {
                TimerReceiver.cancelTimers(this);
                kioskManager.stopTimedSessionAndDeduct();
                Toast.makeText(this, "앱을 실행할 수 없습니다.", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            TimerReceiver.cancelTimers(this);
            kioskManager.stopTimedSessionAndDeduct();
            Toast.makeText(this, "실행 중 오류가 발생했습니다.", Toast.LENGTH_SHORT).show();
        }
    }

    private String formatRemaining(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long min = totalSec / 60L;
        long sec = totalSec % 60L;
        if (min > 0 && sec > 0) return min + "분 " + sec + "초";
        if (min > 0) return min + "분";
        return sec + "초";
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
            TextView tvTimer = v.findViewById(R.id.tvAppTimer);
            v.setBackgroundResource(isDarkTheme ? R.drawable.bg_app_tile : R.drawable.bg_app_tile_light);
            tvLabel.setTextColor(Color.parseColor(isDarkTheme ? "#F1F5F9" : "#0F172A"));
            ivIcon.setImageDrawable(iconOf(app));
            tvLabel.setText(app.label);

            int dailyMin = kioskManager.getAppLimitMinutes(app.packageName);
            int sessionMin = kioskManager.getSessionLimitMinutes(app.packageName);
            if (dailyMin > 0) {
                tvTimer.setVisibility(View.VISIBLE);
                if (kioskManager.isAppTimeExpired(app.packageName)) {
                    tvTimer.setText("🔒 시간 종료");
                    tvTimer.setTextColor(Color.parseColor(isDarkTheme ? "#F87171" : "#DC2626"));
                    ivIcon.setAlpha(0.45f);
                } else {
                    long remMs = kioskManager.getRemainingMs(app.packageName);
                    String prefix = sessionMin > 0 ? "⏱ " + sessionMin + "분/" : "⏱ ";
                    tvTimer.setText(prefix + formatRemaining(remMs));
                    tvTimer.setTextColor(Color.parseColor(isDarkTheme ? "#60A5FA" : "#2563EB"));
                    ivIcon.setAlpha(1.0f);
                }
            } else if (sessionMin > 0) {
                tvTimer.setVisibility(View.VISIBLE);
                tvTimer.setText("⏱ 1회 " + sessionMin + "분");
                tvTimer.setTextColor(Color.parseColor(isDarkTheme ? "#60A5FA" : "#2563EB"));
                ivIcon.setAlpha(1.0f);
            } else {
                tvTimer.setVisibility(View.GONE);
                ivIcon.setAlpha(1.0f);
            }

            v.setAlpha(position == draggedPos ? 0.35f : 1.0f);
            final int targetPos = position;
            v.setOnDragListener(new View.OnDragListener() {
                @Override
                public boolean onDrag(View view, DragEvent event) {
                    switch (event.getAction()) {
                        case DragEvent.ACTION_DRAG_STARTED:
                            return true;
                        case DragEvent.ACTION_DRAG_ENTERED:
                            if (draggedPos >= 0 && draggedPos < allowedApps.size()
                                    && targetPos >= 0 && targetPos < allowedApps.size()
                                    && draggedPos != targetPos) {
                                dragMoved = true;
                                AppEntry moved = allowedApps.remove(draggedPos);
                                allowedApps.add(targetPos, moved);
                                draggedPos = targetPos;
                                gridAdapter.notifyDataSetChanged();
                            }
                            return true;
                        case DragEvent.ACTION_DROP:
                            if (dragMoved) {
                                persistCurrentAppOrder();
                            }
                            return true;
                        case DragEvent.ACTION_DRAG_ENDED:
                            if (draggedPos != -1) {
                                boolean wasMoved = dragMoved;
                                final AppEntry appForPopup = draggedApp;
                                draggedPos = -1;
                                dragMoved = false;
                                draggedApp = null;
                                gridAdapter.notifyDataSetChanged();
                                if (wasMoved) {
                                    persistCurrentAppOrder();
                                } else if (appForPopup != null) {
                                    promptPinForAction(new Runnable() {
                                        @Override
                                        public void run() {
                                            showAppTimerConfigDialog(appForPopup);
                                        }
                                    });
                                }
                            }
                            return true;
                    }
                    return true;
                }
            });
            return v;
        }
    }

    // ==================== Admin PIN & Menu ====================

    private void showAdminPinDialog() {
        promptPinForAction(new Runnable() {
            @Override
            public void run() {
                showAdminMenuDialog();
            }
        });
    }

    private String pinLockMessage(long remainingMs) {
        long sec = (remainingMs + 999L) / 1000L;
        String wait = sec >= 60L ? ((sec + 59L) / 60L) + "분" : sec + "초";
        return "PIN을 여러 번 틀렸습니다. " + wait + " 후 다시 시도해 주세요.";
    }

    private void promptPinForAction(final Runnable onVerified) {
        long lockedMs = kioskManager.getPinLockRemainingMs();
        if (lockedMs > 0L) {
            Toast.makeText(this, pinLockMessage(lockedMs), Toast.LENGTH_LONG).show();
            return;
        }
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint(kioskManager.isDefaultPin() ? "관리자 PIN 입력 (초기값: 1234)" : "관리자 PIN 입력");
        input.setPadding(dp(20), dp(14), dp(20), dp(14));

        new AlertDialog.Builder(this)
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
                            Toast.makeText(MainActivity.this,
                                    nowLockedMs > 0L ? pinLockMessage(nowLockedMs) : "PIN 번호가 일치하지 않습니다.",
                                    Toast.LENGTH_LONG).show();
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

        if (isOwner) {
            items.add("🏠 원래 런처로 나가기");
            items.add("⌨️ 키보드 설정 (쿼티 / 천지인)");
            items.add("📶 Wi-Fi 설정 열기");
            items.add("📡 NFC 설정 열기 (교통카드)");
            items.add("🖥️ 화면 설정 열기 (자동 꺼짐)");
            items.add("📍 위치 설정 열기 (GPS)");
            items.add("🔑 관리자 PIN 번호 변경");
            items.add("⚠️ Device Owner 해제 (앱 삭제 준비)");
        } else {
            items.add("🏠 원래 런처로 나가기");
            items.add("⌨️ 키보드 설정 (쿼티 / 천지인)");
            items.add("📋 완전 잠금(Device Owner) ADB 명령어 보기");
            items.add("📶 Wi-Fi 설정 열기");
            items.add("📡 NFC 설정 열기 (교통카드)");
            items.add("🖥️ 화면 설정 열기 (자동 꺼짐)");
            items.add("📍 위치 설정 열기 (GPS)");
            items.add("🔑 관리자 PIN 번호 변경");
        }

        new AlertDialog.Builder(this)
                .setTitle(isOwner ? "관리자 메뉴 (Device Owner 활성)" : "관리자 메뉴 (일반 모드)")
                .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String selected = items.get(which);
                        if (selected.startsWith("🔒") || selected.startsWith("🔓")) {
                            if (isOwner) {
                                if (isLocked) {
                                    kioskManager.disableKioskMode(MainActivity.this);
                                    Toast.makeText(MainActivity.this,
                                            "완전 잠금이 꺼졌습니다.", Toast.LENGTH_LONG).show();
                                } else {
                                    kioskManager.enableKioskMode(MainActivity.this);
                                    Toast.makeText(MainActivity.this,
                                            "완전 잠금이 켜졌습니다.", Toast.LENGTH_SHORT).show();
                                }
                                cloudSyncManager.markLocalPolicyChanged();
                                updateBadges();
                            } else {
                                kioskManager.setKioskEnabledPref(!isLocked);
                                cloudSyncManager.markLocalPolicyChanged();
                                updateBadges();
                                showAdbHelpDialog();
                            }
                        } else if (selected.startsWith("📱")) {
                            showAppPickerDialog();
                        } else if (selected.startsWith("⏱️")) {
                            showTimerAppListDialog();
                        } else if (selected.startsWith("☁️")) {
                            showCloudConfigDialog();
                        } else if (selected.startsWith("🚫") || selected.startsWith("🔗")) {
                            boolean next = !linkBlocked;
                            kioskManager.setLinkBlockingEnabled(next);
                            cloudSyncManager.markLocalPolicyChanged();
                            if (isOwner) {
                                kioskManager.applyLinkBlockingPolicy();
                            }
                            updateBadges();
                            Toast.makeText(MainActivity.this,
                                    next ? "외부 하이퍼링크 차단이 켜졌습니다." : "외부 하이퍼링크 차단이 꺼졌습니다.",
                                    Toast.LENGTH_SHORT).show();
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

    /**
     * Opens a system settings screen from the admin menu. Lock task mode would block it, so kiosk is
     * lifted temporarily and re-applied automatically when the launcher is shown again (see onResume).
     */
    private void openSystemSettings(String action, boolean isOwner) {
        if (isOwner) {
            kioskManager.disableKioskModeTemporarily(this);
            updateBadges();
        }
        try {
            startActivity(new Intent(action));
        } catch (Exception e) {
            // e.g. no NFC hardware: nothing was opened, so do not leave the device unlocked
            if (isOwner && kioskManager.isRelockPending()) {
                kioskManager.enableKioskMode(this);
                updateBadges();
            }
            Toast.makeText(this, "이 기기에서 열 수 없는 설정 화면입니다.", Toast.LENGTH_SHORT).show();
        }
    }

    private void exitToSystemLauncher(boolean isOwner) {
        if (isOwner) {
            kioskManager.disableKioskMode(MainActivity.this);
            cloudSyncManager.markLocalPolicyChanged();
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

    private void syncWithCloud(final boolean showToast, final boolean includeLocation) {
        if (!cloudSyncManager.isConfigured()) return;
        List<AppEntry> all = queryAllLaunchableApps();
        List<CloudSyncManager.AppSyncItem> items = new ArrayList<>();
        for (AppEntry app : all) {
            CloudSyncManager.AppSyncItem item = new CloudSyncManager.AppSyncItem();
            item.packageName = app.packageName;
            item.label = app.label;
            items.add(item);
        }

        cloudSyncManager.syncNow(items, currentAppLabel, includeLocation, kioskManager, new CloudSyncManager.SyncListener() {
            @Override
            public void onSyncSuccess(final boolean kioskLocked, final boolean linkBlocked,
                                      final String commandNote, final String forceHomePkg,
                                      final boolean requestLocate, final String remoteMessage) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (kioskManager.isDeviceOwner() && kioskManager.isRelockPending()) {
                            // Admin is inside a settings screen: onResume relocks. Only honour a remote unlock.
                            if (!kioskLocked) {
                                kioskManager.setRelockPending(false);
                            }
                        } else if (kioskManager.isDeviceOwner()) {
                            if (kioskLocked && !kioskManager.isKioskEnabledPref()) {
                                kioskManager.enableKioskMode(MainActivity.this);
                            } else if (!kioskLocked && kioskManager.isKioskEnabledPref()) {
                                kioskManager.disableKioskMode(MainActivity.this);
                            } else {
                                kioskManager.updateLockTaskWhitelist();
                                kioskManager.applyLinkBlockingPolicy();
                            }
                        } else {
                            kioskManager.setKioskEnabledPref(kioskLocked);
                        }
                        if (forceHomePkg != null) {
                            TimerReceiver.cancelTimers(MainActivity.this);
                            kioskManager.stopTimedSessionAndDeduct();
                            currentAppLabel = "학습 런처 홈";
                            Intent home = new Intent(MainActivity.this, MainActivity.class);
                            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                            startActivity(home);
                        }
                        if (requestLocate) {
                            cloudSyncManager.requestFreshLocation(new Runnable() {
                                @Override
                                public void run() {
                                    syncWithCloud(false, true);
                                }
                            });
                        }
                        updateBadges();
                        loadAllowedApps();
                        if (remoteMessage != null && !remoteMessage.isEmpty()) {
                            postRemoteNotification(remoteMessage);
                            boolean overlayShown = showRemoteMessageOverlay(remoteMessage);
                            if (!overlayShown) {
                                if (isActivityVisible && !isFinishing()) {
                                    showRemoteMessageDialog(remoteMessage);
                                } else {
                                    pendingRemoteMessage = remoteMessage;
                                    Toast.makeText(MainActivity.this, "💬 " + remoteMessage, Toast.LENGTH_LONG).show();
                                }
                            }
                        } else if (commandNote != null && !commandNote.isEmpty()) {
                            Toast.makeText(MainActivity.this, commandNote, Toast.LENGTH_LONG).show();
                        } else if (showToast) {
                            Toast.makeText(MainActivity.this, "원격 동기화 완료!", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }

            @Override
            public void onSyncError(final String message) {
                if (showToast) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        });
    }

    private View remoteMessageOverlayView = null;

    private void dismissRemoteMessageOverlay() {
        if (remoteMessageOverlayView != null) {
            try {
                android.view.WindowManager wm = (android.view.WindowManager) getApplicationContext().getSystemService(WINDOW_SERVICE);
                if (wm != null) {
                    wm.removeView(remoteMessageOverlayView);
                }
            } catch (Exception ignored) {
            }
            remoteMessageOverlayView = null;
        }
    }

    private boolean showRemoteMessageOverlay(String message) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            return false;
        }
        try {
            dismissRemoteMessageOverlay();
            android.view.WindowManager wm = (android.view.WindowManager) getApplicationContext().getSystemService(WINDOW_SERVICE);
            if (wm == null) return false;

            LinearLayout card = new LinearLayout(getApplicationContext());
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(18), dp(14), dp(18), dp(14));

            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(Color.parseColor("#F50F172A"));
            bg.setCornerRadius(dp(14));
            bg.setStroke(dp(2), Color.parseColor("#3B82F6"));
            card.setBackground(bg);

            TextView tvTitle = new TextView(getApplicationContext());
            tvTitle.setText("💬 관리자 메시지");
            tvTitle.setTextColor(Color.parseColor("#60A5FA"));
            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvTitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            card.addView(tvTitle);

            TextView tvBody = new TextView(getApplicationContext());
            tvBody.setText(message);
            tvBody.setTextColor(Color.parseColor("#F8FAFC"));
            tvBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tvBody.setPadding(0, dp(6), 0, dp(10));
            card.addView(tvBody);

            TextView btnClose = new TextView(getApplicationContext());
            btnClose.setText("확인 (터치하여 닫기)");
            btnClose.setTextColor(Color.parseColor("#FFFFFF"));
            btnClose.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            btnClose.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            btnClose.setGravity(Gravity.CENTER);
            btnClose.setPadding(dp(12), dp(8), dp(12), dp(8));
            android.graphics.drawable.GradientDrawable btnBg = new android.graphics.drawable.GradientDrawable();
            btnBg.setColor(Color.parseColor("#2563EB"));
            btnBg.setCornerRadius(dp(8));
            btnClose.setBackground(btnBg);
            card.addView(btnClose);

            View.OnClickListener closeClick = new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dismissRemoteMessageOverlay();
                }
            };
            card.setOnClickListener(closeClick);
            btnClose.setOnClickListener(closeClick);

            int layoutFlag = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : android.view.WindowManager.LayoutParams.TYPE_PHONE;

            int widthPx = (int) (getResources().getDisplayMetrics().widthPixels * 0.88f);
            android.view.WindowManager.LayoutParams params = new android.view.WindowManager.LayoutParams(
                    widthPx,
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT,
                    layoutFlag,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    android.graphics.PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            params.y = dp(48);

            wm.addView(card, params);
            remoteMessageOverlayView = card;
            return true;
        } catch (Exception e) {
            remoteMessageOverlayView = null;
            return false;
        }
    }

    private void showRemoteMessageDialog(String message) {
        try {
            new AlertDialog.Builder(this)
                    .setTitle("💬 관리자 메시지")
                    .setMessage(message)
                    .setCancelable(false)
                    .setPositiveButton("확인", null)
                    .show();
        } catch (Exception ignored) {
            Toast.makeText(this, "💬 " + message, Toast.LENGTH_LONG).show();
        }
    }

    private void postRemoteNotification(String message) {
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            String chId = "kiosk_remote_msg";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                android.app.NotificationChannel ch = new android.app.NotificationChannel(
                        chId, "관리자 원격 메시지", android.app.NotificationManager.IMPORTANCE_HIGH);
                ch.enableVibration(true);
                nm.createNotificationChannel(ch);
            }
            android.app.Notification.Builder nb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new android.app.Notification.Builder(this, chId)
                    : new android.app.Notification.Builder(this);
            nb.setSmallIcon(android.R.drawable.ic_dialog_email)
                    .setContentTitle("💬 관리자 메시지")
                    .setContentText(message)
                    .setStyle(new android.app.Notification.BigTextStyle().bigText(message))
                    .setAutoCancel(true)
                    .setPriority(android.app.Notification.PRIORITY_HIGH);
            nm.notify((int) (System.currentTimeMillis() & 0x7FFFFFFF), nb.build());
        } catch (Exception ignored) {
        }
    }

    private void showCloudConfigDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(14), dp(20), dp(8));

        final EditText etDeviceId = new EditText(this);
        etDeviceId.setHint("기기 ID (예: A1B2)");
        etDeviceId.setText(cloudSyncManager.getDeviceId());
        etDeviceId.setSingleLine(true);
        layout.addView(etDeviceId);

        final EditText etCode = new EditText(this);
        etCode.setHint("페어링 코드 (6자리 영문/숫자)");
        etCode.setText(cloudSyncManager.getPairingCode());
        etCode.setSingleLine(true);
        layout.addView(etCode);

        final EditText etUrl = new EditText(this);
        etUrl.setHint("관리자 서버 주소");
        etUrl.setText(cloudSyncManager.getServerUrl());
        etUrl.setSingleLine(true);
        layout.addView(etUrl);

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("☁️ 원격 관리 연결")
                .setView(layout)
                .setPositiveButton("저장 및 동기화", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        cloudSyncManager.saveCredentials(
                                etUrl.getText().toString(),
                                etDeviceId.getText().toString(),
                                etCode.getText().toString());
                        syncWithCloud(true, false);
                        initialLocationSent = true;
                        cloudSyncManager.requestFreshLocation(new Runnable() {
                            @Override
                            public void run() {
                                syncWithCloud(false, true);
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
                    Toast.makeText(MainActivity.this, "원격 관리 연결이 해제되었습니다.", Toast.LENGTH_SHORT).show();
                }
            });
        }

        builder.show();
    }

    private void showTimerAppListDialog() {
        if (allowedApps.isEmpty()) {
            Toast.makeText(this, "먼저 '허용할 앱 선택'에서 앱을 추가해 주세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] rows = new String[allowedApps.size()];
        for (int i = 0; i < allowedApps.size(); i++) {
            AppEntry app = allowedApps.get(i);
            int dailyMin = kioskManager.getAppLimitMinutes(app.packageName);
            int sessionMin = kioskManager.getSessionLimitMinutes(app.packageName);
            String sessionStr = sessionMin > 0 ? "1회 " + sessionMin + "분" : "1회 무제한";
            String dailyStr = dailyMin > 0
                    ? "총 " + dailyMin + "분 (남음 " + formatRemaining(kioskManager.getRemainingMs(app.packageName)) + ")"
                    : "총 무제한";
            rows[i] = app.label + "\n" + sessionStr + " · " + dailyStr;
        }
        new AlertDialog.Builder(this)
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

    private void showAppTimerConfigDialog(final AppEntry app) {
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
                ? " (남음: " + formatRemaining(kioskManager.getRemainingMs(app.packageName)) + ")"
                : "");

        new AlertDialog.Builder(this)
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
                        loadAllowedApps();
                        Toast.makeText(MainActivity.this, app.label + " 시간 설정이 반영되었습니다.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    private void showMinutesPickerDialog(final AppEntry app, final boolean isSessionLimit) {
        final int[] presets = isSessionLimit
                ? new int[]{0, 1, 2, 3, 5, 10, 15, 20, 30}
                : new int[]{0, 5, 10, 15, 20, 30, 45, 60, 90, 120};
        final String[] labels = new String[presets.length + 1];
        for (int i = 0; i < presets.length; i++) {
            labels[i] = presets[i] == 0 ? "♾️ 무제한" : presets[i] + "분";
        }
        labels[presets.length] = "⌨️ 직접 입력 (분)";

        new AlertDialog.Builder(this)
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
                        loadAllowedApps();
                        Toast.makeText(MainActivity.this,
                                app.label + (isSessionLimit ? " 1회 연속 " : " 일일 총 ")
                                        + (min == 0 ? "무제한" : min + "분") + " 설정됨",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    private void showCustomMinutesInput(final AppEntry app, final boolean isSessionLimit) {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint("분 단위 숫자 입력 (예: 7)");
        input.setPadding(dp(20), dp(14), dp(20), dp(14));

        new AlertDialog.Builder(this)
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
                            loadAllowedApps();
                            Toast.makeText(MainActivity.this,
                                    app.label + " " + (min <= 0 ? "무제한" : min + "분") + " 설정됨",
                                    Toast.LENGTH_SHORT).show();
                        } catch (NumberFormatException e) {
                            Toast.makeText(MainActivity.this, "올바른 숫자를 입력해 주세요.", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("취소", null)
                .show();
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
        etFilter.setTextColor(Color.parseColor(isDarkTheme ? "#F1F5F9" : "#0F172A"));
        etFilter.setHintTextColor(Color.parseColor(isDarkTheme ? "#64748B" : "#94A3B8"));
        etFilter.setSingleLine(true);
        etFilter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        etFilter.setPadding(dp(12), dp(10), dp(12), dp(10));
        etFilter.setBackgroundResource(isDarkTheme ? R.drawable.bg_app_tile : R.drawable.bg_app_tile_light);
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
                        cloudSyncManager.markLocalPolicyChanged();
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
                    tvName.setTextColor(Color.parseColor(isDarkTheme ? "#F1F5F9" : "#0F172A"));
                    tvName.setMaxLines(1);
                    tvName.setTag("name");
                    textCol.addView(tvName);

                    tvPkg = new TextView(MainActivity.this);
                    tvPkg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                    tvPkg.setTextColor(Color.parseColor(isDarkTheme ? "#94A3B8" : "#64748B"));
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
                ivIcon.setImageDrawable(iconOf(app));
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
        openSystemSettings(Settings.ACTION_INPUT_METHOD_SETTINGS, isOwner);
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
                        cloudSyncManager.markLocalPolicyChanged();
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
