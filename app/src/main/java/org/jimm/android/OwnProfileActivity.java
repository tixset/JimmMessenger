package org.jimm.android;

import android.os.Bundle;
import android.text.InputType;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.net.IcqGateway;

public class OwnProfileActivity extends AppCompatActivity {
    private TextView statusText;
    private TextView uinText;
    private LinearLayout fieldsContainer;

    private EditText nick;
    private EditText firstName;
    private EditText lastName;
    private EditText email;
    private EditText city;
    private EditText birthday;
    private EditText cell;
    private EditText home;
    private EditText work;
    private Spinner gender;

    private IcqGateway.UserInfo loadedInfo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_own_profile);

        ImageButton backButton = findViewById(R.id.profileBackButton);
        statusText = findViewById(R.id.profileStatus);
        uinText = findViewById(R.id.profileUinText);
        fieldsContainer = findViewById(R.id.profileFieldsContainer);

        backButton.setOnClickListener(v -> finish());
        loadProfile();
    }

    private void loadProfile() {
        IcqGateway gateway = IcqGateway.get(this);
        if (!gateway.isConnected()) {
            statusText.setText("Connect first");
            Toast.makeText(this, "Connect first", Toast.LENGTH_SHORT).show();
            return;
        }
        statusText.setText("Loading profile from server...");

        new Thread(() -> {
            try {
                gateway.requestOwnProfile((result, error) -> runOnUiThread(() -> {
                    if (error != null) {
                        statusText.setText("Profile load failed: " + error);
                        return;
                    }
                    if (result == null) {
                        statusText.setText("Profile is empty");
                        return;
                    }
                    loadedInfo = result;
                    buildForm(result);
                    statusText.setText("Ready to save");
                }));
            } catch (Exception ex) {
                AppLogger.logError("INFO", "Own profile load failed", ex);
                runOnUiThread(() -> statusText.setText("Profile load failed: " + ex.getMessage()));
            }
        }, "own-profile-load-screen").start();
    }

    private void buildForm(IcqGateway.UserInfo info) {
        uinText.setText("UIN: " + info.getUin());

        nick = createField("Nick", info.getNick(), InputType.TYPE_CLASS_TEXT);
        firstName = createField("First name", info.getFirstName(), InputType.TYPE_CLASS_TEXT);
        lastName = createField("Last name", info.getLastName(), InputType.TYPE_CLASS_TEXT);
        email = createField("Email", info.getEmail(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        city = createField("City", info.getCity(), InputType.TYPE_CLASS_TEXT);
        birthday = createField("Birthday dd.MM.yyyy", info.getBirthday(), InputType.TYPE_CLASS_TEXT);
        cell = createField("Cell phone", info.getCellPhone(), InputType.TYPE_CLASS_PHONE);
        home = createField("Home phone", info.getHomePhone(), InputType.TYPE_CLASS_PHONE);
        work = createField("Work phone", info.getWorkPhone(), InputType.TYPE_CLASS_PHONE);

        gender = new Spinner(this);
        String[] genders = new String[] {"Unknown", "Female", "Male"};
        gender.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, genders));
        if ("Female".equalsIgnoreCase(info.getGender())) {
            gender.setSelection(1);
        } else if ("Male".equalsIgnoreCase(info.getGender())) {
            gender.setSelection(2);
        } else {
            gender.setSelection(0);
        }
        fieldsContainer.addView(gender);

        Button save = new Button(this);
        save.setText("Save");
        save.setOnClickListener(v -> saveProfile());
        fieldsContainer.addView(save);
    }

    private EditText createField(String hint, String value, int inputType) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setText(value == null ? "" : value);
        field.setInputType(inputType);
        fieldsContainer.addView(field);
        return field;
    }

    private void saveProfile() {
        if (loadedInfo == null) {
            statusText.setText("Profile not loaded yet");
            return;
        }

        IcqGateway.UserInfo updated = new IcqGateway.UserInfo(loadedInfo.getUin());
        updated.setNick(nick.getText().toString().trim());
        updated.setFirstName(firstName.getText().toString().trim());
        updated.setLastName(lastName.getText().toString().trim());
        updated.setEmail(email.getText().toString().trim());
        updated.setCity(city.getText().toString().trim());
        updated.setBirthday(birthday.getText().toString().trim());
        updated.setCellPhone(cell.getText().toString().trim());
        updated.setHomePhone(home.getText().toString().trim());
        updated.setWorkPhone(work.getText().toString().trim());
        updated.setGender(String.valueOf(gender.getSelectedItem()));

        statusText.setText("Saving profile...");
        new Thread(() -> {
            try {
                IcqGateway.get(this).saveOwnProfile(updated, error -> runOnUiThread(() -> {
                    if (error == null) {
                        statusText.setText("Profile saved");
                        Toast.makeText(this, "Profile saved", Toast.LENGTH_SHORT).show();
                    } else {
                        statusText.setText("Profile save failed: " + error);
                    }
                }));
            } catch (Exception ex) {
                AppLogger.logError("INFO", "Own profile save failed", ex);
                runOnUiThread(() -> statusText.setText("Profile save failed: " + ex.getMessage()));
            }
        }, "own-profile-save-screen").start();
    }
}