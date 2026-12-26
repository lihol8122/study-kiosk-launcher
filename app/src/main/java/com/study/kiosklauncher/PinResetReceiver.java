package com.study.kiosklauncher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

public class PinResetReceiver extends BroadcastReceiver {

    public static final String ACTION_RESET_PIN = "com.study.kiosklauncher.ACTION_RESET_PIN";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_RESET_PIN.equals(intent.getAction())) {
            return;
        }
        KioskManager km = new KioskManager(context);
        String customPin = intent.getStringExtra("pin");
        if (customPin != null && customPin.trim().length() >= 4) {
            km.setPin(customPin.trim());
            Toast.makeText(context, "관리자 PIN이 새 번호로 변경되었습니다.", Toast.LENGTH_LONG).show();
        } else {
            km.resetPinToDefault();
            Toast.makeText(context, "관리자 PIN이 초기값(1234)으로 리셋되었습니다.", Toast.LENGTH_LONG).show();
        }
    }
}
