package org.jimm.android;

import android.content.SharedPreferences;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import org.jimm.legacy.transport.RegistrationSession;

final class ServerCheck {
    private ServerCheck() { }

    static void run(PreferenceFragmentCompat fragment, Preference action, SharedPreferences prefs, boolean account) {
        var activity = fragment.requireActivity();
        action.setEnabled(false);
        action.setSummary(R.string.test_server_checking);
        new Thread(() -> {
            String result;
            try {
                var endpoint = ConnectionSettings.endpoint(prefs, account);
                RegistrationSession.test(endpoint.host(), endpoint.port(), ConnectionSettings.proxy(prefs, account));
                result = activity.getString(R.string.test_server_ok, endpoint.host() + ":" + endpoint.port());
            } catch (Exception ex) {
                org.jimm.android.logging.AppLogger.logWarn("NET", "Server availability check failed", ex);
                result = activity.getString(R.string.test_server_failed, UiErrors.describe(activity, ex));
            }
            String summary = result;
            activity.runOnUiThread(() -> {
                if (!fragment.isAdded() || activity.isFinishing() || activity.isDestroyed()) return;
                action.setSummary(summary);
                action.setEnabled(true);
            });
        }, "test-server").start();
    }
}
