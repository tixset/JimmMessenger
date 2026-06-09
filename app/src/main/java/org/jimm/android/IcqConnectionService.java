package org.jimm.android;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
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
    public static final String ACTION_STOP   = "org.jimm.android.ICQ_DISCONNECT";

    private static final String CHANNEL_ID   = "icq_connection";
    private static final int    NOTIF_ID     = 1;

    private static final int RECONNECT_DELAY_INITIAL_MS = 5_000;
    private static final int RECONNECT_DELAY_MAX_MS     = 60_000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wakeLock;
    private int reconnectDelayMs = RECONNECT_DELAY_INITIAL_MS;
    private volatile boolean reconnecting = false;
    private volatile boolean stopping     = false;
    private final IcqGateway.NetworkDisconnectDelegate serviceDisconnectDelegate = () -> {
        if (stopping) return;
        AppLogger.log("SVC", "Network disconnect detected by service");
        updateNotification("Disconnected. Reconnecting…");
        handler.post(this::scheduleReconnect);
    };

    // -------------------------------------------------------------------------
    // Service lifecycle
    // -------------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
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
            AppLogger.log("SVC", "Stop action received");
            stopSelf();
            return START_NOT_STICKY;
        }

        // ACTION_START or system restart
        stopping = false;
        reconnectDelayMs = RECONNECT_DELAY_INITIAL_MS;
        startForeground(NOTIF_ID, buildNotification("Connected"));

        if (wakeLock != null && !wakeLock.isHeld()) {
            wakeLock.acquire();
        }

        installDisconnectDelegate();
        AppLogger.log("SVC", "Connection service started");
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopping = true;
        handler.removeCallbacksAndMessages(null);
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

    private void scheduleReconnect() {
        if (stopping || reconnecting) return;

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        if (!prefs.getBoolean("net_auto_reconnect", true)) {
            AppLogger.log("SVC", "Auto reconnect disabled — stopping service");
            updateNotification("Disconnected");
            stopSelf();
            return;
        }

        AppLogger.log("SVC", "Scheduling reconnect in " + reconnectDelayMs + " ms");
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(this::doReconnect, reconnectDelayMs);
        reconnectDelayMs = Math.min(reconnectDelayMs * 2, RECONNECT_DELAY_MAX_MS);
    }

    private void doReconnect() {
        if (stopping) return;

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        String uin      = prefs.getString("acc_uin", "").trim();
        String password = prefs.getString("acc_password", "");
        String server   = prefs.getString("net_server", "login.icq.com").trim();
        if (server.isEmpty()) server = "login.icq.com";
        int port = 5190;
        try { port = Integer.parseInt(prefs.getString("net_port", "5190")); }
        catch (NumberFormatException ignored) {}
        int timeoutMs    = 30_000;
        try { timeoutMs = Integer.parseInt(prefs.getString("net_ping_timeout", "30")) * 1000; }
        catch (NumberFormatException ignored) {}
        boolean secure   = prefs.getBoolean("net_secure_login", false);

        if (uin.isEmpty() || password.isEmpty()) {
            AppLogger.log("SVC", "Cannot reconnect: no credentials");
            updateNotification("Disconnected (no credentials)");
            stopSelf();
            return;
        }

        reconnecting = true;
        AppLogger.log("SVC", "Reconnect attempt: uin=" + uin + " server=" + server + ":" + port);
        updateNotification("Reconnecting…");

        final String finalServer  = server;
        final int    finalPort    = port;
        final int    finalTimeout = timeoutMs;

        LegacyIcqSession session = new LegacyIcqSession();
        AuthorizationAction auth = new AuthorizationAction(
                session, server, port, uin, password, timeoutMs, secure);

        auth.setListener(new ActionListener() {
            @Override
            public void actionCompleted(Action action, int code, Object result) {
                if (stopping) { reconnecting = false; return; }
                if (code == Action.ON_PROGRESS) return;

                if (code == Action.ON_COMPLETE) {
                    LegacyIcqSession.AuthCookie cookie = (LegacyIcqSession.AuthCookie) result;
                    new Thread(() -> {
                        try {
                            IcqGateway.get(IcqConnectionService.this)
                                    .startMainSession(cookie, uin, finalTimeout);
                            reconnecting = false;
                            reconnectDelayMs = RECONNECT_DELAY_INITIAL_MS;
                            AppLogger.log("SVC", "Reconnected successfully");
                            handler.post(() -> {
                                updateNotification("Connected");
                                installDisconnectDelegate();
                                // Notify any open ContactListActivity so it can refresh UI
                                IcqGateway.ContactStatusDelegate d =
                                        IcqGateway.peekContactStatusDelegate();
                                if (d != null) d.onStatusChanged("");
                            });
                        } catch (Exception ex) {
                            reconnecting = false;
                            AppLogger.logError("SVC", "Reconnect session failed", ex);
                            handler.post(() -> scheduleReconnect());
                        }
                    }, "svc-reconnect").start();
                } else {
                    // ON_ERROR or ON_CANCEL
                    reconnecting = false;
                    AppLogger.log("SVC", "Reconnect auth failed, retrying…");
                    handler.post(() -> scheduleReconnect());
                }
            }
        });

        new Thread(auth::execute, "svc-auth").start();
    }

    // -------------------------------------------------------------------------
    // Notification helpers
    // -------------------------------------------------------------------------

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "ICQ connection",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Keeps the ICQ connection alive in the background");
            ch.setShowBadge(false);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String statusText) {
        Intent tapIntent = new Intent(this, ContactListActivity.class);
        tapIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getActivity(this, 0, tapIntent, piFlags);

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
            || (statusText != null && statusText.toLowerCase().contains("reconnecting"));

        builder.setSmallIcon(isConnecting ? R.drawable.ic_status_connecting : R.drawable.ic_status_online)
                .setContentTitle("Jimm ICQ")
                .setContentText(statusText)
                .setOngoing(true)
                .setContentIntent(pi)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Disconnect", piStop);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            builder.setCategory(Notification.CATEGORY_SERVICE);
        }

        return builder.build();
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
        if (!prefs.getBoolean("net_keep_conn", true)) {
            AppLogger.log("SVC", "Keep-connection disabled — service not started");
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
        Intent intent = new Intent(ctx, IcqConnectionService.class);
        intent.setAction(ACTION_STOP);
        ctx.startService(intent);
        AppLogger.log("SVC", "Connection service stop requested");
    }
}
