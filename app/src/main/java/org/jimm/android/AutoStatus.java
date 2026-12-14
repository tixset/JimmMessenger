package org.jimm.android;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.jimm.android.state.ConnectionState;

final class AutoStatus {
    private final Context app;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable idle = this::goAway;
    private int started;

    AutoStatus(Context app) { this.app = app; }

    void started() {
        started++;
        handler.removeCallbacks(idle);
        var state = AppState.get(app);
        if (state.setAutomaticAway(false) && state.isConnected()) {
            publish(state, "Online", ConnectionState.generation());
        }
    }

    void stopped() {
        if (--started != 0) return;
        var preferences = PreferenceManager.getDefaultSharedPreferences(app);
        if (!preferences.getBoolean("ui_auto_status", false)) return;
        int minutes = switch (preferences.getString("ui_auto_status_delay", "5")) {
            case "1" -> 1;
            case "15" -> 15;
            case "30" -> 30;
            default -> 5;
        };
        handler.postDelayed(idle, minutes * 60_000L);
    }

    private void goAway() {
        if (started != 0 || !PreferenceManager.getDefaultSharedPreferences(app).getBoolean("ui_auto_status", false)) return;
        var state = AppState.get(app);
        if (state.isConnected() && state.setAutomaticAway(true)) {
            publish(state, "Away", ConnectionState.generation());
        }
    }

    private void publish(AppState state, String status, long attempt) {
        new Thread(() -> {
            try {
                var gateway = IcqGateway.get(app);
                synchronized (gateway) {
                    if (ConnectionState.isCurrent(attempt) && status.equalsIgnoreCase(state.getStatus())) {
                        gateway.refreshStatus(result -> { }, true);
                    }
                }
            } catch (Exception ex) {
                AppLogger.logWarn("STATUS", "Could not update automatic status", ex);
            }
        }, "auto-status").start();
    }
}
