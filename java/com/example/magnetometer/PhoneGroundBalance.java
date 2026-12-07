package com.example.magnetometer;

public class PhoneGroundBalance {

    private float sumX = 0f;
    private float sumY = 0f;
    private float sumZ = 0f;
    private int sampleCount = 0;

    private float baselineX = 0f;
    private float baselineY = 0f;
    private float baselineZ = 0f;
    private float baselineTotal = 0f;

    private boolean calibrated = false;

    public void addSample(float x, float y, float z) {
        sumX += x;
        sumY += y;
        sumZ += z;
        sampleCount++;
    }

    public boolean hasEnoughSamples() {
        return sampleCount >= 100;
    }

    public int getSampleCount() {
        return sampleCount;
    }

    public boolean calibrate() {
        if (sampleCount < 100) return false;

        baselineX = sumX / sampleCount;
        baselineY = sumY / sampleCount;
        baselineZ = sumZ / sampleCount;

        baselineTotal = (float) Math.sqrt(
                baselineX * baselineX +
                        baselineY * baselineY +
                        baselineZ * baselineZ
        );

        calibrated = true;
        return true;
    }

    public float getBaselineX() {
        return baselineX;
    }

    public float getBaselineY() {
        return baselineY;
    }

    public float getBaselineZ() {
        return baselineZ;
    }

    public float getBaselineTotal() {
        return baselineTotal;
    }

    public boolean isCalibrated() {
        return calibrated;
    }

    public void reset() {
        sumX = 0f;
        sumY = 0f;
        sumZ = 0f;
        sampleCount = 0;

        baselineX = 0f;
        baselineY = 0f;
        baselineZ = 0f;
        baselineTotal = 0f;

        calibrated = false;
    }
}