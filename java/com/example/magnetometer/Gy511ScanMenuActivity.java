package com.example.magnetometer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.Locale;

public class Gy511ScanMenuActivity extends AppCompatActivity {

    // ==================== Ayarlar ====================

    private static final int REFERENCE_SAMPLE_COUNT = 10;
    private static final long DATA_TIMEOUT_MS = 3000L;

    private static final int COLOR_POSITIVE =
            Color.rgb(255, 112, 112);

    private static final int COLOR_NEGATIVE =
            Color.rgb(100, 181, 246);

    private static final int COLOR_NEUTRAL =
            Color.rgb(0, 230, 118);

    private static final int COLOR_BACKGROUND =
            Color.rgb(18, 18, 18);

    // ==================== BLE ====================

    private BluetoothLeService service;

    private final Handler uiHandler =
            new Handler(Looper.getMainLooper());

    private volatile boolean screenActive = false;

    private boolean streamRequested = false;
    private boolean staleWarningShown = false;
    private boolean invalidWarningShown = false;

    private long lastDataTime = 0L;
    private long streamStartTime = 0L;

    // ==================== Referans ====================

    private boolean referenceReady = false;
    private int referenceSamples = 0;

    private double sumX = 0.0;
    private double sumY = 0.0;
    private double sumZ = 0.0;
    private double sumTotal = 0.0;

    private double referenceX = 0.0;
    private double referenceY = 0.0;
    private double referenceZ = 0.0;
    private double referenceTotal = 0.0;

    // ==================== Ekran ====================

    private TextView txtDelta;
    private TextView txtX;
    private TextView txtY;
    private TextView txtZ;

    private Button btnCalibrate;
    private Button btnClear;

    private DeltaChartView chartView;

    // ==================== BLE Callback ====================

    private final BluetoothLeService.DataCallback bleCallback =
            new BluetoothLeService.DataCallback() {

                @Override
                public void onDataReceived(String line) {
                    if (!screenActive || line == null) {
                        return;
                    }

                    uiHandler.post(() -> {
                        if (screenActive) {
                            processPacket(line);
                        }
                    });
                }

                @Override
                public void onStateChanged(
                        BluetoothLeService.StatusSnapshot snapshot
                ) {
                    if (!screenActive || snapshot == null) {
                        return;
                    }

                    uiHandler.post(() -> {
                        if (screenActive) {
                            handleConnectionState(snapshot);
                        }
                    });
                }
            };

    // ==================== Veri kontrolü ====================

    private final Runnable dataWatchdog = new Runnable() {
        @Override
        public void run() {
            if (!screenActive) {
                return;
            }

            if (streamRequested && isBleReady()) {
                long lastTime = lastDataTime != 0L
                        ? lastDataTime
                        : streamStartTime;

                long elapsed =
                        SystemClock.elapsedRealtime() - lastTime;

                if (elapsed >= DATA_TIMEOUT_MS) {
                    markMeasurementsStale();

                    if (!referenceReady) {
                        clearReferenceAccumulator();
                    }

                    if (!staleWarningShown) {
                        staleWarningShown = true;

                        showToast(
                                "Canlı veri gelmiyor. "
                                        + "Son ölçümler gösteriliyor."
                        );
                    }
                }
            }

            uiHandler.postDelayed(this, 500L);
        }
    };

