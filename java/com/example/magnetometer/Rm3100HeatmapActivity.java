package com.example.magnetometer;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.camera.core.CameraSelector;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;

public class Rm3100HeatmapActivity extends BaseActivity {

    private static final int CAMERA_REQ_CODE = 1101;
    private static final int MAX_GRID_SIZE = 20;

    public static final String EXTRA_RM3100_PROTOCOL = "com.example.magnetometer.EXTRA_RM3100_PROTOCOL";
    public static final String EXTRA_RM3100_MODE = "com.example.magnetometer.EXTRA_RM3100_MODE";

    private PreviewView previewView;
    private GridOverlayView gridOverlay;
    private TextView txtStatus;
    private TextView txtProgress;
    private TextView txtSensorValue;
    private Button btnStart;
    private Button btnStop;
    private Button btnNext;
    private Button btnCalibrate;
    private EditText etRows;
    private EditText etCols;

    private ProcessCameraProvider cameraProvider;

    private int gridRows = 5;
    private int gridCols = 5;
    private int currentCell = 0;

    private boolean bleReady = false;
    private boolean autoModeRequested = false;
    private boolean isCalibrated = false;

    private double lastScalarValue = 0.0;
    private double baselineValue = 0.0;

    private enum ScanState {
        IDLE,
        SCANNING,
        STOPPED,
        COMPLETED
    }

    private ScanState scanState = ScanState.IDLE;

