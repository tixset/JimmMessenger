package org.jimm.android;

import android.os.Bundle;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.ListPreference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.SwitchPreferenceCompat;

import org.jimm.android.logging.AppLogger;

public class DebugSettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        ((ImageButton) findViewById(R.id.settingsBackButton)).setOnClickListener(v -> finish());
        ((TextView) findViewById(R.id.settingsTitle)).setText(R.string.ui_debug_settings);
        if (savedInstanceState == null) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.settings_container, new DebugPrefFragment())
                    .commit();
        }
    }

    public static class DebugPrefFragment extends PreferenceFragmentCompat {
        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.pref_debug, rootKey);

            SwitchPreferenceCompat debugEnabled = findPreference("debug_enabled");
            ListPreference logLevel = findPreference("debug_log_level");

            if (debugEnabled != null) {
                debugEnabled.setOnPreferenceChangeListener((preference, newValue) -> {
                    boolean enabled = Boolean.TRUE.equals(newValue);
                    AppLogger.reloadConfig(requireContext());
                    if (!enabled) {
                        AppLogger.clear(requireContext());
                    }
                    requireActivity().invalidateOptionsMenu();
                    return true;
                });
            }
            if (logLevel != null) {
                logLevel.setOnPreferenceChangeListener((preference, newValue) -> {
                    AppLogger.reloadConfig(requireContext());
                    return true;
                });
            }
        }
    }
}