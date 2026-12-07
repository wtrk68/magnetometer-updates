package com.example.magnetometer;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Button;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Arrays;

public class GroundScanActivity extends BaseActivity {

    private static final String TAG = "GroundScanActivity";
    private static final int MIN_DIM = 1;
    private static final int MAX_DIM = 20;
    private static final int BUFFER_SIZE = 11;
    private static final double ALPHA = 0.25;

    private static final long CALIBRATION_DELAY_MS = 300L;
    private static final long CALIBRATION_RETRY_MS = 300L;
    private static final long WATCHDOG_DELAY_CALIBRATION_MS = 200L;

    private static final int COLOR_ORANGE = Color.parseColor("#FF9100");
    private static final int COLOR_GREEN = Color.parseColor("#27AE60");

    private RadioGroup groupScanMode, groupStartPoint, groupScanType;
    private RadioButton rbManual, rbAutomatic, rbLeft, rbRight, rbZigZag, rbParallel;
    private TextView tvWidthValue, tvHeightValue;
    private Button btnWidthPlus, btnWidthMinus,
            btnHeightPlus, btnHeightMinus,
            btnStartScan, btnCalibrate;

    private int width = 3;
    private int height = 3;

    private final double[] dataBuffer = new double[BUFFER_SIZE];
    private int bufferIndex = 0;
    private boolean bufferFilled = false;
    private double filteredValue = 2048.0;

    private boolean isCalibrated = false;
    private boolean isCalibrating = false;
    private boolean bleReady = false;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final BluetoothLeService.DataCallback bleCallback =
            new BluetoothLeService.DataCallback() {
                @Override
                public void onDataReceived(String data) {
                    processData(data);
                }

                @Override
                public void onStateChanged(BluetoothLeService.StatusSnapshot snapshot) {
                    if (snapshot == null) return;

                    mainHandler.post(() -> {
                        switch (snapshot.state) {
                            case READY:
                                bleReady = true;
                                btnCalibrate.setEnabled(true);

                                if (!isCalibrating) {
                                    updateCalibrateButtonIdle();
                                }

                                if (isCalibrated && !isCalibrating) {
                                    setStartScanEnabled(true);
                                } else if (!isCalibrated) {
                                    setStartScanEnabled(false);
                                }
                                break;

                            case CONNECTING:
                            case DISCOVERING_SERVICES:
                            case ENABLING_NOTIFICATIONS:
                            case REQUESTING_MTU:
                            case RECONNECTING:
                                bleReady = false;
                                btnCalibrate.setEnabled(false);
                                setStartScanEnabled(false);
                                break;

                            case DISCONNECTED:
                            case ERROR:
                            default:
                                bleReady = false;
                                isCalibrating = false;
                                mainHandler.removeCallbacks(watchdogRunnable);
                                mainHandler.removeCallbacks(calibrationCheckRunnable);

                                btnCalibrate.setEnabled(false);
                                updateCalibrateButtonIdle();
                                setStartScanEnabled(false);
                                break;
                        }
                    });
                }
            };

