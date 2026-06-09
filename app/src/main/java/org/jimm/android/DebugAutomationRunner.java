package org.jimm.android;

import android.content.Context;
import android.content.Intent;

import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.ChatMessage;
import org.jimm.android.model.Contact;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.jimm.legacy.transport.LegacyIcqSession;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

final class DebugAutomationRunner {
    static final String EXTRA_SCENARIO = "scenario";
    static final String EXTRA_QUERY = "query";
    static final String EXTRA_TIMEOUT_MS = "timeout_ms";
    static final String EXTRA_OUTPUT_NAME = "output_name";
    static final String EXTRA_CLEAR_LOGS = "clear_logs";

    static final String ACTION_RUN = "org.jimm.android.DEBUG_AUTOMATION_RUN";

    private static final String SCENARIO_AUTH = "auth";
    private static final String SCENARIO_CONNECT = "connect";
    private static final String SCENARIO_CONNECT_HOLD = "connect-hold";
    private static final String SCENARIO_CONNECT_SEARCH = "connect-search";
    private static final String SCENARIO_PROBE_SEARCH = "probe-search";
    private static final String SCENARIO_PROBE_HOLD = "probe-hold";
    private static final String SCENARIO_OPEN_LOGS = "open-logs";
    private static final String SCENARIO_OPEN_CHAT = "open-chat";

    private DebugAutomationRunner() {
    }

    static void execute(Context context, Intent intent, Runnable onFinish) {
        Context appContext = context.getApplicationContext();
        String scenario = stringExtra(intent, EXTRA_SCENARIO, SCENARIO_CONNECT_SEARCH);
        String query = stringExtra(intent, EXTRA_QUERY, "100003");
        int timeoutMs = intent.getIntExtra(EXTRA_TIMEOUT_MS, 30_000);
        String outputName = stringExtra(intent, EXTRA_OUTPUT_NAME, "autodebug-latest.txt");
        boolean clearLogs = intent.getBooleanExtra(EXTRA_CLEAR_LOGS, true);

        new Thread(() -> {
            try {
                if (clearLogs) {
                    AppLogger.clear(appContext);
                }
                AppLogger.log("AUTO", "Debug automation started: scenario=" + scenario + ", query=" + query + ", timeoutMs=" + timeoutMs + ", output=" + outputName);
                runScenario(appContext, scenario, query, timeoutMs, outputName);
            } finally {
                if (onFinish != null) {
                    onFinish.run();
                }
            }
        }, "debug-automation").start();
    }

    private static void runScenario(Context context, String scenario, String query, int timeoutMs, String outputName) {
        boolean success = false;
        String failure = null;
        IcqGateway gateway = IcqGateway.get(context);
        try {
            if (SCENARIO_OPEN_LOGS.equals(scenario)) {
                openLogsActivity(context);
                success = true;
                return;
            }
            if (SCENARIO_OPEN_CHAT.equals(scenario)) {
                openChatActivity(context, query);
                success = true;
                return;
            }

            forceDisconnect(gateway);
            AuthConfig config = loadConfig(context);
            LegacyIcqSession.AuthCookie cookie = requestAuthCookie(config, timeoutMs);
            if (SCENARIO_AUTH.equals(scenario)) {
                success = true;
                return;
            }

            if (SCENARIO_PROBE_SEARCH.equals(scenario)) {
                DeviceLegacyProbe.run(cookie, config.uin, query, timeoutMs);
                success = true;
                return;
            }

            if (SCENARIO_PROBE_HOLD.equals(scenario)) {
                DeviceLegacyProbe.run(cookie, config.uin, query, timeoutMs, 5_000);
                success = true;
                return;
            }

            gateway.startMainSession(cookie, config.uin, timeoutMs);
            AppLogger.log("AUTO", "Main session started for automation scenario");

            if (SCENARIO_CONNECT_SEARCH.equals(scenario)) {
                runSearch(gateway, query, timeoutMs);
            } else if (SCENARIO_CONNECT_HOLD.equals(scenario)) {
                int holdMs = parseHoldMs(query);
                AppLogger.log("AUTO", "Holding connected session for " + holdMs + " ms");
                Thread.sleep(holdMs);
            } else if (!SCENARIO_CONNECT.equals(scenario)) {
                throw new IOException("Unknown automation scenario: " + scenario);
            }
            success = true;
        } catch (Exception ex) {
            failure = ex.getMessage();
            AppLogger.logError("AUTO", "Automation scenario failed", ex);
        } finally {
            try {
                forceDisconnect(gateway);
            } catch (Exception ex) {
                AppLogger.logError("AUTO", "Failed to stop gateway after automation scenario", ex);
            }
            AppLogger.log("AUTO", "RESULT=" + (success ? "OK" : "FAIL") + (failure == null || failure.isEmpty() ? "" : " | " + failure));
            exportLogs(context, outputName);
        }
    }

