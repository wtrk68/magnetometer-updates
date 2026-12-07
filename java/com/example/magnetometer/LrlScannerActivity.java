package com.example.magnetometer;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

public class LrlScannerActivity extends AppCompatActivity
        implements BluetoothLeService.DataCallback {

    private LinearLayout btnGold, btnSilver, btnBronze, btnVoid, btnManual;
    private LinearLayout llFrequencyButtons, llManualInput;
    private Button btnFreq1, btnFreq2, btnFreq3;
    private Button btnSendManual, btnStop;
    private EditText etManualFreq;
    private TextView tvBluetoothStatus, tvActiveFreq;

    private BluetoothLeService bleService;
    private boolean bleReady = false;
    private boolean lrlActive = false;

    private static final int[][] FREQUENCIES = {
            {714, 5250, 1116},
            {562, 8950, 400},
            {11700, 460, 0},
            {987, 700, 16020},
    };

    private static final String[][] FREQ_LABELS = {
            {"Gold-1", "Gold-2", "Gold-3"},
            {"Silver-1", "Silver-2", "Silver-3"},
            {"Bronze-1", "Bronze-2", null},
            {"Void-1", "Void-2", "Void-3"},
    };

    private int currentMaterial = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_lrl_scanner);

        initViews();
        initBleService();
        setupMaterialButtons();
        setupFrequencyButtons();
        setupManualButton();
        setupStopButton();
        renderUiState();
    }

    @Override
    protected void onResume() {
        super.onResume();

        bleService = BluetoothMenuActivity.bleService;

        if (bleService != null) {
            bleService.setCallback(this);

            BluetoothLeService.StatusSnapshot snapshot = bleService.getLastSnapshot();
            if (snapshot != null) {
                onStateChanged(snapshot);
            } else {
                updateBluetoothStatus(bleService.isConnected());
            }
        } else {
            bleReady = false;
            updateBluetoothStatus(false);
            renderUiState();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();

        if (bleService != null) {
            bleService.setCallback(null);
        }

        sendCommandSilently("LRL:0");
        lrlActive = false;
        renderUiState();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        sendCommandSilently("LRL:0");
    }

    private void initViews() {
        btnGold = findViewById(R.id.btnGold);
        btnSilver = findViewById(R.id.btnSilver);
        btnBronze = findViewById(R.id.btnBronze);
        btnVoid = findViewById(R.id.btnVoid);
        btnManual = findViewById(R.id.btnManual);

        llFrequencyButtons = findViewById(R.id.llFrequencyButtons);
        llManualInput = findViewById(R.id.llManualInput);

        btnFreq1 = findViewById(R.id.btnFreq1);
        btnFreq2 = findViewById(R.id.btnFreq2);
        btnFreq3 = findViewById(R.id.btnFreq3);
        btnSendManual = findViewById(R.id.btnSendManual);
        btnStop = findViewById(R.id.btnStop);

        etManualFreq = findViewById(R.id.etManualFreq);
        etManualFreq.setHintTextColor(0xFF555555);

        tvBluetoothStatus = findViewById(R.id.tvBluetoothStatus);
        tvActiveFreq = findViewById(R.id.tvActiveFreq);
    }

    private void initBleService() {
        bleService = BluetoothMenuActivity.bleService;

        if (bleService != null) {
            bleService.setCallback(this);

            BluetoothLeService.StatusSnapshot snapshot = bleService.getLastSnapshot();
            if (snapshot != null) {
                onStateChanged(snapshot);
            } else {
                updateBluetoothStatus(bleService.isConnected());
            }
        } else {
            bleReady = false;
            updateBluetoothStatus(false);
        }
    }

    private void updateBluetoothStatus(boolean connected) {
        bleReady = connected;

        if (connected) {
            tvBluetoothStatus.setText("● Bluetooth: Connected");
            tvBluetoothStatus.setTextColor(0xFF4CAF50);
        } else {
            tvBluetoothStatus.setText("● Bluetooth: Disconnected");
            tvBluetoothStatus.setTextColor(0xFFFF4444);
        }
    }

    private void renderUiState() {
        boolean enabled = bleReady;

        btnGold.setEnabled(enabled);
        btnSilver.setEnabled(enabled);
        btnBronze.setEnabled(enabled);
        btnVoid.setEnabled(enabled);
        btnManual.setEnabled(enabled);

        btnGold.setAlpha(enabled ? 1f : 0.5f);
        btnSilver.setAlpha(enabled ? 1f : 0.5f);
        btnBronze.setAlpha(enabled ? 1f : 0.5f);
        btnVoid.setAlpha(enabled ? 1f : 0.5f);
        btnManual.setAlpha(enabled ? 1f : 0.5f);

        btnFreq1.setEnabled(enabled);
        btnFreq2.setEnabled(enabled);
        btnFreq3.setEnabled(enabled);
        btnSendManual.setEnabled(enabled);
        etManualFreq.setEnabled(enabled);

        btnStop.setVisibility(lrlActive ? View.VISIBLE : View.GONE);

        if (!bleReady) {
            btnStop.setVisibility(View.GONE);
        }
    }

    @Override
    public void onDataReceived(String line) {
        // Bu ekranda gelen sensör verisi kullanılmıyor
    }

    @Override
    public void onStateChanged(BluetoothLeService.StatusSnapshot snapshot) {
        runOnUiThread(() -> {
            if (snapshot == null) return;

            switch (snapshot.state) {
                case READY:
                    updateBluetoothStatus(true);
                    break;

                case CONNECTING:
                case DISCOVERING_SERVICES:
                case ENABLING_NOTIFICATIONS:
                case REQUESTING_MTU:
                case RECONNECTING:
                case DISCONNECTED:
                case ERROR:
                default:
                    updateBluetoothStatus(false);
                    lrlActive = false;
                    break;
            }

            renderUiState();
        });
    }

    private void sendCommand(String command) {
        if (bleService == null || !bleService.isConnected() || !bleReady) {
            Toast.makeText(this, "Bluetooth not connected!", Toast.LENGTH_SHORT).show();
            return;
        }
        bleService.sendData(command);
    }

    private void sendCommandSilently(String command) {
        if (bleService == null || !bleService.isConnected()) {
            return;
        }
        bleService.sendData(command);
    }

    private void setupMaterialButtons() {
        btnGold.setOnClickListener(v -> showFrequencies(0));
        btnSilver.setOnClickListener(v -> showFrequencies(1));
        btnBronze.setOnClickListener(v -> showFrequencies(2));
        btnVoid.setOnClickListener(v -> showFrequencies(3));
        btnManual.setOnClickListener(v -> showManualInput());
    }

    private void showFrequencies(int materialIndex) {
        if (!bleReady) {
            Toast.makeText(this, "Bluetooth not connected!", Toast.LENGTH_SHORT).show();
            return;
        }

        currentMaterial = materialIndex;

        llManualInput.setVisibility(View.GONE);
        llFrequencyButtons.setVisibility(View.VISIBLE);

        String[] labels = FREQ_LABELS[materialIndex];

        btnFreq1.setText(labels[0]);
        btnFreq1.setVisibility(View.VISIBLE);

        btnFreq2.setText(labels[1]);
        btnFreq2.setVisibility(View.VISIBLE);

        if (labels[2] != null) {
            btnFreq3.setText(labels[2]);
            btnFreq3.setVisibility(View.VISIBLE);
        } else {
            btnFreq3.setVisibility(View.GONE);
        }
    }

    private void showManualInput() {
        if (!bleReady) {
            Toast.makeText(this, "Bluetooth not connected!", Toast.LENGTH_SHORT).show();
            return;
        }

        currentMaterial = -1;
        llFrequencyButtons.setVisibility(View.GONE);
        llManualInput.setVisibility(View.VISIBLE);
        tvActiveFreq.setText("");
        btnStop.setVisibility(View.GONE);
    }

    private void setupFrequencyButtons() {
        btnFreq1.setOnClickListener(v -> sendFrequency(0));
        btnFreq2.setOnClickListener(v -> sendFrequency(1));
        btnFreq3.setOnClickListener(v -> sendFrequency(2));
    }

    private void sendFrequency(int freqIndex) {
        if (!bleReady) {
            Toast.makeText(this, "Bluetooth not connected!", Toast.LENGTH_SHORT).show();
            return;
        }

        if (currentMaterial < 0) return;

        int freq = FREQUENCIES[currentMaterial][freqIndex];
        String label = FREQ_LABELS[currentMaterial][freqIndex];

        if (label == null || freq <= 0) {
            Toast.makeText(this, "Frequency not available.", Toast.LENGTH_SHORT).show();
            return;
        }

        sendCommand("LRL:" + freq);
        lrlActive = true;
        tvActiveFreq.setText("▶ Active: " + label);
        renderUiState();

        Toast.makeText(this, label + " activated", Toast.LENGTH_SHORT).show();
    }

    private void setupManualButton() {
        btnSendManual.setOnClickListener(v -> {
            if (!bleReady) {
                Toast.makeText(this, "Bluetooth not connected!", Toast.LENGTH_SHORT).show();
                return;
            }

            String input = etManualFreq.getText().toString().trim();

            if (input.isEmpty()) {
                Toast.makeText(this, "Please enter a frequency.", Toast.LENGTH_SHORT).show();
                return;
            }

            try {
                int freq = Integer.parseInt(input);

                if (freq <= 0) {
                    Toast.makeText(this, "Frequency must be greater than 0.", Toast.LENGTH_SHORT).show();
                    return;
                }

                sendCommand("LRL:" + freq);
                lrlActive = true;
                tvActiveFreq.setText("▶ Active: Manual — " + freq + " Hz");
                renderUiState();

                Toast.makeText(this, "Sent: " + freq + " Hz", Toast.LENGTH_SHORT).show();

            } catch (NumberFormatException e) {
                Toast.makeText(this, "Invalid frequency value.", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void setupStopButton() {
        btnStop.setOnClickListener(v -> {
            sendCommand("LRL:0");
            lrlActive = false;
            tvActiveFreq.setText("");
            renderUiState();

            Toast.makeText(this, "Transmission stopped.", Toast.LENGTH_SHORT).show();
        });
    }
}