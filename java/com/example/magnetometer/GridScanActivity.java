package com.example.magnetometer;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.google.gson.Gson;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

public class GridScanActivity extends BaseActivity {

    private static final String TAG = "GridScanActivity";
    private static final long TIMEOUT_MS = 3000L;

    private static final int BUFFER_SIZE = 3;
    private static final double EMA_ALPHA_NORMAL = 0.72;
    private static final double EMA_ALPHA_FAST = 0.88;
    private static final double SHOCK_THRESHOLD = 60.0;

    private static final int THRESHOLD = 15;
    private static final double SENSITIVITY_MAX = 1500.0;

    private static GridScanActivity instance;

    public static GridScanActivity getCurrentInstance() {
        return instance;
    }

    public static double calibrationOffset = 0.0;

    private final SignalInterpreter signalInterpreter =
            new SignalInterpreter(THRESHOLD, SENSITIVITY_MAX, 1.3);

    private final double[] dataBuffer = new double[BUFFER_SIZE];
    private int bufferIndex = 0;
    private int sampleCount = 0;

    private double filteredValue = 0.0;
    private double lastRawValue = 0.0;
    private boolean hasLastRaw = false;

    private CustomGridView customGridView;
    private TextView txtProgress;
    private Button btnView3D, btnNextStep, btnCalibrate;

    private float[][] gridData;
    private int width, height;
    private int currentRow, currentCol, currentStep, totalSteps;
    private String scanType, scanMode, startPoint;

    private boolean isScanFinished = false;
    private boolean isPaused = false;
    private boolean isProcessing = false;
    private boolean bleReady = false;
    private boolean autoModeRequested = false;

    private SignalInterpreter.Result lastResult = null;