    // ==================== Yaşam döngüsü ====================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        buildLayout();
    }

    @Override
    protected void onResume() {
        super.onResume();

        screenActive = true;

        streamRequested = false;
        staleWarningShown = false;
        invalidWarningShown = false;

        lastDataTime = 0L;

        service = BluetoothMenuActivity.bleService;

        if (service == null) {
            setCalibrateEnabled(false);
            markMeasurementsStale();

            showToast(
                    "Önce Bluetooth menüsünden "
                            + "Geo-Scan cihazına bağlanın."
            );

        } else {
            service.setCallback(bleCallback);

            handleConnectionState(
                    service.getLastSnapshot()
            );
        }

        uiHandler.removeCallbacks(dataWatchdog);
        uiHandler.post(dataWatchdog);
    }

    @Override
    protected void onPause() {
        screenActive = false;

        uiHandler.removeCallbacksAndMessages(null);

        if (service != null) {
            if (streamRequested && service.isConnected()) {
                service.sendData("AUTO_OFF");
            }

            service.setCallback(null);
        }

        streamRequested = false;

        super.onPause();
    }

    @Override
    protected void onDestroy() {
        screenActive = false;

        uiHandler.removeCallbacksAndMessages(null);

        super.onDestroy();
    }

    // ==================== Ekran tasarımı ====================

    private void buildLayout() {
        ScrollView scroll = new ScrollView(this);

        scroll.setFillViewport(true);
        scroll.setBackgroundColor(COLOR_BACKGROUND);

        LinearLayout content = new LinearLayout(this);

        content.setOrientation(
                LinearLayout.VERTICAL
        );

        content.setPadding(
                dp(16),
                dp(16),
                dp(16),
                dp(20)
        );

        scroll.addView(
                content,
                new ScrollView.LayoutParams(
                        ScrollView.LayoutParams.MATCH_PARENT,
                        ScrollView.LayoutParams.WRAP_CONTENT
                )
        );

        // ==================== ΔB ====================

        txtDelta = makeText(
                "ΔB: — µT",
                28,
                COLOR_NEUTRAL
        );

        txtDelta.setTypeface(
                null,
                Typeface.BOLD
        );

        txtDelta.setGravity(Gravity.CENTER);

        content.addView(
                txtDelta,
                params(4)
        );

        // ==================== X / Y / Z ====================

        LinearLayout axisPanel =
                new LinearLayout(this);

        axisPanel.setOrientation(
                LinearLayout.VERTICAL
        );

        axisPanel.setPadding(
                dp(14),
                dp(14),
                dp(14),
                dp(14)
        );

        GradientDrawable axisBackground =
                new GradientDrawable();

        axisBackground.setColor(
                Color.parseColor("#1B1F26")
        );

        axisBackground.setCornerRadius(
                dp(16)
        );

        axisPanel.setBackground(axisBackground);

        txtX = makeText(
                "X: — µT   |   ΔX: — µT",
                16,
                Color.parseColor("#FFAB91")
        );

        txtY = makeText(
                "Y: — µT   |   ΔY: — µT",
                16,
                Color.parseColor("#80CBC4")
        );

        txtZ = makeText(
                "Z: — µT   |   ΔZ: — µT",
                16,
                Color.parseColor("#90CAF9")
        );

        axisPanel.addView(
                txtX,
                params(0)
        );

        axisPanel.addView(
                txtY,
                params(12)
        );

        axisPanel.addView(
                txtZ,
                params(12)
        );

        content.addView(
                axisPanel,
                params(18)
        );

        // ==================== Canlı grafik ====================

        chartView = new DeltaChartView(this);

        LinearLayout.LayoutParams chartParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(260)
                );

        chartParams.topMargin = dp(18);

        content.addView(
                chartView,
                chartParams
        );

        // ==================== Düğmeler ====================

        LinearLayout buttonRow =
                new LinearLayout(this);

        buttonRow.setOrientation(
                LinearLayout.HORIZONTAL
        );

        buttonRow.setGravity(
                Gravity.CENTER_VERTICAL
        );

        btnCalibrate = createActionButton(
                "Calibrate"
        );

        btnCalibrate.setEnabled(false);
        btnCalibrate.setAlpha(0.5f);

        btnCalibrate.setOnClickListener(v -> {
            if (!isBleReady() || !streamRequested) {
                showToast(
                        "Kalibrasyon için cihaz bağlantısı gerekli."
                );

                return;
            }

            resetReference();

            showToast(
                    "Referans alınırken sensörü sabit tutun."
            );
        });

        LinearLayout.LayoutParams calibrateParams =
                new LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f
                );

        calibrateParams.setMarginEnd(
                dp(6)
        );

        btnCalibrate.setLayoutParams(
                calibrateParams
        );

        buttonRow.addView(btnCalibrate);

        btnClear = createActionButton(
                "Grafiği temizle"
        );

        btnClear.setOnClickListener(
                v -> chartView.clear()
        );

        LinearLayout.LayoutParams clearParams =
                new LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f
                );

        clearParams.setMarginStart(
                dp(6)
        );

        btnClear.setLayoutParams(
                clearParams
        );

        buttonRow.addView(btnClear);

        content.addView(
                buttonRow,
                params(18)
        );

        setContentView(scroll);
    }

    // ==================== Düğme stili ====================

    private Button createActionButton(String text) {
        Button button = new Button(this);

        button.setText(text);
        button.setAllCaps(false);

        button.setTextSize(14);
        button.setTextColor(Color.WHITE);

        button.setTypeface(
                null,
                Typeface.BOLD
        );

        button.setMinWidth(0);
        button.setMinimumWidth(0);

        button.setMinHeight(dp(52));
        button.setMinimumHeight(dp(52));

        button.setPadding(
                dp(10),
                dp(12),
                dp(10),
                dp(12)
        );

        button.setBackgroundTintList(null);

        StateListDrawable background =
                new StateListDrawable();

        background.addState(
                new int[]{
                        -android.R.attr.state_enabled
                },
                createButtonBackground("#424242")
        );

        background.addState(
                new int[]{
                        android.R.attr.state_pressed
                },
                createButtonBackground("#0D47A1")
        );

        background.addState(
                new int[]{},
                createButtonBackground("#1565C0")
        );

        button.setBackground(background);

        return button;
    }

    private GradientDrawable createButtonBackground(
            String color
    ) {
        GradientDrawable drawable =
                new GradientDrawable();

        drawable.setShape(
                GradientDrawable.RECTANGLE
        );

        drawable.setColor(
                Color.parseColor(color)
        );

        drawable.setCornerRadius(
                dp(16)
        );

        return drawable;
    }

    // ==================== BLE yönetimi ====================

    private boolean isBleReady() {
        return service != null
                && service.isConnected()
                && service.isNotificationsReady();
    }

    private void handleConnectionState(
            BluetoothLeService.StatusSnapshot snapshot
    ) {
        if (snapshot == null) {
            setCalibrateEnabled(false);
            return;
        }

        if (snapshot.state
                == BluetoothLeService.ConnectionState.READY
                && isBleReady()) {

            setCalibrateEnabled(true);

            if (!streamRequested) {
                resetReference();

                streamRequested = true;

                staleWarningShown = false;
                invalidWarningShown = false;

                lastDataTime = 0L;

                streamStartTime =
                        SystemClock.elapsedRealtime();

                // Bu ekran X/Y/Z ister.
                // Standart grid ekranları AUTO_ON kullanmaya devam eder.
                service.sendData("XYZ_ON");
            }

        } else {
            boolean wasStreaming = streamRequested;

            streamRequested = false;
            lastDataTime = 0L;

            setCalibrateEnabled(false);
            markMeasurementsStale();

            if (wasStreaming) {
                showToast(
                        "Cihaz bağlantısı kesildi; "
                                + "son ölçümler korunuyor."
                );
            }
        }
    }

    private void setCalibrateEnabled(boolean enabled) {
        if (btnCalibrate == null) {
            return;
        }

        btnCalibrate.setEnabled(enabled);
        btnCalibrate.setAlpha(
                enabled ? 1f : 0.5f
        );
    }

    // ==================== Referans yönetimi ====================

    private void clearReferenceAccumulator() {
        referenceSamples = 0;

        sumX = 0.0;
        sumY = 0.0;
        sumZ = 0.0;
        sumTotal = 0.0;
    }

    private void resetReference() {
        referenceReady = false;

        clearReferenceAccumulator();

        txtDelta.setText(
                "ΔB: — µT"
        );

        txtDelta.setTextColor(
                COLOR_NEUTRAL
        );

        txtX.setText(
                "X: — µT   |   ΔX: — µT"
        );

        txtY.setText(
                "Y: — µT   |   ΔY: — µT"
        );

        txtZ.setText(
                "Z: — µT   |   ΔZ: — µT"
        );

        chartView.clear();

        // Yalnızca bu ekrandaki referans yenilenir.
        // ESP32'ye C veya CALIBRATE komutu gönderilmez.
    }

    // ==================== Veri işleme ====================

    private void processPacket(String line) {
        if (!streamRequested || !isBleReady()) {
            return;
        }

        String packet = line.trim();

        if (packet.isEmpty() || packet.length() > 64) {
            handleInvalidPacket();
            return;
        }

        String[] parts = packet.split(",", -1);

        if (parts.length != 3) {
            handleInvalidPacket();
            return;
        }

        final int rawX;
        final int rawY;
        final int rawZ;

        try {
            rawX = Integer.parseInt(
                    parts[0].trim()
            );

            rawY = Integer.parseInt(
                    parts[1].trim()
            );

            rawZ = Integer.parseInt(
                    parts[2].trim()
            );

        } catch (NumberFormatException e) {
            handleInvalidPacket();
            return;
        }

        if (!validRaw(rawX)
                || !validRaw(rawY)
                || !validRaw(rawZ)) {

            handleInvalidPacket();
            return;
        }

        double x = rawX / 11.0;
        double y = rawY / 11.0;
        double z = rawZ / 9.8;

        double total = Math.sqrt(
                x * x + y * y + z * z
        );

        long now = SystemClock.elapsedRealtime();

        // Uzun veri boşluğunun iki tarafındaki örnekleri
        // tek bir referans penceresinde birleştirme.
        if (!referenceReady
                && lastDataTime != 0L
                && now - lastDataTime >= DATA_TIMEOUT_MS) {

            clearReferenceAccumulator();
        }

        lastDataTime = now;

        staleWarningShown = false;

        setMeasurementsFresh();

        if (!referenceReady) {
            collectReference(
                    x,
                    y,
                    z,
                    total
            );

            return;
        }

        showMeasurement(
                x,
                y,
                z,
                total
        );
    }

    private boolean validRaw(int value) {
        return value >= -2048 && value <= 2047;
    }

    private void collectReference(
            double x,
            double y,
            double z,
            double total
    ) {
        sumX += x;
        sumY += y;
        sumZ += z;
        sumTotal += total;

        ++referenceSamples;

        txtX.setText(
                formatAxisWithoutDelta("X", x)
        );

        txtY.setText(
                formatAxisWithoutDelta("Y", y)
        );

        txtZ.setText(
                formatAxisWithoutDelta("Z", z)
        );

        txtDelta.setText(
                "Calibrate "
                        + referenceSamples
                        + "/"
                        + REFERENCE_SAMPLE_COUNT
        );

        txtDelta.setTextColor(
                COLOR_NEUTRAL
        );

        if (referenceSamples < REFERENCE_SAMPLE_COUNT) {
            return;
        }

        referenceX = sumX / referenceSamples;
        referenceY = sumY / referenceSamples;
        referenceZ = sumZ / referenceSamples;
        referenceTotal = sumTotal / referenceSamples;

        referenceReady = true;

        // Gerçek son ölçümün, alınan ortalamadan farkını göster.
        showMeasurement(
                x,
                y,
                z,
                total
        );
    }

    private void showMeasurement(
            double x,
            double y,
            double z,
            double total
    ) {
        double deltaX = x - referenceX;
        double deltaY = y - referenceY;
        double deltaZ = z - referenceZ;

        double deltaTotal =
                total - referenceTotal;

        txtX.setText(
                formatAxis(
                        "X",
                        x,
                        deltaX
                )
        );

        txtY.setText(
                formatAxis(
                        "Y",
                        y,
                        deltaY
                )
        );

        txtZ.setText(
                formatAxis(
                        "Z",
                        z,
                        deltaZ
                )
        );

        txtDelta.setText(
                String.format(
                        Locale.getDefault(),
                        "ΔB: %+.2f µT",
                        deltaTotal
                )
        );

        // Bu sınır yalnızca iki ondalıklı gösterimin
        // sıfıra yakın rengini belirler; algılama eşiği değildir.
        if (Math.abs(deltaTotal) < 0.005) {
            txtDelta.setTextColor(
                    COLOR_NEUTRAL
            );

        } else if (deltaTotal > 0.0) {
            txtDelta.setTextColor(
                    COLOR_POSITIVE
            );

        } else {
            txtDelta.setTextColor(
                    COLOR_NEGATIVE
            );
        }

        chartView.addValue(
                (float) deltaTotal
        );
    }

    private void handleInvalidPacket() {
        if (invalidWarningShown) {
            return;
        }

        invalidWarningShown = true;

        showToast(
                "X/Y/Z paketi bekleniyor. "
                        + "ESP32 firmware'inde XYZ_ON desteğini kontrol edin."
        );
    }

    private String formatAxisWithoutDelta(
            String name,
            double value
    ) {
        return String.format(
                Locale.getDefault(),
                "%s: %+.2f µT   |   Δ%s: — µT",
                name,
                value,
                name
        );
    }

    private String formatAxis(
            String name,
            double value,
            double delta
    ) {
        return String.format(
                Locale.getDefault(),
                "%s: %+.2f µT   |   Δ%s: %+.2f µT",
                name,
                value,
                name,
                delta
        );
    }

    // ==================== Veri güncelliği ====================

    private void setMeasurementsFresh() {
        txtDelta.setAlpha(1f);

        txtX.setAlpha(1f);
        txtY.setAlpha(1f);
        txtZ.setAlpha(1f);

        chartView.setAlpha(1f);
    }

    private void markMeasurementsStale() {
        if (txtDelta == null) {
            return;
        }

        txtDelta.setAlpha(0.45f);

        txtX.setAlpha(0.45f);
        txtY.setAlpha(0.45f);
        txtZ.setAlpha(0.45f);

        chartView.setAlpha(0.45f);
    }

    // ==================== Yardımcılar ====================

    private void showToast(String message) {
        if (!screenActive) {
            return;
        }

        Toast.makeText(
                this,
                message,
                Toast.LENGTH_LONG
        ).show();
    }

    private TextView makeText(
            String text,
            float size,
            int color
    ) {
        TextView view =
                new TextView(this);

        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);

        view.setGravity(
                Gravity.START
        );

        return view;
    }

    private LinearLayout.LayoutParams params(
            int topDp
    ) {
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );

        params.topMargin = dp(topDp);

        return params;
    }

    private int dp(int value) {
        return Math.round(
                value
                        * getResources()
                        .getDisplayMetrics()
                        .density
        );
    }

    // ==================== Canlı grafik ====================

    private static class DeltaChartView extends View {

        private static final int CAPACITY = 120;

        private final float[] values =
                new float[CAPACITY];

        private int count = 0;
        private int nextIndex = 0;

        private final float density;

        private final Paint gridPaint =
                new Paint(Paint.ANTI_ALIAS_FLAG);

        private final Paint linePaint =
                new Paint(Paint.ANTI_ALIAS_FLAG);

        private final Paint textPaint =
                new Paint(Paint.ANTI_ALIAS_FLAG);

        DeltaChartView(Context context) {
            super(context);

            density = getResources()
                    .getDisplayMetrics()
                    .density;

            setBackground(
                    createChartBackground()
            );

            gridPaint.setStrokeWidth(
                    density
            );

            linePaint.setStrokeWidth(
                    2f * density
            );

            linePaint.setStrokeCap(
                    Paint.Cap.ROUND
            );

            textPaint.setTextSize(
                    11f * density
            );

            textPaint.setColor(
                    Color.LTGRAY
            );

            setContentDescription(
                    "Referansa göre pozitif ve negatif "
                            + "manyetik alan değişimi"
            );
        }

        private GradientDrawable createChartBackground() {
            GradientDrawable background =
                    new GradientDrawable();

            background.setColor(
                    Color.parseColor("#1B1F26")
            );

            background.setCornerRadius(
                    16f * density
            );

            return background;
        }

        void addValue(float value) {
            if (Float.isNaN(value)
                    || Float.isInfinite(value)) {
                return;
            }

            values[nextIndex] = value;

            nextIndex =
                    (nextIndex + 1) % CAPACITY;

            if (count < CAPACITY) {
                ++count;
            }

            invalidate();
        }

        void clear() {
            count = 0;
            nextIndex = 0;

            invalidate();
        }

        private float valueAt(int position) {
            int first =
                    (nextIndex - count + CAPACITY)
                            % CAPACITY;

            return values[
                    (first + position) % CAPACITY
                    ];
        }

        private float xAt(
                int position,
                float left,
                float right
        ) {
            if (count <= 1) {
                return right;
            }

            return left
                    + position
                    * (right - left)
                    / (count - 1);
        }

        private float yAt(
                float value,
                float top,
                float bottom,
                float range
        ) {
            float middle =
                    (top + bottom) / 2f;

            return middle
                    - value
                    / range
                    * (bottom - top)
                    / 2f;
        }

        private int colorFor(float value) {
            if (Math.abs(value) < 0.005f) {
                return COLOR_NEUTRAL;
            }

            return value > 0f
                    ? COLOR_POSITIVE
                    : COLOR_NEGATIVE;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);

            float left =
                    72f * density;

            float right =
                    getWidth() - 12f * density;

            float top =
                    22f * density;

            float bottom =
                    getHeight() - 28f * density;

            if (right <= left || bottom <= top) {
                return;
            }

            float maxAbs = 0f;

            for (int i = 0; i < count; ++i) {
                maxAbs = Math.max(
                        maxAbs,
                        Math.abs(valueAt(i))
                );
            }

            // Simetrik otomatik ölçek:
            // sıfır çizgisi her zaman ortada kalır.
            float range = Math.max(
                    1f,
                    maxAbs * 1.15f
            );

            drawGrid(
                    canvas,
                    left,
                    right,
                    top,
                    bottom,
                    range
            );

            if (count == 0) {
                return;
            }

            if (count == 1) {
                float value =
                        valueAt(0);

                linePaint.setColor(
                        colorFor(value)
                );

                canvas.drawCircle(
                        right,
                        yAt(
                                value,
                                top,
                                bottom,
                                range
                        ),
                        3f * density,
                        linePaint
                );

                return;
            }

            for (int i = 1; i < count; ++i) {
                float previous =
                        valueAt(i - 1);

                float current =
                        valueAt(i);

                float x1 =
                        xAt(i - 1, left, right);

                float x2 =
                        xAt(i, left, right);

                float y1 = yAt(
                        previous,
                        top,
                        bottom,
                        range
                );

                float y2 = yAt(
                        current,
                        top,
                        bottom,
                        range
                );

                boolean crossesZero =
                        (previous < 0f && current > 0f)
                                || (previous > 0f && current < 0f);

                if (crossesZero) {
                    float fraction =
                            -previous
                                    / (current - previous);

                    float crossX =
                            x1
                                    + fraction * (x2 - x1);

                    float zeroY =
                            (top + bottom) / 2f;

                    linePaint.setColor(
                            colorFor(previous)
                    );

                    canvas.drawLine(
                            x1,
                            y1,
                            crossX,
                            zeroY,
                            linePaint
                    );

                    linePaint.setColor(
                            colorFor(current)
                    );

                    canvas.drawLine(
                            crossX,
                            zeroY,
                            x2,
                            y2,
                            linePaint
                    );

                } else {
                    float signValue =
                            current != 0f
                                    ? current
                                    : previous;

                    linePaint.setColor(
                            colorFor(signValue)
                    );

                    canvas.drawLine(
                            x1,
                            y1,
                            x2,
                            y2,
                            linePaint
                    );
                }
            }
        }

        private void drawGrid(
                Canvas canvas,
                float left,
                float right,
                float top,
                float bottom,
                float range
        ) {
            for (int i = 0; i <= 4; ++i) {
                float fraction =
                        i / 4f;

                float value =
                        range
                                - 2f * range * fraction;

                float y =
                        top
                                + fraction * (bottom - top);

                boolean zeroLine =
                        i == 2;

                gridPaint.setColor(
                        zeroLine
                                ? Color.LTGRAY
                                : Color.parseColor("#39414D")
                );

                gridPaint.setStrokeWidth(
                        zeroLine
                                ? 1.5f * density
                                : density
                );

                canvas.drawLine(
                        left,
                        y,
                        right,
                        y,
                        gridPaint
                );

                canvas.drawText(
                        String.format(
                                Locale.getDefault(),
                                "%+.1f",
                                value
                        ),
                        5f * density,
                        y + 4f * density,
                        textPaint
                );
            }

            canvas.drawText(
                    "ΔB µT",
                    5f * density,
                    13f * density,
                    textPaint
            );

            canvas.drawText(
                    "Eski",
                    left,
                    getHeight() - 7f * density,
                    textPaint
            );

            canvas.drawText(
                    "Yeni",
                    right - 28f * density,
                    getHeight() - 7f * density,
                    textPaint
            );
        }
    }
}