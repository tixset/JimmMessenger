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
        Button saveButton = findViewById(R.id.savePasswordButton);
        TextView status = findViewById(R.id.passwordStatus);

        backButton.setOnClickListener(v -> finish());
        saveButton.setOnClickListener(v -> {
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
            String currentEntered = currentPasswordInput.getText().toString();
            String currentSaved = prefs.getString("acc_password", "");
            if (!currentSaved.equals(currentEntered)) {
                status.setText("Current password is incorrect");
                return;
            }
            String p1 = newPasswordInput.getText().toString();
            String p2 = confirmPasswordInput.getText().toString();
            if (p1.isEmpty()) {
                status.setText("Password cannot be empty");
                return;
            }
            if (!p1.equals(p2)) {
                status.setText("Passwords do not match");
                return;
            }
            prefs.edit().putString("acc_password", p1).apply();
            status.setText("Password updated");
            Toast.makeText(this, "Password updated", Toast.LENGTH_SHORT).show();
        });
    }
}