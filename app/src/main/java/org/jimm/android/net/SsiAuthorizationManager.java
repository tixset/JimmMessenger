package org.jimm.android.net;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import org.jimm.android.R;
import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.ChatMessage;
import org.jimm.android.model.Contact;
import org.jimm.android.net.IcqGateway.AuthorizationDecision;
import org.jimm.android.net.IcqGateway.PendingAuthorization;
import org.jimm.android.state.AppState;
import org.jimm.legacy.protocol.SsiAuthorization;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class SsiAuthorizationManager {
    interface Transport { void send(int command, byte[] payload) throws IOException; }

    interface Events {
        void granted(String uin);
        boolean requested(String account, String uin);
        void received(String account, String uin, String message, long timestamp);
    }

    private final Context appContext;
    private final Transport transport;
    private final Events events;

    SsiAuthorizationManager(Context context, Transport transport, Events events) {
        appContext = context;
        this.transport = transport;
        this.events = events;
    }

    private static String hexWord(int code) { return String.format(java.util.Locale.ROOT, "0x%04X", code); }

    void request(String account, String uin, String reason) throws IOException {
        synchronized (AUTHORIZATION_REQUEST_LOCK) {
            sendAuthorization(SsiAuthorization.REQUEST, uin, reason, false);
            authorizationRequests(appContext).edit().putBoolean(outgoingPrefix(selectedAuthorizationAccount(appContext)) + uin, true).apply();
        }
    }

    private static String outgoingPrefix(String account) { return "outgoing:" + account + ":"; }

    static boolean hasPendingOutgoing(Context context, String uin) {
        String account = selectedAuthorizationAccount(context);
        return !account.isEmpty() && authorizationRequests(context).getBoolean(outgoingPrefix(account) + uin, false);
    }

    void grant(String uin, String reason) throws IOException {
        sendAuthorization(SsiAuthorization.GRANT, uin, reason, true);
    }


    static boolean hasGranted(Context context, String uin) {
        String account = selectedAuthorizationAccount(context);
        if (account.isEmpty()) return false;
        SharedPreferences prefs = authorizationRequests(context);
        String key = grantPrefix(account) + uin;
        if (prefs.contains(key)) return prefs.getBoolean(key, false);
        return authorizationDecisions(context).stream()
                .anyMatch(decision -> decision.granted() && uin.equals(decision.uin()));
    }

    static boolean hasReceivedGrant(Context context, String uin) {
        String account = selectedAuthorizationAccount(context);
        return !account.isEmpty()
                && authorizationRequests(context).getBoolean(receivedGrantPrefix(account) + uin, false);
    }

    void recordGrant(String account, String uin, boolean granted) {
        authorizationRequests(appContext).edit().putBoolean(grantPrefix(selectedAuthorizationAccount(appContext)) + uin, granted).apply();
    }

    private static String grantPrefix(String account) { return "granted:" + account + ":"; }
    private static String receivedGrantPrefix(String account) { return "received_grant:" + account + ":"; }

    public static List<PendingAuthorization> pendingAuthorizations(Context context) {
        String account = selectedAuthorizationAccount(context);
        List<PendingAuthorization> result = new ArrayList<>();
        if (account.isEmpty()) return result;
        String prefix = authorizationKey(account, "");
        for (Map.Entry<String, ?> entry : authorizationRequests(context).getAll().entrySet()) {
            if (entry.getKey().startsWith(prefix) && entry.getValue() instanceof String value) {
                int separator = value.indexOf('\n');
                if (separator >= 0) {
                    result.add(new PendingAuthorization(entry.getKey().substring(prefix.length()),
                            value.substring(separator + 1), value.substring(0, separator)));
                }
            }
        }
        result.sort(java.util.Comparator.comparing(PendingAuthorization::uin));
        return result;
    }

    private static String selectedAuthorizationAccount(Context context) {
        return org.jimm.android.AccountStore.profile(context);
    }

    public static String pendingAuthorizationReason(Context context, String uin) {
        String account = selectedAuthorizationAccount(context);
        String request = authorizationRequests(context).getString(authorizationKey(account, uin), null);
        return request == null ? null : request.substring(request.indexOf('\n') + 1);
    }

    boolean hasPendingRequest(String account, String uin) {
        return authorizationRequests(appContext).contains(authorizationKey(selectedAuthorizationAccount(appContext), uin));
    }

    void respond(String selfUin, String uin, String token, boolean granted, String reason) throws IOException {
        SharedPreferences requests = authorizationRequests(appContext);
        String key = authorizationKey(selectedAuthorizationAccount(appContext), uin);
        String pending = requests.getString(key, null);
        if (pending == null || (token != null && !pending.startsWith(token + "\n"))) {
            throw new IOException("This authorization request is no longer pending");
        }
        sendAuthorization(SsiAuthorization.REPLY, uin, reason, granted);
        synchronized (AUTHORIZATION_REQUEST_LOCK) {
            String[] parts = pending.split("\n", 2);
            String requestReason = parts.length > 1 ? parts[1] : "";
            String decisionKey = authorizationDecisionPrefix(selectedAuthorizationAccount(appContext)) + java.util.UUID.randomUUID();
            String decision = new org.json.JSONArray()
                    .put(uin).put(granted).put(System.currentTimeMillis())
                    .put(requestReason).put(reason == null ? "" : reason).toString();
            SharedPreferences.Editor edit = requests.edit().putString(decisionKey, decision);
            if (granted) edit.putBoolean(grantPrefix(selectedAuthorizationAccount(appContext)) + uin, true);
            if (pending.equals(requests.getString(key, null))) edit.remove(key);
            edit.apply();
        }
        AppLogger.log("AUTH", granted ? "Incoming authorization request accepted" : "Incoming authorization request declined");
        if (IcqGateway.quietAuthorizationRequests(appContext)) return;
        AppState state = AppState.get(appContext);
        int status = granted ? R.string.auth_request_accepted : R.string.auth_request_declined;
        state.addMessage(ChatMessage.systemNotice(uin, org.jimm.android.JimmApp.localizedContext(appContext).getString(status),
                System.currentTimeMillis(), false, true));
        state.save(appContext);
    }

    private void sendAuthorization(int command, String uin, String reason, boolean accepted) throws IOException {
        transport.send(command, SsiAuthorization.encode(command, uin, reason, accepted));
        AppLogger.log("AUTH", "Sent SSI authorization command " + hexWord(command) + " to " + uin);
    }

    private static final Object AUTHORIZATION_REQUEST_LOCK = new Object();

    public static SharedPreferences authorizationRequests(Context context) {
        return context.getSharedPreferences("ssi_authorization_requests", Context.MODE_PRIVATE);
    }


    private static String authorizationDecisionPrefix(String account) { return "decision:" + account + ":"; }

    static void clearLocalRequests(Context context, String account) {
        synchronized (AUTHORIZATION_REQUEST_LOCK) {
            SharedPreferences prefs = authorizationRequests(context);
            SharedPreferences.Editor edit = prefs.edit();
            for (String key : prefs.getAll().keySet()) {
                if (key.startsWith(authorizationKey(account, "")) || key.startsWith(authorizationDecisionPrefix(account))
                        || key.startsWith(grantPrefix(account)) || key.startsWith(receivedGrantPrefix(account))
                        || key.startsWith(outgoingPrefix(account))) {
                    edit.remove(key);
                }
            }
            if (!edit.commit()) throw new IllegalStateException("Could not clear authorization history");
        }
    }

    static int localRequestCount(Context context, String account) {
        String requests = authorizationKey(account, "");
        String decisions = authorizationDecisionPrefix(account);
        int count = 0;
        for (String key : authorizationRequests(context).getAll().keySet()) {
            if (key.startsWith(requests) || key.startsWith(decisions)) count++;
        }
        return count;
    }

    public static List<AuthorizationDecision> authorizationDecisions(Context context) {
        String account = selectedAuthorizationAccount(context);
        if (account.isEmpty()) return Collections.emptyList();
        String prefix = authorizationDecisionPrefix(account);
        List<AuthorizationDecision> decisions = new ArrayList<>();
        for (var entry : authorizationRequests(context).getAll().entrySet()) {
            if (!entry.getKey().startsWith(prefix) || !(entry.getValue() instanceof String value)) continue;
            try {
                var row = new org.json.JSONArray(value);
                decisions.add(new AuthorizationDecision(row.getString(0), row.getBoolean(1), row.getLong(2),
                        row.getString(3), row.getString(4)));
            } catch (org.json.JSONException ex) {
                AppLogger.logWarn("AUTH", "Could not read an authorization decision");
            }
        }
        decisions.sort(java.util.Comparator.comparingLong(AuthorizationDecision::timestamp).reversed());
        return decisions;
    }

    private static String authorizationKey(String account, String uin) {
        return account + ":" + uin;
    }

    void receive(String selfUin, int command, byte[] data) {
        SsiAuthorization.Event event = SsiAuthorization.decode(command, data);
        if (event == null) {
            AppLogger.logWarn("AUTH", "Malformed SSI authorization packet " + hexWord(command));
            return;
        }
        receive(selfUin, command, event);
    }

    void receive(String selfUin, int command, SsiAuthorization.Event event) {
        if (event.uin().equals(selfUin)) {
            return;
        }
        String uin = event.uin();
        if (AppState.get(appContext).isIgnored(uin)) return;
        AppLogger.log("AUTH", "Received authorization event " + hexWord(command) + " from " + uin);
        int message;
        if (command == SsiAuthorization.REQUESTED) {
            synchronized (AUTHORIZATION_REQUEST_LOCK) {
                authorizationRequests(appContext).edit()
                        .putString(authorizationKey(selectedAuthorizationAccount(appContext), uin), UUID.randomUUID() + "\n" + event.reason()).apply();
            }
            if (events.requested(selfUin, uin) || IcqGateway.quietAuthorizationRequests(appContext)) return;
            message = R.string.auth_incoming_request;
        } else {
            synchronized (AUTHORIZATION_REQUEST_LOCK) {
                var edit = authorizationRequests(appContext).edit().remove(outgoingPrefix(selectedAuthorizationAccount(appContext)) + uin);
                if (event.accepted()) edit.putBoolean(receivedGrantPrefix(selectedAuthorizationAccount(appContext)) + uin, true);
                edit.apply();
            }
            if (event.accepted()) {
                Contact contact = AppState.get(appContext).findContact(uin);
                if (contact != null) {
                    contact.setAuthorized(true);
                }
                events.granted(uin);
            }
            if (command == SsiAuthorization.GRANTED) {
                message = R.string.auth_future_received;
            } else {
                message = event.accepted() ? R.string.auth_granted : R.string.auth_denied;
            }
        }

        String text = org.jimm.android.JimmApp.localizedContext(appContext).getString(message);
        if (!event.reason().isEmpty()) {
            text += "\n" + event.reason();
        }
        AppState state = AppState.get(appContext);
        if (state.findContact(uin) == null) {
            state.addContact(new Contact(uin, uin, "Unknown", event.accepted()));
        }
        long timestamp = System.currentTimeMillis();
        state.addMessage(ChatMessage.systemNotice(uin, text, timestamp, true, false));
        state.save(appContext);
        events.received(selfUin, uin, text, timestamp);
    }

}
