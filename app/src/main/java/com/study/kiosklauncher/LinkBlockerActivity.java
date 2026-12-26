package com.study.kiosklauncher;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Toast;

public class LinkBlockerActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Toast.makeText(this, "외부 하이퍼링크가 차단되었습니다.", Toast.LENGTH_SHORT).show();
        finish();
    }
}
