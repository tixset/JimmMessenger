package org.jimm.android;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;
import org.jimm.legacy.transport.LegacyIcqSession;

/**
 * Debug activity that immediately triggers authorization flow without UI.
 * Used for testing/debugging without user interaction.
 * Start with: adb shell am start -n org.jimm.android/.DebugAuthActivity
 */
public class DebugAuthActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLogger.log("DEBUG", "DebugAuthActivity: Triggering auto-auth");
        
        // Get settings from SharedPreferences
        var prefs = PreferenceManager.getDefaultSharedPreferences(this);
        String uin = prefs.getString("acc_uin", "100002");
        String password = CredentialStore.password(prefs);
        String server = prefs.getString("acc_server", "");
        if (server == null || server.trim().isEmpty()) {
            server = prefs.getString("net_server", "");
        }
        if (server == null || server.trim().isEmpty()) {
            AppLogger.logWarn("DEBUG", "Configure an OSCAR server before running debug authorization");
            finish();
            return;
        }
        String portRaw = prefs.getString("acc_port", "");
        if (portRaw == null || portRaw.trim().isEmpty()) {
            portRaw = prefs.getString("net_port", "5190");
        }
        int port;
        try {
            port = Integer.parseInt(portRaw);
        } catch (NumberFormatException ex) {
            AppLogger.logWarn("DEBUG", "Invalid debug auth port '" + portRaw + "', fallback to 5190", ex);
            port = 5190;
        }
        boolean secureLogin = prefs.getBoolean("net_secure_login", false);
        
        final String uinFinal = uin;
        final String passwordFinal = password;
        final String serverFinal = server;
        final int portFinal = port;
        final boolean secureLoginFinal = secureLogin;

        AppLogger.log("DEBUG", "Auto-auth: uin=" + uinFinal + ", server=" + serverFinal + ":" + portFinal + ", secureLogin=" + secureLoginFinal);
        
        // Trigger auth in background thread
        new Thread(() -> {
            try {
                LegacyIcqSession session = new LegacyIcqSession();
                // Must connect first before requesting auth cookie
                session.connect(serverFinal, portFinal, 120000);
                AppLogger.log("DEBUG", "Connected to " + serverFinal + ":" + portFinal);
                
                LegacyIcqSession.AuthCookie cookie = session.requestAuthCookie(
                    uinFinal, passwordFinal, secureLoginFinal, msg -> AppLogger.log("DEBUG-PROGRESS", msg)
                );
                AppLogger.log("DEBUG", "Auth succeeded: server=" + cookie.getServer());
            } catch (Exception ex) {
                AppLogger.logError("DEBUG", "Auth failed", ex);
            } finally {
                new Handler(Looper.getMainLooper()).post(this::finish);
            }
        }).start();
    }
}

