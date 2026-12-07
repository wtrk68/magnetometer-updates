package com.example.magnetometer;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;

public class CustomGridView extends View {

    private static final int COLOR_BG = Color.parseColor("#0A0A0A");
    private static final int COLOR_UNMEASURED = Color.parseColor("#141414");
    private static final int COLOR_STABLE = Color.rgb(0, 110, 0);

    private int rows = 5, cols = 5;
    private float[][] data;
    private boolean[][] isCellFilled;
    private int selectedRow = 0, selectedCol = 0;

    private Bitmap heatmapBmp;

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint smoothPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);

    private final RectF heatmapRect = new RectF();

    public CustomGridView(Context context, AttributeSet attrs) {
        super(context, attrs);
        initPaints();
    }

    private void initPaints() {
        linePaint.setColor(Color.WHITE);
        linePaint.setStrokeWidth(1.0f);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setAlpha(40);

        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setFakeBoldText(true);
        textPaint.setAlpha(180);

        cursorPaint.setColor(Color.YELLOW);
        cursorPaint.setStyle(Paint.Style.STROKE);
        cursorPaint.setStrokeWidth(5f);

        smoothPaint.setFilterBitmap(true);
        smoothPaint.setDither(true);
    }

    public void setGridSize(int rows, int cols) {
        if (rows <= 0 || cols <= 0) return;

        this.rows = rows;
        this.cols = cols;
        this.data = new float[rows][cols];
        this.isCellFilled = new boolean[rows][cols];

        recreateBitmap();
        requestRedraw();
    }

    public void setSelectedCell(int row, int col) {
        this.selectedRow = row;
        this.selectedCol = col;
        requestRedraw();
    }

    public void setData(int row, int col, float value) {
        if (data == null) return;
        if (row < 0 || row >= rows || col < 0 || col >= cols) return;

        float clamped = clampSignedScore(value);

        data[row][col] = clamped;
        isCellFilled[row][col] = true;

        if (heatmapBmp != null && !heatmapBmp.isRecycled()) {
            heatmapBmp.setPixel(col, row, renderUnifiedColor(clamped, true));
        }

        requestRedraw();
    }

    public float getCellValue(int row, int col) {
        if (data == null) return 0f;
        if (row < 0 || row >= rows || col < 0 || col >= cols) return 0f;
        return data[row][col];
    }

    public void clearGrid() {
        if (data == null) return;

        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                data[r][c] = 0f;
                isCellFilled[r][c] = false;
            }
        }

        recreateBitmap();
        requestRedraw();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        canvas.drawColor(COLOR_BG);
        if (data == null) return;

        float cellSize = Math.min(
                (float) getWidth() / cols,
                (float) getHeight() / rows
        );

        float offsetX = (getWidth() - (cols * cellSize)) / 2f;
        float offsetY = 50f * getResources().getDisplayMetrics().density;

        textPaint.setTextSize(cellSize * 0.25f);

        drawSmoothHeatmap(canvas, offsetX, offsetY, cellSize);
        drawGridLines(canvas, offsetX, offsetY, cellSize);
        drawSelectionCursor(canvas, offsetX, offsetY, cellSize);
    }

    private void drawSmoothHeatmap(Canvas canvas, float offsetX, float offsetY, float cellSize) {
        if (heatmapBmp == null || heatmapBmp.isRecycled()) return;

        heatmapRect.set(
                offsetX,
                offsetY,
                offsetX + (cols * cellSize),
                offsetY + (rows * cellSize)
        );

        canvas.drawBitmap(heatmapBmp, null, heatmapRect, smoothPaint);
    }

    private void drawGridLines(Canvas canvas, float offsetX, float offsetY, float cellSize) {
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                float left = offsetX + (c * cellSize);
                float top = offsetY + (r * cellSize);

                canvas.drawRect(
                        left,
                        top,
                        left + cellSize,
                        top + cellSize,
                        linePaint
                );

                if (isCellFilled[r][c]) {
                    canvas.drawText(
                            String.valueOf(Math.round(data[r][c])),
                            left + (cellSize / 2f),
                            top + (cellSize / 2f) + (textPaint.getTextSize() / 3f),
                            textPaint
                    );
                }
            }
        }
    }

    private void drawSelectionCursor(Canvas canvas, float offsetX, float offsetY, float cellSize) {
        if (selectedRow < 0 || selectedRow >= rows) return;
        if (selectedCol < 0 || selectedCol >= cols) return;

        float left = offsetX + (selectedCol * cellSize);
        float top = offsetY + (selectedRow * cellSize);
        float m = 6f;

        canvas.drawRect(
                left + m,
                top + m,
                left + cellSize - m,
                top + cellSize - m,
                cursorPaint
        );
    }

    private int renderUnifiedColor(float value, boolean measured) {
        if (!measured) {
            return COLOR_UNMEASURED;
        }

        float v = clampSignedScore(value);

        if (v >= -3f && v <= 3f) {
            return COLOR_STABLE;
        }

        if (v < 0f) {
            float a = Math.abs(v);

            if (a <= 20f) {
                return interpolateColor(
                        COLOR_STABLE,
                        Color.rgb(0, 255, 255),
                        (a - 3f) / 17f
                );
            } else if (a <= 45f) {
                return interpolateColor(
                        Color.rgb(0, 255, 255),
                        Color.rgb(0, 128, 255),
                        (a - 20f) / 25f
                );
            } else {
                return interpolateColor(
                        Color.rgb(0, 128, 255),
                        Color.rgb(0, 0, 139),
                        Math.min(1f, (a - 45f) / 55f)
                );
            }
        }

        if (v <= 12f) {
            return interpolateColor(
                    COLOR_STABLE,
                    Color.rgb(255, 255, 0),
                    (v - 3f) / 9f
            );
        } else if (v <= 35f) {
            return interpolateColor(
                    Color.rgb(255, 255, 0),
                    Color.rgb(255, 145, 0),
                    (v - 12f) / 23f
            );
        } else {
            return interpolateColor(
                    Color.rgb(255, 145, 0),
                    Color.rgb(255, 0, 0),
                    Math.min(1f, (v - 35f) / 65f)
            );
        }
    }

    private int interpolateColor(int startColor, int endColor, float t) {
        float clampedT = Math.max(0f, Math.min(1f, t));

        int r = (int) (Color.red(startColor)
                + (Color.red(endColor) - Color.red(startColor)) * clampedT);
        int g = (int) (Color.green(startColor)
                + (Color.green(endColor) - Color.green(startColor)) * clampedT);
        int b = (int) (Color.blue(startColor)
                + (Color.blue(endColor) - Color.blue(startColor)) * clampedT);

        return Color.rgb(clamp255(r), clamp255(g), clamp255(b));
    }

    private float clampSignedScore(float v) {
        return Math.max(-100f, Math.min(100f, v));
    }

    private int clamp255(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private void recreateBitmap() {
        recycleBitmap();

        if (rows <= 0 || cols <= 0) return;

        heatmapBmp = Bitmap.createBitmap(cols, rows, Bitmap.Config.ARGB_8888);

        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (isCellFilled != null && isCellFilled[r][c]) {
                    heatmapBmp.setPixel(c, r, renderUnifiedColor(data[r][c], true));
                } else {
                    heatmapBmp.setPixel(c, r, renderUnifiedColor(0f, false));
                }
            }
        }
    }

    private void recycleBitmap() {
        if (heatmapBmp != null && !heatmapBmp.isRecycled()) {
            heatmapBmp.recycle();
            heatmapBmp = null;
        }
    }

    private void requestRedraw() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
            postInvalidateOnAnimation();
        } else {
            postInvalidate();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        recycleBitmap();
    }
}