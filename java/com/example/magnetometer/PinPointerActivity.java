package com.example.magnetometer;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.example.magnetometer.core.AudioFeedbackEngine;
import com.example.magnetometer.core.BleWatchdogController;
import com.example.magnetometer.core.SignalBufferProcessor;

public class PinPointerActivity extends BaseActivity {

    private static final String TAG = "PinPointerActivity";

    private static final int BUFFER_SIZE = 11;
    private static final double ALPHA = 0.25;
    private static final double SENSITIVITY_RANGE = 1500.0;
    private static final int DEADZONE = 15;

    private static final long CALIBRATION_DELAY_MS = 300L;
    private static final long CALIBRATION_RETRY_MS = 300L;
    private static final long WATCHDOG_DELAY_CALIBRATION_MS = 180L;
    private static final long WATCHDOG_DELAY_SCAN_MS = 80L;

    private static final int COLOR_ORANGE = Color.parseColor("#FF9100");
    private static final int COLOR_GREEN = Color.parseColor("#39FF14");
    private static final int COLOR_RED_UI = Color.parseColor("#FF1744");
    private static final int COLOR_LIGHT_BLUE = Color.parseColor("#00B0FF");
    private static final int COLOR_DEEP_BLUE = Color.BLUE;
    private static final int COLOR_IDLE_GAUGE = Color.parseColor("#252525");
    private static final int COLOR_CALIBRATED = Color.parseColor("#27AE60");
    private static final int COLOR_TEXT_IDLE = Color.GRAY;

    private TextView txtPointerValue, txtDetectionType;
    private Button btnCalibrate, btnStartPinpointer, btnStopPinpointer;
    private ImageView btnSoundToggle;
    private View vGlowAura;
    private ProgressBar gaugeProgress;

    private boolean isScanning = false;
    private boolean isCalibrating = false;
    private boolean isCalibrated = false;
    private boolean isSoundEnabled = false;
    private boolean bleReady = false;

    private double zeroReference = 0.0;
    private double calibrationValue = 0.0;

    private volatile int lastDisplayedValue = 0;
    private volatile SignalInterpreter.Result lastResult = null;

    private final SignalInterpreter signalInterpreter =
            new SignalInterpreter(DEADZONE, SENSITIVITY_RANGE, 1.3);

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private SignalBufferProcessor signalProcessor;
    private BleWatchdogController watchdogController;
    private AudioFeedbackEngine audioFeedbackEngine;

    private final BluetoothLeService.DataCallback bleCallback =
            new BluetoothLeService.DataCallback() {
                @Override
                public void onDataReceived(String data) {
                    handleIncomingData(data);
                }

                @Override
                public void onStateChanged(BluetoothLeService.StatusSnapshot snapshot) {
                    mainHandler.post(() -> handleBleSnapshot(snapshot));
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
                stopCalibrationWithMessage(getString(R.string.error_no_ble));
                return;
            }

            if (!signalProcessor.isBufferFilled()) {
                Log.d(TAG, "Calibration buffer not filled yet, retrying");
                mainHandler.postDelayed(this, CALIBRATION_RETRY_MS);
                return;
            }

            zeroReference = signalProcessor.getFilteredValue();
            calibrationValue = 0.0;
            isCalibrated = true;
            isCalibrating = false;
            isScanning = false;

            watchdogController.stop();
            setIdleUiAfterCalibration();

            Toast.makeText(
                    PinPointerActivity.this,
                    getString(R.string.calibration_reference, (int) Math.round(zeroReference)),
                    Toast.LENGTH_SHORT
            ).show();

            Log.d(TAG, "Calibration SUCCESS - zeroReference = " + zeroReference);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pin_pointer);

        signalProcessor = new SignalBufferProcessor(BUFFER_SIZE, ALPHA, -50000.0, 50000.0);

