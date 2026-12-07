package com.example.magnetometer;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class UpdateChecker {

    private static final String TAG = "UpdateChecker";

    private final Context context;
    private final String jsonUrl;
    private Callback callback;

    public interface Callback {
        void onUpdateCheckCompleted(UpdateInfo info);
        void onError(String error);
    }

    public UpdateChecker(Context context, String jsonUrl) {
        this.context = context.getApplicationContext();
        this.jsonUrl = jsonUrl;
    }

    public void setCallback(Callback callback) {
        this.callback = callback;
    }

    public void start() {
        new Thread(() -> {
            try {
                int currentCode = getCurrentVersionCode();
                JSONObject json = fetchJson(jsonUrl);

                if (json == null) {
                    postError("Update bilgisi alınamadı.");
                    return;
                }

                int remoteCode = json.optInt("versionCode", 0);
                String remoteName = json.optString("version", "");
                String apkUrl = json.optString("url", "");
                String changelog = json.optString("notes", "");
                boolean mandatory = json.optBoolean("mandatory", false);

                boolean hasUpdate = remoteCode > currentCode;

                Log.d(TAG, "Current versionCode: " + currentCode);
                Log.d(TAG, "Remote versionCode: " + remoteCode);
                Log.d(TAG, "Remote version: " + remoteName);
                Log.d(TAG, "APK URL: " + apkUrl);
                Log.d(TAG, "Mandatory: " + mandatory);

                UpdateInfo info = new UpdateInfo(
                        hasUpdate,
                        remoteCode,
                        remoteName,
                        apkUrl,
                        changelog,
                        mandatory
                );

                if (callback != null) {
                    new Handler(Looper.getMainLooper()).post(() ->
                            callback.onUpdateCheckCompleted(info));
                }

            } catch (Exception e) {
                Log.e(TAG, "Update check failed", e);
                postError("Update kontrol hatası: " + e.getMessage());
            }
        }).start();
    }

    private void postError(String message) {
        if (callback != null) {
            new Handler(Looper.getMainLooper()).post(() ->
                    callback.onError(message));
        }
    }

    private int getCurrentVersionCode() {
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo pi = pm.getPackageInfo(context.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return (int) pi.getLongVersionCode();
            } else {
                return pi.versionCode;
            }
        } catch (PackageManager.NameNotFoundException e) {
            Log.e(TAG, "Package not found", e);
            return 0;
        }
    }

    @Nullable
    private JSONObject fetchJson(String urlString) throws IOException, JSONException {
        HttpURLConnection conn = null;

        try {
            URL url = new URL(urlString);
            conn = (HttpURLConnection) url.openConnection();
            conn.setReadTimeout(10000);
            conn.setConnectTimeout(15000);
            conn.setRequestMethod("GET");
            conn.setDoInput(true);
            conn.connect();

            int responseCode = conn.getResponseCode();
            Log.d(TAG, "JSON response code: " + responseCode);

            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP error code: " + responseCode);
            }

            try (InputStream is = conn.getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(is))) {

                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }

                String jsonText = sb.toString();
                Log.d(TAG, "JSON response: " + jsonText);

                return new JSONObject(jsonText);
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    public static class UpdateInfo {
        public final boolean hasUpdate;
        public final int remoteVersionCode;
        public final String remoteVersionName;
        public final String apkUrl;
        public final String changelog;
        public final boolean mandatory;

        public UpdateInfo(boolean hasUpdate,
                          int remoteVersionCode,
                          String remoteVersionName,
                          String apkUrl,
                          String changelog,
                          boolean mandatory) {
            this.hasUpdate = hasUpdate;
            this.remoteVersionCode = remoteVersionCode;
            this.remoteVersionName = remoteVersionName;
            this.apkUrl = apkUrl;
            this.changelog = changelog;
            this.mandatory = mandatory;
        }
    }
}