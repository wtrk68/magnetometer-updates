package com.example.magnetometer.core;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

public class BleWatchdogController {

    public interface CommandSender {
        boolean isReady();
        void send(String command) throws Exception;
    }

    public interface ModeProvider {
        boolean shouldRun();
        long nextDelayMs();
    }

    private static final String TAG = "BleWatchdogController";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final CommandSender commandSender;
    private final ModeProvider modeProvider;
    private final String command;

    private boolean running = false;

    public BleWatchdogController(CommandSender commandSender,
                                 ModeProvider modeProvider,
                                 String command) {
        this.commandSender = commandSender;
        this.modeProvider = modeProvider;
        this.command = command;
    }

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!running) return;

            if (!commandSender.isReady()) {
                Log.w(TAG, "Stopped: sender not ready");
                running = false;
                return;
            }

            if (!modeProvider.shouldRun()) {
                running = false;
                return;
            }

            try {
                commandSender.send(command);
            } catch (Exception e) {
                Log.e(TAG, "send error", e);
                running = false;
                return;
            }

            long delay = modeProvider.nextDelayMs();
            handler.postDelayed(this, delay);
        }
    };

    public void start() {
        stop();
        running = true;
        handler.post(tickRunnable);
    }

    public void stop() {
        running = false;
        handler.removeCallbacks(tickRunnable);
    }

    public boolean isRunning() {
        return running;
    }
}