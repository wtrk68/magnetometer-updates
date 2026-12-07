package com.example.magnetometer;

import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

public class PhoneScanMenuActivity extends AppCompatActivity {

    private LinearLayout btnPhonePinpointer;
    private LinearLayout btnPhoneGridScan;
    private LinearLayout btnPhoneGroundBalance;

    private TextView txtPhoneSensorStatus;

    private Sensor magnetometer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_phone_scan_menu);

        SensorManager sensorManager =
                (SensorManager) getSystemService(SENSOR_SERVICE);

        magnetometer = sensorManager != null
                ? sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
                : null;

        btnPhonePinpointer = findViewById(R.id.btnPhonePinpointer);
        btnPhoneGridScan = findViewById(R.id.btnPhoneGridScan);
        btnPhoneGroundBalance = findViewById(R.id.btnPhoneGroundBalance);
        txtPhoneSensorStatus = findViewById(R.id.txtPhoneSensorStatus);

        boolean available = magnetometer != null;

        txtPhoneSensorStatus.setText(
                available
                        ? R.string.scan_phone_sensor_ready
                        : R.string.scan_phone_sensor_missing
        );

        setMenusEnabled(available);

        btnPhoneGroundBalance.setOnClickListener(v -> {
            if (!checkSensor()) return;

            startActivity(
                    new Intent(this, PhoneGroundBalanceActivity.class)
            );
        });

        btnPhonePinpointer.setOnClickListener(v -> {
            if (!checkSensor()) return;

            startActivity(
                    new Intent(this, PhonePinpointerActivity.class)
            );
        });

        btnPhoneGridScan.setOnClickListener(v -> {
            if (!checkSensor()) return;

            Toast.makeText(
                    this,
                    R.string.scan_grid_not_ready,
                    Toast.LENGTH_SHORT
            ).show();
        });
    }

    private boolean checkSensor() {
        if (magnetometer != null) return true;

        Toast.makeText(
                this,
                R.string.scan_sensor_missing_short,
                Toast.LENGTH_SHORT
        ).show();

        return false;
    }

    private void setMenusEnabled(boolean enabled) {
        setMenuEnabled(btnPhonePinpointer, enabled);
        setMenuEnabled(btnPhoneGridScan, enabled);
        setMenuEnabled(btnPhoneGroundBalance, enabled);
    }

    private void setMenuEnabled(LinearLayout menu, boolean enabled) {
        menu.setEnabled(enabled);
        menu.setClickable(enabled);
        menu.setAlpha(enabled ? 1.0f : 0.35f);
    }
}