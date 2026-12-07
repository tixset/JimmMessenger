package org.jimm.android.state;

import android.content.Context;
import android.os.Handler;
import org.jimm.android.R;
import android.os.Looper;

import java.util.concurrent.CopyOnWriteArrayList;

public final class ConnectionState {
    public enum Phase {
        OFFLINE(R.string.connect_state_offline), AUTHORIZING(R.string.connect_state_authorizing), OPENING_SESSION(R.string.connect_state_opening_session),
        CONNECTED(R.string.connect_online), RETRY_SCHEDULED(R.string.connect_state_retry_scheduled), WAITING_NETWORK(R.string.connect_wait_network);

        private final int label;
        public String text(Context context) { return label == 0 ? "" : context.getString(label); }
        Phase(int label) { this.label = label; }
    }

    public enum ContactSync {
        IDLE(0), LOADING(R.string.connect_state_loading), SUBSCRIBING(R.string.connect_state_subscribing),
        READY(R.string.connect_state_ready),
        ROSTER_TIMEOUT(R.string.connect_state_roster_timeout), ROSTER_FAILED(R.string.connect_state_roster_failed),
        PRESENCE_FAILED(R.string.connect_state_presence_failed),
        PRESENCE_TIMEOUT(R.string.connect_state_presence_timeout);

        private final int label;
        public String text(Context context) { return label == 0 ? "" : context.getString(label); }
        ContactSync(int label) { this.label = label; }
    }

    public enum TimeoutStage {
        AUTHORIZATION(R.string.connect_state_authorization), BOS(R.string.connect_state_bos);
        private final int label;
        public String text(Context context) { return label == 0 ? "" : context.getString(label); }
        TimeoutStage(int label) { this.label = label; }
    }

    private static volatile TimeoutStage lastTimeout;
    public static TimeoutStage lastTimeout() { return lastTimeout; }

    public static synchronized void reportTimeout(long token, TimeoutStage stage, Throwable error) {
        if (token != attempt) return;
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.net.SocketTimeoutException) {
                lastTimeout = stage;
                notifyListeners();
                return;
            }
        }
    }

    public record ServerDetails(String loginServer, String bosServer, String loginMode, String lastStep,
                                java.util.Map<Integer, Integer> services, boolean advertised) {}

    private static volatile ServerDetails serverDetails =
            new ServerDetails("", "", "", "", java.util.Collections.emptyMap(), false);

    public static ServerDetails serverDetails() { return serverDetails; }

    public static synchronized long begin(String loginServer, boolean secureLogin) {
        long token = begin();
        serverDetails = new ServerDetails(loginServer, "", secureLogin ? "MD5" : "Legacy",
                "Opening the authorization connection", java.util.Collections.emptyMap(), false);
        return token;
    }

    public static synchronized void signInStep(long token, String step) {
        if (token != attempt || phase != Phase.AUTHORIZING || step == null || step.isEmpty()) return;
        var current = serverDetails;
        serverDetails = new ServerDetails(current.loginServer(), current.bosServer(), current.loginMode(),
                step, current.services(), current.advertised());
    }

    public static synchronized void openingBos(long token, String server) {
        if (token != attempt) return;
        var current = serverDetails;
        serverDetails = new ServerDetails(current.loginServer(), server, current.loginMode(),
                "Opening the BOS session", current.services(), current.advertised());
    }

    public static synchronized void serverServices(long token, byte[] payload, boolean includesVersions) {
        if (token != attempt || payload == null || payload.length == 0 || payload.length > 1024) return;
        int stride = includesVersions ? 4 : 2;
        if (payload.length % stride != 0) return;
        var current = serverDetails;
        java.util.Map<Integer, Integer> services = new java.util.TreeMap<>(current.services());
        java.nio.ByteBuffer bytes = java.nio.ByteBuffer.wrap(payload);
        while (bytes.remaining() >= stride) {
            int family = Short.toUnsignedInt(bytes.getShort());
            int version = includesVersions ? Short.toUnsignedInt(bytes.getShort()) : services.getOrDefault(family, 0);
            if (family != 0) services.put(family, version);
        }
        serverDetails = new ServerDetails(current.loginServer(), current.bosServer(), current.loginMode(),
                current.lastStep(), java.util.Collections.unmodifiableMap(services), true);
    }

    private static volatile ContactSync contactSync = ContactSync.IDLE;

    public static ContactSync contactSync() { return contactSync; }

    public static synchronized void contactSync(long token, ContactSync next) {
        if (token != attempt || contactSync == next) return;
        contactSync = next;
        notifyListeners();
    }

    public static synchronized boolean expireContactSync(long token, ContactSync expected, ContactSync result) {
        if (token != attempt || contactSync != expected) return false;
        contactSync(token, result);
        return true;
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile Phase phase = Phase.OFFLINE;
    private static long attempt;

    private ConnectionState() {}

    public static Phase phase() { return phase; }

    public static synchronized long begin() {
        contactSync = ContactSync.IDLE;
        serverDetails = new ServerDetails("", "", "", "Starting authorization", java.util.Collections.emptyMap(), false);
        set(Phase.AUTHORIZING);
        return ++attempt;
    }

    public static synchronized long generation() { return attempt; }

    public static synchronized boolean isCurrent(long token) { return token == attempt; }

    public static synchronized boolean transition(long token, Phase next) {
        if (token != attempt) return false;
        if (next == Phase.CONNECTED) {
            lastTimeout = null;
            var current = serverDetails;
            serverDetails = new ServerDetails(current.loginServer(), current.bosServer(), current.loginMode(),
                    "BOS session opened", current.services(), current.advertised());
        }
        set(next);
        return true;
    }

    public static synchronized boolean invalidate(long token) {
        if (token != attempt) return false;
        ++attempt;
        contactSync = ContactSync.IDLE;
        set(Phase.OFFLINE);
        return true;
    }

    public static synchronized long invalidateCurrent() {
        invalidate(attempt);
        return attempt;
    }

    private static void set(Phase next) {
        if (phase == next) return;
        phase = next;
        notifyListeners();
    }

    private static void notifyListeners() {
        MAIN.post(() -> LISTENERS.forEach(Runnable::run));
    }

    public static void observe(Runnable listener) { LISTENERS.addIfAbsent(listener); }
    public static void remove(Runnable listener) { LISTENERS.remove(listener); }
}
