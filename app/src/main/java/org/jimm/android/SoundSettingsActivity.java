package org.jimm.android;

import android.os.Bundle;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.ListPreference;
import org.jimm.android.ui.EventSounds;

public class SoundSettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        ((ImageButton) findViewById(R.id.settingsBackButton)).setOnClickListener(v -> finish());
        ((TextView) findViewById(R.id.settingsTitle)).setText(R.string.ui_sound_settings);
        if (savedInstanceState == null) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.settings_container, new SoundPrefFragment())
                    .commit();
        }
    }

    public static class SoundPrefFragment extends PreferenceFragmentCompat {
        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            var prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(requireContext());
            if (!prefs.contains("snd_offline")) {
                prefs.edit().putBoolean("snd_offline", prefs.getBoolean("snd_online", true)).apply();
            }
            setPreferencesFromResource(R.xml.pref_sound, rootKey);
            addTracks("sound_messages", EventSounds.Event.MESSAGE, R.string.sound_message_track, "snd_message", 1);
            addTracks("sound_presence", EventSounds.Event.ONLINE, R.string.sound_online_track, "snd_online", 1);
            addTracks("sound_presence", EventSounds.Event.OFFLINE, R.string.sound_offline_track, "snd_offline", 4);
            addTracks("sound_typing", EventSounds.Event.TYPING, R.string.sound_typing_track, "snd_typing", 1);
        }

        private void addTracks(String category, EventSounds.Event event, int title, String toggle, int order) {
            var choice = new ListPreference(requireContext());
            String[] labels = new String[event.trackCount()];
            String[] values = new String[labels.length];
            for (int i = 0; i < labels.length; i++) {
                labels[i] = getString(R.string.sound_track_number, i + 1);
                values[i] = Integer.toString(i);
            }
            choice.setKey(event.key);
            choice.setTitle(title);
            choice.setEntries(labels);
            choice.setEntryValues(values);
            choice.setDefaultValue("0");
            choice.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
            choice.setOrder(order);
            androidx.preference.PreferenceCategory group = findPreference(category);
            group.addPreference(choice);
            choice.setDependency(toggle);
            var preview = new androidx.preference.Preference(requireContext());
            preview.setTitle(R.string.sound_preview);
            preview.setOrder(order + 1);
            preview.setIcon(android.R.drawable.ic_media_play);
            preview.setOnPreferenceClickListener(pref -> {
                EventSounds.preview(requireContext(), event, event.selection(requireContext()));
                return true;
            });
            group.addPreference(preview);
            choice.setOnPreferenceChangeListener((pref, value) -> {
                EventSounds.preview(requireContext(), event, Integer.parseInt((String) value));
                return true;
            });
        }
    }
}
