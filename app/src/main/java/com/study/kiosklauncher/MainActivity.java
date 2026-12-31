package com.study.kiosklauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.DragEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Study Kiosk Launcher home screen orchestrator.
 * Admin menus and remote command overlays are delegated to AdminMenuController & RemoteCommandExecutor (FR-07).
 */
public class MainActivity extends Activity implements AdminMenuController.Host {

    private static final String TAG = "MainActivity";

    static class AppEntry {
        String packageName;
        String label;
        ResolveInfo info;
    }

    private final Map<String, Drawable> iconCache = new HashMap<>();

    @Override
    public Drawable iconOf(AppEntry app) {
        Drawable cached = iconCache.get(app.packageName);
        if (cached == null && app.info != null) {
            try {
                cached = app.info.loadIcon(getPackageManager());
                iconCache.put(app.packageName, cached);
            } catch (Exception e) {
                KioskLogger.w(TAG, "iconOf", "Failed to load icon for " + app.packageName, e);
            }
        }
        return cached;
    }

    private KioskManager kioskManager;
    private CloudSyncManager cloudSyncManager;
    private AdminMenuController adminMenuController;
    private RemoteCommandExecutor remoteCommandExecutor;

    private final Handler clockHandler = new Handler(Looper.getMainLooper());
    private final Runnable clockRunnable = new Runnable() {
        @Override
        public void run() {
            updateClock();
            long delay = TimePolicyCalculator.BASE_SYNC_INTERVAL_MS;
            if (cloudSyncManager != null && cloudSyncManager.isConfigured()) {
                syncWithCloud(false, false);
                delay = cloudSyncManager.getNextSyncDelayMs();
            }
            clockHandler.postDelayed(this, delay);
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

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        kioskManager = new KioskManager(this);
        isDarkTheme = kioskManager.isDarkTheme();
        setTheme(isDarkTheme ? R.style.AppTheme : R.style.AppThemeLight);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        cloudSyncManager = new CloudSyncManager(this);
        adminMenuController = new AdminMenuController(this, kioskManager, cloudSyncManager, this);
        remoteCommandExecutor = new RemoteCommandExecutor(this);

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
                Intent sticky = registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                batteryReceiverRegistered = true;
                updateBatteryFromIntent(sticky);
            } catch (Exception e) {
                KioskLogger.w(TAG, "onResume", "Failed registering battery receiver", e);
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

        if (kioskManager.isDeviceOwner() && kioskManager.isKioskIntended()) {
            kioskManager.enableKioskMode(this);
        }
        updateBadges();
        loadAllowedApps();
        updateClock();
        remoteCommandExecutor.deliverPendingIfAny();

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
        clockHandler.postDelayed(clockRunnable, cloudSyncManager.getNextSyncDelayMs());
    }

    private boolean isMusicPlaying() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            return am != null && am.isMusicActive();
        } catch (Exception e) {
            KioskLogger.w(TAG, "isMusicPlaying", "Failed checking AudioManager", e);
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
            } catch (Exception e) {
                KioskLogger.w(TAG, "onPause", "Failed unregistering battery receiver", e);
            }
            batteryReceiverRegistered = false;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        clockHandler.removeCallbacks(clockRunnable);
        if (remoteCommandExecutor != null) {
            remoteCommandExecutor.dismissOverlay();
        }
    }

    @Override
    public void onBackPressed() {
        // Launcher home should never exit on Back button
    }

    @Override
    public List<AppEntry> getAllowedApps() {
        return allowedApps;
    }

    @Override
    public boolean isDarkTheme() {
        return isDarkTheme;
    }

    @Override
    public void triggerCloudSync(boolean showToast, boolean includeLocation) {
        syncWithCloud(showToast, includeLocation);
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
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level < 0 || scale <= 0) return;
        int pct = Math.round((level * 100f) / scale);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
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
                        adminMenuController.showAdminPinDialog();
                    }
                }
            }
        });

        tvLockBadge.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                adminMenuController.showAdminPinDialog();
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

    @Override
    public void updateBadges() {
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

    @Override
    public List<AppEntry> queryAllLaunchableApps() {
        PackageManager pm = getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);

        List<ResolveInfo> resolveInfos = pm.queryIntentActivities(mainIntent, 0);
        Map<String, AppEntry> dedup = new HashMap<>();
        String myPkg = getPackageName();

        for (ResolveInfo ri : resolveInfos) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg == null || pkg.equals(myPkg) || dedup.containsKey(pkg)) continue;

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

    @Override
    public void loadAllowedApps() {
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
                            adminMenuController.promptPinForAction(new Runnable() {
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
                            adminMenuController.promptPinForAction(new Runnable() {
                                @Override
                                public void run() {
                                    adminMenuController.showAppTimerConfigDialog(app);
                                }
                            });
                        }
                    })
                    .setNegativeButton("닫기", null)
                    .show();
            return;
        }

        TimerReceiver.cancelTimers(this);
        kioskManager.stopTimedSessionAndDeduct();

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
            KioskLogger.w(TAG, "launchAppBypassBedtime", "Failed launching " + app.packageName, e);
            TimerReceiver.cancelTimers(this);
            kioskManager.stopTimedSessionAndDeduct();
            Toast.makeText(this, "실행 중 오류가 발생했습니다.", Toast.LENGTH_SHORT).show();
        }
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
                            currentAppLabel = "학습 런처 홈";
                            remoteCommandExecutor.handleForceHome(kioskManager);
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
                            remoteCommandExecutor.deliverRemoteMessage(remoteMessage, isActivityVisible);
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

    @Override
    public String formatRemaining(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long min = totalSec / 60L;
        long sec = totalSec % 60L;
        if (min > 0 && sec > 0) return min + "분 " + sec + "초";
        if (min > 0) return min + "분";
        return sec + "초";
    }

    private class AppGridAdapter extends BaseAdapter {
        @Override public int getCount() { return allowedApps.size(); }
        @Override public Object getItem(int position) { return allowedApps.get(position); }
        @Override public long getItemId(int position) { return position; }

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
                            if (dragMoved) persistCurrentAppOrder();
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
                                    adminMenuController.promptPinForAction(new Runnable() {
                                        @Override
                                        public void run() {
                                            adminMenuController.showAppTimerConfigDialog(appForPopup);
                                        }
                                    });
                                }
                            }
                            return true;
                        default:
                            return true;
                    }
                }
            });
            return v;
        }
    }
}
