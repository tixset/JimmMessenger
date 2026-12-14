package org.jimm.android;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.os.Bundle;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

public class InterfaceSettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        ((ImageButton) findViewById(R.id.settingsBackButton)).setOnClickListener(v -> finish());
        ((TextView) findViewById(R.id.settingsTitle)).setText(R.string.ui_interface_settings);
        if (savedInstanceState == null) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.settings_container, new InterfacePrefFragment())
                    .commit();
        }
    }

    public static class InterfacePrefFragment extends PreferenceFragmentCompat {
        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.pref_interface, rootKey);

            ListPreference startupScreen = findPreference("ui_startup_screen");
            var prefs = getPreferenceManager().getSharedPreferences();
            java.util.function.Consumer<Boolean> updateStartupChoices = conversations -> {
                startupScreen.setEntries(conversations
                        ? new CharSequence[]{getString(R.string.ui_main_menu), getString(R.string.ui_contact_list), getString(R.string.conversations_title)}
                        : new CharSequence[]{getString(R.string.ui_main_menu), getString(R.string.ui_contact_list)});
                startupScreen.setEntryValues(conversations ? new String[]{"menu", "contacts", "conversations"}
                        : new String[]{"menu", "contacts"});
                if (!conversations && "conversations".equals(startupScreen.getValue())) startupScreen.setValue("menu");
            };
            updateStartupChoices.accept(prefs.getBoolean("ui_show_conversations", true));
            findPreference("ui_show_conversations").setOnPreferenceChangeListener((pref, value) -> {
                updateStartupChoices.accept((Boolean) value);
                return true;
            });

            addChatChoice("chat_density", R.string.chat_density, "normal",
                    new String[]{"compact", "normal", "relaxed"},
                    new CharSequence[]{getString(R.string.chat_compact), getString(R.string.chat_normal), getString(R.string.chat_relaxed)});
            addChatChoice("chat_text_size", R.string.chat_text_size, "15",
                    new String[]{"13", "15", "18", "22"}, new CharSequence[]{"13 sp", "15 sp", "18 sp", "22 sp"});

            ListPreference smileSet = findPreference("ui_smile_set");
            if (smileSet != null) {
                Runnable updateSmileSetSummary = () -> {
                    String value = smileSet.getValue();
                    smileSet.setSummary("kolobok".equals(value)
                            ? getString(R.string.ui_smile_set_kolobok_summary)
                            : getString(R.string.ui_smile_set_classic_summary));
                };
                updateSmileSetSummary.run();
                smileSet.setOnPreferenceChangeListener((pref, value) -> {
                    String selectedSet = (String) value;
                    smileSet.setValue(selectedSet);
                    androidx.preference.PreferenceManager
                            .getDefaultSharedPreferences(requireContext())
                            .edit().putString("ui_smile_set", selectedSet).apply();
                    org.jimm.android.ui.ChatSmiles.reload(requireContext());
                    smileSet.setSummary("kolobok".equals(selectedSet)
                            ? getString(R.string.ui_smile_set_kolobok_summary)
                            : getString(R.string.ui_smile_set_classic_summary));
                    return false;
                });
            }

            ListPreference language = findPreference("ui_language");
            language.setOnPreferenceChangeListener((pref, value) -> {
                language.setValue((String) value);
                JimmApp.applyLanguage(requireContext(), (String) value);
                return false;
            });

            Preference clearHistory = findPreference("ui_clear_account_history");
            clearHistory.setOnPreferenceClickListener(pref -> {
                confirmClearHistory();
                return true;
            });

            ListPreference colorPref = findPreference("ui_color_scheme");
            if (colorPref != null) {
                colorPref.setOnPreferenceChangeListener((pref, newValue) -> {
                    // Persist value manually so JimmApp can read it right away
                    androidx.preference.PreferenceManager
                            .getDefaultSharedPreferences(requireContext())
                            .edit().putString("ui_color_scheme", (String) newValue).apply();
                    JimmApp.applyNightMode(requireContext());
                    return true;
                });
            }
        }
        private void addChatChoice(String key, int title, String defaultValue, String[] values, CharSequence[] labels) {
            var choice = new ListPreference(requireContext());
            choice.setKey(key);
            choice.setTitle(title);
            choice.setDefaultValue(defaultValue);
            choice.setEntryValues(values);
            choice.setEntries(labels);
            choice.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
            ((androidx.preference.PreferenceGroup) findPreference("chat_appearance_options")).addPreference(choice);
        }

        @Override public void onResume() {
            super.onResume();
            String account = androidx.preference.PreferenceManager.getDefaultSharedPreferences(requireContext())
                    .getString("acc_uin", "").trim();
            findPreference("ui_clear_account_history").setEnabled(!account.isEmpty());
        }

        private void confirmClearHistory() {
            var activity = requireActivity();
            var state = org.jimm.android.state.AppState.get(activity);
            String scope = state.historyScope();
            String account = androidx.preference.PreferenceManager.getDefaultSharedPreferences(activity)
                    .getString("acc_uin", "").trim();
            if (account.isEmpty()) return;
            new MaterialAlertDialogBuilder(activity)
                    .setTitle(getString(R.string.account_confirm_clear_history, account))
                    .setMessage(R.string.ui_all_messages_in_this_account_s_local_chat_history_will_be_deleted_from_this)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.ui_clear_history, (dialog, button) -> new Thread(() -> {
                        String result;
                        try {
                            result = state.clearAccountHistory(scope) ? getString(R.string.history_cleared) : getString(R.string.account_changed);
                        } catch (RuntimeException ex) {
                            org.jimm.android.logging.AppLogger.logError("HISTORY", "Could not clear account history", ex);
                            result = getString(R.string.history_clear_failed);
                        }
                        String message = result;
                        activity.runOnUiThread(() -> android.widget.Toast.makeText(activity, message,
                                android.widget.Toast.LENGTH_LONG).show());
                    }, "clear-account-history").start()).show();
        }

    }
}
