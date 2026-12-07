package com.example.magnetometer;

import android.content.Context;
import android.content.res.Configuration;

import androidx.appcompat.app.AppCompatActivity;

public class BaseActivity extends AppCompatActivity {

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.onAttach(newBase));
    }

    @Override
    public void applyOverrideConfiguration(Configuration overrideConfig) {
        if (overrideConfig != null) {
            int uiMode = overrideConfig.uiMode;
            overrideConfig.setTo(getBaseContext().getResources().getConfiguration());
            overrideConfig.uiMode = uiMode;
        }
        super.applyOverrideConfiguration(overrideConfig);
    }
}