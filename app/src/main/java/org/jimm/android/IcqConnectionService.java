package org.jimm.android;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.jimm.android.state.ConnectionState;
import org.jimm.legacy.transport.FlapSocketTransport;
import org.jimm.legacy.transport.ProxyTunnel;
import org.jimm.legacy.transport.LegacyIcqSession;
import org.jimm.legacy.action.Action;
import org.jimm.legacy.action.ActionListener;
import org.jimm.legacy.action.AuthorizationAction;


/**
 * Foreground service that maintains the ICQ connection while the app is in the background.
 *
 * Lifecycle:
 *  - Started from LoadingActivity after a successful main-session startup (when net_keep_conn = true).
 *  - Stopped explicitly when the user disconnects (ContactListActivity / MainActivity).
 *
 * Responsibilities:
 *  - Holds a WakeLock so Android does not kill the network thread.
 *  - Monitors the IcqGateway connection state via NetworkDisconnectDelegate.
 *  - On disconnect, performs exponential-backoff re-authorisation + re-connect.
 *  - Shows a persistent notification so Android keeps the process alive.
 */
public class IcqConnectionService extends Service {

    public static final String ACTION_START  = "org.jimm.android.ICQ_CONNECT";
    public static final String ACTION_RECONNECT = "org.jimm.android.ICQ_RECONNECT";
    public record RetryState(String reason, long deadline, boolean waitingForNetwork, boolean attempting) {}
    private static volatile RetryState retryState = new RetryState("", 0, false, false);
    public static RetryState retryState() { return retryState; }

    public static void reconnectNow(Context context) {
        androidx.core.content.ContextCompat.startForegroundService(context,
                new Intent(context, IcqConnectionService.class).setAction(ACTION_RECONNECT));
    }

    public static final String ACTION_STOP   = "org.jimm.android.ICQ_DISCONNECT";

    private static final String CHANNEL_ID   = "icq_connection";
    private static final int    NOTIF_ID     = 1;

    private static final int RECONNECT_DELAY_INITIAL_MS = 5_000;
    private static final int RECONNECT_DELAY_MAX_MS     = 60_000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wakeLock;
    private ConnectivityManager connectivity;
    private Network defaultNetwork;
    private boolean networkCallbackRegistered;
    private boolean manualPending;
    private boolean retryOnNewNetwork;
    private final Runnable retryNotification = this::refreshRetryNotification;
    private String disconnectReason = "";
    private final Runnable reconnect = () -> doReconnect(false);
    private final Runnable manualReconnect = () -> doReconnect(true);

