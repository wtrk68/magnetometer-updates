package com.example.magnetometer;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.ToggleButton;

import com.google.gson.Gson;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class Grid3DActivity extends BaseActivity {

    private float[][] gridDataOriginal;
    private int width, height;
    private String scanType;

    private WebView webView3D;
    private TextView tvSensorInfo;
    private Button btnToggleValues, btn2DView, btn3DReset, btn4DView;
    private ToggleButton btnToggleGrid;
    private SeekBar seekBarDepth;
    private TextView tvDepthLabel;
    private LinearLayout layoutDepthControl;

    private boolean is2DMode = false;
    private boolean is4DMode = false;
    private boolean infoVisible = true;

    private ScanDataModel scanModel;

    private static final float[] DEPTH_LEVELS = {0f, 0.5f, 1.0f, 2.0f, 3.0f};
    private static final float[] DEPTH_FACTORS = {1.0f, 0.92f, 0.78f, 0.58f, 0.38f};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_grid_3d);

        if (!loadIntentData()) {
            finish();
            return;
        }

        normalizeGridIfNeeded();
        initUI();
        setupWebView();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (webView3D != null) {
            webView3D.loadUrl("about:blank");
            webView3D.stopLoading();
            webView3D.setWebChromeClient(null);
            webView3D.setWebViewClient(null);
            webView3D.destroy();
            webView3D = null;
        }
    }

    private boolean loadIntentData() {
        Serializable s = getIntent().getSerializableExtra("SCAN_MODEL");
        if (s instanceof ScanDataModel) {
            scanModel = (ScanDataModel) s;
            gridDataOriginal = cloneGrid(scanModel.gridData);
            width = scanModel.width;
            height = scanModel.height;
            scanType = scanModel.scanType;
            return gridDataOriginal != null;
        }

        GridScanActivity src = GridScanActivity.getCurrentInstance();
        if (src != null) {
            gridDataOriginal = cloneGrid(src.getGridData());
            width = src.getGridWidth();
            height = src.getGridHeight();
            scanType = "Manual";

            scanModel = new ScanDataModel(
                    width,
                    height,
                    scanType,
                    "Manual",
                    gridDataOriginal
            );
            return gridDataOriginal != null;
        }

        return false;
    }

    private void normalizeGridIfNeeded() {
        if (gridDataOriginal == null) return;

        for (int r = 0; r < gridDataOriginal.length; r++) {
            for (int c = 0; c < gridDataOriginal[r].length; c++) {
                gridDataOriginal[r][c] = clampSignedScore(gridDataOriginal[r][c]);
            }
        }

        if (scanModel != null) {
            scanModel.gridData = gridDataOriginal;
        }
    }

    private void initUI() {
        tvSensorInfo = findViewById(R.id.tvSensorInfo);
        btnToggleValues = findViewById(R.id.btnToggleValues);
        btn2DView = findViewById(R.id.btn2DView);
        btn4DView = findViewById(R.id.btn4DView);
        btn3DReset = findViewById(R.id.btn3DReset);
        btnToggleGrid = findViewById(R.id.btnToggleGrid);
        webView3D = findViewById(R.id.webView3D);
        seekBarDepth = findViewById(R.id.seekBarDepth);
        tvDepthLabel = findViewById(R.id.tvDepthLabel);
        layoutDepthControl = findViewById(R.id.layoutDepthControl);

        if (layoutDepthControl != null) {
            layoutDepthControl.setVisibility(View.GONE);
        }

        if (tvSensorInfo != null) {
            tvSensorInfo.setText(buildInfoText());
        }

        if (btnToggleGrid != null) {
            btnToggleGrid.setOnCheckedChangeListener((btn, checked) ->
                    evalJS("toggleGrid(" + checked + ");"));
        }

        if (btn4DView != null) {
            btn4DView.setOnClickListener(v -> toggle4DMode(!is4DMode));
        }

        if (btn2DView != null) {
            btn2DView.setOnClickListener(v -> {
                is2DMode = !is2DMode;

                btn2DView.setText(is2DMode
                        ? getString(R.string.btn_3d_view)
                        : getString(R.string.btn_2d_view));

                if (is2DMode && is4DMode) {
                    toggle4DMode(false);
                }

                evalJS("toggleView(" + is2DMode + ");");
            });
        }

        if (btn3DReset != null) {
            btn3DReset.setOnClickListener(v -> {
                evalJS("resetCamera();");

                if (is2DMode) {
                    is2DMode = false;
                    if (btn2DView != null) {
                        btn2DView.setText(getString(R.string.btn_2d_view));
                    }
                    evalJS("toggleView(false);");
                }
            });
        }

        if (btnToggleValues != null) {
            btnToggleValues.setOnClickListener(v -> {
                infoVisible = !infoVisible;

                if (tvSensorInfo != null) {
                    tvSensorInfo.setVisibility(infoVisible ? View.VISIBLE : View.GONE);
                }

                btnToggleValues.setText(infoVisible
                        ? getString(R.string.btn_hide_info)
                        : getString(R.string.btn_show_info));
            });
        }

        if (seekBarDepth != null) {
            seekBarDepth.setMax(DEPTH_LEVELS.length - 1);
            seekBarDepth.setProgress(0);

            if (tvDepthLabel != null) {
                tvDepthLabel.setText(String.format(Locale.US, "Depth: %.1f m", DEPTH_LEVELS[0]));
            }

            seekBarDepth.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    float depth = DEPTH_LEVELS[progress];
                    float factor = DEPTH_FACTORS[progress];

                    if (tvDepthLabel != null) {
                        tvDepthLabel.setText(String.format(Locale.US, "Depth: %.1f m", depth));
                    }

                    evalJS("setDepthLayer(" + progress + "," + factor + ");");
                }

                @Override
                public void onStartTrackingTouch(SeekBar sb) { }

                @Override
                public void onStopTrackingTouch(SeekBar sb) { }
            });
        }
    }

    private void toggle4DMode(boolean enable) {
        is4DMode = enable;

        if (btn4DView != null) {
            btn4DView.setText(enable
                    ? getString(R.string.btn_3d_surface)
                    : getString(R.string.btn_4d_view));

            btn4DView.setBackgroundTintList(ColorStateList.valueOf(
                    enable ? 0xFF004466 : 0xFF222244
            ));
        }

        if (layoutDepthControl != null) {
            layoutDepthControl.setVisibility(enable ? View.VISIBLE : View.GONE);
        }

        if (!enable) {
            if (seekBarDepth != null) {
                seekBarDepth.setProgress(0);
            }
            if (tvDepthLabel != null) {
                tvDepthLabel.setText("Depth: 0.0 m");
            }
        }

        evalJS("toggle4D(" + enable + ");");
    }

    private void setupWebView() {
        if (webView3D == null) return;

        WebSettings ws = webView3D.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setDomStorageEnabled(true);
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);
        ws.setDisplayZoomControls(false);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);

        webView3D.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        webView3D.setBackgroundColor(0xFF000000);

        webView3D.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                sendDataToJS();
            }
        });

        webView3D.loadUrl("file:///android_asset/www/index.html");
    }

    private void sendDataToJS() {
        if (scanModel == null || scanModel.gridData == null) return;

        Map<String, Object> payload = new HashMap<>();
        payload.put("width", scanModel.width);
        payload.put("height", scanModel.height);
        payload.put("scanType", scanModel.scanType);
        payload.put("scanMode", scanModel.scanMode);
        payload.put("gridData", scanModel.gridData);
        payload.put("renderProfile", "fast-response");

        String json = new Gson().toJson(payload);
        evalJS("initScan(" + json + ");");
    }

    private void evalJS(String js) {
        if (webView3D != null) {
            webView3D.post(() -> webView3D.evaluateJavascript(js, null));
        }
    }

    private String buildInfoText() {
        if (gridDataOriginal == null) {
            return getString(R.string.no_data);
        }

        float minVal = Float.MAX_VALUE;
        float maxVal = -Float.MAX_VALUE;

        float sumPositive = 0f;
        int countPositive = 0;

        float sumNegative = 0f;
        int countNegative = 0;

        for (float[] row : gridDataOriginal) {
            if (row == null) continue;

            for (float v : row) {
                if (v < minVal) minVal = v;
                if (v > maxVal) maxVal = v;

                if (v > 5f) {
                    sumPositive += v;
                    countPositive++;
                } else if (v < -5f) {
                    sumNegative += Math.abs(v);
                    countNegative++;
                }
            }
        }

        double depthMeters = estimateDepth(gridDataOriginal);

        String dominantType;
        if (countPositive == 0 && countNegative == 0) {
            dominantType = getString(R.string.indicator_stable);
        } else if (sumPositive >= sumNegative) {
            dominantType = getString(R.string.indicator_metal);
        } else {
            dominantType = getString(R.string.indicator_void);
        }

        return String.format(
                Locale.US,
                "Grid: %dx%d\nType: %s\nMin: %.0f\nMax: %.0f\nDominant: %s\nEstimated depth: %.2f m",
                width,
                height,
                (scanType != null ? scanType : "-"),
                minVal,
                maxVal,
                dominantType,
                depthMeters
        );
    }

    private double estimateDepth(float[][] grid) {
        if (grid == null || grid.length == 0 || width <= 0 || height <= 0) {
            return 0.0;
        }

        int activeCount = 0;
        float totalAbs = 0f;

        for (float[] row : grid) {
            if (row == null) continue;

            for (float v : row) {
                if (Math.abs(v) > 5f) {
                    activeCount++;
                    totalAbs += Math.abs(v);
                }
            }
        }

        if (activeCount == 0) {
            return 0.0;
        }

        float avgAbs = totalAbs / activeCount;
        float spreadRatio = (float) activeCount / (float) (width * height);

        return Math.min(
                (spreadRatio * 30.0 * (100.0 / Math.max(avgAbs, 1f))) / 100.0,
                10.0
        );
    }

    private float[][] cloneGrid(float[][] source) {
        if (source == null) return null;

        float[][] copy = new float[source.length][];
        for (int i = 0; i < source.length; i++) {
            if (source[i] != null) {
                copy[i] = source[i].clone();
            }
        }
        return copy;
    }

    private float clampSignedScore(float value) {
        return Math.max(-100f, Math.min(100f, value));
    }

    @Override
    public void onBackPressed() {
        super.onBackPressed();
    }
}