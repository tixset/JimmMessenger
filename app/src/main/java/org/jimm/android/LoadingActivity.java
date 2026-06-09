package org.jimm.android;

import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.content.Intent;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.jimm.legacy.action.Action;
import org.jimm.legacy.action.ActionListener;
import org.jimm.legacy.action.AuthorizationAction;
import org.jimm.legacy.transport.LegacyIcqSession;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class LoadingActivity extends AppCompatActivity implements ActionListener {
    public static final String EXTRA_UIN = "uin";
    public static final String EXTRA_PASSWORD = "password";
    public static final String EXTRA_SERVER = "server";
    public static final String EXTRA_PORT = "port";
    public static final String EXTRA_TIMEOUT_MS = "timeout_ms";
    public static final String EXTRA_SECURE_LOGIN = "secure_login";
    public static final String EXTRA_MIN_SHOW_MS = "min_show_ms";

    private TextView statusText;
    private ProgressBar progressBar;
    private TextView actionButton;
    private AuthorizationAction action;
    private volatile boolean finished;
    private long startedAtMs;
    private int minShowMs;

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

    private void startAuthorization() {
        String uin = getIntent().getStringExtra(EXTRA_UIN);
        String password = getIntent().getStringExtra(EXTRA_PASSWORD);
        String server = getIntent().getStringExtra(EXTRA_SERVER);
        int port = getIntent().getIntExtra(EXTRA_PORT, 5190);
        int timeoutMs = getIntent().getIntExtra(EXTRA_TIMEOUT_MS, 30000);
        boolean secureLogin = getIntent().getBooleanExtra(EXTRA_SECURE_LOGIN, false);

        if (uin == null || password == null || server == null) {
            AppLogger.log("LOAD", "Missing connection parameters");
            showError("Connection parameters are missing");
            return;
        }

        AppLogger.log("LOAD", "Start authorization: uin=" + uin + ", server=" + server + ", port=" + port + ", timeoutMs=" + timeoutMs + ", secureLogin=" + secureLogin);
        setStatus("Opening socket...");
        LegacyIcqSession session = new LegacyIcqSession();
        action = new AuthorizationAction(session, server, port, uin, password, timeoutMs, secureLogin);
        action.setListener(this);
        new Thread(action::execute).start();
    }

    @Override
    public void actionCompleted(Action action, int code, Object result) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            if (code == Action.ON_PROGRESS) {
                String message = result instanceof String ? (String) result : "Loading...";
                AppLogger.log("LOAD", "Progress: " + message);
                setStatus(message);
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
                setStatus("Opening main session...");
                actionButton.setText("Please wait...");
                actionButton.setEnabled(false);

                int timeoutMs = getIntent().getIntExtra(EXTRA_TIMEOUT_MS, 30000);
                new Thread(() -> {
                    try {
                        IcqGateway.get(LoadingActivity.this).startMainSession(cookie, uin, timeoutMs);
                        IcqConnectionService.startIfEnabled(LoadingActivity.this);
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            progressBar.setIndeterminate(false);
                            progressBar.setProgress(100);
                            setStatus("Connected to " + cookie.getServer());
                            actionButton.setText("Opening contacts...");
                            long minLeft = Math.max(0L, (startedAtMs + minShowMs) - System.currentTimeMillis());
                            long uiDelay = Math.max(1000L, minLeft);
                            statusText.postDelayed(() -> {
                                if (isFinishing() || isDestroyed()) {
                                    return;
                                }
                                startActivity(new Intent(LoadingActivity.this, ContactListActivity.class));
                                finish();
                            }, uiDelay);
                        });
                    } catch (Exception ex) {
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            AppLogger.logError("LOAD", "Main session start failed", ex);
                            String detail = ex.getMessage();
                            if (detail == null || detail.trim().isEmpty()) {
                                detail = ex.getClass().getSimpleName();
                            }
                            showError("Failed to open main session: " + detail);
                        });
                    }
                }, "MainSessionStarter").start();
                return;
            }
            if (code == Action.ON_ERROR) {
                Throwable ex = (result instanceof Throwable) ? (Throwable) result : null;
                String message = (ex == null || ex.getMessage() == null || ex.getMessage().isEmpty())
                        ? "Connection failed"
                        : ex.getMessage();
                if (message.contains("Connection closed while reading FLAP marker")) {
                    message = "Server closed connection before FLAP handshake. Check server host/port.";
                }
                if (ex != null) {
                    AppLogger.logError("LOAD", "Authorization error: " + message, ex);
                } else {
                    AppLogger.log("LOAD", "Authorization error: " + message);
                }
                showError(message);
                return;
            }
            finished = true;
            progressBar.setIndeterminate(false);
            progressBar.setProgress(0);
            setStatus("Cancelled");
            actionButton.setText("Close");
        });
    }

    private void showError(String message) {
        AppLogger.log("LOAD", "Show error: " + message);
        finished = true;
        progressBar.setIndeterminate(false);
        progressBar.setProgress(0);
        setStatus("Error: " + message);
        actionButton.setText("Close");
        actionButton.setEnabled(true);
        actionButton.setClickable(true);
        actionButton.bringToFront();
        AppState state = AppState.get(this);
        state.setConnected(false);
        state.save(this);
    }

    private void setStatus(String message) {
        statusText.setText(message);
    }
}
