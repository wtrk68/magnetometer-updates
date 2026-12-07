package com.example.magnetometer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

import java.util.Locale;

public class Grid2DView extends View {

    private float[][] gridDataColor;
    private float[][] gridDataOriginal;
    private int       gridWidth;
    private int       gridHeight;
    private float     zoomLevel = 1.0f;

    private final Paint cellPaint   = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint   = new Paint(Paint.ANTI_ALIAS_FLAG);

    private static final float ZOOM_MIN     = 0.5f;
    private static final float ZOOM_MAX     = 5.0f;
    private static final float PADDING      = 20f;
    private static final float TEXT_SCALE   = 0.3f;

    public Grid2DView(Context context, float[][] data, int w, int h) {
        super(context);
        this.gridDataColor    = data;
        this.gridDataOriginal = data;
        this.gridWidth        = w;
        this.gridHeight       = h;
        initPaints();
    }

    // ----------------------------------------------------------------
    // Init
    // ----------------------------------------------------------------
    private void initPaints() {
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setColor(Color.parseColor("#1A1A1A"));
        borderPaint.setStrokeWidth(0.3f);

        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    // ----------------------------------------------------------------
    // Public API
    // ----------------------------------------------------------------
    public void adjustZoom(float factor) {
        zoomLevel = Math.max(ZOOM_MIN, Math.min(ZOOM_MAX, zoomLevel * factor));
        invalidate();
    }

    public void resetZoom() {
        zoomLevel = 1.0f;
        invalidate();
    }

    public void updateData(float[][] dataColor, float[][] dataOriginal, int w, int h) {
        this.gridDataColor    = dataColor;
        this.gridDataOriginal = dataOriginal;
        this.gridWidth        = w;
        this.gridHeight       = h;
        invalidate();
    }

    // ----------------------------------------------------------------
    // Drawing
    // ----------------------------------------------------------------
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (gridDataColor == null || gridWidth <= 0 || gridHeight <= 0) return;

        float cellSize = Math.min(
                (getWidth()  - 2 * PADDING) / gridWidth,
                (getHeight() - 2 * PADDING) / gridHeight
        ) * zoomLevel;

        float startX = (getWidth()  - (cellSize * gridWidth))  / 2f;
        float startY = (getHeight() - (cellSize * gridHeight)) / 2f;

        textPaint.setTextSize(cellSize * TEXT_SCALE);

        for (int r = 0; r < gridHeight; r++) {
            for (int c = 0; c < gridWidth; c++) {
                float val  = (gridDataOriginal != null) ? gridDataOriginal[r][c] : 0f;
                float left = startX + c * cellSize;
                float top  = startY + r * cellSize;

                cellPaint.setColor(renderScientificColor(val));
                canvas.drawRect(left, top, left + cellSize, top + cellSize, cellPaint);
                canvas.drawRect(left, top, left + cellSize, top + cellSize, borderPaint);

                if (gridDataOriginal != null && val != 0f) {
                    canvas.drawText(
                            String.format(Locale.US, "%.1f", val),
                            left + (cellSize / 2f),
                            top  + (cellSize / 2f) * 1.1f,
                            textPaint);
                }
            }
        }
    }

    // ----------------------------------------------------------------
    // Color mapping
    // ----------------------------------------------------------------
    private int renderScientificColor(float val) {
        // Merkez bant: koyu yeşil
        if (val >= -3f && val <= 3f) return Color.rgb(0, 150, 0);

        if (val > 3f) {
            // Pozitif: Yeşil → Sarı-Yeşil → Sarı → Turuncu → Kırmızı
            if (val <= 15f) return interpolate(0, 150, 0,   173, 255, 47,  (val - 3f)  / 12f);
            if (val <= 35f) return interpolate(173, 255, 47, 255, 255, 0,  (val - 15f) / 20f);
            if (val <= 60f) return interpolate(255, 255, 0,  255, 128, 0,  (val - 35f) / 25f);
            return interpolate(255, 128, 0, 255, 0, 0,
                    Math.min(1f, (val - 60f) / 40f));
        } else {
            // Negatif: Yeşil → Turkuaz → Mavi → Lacivert
            float abs = Math.abs(val);
            if (abs <= 15f) return interpolate(0, 150, 0,    0, 255, 255,  (abs - 3f)  / 12f);
            if (abs <= 40f) return interpolate(0, 255, 255,  30, 144, 255, (abs - 15f) / 25f);
            return interpolate(30, 144, 255, 0, 0, 139,
                    Math.min(1f, (abs - 40f) / 60f));
        }
    }

    private int interpolate(int r1, int g1, int b1,
                            int r2, int g2, int b2, float t) {
        return Color.rgb(
                clamp((int)(r1 + (r2 - r1) * t)),
                clamp((int)(g1 + (g2 - g1) * t)),
                clamp((int)(b1 + (b2 - b1) * t)));
    }

    private int clamp(int v) { return Math.max(0, Math.min(255, v)); }
}