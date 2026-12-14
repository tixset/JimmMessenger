package org.jimm.android;

import android.content.SharedPreferences;
import android.widget.Toast;

import androidx.preference.EditTextPreference;
import androidx.preference.PreferenceFragmentCompat;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.net.OscarFileRelay;

public final class FileRelaySettings {
    private FileRelaySettings() {}

    public record Endpoint(String host, int port) {}

    public static Endpoint endpoint(SharedPreferences prefs, boolean account) {
        String host = setting(prefs, "file_relay", account);
        String port = setting(prefs, "file_relay_port", account);
        int number = OscarFileRelay.PORT;
        if (!port.isEmpty()) {
            try {
                number = ConnectionSettings.port(port, "File relay port");
            } catch (IllegalArgumentException ex) {
                AppLogger.logWarn("FILE", "Invalid saved file relay port, using the default");
            }
        }
        return new Endpoint(host, number);
    }

    private static String setting(SharedPreferences prefs, String key, boolean account) {
        String override = account ? prefs.getString("acc_" + key, "").trim() : "";
        return override.isEmpty() ? prefs.getString("net_" + key, "").trim() : override;
    }

    static void bind(PreferenceFragmentCompat fragment, SharedPreferences prefs, boolean account) {
        String prefix = account ? "acc_" : "net_";
        EditTextPreference host = fragment.findPreference(prefix + "file_relay");
        EditTextPreference port = fragment.findPreference(prefix + "file_relay_port");
        host.setOnPreferenceChangeListener((pref, value) -> {
            String text = value.toString().trim();
            if (text.isEmpty() || text.matches("[A-Za-z0-9][A-Za-z0-9.-]{0,252}")) return true;
            Toast.makeText(fragment.requireContext(), R.string.ui_enter_a_hostname_or_ipv4_address, Toast.LENGTH_LONG).show();
            return false;
        });
        port.setOnPreferenceChangeListener((pref, value) -> {
            String text = value.toString().trim();
            if (text.isEmpty()) return true;
            try {
                ConnectionSettings.port(text, "Server port");
                return true;
            } catch (IllegalArgumentException ex) {
                var context = fragment.requireContext();
                Toast.makeText(context, UiErrors.describe(context, ex), Toast.LENGTH_LONG).show();
                return false;
            }
        });
        var test = fragment.findPreference(account ? "account_test_file_relay" : "net_test_file_relay");
        test.setOnPreferenceClickListener(item -> {
            var activity = fragment.requireActivity();
            Endpoint endpoint = endpoint(prefs, account);
            String uin = prefs.getString("acc_uin", "").trim();
            String profileId = AccountStore.profile(prefs);
            if (endpoint.host().isEmpty() || uin.isEmpty()) {
                item.setSummary(endpoint.host().isEmpty() ? R.string.file_relay_missing : R.string.file_relay_check_uin);
                return true;
            }
            item.setEnabled(false);
            item.setSummary(R.string.test_server_checking);
            new Thread(() -> {
                String result;
                try {
                    OscarFileRelay.test(endpoint.host(), endpoint.port(), uin);
                    result = activity.getString(R.string.file_relay_check_ok, endpoint.host() + ":" + endpoint.port());
                } catch (Exception ex) {
                    AppLogger.logWarn("FILE", "OSCAR file relay check failed", ex);
                    result = activity.getString(R.string.test_server_failed, UiErrors.describe(activity, ex));
                }
                String summary = result;
                activity.runOnUiThread(() -> {
                    if (!fragment.isAdded() || activity.isFinishing() || activity.isDestroyed()) return;
                    boolean sameAccount = profileId.equals(AccountStore.profile(prefs));
                    if (sameAccount && endpoint.equals(endpoint(prefs, account))) item.setSummary(summary);
                    item.setEnabled(!account || !prefs.getString("acc_uin", "").chars().allMatch(Character::isWhitespace));
                });
            }, "check-file-relay").start();
            return true;
        });
    }
}
