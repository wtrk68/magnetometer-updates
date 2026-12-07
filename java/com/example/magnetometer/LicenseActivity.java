package com.example.magnetometer;

import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import com.example.magnetometer.license.LicenseConstants;
import com.example.magnetometer.license.LicenseLocalStore;

public class LicenseActivity extends BaseActivity {

    private String deviceId;
    private LicenseLocalStore localStore;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_license);

        TextView tvStatus = findViewById(R.id.tvLicenseStatus);
        TextView tvTitle = findViewById(R.id.tvTitle);
        TextView tvDeviceId = findViewById(R.id.tvDeviceId);
        EditText etKey = findViewById(R.id.etLicenseKey);
        Button btnActivate = findViewById(R.id.btnActivate);
        View layoutDeviceId = findViewById(R.id.layoutDeviceId);

        localStore = new LicenseLocalStore(this);
        deviceId = LicenseSecurityManager.getDeviceId(this);

        etKey.setInputType(
                InputType.TYPE_CLASS_TEXT |
                        InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS |
                        InputType.TYPE_TEXT_VARIATION_PASSWORD
        );
        etKey.setTypeface(android.graphics.Typeface.MONOSPACE);

        boolean isLicensed = localStore.isLicensed() && !localStore.isBanned();

        if (isLicensed) {
            tvTitle.setVisibility(View.GONE);
            etKey.setVisibility(View.GONE);
            btnActivate.setVisibility(View.GONE);
            layoutDeviceId.setVisibility(View.GONE);

            tvStatus.setVisibility(View.VISIBLE);
            tvStatus.setTextColor(Color.parseColor("#39FF14"));
            tvStatus.setText(
                    "✅ License Active\n\n" +
                            "Device ID: " + localStore.getDeviceId() + "\n" +
                            "Status: " + localStore.getLicenseStatus().toUpperCase()
            );
        } else {
            tvStatus.setVisibility(View.GONE);
            layoutDeviceId.setVisibility(View.VISIBLE);

            if (tvDeviceId != null) {
                tvDeviceId.setText(deviceId);
                tvDeviceId.setVisibility(View.VISIBLE);
            }

            btnActivate.setOnClickListener(v -> {
                String enteredKey = etKey.getText().toString().trim().toUpperCase();

                if (enteredKey.isEmpty()) {
                    Toast.makeText(this, "Please enter license key", Toast.LENGTH_SHORT).show();
                    return;
                }

                btnActivate.setEnabled(false);
                btnActivate.setText("Checking...");

                LicenseSecurityManager.activateLicense(this, enteredKey,
                        new LicenseSecurityManager.LicenseCallback() {
                            @Override
                            public void onSuccess(String message) {
                                runOnUiThread(() -> {
                                    long now = System.currentTimeMillis();
                                    long graceUntil = now + LicenseConstants.GRACE_PERIOD_MS;

                                    localStore.saveLicense(
                                            enteredKey,
                                            deviceId,
                                            true,
                                            "active",
                                            now,
                                            graceUntil,
                                            LicenseConstants.DEFAULT_MAX_DEVICES,
                                            false
                                    );

                                    btnActivate.setEnabled(true);
                                    btnActivate.setText(getString(R.string.activate));
                                    Toast.makeText(LicenseActivity.this, message, Toast.LENGTH_LONG).show();
                                    recreate();
                                });
                            }

                            @Override
                            public void onFailure(String message) {
                                runOnUiThread(() -> {
                                    localStore.clear();

                                    btnActivate.setEnabled(true);
                                    btnActivate.setText(getString(R.string.activate));
                                    Toast.makeText(LicenseActivity.this, message, Toast.LENGTH_LONG).show();
                                });
                            }
                        });
            });
        }
    }
}