package org.jimm.android;

import android.os.Bundle;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

public class NetworkSettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        ((ImageButton) findViewById(R.id.settingsBackButton)).setOnClickListener(v -> finish());
        ((TextView) findViewById(R.id.settingsTitle)).setText(R.string.ui_network_settings);
        if (savedInstanceState == null) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.settings_container, new NetworkPrefFragment())
                    .commit();
        }
    }

    public static class NetworkPrefFragment extends PreferenceFragmentCompat {
        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.pref_network, rootKey);
            var prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
            androidx.preference.EditTextPreference relay = findPreference("net_file_relay");
            relay.setOnPreferenceChangeListener((item, value) -> {
                String host = value.toString().trim();
                if (host.isEmpty() || host.matches("[A-Za-z0-9][A-Za-z0-9.-]{0,252}")) return true;
                android.widget.Toast.makeText(requireContext(), R.string.ui_enter_a_hostname_or_ipv4_address,
                        android.widget.Toast.LENGTH_LONG).show();
                return false;
            });
            for (String key : new String[]{"net_authorization_timeout", "net_bos_timeout"}) {
                androidx.preference.EditTextPreference timeout = findPreference(key);
                timeout.setSummaryProvider(pref -> getString(R.string.duration_seconds, ConnectionSettings.timeoutSeconds(prefs, key)));
                timeout.setOnBindEditTextListener(input -> {
                    input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
                    input.setText(ConnectionSettings.timeoutSeconds(prefs, key));
                    input.setSelectAllOnFocus(true);
                });
                timeout.setOnPreferenceChangeListener((item, value) -> {
                    try {
                        ConnectionSettings.timeout(value.toString(), key.equals("net_authorization_timeout") ? "Authorization timeout" : "BOS timeout");
                        return true;
                    } catch (IllegalArgumentException ex) {
                        android.widget.Toast.makeText(requireContext(), UiErrors.describe(requireContext(), ex),
                                android.widget.Toast.LENGTH_LONG).show();
                        return false;
                    }
                });
            }
            findPreference("net_test_server").setOnPreferenceClickListener(item -> {
                ServerCheck.run(this, item, prefs, false);
                return true;
            });
            Preference test = findPreference("net_test_proxy");
            test.setOnPreferenceClickListener(item -> {
                testProxy(test, prefs);
                return true;
            });
            Preference proxy = findPreference("net_proxy_settings");
            Runnable update = () -> proxy.setSummary(ProxySettingsDialog.summary(requireContext(), prefs, "net_proxy_"));
            update.run();
            proxy.setOnPreferenceClickListener(item -> {
                ProxySettingsDialog.show(requireContext(), prefs, "net_proxy_", update);
                return true;
            });
        }
        private void testProxy(Preference action, android.content.SharedPreferences prefs) {
            var activity = requireActivity();
            action.setEnabled(false);
            action.setSummary(R.string.test_proxy_connecting);
            new Thread(() -> {
                int message;
                String detail = "";
                try {
                    var route = ConnectionSettings.proxy(prefs);
                    if (route.type() == org.jimm.legacy.transport.ProxyTunnel.Type.DIRECT) {
                        message = R.string.test_proxy_direct;
                    } else {
                        var config = ConnectionSettings.read(prefs);
                        detail = config.server() + ":" + config.port();
                        route.test(config.server(), config.port(), 8_000);
                        message = R.string.test_proxy_ok;
                    }
                } catch (org.jimm.legacy.transport.ProxyTunnel.ProxyException ex) {
                    message = switch (ex.failure) {
                        case DNS -> R.string.test_proxy_dns;
                        case CONNECTION -> R.string.test_proxy_connection;
                        case AUTHENTICATION -> R.string.test_proxy_authentication;
                        case CERTIFICATE -> R.string.test_proxy_certificate;
                        case DESTINATION_DENIED -> R.string.test_proxy_denied;
                        case DESTINATION_UNREACHABLE -> R.string.test_proxy_unreachable;
                        case PROTOCOL -> R.string.test_proxy_protocol;
                    };
                } catch (IllegalArgumentException ex) {
                    message = R.string.test_proxy_config;
                    detail = UiErrors.describe(activity, ex);
                } catch (java.io.IOException ex) {
                    message = R.string.test_proxy_protocol;
                }
                String result = activity.getString(message);
                if (detail != null && !detail.isEmpty()) result += "\n" + detail;
                String summary = result;
                activity.runOnUiThread(() -> {
                    if (!isAdded() || activity.isFinishing() || activity.isDestroyed()) return;
                    action.setSummary(summary);
                    action.setEnabled(true);
                });
            }, "test-proxy").start();
        }

    }
}
