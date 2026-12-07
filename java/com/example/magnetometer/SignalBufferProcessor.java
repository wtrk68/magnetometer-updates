package com.example.magnetometer.core;

import java.util.Arrays;

public class SignalBufferProcessor {

    public static class ProcessResult {
        public final boolean valid;
        public final double rawValue;
        public final double medianValue;
        public final double filteredValue;
        public final boolean bufferFilled;

        public ProcessResult(
                boolean valid,
                double rawValue,
                double medianValue,
                double filteredValue,
                boolean bufferFilled
        ) {
            this.valid = valid;
            this.rawValue = rawValue;
            this.medianValue = medianValue;
            this.filteredValue = filteredValue;
            this.bufferFilled = bufferFilled;
        }
    }

    private final int bufferSize;
    private final double alpha;
    private final double minAccepted;
    private final double maxAccepted;

    private final double[] buffer;
    private int bufferIndex = 0;
    private boolean bufferFilled = false;
    private double filteredValue = 0.0;

    public SignalBufferProcessor(
            int bufferSize,
            double alpha,
            double minAccepted,
            double maxAccepted
    ) {
        if (bufferSize < 3) {
            throw new IllegalArgumentException("bufferSize en az 3 olmalı");
        }

        if (alpha <= 0.0 || alpha > 1.0) {
            throw new IllegalArgumentException("alpha 0 ile 1 arasında olmalı");
        }

        this.bufferSize = bufferSize;
        this.alpha = alpha;
        this.minAccepted = minAccepted;
        this.maxAccepted = maxAccepted;
        this.buffer = new double[bufferSize];
    }

    public void reset(double initialFilteredValue) {
        Arrays.fill(buffer, initialFilteredValue);
        bufferIndex = 0;
        bufferFilled = false;
        filteredValue = initialFilteredValue;
    }

    public boolean isBufferFilled() {
        return bufferFilled;
    }

    public double getFilteredValue() {
        return filteredValue;
    }

    public ProcessResult processLine(String line) {
        if (line == null || line.trim().isEmpty()) {
            return invalid();
        }

        String rawPart = line.split(",")[0];
        StringBuilder sb = new StringBuilder();

        for (int i = 0; i < rawPart.length(); i++) {
            char c = rawPart.charAt(i);

            if ((c >= '0' && c <= '9') || c == '-' || c == '.') {
                sb.append(c);
            }
        }

        String clean = sb.toString().trim();

        if (clean.isEmpty() || clean.equals("-") || clean.equals(".")) {
            return invalid();
        }

        final double rawValue;

        try {
            rawValue = Double.parseDouble(clean);
        } catch (NumberFormatException e) {
            return invalid();
        }

        if (Double.isNaN(rawValue) || Double.isInfinite(rawValue)) {
            return invalid();
        }

        if (rawValue < minAccepted || rawValue > maxAccepted) {
            return invalid();
        }

        buffer[bufferIndex] = rawValue;
        bufferIndex = (bufferIndex + 1) % bufferSize;

        if (!bufferFilled && bufferIndex == 0) {
            bufferFilled = true;
        }

        double medianValue;

        if (bufferFilled) {
            double[] sorted = buffer.clone();
            Arrays.sort(sorted);
            medianValue = sorted[bufferSize / 2];
        } else {
            medianValue = rawValue;
        }

        filteredValue =
                (alpha * medianValue) +
                        ((1.0 - alpha) * filteredValue);

        return new ProcessResult(
                true,
                rawValue,
                medianValue,
                filteredValue,
                bufferFilled
        );
    }

    private ProcessResult invalid() {
        return new ProcessResult(
                false,
                0.0,
                0.0,
                filteredValue,
                bufferFilled
        );
    }
}