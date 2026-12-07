package com.example.magnetometer;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

public class Rm3100LiveActivity extends BaseActivity {

    public static final String EXTRA_RM3100_PROTOCOL = "com.example.magnetometer.EXTRA_RM3100_PROTOCOL";
    public static final String EXTRA_RM3100_MODE = "com.example.magnetometer.EXTRA_RM3100_MODE";

    private static final String CMD_AUTO_ON = "AUTO_ON";
    private static final String CMD_AUTO_OFF = "AUTO_OFF";

    private TextView txtConnectionStatus;
    private TextView txtLiveValue;
    private TextView txtAxisX;
    private TextView txtAxisY;
    private TextView txtAxisZ;

    private LiveTrendView liveTrendView;

    private Button btnStart;
    private Button btnStop;
    private Button btnOpenRmHeatmap;

    private int selectedProtocol = 1;
    private boolean rm3100Mode = false;

    private boolean bleReady = false;
    private boolean streamActive = false;

    private double lastX = 0.0;
    private double lastY = 0.0;
    private double lastZ = 0.0;
    private double lastMagnitude = 0.0;

    private final BluetoothLeService.DataCallback bleCallback =
            new BluetoothLeService.DataCallback() {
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
        setContentView(R.layout.activity_rm3100_live);

        readExtras();
        initViews();
        bindInitialState();
        setupClickListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();

        BluetoothLeService bleService = BluetoothMenuActivity.bleService;

        if (bleService != null) {
            bleService.setCallback(bleCallback);

            BluetoothLeService.StatusSnapshot snapshot = bleService.getLastSnapshot();

            if (snapshot != null) {
                handleBleSnapshot(snapshot);
            } else if (bleService.isConnected()) {
                bleReady = false;
                txtConnectionStatus.setText(R.string.rm3100_status_connected_preparing);
            } else {
                bleReady = false;
                txtConnectionStatus.setText(R.string.status_disconnected);
            }
        } else {
            bleReady = false;
            txtConnectionStatus.setText(R.string.status_disconnected);
        }

        updateButtons();
    }

    @Override
    protected void onPause() {
        super.onPause();

        BluetoothLeService bleService = BluetoothMenuActivity.bleService;

        if (bleService != null) {
            bleService.setCallback(null);

            if (streamActive) {
                try {
                    bleService.sendData(CMD_AUTO_OFF);
                } catch (Exception ignored) {
                }
            }
        }

        streamActive = false;
        updateButtons();
    }

    private void readExtras() {
        selectedProtocol = getIntent().getIntExtra(EXTRA_RM3100_PROTOCOL, 1);
        rm3100Mode = getIntent().getBooleanExtra(EXTRA_RM3100_MODE, false);
    }

    private void initViews() {
        txtConnectionStatus = findViewById(R.id.txtConnectionStatus);
        txtLiveValue = findViewById(R.id.txtLiveValue);
        txtAxisX = findViewById(R.id.txtAxisX);
        txtAxisY = findViewById(R.id.txtAxisY);
        txtAxisZ = findViewById(R.id.txtAxisZ);
        liveTrendView = findViewById(R.id.liveTrendView);

        btnStart = findViewById(R.id.btnStartRm);
        btnStop = findViewById(R.id.btnStopRm);
        btnOpenRmHeatmap = findViewById(R.id.btnOpenRmHeatmap);
    }

    private void bindInitialState() {
        txtConnectionStatus.setText(R.string.status_disconnected);
        resetLiveValues();
        updateButtons();
    }

    private void setupClickListeners() {
        btnStart.setOnClickListener(v -> startLiveStream());
        btnStop.setOnClickListener(v -> stopLiveStream());
        btnOpenRmHeatmap.setOnClickListener(v -> openHeatmap());
    }

