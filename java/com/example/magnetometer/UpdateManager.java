package com.example.magnetometer;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.util.Log;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;

public class UpdateManager {

    private static final String TAG = "UpdateManager";

    public static void downloadAndInstall(Activity activity, String apkUrl) {
        Log.d(TAG, "downloadAndInstall() apkUrl = " + apkUrl);

        if (apkUrl == null || apkUrl.trim().isEmpty()) {
            Toast.makeText(activity, "Geçersiz APK bağlantısı", Toast.LENGTH_SHORT).show();
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!activity.getPackageManager().canRequestPackageInstalls()) {
                Intent settingsIntent = new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                settingsIntent.setData(Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(settingsIntent);
                Toast.makeText(activity, "Lütfen bu uygulama için yükleme izni verin ve tekrar deneyin.", Toast.LENGTH_LONG).show();
                return;
            }
        }

        String fileName = "magnetometer_update.apk";

        try {
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(apkUrl));
            request.setTitle("Downloading update");
            request.setDescription("Please wait...");
            request.setMimeType("application/vnd.android.package-archive");
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setAllowedOverMetered(true);
            request.setAllowedOverRoaming(true);
            request.setDestinationInExternalFilesDir(
                    activity,
                    Environment.DIRECTORY_DOWNLOADS,
                    fileName
            );

            DownloadManager dm = (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm == null) {
                Toast.makeText(activity, "DownloadManager kullanılamıyor", Toast.LENGTH_SHORT).show();
                return;
            }

            long downloadId = dm.enqueue(request);
            Log.d(TAG, "Download started. ID = " + downloadId);
            Toast.makeText(activity, "İndirme başlatıldı. İlerlemeyi bildirime bakarak görebilirsiniz.", Toast.LENGTH_LONG).show();

            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                    if (id != downloadId) return;

                    try {
                        DownloadManager.Query query = new DownloadManager.Query();
                        query.setFilterById(downloadId);

                        try (Cursor cursor = dm.query(query)) {
                            if (cursor != null && cursor.moveToFirst()) {
                                int statusIndex = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                                int reasonIndex = cursor.getColumnIndex(DownloadManager.COLUMN_REASON);
                                int localUriIndex = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI);

                                int status = cursor.getInt(statusIndex);
                                int reason = reasonIndex != -1 ? cursor.getInt(reasonIndex) : -1;
                                String localUri = localUriIndex != -1 ? cursor.getString(localUriIndex) : null;

                                Log.d(TAG, "Download status = " + status);
                                Log.d(TAG, "Download reason = " + reason);
                                Log.d(TAG, "Download localUri = " + localUri);

                                if (status == DownloadManager.STATUS_SUCCESSFUL) {
                                    File apkFile = new File(
                                            activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                                            fileName
                                    );

                                    Log.d(TAG, "APK path = " + apkFile.getAbsolutePath());
                                    Log.d(TAG, "APK exists = " + apkFile.exists());

                                    if (!apkFile.exists()) {
                                        Toast.makeText(activity, "APK dosyası bulunamadı", Toast.LENGTH_SHORT).show();
                                        return;
                                    }

                                    Uri apkUri = FileProvider.getUriForFile(
                                            activity,
                                            activity.getPackageName() + ".provider",
                                            apkFile
                                    );

                                    Intent install = new Intent(Intent.ACTION_VIEW);
                                    install.setDataAndType(apkUri, "application/vnd.android.package-archive");
                                    install.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);

                                    activity.startActivity(install);

                                } else if (status == DownloadManager.STATUS_FAILED) {
                                    Toast.makeText(activity, "İndirme başarısız oldu. Kod: " + reason, Toast.LENGTH_LONG).show();
                                } else {
                                    Toast.makeText(activity, "İndirme durumu: " + status + " / Kod: " + reason, Toast.LENGTH_LONG).show();
                                }
                            } else {
                                Toast.makeText(activity, "İndirme bilgisi alınamadı", Toast.LENGTH_SHORT).show();
                            }
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Install error", e);
                        Toast.makeText(activity, "Kurulum hatası: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    } finally {
                        try {
                            activity.unregisterReceiver(this);
                        } catch (Exception ignored) {
                        }
                    }
                }
            };

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.registerReceiver(
                        receiver,
                        new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                        Context.RECEIVER_EXPORTED
                );
            } else {
                activity.registerReceiver(
                        receiver,
                        new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
                );
            }

        } catch (Exception e) {
            Log.e(TAG, "Download start error", e);
            Toast.makeText(activity, "İndirme başlatılamadı: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}