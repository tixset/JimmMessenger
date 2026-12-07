package org.jimm.android;

import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;

public class AuthorizationActivity extends AppCompatActivity {
    private EditText uinInput;
    private EditText passwordInput;
    private TextView statusText;
    private Button connectButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_authorization);

        uinInput = findViewById(R.id.uinInput);
        passwordInput = findViewById(R.id.passwordInput);
        passwordInput.setSaveEnabled(false);
        statusText = findViewById(R.id.authStatusText);
        connectButton = findViewById(R.id.connectButton);
        ImageButton backButton = findViewById(R.id.authBackButton);

        backButton.setOnClickListener(v -> finish());
        connectButton.setOnClickListener(v -> doConnect());

        AppLogger.log("AUTH", "Authorization screen opened");

        // Pre-fill from Accounts settings
        android.content.SharedPreferences prefs =
                PreferenceManager.getDefaultSharedPreferences(this);
        String savedUin = prefs.getString("acc_uin", "");
        String savedPassword = "";
        try {
            savedPassword = CredentialStore.password(prefs);
        } catch (IllegalArgumentException ex) {
            statusText.setText(UiErrors.describe(this, ex));
        }
        if (!savedUin.isEmpty()) uinInput.setText(savedUin);
        if (!savedPassword.isEmpty()) passwordInput.setText(savedPassword);
    }

    private void doConnect() {
        String uin = uinInput.getText().toString().trim();
        String password = passwordInput.getText().toString();
        if (uin.isEmpty() || password.isEmpty()) {
            AppLogger.log("AUTH", "Connect blocked: empty credentials");
            statusText.setText(R.string.auth_missing_credentials);
            return;
        }

        connectButton.setEnabled(false);
        statusText.setText(R.string.auth_connecting);

        android.content.SharedPreferences prefs =
                PreferenceManager.getDefaultSharedPreferences(this);
        ConnectionSettings settings;
        try {
            AccountStore.activate(this, prefs, uin, password);
            settings = ConnectionSettings.read(prefs);
        } catch (IllegalArgumentException ex) {
            connectButton.setEnabled(true);
            statusText.setText(UiErrors.describe(this, ex));
            return;
        }

        AppLogger.log("AUTH", "Connect requested: uin=" + uin + ", server=" + settings.server()
                + ", port=" + settings.port());
        startActivity(LoadingActivity.createIntent(this, uin, settings));
        finish();
    }
}
