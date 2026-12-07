package com.example.magnetometer;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.example.magnetometer.R;

import java.util.Locale;

public class PhonePinpointerActivity extends AppCompatActivity {

    private PhoneMagnetometerEngine engine;
    private PhoneGroundBalance groundBalance;

    private TextView txtAnomaly;
    private TextView txtTotalField;
    private TextView txtStatus;
    private TextView txtSensitivityValue;

    private SeekBar seekSensitivity;

    private AudioTrack audioTrack;
    private Vibrator vibrator;

    private float sensitivity = 2.0f;
    private boolean audioRunning = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_phone_pinpointer);

        engine = new PhoneMagnetometerEngine(this);
        groundBalance = new PhoneGroundBalance();

        txtAnomaly = findViewById(R.id.txtPhoneAnomaly);
        txtTotalField = findViewById(R.id.txtPhoneTotalField);
        txtStatus = findViewById(R.id.txtPhonePinStatus);
        txtSensitivityValue = findViewById(R.id.txtPhoneSensitivityValue);
        seekSensitivity = findViewById(R.id.seekPhoneSensitivity);

        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);

        seekSensitivity.setMax(100);
        seekSensitivity.setProgress(40);
        txtSensitivityValue.setText("Hassasiyet: 2.0");

        seekSensitivity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                sensitivity = 0.5f + (progress / 100f) * 4.5f;
                txtSensitivityValue.setText(
                        String.format(Locale.US, "Hassasiyet: %.1f", sensitivity)
                );
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        if (!engine.isAvailable()) {
            txtStatus.setText("Bu cihazda manyetik sensör bulunamadı.");
            return;
        }

        engine.setListener((x, y, z, total, filtered, anomaly, accuracy) -> runOnUiThread(() -> {
            groundBalance.addSample(x, y, z);

            if (groundBalance.hasEnoughSamples() && !groundBalance.isCalibrated()) {
                groundBalance.calibrate();
                engine.setBaseline(
                        groundBalance.getBaselineX(),
                        groundBalance.getBaselineY(),
                        groundBalance.getBaselineZ()
                );
                txtStatus.setText("Otomatik toprak ayarı tamamlandı");
            }

            float absAnomaly = Math.abs(anomaly);

            txtAnomaly.setText(
                    String.format(Locale.US, "%.2f µT", anomaly)
            );

            txtTotalField.setText(
                    String.format(Locale.US, "Toplam alan: %.2f µT", filtered)
            );

            if (!groundBalance.isCalibrated()) {
                txtStatus.setText("Toprak ayarı yapılıyor...");
                txtAnomaly.setTextColor(0xFFB0B0B0);
            } else if (anomaly > sensitivity) {
                txtStatus.setText("Pozitif anomali / metal benzeri");
                txtAnomaly.setTextColor(0xFFFF1744);
              //  vibrate(60);
            } else if (anomaly < -sensitivity) {
                txtStatus.setText("Negatif anomali / manyetik düşüş");
                txtAnomaly.setTextColor(0xFF2979FF);
             //   vibrate(30);
            } else {
                txtStatus.setText("Nötr");
                txtAnomaly.setTextColor(0xFF00E676);
            }

           // updateTone(absAnomaly);
        }));
    }

    private void vibrate(int ms) {
        if (vibrator == null || !vibrator.hasVibrator()) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(
                    VibrationEffect.createOneShot(
                            ms,
                            VibrationEffect.DEFAULT_AMPLITUDE
                    )
            );
        } else {
            vibrator.vibrate(ms);
        }
    }

    private void updateTone(float anomaly) {
        if (!audioRunning) return;

        float level = Math.min(1.0f, anomaly / 10f);
        int frequency = 300 + (int) (level * 900);

        generateTone(frequency, 60);
    }

    private void generateTone(int frequency, int durationMs) {
        if (audioTrack == null) {
            int sampleRate = 44100;
            int bufferSize = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
            );

            audioTrack = new AudioTrack(
                    AudioManager.STREAM_MUSIC,
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize,
                    AudioTrack.MODE_STREAM
            );

            audioTrack.play();
        }

        int sampleCount = (44100 * durationMs) / 1000;
        short[] samples = new short[sampleCount];

        for (int i = 0; i < sampleCount; i++) {
            double angle = 2.0 * Math.PI * frequency * i / 44100.0;
            samples[i] = (short) (Math.sin(angle) * 8000);
        }

        audioTrack.write(samples, 0, samples.length);
    }

    @Override
    protected void onResume() {
        super.onResume();
        engine.start();
        startAudio();
    }

    @Override
    protected void onPause() {
        super.onPause();
        engine.stop();
        stopAudio();
    }

    private void startAudio() {
        audioRunning = true;
    }

    private void stopAudio() {
        audioRunning = false;

        if (audioTrack != null) {
            audioTrack.stop();
            audioTrack.release();
            audioTrack = null;
        }
    }
}