    private final Runnable watchdogRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isBleReady()) {
                Log.w(TAG, "watchdog stopped: BLE not ready");
                return;
            }

            if (!isCalibrating) {
                return;
            }

            try {
                BluetoothMenuActivity.bleService.sendData("S");
            } catch (Exception e) {
                Log.e(TAG, "watchdog sendData error", e);
                return;
            }

            mainHandler.postDelayed(this, WATCHDOG_DELAY_CALIBRATION_MS);
        }
    };

    private final Runnable calibrationCheckRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isCalibrating) {
                Log.d(TAG, "Calibration check cancelled");
                return;
            }

            if (!isBleReady()) {
                isCalibrating = false;
                btnCalibrate.setEnabled(false);
                updateCalibrateButtonIdle();
                setStartScanEnabled(false);

                Toast.makeText(GroundScanActivity.this,
                        getString(R.string.error_no_ble),
                        Toast.LENGTH_SHORT).show();
                return;
            }

            if (!bufferFilled) {
                Log.d(TAG, "Calibration buffer not filled yet, retrying");
                mainHandler.postDelayed(this, CALIBRATION_RETRY_MS);
                return;
            }

            GridScanActivity.calibrationOffset = filteredValue;
            isCalibrated = true;
            isCalibrating = false;

            mainHandler.removeCallbacks(watchdogRunnable);

            btnCalibrate.setText(getString(R.string.btn_calibrated));
            btnCalibrate.setEnabled(true);
            btnCalibrate.setAlpha(1.0f);
            btnCalibrate.setBackgroundTintList(ColorStateList.valueOf(COLOR_GREEN));

            setStartScanEnabled(true);

            Toast.makeText(GroundScanActivity.this,
                    getString(R.string.calibration_reference, (int) Math.round(filteredValue)),
                    Toast.LENGTH_SHORT).show();

            Log.d(TAG, "Calibration SUCCESS - offset = " + filteredValue);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ground_scan);

        initViews();
        tvWidthValue.setText(String.valueOf(width));
        tvHeightValue.setText(String.valueOf(height));
        setupListeners();

        updateCalibrateButtonIdle();
        setStartScanEnabled(false);
    }

    @Override
    protected void onResume() {
        super.onResume();

        setupBleDataListener();

        BluetoothLeService.StatusSnapshot snapshot =
                BluetoothMenuActivity.bleService != null
                        ? BluetoothMenuActivity.bleService.getLastSnapshot()
                        : null;

        if (snapshot != null) {
            bleCallback.onStateChanged(snapshot);
        } else {
            bleReady = false;
            btnCalibrate.setEnabled(false);
            setStartScanEnabled(false);

            Toast.makeText(this,
                    getString(R.string.error_no_ble),
                    Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        mainHandler.removeCallbacks(watchdogRunnable);
        mainHandler.removeCallbacks(calibrationCheckRunnable);

        if (BluetoothMenuActivity.bleService != null) {
            BluetoothMenuActivity.bleService.setCallback(null);
        }
    }

    private void initViews() {
        groupScanMode = findViewById(R.id.groupScanMode);
        rbManual = findViewById(R.id.rbManual);
        rbAutomatic = findViewById(R.id.rbAutomatic);
        groupStartPoint = findViewById(R.id.groupStartPoint);
        rbLeft = findViewById(R.id.rbLeft);
        rbRight = findViewById(R.id.rbRight);
        groupScanType = findViewById(R.id.groupScanType);
        rbZigZag = findViewById(R.id.rbZigZag);
        rbParallel = findViewById(R.id.rbParallel);
        tvWidthValue = findViewById(R.id.tvWidthValue);
        tvHeightValue = findViewById(R.id.tvHeightValue);
        btnWidthPlus = findViewById(R.id.btnWidthPlus);
        btnWidthMinus = findViewById(R.id.btnWidthMinus);
        btnHeightPlus = findViewById(R.id.btnHeightPlus);
        btnHeightMinus = findViewById(R.id.btnHeightMinus);
        btnStartScan = findViewById(R.id.btnStartScan);
        btnCalibrate = findViewById(R.id.btnCalibrate);
    }

    private void setupListeners() {
        btnWidthPlus.setOnClickListener(v -> changeDimension(true, true));
        btnWidthMinus.setOnClickListener(v -> changeDimension(true, false));
        btnHeightPlus.setOnClickListener(v -> changeDimension(false, true));
        btnHeightMinus.setOnClickListener(v -> changeDimension(false, false));
        btnCalibrate.setOnClickListener(v -> startCalibration());
        btnStartScan.setOnClickListener(v -> startScan());
    }

    private void changeDimension(boolean isWidth, boolean increase) {
        if (isWidth) {
            width = clampDim(width + (increase ? 1 : -1));
            tvWidthValue.setText(String.valueOf(width));
        } else {
            height = clampDim(height + (increase ? 1 : -1));
            tvHeightValue.setText(String.valueOf(height));
        }
    }

    private int clampDim(int v) {
        return Math.max(MIN_DIM, Math.min(MAX_DIM, v));
    }

    private boolean isBleReady() {
        return bleReady
                && BluetoothMenuActivity.bleService != null
                && BluetoothMenuActivity.bleService.isConnected();
    }

    private void startCalibration() {
        if (!isBleReady()) {
            Toast.makeText(this,
                    getString(R.string.error_no_ble),
                    Toast.LENGTH_SHORT).show();
            return;
        }

        if (isCalibrating) {
            Log.d(TAG, "Calibration already running");
            return;
        }

        isCalibrating = true;
        isCalibrated = false;

        bufferFilled = false;
        bufferIndex = 0;
        filteredValue = 2048.0;
        Arrays.fill(dataBuffer, 0.0);

        setStartScanEnabled(false);

        btnCalibrate.setEnabled(false);
        btnCalibrate.setAlpha(0.6f);
        btnCalibrate.setText(getString(R.string.calibration_waiting));
        btnCalibrate.setBackgroundTintList(ColorStateList.valueOf(COLOR_ORANGE));

        mainHandler.removeCallbacks(watchdogRunnable);
        mainHandler.removeCallbacks(calibrationCheckRunnable);
        mainHandler.post(watchdogRunnable);
        mainHandler.postDelayed(calibrationCheckRunnable, CALIBRATION_DELAY_MS);
    }

    private void startScan() {
        if (!isCalibrated) {
            Toast.makeText(this,
                    getString(R.string.toast_not_calibrated),
                    Toast.LENGTH_SHORT).show();
            return;
        }

        if (!isBleReady()) {
            Toast.makeText(this,
                    getString(R.string.error_no_ble),
                    Toast.LENGTH_SHORT).show();
            return;
        }

        if (groupScanMode.getCheckedRadioButtonId() == -1) {
            Toast.makeText(this,
                    getString(R.string.select_scan_mode),
                    Toast.LENGTH_LONG).show();
            return;
        }

        if (groupStartPoint.getCheckedRadioButtonId() == -1) {
            Toast.makeText(this,
                    getString(R.string.select_start_point),
                    Toast.LENGTH_LONG).show();
            return;
        }

        if (groupScanType.getCheckedRadioButtonId() == -1) {
            Toast.makeText(this,
                    getString(R.string.select_scan_type),
                    Toast.LENGTH_LONG).show();
            return;
        }

        String mode = rbManual.isChecked() ? "Manual" : "Automatic";
        String start = rbLeft.isChecked() ? "Left" : "Right";
        String type = rbZigZag.isChecked() ? "Zigzag" : "Parallel";

        Intent intent = new Intent(this, GridScanActivity.class);
        intent.putExtra("MODE", mode);
        intent.putExtra("START_POINT", start);
        intent.putExtra("SCAN_TYPE", type);
        intent.putExtra("WIDTH", width);
        intent.putExtra("HEIGHT", height);
        startActivity(intent);
    }

    private void setupBleDataListener() {
        if (BluetoothMenuActivity.bleService == null) return;
        BluetoothMenuActivity.bleService.setCallback(bleCallback);
    }

    private void processData(String data) {
        if (data == null || data.trim().isEmpty()) return;

        try {
            String clean = data.trim()
                    .split(",")[0]
                    .replaceAll("[^0-9\\-\\.]", "")
                    .trim();

            if (clean.isEmpty() || clean.equals("-") || clean.equals(".")) return;

            double rawVal = Double.parseDouble(clean);
            if (rawVal < 0 || rawVal > 4095) return;

            dataBuffer[bufferIndex] = rawVal;
            bufferIndex = (bufferIndex + 1) % BUFFER_SIZE;

            if (!bufferFilled && bufferIndex == 0) {
                bufferFilled = true;
            }

            double median;
            if (!bufferFilled) {
                median = rawVal;
            } else {
                double[] sorted = dataBuffer.clone();
                Arrays.sort(sorted);
                median = sorted[BUFFER_SIZE / 2];
            }

            filteredValue = (ALPHA * median) + ((1 - ALPHA) * filteredValue);

        } catch (Exception e) {
            Log.e(TAG, "Parse error: " + e.getMessage(), e);
        }
    }

    private void setStartScanEnabled(boolean enabled) {
        btnStartScan.setEnabled(enabled);
        btnStartScan.setClickable(enabled);
        btnStartScan.setAlpha(enabled ? 1.0f : 0.5f);
    }

    private void updateCalibrateButtonIdle() {
        btnCalibrate.setText(getString(R.string.sensor_reset));
        btnCalibrate.setAlpha(1.0f);
        btnCalibrate.setBackgroundTintList(ColorStateList.valueOf(COLOR_ORANGE));
    }
}