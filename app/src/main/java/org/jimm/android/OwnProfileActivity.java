package org.jimm.android;

import android.app.DatePickerDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.widget.ArrayAdapter;
import android.widget.Button;
import com.google.android.material.materialswitch.MaterialSwitch;
import android.widget.ImageButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ScrollView;
import android.view.Gravity;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.tabs.TabLayout;
import org.jimm.android.logging.AppLogger;
import org.jimm.android.net.IcqGateway;
import org.jimm.legacy.protocol.IcqProfileFields.Field;

import org.jimm.legacy.protocol.IcqProfileUpdate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

public class OwnProfileActivity extends AppCompatActivity {
    private static final int TEXT = InputType.TYPE_CLASS_TEXT;
    private static final int NUMBER = InputType.TYPE_CLASS_NUMBER;
    private static final int PHONE = InputType.TYPE_CLASS_PHONE;
    private static final int URL = TEXT | InputType.TYPE_TEXT_VARIATION_URI;
    private static final Field[] LANGUAGES = {Field.LANGUAGE_1, Field.LANGUAGE_2, Field.LANGUAGE_3};

    private record EmailInput(LinearLayout view, EditText address, MaterialSwitch visible) { }

    private final List<EmailInput> emailInputs = new ArrayList<>();
    private LinearLayout emailRows;
    private Button addEmail;
    private TextView emailError;
    private ArrayList<String> restoredEmailAddresses;
    private boolean[] restoredEmailVisibility;
    private TextView statusText;
    private Bundle restoredCategories;
    private final Map<Field, CategoryEditor> categoryEditors = new EnumMap<>(Field.class);
    private final Map<Field, EditText> textInputs = new EnumMap<>(Field.class);
    private final Map<Field, Integer> fieldTabs = new EnumMap<>(Field.class);
    private TextView uinText;
    private LinearLayout fieldsContainer;
    private Button saveButton;
    private ScrollView scroll;
    private TabLayout tabs;
    private LinearLayout currentPane;
    private int selectedTab;
    private final List<LinearLayout> panes = new ArrayList<>();
    private IcqGateway.UserInfo loadedInfo;
    private String profileId;
    private final Map<Field, Supplier<String>> fields = new EnumMap<>(Field.class);
    private final Map<Field, String> savedValues = new EnumMap<>(Field.class);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_own_profile);
        profileId = AccountStore.profile(this);

        statusText = findViewById(R.id.profileStatus);
        uinText = findViewById(R.id.profileUinText);
        fieldsContainer = findViewById(R.id.profileFieldsContainer);
        scroll = findViewById(R.id.profileScroll);
        tabs = findViewById(R.id.profileTabs);
        saveButton = findViewById(R.id.profileSaveButton);
        saveButton.setOnClickListener(v -> saveProfile());
        selectedTab = savedInstanceState == null ? 0 : savedInstanceState.getInt("profile_tab");
        if (savedInstanceState != null) {
            restoredCategories = savedInstanceState.getBundle("profile_categories");
            restoredEmailAddresses = savedInstanceState.getStringArrayList("extra_email_addresses");
            restoredEmailVisibility = savedInstanceState.getBooleanArray("extra_email_visibility");
        }
        findViewById(R.id.profileBackButton).setOnClickListener(v -> finish());
        loadProfile();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("profile_tab", selectedTab);
        Bundle categories = restoredCategories == null ? new Bundle() : new Bundle(restoredCategories);
        categoryEditors.forEach((field, editor) -> categories.putStringArrayList(field.name(), editor.draft()));
        outState.putBundle("profile_categories", categories);
        if (emailRows != null) {
            var addresses = new ArrayList<String>(emailInputs.size());
            boolean[] visibility = new boolean[emailInputs.size()];
            for (int i = 0; i < emailInputs.size(); i++) {
                EmailInput input = emailInputs.get(i);
                addresses.add(input.address().getText().toString());
                visibility[i] = input.visible().isChecked();
            }
            outState.putStringArrayList("extra_email_addresses", addresses);
            outState.putBooleanArray("extra_email_visibility", visibility);
        } else if (restoredEmailAddresses != null) {
            outState.putStringArrayList("extra_email_addresses", restoredEmailAddresses);
            outState.putBooleanArray("extra_email_visibility", restoredEmailVisibility);
        }
    }

    private void showStatus(String message) {
        statusText.setText(message);
        statusText.setVisibility(View.VISIBLE);
    }

    private void loadProfile() {
        showStatus(getString(R.string.ui_loading_profile_from_server));
        new Thread(() -> {
            try {
                IcqGateway.get(this).requestOwnProfile((result, error) -> runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (result == null) {
                        showStatus(error == null ? getString(R.string.profile_empty) : getString(R.string.profile_load_error, UiErrors.describe(this, error)));
                        return;
                    }
                    loadedInfo = result;
                    buildForm();
                    if (error == null) statusText.setVisibility(View.GONE);
                    else showStatus(getString(R.string.profile_partial));
                }));
            } catch (Exception ex) {
                AppLogger.logError("INFO", "Own profile load failed", ex);
                runOnUiThread(() -> showStatus(getString(R.string.profile_load_error, UiErrors.describe(this, ex))));
            }
        }, "own-profile-load-screen").start();
    }

    private void buildForm() {
        uinText.setText(getString(R.string.profile_uin, loadedInfo.getUin()));

        addTab(getString(R.string.label_info));
        heading(getString(R.string.label_name));
        field(getString(R.string.label_nickname), Field.NICK, TEXT);
        field(getString(R.string.label_first_name), Field.FIRST_NAME, TEXT);
        field(getString(R.string.label_last_name), Field.LAST_NAME, TEXT);
        field(getString(R.string.label_primary_email), Field.EMAIL, TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        buildEmailEditor();
        addTab(getString(R.string.label_interests));
        buildCategoryEditor(Field.EDIT_INTERESTS, R.string.label_interests_up_to_4_entries,
                R.string.profile_add_interest, R.string.profile_interest_description, 4);
        buildCategoryEditor(Field.EDIT_PAST, R.string.label_past_information_up_to_3_entries,
                R.string.profile_add_past, R.string.profile_past_description, 3);

        addTab(getString(R.string.label_personal));
        choice(getString(R.string.label_gender), Field.GENDER, Arrays.asList(getString(R.string.label_not_specified), getString(R.string.label_female), getString(R.string.label_male)),
                Arrays.asList("", "Female", "Male"), loadedInfo.get(Field.GENDER));
        addBirthdayPicker();
        List<String> marital = Arrays.asList("Not specified", "Single", "In a long-term relationship",
                "Engaged", "Married", "Divorced", "Separated", "Widowed");
        choice(getString(R.string.label_marital_status_stored_on_this_device), Field.MARITAL, marital.stream().map(this::maritalLabel).collect(java.util.stream.Collectors.toList()), marital,
                getSharedPreferences("own_profile_local", Context.MODE_PRIVATE)
                        .getString(profileId + ".marital", "Not specified"));
        field(getString(R.string.label_home_page), Field.HOME_PAGE, URL);
        heading(getString(R.string.label_languages));
        for (int i = 0; i < LANGUAGES.length; i++) {
            codedChoice(getString(R.string.label_language_1_d, i + 1), LANGUAGES[i], R.array.icq_languages, -1);
        }

        addTab(getString(R.string.label_home));
        heading(getString(R.string.label_home_address));
        addCountryPicker(Field.HOME_COUNTRY);
        field(getString(R.string.label_city), Field.HOME_CITY, TEXT);
        field(getString(R.string.label_state_region), Field.HOME_STATE, TEXT);
        field(getString(R.string.label_postal_code_digits), Field.HOME_ZIP, NUMBER);
        field(getString(R.string.label_phone), Field.HOME_PHONE, PHONE);
        field(getString(R.string.label_fax), Field.HOME_FAX, PHONE);
        field(getString(R.string.label_mobile_phone), Field.MOBILE, PHONE);
        field(getString(R.string.label_street), Field.HOME_ADDRESS, TEXT);
        heading(getString(R.string.label_place_of_birth));
        addCountryPicker(Field.ORIGIN_COUNTRY);
        field(getString(R.string.label_city), Field.ORIGIN_CITY, TEXT);
        field(getString(R.string.label_state_region), Field.ORIGIN_STATE, TEXT);
        heading(getString(R.string.label_time));
        addTimeZone();

        addTab(getString(R.string.label_work));
        heading(getString(R.string.label_work_address));
        addCountryPicker(Field.WORK_COUNTRY);
        field(getString(R.string.label_city), Field.WORK_CITY, TEXT);
        field(getString(R.string.label_state_region), Field.WORK_STATE, TEXT);
        field(getString(R.string.label_postal_code_digits), Field.WORK_ZIP, NUMBER);
        field(getString(R.string.label_phone), Field.WORK_PHONE, PHONE);
        field(getString(R.string.label_fax), Field.WORK_FAX, PHONE);
        field(getString(R.string.label_street), Field.WORK_ADDRESS, TEXT);
        heading(getString(R.string.label_company));
        field(getString(R.string.label_company_name), Field.COMPANY, TEXT);
        field(getString(R.string.label_department), Field.DEPARTMENT, TEXT);
        codedChoice(getString(R.string.label_occupation), Field.OCCUPATION, R.array.icq_occupations, 99);
        field(getString(R.string.label_job_title), Field.POSITION, TEXT);
        field(getString(R.string.label_website), Field.WORK_WEB, URL);

        addTab(getString(R.string.profile_about_me_tab));
        field(getString(R.string.label_about_me), Field.ABOUT, TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);

        for (Map.Entry<Field, Supplier<String>> entry : fields.entrySet()) {
            savedValues.put(entry.getKey(), entry.getValue().get());
        }
        restoreEmailDraft();
        if (restoredCategories != null) {
            categoryEditors.forEach((field, editor) -> {
                ArrayList<String> draft = restoredCategories.getStringArrayList(field.name());
                if (draft != null) editor.restore(draft);
            });
            restoredCategories = null;
        }
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                selectedTab = tab.getPosition();
                for (int i = 0; i < panes.size(); i++) {
                    panes.get(i).setVisibility(i == selectedTab ? View.VISIBLE : View.GONE);
                }
                scroll.scrollTo(0, 0);
            }

            @Override public void onTabUnselected(TabLayout.Tab tab) {}
            @Override public void onTabReselected(TabLayout.Tab tab) {}
        });
        tabs.setVisibility(View.VISIBLE);
        tabs.selectTab(tabs.getTabAt(Math.min(selectedTab, panes.size() - 1)));
        saveButton.setVisibility(View.VISIBLE);
    }

    private void addTab(String title) {
        currentPane = new LinearLayout(this);
        currentPane.setOrientation(LinearLayout.VERTICAL);
        currentPane.setVisibility(View.GONE);
        panes.add(currentPane);
        fieldsContainer.addView(currentPane, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        tabs.addTab(tabs.newTab().setText(title), false);
    }

    private String maritalLabel(String value) {
        return getString(switch (value) {
            case "Single" -> R.string.label_single;
            case "In a long-term relationship" -> R.string.label_in_a_long_term_relationship;
            case "Engaged" -> R.string.label_engaged;
            case "Married" -> R.string.label_married;
            case "Divorced" -> R.string.label_divorced;
            case "Separated" -> R.string.label_separated;
            case "Widowed" -> R.string.label_widowed;
            default -> R.string.label_not_specified;
        });
    }

    private void heading(String label) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(16);
        view.setTypeface(null, Typeface.BOLD);
        view.setPadding(0, Math.round(10 * getResources().getDisplayMetrics().density), 0, 0);
        currentPane.addView(view);
    }

    private TextView label(String name) {
        TextView label = new TextView(this);
        label.setText(name);
        float density = getResources().getDisplayMetrics().density;
        label.setPadding(0, Math.round(10 * density), 0, Math.round(4 * density));
        currentPane.addView(label);
        return label;
    }

    private void field(String name, Field key, int inputType) {
        TextView label = label(name);
        EditText input = new EditText(this);
        input.setId(android.view.View.generateViewId());
        label.setLabelFor(input.getId());
        input.setInputType(inputType);
        if (key == Field.ABOUT) {
            input.setSingleLine(false);
            input.setMinLines(6);
            input.setGravity(Gravity.TOP | Gravity.START);
        }
        input.setText(loadedInfo.get(key));
        currentPane.addView(input);
        fields.put(key, () -> input.getText().toString().trim());
        textInputs.put(key, input);
        fieldTabs.put(key, panes.size() - 1);
    }

    private void buildEmailEditor() {
        heading(getString(R.string.label_additional_emails));
        emailRows = new LinearLayout(this);
        emailRows.setOrientation(LinearLayout.VERTICAL);
        currentPane.addView(emailRows);

        emailError = new TextView(this);
        emailError.setTextColor(com.google.android.material.color.MaterialColors.getColor(
                this, com.google.android.material.R.attr.colorError, android.graphics.Color.RED));
        emailError.setVisibility(View.GONE);
        currentPane.addView(emailError);

        addEmail = new Button(this);
        addEmail.setText(R.string.profile_add_email);
        addEmail.setOnClickListener(v -> {
            EditText input = addEmailRow("", false);
            input.requestFocus();
            var keyboard = getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (keyboard != null) keyboard.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        });
        currentPane.addView(addEmail);

        for (String line : loadedInfo.get(Field.EDIT_EMAILS).split("\\r?\\n")) {
            int divider = line.indexOf('|');
            if (divider >= 0) {
                addEmailRow(line.substring(divider + 1).trim(),
                        "Public".equalsIgnoreCase(line.substring(0, divider).trim()));
            }
        }
        updateAddEmail();
        fields.put(Field.EDIT_EMAILS, this::serializeEmails);
        fieldTabs.put(Field.EDIT_EMAILS, panes.size() - 1);
    }

    private EditText addEmailRow(String address, boolean visible) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        LinearLayout addressRow = new LinearLayout(this);
        addressRow.setGravity(Gravity.CENTER_VERTICAL);

        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        input.setHint(R.string.profile_additional_email_address);
        input.setText(address);
        var fieldLayout = new LinearLayout.LayoutParams(0, -2, 1);
        fieldLayout.setMarginEnd(Math.round(8 * getResources().getDisplayMetrics().density));
        addressRow.addView(input, fieldLayout);
        var remove = new androidx.appcompat.widget.AppCompatImageButton(this);
        remove.setImageResource(R.drawable.ic_contact_delete);
        remove.setImageTintList(android.content.res.ColorStateList.valueOf(
                com.google.android.material.color.MaterialColors.getColor(input,
                        com.google.android.material.R.attr.colorOnSurface)));
        remove.setContentDescription(getString(R.string.profile_remove_email));
        int touchSize = Math.round(48 * getResources().getDisplayMetrics().density);
        addressRow.addView(remove, new LinearLayout.LayoutParams(touchSize, touchSize));
        row.addView(addressRow);

        MaterialSwitch publish = new MaterialSwitch(this);
        publish.setMinHeight(Math.round(48 * getResources().getDisplayMetrics().density));
        publish.setText(R.string.profile_publish_additional_email);
        publish.setChecked(visible);
        row.addView(publish);
        emailRows.addView(row);

        var entry = new EmailInput(row, input, publish);
        emailInputs.add(entry);
        remove.setOnClickListener(v -> {
            emailInputs.remove(entry);
            emailRows.removeView(entry.view());
            setEmailError(null);
            updateAddEmail();
        });
        updateAddEmail();
        return input;
    }

    private void restoreEmailDraft() {
        if (restoredEmailAddresses == null || restoredEmailVisibility == null) return;
        emailInputs.clear();
        emailRows.removeAllViews();
        for (int i = 0; i < Math.min(restoredEmailAddresses.size(), restoredEmailVisibility.length); i++) {
            addEmailRow(restoredEmailAddresses.get(i), restoredEmailVisibility[i]);
        }
        restoredEmailAddresses = null;
        restoredEmailVisibility = null;
        updateAddEmail();
    }

    private void updateAddEmail() {
        addEmail.setEnabled(emailInputs.size() < IcqProfileUpdate.MAX_ADDITIONAL_EMAILS);
    }

    private String serializeEmails() {
        var lines = new ArrayList<String>();
        for (EmailInput input : emailInputs) {
            String address = input.address().getText().toString().trim();
            if (!address.isEmpty()) lines.add((input.visible().isChecked() ? "Public" : "Private") + " | " + address);
        }
        return lines.stream().collect(java.util.stream.Collectors.joining("\n"));
    }

    private void setEmailError(String message) {
        emailError.setText(message);
        emailError.setVisibility(message == null ? View.GONE : View.VISIBLE);
    }

    private void buildCategoryEditor(Field field, int title, int addLabel, int descriptionLabel, int limit) {
        heading(getString(title));
        boolean interests = field == Field.EDIT_INTERESTS;
        var editor = new CategoryEditor(currentPane, addLabel, descriptionLabel, limit,
                interests ? R.array.icq_interests_codes : R.array.icq_past_codes,
                interests ? R.array.icq_interests_categories : R.array.icq_past_categories);
        for (String line : loadedInfo.get(field).split("\\r?\\n")) {
            int divider = line.indexOf('|');
            if (divider >= 0) {
                String code = line.substring(0, divider).trim();
                editor.addRow("0".equals(code) ? "" : code, line.substring(divider + 1).trim());
            }
        }
        categoryEditors.put(field, editor);
        fields.put(field, editor::serialize);
        fieldTabs.put(field, panes.size() - 1);
    }

    private record CategoryInput(LinearLayout view, Spinner category, List<String> codes, EditText description) {
        String code() { return codes.get(category.getSelectedItemPosition()); }
    }

    private final class CategoryEditor {
        private final LinearLayout rows = new LinearLayout(OwnProfileActivity.this);
        private final Button add = new Button(OwnProfileActivity.this);
        private final List<CategoryInput> entries = new ArrayList<>();
        private final int descriptionLabel;
        private final int limit;
        private final List<String> categoryCodes = new ArrayList<>();
        private final List<String> categoryLabels = new ArrayList<>();

        CategoryEditor(LinearLayout pane, int addLabel, int descriptionLabel, int limit, int codes, int labels) {
            this.descriptionLabel = descriptionLabel;
            this.limit = limit;
            categoryCodes.add("");
            categoryLabels.add(getString(R.string.profile_no_category));
            for (int code : getResources().getIntArray(codes)) categoryCodes.add(Integer.toString(code));
            categoryLabels.addAll(Arrays.asList(getResources().getStringArray(labels)));
            rows.setOrientation(LinearLayout.VERTICAL);
            pane.addView(rows);
            add.setText(addLabel);
            add.setOnClickListener(v -> {
                EditText description = addRow("", "");
                description.requestFocus();
                var keyboard = getSystemService(android.view.inputmethod.InputMethodManager.class);
                if (keyboard != null) keyboard.showSoftInput(description, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            });
            pane.addView(add);
        }

        EditText addRow(String codeValue, String descriptionValue) {
            var row = new LinearLayout(OwnProfileActivity.this);
            row.setOrientation(LinearLayout.VERTICAL);
            var descriptionRow = new LinearLayout(OwnProfileActivity.this);
            descriptionRow.setGravity(Gravity.CENTER_VERTICAL);

            var description = new EditText(OwnProfileActivity.this);
            description.setInputType(TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            description.setSingleLine(true);
            description.setHint(descriptionLabel);
            description.setText(descriptionValue);
            var fieldLayout = new LinearLayout.LayoutParams(0, -2, 1);
            fieldLayout.setMarginEnd(Math.round(8 * getResources().getDisplayMetrics().density));
            descriptionRow.addView(description, fieldLayout);
            var remove = new androidx.appcompat.widget.AppCompatImageButton(OwnProfileActivity.this);
            remove.setImageResource(R.drawable.ic_contact_delete);
            remove.setContentDescription(getString(R.string.profile_remove_entry));
            int touchSize = Math.round(48 * getResources().getDisplayMetrics().density);
            descriptionRow.addView(remove, new LinearLayout.LayoutParams(touchSize, touchSize));
            row.addView(descriptionRow);

            var category = new Spinner(OwnProfileActivity.this);
            category.setContentDescription(getString(R.string.profile_category));
            category.setMinimumHeight(touchSize);
            var codes = new ArrayList<>(categoryCodes);
            var labels = new ArrayList<>(categoryLabels);
            int selected = codes.indexOf(codeValue);
            if (selected < 0) {
                selected = codes.size();
                codes.add(codeValue);
                labels.add(getString(R.string.profile_unknown_category, codeValue));
            }
            var adapter = new ArrayAdapter<>(OwnProfileActivity.this, android.R.layout.simple_spinner_item, labels);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            category.setAdapter(adapter);
            category.setSelection(selected);
            row.addView(category, 0, new LinearLayout.LayoutParams(-1, -2));
            var rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.bottomMargin = Math.round(8 * getResources().getDisplayMetrics().density);
            rows.addView(row, rowParams);

            var entry = new CategoryInput(row, category, codes, description);
            entries.add(entry);
            remove.setOnClickListener(v -> {
                entries.remove(entry);
                rows.removeView(entry.view());
                add.setEnabled(entries.size() < limit);
            });
            add.setEnabled(entries.size() < limit);
            return description;
        }

        ArrayList<String> draft() {
            var values = new ArrayList<String>(entries.size() * 2);
            for (CategoryInput input : entries) {
                values.add(input.code());
                values.add(input.description().getText().toString());
            }
            return values;
        }

        void restore(List<String> values) {
            entries.clear();
            rows.removeAllViews();
            add.setEnabled(true);
            for (int i = 0; i + 1 < values.size(); i += 2) addRow(values.get(i), values.get(i + 1));
        }

        String serialize() {
            var lines = new ArrayList<String>(entries.size());
            for (CategoryInput input : entries) {
                String code = input.code();
                String description = input.description().getText().toString()
                        .replace('\r', ' ').replace('\n', ' ').trim();
                if (code.isEmpty() && description.isEmpty()) continue;
                lines.add((code.isEmpty() ? "0" : code) + " | " + description);
            }
            return lines.stream().collect(java.util.stream.Collectors.joining("\n"));
        }
    }

    private void choice(String name, Field key, List<String> labels, List<String> codes, String current) {
        TextView label = label(name);
        Spinner input = new Spinner(this);
        input.setId(android.view.View.generateViewId());
        label.setLabelFor(input.getId());
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        input.setAdapter(adapter);
        input.setSelection(Math.max(0, codes.indexOf(current)));
        currentPane.addView(input);
        fields.put(key, () -> codes.get(Math.max(0, input.getSelectedItemPosition())));
    }

    private void codedChoice(String name, Field key, int resource, int lastCode) {
        List<String> labels = new ArrayList<>();
        List<String> codes = new ArrayList<>();
        labels.add(getString(R.string.label_not_specified));
        codes.add("");
        String[] options = getResources().getStringArray(resource);
        for (int i = 0; i < options.length; i++) {
            labels.add(options[i]);
            codes.add(Integer.toString(i == options.length - 1 && lastCode > 0 ? lastCode : i + 1));
        }
        String current = loadedInfo.get(key);
        if (!codes.contains(current)) {
            labels.add(key == Field.OCCUPATION && "28".equals(current) ? options[options.length - 1]
                    : getString(R.string.label_unknown_code_1_s, current));
            codes.add(current);
        }
        choice(name, key, labels, codes, current);
    }

    private void addCountryPicker(Field key) {
        List<String> labels = new ArrayList<>();
        List<String> codes = new ArrayList<>();
        labels.add(getString(R.string.label_not_specified));
        codes.add("");
        for (String country : getResources().getStringArray(R.array.icq_countries)) {
            int separator = country.indexOf('|');
            codes.add(country.substring(0, separator));
            labels.add(country.substring(separator + 1));
        }
        String current = loadedInfo.get(key);
        if (!codes.contains(current)) {
            labels.add(getString(R.string.profile_country_unknown, current));
            codes.add(current);
        }
        choice(getString(R.string.label_country), key, labels, codes, current);
    }

    private void addBirthdayPicker() {
        TextView label = label(getString(R.string.label_birthday));
        Button picker = new com.google.android.material.button.MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        picker.setId(View.generateViewId());
        label.setLabelFor(picker.getId());
        picker.setAllCaps(false);
        String initial = loadedInfo.get(Field.BIRTHDAY);
        picker.setText(initial.isEmpty() ? getString(R.string.ui_select_date) : initial);
        final String[] selected = { initial };
        fields.put(Field.BIRTHDAY, () -> selected[0]);
        picker.setOnClickListener(v -> {
            Calendar today = Calendar.getInstance();
            int year = today.get(Calendar.YEAR);
            int month = today.get(Calendar.MONTH);
            int day = today.get(Calendar.DAY_OF_MONTH);
            if (selected[0].matches("[0-9]{2}\\.[0-9]{2}\\.[0-9]{4}")) {
                year = Integer.parseInt(selected[0].substring(6));
                month = Integer.parseInt(selected[0].substring(3, 5)) - 1;
                day = Integer.parseInt(selected[0].substring(0, 2));
            }
            DatePickerDialog dialog = new DatePickerDialog(this,
                    (view, chosenYear, chosenMonth, chosenDay) -> {
                        selected[0] = String.format(Locale.ROOT, "%02d.%02d.%04d",
                                chosenDay, chosenMonth + 1, chosenYear);
                        picker.setText(selected[0]);
                    }, year, month, day);
            dialog.getDatePicker().setMaxDate(today.getTimeInMillis());
            dialog.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, getString(R.string.ui_clear), (d, which) -> {
                selected[0] = "";
                picker.setText(R.string.ui_select_date);
            });
            dialog.show();
        });
        currentPane.addView(picker);
    }

    private void addTimeZone() {
        List<String> zones = new ArrayList<>();
        for (int minutes = -14 * 60; minutes <= 14 * 60; minutes += 30) {
            zones.add(String.format(Locale.ROOT, "UTC%s%02d:%02d",
                    minutes < 0 ? "-" : "+", Math.abs(minutes) / 60, Math.abs(minutes) % 60));
        }
        String current = loadedInfo.get(Field.TIME_ZONE).replace('−', '-');
        choice(getString(R.string.label_time_zone), Field.TIME_ZONE, zones, zones, current.isEmpty() ? "UTC+00:00" : current);
    }

    private void saveProfile() {
        Map<Field, String> changes = new EnumMap<>(Field.class);
        for (Map.Entry<Field, Supplier<String>> entry : fields.entrySet()) {
            String value = entry.getValue().get();
            if (!value.equals(savedValues.get(entry.getKey()))) changes.put(entry.getKey(), value);
        }
        if (changes.isEmpty()) {
            showStatus(getString(R.string.ui_no_changes_to_save));
            return;
        }

        boolean invalid = false;
        for (EditText input : textInputs.values()) input.setError(null);
        for (EmailInput input : emailInputs) input.address().setError(null);
        setEmailError(null);
        for (var entry : changes.entrySet()) {
            Field key = entry.getKey();
            if (key == Field.MARITAL) continue;
            try {
                if (key == Field.EDIT_EMAILS) {
                    boolean emailInvalid = false;
                    for (EmailInput input : emailInputs) {
                        String address = input.address().getText().toString().trim();
                        if (!address.isEmpty() && (!address.matches("[^\\s@|]+@[^\\s@|]+") || address.length() > 254)) {
                            input.address().setError(getString(R.string.profile_valid_email));
                            emailInvalid = true;
                        }
                    }
                    if (emailInvalid) throw new java.io.IOException("Enter a valid email address");
                    IcqProfileUpdate.encodeAdditionalEmails(entry.getValue());
                } else {
                    if (key == Field.EMAIL && !entry.getValue().isEmpty()
                            && !android.util.Patterns.EMAIL_ADDRESS.matcher(entry.getValue()).matches()) {
                        throw new java.io.IOException("Enter a valid email address");
                    }
                    org.jimm.legacy.protocol.IcqProfileUpdate.encode(
                            java.util.Collections.singletonMap(key, entry.getValue()), false);
                }
            } catch (java.io.IOException ex) {
                if (!invalid) {
                    Integer tab = fieldTabs.get(key);
                    if (tab != null && tabs.getTabAt(tab) != null) tabs.getTabAt(tab).select();
                }
                EditText input = textInputs.get(key);
                String message = UiErrors.describe(this, ex);
                if (input != null) input.setError(message);
                if (key == Field.EDIT_EMAILS) setEmailError(message);
                showStatus(message);
                invalid = true;
            }
        }
        if (invalid) {
            AppLogger.log("INFO", "Profile update blocked by validation");
            return;
        }

        IcqGateway.UserInfo update = new IcqGateway.UserInfo(loadedInfo.getUin());
        boolean languagesChanged = false;
        for (Map.Entry<Field, String> entry : changes.entrySet()) {
            Field key = entry.getKey();
            if (key == Field.MARITAL) continue;
            if (key == Field.LANGUAGE_1 || key == Field.LANGUAGE_2 || key == Field.LANGUAGE_3) {
                languagesChanged = true;
            } else {
                update.set(key, entry.getValue());
            }
        }
        if (languagesChanged) {
            for (Field language : LANGUAGES) update.set(language, fields.get(language).get());
        }

        AppLogger.log("INFO", "Profile update started: fields=" + changes.size());
        saveButton.setEnabled(false);
        showStatus(getString(R.string.ui_saving_profile));
        if (changes.size() == 1 && changes.containsKey(Field.MARITAL)) {
            finishSave(changes, java.util.Collections.singleton(Field.MARITAL), null);
            return;
        }
        boolean publishEmail = "Yes".equals(loadedInfo.get(Field.PUBLISH_EMAIL));
        new Thread(() -> {
            try {
                IcqGateway.get(this).saveOwnProfile(profileId, update, publishEmail,
                        (saved, error) -> runOnUiThread(() -> finishSave(changes, saved, error)));
            } catch (Exception ex) {
                AppLogger.logError("INFO", "Own profile save failed", ex);
                runOnUiThread(() -> finishSave(changes, java.util.Collections.emptySet(), ex.getMessage()));
            }
        }, "own-profile-save-screen").start();
    }

    private void finishSave(Map<Field, String> changes, java.util.Set<Field> saved, String error) {
        AppLogger.log("INFO", "Profile update " + (error == null ? "completed" : "unconfirmed")
                + ": confirmed fields=" + saved.size());
        if (!profileId.equals(AccountStore.profile(this))) return;
        if (error == null && changes.containsKey(Field.MARITAL)) {
            getSharedPreferences("own_profile_local", Context.MODE_PRIVATE).edit()
                    .putString(profileId + ".marital", changes.get(Field.MARITAL)).apply();
        }
        if (isFinishing() || isDestroyed()) return;
        saveButton.setEnabled(true);
        for (Field field : saved) {
            if (changes.containsKey(field)) savedValues.put(field, changes.get(field));
        }
        if (error != null) {
            for (Field field : changes.keySet()) {
                EditText input = textInputs.get(field);
                if (input != null && !saved.contains(field)) input.setError(getString(R.string.save_unconfirmed));
            }
            if (changes.containsKey(Field.EDIT_EMAILS) && !saved.contains(Field.EDIT_EMAILS)
                    && (changes.size() == 1 || !saved.isEmpty() || error.contains("email"))) {
                setEmailError(getString(R.string.save_unconfirmed));
                var tab = tabs.getTabAt(fieldTabs.get(Field.EDIT_EMAILS));
                if (tab != null) tab.select();
            }
            showStatus(getString(R.string.profile_save_error, UiErrors.describe(this, error)));
            return;
        }
        savedValues.putAll(changes);
        statusText.setVisibility(View.GONE);
        Toast.makeText(this, R.string.ui_profile_saved, Toast.LENGTH_SHORT).show();
    }
}
