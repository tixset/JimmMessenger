package org.jimm.android;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.os.Bundle;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;
import androidx.preference.SwitchPreferenceCompat;

import org.jimm.android.net.IcqGateway;
import org.jimm.android.net.IncomingTextFilter;

public final class PreferenceSectionActivity extends AppCompatActivity {
    static final String EXTRA_SECTION = "section";

    enum Section {
        AUTHORIZATION(R.string.ui_authorization),
        FILTERS(R.string.settings_filter_category),
        MESSAGING_PRIVACY(R.string.settings_messaging_privacy),
        FILES(R.string.file_settings);

        final int title;
        Section(int title) { this.title = title; }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String selected = getIntent().getStringExtra(EXTRA_SECTION);
        if (selected == null) {
            finish();
            return;
        }
        Section section = Section.valueOf(selected);
        setContentView(R.layout.activity_settings);
        ((TextView) findViewById(R.id.settingsTitle)).setText(section.title);
        findViewById(R.id.settingsBackButton).setOnClickListener(v -> finish());
        if (state == null) {
            var fragment = new SectionFragment();
            var arguments = new Bundle();
            arguments.putString(EXTRA_SECTION, section.name());
            fragment.setArguments(arguments);
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.settings_container, fragment).commit();
        }
    }

    public static final class SectionFragment extends PreferenceFragmentCompat {
        @Override public void onCreatePreferences(Bundle state, String rootKey) {
            var section = Section.valueOf(requireArguments().getString(EXTRA_SECTION));
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(requireContext());
            switch (section) {
                case AUTHORIZATION -> {
                    addToggle(screen, IcqGateway.QUIET_AUTHORIZATION_REQUESTS,
                            R.string.auth_quiet_requests, R.string.auth_quiet_requests_summary, false);
                    addToggle(screen, IcqGateway.REQUEST_AUTH_ON_ADD,
                            R.string.request_auth_on_add, R.string.request_auth_on_add_summary, true);
                    addToggle(screen, IcqGateway.ADD_CONTACT_ON_ACCEPT,
                            R.string.add_contact_on_accept, R.string.add_contact_on_accept_summary, true);
                }
                case FILTERS -> addFilters(screen);
                case MESSAGING_PRIVACY -> addToggle(screen, "privacy_send_typing",
                        R.string.privacy_send_typing, R.string.privacy_send_typing_summary, false);
                case FILES -> addFileSettings(screen);
            }
            setPreferenceScreen(screen);
            if (section == Section.FILES) findPreference(FilePreferences.WARN_SIZE).setDependency(FilePreferences.WARN_METERED);
            if (section == Section.FILTERS) {
                findPreference(IncomingTextFilter.QUESTION).setDependency(IncomingTextFilter.CHALLENGE);
                findPreference(IncomingTextFilter.ANSWER).setDependency(IncomingTextFilter.CHALLENGE);
            }
        }

        private void addFilters(PreferenceScreen screen) {
            var filters = screen;
            addToggle(filters, IncomingTextFilter.CONTACTS_ONLY, R.string.filter_spam, R.string.filter_spam_summary, false);
            addToggle(filters, IncomingTextFilter.LIMIT_FLOOD, R.string.filter_flood, R.string.filter_flood_summary, false);
            addToggle(filters, IncomingTextFilter.CHALLENGE, R.string.filter_challenge, R.string.filter_challenge_summary, false);
            addText(filters, IncomingTextFilter.QUESTION, R.string.filter_question, R.string.filter_question_summary);
            addText(filters, IncomingTextFilter.ANSWER, R.string.filter_answer, R.string.filter_answer_summary);
            var counts = new Preference(requireContext());
            counts.setTitle(R.string.filter_count_title);
            Runnable refreshCounts = () -> {
                var values = org.jimm.android.net.IcqGateway.get(requireContext()).filterCounts();
                counts.setSummary(getString(R.string.filter_count, values.spam(), values.flood()));
            };
            refreshCounts.run();
            counts.setOnPreferenceClickListener(pref -> {
                refreshCounts.run();
                return true;
            });
            filters.addPreference(counts);

        }

        private void addText(PreferenceGroup category, String key, int title, int summary) {
            var field = new androidx.preference.EditTextPreference(requireContext());
            field.setKey(key);
            field.setTitle(title);
            field.setSummary(summary);
            field.setOnBindEditTextListener(input -> {
                input.setSingleLine(true);
                input.setFilters(new android.text.InputFilter[]{ new android.text.InputFilter.LengthFilter(160) });
            });
            category.addPreference(field);
        }

        private final androidx.activity.result.ActivityResultLauncher<android.net.Uri> chooseFolder =
                registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
                        uri -> {
                            if (uri == null) return;
                            try {
                                FilePreferences.setFolder(requireContext(), uri);
                            } catch (SecurityException ex) {
                                android.widget.Toast.makeText(requireContext(), R.string.file_folder_uri_lost,
                                        android.widget.Toast.LENGTH_LONG).show();
                            }
                        });

        private void addFileSettings(PreferenceScreen screen) {
            var files = screen;
            var receive = new SwitchPreferenceCompat(requireContext());
            receive.setKey(FilePreferences.RECEIVE);
            receive.setTitle(R.string.file_receive_enabled);
            receive.setSummary(R.string.file_receive_summary);
            receive.setDefaultValue(true);
            files.addPreference(receive);

            addToggle(files, FilePreferences.WARN_METERED, R.string.files_metered_warning, R.string.files_metered_summary, false);
            var threshold = new androidx.preference.ListPreference(requireContext());
            threshold.setKey(FilePreferences.WARN_SIZE);
            threshold.setTitle(R.string.files_metered_threshold);
            String[] sizes = {"1", "5", "10", "25", "50", "100"};
            threshold.setEntryValues(sizes);
            threshold.setEntries(java.util.Arrays.stream(sizes).map(size -> size + " MiB").toArray(String[]::new));
            threshold.setDefaultValue(FilePreferences.DEFAULT_WARN_MIB);
            threshold.setSummaryProvider(androidx.preference.ListPreference.SimpleSummaryProvider.getInstance());
            files.addPreference(threshold);

            var folder = new Preference(requireContext());
            folder.setTitle(R.string.file_folder);
            folder.setSummary(R.string.file_folder_summary);
            folder.setOnPreferenceClickListener(pref -> {
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.file_folder)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setNeutralButton(R.string.file_folder_default,
                                (dialog, button) -> FilePreferences.setFolder(requireContext(), null))
                        .setPositiveButton(R.string.file_folder_other,
                                (dialog, button) -> chooseFolder.launch(FilePreferences.folder(requireContext())))
                        .show();
                return true;
            });
            files.addPreference(folder);
        }

        private void addToggle(PreferenceGroup category, String key, int title, int summary, boolean enabled) {
            var filter = new SwitchPreferenceCompat(requireContext());
            filter.setKey(key);
            filter.setTitle(title);
            filter.setSummary(summary);
            filter.setDefaultValue(enabled);
            category.addPreference(filter);
        }

    }
}
