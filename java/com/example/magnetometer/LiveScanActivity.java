package com.example.magnetometer;

import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import com.example.magnetometer.core.AudioFeedbackEngine;
import com.example.magnetometer.core.BleWatchdogController;
import com.example.magnetometer.core.SignalBufferProcessor;

public class LiveScanActivity extends BaseActivity {

    private static final String TAG = "LiveScanActivity";

    private static final int BUFFER_SIZE = 11;
    private static final double ALPHA = 0.25;
    private static final double SENSITIVITY_MAX = 1500.0;
    private static final int THRESHOLD = 15;

    private static final int BITMAP_WIDTH = 300;
    private static final int BITMAP_HEIGHT = 500;
    private static final int STRIP_HEIGHT = 3;

    private static final int COLOR_ORANGE = Color.parseColor("#FF9100");
    private static final int COLOR_GREEN = Color.parseColor("#39FF14");
    private static final int COLOR_RED = Color.parseColor("#FF3131");
    private static final int COLOR_CAVITY = Color.parseColor("#00FFFF");
    private static final int COLOR_NEUTRAL = Color.WHITE;

    private static final long CALIBRATION_DELAY_MS = 300L;
    private static final long CALIBRATION_RETRY_MS = 300L;
    private static final long WATCHDOG_DELAY_CALIBRATION_MS = 160L;
    private static final long WATCHDOG_DELAY_SCAN_MS = 80L;

    private ImageView waterfallImageView;
    private TextView tvValue, tvStatus, tvStableIndicator;
    private Button btnStart, btnStop, btnCalibrate;
    private ImageView btnLiveSoundToggle;

    private Bitmap waterfallBitmap;
    private Canvas waterfallCanvas;
    private final Paint waterfallPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect waterfallSrcRect = new Rect();
    private final Rect waterfallDstRect = new Rect();

    private boolean isCalibrating = false;
    private boolean running = false;
    private boolean isLiveSoundEnabled = false;
    private boolean isCalibrated = false;
    private boolean autoOnSent = false;
    private boolean bleReady = false;

    private double zeroReference = 0.0;

    private volatile int lastDisplayedValue = 0;
    private volatile SignalInterpreter.Result lastResult = null;

    private final SignalInterpreter signalInterpreter =
            new SignalInterpreter(THRESHOLD, SENSITIVITY_MAX, 1.3);

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private SignalBufferProcessor signalProcessor;
    private BleWatchdogController watchdogController;
    private AudioFeedbackEngine audioFeedbackEngine;

    private final BluetoothLeService.DataCallback bleCallback =
            new BluetoothLeService.DataCallback() {
                @Override
                public void onDataReceived(String data) {
                    processData(data);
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
                stopCalibrationWithMessage("BLE bağlı değil");
                return;
            }

            if (!signalProcessor.isBufferFilled()) {
                Log.d(TAG, "Buffer not filled yet, retrying calibration check");
                mainHandler.postDelayed(this, CALIBRATION_RETRY_MS);
                return;
            }

            zeroReference = signalProcessor.getFilteredValue();
            isCalibrated = true;
            isCalibrating = false;
            running = false;
            autoOnSent = false;

            watchdogController.stop();

            btnStart.setEnabled(true);
            btnStop.setEnabled(false);
            btnCalibrate.setEnabled(true);

            setButtonColors(COLOR_ORANGE, COLOR_GREEN, COLOR_ORANGE);

            tvStatus.setText(getString(R.string.status_ready));
            tvValue.setText("0");
            tvStableIndicator.setText(getString(R.string.indicator_stable));
            tvStableIndicator.setTextColor(COLOR_NEUTRAL);
            clearWaterfall();

            Toast.makeText(
                    LiveScanActivity.this,
                    getString(R.string.calibration_reference, (int) Math.round(zeroReference)),
                    Toast.LENGTH_SHORT
            ).show();

            Log.d(TAG, "Calibration SUCCESS - zeroReference = " + zeroReference);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_live_scan);

