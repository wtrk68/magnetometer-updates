package com.example.magnetometer.core;

import android.media.AudioManager;
import android.media.ToneGenerator;
import android.util.Log;

public class AudioFeedbackEngine {

    public interface AudioStateProvider {
        boolean shouldPlay();
        int currentSignedValue();
    }

    private static final String TAG = "AudioFeedbackEngine";

    private final AudioStateProvider stateProvider;
    private ToneGenerator toneGenerator;
    private volatile boolean running = false;
    private Thread workerThread;

    public AudioFeedbackEngine(AudioStateProvider stateProvider) {
        this.stateProvider = stateProvider;
    }

    public void start() {
        if (running) return;

        toneGenerator = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
        running = true;

        workerThread = new Thread(() -> {
            while (running) {
                try {
                    if (stateProvider.shouldPlay()) {
                        int value = stateProvider.currentSignedValue();
                        int abs = Math.abs(value);

                        if (abs > 5 && toneGenerator != null) {
                            int tone = value > 0
                                    ? ToneGenerator.TONE_PROP_BEEP
                                    : ToneGenerator.TONE_CDMA_PIP;

                            toneGenerator.startTone(tone, 60);
                            Thread.sleep(Math.max(50, 550 - (abs * 5)));
                        } else {
                            Thread.sleep(180);
                        }
                    } else {
                        Thread.sleep(300);
                    }
                } catch (InterruptedException e) {
                    break;
                } catch (Exception e) {
                    Log.e(TAG, "Audio loop error", e);
                    try {
                        Thread.sleep(250);
                    } catch (InterruptedException ex) {
                        break;
                    }
                }
            }
        }, "AudioFeedbackThread");

        workerThread.start();
    }

    public void stop() {
        running = false;

        if (workerThread != null) {
            workerThread.interrupt();
            workerThread = null;
        }

        if (toneGenerator != null) {
            toneGenerator.release();
            toneGenerator = null;
        }
    }
}