    private void startLiveStream() {
        BluetoothLeService bleService = BluetoothMenuActivity.bleService;

        if (!bleReady || bleService == null) {
            Toast.makeText(this, R.string.rm3100_device_not_ready, Toast.LENGTH_SHORT).show();
            return;
        }

        try {
            bleService.sendData(CMD_AUTO_ON);
            streamActive = true;
            txtConnectionStatus.setText(R.string.rm3100_status_live_active);
            Toast.makeText(this, R.string.rm3100_start_info, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            streamActive = false;
            Toast.makeText(this, R.string.rm3100_live_start_failed, Toast.LENGTH_SHORT).show();
        }

        updateButtons();
    }

    private void stopLiveStream() {
        BluetoothLeService bleService = BluetoothMenuActivity.bleService;

        if (bleService != null) {
            try {
                bleService.sendData(CMD_AUTO_OFF);
            } catch (Exception ignored) {
            }
        }

        streamActive = false;
        txtConnectionStatus.setText(R.string.status_stopped);
        Toast.makeText(this, R.string.rm3100_stop_info, Toast.LENGTH_SHORT).show();
        updateButtons();
    }

    private void openHeatmap() {
        Intent intent = new Intent(this, Rm3100HeatmapActivity.class);
        intent.putExtra(Rm3100HeatmapActivity.EXTRA_RM3100_PROTOCOL, selectedProtocol);
        intent.putExtra(Rm3100HeatmapActivity.EXTRA_RM3100_MODE, rm3100Mode);
        startActivity(intent);
    }

    private void handleBleSnapshot(BluetoothLeService.StatusSnapshot snapshot) {
        if (snapshot == null) {
            bleReady = false;
            txtConnectionStatus.setText(R.string.status_disconnected);
            updateButtons();
            return;
        }

        switch (snapshot.state) {
            case CONNECTING:
            case DISCOVERING_SERVICES:
            case ENABLING_NOTIFICATIONS:
            case REQUESTING_MTU:
                bleReady = false;
                txtConnectionStatus.setText(R.string.status_connecting);
                break;

            case RECONNECTING:
                bleReady = false;
                streamActive = false;
                txtConnectionStatus.setText(R.string.rm3100_status_reconnecting);
                break;

            case READY:
                bleReady = true;
                txtConnectionStatus.setText(
                        streamActive
                                ? R.string.rm3100_status_live_active
                                : R.string.rm3100_status_device_ready
                );
                break;

            case DISCONNECTED:
                bleReady = false;
                streamActive = false;
                txtConnectionStatus.setText(R.string.rm3100_status_connection_lost);
                break;

            case ERROR:
            default:
                bleReady = false;
                streamActive = false;
                txtConnectionStatus.setText(R.string.rm3100_status_connection_error);
                break;
        }

        updateButtons();
    }

    private void parseBleData(String data) {
        if (!streamActive || data == null || data.trim().isEmpty()) {
            return;
        }

        try {
            String[] parts = data.trim().split(",");
            if (parts.length < 3) {
                return;
            }

            Double x = toDoubleOrNull(parts[0].trim());
            Double y = toDoubleOrNull(parts[1].trim());
            Double z = toDoubleOrNull(parts[2].trim());

            if (x == null || y == null || z == null) {
                return;
            }

            lastX = x;
            lastY = y;
            lastZ = z;
            lastMagnitude = Math.sqrt((x * x) + (y * y) + (z * z));

            txtLiveValue.setText(String.format(Locale.US, "%.2f µT", lastMagnitude));
            txtAxisX.setText(getString(R.string.rm3100_axis_x_value, lastX));
            txtAxisY.setText(getString(R.string.rm3100_axis_y_value, lastY));
            txtAxisZ.setText(getString(R.string.rm3100_axis_z_value, lastZ));

            liveTrendView.addPoint((float) lastMagnitude);

        } catch (Exception ignored) {
        }
    }

    private Double toDoubleOrNull(String value) {
        try {
            return Double.parseDouble(value);
        } catch (Exception e) {
            return null;
        }
    }

    private void resetLiveValues() {
        lastX = 0.0;
        lastY = 0.0;
        lastZ = 0.0;
        lastMagnitude = 0.0;

        txtLiveValue.setText(getString(R.string.rm3100_live_default_value));
        txtAxisX.setText(getString(R.string.rm3100_axis_x_value, 0.0));
        txtAxisY.setText(getString(R.string.rm3100_axis_y_value, 0.0));
        txtAxisZ.setText(getString(R.string.rm3100_axis_z_value, 0.0));
        liveTrendView.clearData();
    }

    private void updateButtons() {
        btnStart.setEnabled(bleReady && !streamActive);
        btnStop.setEnabled(streamActive);
        btnOpenRmHeatmap.setEnabled(true);
    }
}