        signalProcessor = new SignalBufferProcessor(BUFFER_SIZE, ALPHA, -200000.0, 200000.0);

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
                        return isCalibrating || (running && !autoOnSent);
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
                return running && isCalibrated && isLiveSoundEnabled && lastResult != null;
            }

            @Override
            public int currentSignedValue() {
                return lastDisplayedValue;
            }
        });

        initUI();
        initWaterfall();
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
                tvStatus.setText(
                        bleReady
                                ? getString(R.string.status_connected)
                                : getString(R.string.status_disconnected)
                );
            }
        } else {
            bleReady = false;
            tvStatus.setText(getString(R.string.status_disconnected));
        }

        updateLiveSoundUi();
        audioFeedbackEngine.start();
        renderUiState();
    }

    @Override
    protected void onPause() {
        super.onPause();

        if (BluetoothMenuActivity.bleService != null) {
            BluetoothMenuActivity.bleService.setCallback(null);

            if (autoOnSent && BluetoothMenuActivity.bleService.isConnected()) {
                try {
                    BluetoothMenuActivity.bleService.sendData("AUTO_OFF");
                } catch (Exception e) {
                    Log.e(TAG, "AUTO_OFF send error", e);
                }
            }
        }

        autoOnSent = false;
        watchdogController.stop();
        mainHandler.removeCallbacks(calibrationCheckRunnable);
        audioFeedbackEngine.stop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        running = false;
        isCalibrating = false;
        autoOnSent = false;

        watchdogController.stop();
        mainHandler.removeCallbacksAndMessages(null);
        audioFeedbackEngine.stop();
        recycleWaterfallBitmap();
    }

    private void initUI() {
        waterfallImageView = findViewById(R.id.waterfallImageView);
        tvValue = findViewById(R.id.tvValue);
        tvStatus = findViewById(R.id.tvStatus);
        tvStableIndicator = findViewById(R.id.tvStableIndicator);
        btnStart = findViewById(R.id.btnStart);
        btnStop = findViewById(R.id.btnStop);
        btnCalibrate = findViewById(R.id.btnCalibrate);
        btnLiveSoundToggle = findViewById(R.id.btn_live_sound_toggle);

        btnStart.setEnabled(false);
        btnStop.setEnabled(false);
        btnCalibrate.setEnabled(true);

        setButtonColors(COLOR_ORANGE, COLOR_ORANGE, COLOR_ORANGE);

        btnCalibrate.setOnClickListener(v -> startCalibrateSequence());
        btnStart.setOnClickListener(v -> startScan());
        btnStop.setOnClickListener(v -> stopScan());
        btnLiveSoundToggle.setOnClickListener(v -> {
            isLiveSoundEnabled = !isLiveSoundEnabled;
            updateLiveSoundUi();
        });

        updateLiveSoundUi();
    }

    private void updateLiveSoundUi() {
        if (btnLiveSoundToggle == null) return;

        if (isLiveSoundEnabled) {
            btnLiveSoundToggle.setImageResource(R.drawable.ic_volume_on);
            btnLiveSoundToggle.setAlpha(1.0f);
            btnLiveSoundToggle.setContentDescription("Canlı ses açık");
        } else {
            btnLiveSoundToggle.setImageResource(R.drawable.ic_volume_off);
            btnLiveSoundToggle.setAlpha(0.45f);
            btnLiveSoundToggle.setContentDescription("Canlı ses kapalı");
        }
    }

    private void initWaterfall() {
        recycleWaterfallBitmap();
        waterfallBitmap = Bitmap.createBitmap(BITMAP_WIDTH, BITMAP_HEIGHT, Bitmap.Config.ARGB_8888);
        waterfallCanvas = new Canvas(waterfallBitmap);
        waterfallCanvas.drawColor(Color.BLACK);
        waterfallImageView.setScaleType(ImageView.ScaleType.FIT_XY);
        waterfallImageView.setImageBitmap(waterfallBitmap);
    }

    private void recycleWaterfallBitmap() {
        if (waterfallBitmap != null && !waterfallBitmap.isRecycled()) {
            waterfallBitmap.recycle();
        }
        waterfallBitmap = null;
        waterfallCanvas = null;
    }

    private void clearWaterfall() {
        if (waterfallCanvas != null) {
            waterfallCanvas.drawColor(Color.BLACK);
            waterfallImageView.invalidate();
        }
    }

    private boolean isBleReady() {
        return bleReady
                && BluetoothMenuActivity.bleService != null
                && BluetoothMenuActivity.bleService.isConnected();
    }

    private void handleBleSnapshot(BluetoothLeService.StatusSnapshot snapshot) {
        if (snapshot == null) {
            bleReady = false;
            tvStatus.setText(getString(R.string.status_disconnected));
            renderUiState();
            return;
        }

        switch (snapshot.state) {
            case READY:
                bleReady = true;
                tvStatus.setText(getString(R.string.status_connected));
                break;

            case CONNECTING:
            case DISCOVERING_SERVICES:
            case ENABLING_NOTIFICATIONS:
            case REQUESTING_MTU:
            case RECONNECTING:
                bleReady = false;
                tvStatus.setText(snapshot.message);
                break;

            case DISCONNECTED:
            case ERROR:
            default:
                bleReady = false;
                autoOnSent = false;
                running = false;
                isCalibrating = false;
                watchdogController.stop();
                mainHandler.removeCallbacks(calibrationCheckRunnable);
                tvStatus.setText(getString(R.string.status_disconnected));
                break;
        }

        renderUiState();
    }

    private void stopCalibrationWithMessage(String message) {
        isCalibrating = false;
        running = false;
        autoOnSent = false;

        watchdogController.stop();
        mainHandler.removeCallbacks(calibrationCheckRunnable);

        btnCalibrate.setEnabled(true);
        btnStart.setEnabled(false);
        btnStop.setEnabled(false);

        tvStatus.setText(getString(R.string.status_disconnected));
        Toast.makeText(LiveScanActivity.this, message, Toast.LENGTH_SHORT).show();

        renderUiState();
    }

    private void startCalibrateSequence() {
        if (!isBleReady()) {
            Toast.makeText(this, "BLE bağlı değil", Toast.LENGTH_SHORT).show();
            tvStatus.setText(getString(R.string.status_disconnected));
            return;
        }

        if (isCalibrating) return;

        running = false;
        isCalibrating = true;
        isCalibrated = false;
        autoOnSent = false;

        zeroReference = 0.0;
        lastDisplayedValue = 0;
        lastResult = null;
        signalProcessor.reset(0.0);

        btnStart.setEnabled(false);
        btnStop.setEnabled(false);
        btnCalibrate.setEnabled(false);

        setButtonColors(COLOR_ORANGE, COLOR_ORANGE, COLOR_ORANGE);

        tvStatus.setText("Calibrating...");
        tvValue.setText("0");
        tvStableIndicator.setText("Reading...");
        tvStableIndicator.setTextColor(COLOR_ORANGE);
        clearWaterfall();

        watchdogController.stop();
        mainHandler.removeCallbacks(calibrationCheckRunnable);

        watchdogController.start();
        mainHandler.postDelayed(calibrationCheckRunnable, CALIBRATION_DELAY_MS);
        renderUiState();
    }

    private void startScan() {
        if (!isBleReady()) {
            Toast.makeText(this, "BLE bağlı değil", Toast.LENGTH_SHORT).show();
            tvStatus.setText(getString(R.string.status_disconnected));
            return;
        }

        if (!isCalibrated) {
            Toast.makeText(this, getString(R.string.toast_not_calibrated), Toast.LENGTH_SHORT).show();
            return;
        }

        running = true;
        isCalibrating = false;
        autoOnSent = false;

        lastDisplayedValue = 0;
        lastResult = null;
        signalProcessor.reset(zeroReference);

        clearWaterfall();
        tvValue.setText("0");
        tvStatus.setText(getString(R.string.status_scan_active));
        tvStableIndicator.setText(getString(R.string.indicator_stable));
        tvStableIndicator.setTextColor(COLOR_NEUTRAL);

        setButtonColors(COLOR_ORANGE, COLOR_GREEN, COLOR_RED);
        btnStart.setEnabled(false);
        btnStop.setEnabled(true);
        btnCalibrate.setEnabled(false);

        mainHandler.removeCallbacks(calibrationCheckRunnable);
        watchdogController.stop();

        try {
            BluetoothMenuActivity.bleService.sendData("AUTO_ON");
            autoOnSent = true;
        } catch (Exception e) {
            Log.e(TAG, "AUTO_ON send error", e);
            Toast.makeText(this, "Start komutu gönderilemedi", Toast.LENGTH_SHORT).show();
            autoOnSent = false;
        }

        watchdogController.start();
        renderUiState();
    }

    private void stopScan() {
        running = false;
        isCalibrating = false;
        autoOnSent = false;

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

        tvStatus.setText(getString(R.string.status_stopped));
        tvValue.setText("0");
        tvStableIndicator.setText(getString(R.string.indicator_stable));
        tvStableIndicator.setTextColor(COLOR_NEUTRAL);

        setButtonColors(COLOR_ORANGE, COLOR_ORANGE, COLOR_ORANGE);
        btnStart.setEnabled(isCalibrated && bleReady);
        btnStop.setEnabled(false);
        btnCalibrate.setEnabled(bleReady);

        renderUiState();
    }

    private void processData(String line) {
        SignalBufferProcessor.ProcessResult processed = signalProcessor.processLine(line);
        if (!processed.valid) return;

        if (isCalibrating) {
            return;
        }

        if (!running) {
            return;
        }

        double diff = processed.filteredValue - zeroReference;
        SignalInterpreter.Result result = signalInterpreter.evaluate(diff, 0.0);

        lastResult = result;
        lastDisplayedValue = result.signedScore;

        mainHandler.post(() -> updateUIElements(result));
    }

    private void updateUIElements(SignalInterpreter.Result result) {
        if (result == null) return;

        tvValue.setText(String.valueOf(result.signedScore));
        drawWaterfallStep(signalInterpreter.toJetColor(result.pct));

        if (result.isStable) {
            tvStableIndicator.setText(getString(R.string.indicator_stable));
            tvStableIndicator.setTextColor(COLOR_NEUTRAL);
        } else if (result.isMetal) {
            tvStableIndicator.setText(getString(R.string.indicator_metal));
            tvStableIndicator.setTextColor(COLOR_RED);
        } else if (result.isCavity) {
            tvStableIndicator.setText(getString(R.string.indicator_cavity));
            tvStableIndicator.setTextColor(COLOR_CAVITY);
        } else {
            tvStableIndicator.setText(getString(R.string.indicator_unknown));
            tvStableIndicator.setTextColor(COLOR_NEUTRAL);
        }
    }

    private void drawWaterfallStep(int color) {
        if (waterfallBitmap == null || waterfallCanvas == null) return;

        waterfallSrcRect.set(0, 0, BITMAP_WIDTH, BITMAP_HEIGHT - STRIP_HEIGHT);
        waterfallDstRect.set(0, STRIP_HEIGHT, BITMAP_WIDTH, BITMAP_HEIGHT);

        waterfallCanvas.drawBitmap(waterfallBitmap, waterfallSrcRect, waterfallDstRect, null);

        waterfallPaint.setStyle(Paint.Style.FILL);
        waterfallPaint.setColor(color);
        waterfallCanvas.drawRect(0, 0, BITMAP_WIDTH, STRIP_HEIGHT, waterfallPaint);

        waterfallImageView.invalidate();
    }

    private void setButtonColors(int cal, int start, int stop) {
        btnCalibrate.setBackgroundTintList(ColorStateList.valueOf(cal));
        btnStart.setBackgroundTintList(ColorStateList.valueOf(start));
        btnStop.setBackgroundTintList(ColorStateList.valueOf(stop));
    }

    private void renderUiState() {
        if (btnCalibrate != null) {
            btnCalibrate.setEnabled(bleReady && !running && !isCalibrating);
            btnCalibrate.setAlpha((bleReady && !running && !isCalibrating) ? 1f : 0.5f);
        }

        if (btnStart != null) {
            boolean canStart = bleReady && isCalibrated && !running && !isCalibrating;
            btnStart.setEnabled(canStart);
            btnStart.setAlpha(canStart ? 1f : 0.5f);
        }

        if (btnStop != null) {
            btnStop.setEnabled(running);
            btnStop.setAlpha(running ? 1f : 0.5f);
        }
    }
}