package org.jimm.android;

import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.ConnectionState;
import org.jimm.legacy.action.Action;
import org.jimm.legacy.action.ActionListener;
import org.jimm.legacy.action.AuthorizationAction;
import org.jimm.legacy.transport.FlapSocketTransport;
import org.jimm.legacy.transport.ProxyTunnel;
import org.jimm.legacy.transport.LegacyIcqSession;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class LoadingActivity extends AppCompatActivity implements ActionListener {
    public static final String EXTRA_UIN = "uin";
    public static final String EXTRA_SERVER = "server";
    public static final String EXTRA_PORT = "port";
    private static final String EXTRA_PROFILE = "profile";
    private static final String EXTRA_AUTHORIZATION_TIMEOUT_MS = "authorization_timeout_ms";
    private static final String EXTRA_BOS_TIMEOUT_MS = "bos_timeout_ms";
    public static final String EXTRA_SECURE_LOGIN = "secure_login";
    static final String EXTRA_RETURN_TO_STARTUP_SCREEN = "return_to_startup_screen";
    public static final String EXTRA_MIN_SHOW_MS = "min_show_ms";

    private TextView statusText;
    private ProgressBar progressBar;
    private TextView actionButton;
    private AuthorizationAction action;
    private ProxyTunnel proxy;
    private volatile boolean finished;
    private long startedAtMs;
    private int minShowMs;

    static Intent createIntent(Context context, String uin, ConnectionSettings settings) {
        return new Intent(context, LoadingActivity.class)
                .putExtra(EXTRA_UIN, uin)
                .putExtra(EXTRA_PROFILE, AccountStore.profile(context))
                .putExtra(EXTRA_SERVER, settings.server())
                .putExtra(EXTRA_PORT, settings.port())
                .putExtra(EXTRA_AUTHORIZATION_TIMEOUT_MS, settings.authorizationTimeoutMs())
                .putExtra(EXTRA_BOS_TIMEOUT_MS, settings.bosTimeoutMs())
                .putExtra(EXTRA_SECURE_LOGIN, settings.secureLogin());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_loading);
        AppLogger.log("LOAD", "Loading screen opened");

        TextView dateText = findViewById(R.id.loadingDate);
        statusText = findViewById(R.id.loadingStatus);
        progressBar = findViewById(R.id.loadingProgress);
        actionButton = findViewById(R.id.loadingActionButton);
        startedAtMs = System.currentTimeMillis();
        minShowMs = getIntent().getIntExtra(EXTRA_MIN_SHOW_MS, 0);

        boolean showDate = PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean("ui_date_splash", false);
        if (showDate) {
            String now = new SimpleDateFormat("dd.MM.yyyy HH:mm\nEEEE", Locale.US)
                    .format(new Date());
            dateText.setText(now);
            dateText.setVisibility(View.VISIBLE);
        } else {
            dateText.setVisibility(View.GONE);
        }

        actionButton.setOnClickListener(v -> {
            if (!finished && action != null) {
                action.cancel();
                finished = true;
            }
            finish();
        });

        startAuthorization();
    }

    private long connectionAttempt;
    private boolean oscarTls;
    private volatile boolean sessionOpened;
    private ConnectivityManager connectivity;
    private Network loginNetwork;
    private final ConnectivityManager.NetworkCallback loginNetworkCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) {
            runOnUiThread(() -> {
                if (loginNetwork != null && !loginNetwork.equals(network)) onLoginNetworkLost();
                loginNetwork = network;
            });
        }

        @Override public void onLost(Network network) {
            runOnUiThread(() -> {
                if (network.equals(loginNetwork)) onLoginNetworkLost();
            });
        }
    };

    private void onLoginNetworkLost() {
        if (isDestroyed() || isFinishing() || sessionOpened
                || ConnectionState.phase() == ConnectionState.Phase.CONNECTED
                || !ConnectionState.invalidate(connectionAttempt)) return;
        IcqGateway.get(this).cancelOpeningSession(connectionAttempt);
        if (action != null) action.cancel();
        showIssue(ConnectionIssue.classify(this, null), getString(R.string.connect_network_lost));
    }

    @Override protected void onDestroy() {
        if (connectivity != null) connectivity.unregisterNetworkCallback(loginNetworkCallback);
        if (!sessionOpened && connectionAttempt != 0 && ConnectionState.phase() != ConnectionState.Phase.CONNECTED
                && ConnectionState.invalidate(connectionAttempt)) {
            IcqGateway.get(this).cancelOpeningSession(connectionAttempt);
            if (action != null) action.cancel();
        }
        super.onDestroy();
    }

    private void startAuthorization() {
        String uin = getIntent().getStringExtra(EXTRA_UIN);

        String server = getIntent().getStringExtra(EXTRA_SERVER);
        int port = getIntent().getIntExtra(EXTRA_PORT, 5190);
        int timeoutMs = getIntent().getIntExtra(EXTRA_AUTHORIZATION_TIMEOUT_MS, 10_000);
        boolean secureLogin = getIntent().getBooleanExtra(EXTRA_SECURE_LOGIN, true);

        if (uin == null || server == null) {
            AppLogger.log("LOAD", "Missing connection parameters");
            showError(getString(R.string.connect_missing_parameters));
            return;
        }

        AppLogger.log("LOAD", "Start authorization: uin=" + uin + ", server=" + server + ", port=" + port + ", timeoutMs=" + timeoutMs + ", secureLogin=" + secureLogin);
        setStatus(getString(R.string.connect_opening_socket));
        String password;
        boolean preferTls;
        try {
            var prefs = PreferenceManager.getDefaultSharedPreferences(this);
            if (!uin.equals(prefs.getString("acc_uin", "").trim())
                    || !AccountStore.profile(prefs).equals(getIntent().getStringExtra(EXTRA_PROFILE))) {
                throw new IllegalArgumentException("Active account changed during login");
            }
            password = CredentialStore.password(prefs);
            if (password.isEmpty()) throw new IllegalArgumentException("Enter the account password");
            proxy = ConnectionSettings.proxy(prefs);
            preferTls = OscarTls.preferred(prefs);
        } catch (IllegalArgumentException ex) {
            showIssue(ConnectionIssue.classify(this, ex), UiErrors.describe(this, ex));
            return;
        }
        ConnectionIssue.report(null);
        connectionAttempt = ConnectionState.begin(server + ":" + port, secureLogin);
        IcqConnectionService.showNotificationIfEnabled(this);
        connectivity = getSystemService(ConnectivityManager.class);
        if (connectivity != null) {
            loginNetwork = connectivity.getActiveNetwork();
            connectivity.registerDefaultNetworkCallback(loginNetworkCallback);
        }
        long attempt = connectionAttempt;
        new Thread(() -> {
            boolean useTls = OscarTls.useTls(preferTls,
                    new OscarTls.Route(new ConnectionSettings.Endpoint(server, port), proxy));
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !ConnectionState.isCurrent(attempt)) return;
                oscarTls = useTls;
                LegacyIcqSession session = new LegacyIcqSession(new FlapSocketTransport(proxy, useTls));
                action = new AuthorizationAction(session, server, port, uin, password, timeoutMs, secureLogin);
                action.setListener(this);
                new Thread(action::execute, "oscar-login").start();
            });
        }, "oscar-tls-check").start();
    }

    @Override
    public void actionCompleted(Action action, int code, Object result) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || !ConnectionState.isCurrent(connectionAttempt)) {
                return;
            }
            if (code == Action.ON_PROGRESS) {
                String message = result instanceof String ? (String) result : "Loading...";
                ConnectionState.signInStep(connectionAttempt, message);
                AppLogger.log("LOAD", "Progress: " + message);
                setStatus(UiErrors.describeProgress(this, message));
                return;
            }
            if (finished) {
                return;
            }
            if (code == Action.ON_COMPLETE) {
                finished = true;
                LegacyIcqSession.AuthCookie cookie = (LegacyIcqSession.AuthCookie) result;
                String uin = getIntent().getStringExtra(EXTRA_UIN);

                AppLogger.log("LOAD", "Authorization complete. reconnectServer=" + cookie.getServer());
                setStatus(getString(R.string.connect_opening_bos));
                actionButton.setText(R.string.connect_wait);
                actionButton.setEnabled(false);

                int timeoutMs = getIntent().getIntExtra(EXTRA_BOS_TIMEOUT_MS, 10_000);
                new Thread(() -> {
                    try {
                        IcqGateway.get(LoadingActivity.this).startMainSession(cookie, uin, timeoutMs, proxy, connectionAttempt, oscarTls);
                        sessionOpened = true;
                        ConnectionIssue.report(null);
                        IcqConnectionService.startIfEnabled(LoadingActivity.this);
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            progressBar.setIndeterminate(false);
                            progressBar.setProgress(100);
                            setStatus(getString(R.string.connect_address, cookie.getServer()));
                            boolean returnToStartup = getIntent().getBooleanExtra(EXTRA_RETURN_TO_STARTUP_SCREEN, false);
                            actionButton.setText(returnToStartup ? R.string.connect_online : R.string.connect_opening_contacts);
                            long minLeft = Math.max(0L, (startedAtMs + minShowMs) - System.currentTimeMillis());
                            long uiDelay = Math.max(1000L, minLeft);
                            statusText.postDelayed(() -> {
                                if (isFinishing() || isDestroyed()) {
                                    return;
                                }
                                if (!returnToStartup) {
                                    startActivity(new Intent(LoadingActivity.this, ContactListActivity.class));
                                }
                                finish();
                            }, uiDelay);
                        });
                    } catch (Exception ex) {
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            AppLogger.logError("LOAD", "Main session start failed", ex);
                            if (!ConnectionState.isCurrent(connectionAttempt)) return;
                            showIssue(ConnectionIssue.classify(this, ex),
                                    getString(R.string.connect_bos_failed, UiErrors.describe(this, ex)));
                        });
                    }
                }, "MainSessionStarter").start();
                return;
            }
            if (code == Action.ON_ERROR) {
                Throwable ex = (result instanceof Throwable) ? (Throwable) result : null;
                ConnectionState.reportTimeout(connectionAttempt, ConnectionState.TimeoutStage.AUTHORIZATION, ex);
                String message = (ex == null || ex.getMessage() == null || ex.getMessage().isEmpty())
                        ? getString(R.string.connect_failed)
                        : ex.getMessage();
                if (ex != null) {
                    AppLogger.logError("LOAD", "Authorization error: " + message, ex);
                } else {
                    AppLogger.log("LOAD", "Authorization failed without an exception");
                }
                showIssue(ConnectionIssue.classify(this, ex), UiErrors.describe(this, ex));
                return;
            }
            finished = true;
            progressBar.setIndeterminate(false);
            progressBar.setProgress(0);
            setStatus(getString(R.string.connect_cancelled));
            actionButton.setText(R.string.screen_close);
        });
    }

    private void showIssue(ConnectionIssue issue, String fallback) {
        ConnectionIssue.report(issue);
        var settings = (android.widget.Button) findViewById(R.id.loadingIssueSettings);
        if (issue != null) {
            settings.setText(issue.settingsLabel());
            settings.setVisibility(android.view.View.VISIBLE);
            settings.setOnClickListener(v -> issue.openSettings(this));
        }
        showError(issue == null ? fallback : issue.text(this));
    }

    private void showError(String message) {
        if (connectionAttempt != 0) ConnectionState.invalidate(connectionAttempt);
        AppLogger.log("LOAD", "Displaying connection error and starting background reconnect");
        finished = true;
        progressBar.setIndeterminate(false);
        progressBar.setProgress(0);
        setStatus(getString(R.string.connect_error, message));
        actionButton.setText(R.string.screen_close);
        actionButton.setEnabled(true);
        actionButton.setClickable(true);
        actionButton.bringToFront();
        IcqConnectionService.reconnectNow(this);

        statusText.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed()) {
                startActivity(new Intent(this, ConnectionStatusActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                finish();
            }
        }, 800);
    }

    private void setStatus(String message) {
        statusText.setText(message);
    }
}
