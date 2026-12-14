package org.jimm.android;

import android.os.Bundle;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceFragmentCompat;

public class NotificationSettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        ((ImageButton) findViewById(R.id.settingsBackButton)).setOnClickListener(v -> finish());
        ((TextView) findViewById(R.id.settingsTitle)).setText(R.string.ui_notification_settings);
        if (savedInstanceState == null) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.settings_container, new NotificationPrefFragment())
                    .commit();
        }
    }

    public static class NotificationPrefFragment extends PreferenceFragmentCompat {
        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.pref_notifications, rootKey);
            findPreference("notif_preview").setOnPreferenceChangeListener((pref, value) -> {
                String account = AccountStore.profile(requireContext());
                org.jimm.android.net.IcqGateway.clearMessageNotifications(requireContext(), account);
                return true;
            });
            var androidSettings = findPreference("notif_android_settings");
            androidSettings.setVisible(android.os.Build.VERSION.SDK_INT >= 26);
            androidSettings.setOnPreferenceClickListener(pref -> {
                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return false;
                startActivity(new android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, requireContext().getPackageName()));
                return true;
            });
            addTime(QuietHours.START, R.string.quiet_hours_start, QuietHours.DEFAULT_START);
            addTime(QuietHours.END, R.string.quiet_hours_end, QuietHours.DEFAULT_END);
            androidx.preference.Preference days = findPreference(QuietHours.DAYS);
            var prefs = getPreferenceManager().getSharedPreferences();
            days.setOnPreferenceClickListener(pref -> {
                String[] labels = weekdayLabels();
                int selected = prefs.getInt(QuietHours.DAYS, QuietHours.EVERY_DAY);
                boolean[] checked = new boolean[7];
                for (int i = 0; i < checked.length; i++) checked[i] = (selected & (1 << i)) != 0;
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.quiet_hours_days)
                        .setMultiChoiceItems(labels, checked, (dialog, index, enabled) -> checked[index] = enabled)
                        .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                            int mask = 0;
                            for (int i = 0; i < checked.length; i++) if (checked[i]) mask |= 1 << i;
                            prefs.edit().putInt(QuietHours.DAYS, mask).apply();
                            updateDays(days);
                        }).setNegativeButton(android.R.string.cancel, null).show();
                return true;
            });
            updateDays(days);
        }

        private void addTime(String key, int title, int fallback) {
            androidx.preference.Preference preference = findPreference(key);
            var prefs = getPreferenceManager().getSharedPreferences();
            preference.setTitle(title);
            preference.setSummary(formatTime(prefs.getInt(key, fallback)));
            preference.setOnPreferenceClickListener(item -> {
                int value = prefs.getInt(key, fallback);
                new android.app.TimePickerDialog(requireContext(), (view, hour, minute) -> {
                    int selected = hour * 60 + minute;
                    prefs.edit().putInt(key, selected).apply();
                    preference.setSummary(formatTime(selected));
                }, value / 60, value % 60, android.text.format.DateFormat.is24HourFormat(requireContext())).show();
                return true;
            });
        }

        private String formatTime(int minute) {
            var date = java.util.Calendar.getInstance();
            date.set(java.util.Calendar.HOUR_OF_DAY, minute / 60);
            date.set(java.util.Calendar.MINUTE, minute % 60);
            return android.text.format.DateFormat.getTimeFormat(requireContext()).format(date.getTime());
        }

        private String[] weekdayLabels() {
            var locale = getResources().getConfiguration().getLocales().get(0);
            String[] names = java.text.DateFormatSymbols.getInstance(locale).getWeekdays();
            String[] days = new String[7];
            for (int i = 0; i < days.length; i++) days[i] = names[(i + 1) % 7 + 1];
            return days;
        }

        private void updateDays(androidx.preference.Preference preference) {
            int mask = getPreferenceManager().getSharedPreferences().getInt(QuietHours.DAYS, QuietHours.EVERY_DAY);
            var labels = new java.util.ArrayList<String>();
            String[] days = weekdayLabels();
            for (int i = 0; i < days.length; i++) if ((mask & (1 << i)) != 0) labels.add(days[i]);
            preference.setSummary(mask == QuietHours.EVERY_DAY ? getString(R.string.quiet_hours_every_day)
                    : labels.isEmpty() ? getString(R.string.quiet_hours_no_days) : labels.stream().collect(java.util.stream.Collectors.joining(", ")));
        }
    }
}
