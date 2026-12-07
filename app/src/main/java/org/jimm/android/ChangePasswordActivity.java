package org.jimm.android;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

public class ChangePasswordActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_change_password);

        ImageButton backButton = findViewById(R.id.passwordBackButton);
        EditText currentPasswordInput = findViewById(R.id.currentPasswordInput);
        EditText newPasswordInput = findViewById(R.id.newPasswordInput);
        EditText confirmPasswordInput = findViewById(R.id.confirmPasswordInput);
        currentPasswordInput.setSaveEnabled(false);
        newPasswordInput.setSaveEnabled(false);
        confirmPasswordInput.setSaveEnabled(false);
        Button saveButton = findViewById(R.id.savePasswordButton);
        TextView status = findViewById(R.id.passwordStatus);

        backButton.setOnClickListener(v -> finish());
        saveButton.setOnClickListener(v -> {
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
            String currentEntered = currentPasswordInput.getText().toString();
            String currentSaved;
            try {
                currentSaved = CredentialStore.password(prefs);
            } catch (IllegalArgumentException ex) {
                status.setText(UiErrors.describe(this, ex));
                return;
            }
            if (!currentSaved.equals(currentEntered)) {
                status.setText(R.string.ui_current_password_is_incorrect);
                return;
            }
            String p1 = newPasswordInput.getText().toString();
            String p2 = confirmPasswordInput.getText().toString();
            if (p1.isEmpty()) {
                status.setText(R.string.ui_password_cannot_be_empty);
                return;
            }
            if (!p1.equals(p2)) {
                status.setText(R.string.ui_passwords_do_not_match);
                return;
            }
            try {
                CredentialStore.savePassword(prefs, p1);
            } catch (IllegalArgumentException ex) {
                status.setText(UiErrors.describe(this, ex));
                return;
            }
            status.setText(R.string.ui_password_updated);
            Toast.makeText(this, R.string.ui_password_updated, Toast.LENGTH_SHORT).show();
        });
    }
}