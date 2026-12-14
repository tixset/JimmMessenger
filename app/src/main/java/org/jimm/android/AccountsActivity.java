package org.jimm.android;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import androidx.appcompat.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.EditTextPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

import java.util.List;

public class AccountsActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        ((ImageButton) findViewById(R.id.settingsBackButton)).setOnClickListener(v -> finish());
        ((TextView) findViewById(R.id.settingsTitle)).setText(R.string.ui_accounts);
        ImageButton add = findViewById(R.id.settingsAddButton);
        add.setVisibility(View.VISIBLE);
        add.setOnClickListener(v -> {
            if (getSupportFragmentManager().findFragmentById(R.id.settings_container)
                    instanceof AccountsPrefFragment accounts) {
                accounts.addAccount();
            }
        });
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.settings_container, new AccountsPrefFragment())
                    .commit();
        }
    }

    public static class AccountsPrefFragment extends PreferenceFragmentCompat {
        private SharedPreferences prefs;
        private boolean switching;
        private static final java.util.concurrent.atomic.AtomicBoolean REGISTERING = new java.util.concurrent.atomic.AtomicBoolean();

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
            setPreferencesFromResource(R.xml.pref_accounts, rootKey);

            EditTextPreference password = findPreference("acc_password");
            password.setPersistent(false);
            password.setOnPreferenceChangeListener((preference, value) -> {
                try {
                    CredentialStore.savePassword(prefs, value.toString());
                    return true;
                } catch (IllegalArgumentException ex) {
                    showError(UiErrors.describe(requireContext(), ex));
                    return false;
                }
            });
            password.setOnBindEditTextListener(input -> {
                input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                input.setText("");
                input.setSaveEnabled(false);
            });
            EditTextPreference port = findPreference("acc_port");
            port.setOnBindEditTextListener(input -> input.setInputType(InputType.TYPE_CLASS_NUMBER));
            port.setSummaryProvider(pref -> overrideSummary(port, "Port"));
            EditTextPreference server = findPreference("acc_server");
            server.setSummaryProvider(pref -> overrideSummary(server, "Server"));
            port.setOnPreferenceChangeListener((preference, value) -> {
                String text = value.toString().trim();
                if (text.isEmpty()) return true;
                try {
                    ConnectionSettings.port(text, "Server port");
                    return true;
                } catch (IllegalArgumentException ex) {
                    showError(UiErrors.describe(requireContext(), ex));
                    return false;
                }
            });
            FileRelaySettings.bind(this, prefs, true);
            findPreference("account_test_server").setOnPreferenceClickListener(item -> {
                ServerCheck.run(this, item, prefs, true);
                return true;
            });
            findPreference("register_account").setOnPreferenceClickListener(item -> {
                registerAccount(item);
                return true;
            });
            findPreference("select_account").setOnPreferenceClickListener(pref -> {
                selectAccount();
                return true;
            });
            findPreference("clear_local_account_data").setOnPreferenceClickListener(pref -> {
                showClearLocalData();
                return true;
            });
            findPreference("delete_account").setOnPreferenceClickListener(pref -> {
                showDeleteAccount();
                return true;
            });
            findPreference("account_proxy_settings").setOnPreferenceClickListener(pref -> {
                ProxySettingsDialog.show(requireContext(), prefs, "acc_proxy_", this::updateSummaries);
                return true;
            });
            updateSummaries();
        }

        private void updateSummaries() {
            String uin = prefs.getString("acc_uin", "").trim();
            List<String> accounts = AccountStore.accounts(prefs);
            Preference active = findPreference("select_account");
            active.setEnabled(!accounts.isEmpty());
            findPreference("acc_password").setSummary(getString(R.string.account_password_summary));
            String host = prefs.getString("acc_server", "").trim();
            if (host.isEmpty()) host = prefs.getString("net_server", "").trim();
            String activeNickname = uin.isEmpty() ? "" : org.jimm.android.net.IcqGateway.cachedOwnNickname(requireContext(), uin);
            String activeLabel = uin.isEmpty() ? "" : activeNickname.isEmpty() ? uin : uin + " (" + activeNickname + ")";
            active.setSummary(uin.isEmpty() ? getString(R.string.account_no_active)
                    : getString(R.string.status_selected, host.isEmpty() ? activeLabel : activeLabel + " · " + host));
            Preference accountUin = findPreference("account_uin");
            accountUin.setSummary(uin.isEmpty() ? getString(R.string.account_none) : activeLabel);
            accountUin.setEnabled(!uin.isEmpty());
            findPreference("delete_account").setEnabled(!uin.isEmpty());
            findPreference("clear_local_account_data").setEnabled(!uin.isEmpty());
            for (String key : new String[]{"acc_password", "acc_server", "acc_port", "acc_file_relay", "acc_file_relay_port"}) {
                EditTextPreference pref = findPreference(key);
                pref.setText(key.equals("acc_password") ? "" : prefs.getString(key, ""));
                pref.setEnabled(!uin.isEmpty());
            }
            Preference relayTest = findPreference("account_test_file_relay");
            relayTest.setEnabled(!uin.isEmpty());
            relayTest.setSummary(R.string.file_relay_check_summary);
            Preference proxy = findPreference("account_proxy_settings");
            proxy.setSummary(ProxySettingsDialog.summary(requireContext(), prefs, "acc_proxy_"));
            proxy.setEnabled(!uin.isEmpty());
        }

        private void selectAccount() {
            List<String> accounts = AccountStore.accounts(prefs);
            String current = AccountStore.profile(prefs);
            String[] labels = accounts.stream().map(id -> {
                String uin = AccountStore.uin(prefs, id);
                String host = id.equals(current) ? prefs.getString("acc_server", "")
                        : prefs.getString("saved_account." + id + ".server", "");
                if (host.isEmpty()) host = prefs.getString("net_server", "");
                int number = accounts.indexOf(id) + 1;
                return getString(R.string.account_profile_option, number, uin,
                        host.isEmpty() ? getString(R.string.ui_set_your_own_server_address) : host);
            }).toArray(String[]::new);
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.ui_active_accounts)
                    .setSingleChoiceItems(labels, accounts.indexOf(current), (dialog, index) -> {
                        activate(accounts.get(index), null, dialog::dismiss);
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        private void registerAccount(Preference action) {
            if (REGISTERING.get()) return;
            var activity = requireActivity();
            ConnectionSettings.Endpoint endpoint;
            org.jimm.legacy.transport.ProxyTunnel proxy;
            try {
                endpoint = ConnectionSettings.endpoint(prefs, true);
                proxy = ConnectionSettings.proxy(prefs);
            } catch (IllegalArgumentException ex) {
                showError(UiErrors.describe(activity, ex));
                return;
            }
            String profile = AccountStore.profile(prefs);
            boolean preferTls = OscarTls.preferred(prefs);
            action.setEnabled(false);
            action.setSummary(R.string.test_server_checking);
            new Thread(() -> {
                boolean tls = OscarTls.useTls(preferTls, new OscarTls.Route(endpoint, proxy));
                activity.runOnUiThread(() -> {
                    if (!isAdded() || activity.isFinishing() || activity.isDestroyed()) return;
                    action.setEnabled(true);
                    action.setSummary(R.string.register_summary);
                    if (profile.equals(AccountStore.profile(prefs))) {
                        showRegistrationForm(action, activity, endpoint, proxy, tls);
                    }
                });
            }, "registration-tls-check").start();
        }

        private void showRegistrationForm(Preference action, androidx.fragment.app.FragmentActivity activity,
                                          ConnectionSettings.Endpoint endpoint,
                                          org.jimm.legacy.transport.ProxyTunnel proxy, boolean tls) {
            LinearLayout form = new LinearLayout(activity);
            form.setOrientation(LinearLayout.VERTICAL);
            int padding = Math.round(20 * getResources().getDisplayMetrics().density);
            form.setPadding(padding, 0, padding, 0);
            TextView warning = new TextView(activity);
            warning.setText(endpoint.host() + ":" + endpoint.port() + "\n"
                    + getString(tls ? R.string.register_wire_tls : R.string.register_wire_warning));
            form.addView(warning);
            EditText input = ProxySettingsDialog.field(form, getString(R.string.ui_password), "",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            input.setSaveEnabled(false);
            AlertDialog dialog = new MaterialAlertDialogBuilder(activity).setTitle(R.string.register_account)
                    .setView(form).setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.register_account, null).create();
            dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String password = input.getText().toString();
                if (!password.matches("[ -~]{1,8}")) {
                    input.setError(getString(R.string.register_password_length));
                    return;
                }
                if (!REGISTERING.compareAndSet(false, true)) return;
                dialog.dismiss();
                action.setEnabled(false);
                action.setSummary(R.string.register_in_progress);
                new Thread(() -> {
                    String uin = null;
                    boolean saved = false;
                    try {
                        uin = org.jimm.legacy.transport.RegistrationSession.register(
                                endpoint.host(), endpoint.port(), proxy, password, tls);
                        AccountStore.saveRegistered(activity.getApplicationContext(), prefs, uin, password, endpoint);
                        saved = true;
                    } catch (Exception ex) {
                        org.jimm.android.logging.AppLogger.logWarn("AUTH", "Account registration failed", ex);
                    }
                    String assigned = uin;
                    boolean stored = saved;
                    REGISTERING.set(false);
                    activity.runOnUiThread(() -> {
                        if (!isAdded() || activity.isFinishing() || activity.isDestroyed()) return;
                        action.setEnabled(true);
                        action.setSummary(R.string.register_summary);
                        updateSummaries();
                        if (assigned == null) showError(getString(R.string.register_failed));
                        else new MaterialAlertDialogBuilder(activity).setTitle(R.string.register_account)
                                .setMessage(getString(stored ? R.string.register_success : R.string.register_not_saved, assigned))
                                .setPositiveButton(android.R.string.ok, null).show();
                    });
                }, "register-uin").start();
            }));
            dialog.show();
        }

        private void addAccount() {
            if (switching) return;
            LinearLayout form = new LinearLayout(requireContext());
            form.setOrientation(LinearLayout.VERTICAL);
            int padding = Math.round(20 * getResources().getDisplayMetrics().density);
            form.setPadding(padding, 0, padding, 0);
            EditText uin = ProxySettingsDialog.field(form, getString(R.string.ui_uin), "", InputType.TYPE_CLASS_NUMBER);
            EditText password = ProxySettingsDialog.field(form, getString(R.string.ui_password), "",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.ui_add_account)
                    .setView(form)
                    .setPositiveButton(R.string.ui_add, null)
                    .setNegativeButton(android.R.string.cancel, null)
                    .create();
            dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String number = uin.getText().toString().trim();
                var activity = requireActivity();
                String secret = password.getText().toString();
                changeAccount(() -> AccountStore.create(activity, prefs, number, secret), dialog::dismiss);
            }));
            dialog.show();
        }

        private void showClearLocalData() {
            String account = AccountStore.profile(prefs);
            String uin = AccountStore.uin(prefs, account);
            if (account.isEmpty() || switching) return;
            var activity = requireActivity();
            new Thread(() -> {
                try {
                    var summary = AccountStore.localData(activity, prefs, account);
                    activity.runOnUiThread(() -> {
                        if (!isAdded() || activity.isFinishing() || activity.isDestroyed() || switching) return;
                        var history = summary.history();
                        String preview = getString(R.string.account_preview, history.messages(), summary.drafts(),
                                summary.authorization(), history.contacts(), history.groups());
                        new MaterialAlertDialogBuilder(activity).setTitle(getString(R.string.account_confirm_clear, uin))
                                .setMessage(preview).setNegativeButton(android.R.string.cancel, null)
                                .setPositiveButton(R.string.ui_clear_local_data, (dialog, button) ->
                                        changeAccount(() -> AccountStore.clearLocalData(activity, prefs, account),
                                                () -> Toast.makeText(activity, R.string.ui_local_account_data_cleared,
                                                        Toast.LENGTH_SHORT).show()))
                                .show();
                    });
                } catch (RuntimeException ex) {
                    activity.runOnUiThread(() -> {
                        if (isAdded()) showError(getString(R.string.account_data_read_error));
                    });
                }
            }, "preview-account-data").start();
        }

        private void showDeleteAccount() {
            String profile = AccountStore.profile(prefs);
            String uin = prefs.getString("acc_uin", "").trim();
            if (uin.isEmpty() || switching) return;
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(getString(R.string.account_confirm_delete, uin))
                    .setMessage(R.string.ui_remove_this_account_and_its_saved_connection_settings_from_jimm)
                    .setPositiveButton(R.string.ui_delete, (dialog, which) -> {
                        var activity = requireActivity();
                        changeAccount(() -> AccountStore.deleteActive(activity, prefs, profile), () -> {});
                    })
                    .setNegativeButton(R.string.ui_cancel, null)
                    .show();
        }

        private String overrideSummary(EditTextPreference pref, String name) {
            String value = pref.getText();
            return value == null || value.trim().isEmpty()
                    ? getString("Server".equals(name) ? R.string.account_use_server : R.string.account_use_port) : value;
        }

        private void activate(String uin, String password, Runnable onSuccess) {
            var activity = requireActivity();
            changeAccount(() -> AccountStore.activate(activity, prefs, uin, password), onSuccess);
        }

        private void changeAccount(Runnable operation, Runnable onSuccess) {
            if (switching) return;
            switching = true;
            getPreferenceScreen().setEnabled(false);
            var activity = requireActivity();
            View add = activity.findViewById(R.id.settingsAddButton);
            add.setEnabled(false);
            new Thread(() -> {
                String error = null;
                try {
                    operation.run();
                } catch (RuntimeException ex) {
                    error = UiErrors.describe(activity, ex);
                }
                String result = error;
                activity.runOnUiThread(() -> {
                    if (!isAdded()) return;
                    switching = false;
                    add.setEnabled(true);
                    getPreferenceScreen().setEnabled(true);
                    updateSummaries();
                    if (result == null) {
                        onSuccess.run();
                    } else {
                        showError(result);
                    }
                });
            }, "change-icq-account").start();
        }

        private void showError(String message) {
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
        }
    }
}
