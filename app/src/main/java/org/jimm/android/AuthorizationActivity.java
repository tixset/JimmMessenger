package org.jimm.android;

import android.content.Intent;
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
        String savedPassword = prefs.getString("acc_password", "");
        if (!savedUin.isEmpty()) uinInput.setText(savedUin);
        if (!savedPassword.isEmpty()) passwordInput.setText(savedPassword);
    }

    private void doConnect() {
        String uin = uinInput.getText().toString().trim();
        String password = passwordInput.getText().toString();
        if (uin.isEmpty() || password.isEmpty()) {
            AppLogger.log("AUTH", "Connect blocked: empty credentials");
            statusText.setText("UIN and password are required");
            return;
        }

        connectButton.setEnabled(false);
        statusText.setText("Connecting...");

        android.content.SharedPreferences prefs =
                PreferenceManager.getDefaultSharedPreferences(this);
        String server = prefs.getString("acc_server", "").trim();
        if (server.isEmpty()) {
            server = prefs.getString("net_server", "").trim();
        }
        if (server.isEmpty()) {
            AppLogger.log("AUTH", "Connect blocked: server is empty");
            connectButton.setEnabled(true);
            statusText.setText("Server is required (set it in Accounts or Network settings)");
            return;
        }
        String portStr = prefs.getString("acc_port", "").trim();
        if (portStr.isEmpty()) portStr = prefs.getString("net_port", "5190").trim();
        int port;
        try { port = Integer.parseInt(portStr); } catch (NumberFormatException ex) { AppLogger.logWarn("AUTH", "Invalid port '" + portStr + "', fallback to 5190", ex); port = 5190; }
        int timeoutSec;
        try { timeoutSec = Integer.parseInt(prefs.getString("net_ping_timeout", "30")); }
        catch (NumberFormatException ex) { AppLogger.logWarn("AUTH", "Invalid timeout, fallback to 30 seconds", ex); timeoutSec = 30; }
        boolean secureLogin = prefs.getBoolean("net_secure_login", false);

        // Persist credentials so Accounts screen and next launches stay in sync.
        prefs.edit()
                .putString("acc_uin", uin)
                .putString("acc_password", password)
                .apply();

        AppLogger.log("AUTH", "Connect requested: uin=" + uin + ", server=" + server + ", port=" + port + ", timeoutSec=" + timeoutSec + ", secureLogin=" + secureLogin);

        Intent intent = new Intent(this, LoadingActivity.class);
        intent.putExtra(LoadingActivity.EXTRA_UIN, uin);
        intent.putExtra(LoadingActivity.EXTRA_PASSWORD, password);
        intent.putExtra(LoadingActivity.EXTRA_SERVER, server);
        intent.putExtra(LoadingActivity.EXTRA_PORT, port);
        intent.putExtra(LoadingActivity.EXTRA_TIMEOUT_MS, timeoutSec * 1000);
        intent.putExtra(LoadingActivity.EXTRA_SECURE_LOGIN, secureLogin);
        startActivity(intent);
        finish();
    }
}