    private void publishRetry(long deadline, boolean waiting, boolean attempting) {
        retryState = new RetryState(disconnectReason, deadline, waiting, attempting);
        if (!attempting && !AppState.get(this).isConnected()) {
            ConnectionState.transition(ConnectionState.generation(), waiting ? ConnectionState.Phase.WAITING_NETWORK
                    : deadline > 0 ? ConnectionState.Phase.RETRY_SCHEDULED : ConnectionState.Phase.OFFLINE);
        }
    }
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) {
            handler.post(() -> {
                if (stopping) return;
                Network old = defaultNetwork;
                if (network.equals(old)) return;
                defaultNetwork = network;
                if (ConnectionIssue.noNetwork().equals(ConnectionIssue.last())) ConnectionIssue.report(null);
                reconnectDelayMs = RECONNECT_DELAY_INITIAL_MS;
                retryOnNewNetwork = true;
                if (old != null || AppState.get(IcqConnectionService.this).isConnected()) {
                    closeLostNetworkSession();
                }
                scheduleReconnect();
            });
        }

        @Override public void onLost(Network network) {
            handler.post(() -> {
                if (stopping || !network.equals(defaultNetwork)) return;
                defaultNetwork = null;
                closeLostNetworkSession();
                scheduleReconnect();
            });
        }
    };
    private int reconnectDelayMs = RECONNECT_DELAY_INITIAL_MS;
    private volatile boolean reconnecting = false;
    private volatile boolean stopping     = false;
    private volatile long activeAttempt;
    private volatile AuthorizationAction activeAuthorization;
    private boolean manualAttempt;
    private final IcqGateway.NetworkDisconnectDelegate serviceDisconnectDelegate = reason -> handler.post(() -> {
        if (stopping || ConnectionState.phase() != ConnectionState.Phase.OFFLINE) return;
        if (activeAttempt != 0 && !ConnectionState.isCurrent(activeAttempt)) reconnecting = false;
        disconnectReason = reason;
        scheduleReconnect();
    });

    // -------------------------------------------------------------------------
    // Service lifecycle
    // -------------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        ConnectionState.observe(connectionChanged);
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jimm:icq_connection");
            wakeLock.setReferenceCounted(false);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;

        if (ACTION_STOP.equals(action)) {
            stop(this);
            return START_NOT_STICKY;
        }

        // ACTION_START or system restart
        stopping = false;
        reconnectDelayMs = RECONNECT_DELAY_INITIAL_MS;
        boolean connected = AppState.get(this).isConnected();
        startForeground(NOTIF_ID, buildNotification(connected ? "Connected" : "Disconnected"));

        if (PreferenceManager.getDefaultSharedPreferences(this).getBoolean("net_keep_conn", true)
                && wakeLock != null && !wakeLock.isHeld()) {
            wakeLock.acquire();
        }

        installDisconnectDelegate();
        if (!networkCallbackRegistered) {
            connectivity = getSystemService(ConnectivityManager.class);
            if (connectivity != null) {
                defaultNetwork = connectivity.getActiveNetwork();
                connectivity.registerDefaultNetworkCallback(networkCallback);
                networkCallbackRegistered = true;
            }
        }
        if (connected) {
            disconnectReason = "";
            publishRetry(0, false, false);
        } else if (ACTION_RECONNECT.equals(action)) {
            doReconnect(true);
        } else {
            scheduleReconnect();
        }
        AppLogger.log("SVC", "Connection service started");
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopping = true;
        if (reconnecting) ConnectionState.invalidate(activeAttempt);
        AuthorizationAction authorization = activeAuthorization;
        if (authorization != null) new Thread(authorization::cancel, "cancel-reconnect").start();
        ConnectionState.remove(connectionChanged);
        handler.removeCallbacksAndMessages(null);
        if (networkCallbackRegistered) {
            connectivity.unregisterNetworkCallback(networkCallback);
            networkCallbackRegistered = false;
        }
        IcqGateway.unregisterNetworkDisconnectDelegate(serviceDisconnectDelegate);
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        AppLogger.log("SVC", "Connection service destroyed");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null; // not a bound service
    }

    // -------------------------------------------------------------------------
    // Disconnect / reconnect logic
    // -------------------------------------------------------------------------

    private void installDisconnectDelegate() {
        IcqGateway.registerNetworkDisconnectDelegate(serviceDisconnectDelegate);
    }

    private void closeLostNetworkSession() {
        long generation = ConnectionState.generation();
        if (reconnecting && activeAttempt == generation
                && ConnectionState.phase() != ConnectionState.Phase.CONNECTED) {
            ConnectionState.invalidate(generation);
            IcqGateway.get(this).cancelOpeningSession(generation);
            reconnecting = false;
            manualPending = manualAttempt;
            AuthorizationAction authorization = activeAuthorization;
            if (authorization != null) new Thread(authorization::cancel, "cancel-reconnect").start();
            disconnectReason = "Network changed or was lost";
            return;
        }
        new Thread(() -> {
            if (!stopping) IcqGateway.get(this).onDefaultNetworkChanged(generation);
        }, "icq-network-change").start();
    }

    private void scheduleReconnect() {
        if (stopping || reconnecting || AppState.get(this).isConnected()
                || ConnectionState.phase() == ConnectionState.Phase.AUTHORIZING
                || ConnectionState.phase() == ConnectionState.Phase.OPENING_SESSION) return;

        handler.removeCallbacks(reconnect);
        handler.removeCallbacks(manualReconnect);
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        if (!manualPending && !prefs.getBoolean("net_auto_reconnect", true)) {
            AppLogger.log("SVC", "Auto reconnect disabled — stopping service");
            publishRetry(0, false, false);
            updateNotification("Disconnected");
            stopSelf();
            return;
        }

        if (connectivity != null && defaultNetwork == null) {
            publishRetry(0, true, false);
            updateNotification("Waiting for network");
            return;
        }
        if (retryOnNewNetwork) {
            doReconnect(manualPending);
            return;
        }
        publishRetry(android.os.SystemClock.elapsedRealtime() + reconnectDelayMs, false, false);
        refreshRetryNotification();
        AppLogger.log("SVC", "Scheduling reconnect in " + reconnectDelayMs + " ms");
        handler.postDelayed(manualPending ? manualReconnect : reconnect, reconnectDelayMs);
        reconnectDelayMs = Math.min(reconnectDelayMs * 2, RECONNECT_DELAY_MAX_MS);
    }

    private void doReconnect(boolean manual) {
        if (stopping || reconnecting || AppState.get(this).isConnected()
                || ConnectionState.phase() == ConnectionState.Phase.AUTHORIZING
                || ConnectionState.phase() == ConnectionState.Phase.OPENING_SESSION) return;
        handler.removeCallbacks(reconnect);
        handler.removeCallbacks(manualReconnect);
        if (!manual && !manualPending && !PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean("net_auto_reconnect", true)) {
            scheduleReconnect();
            return;
        }
        if (connectivity != null && defaultNetwork == null) {
            manualPending |= manual;
            publishRetry(0, true, false);
            updateNotification("Waiting for network");
            return;
        }
        retryOnNewNetwork = false;
        manualAttempt = manual || manualPending;
        manualPending = false;

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        String uin      = prefs.getString("acc_uin", "").trim();
        String password;
        try {
            password = CredentialStore.password(prefs);
        } catch (IllegalArgumentException ex) {
            disconnectReason = ex.getMessage();
            ConnectionIssue.report(ConnectionIssue.classify(this, ex));
            publishRetry(0, false, false);
            stopSelf();
            return;
        }
        if (uin.isEmpty() || password.isEmpty()) {
            AppLogger.log("SVC", "Cannot reconnect: no credentials");
            disconnectReason = "No account credentials";
            ConnectionIssue.report(new ConnectionIssue(R.string.connect_no_credentials, ConnectionIssue.Destination.ACCOUNT, -1));
            publishRetry(0, false, false);
            updateNotification("Disconnected (no credentials)");
            stopSelf();
            return;
        }

        ConnectionSettings settings;
        ProxyTunnel proxy;
        try {
            settings = ConnectionSettings.read(prefs);
            proxy = ConnectionSettings.proxy(prefs);
        } catch (IllegalArgumentException ex) {
            AppLogger.log("SVC", "Cannot reconnect: " + ex.getMessage());
            disconnectReason = ex.getMessage();
            ConnectionIssue.report(ConnectionIssue.classify(this, ex));
            publishRetry(0, false, false);
            updateNotification(UiErrors.describe(JimmApp.localizedContext(this), ex));
            stopSelf();
            return;
        }

        reconnecting = true;
        long attempt = ConnectionState.begin(settings.server() + ":" + settings.port(), settings.secureLogin());
        activeAttempt = attempt;
        publishRetry(0, false, true);
        AppLogger.log("SVC", "Reconnect attempt: uin=" + uin + " server=" + settings.server() + ":" + settings.port());
        updateNotification("Reconnecting…");

        LegacyIcqSession session = new LegacyIcqSession(new FlapSocketTransport(proxy));
        AuthorizationAction auth = new AuthorizationAction(session, settings.server(), settings.port(),
                uin, password, settings.authorizationTimeoutMs(), settings.secureLogin());

        activeAuthorization = auth;
        auth.setListener(new ActionListener() {
            @Override
            public void actionCompleted(Action action, int code, Object result) {
                if (stopping || !ConnectionState.isCurrent(attempt)) return;
                if (code == Action.ON_PROGRESS) {
                    if (result instanceof String step) ConnectionState.signInStep(attempt, step);
                    return;
                }
                if (activeAuthorization == auth) activeAuthorization = null;

                if (code == Action.ON_COMPLETE) {
                    LegacyIcqSession.AuthCookie cookie = (LegacyIcqSession.AuthCookie) result;
                    new Thread(() -> {
                        try {
                            IcqGateway gateway = IcqGateway.get(IcqConnectionService.this);
                            if (stopping) {
                                reconnecting = false;
                                return;
                            }
                            if (!gateway.isConnected()) {
                                gateway.startMainSession(cookie, uin, settings.bosTimeoutMs(), proxy, attempt);
                            }
                            if (activeAttempt != attempt || !ConnectionState.isCurrent(attempt)) return;
                            AppLogger.log("SVC", "Reconnected successfully");
                            handler.post(() -> {
                                if (stopping || !ConnectionState.isCurrent(attempt)
                                        || !AppState.get(IcqConnectionService.this).isConnected()) return;
                                reconnecting = false;
                                reconnectDelayMs = RECONNECT_DELAY_INITIAL_MS;
                                disconnectReason = "";
                                ConnectionIssue.report(null);
                                publishRetry(0, false, false);
                                updateNotification("Connected");
                                installDisconnectDelegate();
                                // Notify any open ContactListActivity so it can refresh UI
                                IcqGateway.ContactStatusDelegate d =
                                        IcqGateway.peekContactStatusDelegate();
                                if (d != null) d.onStatusChanged("");
                            });
                        } catch (Exception ex) {
                            if (activeAttempt != attempt) return;
                            AppLogger.logError("SVC", "Reconnect session failed", ex);
                            handler.post(() -> {
                                if (ConnectionState.isCurrent(attempt)) retryFailed(ex);
                            });
                        }
                    }, "svc-reconnect").start();
                } else {
                    // ON_ERROR or ON_CANCEL
                    if (result instanceof Throwable error) {
                        ConnectionState.reportTimeout(attempt, ConnectionState.TimeoutStage.AUTHORIZATION, error);
                    }
                    AppLogger.log("SVC", "Reconnect auth failed, retrying…");
                    handler.post(() -> {
                        if (ConnectionState.isCurrent(attempt)) retryFailed(result instanceof Throwable error ? error : null);
                    });
                }
            }
        });

        new Thread(auth::execute, "svc-auth").start();
    }

    private void retryFailed(Throwable error) {
        String reason = error == null ? null : error.getMessage();
        if (stopping) return;
        reconnecting = false;
        disconnectReason = reason == null || reason.trim().isEmpty() ? "Reconnect failed" : reason;
        ConnectionIssue.report(ConnectionIssue.classify(this, error));
        ConnectionState.transition(activeAttempt, ConnectionState.Phase.OFFLINE);
        scheduleReconnect();
    }

    // -------------------------------------------------------------------------
    // Notification helpers
    // -------------------------------------------------------------------------

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    JimmApp.localizedContext(this).getString(R.string.connect_notification_channel),
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription(JimmApp.localizedContext(this).getString(R.string.connect_notification_description));
            ch.setShowBadge(false);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private String notificationStatus(String text) {
        Context context = JimmApp.localizedContext(this);
        return switch (text) {
            case "Connected" -> context.getString(R.string.connect_online);
            case "Disconnected" -> context.getString(R.string.connect_state_offline);
            case "Waiting for network" -> context.getString(R.string.connect_wait_network);
            case "Disconnected (no credentials)" -> context.getString(R.string.connect_no_credentials);
            case "Reconnecting…" -> context.getString(R.string.connect_reconnecting);
            default -> text;
        };
    }

    private Notification buildNotification(String statusText) {
        boolean connected = ConnectionState.phase() == ConnectionState.Phase.CONNECTED;
        ConnectionIssue issue = connected ? null : ConnectionIssue.current();
        Intent tapIntent = new Intent(this, connected ? ContactListActivity.class : ConnectionStatusActivity.class);
        tapIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getActivity(this, connected ? 0 : 2, tapIntent, piFlags);

        Intent stopIntent = new Intent(this, IcqConnectionService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent piStop = PendingIntent.getService(this, 1, stopIntent, piFlags);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            //noinspection deprecation
            builder = new Notification.Builder(this);
        }

        final boolean isConnecting = reconnecting
            || retryState.deadline() > 0;

        String status = notificationStatus(statusText);
        String description = issue == null ? status : issue.text(JimmApp.localizedContext(this));
        if (issue != null && !description.equals(status)) {
            builder.setStyle(new Notification.BigTextStyle().bigText(description + "\n" + status));
        }
        builder.setSmallIcon(isConnecting ? R.drawable.ic_status_connecting : R.drawable.ic_status_online)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(description)
                .setOngoing(true)
                .setContentIntent(pi)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, JimmApp.localizedContext(this).getString(R.string.ui_disconnect), piStop);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            builder.setCategory(Notification.CATEGORY_SERVICE);
        }

        return builder.build();
    }

    private final Runnable connectionChanged = this::refreshRetryNotification;

    private void refreshRetryNotification() {
        handler.removeCallbacks(retryNotification);
        var phase = ConnectionState.phase();
        Context localized = JimmApp.localizedContext(this);
        long deadline = retryState.deadline();
        if (phase == ConnectionState.Phase.RETRY_SCHEDULED && deadline > 0) {
            long remaining = deadline - android.os.SystemClock.elapsedRealtime();
            updateNotification(localized.getString(R.string.connect_next_attempt, Math.max(0, (remaining + 999) / 1000)));
            if (remaining > 0) handler.postDelayed(retryNotification, 1000);
        } else {
            updateNotification(phase.text(localized));
        }
    }

    private void updateNotification(String statusText) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID, buildNotification(statusText));
        }
    }

    // -------------------------------------------------------------------------
    // Static helpers for starting/stopping the service
    // -------------------------------------------------------------------------

    /** Start the connection service if net_keep_conn preference is enabled. */
    public static void startIfEnabled(Context ctx) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(ctx);
        if (!prefs.getBoolean("net_keep_conn", true) && !prefs.getBoolean("net_auto_reconnect", true)) {
            AppLogger.log("SVC", "Keep connection and auto reconnect disabled");
            return;
        }
        Intent intent = new Intent(ctx, IcqConnectionService.class);
        intent.setAction(ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(intent);
        } else {
            ctx.startService(intent);
        }
        AppLogger.log("SVC", "Connection service start requested");
    }

    /** Unconditionally stop the connection service. */
    public static void stop(Context ctx) {
        long attempt = ConnectionState.generation();
        long stopped = ConnectionState.invalidateCurrent();
        retryState = new RetryState("", 0, false, false);
        ConnectionIssue.report(null);
        Context app = ctx.getApplicationContext();
        IcqGateway.get(app).cancelOpeningSession(attempt);
        app.stopService(new Intent(app, IcqConnectionService.class));
        new Thread(() -> IcqGateway.get(app).stopMainSession(stopped), "stop-icq").start();
        AppLogger.log("SVC", "Connection service stop requested");
    }
}
