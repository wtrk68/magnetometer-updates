package com.example.magnetometer;

import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.magnetometer.R;

import java.util.Locale;

public class PhoneGroundBalanceActivity extends AppCompatActivity {

    private PhoneMagnetometerEngine engine;
    private PhoneGroundBalance groundBalance;

    private TextView txtLiveValues;
    private TextView txtCalibrationStatus;
    private Button btnCalibrate;
    private Button btnReset;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_phone_ground_balance);

        engine = new PhoneMagnetometerEngine(this);
        groundBalance = new PhoneGroundBalance();

        txtLiveValues = findViewById(R.id.txtPhoneLiveValues);
        txtCalibrationStatus = findViewById(R.id.txtPhoneCalibrationStatus);
        btnCalibrate = findViewById(R.id.btnPhoneCalibrate);
        btnReset = findViewById(R.id.btnPhoneReset);

        if (!engine.isAvailable()) {
            txtLiveValues.setText("Bu cihazda manyetik sensör bulunamadı.");
            btnCalibrate.setEnabled(false);
            btnCalibrate.setAlpha(0.35f);
            return;
        }

        engine.setListener((x, y, z, total, filtered, anomaly, accuracy) -> runOnUiThread(() -> {
            groundBalance.addSample(x, y, z);

            String text = String.format(
                    Locale.US,
                    "X: %.2f µT\nY: %.2f µT\nZ: %.2f µT\n\nToplam: %.2f µT\n\nÖrnek: %d / 100",
                    x, y, z, filtered, groundBalance.getSampleCount()
            );

            txtLiveValues.setText(text);

            if (groundBalance.isCalibrated()) {
                txtCalibrationStatus.setText(
                        String.format(
                                Locale.US,
                                "Toprak ayarı tamam\nTaban: %.2f µT",
                                groundBalance.getBaselineTotal()
                        )
                );
            }
        }));

        btnCalibrate.setOnClickListener(v -> {
            if (groundBalance.calibrate()) {
                engine.setBaseline(
                        groundBalance.getBaselineX(),
                        groundBalance.getBaselineY(),
                        groundBalance.getBaselineZ()
                );

                Toast.makeText(this, "Toprak ayarı tamamlandı", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "En az 100 örnek gerekli", Toast.LENGTH_SHORT).show();
            }
        });

        btnReset.setOnClickListener(v -> {
            groundBalance.reset();
            engine.clearBaseline();
            txtCalibrationStatus.setText("Toprak ayarı sıfırlandı");
            Toast.makeText(this, "Sıfırlandı", Toast.LENGTH_SHORT).show();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        engine.start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        engine.stop();
    }
}