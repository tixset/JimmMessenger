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
                var proxy = ConnectionSettings.proxy(prefs, account);
                boolean tls = OscarTls.useTls(OscarTls.preferred(prefs), new OscarTls.Route(endpoint, proxy));
                RegistrationSession.test(endpoint.host(), endpoint.port(), proxy, tls);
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
