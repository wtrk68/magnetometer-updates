package com.example.magnetometer;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class BluetoothMenuActivity extends BaseActivity {

    private static final String TAG = "BluetoothMenu";
    private static final long SCAN_PERIOD = 10000L;
    private static final long CONNECT_DELAY_AFTER_SCAN_STOP_MS = 350L;
    private static final String TARGET_DEVICE_NAME = "Geo-Scan";

    public static BluetoothLeService bleService = null;
    public static String globalConnectedDeviceName = null;
    public static String globalConnectedDeviceAddress = null;

    private BluetoothAdapter bluetoothAdapter;
    private BluetoothLeScanner bluetoothLeScanner;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private LinearLayout deviceListLayout;
    private TextView txtStatus;
    private Button btnScan;

    private final List<BluetoothDevice> foundDevices = new ArrayList<>();
    private final List<String> scannedAddresses = new ArrayList<>();

    private boolean pendingScan = false;
    private BluetoothDevice pendingConnectDevice = null;
    private BluetoothDevice selectedDevice = null;

    private enum UiState {
        IDLE,
        SCANNING,
        CONNECTING,
        CONNECTED,
        RECONNECTING,
        DISCONNECTED,
        ERROR
    }

    private UiState uiState = UiState.IDLE;

    private final Runnable scanTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (uiState == UiState.SCANNING) {
                stopBleScanInternal(true);
            }
        }
    };

    private final BluetoothLeService.DataCallback sharedBleCallback =
            new BluetoothLeService.DataCallback() {
                @Override
                public void onDataReceived(String line) {
                    // BluetoothMenuActivity veri ekranı değildir.
                }

                @Override
                public void onStateChanged(BluetoothLeService.StatusSnapshot snapshot) {
                    runOnUiThread(() -> handleBleSnapshot(snapshot));
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        buildLayout();
        initBluetooth();
        setupListeners();

        if (!BLEPermissionHelper.hasBlePermissions(this)) {
            BLEPermissionHelper.requestBlePermissions(this);
        } else if (requiresLocationEnabledForBle() && !isLocationEnabled()) {
            uiState = UiState.ERROR;
            setStatus("BLE tarama için konum açık olmalı");
        }

        restoreExistingConnectionState();
        renderUiState();
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (bleService != null) {
            bleService.setCallback(sharedBleCallback);
        }

        syncStateFromService();

        if (requiresLocationEnabledForBle()
                && BLEPermissionHelper.hasBlePermissions(this)
                && !isLocationEnabled()
                && uiState != UiState.CONNECTED
                && uiState != UiState.CONNECTING
                && uiState != UiState.RECONNECTING) {

            uiState = UiState.ERROR;
            setStatus("BLE tarama için konum açık olmalı");
        }

        renderUiState();
    }

    @Override
    protected void onPause() {
        super.onPause();

        if (uiState == UiState.SCANNING) {
            stopBleScanInternal(false);
        }

        handler.removeCallbacks(scanTimeoutRunnable);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        Log.d(TAG, "BluetoothMenuActivity destroyed, service preserved");
    }

    private void buildLayout() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.BLACK);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(40, 40, 40, 40);
        scroll.addView(layout);
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText(getString(R.string.bluetooth_title));
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);

        LinearLayout.LayoutParams titleParams =
                new LinearLayout.LayoutParams(-1, -2);

        titleParams.setMargins(0, 0, 0, 30);
        title.setLayoutParams(titleParams);
        layout.addView(title);

        TextView tvTargetInfo = new TextView(this);
        tvTargetInfo.setText("Searching for: " + TARGET_DEVICE_NAME);
        tvTargetInfo.setTextColor(Color.parseColor("#00B0FF"));
        tvTargetInfo.setTextSize(13);
        tvTargetInfo.setGravity(Gravity.CENTER);

        LinearLayout.LayoutParams infoParams =
                new LinearLayout.LayoutParams(-1, -2);

        infoParams.setMargins(0, 0, 0, 20);
        tvTargetInfo.setLayoutParams(infoParams);
        layout.addView(tvTargetInfo);

        btnScan = new Button(this);
        btnScan.setText(getString(R.string.btn_scan));
        btnScan.setTextColor(Color.WHITE);
        btnScan.setTextSize(18);
        btnScan.setTypeface(null, Typeface.BOLD);
        btnScan.setBackground(getDrawable(R.drawable.settings_button_rounded));

        LinearLayout.LayoutParams btnParams =
                new LinearLayout.LayoutParams(-1, -2);

        btnParams.setMargins(0, 0, 0, 24);
        btnScan.setLayoutParams(btnParams);
        layout.addView(btnScan);

        txtStatus = new TextView(this);
        txtStatus.setTextSize(15);
        txtStatus.setTextColor(Color.GRAY);
        txtStatus.setPadding(0, 16, 0, 16);
        txtStatus.setGravity(Gravity.CENTER);
        layout.addView(txtStatus);

        deviceListLayout = new LinearLayout(this);
        deviceListLayout.setOrientation(LinearLayout.VERTICAL);
        layout.addView(deviceListLayout);
    }

    private void initBluetooth() {
        BluetoothManager manager =
                (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);

        if (manager != null) {
            bluetoothAdapter = manager.getAdapter();

            if (bluetoothAdapter != null) {
                bluetoothLeScanner = bluetoothAdapter.getBluetoothLeScanner();
            }
        }
    }

    private void setupListeners() {
        btnScan.setOnClickListener(v -> {
            if (uiState == UiState.SCANNING) {
                stopBleScanInternal(false);
                return;
            }

            if (uiState == UiState.CONNECTING || uiState == UiState.RECONNECTING) {
                Toast.makeText(
                        this,
                        "Bağlantı işlemi devam ediyor",
                        Toast.LENGTH_SHORT
                ).show();
                return;
            }

            if (!BLEPermissionHelper.hasBlePermissions(this)) {
                pendingScan = true;
                pendingConnectDevice = null;
                BLEPermissionHelper.requestBlePermissions(this);
                return;
            }

            if (requiresLocationEnabledForBle() && !isLocationEnabled()) {
                showLocationRequiredMessage();
                return;
            }

            startBleScan();
        });
    }

    private void restoreExistingConnectionState() {
        if (bleService != null) {
            bleService.setCallback(sharedBleCallback);
        }

        syncStateFromService();
    }

    private void syncStateFromService() {
        if (bleService != null) {
            handleBleSnapshot(bleService.getLastSnapshot());
            return;
        }

        if (globalConnectedDeviceName != null) {
            uiState = UiState.CONNECTED;
            setStatus("Bağlı: " + globalConnectedDeviceName);
        } else {
            uiState = UiState.IDLE;
            setStatus(getString(R.string.status_disconnected));
        }
    }

    @SuppressLint("MissingPermission")
    private void startBleScan() {
        if (!BLEPermissionHelper.hasBlePermissions(this)) {
            uiState = UiState.ERROR;
            setStatus("Bluetooth izinleri eksik");
            renderUiState();
            return;
        }

        if (requiresLocationEnabledForBle() && !isLocationEnabled()) {
            showLocationRequiredMessage();
            return;
        }

        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled()) {
            uiState = UiState.ERROR;
            setStatus("Bluetooth kullanılamıyor");
            renderUiState();
            return;
        }

        if (bluetoothLeScanner == null) {
            bluetoothLeScanner = bluetoothAdapter.getBluetoothLeScanner();
        }

        if (bluetoothLeScanner == null) {
            uiState = UiState.ERROR;
            setStatus("BLE scanner başlatılamadı");
            renderUiState();
            return;
        }

        foundDevices.clear();
        scannedAddresses.clear();
        pendingScan = false;
        selectedDevice = null;

        uiState = UiState.SCANNING;
        setStatus(getString(R.string.status_scanning));
        renderUiState();

        handler.removeCallbacks(scanTimeoutRunnable);
        handler.postDelayed(scanTimeoutRunnable, SCAN_PERIOD);

        ScanFilter nameFilter = new ScanFilter.Builder()
                .setDeviceName(TARGET_DEVICE_NAME)
                .build();

        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();

        try {
            bluetoothLeScanner.startScan(
                    Collections.singletonList(nameFilter),
                    settings,
                    leScanCallback
            );
        } catch (SecurityException e) {
            Log.e(TAG, "BLE scan permission error", e);
            uiState = UiState.ERROR;
            setStatus("Bluetooth tarama izni gerekli");
            renderUiState();
        } catch (Exception e) {
            Log.e(TAG, "BLE scan start error", e);
            uiState = UiState.ERROR;
            setStatus("BLE tarama başlatılamadı");
            renderUiState();
        }
    }

    @SuppressLint("MissingPermission")
    private void stopBleScanInternal(boolean timedOut) {
        handler.removeCallbacks(scanTimeoutRunnable);

        if (uiState == UiState.SCANNING && bluetoothLeScanner != null) {
            try {
                bluetoothLeScanner.stopScan(leScanCallback);
            } catch (SecurityException e) {
                Log.w(TAG, "stopScan permission error", e);
            } catch (Exception e) {
                Log.w(TAG, "stopScan error", e);
            }
        }

        if (uiState == UiState.SCANNING) {
            uiState = foundDevices.isEmpty()
                    ? UiState.IDLE
                    : UiState.DISCONNECTED;
        }

        if (timedOut) {
            if (foundDevices.isEmpty()) {
                setStatus("\"" + TARGET_DEVICE_NAME + "\" bulunamadı");
            } else {
                setStatus(getString(R.string.status_scan_done));
            }
        }

        renderUiState();
    }

    private final ScanCallback leScanCallback = new ScanCallback() {
        @Override
        @SuppressLint("MissingPermission")
        public void onScanResult(int callbackType, ScanResult result) {
            super.onScanResult(callbackType, result);

            runOnUiThread(() -> {
                BluetoothDevice device = result.getDevice();
                if (device == null) return;

                String address;

                try {
                    address = device.getAddress();
                } catch (SecurityException e) {
                    Log.w(TAG, "Device address permission error", e);
                    return;
                }

                if (address == null || scannedAddresses.contains(address)) {
                    return;
                }

                scannedAddresses.add(address);
                foundDevices.add(device);

                Log.d(TAG, "Device found: " + address
                        + ", RSSI=" + result.getRssi());

                updateDeviceList();
            });
        }

        @Override
        public void onScanFailed(int errorCode) {
            runOnUiThread(() -> {
                Log.e(TAG, "Scan failed: " + errorCode);
                uiState = UiState.ERROR;
                setStatus("Tarama hatası: " + errorCode);
                renderUiState();
            });
        }
    };

    private void handleBleSnapshot(BluetoothLeService.StatusSnapshot snapshot) {
        if (snapshot == null) return;

        switch (snapshot.state) {
            case CONNECTING:
            case DISCOVERING_SERVICES:
            case ENABLING_NOTIFICATIONS:
            case REQUESTING_MTU:
                uiState = UiState.CONNECTING;
                setStatus(snapshot.message);
                break;

            case RECONNECTING:
                uiState = UiState.RECONNECTING;
                setStatus(snapshot.message);
                break;

            case READY:
                uiState = UiState.CONNECTED;

                String finalName = (selectedDevice != null && getSafeDeviceName(selectedDevice) != null)
                        ? getSafeDeviceName(selectedDevice)
                        : (globalConnectedDeviceName != null
                           ? globalConnectedDeviceName
                           : TARGET_DEVICE_NAME);

                String finalAddress = (selectedDevice != null)
                        ? getSafeDeviceAddress(selectedDevice)
                        : globalConnectedDeviceAddress;

                globalConnectedDeviceName = finalName;
                globalConnectedDeviceAddress = finalAddress;

                setStatus("Bağlı: " + finalName);
                break;

            case DISCONNECTED:
                globalConnectedDeviceName = null;
                globalConnectedDeviceAddress = null;
                uiState = UiState.DISCONNECTED;
                setStatus(snapshot.message);
                break;

            case ERROR:
                uiState = UiState.ERROR;
                setStatus(snapshot.message);
                break;
        }

        renderUiState();
    }

    private void connectToBLEDevice(final BluetoothDevice device) {
        if (device == null) return;

        if (!BLEPermissionHelper.hasBlePermissions(this)) {
            pendingScan = false;
            pendingConnectDevice = device;
            BLEPermissionHelper.requestBlePermissions(this);
            return;
        }

        selectedDevice = device;

        uiState = UiState.CONNECTING;
        setStatus("Bağlanıyor...");
        renderUiState();

        if (bleService == null) {
            bleService = new BluetoothLeService(this, sharedBleCallback);
        } else {
            bleService.setCallback(sharedBleCallback);
        }

        String address = getSafeDeviceAddress(device);

        if (address == null || address.isEmpty()) {
            uiState = UiState.ERROR;
            setStatus("Cihaz adresi alınamadı");
            renderUiState();
            return;
        }

        handler.postDelayed(
                () -> bleService.connect(address),
                CONNECT_DELAY_AFTER_SCAN_STOP_MS
        );
    }

    private void disconnectDevice() {
        if (bleService != null) {
            bleService.disconnect();
        }

        selectedDevice = null;
        globalConnectedDeviceName = null;
        globalConnectedDeviceAddress = null;

        uiState = UiState.DISCONNECTED;
        setStatus(getString(R.string.status_disconnected));
        renderUiState();
    }

    private void updateDeviceList() {
        deviceListLayout.removeAllViews();

        if (globalConnectedDeviceName != null && uiState == UiState.CONNECTED) {
            addConnectedDeviceRow();
        }

        for (BluetoothDevice device : foundDevices) {
            String address = getSafeDeviceAddress(device);

            if (globalConnectedDeviceAddress != null
                    && address != null
                    && address.equals(globalConnectedDeviceAddress)) {
                continue;
            }

            addDeviceRow(device);
        }
    }

    @SuppressLint("MissingPermission")
    private void addConnectedDeviceRow() {
        LinearLayout row = createRowLayout(true);

        TextView checkIcon = new TextView(this);
        checkIcon.setText("✔ ");
        checkIcon.setTextColor(Color.parseColor("#00E676"));
        checkIcon.setTextSize(18);
        row.addView(checkIcon);

        row.addView(createNameView(globalConnectedDeviceName, true));

        TextView tvDisconnect = new TextView(this);
        tvDisconnect.setText(getString(R.string.btn_disconnect));
        tvDisconnect.setTextColor(Color.parseColor("#FF5252"));
        tvDisconnect.setTextSize(13);
        tvDisconnect.setTypeface(null, Typeface.BOLD);
        tvDisconnect.setPadding(20, 10, 20, 10);

        boolean canDisconnect = uiState != UiState.CONNECTING
                && uiState != UiState.RECONNECTING;

        tvDisconnect.setAlpha(canDisconnect ? 1f : 0.4f);
        tvDisconnect.setEnabled(canDisconnect);
        tvDisconnect.setOnClickListener(v -> disconnectDevice());

        row.addView(tvDisconnect);
        deviceListLayout.addView(row);
    }

    private void addDeviceRow(final BluetoothDevice device) {
        String deviceName = getSafeDeviceName(device);

        String name = (deviceName != null && !deviceName.trim().isEmpty())
                ? deviceName
                : TARGET_DEVICE_NAME;

        LinearLayout row = createRowLayout(true);
        row.addView(createNameView(name, true));

        TextView tvRssi = new TextView(this);
        tvRssi.setText("📡");
        tvRssi.setTextSize(16);
        tvRssi.setPadding(8, 0, 8, 0);
        row.addView(tvRssi);

        boolean clickable = uiState != UiState.CONNECTING
                && uiState != UiState.RECONNECTING;

        row.setEnabled(clickable);
        row.setAlpha(clickable ? 1f : 0.5f);

        row.setOnClickListener(v -> {
            if (uiState == UiState.CONNECTING || uiState == UiState.RECONNECTING) {
                Toast.makeText(
                        this,
                        "Bağlantı işlemi devam ediyor",
                        Toast.LENGTH_SHORT
                ).show();
                return;
            }

            stopBleScanInternal(false);

            if (!BLEPermissionHelper.hasBlePermissions(this)) {
                pendingScan = false;
                pendingConnectDevice = device;
                BLEPermissionHelper.requestBlePermissions(this);
                return;
            }

            connectToBLEDevice(device);
        });

        deviceListLayout.addView(row);
    }

    private LinearLayout createRowLayout(boolean isActive) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(35, 45, 35, 45);

        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(24 * getResources().getDisplayMetrics().density);
        shape.setColor(Color.parseColor(isActive ? "#1E1E1E" : "#0D0D0D"));
        row.setBackground(shape);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(-1, -2);

        params.setMargins(0, 0, 0, 16);
        row.setLayoutParams(params);

        return row;
    }

    private TextView createNameView(String name, boolean isActive) {
        TextView tv = new TextView(this);
        tv.setText(name);
        tv.setTextColor(isActive ? Color.WHITE : Color.DKGRAY);
        tv.setTextSize(16);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));

        return tv;
    }

    private void renderUiState() {
        switch (uiState) {
            case SCANNING:
                btnScan.setEnabled(true);
                btnScan.setAlpha(1f);
                btnScan.setText(getString(R.string.btn_stop_scan));
                btnScan.setBackground(getDrawable(R.drawable.scan_button_stop));
                break;

            case CONNECTING:
                btnScan.setEnabled(false);
                btnScan.setAlpha(0.5f);
                btnScan.setText("Bağlanıyor...");
                btnScan.setBackground(getDrawable(R.drawable.settings_button_rounded));
                break;

            case RECONNECTING:
                btnScan.setEnabled(false);
                btnScan.setAlpha(0.5f);
                btnScan.setText("Yeniden bağlanıyor...");
                btnScan.setBackground(getDrawable(R.drawable.settings_button_rounded));
                break;

            case CONNECTED:
                btnScan.setEnabled(true);
                btnScan.setAlpha(1f);
                btnScan.setText("Yeniden Tara");
                btnScan.setBackground(getDrawable(R.drawable.settings_button_rounded));
                break;

            case ERROR:
            case DISCONNECTED:
            case IDLE:
            default:
                btnScan.setEnabled(true);
                btnScan.setAlpha(1f);
                btnScan.setText(getString(R.string.btn_scan));
                btnScan.setBackground(getDrawable(R.drawable.settings_button_rounded));
                break;
        }

        updateDeviceList();
    }

    private void setStatus(String value) {
        txtStatus.setText(value);

        String lower = value == null ? "" : value.toLowerCase();

        if (lower.contains("ready") || lower.contains("bağlı")) {
            txtStatus.setTextColor(Color.parseColor("#00E676"));

        } else if (lower.contains("connecting")
                || lower.contains("discovering")
                || lower.contains("enabling")
                || lower.contains("requesting")
                || lower.contains("reconnecting")
                || lower.contains("bağlanıyor")
                || lower.contains("taranıyor")) {

            txtStatus.setTextColor(Color.parseColor("#00B0FF"));

        } else if (lower.contains("error")
                || lower.contains("failed")
                || lower.contains("timeout")
                || lower.contains("disconnected")
                || lower.contains("bulunamadı")
                || lower.contains("izin")
                || lower.contains("konum")) {

            txtStatus.setTextColor(Color.parseColor("#FF5252"));

        } else {
            txtStatus.setTextColor(Color.GRAY);
        }
    }

    private boolean requiresLocationEnabledForBle() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S;
    }

    private boolean isLocationEnabled() {
        try {
            LocationManager locationManager =
                    (LocationManager) getSystemService(Context.LOCATION_SERVICE);

            if (locationManager == null) {
                return false;
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return locationManager.isLocationEnabled();
            }

            return locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                    || locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);

        } catch (Exception e) {
            Log.w(TAG, "Location status check failed", e);
            return false;
        }
    }

    private void showLocationRequiredMessage() {
        uiState = UiState.ERROR;
        setStatus("BLE tarama için konum açık olmalı");
        renderUiState();

        Toast.makeText(
                this,
                "BLE cihazlarını taramak için konumu açın",
                Toast.LENGTH_LONG
        ).show();

        try {
            startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        } catch (Exception e) {
            Log.w(TAG, "Could not open location settings", e);
        }
    }

    @SuppressLint("MissingPermission")
    private String getSafeDeviceAddress(BluetoothDevice device) {
        if (device == null) return null;

        try {
            return device.getAddress();
        } catch (SecurityException e) {
            Log.w(TAG, "Could not read device address", e);
            return null;
        }
    }

    @SuppressLint("MissingPermission")
    private String getSafeDeviceName(BluetoothDevice device) {
        if (device == null) return null;

        try {
            return device.getName();
        } catch (SecurityException e) {
            Log.w(TAG, "Could not read device name", e);
            return null;
        }
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode != BLEPermissionHelper.REQ_BLE_PERMISSIONS) {
            return;
        }

        boolean granted = BLEPermissionHelper.allGranted(grantResults);

        if (!granted) {
            pendingScan = false;
            pendingConnectDevice = null;

            uiState = UiState.ERROR;
            setStatus("Bluetooth izinleri verilmedi");
            renderUiState();

            Toast.makeText(
                    this,
                    "Bluetooth izinleri gerekli",
                    Toast.LENGTH_SHORT
            ).show();

            return;
        }

        if (pendingConnectDevice != null) {
            BluetoothDevice device = pendingConnectDevice;
            pendingConnectDevice = null;
            connectToBLEDevice(device);
            return;
        }

        if (pendingScan) {
            pendingScan = false;

            if (requiresLocationEnabledForBle() && !isLocationEnabled()) {
                showLocationRequiredMessage();
                return;
            }

            startBleScan();
        }
    }
}