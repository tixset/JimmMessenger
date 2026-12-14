package org.jimm.android;

import android.content.SharedPreferences;

import org.jimm.legacy.transport.ProxyTunnel;

record ConnectionSettings(String server, int port, int authorizationTimeoutMs, int bosTimeoutMs, boolean secureLogin) {
    static ConnectionSettings read(SharedPreferences prefs) {
        var endpoint = endpoint(prefs, true);
        return new ConnectionSettings(endpoint.host(), endpoint.port(),
                timeout(timeoutSeconds(prefs, "net_authorization_timeout"), "Authorization timeout"),
                timeout(timeoutSeconds(prefs, "net_bos_timeout"), "BOS timeout"),
                prefs.getBoolean("net_secure_login", true));
    }

    static boolean automaticAllowed(android.content.Context context) {
        var prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context);
        if (!"unmetered".equals(prefs.getString("net_auto_network", "any"))) return true;
        var manager = context.getSystemService(android.net.ConnectivityManager.class);
        return manager != null && manager.getActiveNetwork() != null && !manager.isActiveNetworkMetered();
    }

    record Endpoint(String host, int port) { }

    static Endpoint endpoint(SharedPreferences prefs, boolean account) {
        String server = account ? preferredValue(prefs, "acc_server", "net_server", "")
                : prefs.getString("net_server", "").trim();
        if (server.isEmpty()) throw new IllegalArgumentException("Set a server in Accounts or Network settings");
        String rawPort = account ? preferredValue(prefs, "acc_port", "net_port", "5190")
                : prefs.getString("net_port", "5190").trim();
        return new Endpoint(server, port(rawPort, "Server port"));
    }

    static String timeoutSeconds(SharedPreferences prefs, String key) {
        return preferredValue(prefs, key, "net_ping_timeout", "10");
    }

    static int timeout(String seconds, String label) {
        return number(seconds.trim(), Integer.MAX_VALUE / 1000, label) * 1000;
    }

    static ProxyTunnel proxy(SharedPreferences prefs) {
        return proxy(prefs, true);
    }

    static ProxyTunnel proxy(SharedPreferences prefs, boolean account) {
        String mode = account ? proxyMode(prefs, "acc_proxy_") : "INHERIT";
        String prefix = "acc_proxy_";
        if (mode.equals("INHERIT")) {
            prefix = "net_proxy_";
            mode = proxyMode(prefs, prefix);
        }
        ProxyTunnel.Type type = ProxyTunnel.Type.valueOf(mode);
        if (type == ProxyTunnel.Type.DIRECT) {
            return ProxyTunnel.DIRECT;
        }
        String portValue = prefs.getString(prefix + "port", "").trim();
        return new ProxyTunnel(type, prefs.getString(prefix + "host", "").trim(),
                portValue.isEmpty() ? type.defaultPort : port(portValue, "Proxy port"),
                prefs.getString(prefix + "username", ""), CredentialStore.proxyPassword(prefs, prefix));
    }

    static String proxyMode(SharedPreferences prefs, String prefix) {
        String mode = prefs.getString(prefix + "type", "");
        if (!mode.isEmpty()) {
            return mode;
        }
        if (prefix.equals("acc_proxy_")) {
            return "INHERIT";
        }
        return prefs.getBoolean("net_proxy_enabled", false) ? "SOCKS5" : "DIRECT";
    }

    private static String preferredValue(SharedPreferences prefs, String override, String fallback,
                                         String defaultValue) {
        String value = prefs.getString(override, "").trim();
        return value.isEmpty() ? prefs.getString(fallback, defaultValue).trim() : value;
    }

    static int port(String value, String label) {
        return number(value, 65535, label);
    }

    private static int number(String value, int max, String label) {
        try {
            int number = Integer.parseInt(value);
            if (number >= 1 && number <= max) {
                return number;
            }
        } catch (NumberFormatException ignored) {
            // Use the same error for an invalid number or an out-of-range value.
        }
        throw new IllegalArgumentException(label + " must be between 1 and " + max);
    }
}
