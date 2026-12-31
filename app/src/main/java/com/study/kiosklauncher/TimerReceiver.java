package com.study.kiosklauncher;

import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Build;
import android.view.KeyEvent;
import android.widget.Toast;

public class TimerReceiver extends BroadcastReceiver {

    public static final String ACTION_TIMER_WARNING = "com.study.kiosklauncher.ACTION_TIMER_WARNING";
    public static final String ACTION_TIMER_EXPIRED = "com.study.kiosklauncher.ACTION_TIMER_EXPIRED";
    public static final String EXTRA_PKG = "extra_pkg";
    public static final String EXTRA_LABEL = "extra_label";

    private static final int REQ_WARNING = 2001;
    private static final int REQ_EXPIRED = 2002;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        String pkg = intent.getStringExtra(EXTRA_PKG);
        String label = intent.getStringExtra(EXTRA_LABEL);
        if (label == null || label.isEmpty()) {
            label = "앱";
        }

        if (ACTION_TIMER_WARNING.equals(action)) {
            Toast.makeText(context, label + " — 30초 후 자동 종료됩니다.", Toast.LENGTH_LONG).show();
        } else if (ACTION_TIMER_EXPIRED.equals(action)) {
            TimerOverlayService.stop(context);
            KioskManager km = new KioskManager(context);
            km.stopTimedSessionAndDeduct();
            km.updateLockTaskWhitelist();

            String msg = (pkg != null && km.isAppTimeExpired(pkg))
                    ? label + " 오늘 총 사용 시간이 종료되었습니다."
                    : label + " 1회 연속 사용 시간이 종료되었습니다.";
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show();

            // Stop background audio playback if this app had background audio counting enabled
            if (pkg != null && km.isBgAudioCountEnabled(pkg)) {
                stopAudioPlayback(context);
                km.forceStopAppIfOwner(pkg);
            }

            // Return immediately to Study Kiosk Launcher
            Intent home = new Intent(context, MainActivity.class);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            home.putExtra("expired_label", label);
            context.startActivity(home);

            if (pkg != null) {
                try {
                    ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
                    if (am != null) {
                        am.killBackgroundProcesses(pkg);
                    }
                } catch (Exception e) {
                    KioskLogger.w("TimerReceiver", "onReceive", "Failed to kill background process " + pkg, e);
                }
            }
        }
    }

    private void stopAudioPlayback(Context context) {
        try {
            AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            long now = android.os.SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_STOP, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_STOP, 0));
            am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        } catch (Exception e) {
            KioskLogger.w("TimerReceiver", "stopAudioPlayback", "Failed to stop audio playback", e);
        }
    }

    public static void scheduleTimers(Context context, String pkg, String label, long remainingMs) {
        cancelTimers(context);
        if (remainingMs <= 0L || remainingMs == Long.MAX_VALUE) return;

        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        long now = System.currentTimeMillis();

        // Schedule 30-second warning if remaining time > 30s
        if (remainingMs > 30_000L) {
            long warnAt = now + (remainingMs - 30_000L);
            Intent warnIntent = new Intent(context, TimerReceiver.class);
            warnIntent.setAction(ACTION_TIMER_WARNING);
            warnIntent.putExtra(EXTRA_PKG, pkg);
            warnIntent.putExtra(EXTRA_LABEL, label);
            PendingIntent warnPi = PendingIntent.getBroadcast(
                    context, REQ_WARNING, warnIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            setExactCompat(am, warnAt, warnPi);
        } else {
            long sec = Math.max(1L, remainingMs / 1000L);
            Toast.makeText(context, label + " — " + sec + "초 후 자동 종료됩니다.", Toast.LENGTH_LONG).show();
        }

        // Schedule expiration alarm
        long expireAt = now + remainingMs;
        Intent expIntent = new Intent(context, TimerReceiver.class);
        expIntent.setAction(ACTION_TIMER_EXPIRED);
        expIntent.putExtra(EXTRA_PKG, pkg);
        expIntent.putExtra(EXTRA_LABEL, label);
        PendingIntent expPi = PendingIntent.getBroadcast(
                context, REQ_EXPIRED, expIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        setExactCompat(am, expireAt, expPi);
    }

    public static void cancelTimers(Context context) {
        TimerOverlayService.stop(context);
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        Intent warnIntent = new Intent(context, TimerReceiver.class);
        warnIntent.setAction(ACTION_TIMER_WARNING);
        PendingIntent warnPi = PendingIntent.getBroadcast(
                context, REQ_WARNING, warnIntent,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (warnPi != null) {
            am.cancel(warnPi);
            warnPi.cancel();
        }

        Intent expIntent = new Intent(context, TimerReceiver.class);
        expIntent.setAction(ACTION_TIMER_EXPIRED);
        PendingIntent expPi = PendingIntent.getBroadcast(
                context, REQ_EXPIRED, expIntent,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (expPi != null) {
            am.cancel(expPi);
            expPi.cancel();
        }
    }

    private static void setExactCompat(AlarmManager am, long triggerAtMs, PendingIntent pi) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, triggerAtMs, pi);
            }
        } catch (SecurityException e) {
            am.set(AlarmManager.RTC_WAKEUP, triggerAtMs, pi);
        }
    }
}
