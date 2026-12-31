package com.study.kiosklauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Handles remote admin commands (force-home, remote message overlay/dialog/notification).
 * Extracted from MainActivity to uphold single responsibility (FR-07).
 */
public class RemoteCommandExecutor {

    private static final String TAG = "RemoteCommandExecutor";

    private final Activity activity;
    private View remoteMessageOverlayView = null;
    private String pendingRemoteMessage = null;

    public RemoteCommandExecutor(Activity activity) {
        this.activity = activity;
    }

    public void deliverPendingIfAny() {
        if (pendingRemoteMessage != null) {
            String msg = pendingRemoteMessage;
            pendingRemoteMessage = null;
            showRemoteMessageDialog(msg);
        }
    }

    public void handleForceHome(KioskManager kioskManager) {
        TimerReceiver.cancelTimers(activity);
        kioskManager.stopTimedSessionAndDeduct();
        Intent home = new Intent(activity, MainActivity.class);
        home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        activity.startActivity(home);
    }

    public void deliverRemoteMessage(String message, boolean isActivityVisible) {
        if (message == null || message.isEmpty()) return;
        postRemoteNotification(message);
        boolean overlayShown = showRemoteMessageOverlay(message);
        if (!overlayShown) {
            if (isActivityVisible && !activity.isFinishing()) {
                showRemoteMessageDialog(message);
            } else {
                pendingRemoteMessage = message;
                Toast.makeText(activity, "💬 " + message, Toast.LENGTH_LONG).show();
            }
        }
    }

    public void dismissOverlay() {
        if (remoteMessageOverlayView != null) {
            try {
                WindowManager wm = (WindowManager) activity.getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
                if (wm != null) {
                    wm.removeView(remoteMessageOverlayView);
                }
            } catch (Exception e) {
                KioskLogger.w(TAG, "dismissOverlay", "Failed to remove remote message overlay", e);
            }
            remoteMessageOverlayView = null;
        }
    }

    private boolean showRemoteMessageOverlay(String message) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(activity)) {
            return false;
        }
        try {
            dismissOverlay();
            Context appCtx = activity.getApplicationContext();
            WindowManager wm = (WindowManager) appCtx.getSystemService(Context.WINDOW_SERVICE);
            if (wm == null) return false;

            LinearLayout card = new LinearLayout(appCtx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(18), dp(14), dp(18), dp(14));

            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#F50F172A"));
            bg.setCornerRadius(dp(14));
            bg.setStroke(dp(2), Color.parseColor("#3B82F6"));
            card.setBackground(bg);

            TextView tvTitle = new TextView(appCtx);
            tvTitle.setText("💬 관리자 메시지");
            tvTitle.setTextColor(Color.parseColor("#60A5FA"));
            tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(tvTitle);

            TextView tvBody = new TextView(appCtx);
            tvBody.setText(message);
            tvBody.setTextColor(Color.parseColor("#F8FAFC"));
            tvBody.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tvBody.setPadding(0, dp(6), 0, dp(10));
            card.addView(tvBody);

            TextView btnClose = new TextView(appCtx);
            btnClose.setText("확인 (터치하여 닫기)");
            btnClose.setTextColor(Color.parseColor("#FFFFFF"));
            btnClose.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            btnClose.setTypeface(Typeface.DEFAULT_BOLD);
            btnClose.setGravity(Gravity.CENTER);
            btnClose.setPadding(dp(12), dp(8), dp(12), dp(8));
            GradientDrawable btnBg = new GradientDrawable();
            btnBg.setColor(Color.parseColor("#2563EB"));
            btnBg.setCornerRadius(dp(8));
            btnClose.setBackground(btnBg);
            card.addView(btnClose);

            View.OnClickListener closeClick = new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dismissOverlay();
                }
            };
            card.setOnClickListener(closeClick);
            btnClose.setOnClickListener(closeClick);

            int layoutFlag = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;

            int widthPx = (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.88f);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    widthPx,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    layoutFlag,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            params.y = dp(48);

            wm.addView(card, params);
            remoteMessageOverlayView = card;
            return true;
        } catch (Exception e) {
            KioskLogger.w(TAG, "showRemoteMessageOverlay", "Failed to show remote message overlay", e);
            remoteMessageOverlayView = null;
            return false;
        }
    }

    private void showRemoteMessageDialog(String message) {
        try {
            new AlertDialog.Builder(activity)
                    .setTitle("💬 관리자 메시지")
                    .setMessage(message)
                    .setCancelable(false)
                    .setPositiveButton("확인", null)
                    .show();
        } catch (Exception e) {
            KioskLogger.w(TAG, "showRemoteMessageDialog", "Fallback to toast for remote message", e);
            Toast.makeText(activity, "💬 " + message, Toast.LENGTH_LONG).show();
        }
    }

    private void postRemoteNotification(String message) {
        try {
            NotificationManager nm = (NotificationManager) activity.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            String chId = "kiosk_remote_msg";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        chId, "관리자 원격 메시지", NotificationManager.IMPORTANCE_HIGH);
                ch.enableVibration(true);
                nm.createNotificationChannel(ch);
            }
            Notification.Builder nb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(activity, chId)
                    : new Notification.Builder(activity);
            nb.setSmallIcon(android.R.drawable.ic_dialog_email)
                    .setContentTitle("💬 관리자 메시지")
                    .setContentText(message)
                    .setStyle(new Notification.BigTextStyle().bigText(message))
                    .setAutoCancel(true)
                    .setPriority(Notification.PRIORITY_HIGH);
            nm.notify((int) (System.currentTimeMillis() & 0x7FFFFFFF), nb.build());
        } catch (Exception e) {
            KioskLogger.w(TAG, "postRemoteNotification", "Failed to post remote notification", e);
        }
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, activity.getResources().getDisplayMetrics());
    }
}
