package com.example.magnetometer;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

public class PhoneMagnetometerEngine implements SensorEventListener {

    public interface Listener {
        void onMagnetometerData(
                float magX,
                float magY,
                float magZ,
                float totalField,
                float filteredTotal,
                float anomaly,
                float accuracy
        );
    }

    private final SensorManager sensorManager;
    private final Sensor magnetometer;

    private Listener listener;

    private float baselineTotal = 0f;
    private boolean baselineReady = false;

    private float filteredTotal = 0f;
    private boolean firstSample = true;

    private static final float FILTER_ALPHA = 0.15f;

    public PhoneMagnetometerEngine(Context context) {
        sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
    }

    public boolean isAvailable() {
        return magnetometer != null;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void start() {
        if (magnetometer == null) return;

        sensorManager.registerListener(
                this,
                magnetometer,
                SensorManager.SENSOR_DELAY_GAME
        );
    }

    public void stop() {
        sensorManager.unregisterListener(this);
    }

    public void setBaseline(float x, float y, float z) {
        baselineTotal = (float) Math.sqrt(x * x + y * y + z * z);
        baselineReady = true;
    }

    public void clearBaseline() {
        baselineReady = false;
        baselineTotal = 0f;
    }

    public boolean isBaselineReady() {
        return baselineReady;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() != Sensor.TYPE_MAGNETIC_FIELD) return;
        if (listener == null) return;

        float x = event.values[0];
        float y = event.values[1];
        float z = event.values[2];

        float total = (float) Math.sqrt(x * x + y * y + z * z);

        if (firstSample) {
            filteredTotal = total;
            firstSample = false;
        } else {
            filteredTotal = filteredTotal + FILTER_ALPHA * (total - filteredTotal);
        }

        float anomaly = baselineReady ? filteredTotal - baselineTotal : 0f;

        listener.onMagnetometerData(
                x,
                y,
                z,
                total,
                filteredTotal,
                anomaly,
                event.accuracy
        );
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
}