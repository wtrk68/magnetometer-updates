package com.example.magnetometer;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class SettingsActivity extends BaseActivity {

    private TextView txtBleStatus;
    private TextView txtCurrentLang;
    private TextView txtLicenseStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        LinearLayout btnBluetooth = findViewById(R.id.btnBluetooth);
        LinearLayout btnLanguage = findViewById(R.id.btnLanguage);
        LinearLayout btnActivation = findViewById(R.id.btnActivation);
        LinearLayout btnAbout = findViewById(R.id.btnAbout);

        txtBleStatus = findViewById(R.id.txtBleStatus);
        txtCurrentLang = findViewById(R.id.txtCurrentLang);
        txtLicenseStatus = findViewById(R.id.txtLicenseStatus);

        if (btnBluetooth != null) {
            btnBluetooth.setOnClickListener(v ->
                    startActivity(new Intent(this, BluetoothMenuActivity.class)));
        }

        if (btnLanguage != null) {
            btnLanguage.setOnClickListener(v ->
                    startActivity(new Intent(this, LanguageActivity.class)));
        }

        if (btnActivation != null) {
            btnActivation.setOnClickListener(v ->
                    startActivity(new Intent(this, LicenseActivity.class)));
        }

        if (btnAbout != null) {
            btnAbout.setOnClickListener(v -> showAboutDialog());
        }

        refreshUpdateStatusInBackground();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateBleStatus();
        updateLanguage();
        updateLicenseStatus();
    }

    private void updateBleStatus() {
        if (txtBleStatus == null) return;

        boolean isConnected = BluetoothMenuActivity.bleService != null
                && BluetoothMenuActivity.bleService.isConnected();

        txtBleStatus.setText("●");
        txtBleStatus.setTextColor(isConnected ? 0xFF00C853 : 0xFFFF4444);
    }

    private void updateLanguage() {
        if (txtCurrentLang == null) return;

        String lang = LocaleHelper.getSavedLanguage(this);
        switch (lang) {
            case "tr":
                txtCurrentLang.setText("Türkçe");
                break;
            case "de":
                txtCurrentLang.setText("Deutsch");
                break;
            case "ar":
                txtCurrentLang.setText("العربية");
                break;
            default:
                txtCurrentLang.setText("English");
                break;
        }
    }

    private void updateLicenseStatus() {
        if (txtLicenseStatus == null) return;

        SharedPreferences prefs = getSharedPreferences("AppPrefs", MODE_PRIVATE);
        boolean isActivated = prefs.getBoolean("is_licensed", false);

        txtLicenseStatus.setText(isActivated ? "✓" : "✗");
        txtLicenseStatus.setTextColor(isActivated ? 0xFF00C853 : 0xFFFF4444);
    }

    private void showAboutDialog() {
        String versionName = getAppVersion();

        SharedPreferences prefs = getSharedPreferences("AppPrefs", MODE_PRIVATE);
        boolean isUpdated = prefs.getBoolean("is_updated", true);

        String versionStatus = isUpdated
                ? getString(R.string.about_status_up_to_date)
                : getString(R.string.about_status_update_available);

        View dialogView = getLayoutInflater().inflate(R.layout.dialog_feedback, null);

        TextView tvAboutInfo = dialogView.findViewById(R.id.tvAboutInfo);
        EditText etFeedbackName = dialogView.findViewById(R.id.etFeedbackName);
        EditText etFeedbackMessage = dialogView.findViewById(R.id.etFeedbackMessage);
        TextView btnCancelFeedback = dialogView.findViewById(R.id.btnCancelFeedback);
        TextView btnSendFeedback = dialogView.findViewById(R.id.btnSendFeedback);

        String aboutText = getString(R.string.about_dialog_info_text, versionStatus);
        tvAboutInfo.setText(aboutText);

        TextView tvAboutTitle = dialogView.findViewById(R.id.tvAboutTitle);
        tvAboutTitle.setText(getString(R.string.about_title_with_version, versionName));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .setCancelable(true)
                .create();

        dialog.setOnShowListener(d -> {
            if (dialog.getWindow() != null) {
                dialog.getWindow().setSoftInputMode(
                        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                );
            }
        });

        btnCancelFeedback.setOnClickListener(v -> dialog.dismiss());

        btnSendFeedback.setOnClickListener(v -> {
            String name = etFeedbackName.getText().toString().trim();
            String message = etFeedbackMessage.getText().toString().trim();

            if (name.isEmpty()) {
                etFeedbackName.setError(getString(R.string.feedback_name_empty));
                etFeedbackName.requestFocus();
                return;
            }

            if (message.isEmpty()) {
                etFeedbackMessage.setError(getString(R.string.feedback_empty));
                etFeedbackMessage.requestFocus();
                return;
            }

            sendFeedback(name, message);
            dialog.dismiss();
        });

        dialog.show();
    }

    private String getAppVersion() {
        try {
            PackageInfo packageInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
            return packageInfo.versionName != null
                    ? packageInfo.versionName
                    : getString(R.string.version_unknown);
        } catch (Exception e) {
            Log.e("SettingsActivity", "Version read error", e);
            return getString(R.string.version_unknown);
        }
    }

    private void refreshUpdateStatusInBackground() {
        try {
            UpdateChecker checker = new UpdateChecker(
                    this,
                    "https://raw.githubusercontent.com/wtrk68/magnetometer-updates/main/version.json"
            );

            checker.setCallback(new UpdateChecker.Callback() {
                @Override
                public void onUpdateCheckCompleted(UpdateChecker.UpdateInfo info) {
                    boolean updated = !info.hasUpdate;
                    SharedPreferences prefs = getSharedPreferences("AppPrefs", MODE_PRIVATE);
                    prefs.edit().putBoolean("is_updated", updated).apply();
                }

                @Override
                public void onError(String error) {
                    SharedPreferences prefs = getSharedPreferences("AppPrefs", MODE_PRIVATE);
                    prefs.edit().putBoolean("is_updated", true).apply();
                    Log.e("SettingsActivity", "Update check error: " + error);
                }
            });

            checker.start();

        } catch (Exception e) {
            Log.e("SettingsActivity", "refreshUpdateStatusInBackground error", e);
        }
    }

    private void sendFeedback(String name, String message) {
        String currentTime = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
                .format(new Date());

        String deviceInfo =
                "App Version: " + getAppVersion() + "\n" +
                        "Manufacturer: " + Build.MANUFACTURER + "\n" +
                        "Model: " + Build.MODEL + "\n" +
                        "Android: " + Build.VERSION.RELEASE + "\n" +
                        "Language: " + LocaleHelper.getSavedLanguage(this) + "\n" +
                        "Time: " + currentTime;

        new Thread(() -> {
            HttpURLConnection connection = null;

            try {
                URL url = new URL("https://script.google.com/macros/s/AKfycbzqE5wLLoRhbfmlwL_n8rsYauMqq0OT9DMmFIdFbJxAvFwoSOitJ9q8O1sNbczsgHIe/exec");
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                connection.setRequestProperty("Accept", "application/json");
                connection.setDoOutput(true);
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(15000);

                JSONObject json = new JSONObject();
                json.put("name", name);
                json.put("message", message);
                json.put("deviceInfo", deviceInfo);
                json.put("licenseStatus", txtLicenseStatus.getText().toString());
                json.put("language", LocaleHelper.getSavedLanguage(this));
                json.put("appVersion", getAppVersion());

                OutputStream os = connection.getOutputStream();
                os.write(json.toString().getBytes("UTF-8"));
                os.flush();
                os.close();

                int responseCode = connection.getResponseCode();

                InputStream inputStream;
                if (responseCode >= 200 && responseCode < 300) {
                    inputStream = connection.getInputStream();
                } else {
                    inputStream = connection.getErrorStream();
                }

                BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream));
                StringBuilder response = new StringBuilder();
                String line;

                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }

                reader.close();

                String responseText = response.toString();
                Log.d("SettingsActivity", "Feedback response: " + responseText);

                runOnUiThread(() -> {
                    if (responseCode >= 200 && responseCode < 300
                            && responseText.contains("\"success\":true")) {
                        Toast.makeText(this, getString(R.string.feedback_sent), Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(this, getString(R.string.feedback_failed), Toast.LENGTH_SHORT).show();
                    }
                });

            } catch (Exception e) {
                Log.e("SettingsActivity", "Feedback send error", e);
                runOnUiThread(() ->
                        Toast.makeText(this, getString(R.string.feedback_failed), Toast.LENGTH_SHORT).show()
                );
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }).start();
    }
}