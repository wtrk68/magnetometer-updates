package com.example.magnetometer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import java.util.Locale;

public class GridOverlayView extends View {

    private int rows = 5;
    private int cols = 5;
    private float[][] sensorData;
    private boolean[] filled;
    private int activeCell = 0;

    private float dataMin = -100f;
    private float dataMax = 100f;

    private final Paint cellPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyCellPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint legendTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint legendBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint legendFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint activeCellPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF rect = new RectF();
    private final RectF legendRect = new RectF();

    public GridOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        gridPaint.setColor(Color.parseColor("#AA00E5FF"));
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(2f);

        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setFakeBoldText(true);

        emptyCellPaint.setStyle(Paint.Style.FILL);
        emptyCellPaint.setColor(Color.parseColor("#1AFFFFFF"));

        cellPaint.setStyle(Paint.Style.FILL);

        legendTextPaint.setStyle(Paint.Style.FILL);
        legendTextPaint.setColor(Color.WHITE);
        legendTextPaint.setTextSize(28f);

        legendBorderPaint.setStyle(Paint.Style.STROKE);
        legendBorderPaint.setStrokeWidth(2f);
        legendBorderPaint.setColor(Color.parseColor("#66FFFFFF"));

        activeCellPaint.setStyle(Paint.Style.STROKE);
        activeCellPaint.setStrokeWidth(5f);
        activeCellPaint.setColor(Color.WHITE);

        resetGrid(rows, cols);
    }

    public void resetGrid(int rows, int cols) {
        this.rows = rows;
        this.cols = cols;
        this.sensorData = new float[rows][cols];
        this.filled = new boolean[rows * cols];
        this.activeCell = 0;
        this.dataMin = -100f;
        this.dataMax = 100f;
        invalidate();
    }

    public void fillCell(int index, float uTValue) {
        if (index < 0 || index >= rows * cols) return;

        int r = index / cols;
        int c = index % cols;

        sensorData[r][c] = uTValue;
        filled[index] = true;
        recomputeDataRange();
        invalidate();
    }

    public void setActiveCell(int index) {
        activeCell = Math.max(0, Math.min(index, rows * cols - 1));
        invalidate();
    }

    private void recomputeDataRange() {
        boolean hasData = false;
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;

        for (int i = 0; i < filled.length; i++) {
            if (!filled[i]) continue;

            int r = i / cols;
            int c = i % cols;
            float v = sensorData[r][c];

            if (v < min) min = v;
            if (v > max) max = v;
            hasData = true;
        }

        if (!hasData) {
            dataMin = -100f;
            dataMax = 100f;
            return;
        }

        if (Math.abs(max - min) < 0.0001f) {
            float pad = Math.max(1f, Math.abs(max) * 0.1f);
            dataMin = min - pad;
            dataMax = max + pad;
        } else {
            dataMin = min;
            dataMax = max;
        }
    }

    private int valueToColor(float value) {
        float ratio = (value - dataMin) / (dataMax - dataMin);
        ratio = Math.max(0f, Math.min(1f, ratio));

        int r;
        int g;
        int b;

        if (ratio < 0.5f) {
            float t = ratio / 0.5f;
            r = (int) (0 + (255 * t));
            g = (int) (120 + ((220 - 120) * t));
            b = (int) (255 + ((0 - 255) * t));
        } else {
            float t = (ratio - 0.5f) / 0.5f;
            r = 255;
            g = (int) (220 + ((60 - 220) * t));
            b = 0;
        }

        return Color.argb(190, r, g, b);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        int w = getWidth();
        int h = getHeight();

        int gridW = (int) (w * 0.88f);
        int gridH = (int) (h * 0.52f);
        int left = (w - gridW) / 2;
        int top = (int) (h * 0.14f);

        float cellW = gridW / (float) cols;
        float cellH = gridH / (float) rows;
        float radius = Math.min(cellW, cellH) * 0.08f;

        float textSize = Math.min(cellW, cellH) * 0.22f;
        textPaint.setTextSize(textSize);

        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                float l = left + c * cellW;
                float t = top + r * cellH;
                float ri = l + cellW;
                float bo = t + cellH;

                int idx = r * cols + c;
                rect.set(l, t, ri, bo);

                if (filled[idx]) {
                    cellPaint.setColor(valueToColor(sensorData[r][c]));
                    canvas.drawRoundRect(rect, radius, radius, cellPaint);

                    String label = String.format(Locale.US, "%.1f", sensorData[r][c]);
                    textPaint.setColor(Color.WHITE);
                    textPaint.setShadowLayer(4f, 1f, 1f, Color.BLACK);

                    float textY = rect.centerY() - ((textPaint.descent() + textPaint.ascent()) / 2f);
                    canvas.drawText(label, rect.centerX(), textY, textPaint);
                } else {
                    canvas.drawRoundRect(rect, radius, radius, emptyCellPaint);

                    textPaint.setColor(Color.parseColor("#B0BEC5"));
                    textPaint.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT);

                    String label = String.valueOf(idx + 1);
                    float textY = rect.centerY() - ((textPaint.descent() + textPaint.ascent()) / 2f);
                    canvas.drawText(label, rect.centerX(), textY, textPaint);
                }

                canvas.drawRoundRect(rect, radius, radius, gridPaint);

                if (idx == activeCell && !filled[idx]) {
                    canvas.drawRoundRect(rect, radius, radius, activeCellPaint);
                }
            }
        }

        drawLegend(canvas, w, h);
    }

    private void drawLegend(Canvas canvas, int w, int h) {
        float legendLeft = w * 0.12f;
        float legendRight = w * 0.88f;
        float legendTop = h * 0.74f;
        float legendBottom = legendTop + 36f;

        LinearGradient gradient = new LinearGradient(
                legendLeft, legendTop, legendRight, legendTop,
                new int[]{
                        Color.rgb(0, 120, 255),
                        Color.rgb(255, 220, 0),
                        Color.rgb(255, 60, 0)
                },
                null,
                Shader.TileMode.CLAMP
        );
        legendFillPaint.setShader(gradient);

        legendRect.set(legendLeft, legendTop, legendRight, legendBottom);
        canvas.drawRoundRect(legendRect, 18f, 18f, legendFillPaint);
        canvas.drawRoundRect(legendRect, 18f, 18f, legendBorderPaint);

        String minLabel = String.format(Locale.US, "%.1f", dataMin);
        String midLabel = String.format(Locale.US, "%.1f", (dataMin + dataMax) / 2f);
        String maxLabel = String.format(Locale.US, "%.1f", dataMax);

        canvas.drawText(minLabel, legendLeft, legendBottom + 34f, legendTextPaint);
        canvas.drawText(midLabel, (legendLeft + legendRight) / 2f, legendBottom + 34f, legendTextPaint);
        canvas.drawText(maxLabel, legendRight, legendBottom + 34f, legendTextPaint);

        canvas.drawText("Low", legendLeft, legendTop - 12f, legendTextPaint);
        canvas.drawText("High", legendRight - 10f, legendTop - 12f, legendTextPaint);
    }
}