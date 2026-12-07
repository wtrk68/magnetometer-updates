package com.example.magnetometer;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

public class MainMenuActivity extends BaseActivity {

    private static final String TAG = "MainMenuActivity";
    private static final long BACK_TIMEOUT_MS = 2000L;

    private static final float VOLT_FULL = 4.2f;
    private static final float VOLT_WARN = 3.4f;
    private static final float VOLT_CRIT = 3.2f;
    private static final float VOLT_UNKNOWN = -1f;

    private static final String UPDATE_JSON_URL =
            "https://raw.githubusercontent.com/wtrk68/magnetometer-updates/main/version.json";

    private LinearLayout btnGroundScan, btnLiveScan, btnPinPointer,
            btnBrowse, btnHeatmap, btnUserGuide, btnRm3100Setup,
            btnPhoneScan, btnGy511Scan;

    private LinearLayout layoutSettingsShortcut;

    private LinearLayout layoutDeviceStatus;
    private TextView txtDeviceStatusTitle;
    private TextView txtBatteryPercent;
    private ImageView imgBatteryIcon;

    private float lastVoltage = VOLT_UNKNOWN;
    private boolean warnShown = false;
    private boolean critShown = false;
    private long backPressedTime = 0;

    private boolean licenseValidatedThisResume = false;
    private boolean updateCheckedThisSession = false;
    private boolean bleReady = false;
    private boolean autoModeRequested = false;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final BluetoothLeService.DataCallback bleCallback =
            new BluetoothLeService.DataCallback() {
                @Override
                public void onDataReceived(String line) {
                    runOnUiThread(() -> processData(line));
                }

                @Override
                public void onStateChanged(BluetoothLeService.StatusSnapshot snapshot) {
                    if (snapshot == null) return;

                    Log.d(TAG, "BLE state: " + snapshot.state + " / " + snapshot.message);

                    runOnUiThread(() -> {
                        switch (snapshot.state) {
                            case READY:
                                bleReady = true;
                                showDeviceStatusBar();
                                setDeviceStatusText("Cihaz bağlı");

                                if (BluetoothMenuActivity.bleService != null
                                        && BluetoothMenuActivity.bleService.isConnected()
                                        && !autoModeRequested) {
                                    BluetoothMenuActivity.bleService.sendData("AUTO_ON");
                                    autoModeRequested = true;
                                }
                                break;

                            case CONNECTING:
                            case DISCOVERING_SERVICES:
                            case ENABLING_NOTIFICATIONS:
                            case REQUESTING_MTU:
                            case RECONNECTING:
                                bleReady = false;
                                showDeviceStatusBar();
                                setDeviceStatusText("Cihaz bağlanıyor...");
                                resetBatteryUI();
                                break;

                            case DISCONNECTED:
                            case ERROR:
                            default:
                                bleReady = false;
                                autoModeRequested = false;
                                hideDeviceStatusBar();
                                resetBatteryUI();
                                break;
                        }
                    });
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main_menu);

        initViews();
        applyIconColors();
        setupClickListeners();
        setAllMenusEnabled(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        licenseValidatedThisResume = false;
        validateLicenseAndContinue();
        attachBleCallbackIfNeeded();
    }

    @Override
    protected void onPause() {
        super.onPause();

        if (BluetoothMenuActivity.bleService != null) {
            BluetoothMenuActivity.bleService.setCallback(null);

            if (autoModeRequested && BluetoothMenuActivity.bleService.isConnected()) {
                BluetoothMenuActivity.bleService.sendData("AUTO_OFF");
            }
        }

        autoModeRequested = false;
        mainHandler.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacksAndMessages(null);
    }

    private void initViews() {
        btnGroundScan = findViewById(R.id.btnGroundScan);
        btnLiveScan = findViewById(R.id.btnLiveScan);
        btnPinPointer = findViewById(R.id.btnPinPointer);
        btnUserGuide = findViewById(R.id.btnLrlScanner);
        btnHeatmap = findViewById(R.id.btnHeatmap);
        btnRm3100Setup = findViewById(R.id.btnRm3100Setup);
        btnBrowse = findViewById(R.id.btnBrowse);
        btnPhoneScan = findViewById(R.id.btnPhoneScan);
        btnGy511Scan = findViewById(R.id.btnGy511Scan);
        layoutSettingsShortcut = findViewById(R.id.layoutSettingsShortcut);

        layoutDeviceStatus = findViewById(R.id.layoutDeviceStatus);
        txtDeviceStatusTitle = findViewById(R.id.txtDeviceStatusTitle);
        txtBatteryPercent = findViewById(R.id.txtBatteryPercent);
        imgBatteryIcon = findViewById(R.id.imgBatteryIcon);

        if (layoutDeviceStatus != null) {
            layoutDeviceStatus.setVisibility(View.GONE);
        }

        resetBatteryUI();
    }

    private boolean shouldBypassLicenseCheck() {
        return true;
    }

    private void validateLicenseAndContinue() {
        if (shouldBypassLicenseCheck()) {
            runOnUiThread(() -> {
                licenseValidatedThisResume = true;
                setAllMenusEnabled(true);
                checkForAppUpdateOnce();
            });
            return;
        }

        LicenseSecurityManager.validateSavedLicense(this, new LicenseSecurityManager.StatusCallback() {
            @Override
            public void onValid() {
                runOnUiThread(() -> {
                    licenseValidatedThisResume = true;
                    setAllMenusEnabled(true);
                    checkForAppUpdateOnce();
                });
            }

            @Override
            public void onInvalid(String message) {
                runOnUiThread(() -> {
                    setAllMenusEnabled(false);
                    Toast.makeText(MainMenuActivity.this, message, Toast.LENGTH_LONG).show();
                    goToLicenseScreen();
                });
            }

            @Override
            public void onNoLicenseFound() {
                runOnUiThread(() -> {
                    setAllMenusEnabled(false);
                    goToLicenseScreen();
                });
            }
        });
    }

    private void goToLicenseScreen() {
        Intent intent = new Intent(this, LicenseActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
    }

    private void setAllMenusEnabled(boolean enabled) {
        setMenuEnabled(btnGroundScan, enabled);
        setMenuEnabled(btnLiveScan, enabled);
        setMenuEnabled(btnPinPointer, enabled);
        setMenuEnabled(btnBrowse, enabled);
        setMenuEnabled(btnUserGuide, enabled);
        setMenuEnabled(btnHeatmap, enabled);
        setMenuEnabled(btnRm3100Setup, enabled);
        setMenuEnabled(btnPhoneScan, enabled);
        setMenuEnabled(btnGy511Scan, enabled);
    }

    private void setMenuEnabled(LinearLayout layout, boolean enabled) {
        if (layout == null) return;
        layout.setEnabled(enabled);
        layout.setClickable(enabled);
        layout.setAlpha(enabled ? 1.0f : 0.3f);
    }

    private void attachBleCallbackIfNeeded() {
        if (BluetoothMenuActivity.bleService != null) {
            BluetoothMenuActivity.bleService.setCallback(bleCallback);

            BluetoothLeService.StatusSnapshot snapshot =
                    BluetoothMenuActivity.bleService.getLastSnapshot();

            if (snapshot != null) {
                bleCallback.onStateChanged(snapshot);
            } else if (BluetoothMenuActivity.bleService.isConnected()) {
                bleReady = true;
                showDeviceStatusBar();
                setDeviceStatusText("Cihaz bağlı");
                resetBatteryUI();
            } else {
                bleReady = false;
                hideDeviceStatusBar();
                resetBatteryUI();
            }
        } else {
            bleReady = false;
            autoModeRequested = false;
            hideDeviceStatusBar();
            resetBatteryUI();
        }
    }

    private void processData(String data) {
        if (data == null || data.trim().isEmpty()) return;

        try {
            if (!data.contains(",")) return;

            String[] parts = data.split(",");
            if (parts.length < 2) return;

            String voltStr = parts[1].trim().replaceAll("[^0-9.]", "");
            if (voltStr.isEmpty()) return;

            float voltage = Float.parseFloat(voltStr);
            if (voltage < 2.5f || voltage > 4.3f) return;

            lastVoltage = voltage;
            updateBatteryUI(voltage);
            checkVoltageWarning(voltage);

        } catch (Exception e) {
            Log.e(TAG, "Parse error: " + e.getMessage(), e);
        }
    }

    private void updateBatteryUI(float voltage) {
        if (txtBatteryPercent == null || imgBatteryIcon == null) return;

        int pct = (int) (((voltage - VOLT_CRIT) / (VOLT_FULL - VOLT_CRIT)) * 100f);
        pct = Math.max(0, Math.min(100, pct));

        txtBatteryPercent.setText(
                pct + "% · " + String.format(Locale.US, "%.2fV", voltage)
        );

        int color;
        if (voltage >= 3.8f) {
            color = Color.parseColor("#00E676");
        } else if (voltage >= 3.5f) {
            color = Color.parseColor("#FFD600");
        } else if (voltage >= VOLT_WARN) {
            color = Color.parseColor("#FF9100");
        } else {
            color = Color.parseColor("#FF1744");
        }

        txtBatteryPercent.setTextColor(voltage < VOLT_CRIT ? Color.RED : Color.WHITE);
        imgBatteryIcon.setImageTintList(ColorStateList.valueOf(color));

        if (bleReady) {
            showDeviceStatusBar();
            setDeviceStatusText("Cihaz bağlı");
        }
    }

    private void checkVoltageWarning(float voltage) {
        if (voltage <= VOLT_CRIT && !critShown) {
            critShown = true;
            showWarningToast(getString(R.string.battery_critical), true);
        } else if (voltage <= VOLT_WARN && !warnShown) {
            warnShown = true;
            showWarningToast(getString(R.string.battery_warning), false);
        }

        if (voltage >= VOLT_FULL - 0.1f) {
            warnShown = false;
            critShown = false;
        }
    }

    private void showWarningToast(String message, boolean isCritical) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        if (isCritical && imgBatteryIcon != null) {
            blinkBatteryIcon(4);
        }
    }

    private void blinkBatteryIcon(int times) {
        if (times <= 0 || imgBatteryIcon == null) return;

        imgBatteryIcon.setAlpha(0.2f);
        mainHandler.postDelayed(() -> {
            imgBatteryIcon.setAlpha(1.0f);
            mainHandler.postDelayed(() -> blinkBatteryIcon(times - 1), 200);
        }, 200);
    }

    private void resetBatteryUI() {
        lastVoltage = VOLT_UNKNOWN;
        warnShown = false;
        critShown = false;

        runOnUiThread(() -> {
            if (txtBatteryPercent != null) {
                txtBatteryPercent.setText("--%");
                txtBatteryPercent.setTextColor(Color.GRAY);
            }
            if (imgBatteryIcon != null) {
                imgBatteryIcon.setImageTintList(
                        ColorStateList.valueOf(Color.parseColor("#888888"))
                );
                imgBatteryIcon.setAlpha(1.0f);
            }
        });
    }

    private void showDeviceStatusBar() {
        if (layoutDeviceStatus == null) return;
        layoutDeviceStatus.setVisibility(View.VISIBLE);
    }

    private void hideDeviceStatusBar() {
        if (layoutDeviceStatus == null) return;
        layoutDeviceStatus.setVisibility(View.GONE);
    }

    private void setDeviceStatusText(String text) {
        if (txtDeviceStatusTitle != null) {
            txtDeviceStatusTitle.setText(text);
        }
    }

    private void applyIconColors() {
        setIconColor(btnGroundScan, "#00E676");
        setIconColor(btnLiveScan, "#FF9100");
        setIconColor(btnPinPointer, "#00E5FF");
        setIconColor(btnUserGuide, "#FF1744");
        setIconColor(btnHeatmap, "#EA80FC");
        setIconColor(btnRm3100Setup, "#FF9100");
        setIconColor(btnBrowse, "#00E5FF");
        setIconColor(btnPhoneScan, "#2979FF");
        setIconColor(btnGy511Scan, "#FFCA28");
    }

    private void setIconColor(LinearLayout layout, String hex) {
        if (layout == null) return;
        if (layout.getChildAt(0) instanceof ImageView) {
            ((ImageView) layout.getChildAt(0))
                    .setImageTintList(ColorStateList.valueOf(Color.parseColor(hex)));
        }
    }

    private void setupClickListeners() {
        if (btnGroundScan != null) {
            btnGroundScan.setOnClickListener(v -> {
                if (btnGroundScan.isEnabled()) {
                    startActivity(new Intent(this, GroundScanActivity.class));
                }
            });
        }

        if (btnLiveScan != null) {
            btnLiveScan.setOnClickListener(v -> {
                if (btnLiveScan.isEnabled()) {
                    startActivity(new Intent(this, LiveScanActivity.class));
                }
            });
        }

        if (btnPinPointer != null) {
            btnPinPointer.setOnClickListener(v -> {
                if (btnPinPointer.isEnabled()) {
                    startActivity(new Intent(this, PinPointerActivity.class));
                }
            });
        }

        if (btnUserGuide != null) {
            btnUserGuide.setOnClickListener(v -> {
                if (btnUserGuide.isEnabled()) {
                    startActivity(new Intent(this, LrlScannerActivity.class));
                }
            });
        }

        if (btnHeatmap != null) {
            btnHeatmap.setOnClickListener(v -> {
                if (btnHeatmap.isEnabled()) {
                    startActivity(new Intent(this, HeatmapActivity.class));
                }
            });
        }

        if (btnRm3100Setup != null) {
            btnRm3100Setup.setOnClickListener(v -> {
                if (btnRm3100Setup.isEnabled()) {
                    Intent intent = new Intent(this, Rm3100LiveActivity.class);
                    intent.putExtra(Rm3100LiveActivity.EXTRA_RM3100_PROTOCOL, 1);
                    intent.putExtra(Rm3100LiveActivity.EXTRA_RM3100_MODE, true);
                    startActivity(intent);
                }
            });
        }

        if (btnBrowse != null) {
            btnBrowse.setOnClickListener(v -> {
                if (btnBrowse.isEnabled()) {
                    startActivity(new Intent(this, BrowseActivity.class));
                }
            });
        }

        if (btnPhoneScan != null) {
            btnPhoneScan.setOnClickListener(v -> {
                if (btnPhoneScan.isEnabled()) {
                    startActivity(new Intent(this, PhoneScanMenuActivity.class));
                }
            });
        }
        if (btnGy511Scan != null) {
            btnGy511Scan.setOnClickListener(v -> {
                if (btnGy511Scan.isEnabled()) {
                    startActivity(new Intent(this, Gy511ScanMenuActivity.class));
                }
            });
        }

        if (layoutSettingsShortcut != null) {
            layoutSettingsShortcut.setOnClickListener(v ->
                    startActivity(new Intent(this, SettingsActivity.class)));
        }
    }

    @Override
    public void onBackPressed() {
        if (System.currentTimeMillis() - backPressedTime < BACK_TIMEOUT_MS) {
            if (BluetoothMenuActivity.bleService != null) {
                BluetoothMenuActivity.bleService.disconnect();
                BluetoothMenuActivity.bleService = null;
            }
            super.onBackPressed();
        } else {
            Toast.makeText(this, getString(R.string.press_to_quit), Toast.LENGTH_SHORT).show();
            backPressedTime = System.currentTimeMillis();
        }
    }

    private void checkForAppUpdateOnce() {
        if (updateCheckedThisSession) return;
        updateCheckedThisSession = true;

        UpdateChecker updateChecker = new UpdateChecker(this, UPDATE_JSON_URL);
        updateChecker.setCallback(new UpdateChecker.Callback() {
            @Override
            public void onUpdateCheckCompleted(UpdateChecker.UpdateInfo info) {
                if (isFinishing() || isDestroyed()) return;

                if (info != null && info.hasUpdate) {
                    showUpdateDialog(info);
                }
            }

            @Override
            public void onError(String error) {
                Log.e(TAG, "Update check failed: " + error);
            }
        });
        updateChecker.start();
    }

    private void showUpdateDialog(UpdateChecker.UpdateInfo info) {
        String versionName = info.remoteVersionName == null ? "" : info.remoteVersionName;
        String changelog = info.changelog == null ? "" : info.changelog;
        String apkUrl = info.apkUrl == null ? "" : info.apkUrl;

        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("New Update Available")
                .setMessage(
                        "Version: " + versionName + "\n\n" +
                                "Changelog:\n" + changelog + "\n\n" +
                                "Download and install now?"
                )
                .setPositiveButton("Download", (dialog, which) ->
                        UpdateManager.downloadAndInstall(this, apkUrl))
                .setNegativeButton("Later", null)
                .setCancelable(false)
                .show();
    }
}