    private final BluetoothLeService.DataCallback bleCallback = new BluetoothLeService.DataCallback() {
        @Override
        public void onDataReceived(String line) {
            runOnUiThread(() -> parseBleData(line));
        }

        @Override
        public void onStateChanged(BluetoothLeService.StatusSnapshot snapshot) {
            runOnUiThread(() -> handleBleSnapshot(snapshot));
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_rm3100_heatmap);

        previewView = findViewById(R.id.cameraPreview);
        gridOverlay = findViewById(R.id.gridOverlay);
        txtStatus = findViewById(R.id.txtStatus);
        txtProgress = findViewById(R.id.txtProgress);
        txtSensorValue = findViewById(R.id.txtSensorValue);
        btnStart = findViewById(R.id.btnStart);
        btnStop = findViewById(R.id.btnStop);
        btnNext = findViewById(R.id.btnNext);
        btnCalibrate = findViewById(R.id.btnCalibrate);
        etRows = findViewById(R.id.etRows);
        etCols = findViewById(R.id.etCols);

        gridOverlay.resetGrid(gridRows, gridCols);
        gridOverlay.setActiveCell(currentCell);

        txtSensorValue.setText(getString(R.string.sensor_ut_value, 0f));
        txtStatus.setText("2D heatmap hazır");
        updateProgress();
        renderControls();

        btnCalibrate.setOnClickListener(v -> startCalibration());
        btnStart.setOnClickListener(v -> startScanning());
        btnStop.setOnClickListener(v -> stopScanning(true));
        btnNext.setOnClickListener(v -> {
            if (scanState == ScanState.SCANNING) {
                recordCell();
            }
        });

        checkCameraPermissionAndStart();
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
                bleReady = false;
                setStatusDisconnected();
            }
        } else {
            bleReady = false;
            setStatusDisconnected();
        }

        renderControls();
    }

    @Override
    protected void onPause() {
        super.onPause();

        if (BluetoothMenuActivity.bleService != null) {
            BluetoothMenuActivity.bleService.setCallback(null);

            if (autoModeRequested) {
                try {
                    BluetoothMenuActivity.bleService.sendData("AUTO_OFF");
                } catch (Exception ignored) {
                }
                autoModeRequested = false;
            }
        }

        if (scanState == ScanState.SCANNING) {
            scanState = ScanState.STOPPED;
            renderControls();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
    }

    private int getTotalCells() {
        return gridRows * gridCols;
    }

    private void handleBleSnapshot(BluetoothLeService.StatusSnapshot snapshot) {
        if (snapshot == null) {
            bleReady = false;
            autoModeRequested = false;
            setStatusDisconnected();
            renderControls();
            return;
        }

        switch (snapshot.state) {
            case CONNECTING:
            case DISCOVERING_SERVICES:
            case ENABLING_NOTIFICATIONS:
            case REQUESTING_MTU:
                bleReady = false;
                txtStatus.setText("Bağlanıyor");
                break;

            case RECONNECTING:
                bleReady = false;
                txtStatus.setText("Yeniden bağlanıyor");
                if (scanState == ScanState.SCANNING) {
                    scanState = ScanState.STOPPED;
                }
                break;

            case READY:
                bleReady = true;
                txtStatus.setText("Cihaz hazır");

                if (scanState == ScanState.SCANNING
                        && !autoModeRequested
                        && BluetoothMenuActivity.bleService != null) {
                    try {
                        BluetoothMenuActivity.bleService.sendData("AUTO_ON");
                        autoModeRequested = true;
                    } catch (Exception ignored) {
                        autoModeRequested = false;
                    }
                }
                break;

            case DISCONNECTED:
                bleReady = false;
                autoModeRequested = false;
                txtStatus.setText("Bağlantı kesildi");

                if (scanState == ScanState.SCANNING) {
                    scanState = ScanState.STOPPED;
                }
                break;

            case ERROR:
            default:
                bleReady = false;
                autoModeRequested = false;
                txtStatus.setText("Bağlantı hatası");

                if (scanState == ScanState.SCANNING) {
                    scanState = ScanState.STOPPED;
                }
                break;
        }

        renderControls();
    }

    private void parseBleData(String data) {
        try {
            Double scalar = parseRm3100Scalar(data);
            if (scalar == null) {
                return;
            }

            lastScalarValue = scalar;

            float shownValue = isCalibrated
                    ? (float) (lastScalarValue - baselineValue)
                    : (float) lastScalarValue;

            txtSensorValue.setText(getString(R.string.sensor_ut_value, shownValue));
        } catch (Exception ignored) {
        }
    }

    private Double parseRm3100Scalar(String data) {
        String[] parts = data.trim().split(",");
        if (parts.length == 0) {
            return null;
        }

        if (parts.length >= 3) {
            Double x = toDoubleOrNull(parts[0].trim());
            Double y = toDoubleOrNull(parts[1].trim());
            Double z = toDoubleOrNull(parts[2].trim());

            if (x == null || y == null || z == null) {
                return null;
            }

            return Math.sqrt((x * x) + (y * y) + (z * z));
        } else {
            return toDoubleOrNull(parts[0].trim());
        }
    }

    private Double toDoubleOrNull(String value) {
        try {
            return Double.parseDouble(value);
        } catch (Exception e) {
            return null;
        }
    }

    private Integer toIntOrNull(String value) {
        try {
            return Integer.parseInt(value);
        } catch (Exception e) {
            return null;
        }
    }

    private void startCalibration() {
        if (!bleReady) {
            Toast.makeText(this, "Cihaz hazır değil", Toast.LENGTH_SHORT).show();
            return;
        }

        if (scanState == ScanState.SCANNING) {
            Toast.makeText(this, getString(R.string.error_stop_scan_first), Toast.LENGTH_SHORT).show();
            return;
        }

        baselineValue = lastScalarValue;
        isCalibrated = true;

        txtStatus.setText("Kalibrasyon tamamlandı");
        Toast.makeText(this, getString(R.string.calibration_success), Toast.LENGTH_SHORT).show();

        renderControls();
    }

    private void startScanning() {
        if (!bleReady) {
            Toast.makeText(this, "Cihaz hazır değil", Toast.LENGTH_SHORT).show();
            return;
        }

        if (!isCalibrated) {
            Toast.makeText(this, getString(R.string.error_calibrate_first), Toast.LENGTH_SHORT).show();
            return;
        }

        Integer r = toIntOrNull(etRows.getText().toString().trim());
        Integer c = toIntOrNull(etCols.getText().toString().trim());

        if (r == null || c == null || r < 1 || c < 1 || r > MAX_GRID_SIZE || c > MAX_GRID_SIZE) {
            Toast.makeText(this, getString(R.string.error_invalid_grid), Toast.LENGTH_SHORT).show();
            return;
        }

        gridRows = r;
        gridCols = c;
        currentCell = 0;
        scanState = ScanState.SCANNING;

        gridOverlay.resetGrid(gridRows, gridCols);
        gridOverlay.setActiveCell(currentCell);

        updateProgress();
        txtStatus.setText("Tarama başladı");

        if (BluetoothMenuActivity.bleService != null) {
            try {
                BluetoothMenuActivity.bleService.sendData("AUTO_ON");
                autoModeRequested = true;
            } catch (Exception ignored) {
                autoModeRequested = false;
            }
        } else {
            autoModeRequested = false;
        }

        renderControls();
    }

    private void stopScanning(boolean manual) {
        if (scanState != ScanState.SCANNING && manual) {
            renderControls();
            return;
        }

        if (autoModeRequested && BluetoothMenuActivity.bleService != null) {
            try {
                BluetoothMenuActivity.bleService.sendData("AUTO_OFF");
            } catch (Exception ignored) {
            }
            autoModeRequested = false;
        }

        scanState = (currentCell >= getTotalCells() && getTotalCells() > 0)
                ? ScanState.COMPLETED
                : ScanState.STOPPED;

        txtStatus.setText(scanState == ScanState.COMPLETED
                ? "Tarama tamamlandı"
                : "Tarama durduruldu");

        renderControls();
    }

    private void recordCell() {
        if (scanState != ScanState.SCANNING) {
            return;
        }

        if (currentCell >= getTotalCells()) {
            stopScanning(false);
            Toast.makeText(this, "Tarama tamamlandı", Toast.LENGTH_LONG).show();
            return;
        }

        float value = (float) (lastScalarValue - baselineValue);

        gridOverlay.fillCell(currentCell, value);
        currentCell++;

        if (currentCell < getTotalCells()) {
            gridOverlay.setActiveCell(currentCell);
        }

        updateProgress();

        if (currentCell >= getTotalCells()) {
            stopScanning(false);
            Toast.makeText(this, "Tüm hücreler kaydedildi", Toast.LENGTH_LONG).show();
        } else {
            txtStatus.setText("Hücre kaydedildi");
        }

        renderControls();
    }

    private void renderControls() {
        boolean canStart = bleReady && isCalibrated && scanState != ScanState.SCANNING;
        boolean canCalibrate = bleReady && scanState != ScanState.SCANNING;
        boolean canStop = scanState == ScanState.SCANNING;
        boolean canNext = scanState == ScanState.SCANNING;

        btnStart.setEnabled(canStart);
        btnCalibrate.setEnabled(canCalibrate);
        btnStop.setEnabled(canStop);
        btnNext.setEnabled(canNext);

        etRows.setEnabled(scanState != ScanState.SCANNING);
        etCols.setEnabled(scanState != ScanState.SCANNING);
    }

    private void updateProgress() {
        txtProgress.setText(getString(R.string.progress_cells, currentCell, getTotalCells()));
    }

    private void checkCameraPermissionAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.CAMERA},
                    CAMERA_REQ_CODE
            );
        } else {
            startCamera();
        }
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> future =
                ProcessCameraProvider.getInstance(this);

        future.addListener(() -> {
            try {
                cameraProvider = future.get();

                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(
                        this,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview
                );
            } catch (Exception e) {
                txtStatus.setText(getString(R.string.error_camera_failed));
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void setStatusDisconnected() {
        txtStatus.setText("Bağlantı kesildi");
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == CAMERA_REQ_CODE
                && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            Toast.makeText(this, "Kamera izni gerekli", Toast.LENGTH_SHORT).show();
        }
    }
}