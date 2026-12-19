package org.jimm.android;

import android.app.NotificationManager;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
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
        private boolean notificationBlocked;
        private int tlsRequest;
        private OscarTls.Route tlsRoute;
        private final android.content.SharedPreferences.OnSharedPreferenceChangeListener tlsSettingsChanged = (prefs, key) -> {
            if (key == null || key.equals("active_account") || key.startsWith("acc_")
                    || key.startsWith("net_proxy_") || key.equals("net_server") || key.equals("net_port")) {
                refreshTls(false);
            }
        };

        @Override
        public void onResume() {
            super.onResume();
            updateNotificationAvailability();
            PreferenceManager.getDefaultSharedPreferences(requireContext())
                    .registerOnSharedPreferenceChangeListener(tlsSettingsChanged);
            refreshTls(false);
        }

        @Override
        public void onPause() {
            PreferenceManager.getDefaultSharedPreferences(requireContext())
                    .unregisterOnSharedPreferenceChangeListener(tlsSettingsChanged);
            tlsRequest++;
            tlsRoute = null;
            super.onPause();
        }

        private void refreshTls(boolean force) {
            var activity = requireActivity();
            var prefs = PreferenceManager.getDefaultSharedPreferences(activity);
            var test = findPreference("net_test_tls");
            OscarTls.Route route;
            try {
                route = new OscarTls.Route(ConnectionSettings.endpoint(prefs, true), ConnectionSettings.proxy(prefs));
            } catch (IllegalArgumentException ex) {
                tlsRequest++;
                tlsRoute = null;
                showTlsState(UiErrors.describe(activity, ex), false);
                test.setEnabled(false);
                return;
            }
            if (!force && route.equals(tlsRoute)) return;
            tlsRoute = route;
            int request = ++tlsRequest;
            var cached = force ? null : OscarTls.cached(route);
            if (cached != null) {
                renderTlsResult(cached);
                return;
            }
            test.setEnabled(false);
            showTlsState(getString(R.string.test_server_checking), false);
            new Thread(() -> {
                var result = OscarTls.check(route);
                activity.runOnUiThread(() -> {
                    if (!isAdded() || activity.isFinishing() || request != tlsRequest) return;
                    renderTlsResult(result);
                });
            }, "oscar-settings-tls").start();
        }

        private void renderTlsResult(OscarTls.Result result) {
            findPreference("net_test_tls").setEnabled(true);
            switch (result.status()) {
                case PLAIN_ONLY -> showTlsState(getString(R.string.oscar_tls_unsupported), true);
                case SUPPORTED -> showTlsState(getString(R.string.oscar_tls_test_ok), false);
                case UNKNOWN -> showTlsState(getString(R.string.oscar_tls_unverified,
                        describeTlsProblem(result.error())), false);
            }
        }

        private String describeTlsProblem(Exception error) {
            for (Throwable cause = error; cause != null; cause = cause.getCause()) {
                if (cause instanceof java.security.cert.CertificateException
                        || cause instanceof javax.net.ssl.SSLPeerUnverifiedException) {
                    return getString(R.string.oscar_tls_certificate_failed);
                }
            }
            return error instanceof javax.net.ssl.SSLException ? getString(R.string.oscar_tls_handshake_failed)
                    : UiErrors.describe(requireContext(), error);
        }

        private void showTlsState(String text, boolean unsupported) {
            androidx.preference.SwitchPreferenceCompat toggle = findPreference(OscarTls.KEY);
            toggle.setEnabled(!unsupported);
            toggle.setChecked(!unsupported && OscarTls.preferred(
                    PreferenceManager.getDefaultSharedPreferences(requireContext())));
            var warning = findPreference("net_oscar_tls_status");
            warning.setVisible(unsupported);
            var test = findPreference("net_test_tls");
            test.setSummary(unsupported ? null : text);
            if (unsupported) {
                var colored = new android.text.SpannableString(text);
                int color = com.google.android.material.color.MaterialColors.getColor(requireContext(),
                        com.google.android.material.R.attr.colorError, android.graphics.Color.RED);
                colored.setSpan(new android.text.style.ForegroundColorSpan(color), 0, colored.length(),
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                warning.setSummary(colored);
            }
        }

        private void updateNotificationAvailability() {
            var context = requireContext();
            var manager = context.getSystemService(NotificationManager.class);
            var channel = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager != null
                    ? manager.getNotificationChannel(IcqConnectionService.CHANNEL_ID) : null;
            boolean enabled = PreferenceManager.getDefaultSharedPreferences(context)
                    .getBoolean("net_connection_notification", true);
            boolean appBlocked = !androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled();
            boolean channelBlocked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && channel != null
                    && channel.getImportance() == NotificationManager.IMPORTANCE_NONE;
            Preference settings = findPreference("net_connection_notification_system");
            boolean blocked = enabled && (appBlocked || channelBlocked);
            settings.setVisible(blocked);
            if (blocked) {
                settings.setOnPreferenceClickListener(pref -> {
                    Intent intent;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        intent = new Intent(appBlocked ? Settings.ACTION_APP_NOTIFICATION_SETTINGS
                                : Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName());
                        if (!appBlocked) intent.putExtra(Settings.EXTRA_CHANNEL_ID, IcqConnectionService.CHANNEL_ID);
                    } else {
                        intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.fromParts("package", context.getPackageName(), null));
                    }
                    startActivity(intent);
                    return true;
                });
            } else if (notificationBlocked && enabled) {
                IcqConnectionService.refreshNotification(context);
            }
            notificationBlocked = blocked;
        }

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.pref_network, rootKey);
            var prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
            androidx.preference.SwitchPreferenceCompat connectionNotification = findPreference("net_connection_notification");
            if (connectionNotification != null) {
                connectionNotification.setOnPreferenceChangeListener((item, value) -> {
                    boolean enabled = (Boolean) value;
                    prefs.edit().putBoolean("net_connection_notification", enabled).apply();
                    connectionNotification.setChecked(enabled);
                    IcqConnectionService.refreshNotification(requireContext());
                    updateNotificationAvailability();
                    return false;
                });
            }
            var autoNetwork = new androidx.preference.ListPreference(requireContext());
            autoNetwork.setKey("net_auto_network");
            autoNetwork.setTitle(R.string.auto_network);
            autoNetwork.setEntries(new CharSequence[]{getString(R.string.network_any), getString(R.string.network_unmetered)});
            autoNetwork.setEntryValues(new CharSequence[]{"any", "unmetered"});
            autoNetwork.setDefaultValue("any");
            autoNetwork.setSummaryProvider(androidx.preference.ListPreference.SimpleSummaryProvider.getInstance());
            ((androidx.preference.PreferenceGroup) findPreference("connection_options")).addPreference(autoNetwork);
            androidx.preference.SwitchPreferenceCompat tls = findPreference(OscarTls.KEY);
            tls.setPersistent(false);
            tls.setChecked(OscarTls.preferred(prefs));
            tls.setOnPreferenceChangeListener((item, value) -> {
                prefs.edit().putBoolean(OscarTls.KEY, (Boolean) value).apply();
                return true;
            });
            findPreference("net_test_tls").setOnPreferenceClickListener(item -> {
                refreshTls(true);
                return true;
            });
            FileRelaySettings.bind(this, prefs, false);
            androidx.preference.EditTextPreference webApi = findPreference("group_webapi");
            webApi.setPersistent(false);
            webApi.setText(GroupAttachments.endpoint(requireContext()));
            webApi.setOnPreferenceChangeListener((item, value) -> {
                try {
                    GroupAttachments.setEndpoint(requireContext(), value.toString());
                    webApi.setText(GroupAttachments.endpoint(requireContext()));
                } catch (IllegalArgumentException ex) {
                    android.widget.Toast.makeText(requireContext(), R.string.group_webapi_invalid,
                            android.widget.Toast.LENGTH_LONG).show();
                }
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
