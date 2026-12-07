package com.example.magnetometer;

import android.graphics.Color;

public class SignalInterpreter {

    public enum DetectionType {
        STABLE,
        METAL,
        CAVITY
    }

    public static class Result {
        public final double diff;
        public final double absDiff;
        public final int signedScore;
        public final int absScore;
        public final double pct;
        public final DetectionType type;
        public final boolean isStable;
        public final boolean isMetal;
        public final boolean isCavity;

        public Result(double diff,
                      double absDiff,
                      int signedScore,
                      int absScore,
                      double pct,
                      DetectionType type) {
            this.diff = diff;
            this.absDiff = absDiff;
            this.signedScore = signedScore;
            this.absScore = absScore;
            this.pct = pct;
            this.type = type;
            this.isStable = (type == DetectionType.STABLE);
            this.isMetal = (type == DetectionType.METAL);
            this.isCavity = (type == DetectionType.CAVITY);
        }
    }

    private final int threshold;
    private final double sensitivityMax;
    private final double easingPower;

    public SignalInterpreter(int threshold, double sensitivityMax) {
        this(threshold, sensitivityMax, 1.3);
    }

    public SignalInterpreter(int threshold, double sensitivityMax, double easingPower) {
        this.threshold = threshold;
        this.sensitivityMax = sensitivityMax;
        this.easingPower = easingPower;
    }

    public Result evaluate(double filteredValue, double calibrationValue) {
        double diff = filteredValue - calibrationValue;
        return evaluateDiff(diff);
    }

    public Result evaluateDiff(double diff) {
        double absDiff = Math.abs(diff);

        if (absDiff <= threshold) {
            return new Result(
                    diff,
                    absDiff,
                    0,
                    0,
                    0.5,
                    DetectionType.STABLE
            );
        }

        double clamped = Math.min(absDiff / sensitivityMax, 1.0);
        double eased = 1.0 - Math.pow(1.0 - clamped, easingPower);
        int absScore = clampScore((int) Math.round(eased * 100.0));

        if (diff > 0) {
            return new Result(
                    diff,
                    absDiff,
                    absScore,
                    absScore,
                    0.5 + (eased * 0.5),
                    DetectionType.METAL
            );
        } else {
            return new Result(
                    diff,
                    absDiff,
                    -absScore,
                    absScore,
                    0.5 - (eased * 0.5),
                    DetectionType.CAVITY
            );
        }
    }

    public float toGridValue(Result result) {
        if (result == null) return 0f;
        return (float) result.signedScore;
    }

    public int toJetColor(double pct) {
        pct = clamp01(pct);

        int r, g, b;
        if (pct < 0.25) {
            r = 0;
            g = (int) (255 * (pct / 0.25));
            b = 255;
        } else if (pct < 0.5) {
            r = 0;
            g = 255;
            b = (int) (255 * (1 - ((pct - 0.25) / 0.25)));
        } else if (pct < 0.75) {
            r = (int) (255 * ((pct - 0.5) / 0.25));
            g = 255;
            b = 0;
        } else {
            r = 255;
            g = (int) (255 * (1 - ((pct - 0.75) / 0.25)));
            b = 0;
        }

        return Color.rgb(
                clamp255(r),
                clamp255(g),
                clamp255(b)
        );
    }

    public int getThreshold() {
        return threshold;
    }

    public double getSensitivityMax() {
        return sensitivityMax;
    }

    public double getEasingPower() {
        return easingPower;
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static int clamp255(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private static int clampScore(int v) {
        return Math.max(0, Math.min(100, v));
    }
}