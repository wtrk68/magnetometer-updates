package com.example.magnetometer;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.FileProvider;

import com.google.gson.Gson;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

public class BrowseActivity extends BaseActivity {

    private static final String TAG = "BrowseActivity";

    private boolean isFirstLoad = true;
    private LinearLayout layout;
    private File scanDir;

    private ActivityResultLauncher<String[]> importJsonLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(Color.BLACK);
        scrollView.setFillViewport(true);

        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(30, 50, 30, 50);

        scrollView.addView(layout, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        setContentView(scrollView);

        importJsonLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri != null) {
                        handleImportedJson(uri);
                    }
                }
        );

        File pathUpper = new File(getExternalFilesDir(null), "Scans");
        File pathLower = new File(getExternalFilesDir(null), "scans");

        if (pathUpper.exists()) {
            scanDir = pathUpper;
        } else if (pathLower.exists()) {
            scanDir = pathLower;
        } else {
            scanDir = pathUpper;
            scanDir.mkdirs();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadSavedScans();
    }

    private void loadSavedScans() {
        layout.removeAllViews();

        TextView title = new TextView(this);
        title.setText(getString(R.string.browse_title));
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, 40);
        layout.addView(title);

        TextView btnImport = new TextView(this);
        btnImport.setText("📥 " + getString(R.string.import_json));
        btnImport.setTextColor(Color.WHITE);
        btnImport.setTextSize(16);
        btnImport.setGravity(Gravity.CENTER);
        btnImport.setPadding(30, 22, 30, 22);
        btnImport.setBackgroundResource(R.drawable.settings_button_rounded);
        if (btnImport.getBackground() != null) {
            btnImport.getBackground().setTint(Color.parseColor("#1565C0"));
        }

        LinearLayout.LayoutParams importParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        importParams.setMargins(0, 0, 0, 30);
        btnImport.setLayoutParams(importParams);

        btnImport.setOnClickListener(v ->
                importJsonLauncher.launch(new String[]{"application/json", "*/*"})
        );

        layout.addView(btnImport);

        File[] files = scanDir.listFiles(file ->
                file.isFile() &&
                        file.getName().toLowerCase(Locale.getDefault()).endsWith(".json")
        );

        if (files != null && files.length > 0) {
            Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));

            if (isFirstLoad) {
                Toast.makeText(
                        this,
                        files.length + " " + getString(R.string.scans_found),
                        Toast.LENGTH_SHORT
                ).show();
                isFirstLoad = false;
            }

            for (File file : files) {
                layout.addView(createFileEntryView(file));
            }
        } else {
            showEmptyMessage(getString(R.string.no_scans_found));
        }
    }

    private View createFileEntryView(File file) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(20, 30, 20, 30);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.settings_button_rounded);
        if (row.getBackground() != null) {
            row.getBackground().setTint(Color.parseColor("#1A1A1A"));
        }

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        params.setMargins(0, 0, 0, 25);
        row.setLayoutParams(params);

        TextView tvName = new TextView(this);
        tvName.setText("📁 " + file.getName().replace(".json", ""));
        tvName.setTextSize(16);
        tvName.setTextColor(Color.WHITE);
        tvName.setPadding(20, 0, 10, 0);
        tvName.setLayoutParams(new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        ));

        TextView btnShare = createActionButton("📤");
        btnShare.setOnClickListener(v -> shareJsonFile(file));

        TextView btnRename = createActionButton("✏️");
        btnRename.setOnClickListener(v -> promptForRename(file));

        TextView btnDelete = createActionButton("🗑️");
        btnDelete.setOnClickListener(v -> confirmDelete(file));

        row.addView(tvName);
        row.addView(btnShare);
        row.addView(btnRename);
        row.addView(btnDelete);

        row.setOnClickListener(v -> openScanForViewing(file));

        return row;
    }

    private TextView createActionButton(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(18);
        tv.setPadding(20, 10, 20, 10);
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    private void openScanForViewing(File file) {
        try {
            String json = readTextFromFile(file);
            ScanDataModel dataModel = new Gson().fromJson(json, ScanDataModel.class);

            if (!isValidScanData(dataModel)) {
                Toast.makeText(this, getString(R.string.error_invalid_scan), Toast.LENGTH_SHORT).show();
                return;
            }

            Intent intent = new Intent(this, Grid3DActivity.class);
            intent.putExtra("FILE_NAME_TO_SHOW", file.getName());
            intent.putExtra("SCAN_MODEL", dataModel);
            startActivity(intent);

            Log.d(TAG, "Opening scan: " + file.getName());

        } catch (Exception e) {
            Log.e(TAG, "Failed to open scan", e);
            Toast.makeText(
                    this,
                    getString(R.string.error_open_scan) + e.getMessage(),
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    private void shareJsonFile(File file) {
        try {
            Uri uri = FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".fileprovider",
                    file
            );

            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("*/*");  // Her app'i göster
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
            shareIntent.putExtra(Intent.EXTRA_SUBJECT, file.getName());
            shareIntent.putExtra(Intent.EXTRA_TEXT, "Magnetometer scan: " + file.getName());
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            if (shareIntent.resolveActivity(getPackageManager()) != null) {
                startActivity(Intent.createChooser(
                        shareIntent,
                        getString(R.string.share_json) + " (" + file.getName() + ")"
                ));
            } else {
                Toast.makeText(this, "Paylaşım app'i yok. WhatsApp/Telegram kur.", Toast.LENGTH_LONG).show();
                Log.w(TAG, "No sharing apps found");
            }

        } catch (Exception e) {
            Log.e(TAG, "Share failed", e);
            Toast.makeText(this, "Paylaşım hatası: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void handleImportedJson(Uri uri) {
        try {
            String jsonText = readTextFromUri(uri);
            ScanDataModel dataModel = new Gson().fromJson(jsonText, ScanDataModel.class);

            if (!isValidScanData(dataModel)) {
                Toast.makeText(this, getString(R.string.error_invalid_scan), Toast.LENGTH_LONG).show();
                return;
            }

            String fileName = createUniqueImportedFileName();
            File outFile = new File(scanDir, fileName);

            FileOutputStream fos = new FileOutputStream(outFile);
            fos.write(jsonText.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            fos.close();

            Toast.makeText(this, getString(R.string.import_success), Toast.LENGTH_SHORT).show();
            Log.d(TAG, "Imported: " + outFile.getAbsolutePath());

            loadSavedScans();

        } catch (Exception e) {
            Log.e(TAG, "Import failed", e);
            Toast.makeText(
                    this,
                    getString(R.string.import_failed) + e.getMessage(),
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    private String readTextFromUri(Uri uri) throws Exception {
        InputStream inputStream = getContentResolver().openInputStream(uri);
        if (inputStream == null) {
            throw new Exception("InputStream is null");
        }

        BufferedReader reader = new BufferedReader(
                new InputStreamReader(inputStream, StandardCharsets.UTF_8)
        );

        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            sb.append(line);
        }

        reader.close();
        inputStream.close();
        return sb.toString();
    }

    private String readTextFromFile(File file) throws Exception {
        BufferedReader reader = new BufferedReader(new FileReader(file));
        StringBuilder sb = new StringBuilder();
        String line;

        while ((line = reader.readLine()) != null) {
            sb.append(line);
        }

        reader.close();
        return sb.toString();
    }

    private boolean isValidScanData(ScanDataModel model) {
        if (model == null) return false;
        if (model.width <= 0 || model.height <= 0) return false;
        if (model.scanType == null || model.scanType.trim().isEmpty()) return false;
        if (model.scanMode == null || model.scanMode.trim().isEmpty()) return false;
        if (model.gridData == null) return false;
        return model.gridData.length == model.height;
    }

    private String createUniqueImportedFileName() {
        String baseName = "IMPORTED_SCAN";
        File candidate = new File(scanDir, baseName + ".json");
        int index = 1;

        while (candidate.exists()) {
            candidate = new File(scanDir, baseName + "_" + index + ".json");
            index++;
        }

        return candidate.getName();
    }

    private void confirmDelete(File file) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(getString(R.string.dialog_delete_title))
                .setMessage(getString(R.string.dialog_delete_message, file.getName()))
                .setPositiveButton(getString(R.string.btn_delete), (dialog, which) -> deleteScanFile(file))
                .setNegativeButton(getString(R.string.btn_cancel), null)
                .show();
    }

    private void deleteScanFile(File file) {
        if (file.delete()) {
            Toast.makeText(this, getString(R.string.deleted), Toast.LENGTH_SHORT).show();
            Log.d(TAG, "Deleted: " + file.getName());
            loadSavedScans();
        } else {
            Log.w(TAG, "Failed to delete: " + file.getName());
            Toast.makeText(this, getString(R.string.error_delete), Toast.LENGTH_SHORT).show();
        }
    }

    private void promptForRename(File file) {
        EditText input = new EditText(this);
        input.setText(file.getName().replace(".json", ""));
        input.setTextColor(Color.BLACK);

        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.dialog_rename_title))
                .setView(input)
                .setPositiveButton(getString(R.string.btn_save), (dialog, which) -> {
                    String newName = input.getText().toString().trim();
                    if (!newName.isEmpty()) {
                        renameFile(file, newName);
                    }
                })
                .setNegativeButton(getString(R.string.btn_cancel), null)
                .show();
    }

    private void renameFile(File oldFile, String newBaseName) {
        File newFile = new File(scanDir, newBaseName + ".json");

        if (newFile.exists()) {
            Toast.makeText(this, getString(R.string.error_rename), Toast.LENGTH_SHORT).show();
            return;
        }

        if (oldFile.renameTo(newFile)) {
            Log.d(TAG, "Renamed to: " + newFile.getName());
            loadSavedScans();
        } else {
            Log.w(TAG, "Rename failed");
            Toast.makeText(this, getString(R.string.error_rename), Toast.LENGTH_SHORT).show();
        }
    }

    private void showEmptyMessage(String message) {
        TextView tv = new TextView(this);
        tv.setText(message);
        tv.setTextColor(Color.GRAY);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, 100, 0, 0);
        layout.addView(tv);
    }
}