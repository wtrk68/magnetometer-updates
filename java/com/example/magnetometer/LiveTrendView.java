package com.example.magnetometer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

public class LiveTrendView extends View {

    private static final int MAX_POINTS = 40;

    private final List<Float> points = new ArrayList<>();

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path linePath = new Path();
    private final Path fillPath = new Path();

    public LiveTrendView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        gridPaint.setColor(Color.parseColor("#33FFFFFF"));
        gridPaint.setStrokeWidth(2f);
        gridPaint.setStyle(Paint.Style.STROKE);

        linePaint.setColor(Color.parseColor("#00E676"));
        linePaint.setStrokeWidth(5f);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);

        fillPaint.setColor(Color.parseColor("#2200E676"));
        fillPaint.setStyle(Paint.Style.FILL);

        borderPaint.setColor(Color.parseColor("#55FFFFFF"));
        borderPaint.setStrokeWidth(2f);
        borderPaint.setStyle(Paint.Style.STROKE);
    }

    public void addPoint(float value) {
        points.add(value);
        if (points.size() > MAX_POINTS) {
            points.remove(0);
        }
        invalidate();
    }

    public void clearData() {
        points.clear();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        float w = getWidth();
        float h = getHeight();
        float left = 20f;
        float top = 20f;
        float right = w - 20f;
        float bottom = h - 20f;

        canvas.drawRect(left, top, right, bottom, borderPaint);

        float row1 = top + (bottom - top) * 0.25f;
        float row2 = top + (bottom - top) * 0.50f;
        float row3 = top + (bottom - top) * 0.75f;

        canvas.drawLine(left, row1, right, row1, gridPaint);
        canvas.drawLine(left, row2, right, row2, gridPaint);
        canvas.drawLine(left, row3, right, row3, gridPaint);

        if (points.size() < 2) {
            return;
        }

        float min = points.get(0);
        float max = points.get(0);

        for (Float v : points) {
            if (v < min) min = v;
            if (v > max) max = v;
        }

        if (Math.abs(max - min) < 0.001f) {
            max += 1f;
            min -= 1f;
        }

        linePath.reset();
        fillPath.reset();

        for (int i = 0; i < points.size(); i++) {
            float x = left + ((right - left) * i / (MAX_POINTS - 1f));
            float normalized = (points.get(i) - min) / (max - min);
            float y = bottom - normalized * (bottom - top);

            if (i == 0) {
                linePath.moveTo(x, y);
                fillPath.moveTo(x, bottom);
                fillPath.lineTo(x, y);
            } else {
                linePath.lineTo(x, y);
                fillPath.lineTo(x, y);
            }
        }

        float lastX = left + ((right - left) * (points.size() - 1) / (MAX_POINTS - 1f));
        fillPath.lineTo(lastX, bottom);
        fillPath.close();

        canvas.drawPath(fillPath, fillPaint);
        canvas.drawPath(linePath, linePaint);
    }
}