    private Runnable timeoutRunnable;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final BluetoothLeService.DataCallback bleCallback =
            new BluetoothLeService.DataCallback() {
                @Override
                public void onDataReceived(String line) {
                    runOnUiThread(() -> processData(line));
                }

                @Override
                public void onStateChanged(BluetoothLeService.StatusSnapshot snapshot) {
                    runOnUiThread(() -> handleBleSnapshot(snapshot));
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_grid_scan);

        instance = this;

        loadIntentExtras();
        initUI();

        gridData = new float[height][width];
        totalSteps = width * height;

        if (customGridView != null) {
            customGridView.setGridSize(height, width);
            initializeStartingPoint();
        }

        setupScanModeLogic();
        updateProgressBar();
        renderUiState();
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (BluetoothMenuActivity.bleService != null) {
            BluetoothMenuActivity.bleService.setCallback(bleCallback);

            BluetoothLeService.StatusSnapshot snapshot =
                    BluetoothMenuActivity.bleService.getLastSnapshot();

            if (snapshot != null) {
                handleBleSnapshot(snapshot);
            } else {
                bleReady = BluetoothMenuActivity.bleService.isConnected();
                renderUiState();
            }
        } else {
            bleReady = false;
            renderUiState();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();

        if (BluetoothMenuActivity.bleService != null) {
            BluetoothMenuActivity.bleService.setCallback(null);

            if (autoModeRequested && BluetoothMenuActivity.bleService.isConnected()) {
                try {
                    BluetoothMenuActivity.bleService.sendData("AUTO_OFF");
                } catch (Exception e) {
                    Log.e(TAG, "AUTO_OFF send error", e);
                }
            }
        }

        autoModeRequested = false;
        cancelTimeout();
        mainHandler.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        instance = null;
        cancelTimeout();
        mainHandler.removeCallbacksAndMessages(null);
    }

    private void loadIntentExtras() {
        width = getIntent().getIntExtra("WIDTH", 5);
        height = getIntent().getIntExtra("HEIGHT", 5);
        scanType = getIntent().getStringExtra("SCAN_TYPE");
        scanMode = getIntent().getStringExtra("MODE");
        startPoint = getIntent().getStringExtra("START_POINT");

        if (scanType == null) scanType = "Zigzag";
        if (scanMode == null) scanMode = "Manual";
        if (startPoint == null) startPoint = "Left";
    }

    private void initUI() {
        customGridView = findViewById(R.id.customGridView);
        btnView3D = findViewById(R.id.btnView3D);
        btnNextStep = findViewById(R.id.btnNextStep);
        btnCalibrate = findViewById(R.id.btnCalibrate);
        txtProgress = findViewById(R.id.txtProgress);

        if (btnView3D != null) {
            btnView3D.setVisibility(View.GONE);
            btnView3D.setOnClickListener(v -> open3DView());
        }

        if (btnCalibrate != null) {
            btnCalibrate.setOnClickListener(v -> performCalibration());
        }
    }

    private void initializeStartingPoint() {
        currentRow = height - 1;
        currentCol = "Left".equalsIgnoreCase(startPoint) ? 0 : (width - 1);
        currentStep = 0;

        isScanFinished = false;
        isPaused = false;
        isProcessing = false;
        autoModeRequested = false;

        bufferIndex = 0;
        sampleCount = 0;
        filteredValue = calibrationOffset;
        lastRawValue = 0.0;
        hasLastRaw = false;
        lastResult = null;

        if (customGridView != null) {
            customGridView.setSelectedCell(currentRow, currentCol);
        }
    }

    private void handleBleSnapshot(BluetoothLeService.StatusSnapshot snapshot) {
        if (snapshot == null) {
            bleReady = false;
            renderUiState();
            return;
        }

        switch (snapshot.state) {
            case READY:
                bleReady = true;
                break;

            case CONNECTING:
            case DISCOVERING_SERVICES:
            case ENABLING_NOTIFICATIONS:
            case REQUESTING_MTU:
            case RECONNECTING:
                bleReady = false;
                isProcessing = false;
                cancelTimeout();
                break;

            case DISCONNECTED:
            case ERROR:
            default:
                bleReady = false;
                isProcessing = false;
                autoModeRequested = false;
                cancelTimeout();

                if (!isScanFinished && "Automatic".equalsIgnoreCase(scanMode)) {
                    isPaused = true;
                }
                break;
        }

        renderUiState();
    }

    private void performCalibration() {
        if (sampleCount <= 0) {
            Toast.makeText(this, "Önce veri gelmeli", Toast.LENGTH_SHORT).show();
            return;
        }

        calibrationOffset = filteredValue;

        if (BluetoothMenuActivity.bleService != null && bleReady) {
            try {
                BluetoothMenuActivity.bleService.sendData("C");
            } catch (Exception e) {
                Log.e(TAG, "Calibration command send error", e);
            }
        }

        Toast.makeText(
                this,
                getString(R.string.calibration_reference, (int) calibrationOffset),
                Toast.LENGTH_SHORT
        ).show();

        Log.d(TAG,
                "Calibration set. offset=" + calibrationOffset +
                        " filtered=" + filteredValue +
                        " samples=" + sampleCount);
    }

    private void processData(String line) {
        if (isScanFinished || line == null) return;

        try {
            String clean = line.split(",")[0]
                    .replaceAll("[^0-9\\-\\.]", "")
                    .trim();

            if (clean.isEmpty() || clean.equals("-") || clean.equals(".")) return;

            double rawVal = Double.parseDouble(clean);

            if (Double.isNaN(rawVal) || Double.isInfinite(rawVal)) return;
            if (rawVal < -50000 || rawVal > 50000) return;

            dataBuffer[bufferIndex] = rawVal;
            bufferIndex = (bufferIndex + 1) % BUFFER_SIZE;
            if (sampleCount < BUFFER_SIZE) sampleCount++;

            double filteredInput;
            if (sampleCount >= 3) {
                double[] active = Arrays.copyOf(dataBuffer, sampleCount);
                Arrays.sort(active);
                filteredInput = active[sampleCount / 2];
            } else {
                filteredInput = rawVal;
            }

            if (sampleCount == 1) {
                filteredValue = filteredInput;
            } else {
                double alpha = EMA_ALPHA_NORMAL;

                double diffNow = filteredInput - calibrationOffset;
                double diffPrev = filteredValue - calibrationOffset;

                boolean polarityFlip =
                        (diffNow > 0 && diffPrev < 0) ||
                                (diffNow < 0 && diffPrev > 0);

                boolean shockDetected =
                        hasLastRaw && Math.abs(rawVal - lastRawValue) >= SHOCK_THRESHOLD;

                if (polarityFlip || shockDetected) {
                    alpha = EMA_ALPHA_FAST;
                }

                filteredValue = (alpha * filteredInput) + ((1.0 - alpha) * filteredValue);
            }

            lastRawValue = rawVal;
            hasLastRaw = true;

            if ("Automatic".equalsIgnoreCase(scanMode) && !isPaused && bleReady) {
                processAndStep(rawVal);
                return;
            }

            if (isProcessing) {
                cancelTimeout();
                processAndStep(rawVal);
                isProcessing = false;

                setNextStepButtonState(
                        getString(R.string.btn_next_step),
                        true,
                        -1
                );
            }

        } catch (Exception e) {
            Log.e(TAG, "Parse error: " + e.getMessage(), e);
        }
    }

    private void setupScanModeLogic() {
        if (btnNextStep == null) return;

        btnNextStep.setOnClickListener(v -> {
            if (isScanFinished || BluetoothMenuActivity.bleService == null || isProcessing || !bleReady) {
                return;
            }

            if ("Automatic".equalsIgnoreCase(scanMode)) {
                handleAutomaticButtonClick();
            } else {
                startManualStep();
            }
        });

        if ("Automatic".equalsIgnoreCase(scanMode)) {
            setNextStepButtonState(
                    getString(R.string.btn_start),
                    true,
                    Color.parseColor("#2ECC71")
            );
        }
    }

    private void startManualStep() {
        if (!bleReady) {
            Toast.makeText(this, getString(R.string.error_no_ble), Toast.LENGTH_SHORT).show();
            return;
        }

        isProcessing = true;

        if (BluetoothMenuActivity.bleService != null) {
            try {
                BluetoothMenuActivity.bleService.sendData("S");
            } catch (Exception e) {
                Log.e(TAG, "Manual step command send error", e);
            }
        }

        setNextStepButtonState(
                getString(R.string.btn_reading),
                false,
                Color.LTGRAY
        );

        cancelTimeout();
        timeoutRunnable = () -> {
            if (!isProcessing) return;

            isProcessing = false;
            setNextStepButtonState(
                    getString(R.string.btn_retry),
                    true,
                    -1
            );
            Log.w(TAG, "Read timeout");
        };
        mainHandler.postDelayed(timeoutRunnable, TIMEOUT_MS);
    }

    private void handleAutomaticButtonClick() {
        if (!bleReady) {
            Toast.makeText(this, getString(R.string.error_no_ble), Toast.LENGTH_SHORT).show();
            return;
        }

        if (!isPaused) {
            isPaused = true;

            if (BluetoothMenuActivity.bleService != null) {
                try {
                    BluetoothMenuActivity.bleService.sendData("AUTO_OFF");
                } catch (Exception e) {
                    Log.e(TAG, "AUTO_OFF send error", e);
                }
            }

            autoModeRequested = false;

            setNextStepButtonState(
                    getString(R.string.btn_start),
                    true,
                    Color.parseColor("#2ECC71")
            );
            return;
        }

        isPaused = false;

        if (BluetoothMenuActivity.bleService != null) {
            try {
                BluetoothMenuActivity.bleService.sendData("AUTO_ON");
                autoModeRequested = true;
            } catch (Exception e) {
                Log.e(TAG, "AUTO_ON send error", e);
            }
        }

        setNextStepButtonState(
                getString(R.string.btn_pause),
                true,
                Color.parseColor("#E74C3C")
        );
    }

    private void processAndStep(double rawValue) {
        if (currentStep >= totalSteps || isScanFinished) return;

        double hybridValue = (0.65 * filteredValue) + (0.35 * rawValue);

        SignalInterpreter.Result result =
                signalInterpreter.evaluate(hybridValue, calibrationOffset);

        lastResult = result;
        float finalVal = signalInterpreter.toGridValue(result);

        Log.d(TAG,
                "RAW=" + rawValue +
                        " FILT=" + filteredValue +
                        " HYB=" + hybridValue +
                        " OFF=" + calibrationOffset +
                        " DIFF=" + result.diff +
                        " SCORE=" + result.signedScore +
                        " TYPE=" + result.type);

        handleDataStep(finalVal);
    }

    private void handleDataStep(float value) {
        updateCell(currentRow, currentCol, value);

        currentStep++;
        updateProgressBar();

        if (currentStep >= totalSteps) {
            onScanCompleted();
        } else {
            calculateNextCoordinates();
        }
    }

    public void updateCell(int row, int col, float value) {
        if (row < 0 || row >= height || col < 0 || col >= width) return;

        float clamped = Math.max(-100f, Math.min(100f, value));
        gridData[row][col] = clamped;

        if (customGridView != null) {
            customGridView.setData(row, col, clamped);
        }
    }

    private void calculateNextCoordinates() {
        boolean isZigzag = "Zigzag".equalsIgnoreCase(scanType);
        boolean isStartLeft = "Left".equalsIgnoreCase(startPoint);

        int logicalCol = isStartLeft ? currentCol : (width - 1 - currentCol);
        boolean goingUp = !isZigzag || (logicalCol % 2 == 0);

        if (goingUp) currentRow--;
        else currentRow++;

        if (currentRow < 0 || currentRow >= height) {
            currentCol = isStartLeft ? currentCol + 1 : currentCol - 1;

            if (currentCol < 0 || currentCol >= width) {
                onScanCompleted();
                return;
            }

            currentRow = isZigzag
                    ? (goingUp ? 0 : height - 1)
                    : (height - 1);

            if ("Automatic".equalsIgnoreCase(scanMode)) {
                pauseScanInternally();
            }
        }

        if (customGridView != null) {
            customGridView.setSelectedCell(currentRow, currentCol);
        }
    }

    private void pauseScanInternally() {
        isPaused = true;

        if (BluetoothMenuActivity.bleService != null && bleReady) {
            try {
                BluetoothMenuActivity.bleService.sendData("AUTO_OFF");
            } catch (Exception e) {
                Log.e(TAG, "AUTO_OFF send error", e);
            }
        }

        autoModeRequested = false;

        mainHandler.post(() -> setNextStepButtonState(
                getString(R.string.btn_new_row),
                true,
                Color.parseColor("#F39C12")
        ));
    }

    public void onScanCompleted() {
        if (isScanFinished) return;

        isScanFinished = true;
        isProcessing = false;
        isPaused = false;
        autoModeRequested = false;

        if (BluetoothMenuActivity.bleService != null && bleReady) {
            try {
                BluetoothMenuActivity.bleService.sendData("STOP");
            } catch (Exception e) {
                Log.e(TAG, "STOP send error", e);
            }
        }

        cancelTimeout();
        saveScanToFile();

        runOnUiThread(() -> {
            setNextStepButtonState(
                    getString(R.string.btn_done),
                    false,
                    Color.GRAY
            );

            if (btnView3D != null) {
                btnView3D.setVisibility(View.VISIBLE);
            }

            Toast.makeText(
                    this,
                    getString(R.string.scan_completed),
                    Toast.LENGTH_LONG
            ).show();
        });
    }

    private void saveScanToFile() {
        try {
            ScanDataModel model =
                    new ScanDataModel(width, height, scanType, scanMode, gridData);

            String json = new Gson().toJson(model);

            File scanDir = new File(getExternalFilesDir(null), "scans");
            if (!scanDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                scanDir.mkdirs();
            }

            String fileName = "SCAN_" + new SimpleDateFormat(
                    "yyyyMMdd_HHmmss",
                    Locale.getDefault()
            ).format(new Date()) + ".json";

            try (FileWriter writer = new FileWriter(new File(scanDir, fileName))) {
                writer.write(json);
            }

            Log.d(TAG, "Saved scan file: " + fileName);

        } catch (Exception e) {
            Log.e(TAG, "Save error: " + e.getMessage(), e);
        }
    }

    private void open3DView() {
        try {
            Intent intent = new Intent(this, Grid3DActivity.class);
            intent.putExtra(
                    "SCAN_MODEL",
                    new ScanDataModel(width, height, scanType, scanMode, gridData)
            );
            startActivity(intent);
        } catch (Exception e) {
            Log.e(TAG, "open3DView error", e);
            Toast.makeText(this, "3D görünüm açılamadı", Toast.LENGTH_SHORT).show();
        }
    }

    private void setNextStepButtonState(String text, boolean enabled, int color) {
        if (btnNextStep == null) return;

        btnNextStep.setText(text);
        btnNextStep.setEnabled(enabled);

        if (btnNextStep.getBackground() == null) return;

        if (color == -1) {
            btnNextStep.getBackground().clearColorFilter();
        } else {
            btnNextStep.getBackground().mutate();
            btnNextStep.getBackground().setColorFilter(color, PorterDuff.Mode.SRC_IN);
        }
    }

    private void cancelTimeout() {
        if (timeoutRunnable != null) {
            mainHandler.removeCallbacks(timeoutRunnable);
            timeoutRunnable = null;
        }
    }

    private void updateProgressBar() {
        if (txtProgress == null || totalSteps <= 0) return;

        int pct = (currentStep * 100) / totalSteps;
        txtProgress.setText(String.format(
                Locale.getDefault(),
                getString(R.string.progress_format),
                pct,
                currentStep,
                totalSteps
        ));
    }

    private void renderUiState() {
        if (btnCalibrate != null) {
            btnCalibrate.setEnabled(bleReady && !isScanFinished);
            btnCalibrate.setAlpha((bleReady && !isScanFinished) ? 1f : 0.5f);
        }

        if (btnNextStep != null && !isScanFinished) {
            boolean enabled = bleReady && !isProcessing;
            btnNextStep.setEnabled(enabled);
            btnNextStep.setAlpha(enabled ? 1f : 0.7f);

            if ("Automatic".equalsIgnoreCase(scanMode)) {
                if (!bleReady) {
                    btnNextStep.setText(getString(R.string.btn_start));
                } else if (isPaused) {
                    btnNextStep.setText(getString(R.string.btn_start));
                } else {
                    btnNextStep.setText(getString(R.string.btn_pause));
                }
            }
        }
    }

    public float[][] getGridData() {
        return gridData;
    }

    public int getGridWidth() {
        return width;
    }

    public int getGridHeight() {
        return height;
    }
}