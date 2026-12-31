package com.study.kiosklauncher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;

public class TimerOverlayService extends Service {

    public static final String EXTRA_LABEL = "extra_label";
    public static final String EXTRA_END_TIME_MS = "extra_end_time_ms";

    private static final String CHANNEL_ID = "study_timer_overlay";
    private static final int NOTIF_ID = 101;

    private WindowManager windowManager;
    private TextView tvOverlay;
    private GradientDrawable bgDrawable;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private String appLabel = "";
    private long endTimeMs = 0L;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            updateOverlayText();
            if (System.currentTimeMillis() < endTimeMs) {
                handler.postDelayed(this, 1000);
            }
        }
    };

    public static void start(Context context, String label, long durationMs) {
        if (durationMs <= 0L || durationMs == Long.MAX_VALUE) return;
        Intent intent = new Intent(context, TimerOverlayService.class);
        intent.putExtra(EXTRA_LABEL, label);
        intent.putExtra(EXTRA_END_TIME_MS, System.currentTimeMillis() + durationMs);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception e) {
            KioskLogger.w("TimerOverlayService", "start", "Failed to start overlay service", e);
        }
    }

    public static void stop(Context context) {
        try {
            context.stopService(new Intent(context, TimerOverlayService.class));
        } catch (Exception e) {
            KioskLogger.w("TimerOverlayService", "stop", "Failed to stop overlay service", e);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForegroundNotification();

        if (intent != null) {
            String lbl = intent.getStringExtra(EXTRA_LABEL);
            appLabel = (lbl != null && !lbl.isEmpty()) ? lbl : "앱";
            endTimeMs = intent.getLongExtra(EXTRA_END_TIME_MS, 0L);
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
            showOverlayView();
            handler.removeCallbacks(tickRunnable);
            handler.post(tickRunnable);
        }

        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(tickRunnable);
        removeOverlayView();
    }

    private void startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID, "앱 사용 시간 타이머", NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
            Notification notif = new Notification.Builder(this, CHANNEL_ID)
                    .setContentTitle("사용 시간 측정 중")
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                    .build();
            startForeground(NOTIF_ID, notif);
        } else {
            Notification notif = new Notification.Builder(this)
                    .setContentTitle("사용 시간 측정 중")
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                    .build();
            startForeground(NOTIF_ID, notif);
        }
    }

    private void showOverlayView() {
        if (tvOverlay != null) return;
        try {
            windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (windowManager == null) return;

            tvOverlay = new TextView(this);
            tvOverlay.setTextColor(Color.parseColor("#F1F5F9"));
            tvOverlay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvOverlay.setTypeface(Typeface.DEFAULT_BOLD);
            tvOverlay.setPadding(dp(14), dp(6), dp(14), dp(6));

            bgDrawable = new GradientDrawable();
            bgDrawable.setColor(Color.parseColor("#D90F172A"));
            bgDrawable.setCornerRadius(dp(20));
            bgDrawable.setStroke(dp(1), Color.parseColor("#475569"));
            tvOverlay.setBackground(bgDrawable);

            int layoutFlag = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;

            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    layoutFlag,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            params.y = dp(8);

            windowManager.addView(tvOverlay, params);
        } catch (Exception e) {
            KioskLogger.w("TimerOverlayService", "showOverlayView", "Failed to add timer overlay", e);
            tvOverlay = null;
        }
    }

    private void updateOverlayText() {
        if (tvOverlay == null) return;
        long remMs = Math.max(0L, endTimeMs - System.currentTimeMillis());
        long totalSec = remMs / 1000L;
        long min = totalSec / 60L;
        long sec = totalSec % 60L;
        String timeStr = String.format(java.util.Locale.US, "%02d:%02d", min, sec);

        tvOverlay.setText("⏱ " + appLabel + " · " + timeStr);
        if (bgDrawable != null) {
            if (totalSec <= 30) {
                bgDrawable.setColor(Color.parseColor("#E6991B1B"));
                bgDrawable.setStroke(dp(1), Color.parseColor("#F87171"));
            } else {
                bgDrawable.setColor(Color.parseColor("#D90F172A"));
                bgDrawable.setStroke(dp(1), Color.parseColor("#475569"));
            }
        }
    }

    private void removeOverlayView() {
        if (windowManager != null && tvOverlay != null) {
            try {
                windowManager.removeView(tvOverlay);
            } catch (Exception e) {
                KioskLogger.w("TimerOverlayService", "removeOverlayView", "Failed to remove timer overlay", e);
            }
            tvOverlay = null;
        }
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }
}