    private static void runSearch(IcqGateway gateway, String query, int timeoutMs) throws Exception {
        if (!gateway.isConnected()) {
            throw new IOException("Gateway is not connected before search");
        }
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<List<IcqGateway.SearchResult>> resultsRef = new AtomicReference<>();
        AtomicReference<String> errorRef = new AtomicReference<>();
        gateway.searchUsers(query, (results, error) -> {
            resultsRef.set(results);
            errorRef.set(error);
            latch.countDown();
        });
        if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
            throw new IOException("Automation search timeout for query=" + query);
        }
        String error = errorRef.get();
        if (error != null && !error.trim().isEmpty()) {
            throw new IOException("Automation search failed: " + error);
        }
        List<IcqGateway.SearchResult> results = resultsRef.get();
        int count = results == null ? 0 : results.size();
        AppLogger.log("AUTO", "Search completed: query='" + query + "', results=" + count);
        if (results != null) {
            for (int i = 0; i < results.size() && i < 3; i++) {
                IcqGateway.SearchResult result = results.get(i);
                AppLogger.log("AUTO", "Search hit #" + i + ": uin=" + result.getUin() + ", nick=" + result.getNick() + ", status=" + result.getStatus());
            }
        }
    }

    private static LegacyIcqSession.AuthCookie requestAuthCookie(AuthConfig config, int timeoutMs) throws Exception {
        AppLogger.log("AUTO", "Requesting auth cookie for uin=" + config.uin + ", server=" + config.server + ":" + config.port + ", secureLogin=" + config.secureLogin);
        LegacyIcqSession session = new LegacyIcqSession();
        try {
            session.connect(config.server, config.port, timeoutMs);
            return session.requestAuthCookie(config.uin, config.password, config.secureLogin,
                    msg -> AppLogger.log("AUTO-PROGRESS", msg));
        } finally {
            try {
                session.close();
            } catch (IOException ex) {
                AppLogger.logError("AUTO", "Failed to close auth session", ex);
            }
        }
    }

    private static void forceDisconnect(IcqGateway gateway) {
        if (gateway.isConnected()) {
            AppLogger.log("AUTO", "Stopping previous main session before automation step");
        }
        gateway.stopMainSession();
    }

    private static void exportLogs(Context context, String outputName) {
        try {
            File file = AppLogger.saveSnapshot(context, outputName);
            AppLogger.log("AUTO", "Exported debug log to " + file.getAbsolutePath());
        } catch (IOException ex) {
            AppLogger.logError("AUTO", "Failed to export debug log snapshot", ex);
        }
    }

    private static AuthConfig loadConfig(Context context) throws IOException {
        android.content.SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String uin = valueOrDefault(prefs.getString("acc_uin", ""), "");
        String password = valueOrDefault(prefs.getString("acc_password", ""), "");
        String server = valueOrDefault(prefs.getString("acc_server", ""), valueOrDefault(prefs.getString("net_server", ""), "oscar.example.com"));
        String portRaw = valueOrDefault(prefs.getString("acc_port", ""), valueOrDefault(prefs.getString("net_port", "5190"), "5190"));
        int port;
        try {
            port = Integer.parseInt(portRaw);
        } catch (NumberFormatException ex) {
            AppLogger.logWarn("AUTO", "Invalid automation port '" + portRaw + "', fallback to 5190", ex);
            port = 5190;
        }
        boolean secureLogin = prefs.getBoolean("net_secure_login", false);
        if (uin.isEmpty() || password.isEmpty() || server.isEmpty()) {
            throw new IOException("Automation credentials are incomplete in SharedPreferences");
        }
        return new AuthConfig(uin, password, server, port, secureLogin);
    }

    private static String stringExtra(Intent intent, String key, String fallback) {
        String value = intent.getStringExtra(key);
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private static String valueOrDefault(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private static int parseHoldMs(String query) {
        try {
            int parsed = Integer.parseInt(query);
            if (parsed < 1000) {
                return 1000;
            }
            return Math.min(parsed, 60_000);
        } catch (NumberFormatException ignored) {
            return 15_000;
        }
    }

    private static void openLogsActivity(Context context) {
        Intent intent = new Intent(context, LogsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        context.startActivity(intent);
        AppLogger.log("AUTO", "Launched LogsActivity via automation");
    }

    private static void openChatActivity(Context context, String query) throws IOException {
        String uin = query == null ? "" : query.trim();
        if (uin.isEmpty()) {
            AppState state = AppState.get(context);
            for (Contact contact : state.getContacts()) {
                if (contact != null && contact.getUin() != null && !contact.getUin().trim().isEmpty()) {
                    uin = contact.getUin().trim();
                    break;
                }
            }
            if (uin.isEmpty()) {
                for (ChatMessage message : state.getUnreadMessages()) {
                    if (message != null && message.getContactUin() != null && !message.getContactUin().trim().isEmpty()) {
                        uin = message.getContactUin().trim();
                        break;
                    }
                }
            }
        }
        if (uin.isEmpty()) {
            throw new IOException("Cannot open chat automatically: provide EXTRA_QUERY with contact UIN or add at least one contact");
        }
        Intent intent = new Intent(context, ChatActivity.class)
                .putExtra(ChatActivity.EXTRA_CONTACT_UIN, uin)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        context.startActivity(intent);
        AppLogger.log("AUTO", "Launched ChatActivity via automation for uin=" + uin);
    }

    private static final class AuthConfig {
        final String uin;
        final String password;
        final String server;
        final int port;
        final boolean secureLogin;

        AuthConfig(String uin, String password, String server, int port, boolean secureLogin) {
            this.uin = uin;
            this.password = password;
            this.server = server;
            this.port = port;
            this.secureLogin = secureLogin;
        }
    }
}