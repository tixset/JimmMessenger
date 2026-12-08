package org.jimm.android;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceScreen;

public class OptionsActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        TextView title = findViewById(R.id.settingsTitle);
        title.setText(R.string.ui_settings);
        findViewById(R.id.settingsBackButton).setOnClickListener(v -> finish());
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.settings_container, new OptionsFragment())
                    .commit();
        }
    }

    public static class OptionsFragment extends PreferenceFragmentCompat {
        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(requireContext());

            PreferenceCategory connection = addCategory(screen, R.string.ui_account_and_connection);
            addPage(connection, R.string.ui_accounts, R.drawable.ic_accounts, AccountsActivity.class);
            addPage(connection, R.string.ui_network_settings, R.drawable.ic_network, NetworkSettingsActivity.class);

            PreferenceCategory privacy = addCategory(screen, R.string.ui_privacy);
            addPage(privacy, R.string.ui_private_lists, R.drawable.ic_private, PrivateListsActivity.class);
            addPage(privacy, R.string.ui_ignore_list, R.drawable.ic_ignore, IgnoreListActivity.class);

            addSection(privacy, PreferenceSectionActivity.Section.AUTHORIZATION, R.drawable.ic_contact_allow);
            addSection(privacy, PreferenceSectionActivity.Section.FILTERS, R.drawable.ic_ignore);
            addSection(privacy, PreferenceSectionActivity.Section.MESSAGING_PRIVACY, R.drawable.ic_menu_messages);

            PreferenceCategory messaging = addCategory(screen, R.string.settings_look_category);
            addPage(messaging, R.string.ui_interface_settings, R.drawable.ic_interface, InterfaceSettingsActivity.class);
            addPage(messaging, R.string.ui_templates, R.drawable.ic_templates, TemplatesActivity.class);
            PreferenceCategory alerts = addCategory(screen, R.string.ui_alerts);
            addPage(alerts, R.string.ui_notification_settings, R.drawable.ic_notification, NotificationSettingsActivity.class);
            addPage(alerts, R.string.ui_sound_settings, R.drawable.ic_sound, SoundSettingsActivity.class);

            addSection(messaging, PreferenceSectionActivity.Section.FILES, R.drawable.ic_send_file);

            PreferenceCategory advanced = addCategory(screen, R.string.ui_advanced);
            addPage(advanced, R.string.ui_debug_settings, R.drawable.ic_debug, DebugSettingsActivity.class);

            setPreferenceScreen(screen);
        }

        private PreferenceCategory addCategory(PreferenceScreen screen, int title) {
            PreferenceCategory category = new PreferenceCategory(requireContext());
            category.setTitle(title);
            screen.addPreference(category);
            return category;
        }

        private void addSection(PreferenceCategory category, PreferenceSectionActivity.Section section, int icon) {
            Preference page = new Preference(requireContext());
            page.setTitle(section.title);
            page.setIcon(icon);
            page.setIntent(new Intent(requireContext(), PreferenceSectionActivity.class)
                    .putExtra(PreferenceSectionActivity.EXTRA_SECTION, section.name()));
            category.addPreference(page);
        }

        private void addPage(PreferenceCategory category, int title, int icon,
                             Class<? extends Activity> destination) {
            Preference page = new Preference(requireContext());
            page.setTitle(title);
            page.setIcon(icon);
            page.setIntent(new Intent(requireContext(), destination));
            category.addPreference(page);
        }
    }
}
