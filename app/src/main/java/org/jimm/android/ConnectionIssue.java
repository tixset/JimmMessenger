package org.jimm.android;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.provider.Settings;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import org.jimm.legacy.protocol.ProtocolException;
import org.jimm.legacy.transport.ProxyTunnel;

record ConnectionIssue(int label, Destination destination, int serverCode) {
    enum Destination { DEVICE_NETWORK, PROXY, SERVER, ACCOUNT }

    static ConnectionIssue noNetwork() {
        return new ConnectionIssue(R.string.connection_issue_no_network, Destination.DEVICE_NETWORK, -1);
    }

    static ConnectionIssue classify(Context context, Throwable error) {
        var connectivity = context.getSystemService(ConnectivityManager.class);
        if (connectivity != null && connectivity.getActiveNetwork() == null) return noNetwork();
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ProxyTunnel.ProxyException proxy) {
                int id = switch (proxy.failure) {
                    case DNS -> R.string.test_proxy_dns;
                    case CONNECTION -> R.string.test_proxy_connection;
                    case AUTHENTICATION -> R.string.test_proxy_authentication;
                    case CERTIFICATE -> R.string.test_proxy_certificate;
                    case DESTINATION_DENIED -> R.string.test_proxy_denied;
                    case DESTINATION_UNREACHABLE -> R.string.test_proxy_unreachable;
                    case PROTOCOL -> R.string.test_proxy_protocol;
                };
                return new ConnectionIssue(id, Destination.PROXY, -1);
            }
            if (cause instanceof ProtocolException protocol && protocol.getErrorCode() == 201
                    && protocol.getMessage() != null && protocol.getMessage().startsWith("Server auth error code=")) {
                return new ConnectionIssue(R.string.connection_issue_rejected, Destination.ACCOUNT, protocol.getExtErrorCode());
            }
            if (cause instanceof java.net.ConnectException) {
                return new ConnectionIssue(R.string.connection_issue_refused, Destination.SERVER, -1);
            }
            if (cause instanceof java.net.UnknownHostException) {
                return new ConnectionIssue(R.string.connection_issue_server_dns, Destination.SERVER, -1);
            }
            if (cause.getCause() == cause) break;
        }
        if (error instanceof IllegalArgumentException && error.getMessage() != null) {
            String detail = error.getMessage();
            if (detail.startsWith("Proxy") || detail.contains("ProxyTunnel.Type")) {
                return new ConnectionIssue(R.string.connection_issue_proxy_settings, Destination.PROXY, -1);
            }
            if (detail.contains("password") || detail.contains("credentials")) {
                return new ConnectionIssue(R.string.connect_no_credentials, Destination.ACCOUNT, -1);
            }
            if (detail.contains("server") || detail.startsWith("Server")) {
                return new ConnectionIssue(R.string.connect_server_required, Destination.SERVER, -1);
            }
        }
        return null;
    }

    String text(Context context) {
        return serverCode < 0 ? context.getString(label) : context.getString(label, serverCode);
    }

    int settingsLabel() {
        return switch (destination) {
            case DEVICE_NETWORK -> R.string.connection_open_device_settings;
            case PROXY -> R.string.connection_open_proxy_settings;
            case SERVER -> R.string.connection_open_server_settings;
            case ACCOUNT -> R.string.ui_accounts;
        };
    }

    void openSettings(AppCompatActivity activity) {
        var prefs = PreferenceManager.getDefaultSharedPreferences(activity);
        switch (destination) {
            case DEVICE_NETWORK -> activity.startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
            case PROXY -> {
                String prefix = "INHERIT".equals(ConnectionSettings.proxyMode(prefs, "acc_proxy_"))
                        ? "net_proxy_" : "acc_proxy_";
                ProxySettingsDialog.show(activity, prefs, prefix, () -> {});
            }
            case SERVER -> {
                boolean override = !prefs.getString("acc_server", "").chars().allMatch(Character::isWhitespace)
                        || !prefs.getString("acc_port", "").chars().allMatch(Character::isWhitespace);
                activity.startActivity(new Intent(activity, override ? AccountsActivity.class : NetworkSettingsActivity.class));
            }
            case ACCOUNT -> activity.startActivity(new Intent(activity, AccountsActivity.class));
        }
    }

    private static volatile ConnectionIssue last;
    static ConnectionIssue last() { return last; }
    static void report(ConnectionIssue issue) { last = issue; }

    static ConnectionIssue current() {
        return org.jimm.android.state.ConnectionState.phase() == org.jimm.android.state.ConnectionState.Phase.WAITING_NETWORK
                ? noNetwork() : last;
    }
}
