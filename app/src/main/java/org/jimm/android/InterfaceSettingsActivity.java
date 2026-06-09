package org.jimm.android;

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
        ((TextView) findViewById(R.id.settingsTitle)).setText("Interface settings");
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
    }
}