        watchdogController = new BleWatchdogController(
                new BleWatchdogController.CommandSender() {
                    @Override
                    public boolean isReady() {
                        return isBleReady();
                    }

                    @Override
                    public void send(String command) throws Exception {
                        if (BluetoothMenuActivity.bleService != null) {
                            BluetoothMenuActivity.bleService.sendData(command);
                        }
                    }
                },
                new BleWatchdogController.ModeProvider() {
                    @Override
                    public boolean shouldRun() {
                        return isCalibrating || isScanning;
                    }

                    @Override
                    public long nextDelayMs() {
                        return isCalibrating
                                ? WATCHDOG_DELAY_CALIBRATION_MS
                                : WATCHDOG_DELAY_SCAN_MS;
                    }
                },
                "S"
        );

        audioFeedbackEngine = new AudioFeedbackEngine(new AudioFeedbackEngine.AudioStateProvider() {
            @Override
            public boolean shouldPlay() {
                return isScanning && isCalibrated && isSoundEnabled && lastResult != null;
            }

            @Override
            public int currentSignedValue() {
                return lastDisplayedValue;
            }
        });

        initUI();
        setupButtons();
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
                if (!bleReady) {
                    setDisconnectedUi();
                }
            }
        } else {
            bleReady = false;
            setDisconnectedUi();
        }

        updateSoundUi();
        audioFeedbackEngine.start();
        renderUiState();
    }

    @Override
    protected void onPause() {
        super.onPause();

        if (BluetoothMenuActivity.bleService != null) {
            BluetoothMenuActivity.bleService.setCallback(null);
        }

        watchdogController.stop();
        mainHandler.removeCallbacks(calibrationCheckRunnable);
        audioFeedbackEngine.stop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        isScanning = false;
        isCalibrating = false;
        watchdogController.stop();
        mainHandler.removeCallbacksAndMessages(null);
        audioFeedbackEngine.stop();
    }

    private void initUI() {
        txtPointerValue = findViewById(R.id.txtPointerValue);
        txtDetectionType = findViewById(R.id.txtDetectionType);
        btnCalibrate = findViewById(R.id.btnCalibrate);
        btnStartPinpointer = findViewById(R.id.btnStartPinpointer);
        btnStopPinpointer = findViewById(R.id.btnStopPinpointer);
        btnSoundToggle = findViewById(R.id.btn_sound_toggle);
        vGlowAura = findViewById(R.id.vGlowAura);
        gaugeProgress = findViewById(R.id.gaugeProgress);

        resetVisualReadings();
        setInitialButtonsState();
        updateSoundUi();
    }

    private void setupButtons() {
        btnSoundToggle.setOnClickListener(v -> {
            isSoundEnabled = !isSoundEnabled;
            updateSoundUi();
        });

        btnCalibrate.setOnClickListener(v -> startCalibration());
        btnStartPinpointer.setOnClickListener(v -> startScanning());
        btnStopPinpointer.setOnClickListener(v -> stopScanningAndResetUi());
    }

    private boolean isBleReady() {
        return bleReady
                && BluetoothMenuActivity.bleService != null
                && BluetoothMenuActivity.bleService.isConnected();
    }

    private void handleBleSnapshot(BluetoothLeService.StatusSnapshot snapshot) {
        if (snapshot == null) {
            bleReady = false;
            setDisconnectedUi();
            renderUiState();
            return;
        }

        switch (snapshot.state) {
            case READY:
                bleReady = true;
                if (isCalibrated && !isScanning && !isCalibrating) {
                    setIdleUiAfterCalibration();
                } else if (!isCalibrated && !isCalibrating && !isScanning) {
                    setInitialButtonsState();
                }
                break;

            case CONNECTING:
            case DISCOVERING_SERVICES:
            case ENABLING_NOTIFICATIONS:
            case REQUESTING_MTU:
            case RECONNECTING:
                bleReady = false;
                isScanning = false;
                isCalibrating = false;
                watchdogController.stop();
                mainHandler.removeCallbacks(calibrationCheckRunnable);
                txtDetectionType.setText(snapshot.message);
                txtDetectionType.setTextColor(COLOR_TEXT_IDLE);
                renderUiState();
                break;

            case DISCONNECTED:
            case ERROR:
            default:
                bleReady = false;
                isScanning = false;
                isCalibrating = false;
                watchdogController.stop();
                mainHandler.removeCallbacks(calibrationCheckRunnable);
                setDisconnectedUi();
                break;
        }

        renderUiState();
    }

    private void updateSoundUi() {
        if (btnSoundToggle == null) return;

        if (isSoundEnabled) {
            btnSoundToggle.setImageResource(R.drawable.ic_volume_on);
            btnSoundToggle.setAlpha(1.0f);
            btnSoundToggle.setColorFilter(Color.WHITE);
            btnSoundToggle.setContentDescription("Ses açık");
        } else {
            btnSoundToggle.setImageResource(R.drawable.ic_volume_off);
            btnSoundToggle.setAlpha(0.45f);
            btnSoundToggle.setColorFilter(Color.WHITE);
            btnSoundToggle.setContentDescription("Ses kapalı");
        }
    }

    private void setInitialButtonsState() {
        txtDetectionType.setText(getString(R.string.status_ready));
        txtDetectionType.setTextColor(COLOR_TEXT_IDLE);

        btnCalibrate.setEnabled(true);
        btnCalibrate.setAlpha(1.0f);
        btnCalibrate.setBackgroundTintList(ColorStateList.valueOf(COLOR_ORANGE));

        btnStartPinpointer.setEnabled(false);
        btnStartPinpointer.setAlpha(0.4f);
        btnStartPinpointer.setBackgroundTintList(ColorStateList.valueOf(COLOR_IDLE_GAUGE));

        btnStopPinpointer.setEnabled(false);
        btnStopPinpointer.setAlpha(0.4f);
        btnStopPinpointer.setBackgroundTintList(ColorStateList.valueOf(COLOR_IDLE_GAUGE));
    }

    private void resetVisualReadings() {
        txtPointerValue.setText("0");
        gaugeProgress.setProgress(0);
        gaugeProgress.setProgressTintList(ColorStateList.valueOf(Color.WHITE));
        vGlowAura.setAlpha(0f);
    }

    private void setIdleUiAfterCalibration() {
        resetVisualReadings();

        txtDetectionType.setText(getString(R.string.status_ready));
        txtDetectionType.setTextColor(COLOR_TEXT_IDLE);

        btnCalibrate.setEnabled(true);
        btnCalibrate.setAlpha(1.0f);
        btnCalibrate.setBackgroundTintList(ColorStateList.valueOf(COLOR_CALIBRATED));

        btnStartPinpointer.setEnabled(true);
        btnStartPinpointer.setAlpha(1.0f);
        btnStartPinpointer.setBackgroundTintList(ColorStateList.valueOf(COLOR_GREEN));

        btnStopPinpointer.setEnabled(false);
        btnStopPinpointer.setAlpha(0.4f);
        btnStopPinpointer.setBackgroundTintList(ColorStateList.valueOf(COLOR_IDLE_GAUGE));
    }

    private void setDisconnectedUi() {
        resetVisualReadings();

        txtDetectionType.setText(getString(R.string.status_disconnected));
        txtDetectionType.setTextColor(COLOR_TEXT_IDLE);

        btnCalibrate.setEnabled(false);
        btnCalibrate.setAlpha(0.4f);
        btnCalibrate.setBackgroundTintList(ColorStateList.valueOf(COLOR_IDLE_GAUGE));

        btnStartPinpointer.setEnabled(false);
        btnStartPinpointer.setAlpha(0.4f);
        btnStartPinpointer.setBackgroundTintList(ColorStateList.valueOf(COLOR_IDLE_GAUGE));

        btnStopPinpointer.setEnabled(false);
        btnStopPinpointer.setAlpha(0.4f);
        btnStopPinpointer.setBackgroundTintList(ColorStateList.valueOf(COLOR_IDLE_GAUGE));
    }

    private void setScanningUi() {
        resetVisualReadings();

        txtDetectionType.setText(getString(R.string.status_scanning_pin));
        txtDetectionType.setTextColor(Color.WHITE);

        btnCalibrate.setEnabled(false);
        btnCalibrate.setAlpha(0.4f);
        btnCalibrate.setBackgroundTintList(ColorStateList.valueOf(COLOR_IDLE_GAUGE));

        btnStartPinpointer.setEnabled(false);
        btnStartPinpointer.setAlpha(0.4f);
        btnStartPinpointer.setBackgroundTintList(ColorStateList.valueOf(COLOR_GREEN));

        btnStopPinpointer.setEnabled(true);
        btnStopPinpointer.setAlpha(1.0f);
        btnStopPinpointer.setBackgroundTintList(ColorStateList.valueOf(COLOR_RED_UI));
    }

    private void setCalibratingUi() {
        resetVisualReadings();

        txtDetectionType.setText(getString(R.string.calibration_waiting));
        txtDetectionType.setTextColor(COLOR_ORANGE);

        btnCalibrate.setEnabled(false);
        btnCalibrate.setAlpha(0.6f);
        btnCalibrate.setBackgroundTintList(ColorStateList.valueOf(COLOR_ORANGE));

        btnStartPinpointer.setEnabled(false);
        btnStartPinpointer.setAlpha(0.4f);
        btnStartPinpointer.setBackgroundTintList(ColorStateList.valueOf(COLOR_IDLE_GAUGE));

        btnStopPinpointer.setEnabled(false);
        btnStopPinpointer.setAlpha(0.4f);
        btnStopPinpointer.setBackgroundTintList(ColorStateList.valueOf(COLOR_IDLE_GAUGE));
    }

    private void startCalibration() {
        if (!isBleReady()) {
            Toast.makeText(this, getString(R.string.error_no_ble), Toast.LENGTH_SHORT).show();
            setDisconnectedUi();
            return;
        }

        if (isCalibrating) return;

        isScanning = false;
        isCalibrating = true;
        isCalibrated = false;

        zeroReference = 0.0;
        calibrationValue = 0.0;
        lastDisplayedValue = 0;
        lastResult = null;
        signalProcessor.reset(0.0);

        setCalibratingUi();

        watchdogController.stop();
        mainHandler.removeCallbacks(calibrationCheckRunnable);
        watchdogController.start();
        mainHandler.postDelayed(calibrationCheckRunnable, CALIBRATION_DELAY_MS);

        renderUiState();
    }

    private void startScanning() {
        if (!isBleReady()) {
            Toast.makeText(this, getString(R.string.error_no_ble), Toast.LENGTH_SHORT).show();
            setDisconnectedUi();
            return;
        }

        if (!isCalibrated) {
            Toast.makeText(this, getString(R.string.toast_not_calibrated), Toast.LENGTH_SHORT).show();
            return;
        }

        isScanning = true;
        isCalibrating = false;

        lastDisplayedValue = 0;
        lastResult = null;
        signalProcessor.reset(zeroReference);

        setScanningUi();

        mainHandler.removeCallbacks(calibrationCheckRunnable);
        watchdogController.stop();
        watchdogController.start();

        renderUiState();
    }

    private void stopCalibrationWithMessage(String message) {
        isCalibrating = false;
        isScanning = false;

        watchdogController.stop();
        mainHandler.removeCallbacks(calibrationCheckRunnable);

        setDisconnectedUi();
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();

        renderUiState();
    }

    private void handleIncomingData(String line) {
        SignalBufferProcessor.ProcessResult processed = signalProcessor.processLine(line);
        if (!processed.valid) return;

        if (isCalibrating) {
            return;
        }

        if (!isScanning) {
            return;
        }

        double diff = processed.filteredValue - zeroReference;

        SignalInterpreter.Result result =
                signalInterpreter.evaluate(diff, calibrationValue);

        lastResult = result;
        lastDisplayedValue = result.signedScore;

        mainHandler.post(() -> updateUI(result));
    }

    private void updateUI(SignalInterpreter.Result result) {
        if (result == null) return;

        int val = result.signedScore;
        int abs = result.absScore;

        txtPointerValue.setText(String.valueOf(val));
        gaugeProgress.setProgress(abs);
        updateDynamicColors(result);

        if (result.isStable) {
            txtDetectionType.setText(getString(R.string.indicator_stable));
            txtDetectionType.setTextColor(COLOR_GREEN);
        } else if (result.isMetal) {
            txtDetectionType.setText(getString(R.string.indicator_metal));
            txtDetectionType.setTextColor(COLOR_RED_UI);
        } else if (result.isCavity) {
            txtDetectionType.setText(getString(R.string.indicator_cavity));
            txtDetectionType.setTextColor(COLOR_LIGHT_BLUE);
        } else {
            txtDetectionType.setText(getString(R.string.indicator_unknown));
            txtDetectionType.setTextColor(Color.WHITE);
        }
    }

    private void updateDynamicColors(SignalInterpreter.Result result) {
        float intensity = Math.min(result.absScore / 100.0f, 1.0f);
        int color;

        if (result.isStable) {
            color = Color.WHITE;
            vGlowAura.setAlpha(0f);
        } else if (result.isMetal) {
            color = interpolate3(COLOR_IDLE_GAUGE, COLOR_ORANGE, COLOR_RED_UI, intensity);
            vGlowAura.setAlpha(Math.min(intensity * 0.8f, 0.8f));
            vGlowAura.setBackgroundTintList(ColorStateList.valueOf(COLOR_RED_UI));
        } else if (result.isCavity) {
            color = interpolate3(COLOR_IDLE_GAUGE, COLOR_LIGHT_BLUE, COLOR_DEEP_BLUE, intensity);
            vGlowAura.setAlpha(Math.min(intensity * 0.8f, 0.8f));
            vGlowAura.setBackgroundTintList(ColorStateList.valueOf(COLOR_LIGHT_BLUE));
        } else {
            color = Color.WHITE;
            vGlowAura.setAlpha(0f);
        }

        gaugeProgress.setProgressTintList(ColorStateList.valueOf(color));
    }

    private void stopScanningAndResetUi() {
        isScanning = false;
        isCalibrating = false;

        watchdogController.stop();
        mainHandler.removeCallbacks(calibrationCheckRunnable);

        if (isBleReady()) {
            try {
                BluetoothMenuActivity.bleService.sendData("STOP");
            } catch (Exception e) {
                Log.e(TAG, "STOP send error", e);
            }
        }

        lastDisplayedValue = 0;
        lastResult = null;

        if (isCalibrated) {
            setIdleUiAfterCalibration();
        } else {
            setInitialButtonsState();
            resetVisualReadings();
        }

        renderUiState();
    }

    private int interpolate3(int c1, int c2, int c3, float f) {
        return f < 0.5f
                ? lerpColor(c1, c2, f * 2f)
                : lerpColor(c2, c3, (f - 0.5f) * 2f);
    }

    private int lerpColor(int a, int b, float f) {
        return Color.rgb(
                clamp((int) (Color.red(a) + (Color.red(b) - Color.red(a)) * f)),
                clamp((int) (Color.green(a) + (Color.green(b) - Color.green(a)) * f)),
                clamp((int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f))
        );
    }

    private int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private void renderUiState() {
        if (!bleReady) {
            setDisconnectedUi();
            return;
        }

        if (isCalibrating) {
            return;
        }

        if (isScanning) {
            return;
        }

        if (isCalibrated) {
            setIdleUiAfterCalibration();
        } else {
            setInitialButtonsState();
        }
    }
}