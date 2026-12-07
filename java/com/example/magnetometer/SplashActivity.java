package com.example.magnetometer;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.animation.Animation;
import android.view.animation.AnimationUtils;
import android.widget.ImageView;
import android.widget.TextView;

public class SplashActivity extends BaseActivity {

    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);

        ImageView imgLogo   = findViewById(R.id.imgLogo);
        TextView  txtAppName = findViewById(R.id.txtAppName);

        txtAppName.setVisibility(View.INVISIBLE);

        // Logo fade-in
        Animation logoFade = AnimationUtils.loadAnimation(
                this, android.R.anim.fade_in);
        logoFade.setDuration(1500);
        imgLogo.startAnimation(logoFade);

        // 2. saniye: yazı animasyonu
        handler.postDelayed(() -> {
            if (isFinishing()) return;
            txtAppName.setVisibility(View.VISIBLE);
            Animation yaziAnim = AnimationUtils.loadAnimation(
                    this, R.anim.yazi_efekti);
            txtAppName.startAnimation(yaziAnim);
        }, 2000);

        // 5. saniye: ana menüye geç
        handler.postDelayed(() -> {
            if (isFinishing()) return;
            startActivity(new Intent(this, MainMenuActivity.class));
            overridePendingTransition(
                    android.R.anim.fade_in,
                    android.R.anim.fade_out);
            finish();
        }, 5000);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // FIX: Activity destroy olunca handler temizlenir
        // Geri tuşuna basılırsa crash olmaz
        handler.removeCallbacksAndMessages(null);
    }
}