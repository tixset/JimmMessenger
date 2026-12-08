package org.jimm.android;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;

import org.jimm.android.ui.PopupMenuIcons;
import org.jimm.android.state.ConnectionState;
import org.jimm.android.net.IcqGateway;

import java.util.ArrayList;
import java.util.List;

public class ConnectionStatusActivity extends AppCompatActivity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView details;
    private Button reconnect;
    private Button issueSettings;
    private ConnectionIssue displayedIssue;
    private String previous = "";
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            update();
            handler.postDelayed(this, 250);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_text_screen);
        ((TextView) findViewById(R.id.textScreenTitle)).setText(R.string.connection_title);
        findViewById(R.id.textScreenBackButton).setOnClickListener(v -> finish());
        findViewById(R.id.textScreenStatus).setVisibility(View.GONE);
        details = findViewById(R.id.textScreenBody);
        reconnect = findViewById(R.id.textScreenAction);
        reconnect.setText(R.string.connect_reconnect_now);
        reconnect.setOnClickListener(v -> IcqConnectionService.reconnectNow(this));
        var actions = (android.widget.LinearLayout) reconnect.getParent();
        issueSettings = new com.google.android.material.button.MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        issueSettings.setVisibility(View.GONE);
        actions.addView(issueSettings, actions.indexOfChild(reconnect));
        var menu = (android.widget.ImageButton) findViewById(R.id.textScreenMenuButton);
        menu.setImageResource(R.drawable.ic_more_vert);
        menu.setVisibility(View.VISIBLE);
        menu.setOnClickListener(anchor -> {
            var popup = new PopupMenu(this, anchor);
            popup.getMenu().add(0, R.string.profile_copy_all, 0, R.string.profile_copy_all).setIcon(R.drawable.ic_contact_copy).setOnMenuItemClickListener(item -> {
                update();
                ClipboardManager clipboard = getSystemService(ClipboardManager.class);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText(
                            getString(R.string.connection_title), details.getText().toString()));
                }
                return true;
            });
            PopupMenuIcons.show(popup, anchor);
        });
    }

    @Override protected void onStart() {
        super.onStart();
        refresh.run();
    }

    @Override protected void onStop() {
        handler.removeCallbacks(refresh);
        super.onStop();
    }

    private void update() {
        var state = IcqConnectionService.retryState();
        List<String> rows = new ArrayList<>();
        var phase = ConnectionState.phase();
        ConnectionIssue issue = phase == ConnectionState.Phase.CONNECTED ? null : ConnectionIssue.current();
        if (!java.util.Objects.equals(issue, displayedIssue)) {
            displayedIssue = issue;
            issueSettings.setVisibility(issue == null ? View.GONE : View.VISIBLE);
            if (issue != null) {
                issueSettings.setText(issue.settingsLabel());
                issueSettings.setOnClickListener(v -> issue.openSettings(this));
            }
        }
        reconnect.setVisibility(phase == ConnectionState.Phase.CONNECTED
                || phase == ConnectionState.Phase.AUTHORIZING
                || phase == ConnectionState.Phase.OPENING_SESSION ? View.GONE : View.VISIBLE);
        rows.add(getString(R.string.connection_phase_value, phase.text(this)));
        if (phase == ConnectionState.Phase.RETRY_SCHEDULED && state.deadline() > 0) {
            long seconds = Math.max(0, (state.deadline() - SystemClock.elapsedRealtime() + 999) / 1000);
            rows.add(getString(R.string.connect_next_attempt, seconds));
        }
        if (phase == ConnectionState.Phase.CONNECTED) {
            String sync = ConnectionState.contactSync().text(this);
            if (!sync.isEmpty()) rows.add(sync);
        } else {
            String reason = state.reason().isEmpty() ? IcqGateway.lastDisconnectReason() : state.reason();
            String localizedReason = issue != null ? issue.text(this)
                    : reason.isEmpty() ? "" : UiErrors.describe(this, reason);
            var timeout = ConnectionState.lastTimeout();
            if (timeout != null) rows.add(timeout.text(this));
            if (!localizedReason.isEmpty() && !localizedReason.equals(phase.text(this))) {
                rows.add(getString(R.string.connection_issue_value, localizedReason));
            }
        }
        var server = ConnectionState.serverDetails();
        var preferences = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this);
        rows.add("");
        String uin = org.jimm.android.state.AppState.get(this).getCurrentUin();
        if (uin.isEmpty()) uin = preferences.getString("acc_uin", "").trim();
        if (!uin.isEmpty()) rows.add(getString(R.string.connection_account_value, uin));
        String endpoint = server.loginServer();
        if (endpoint.isEmpty()) {
            try {
                var configured = ConnectionSettings.endpoint(preferences, true);
                endpoint = configured.host() + ":" + configured.port();
            } catch (IllegalArgumentException ex) {
                endpoint = getString(R.string.connection_not_configured);
            }
        }
        rows.add(getString(R.string.connect_login_server, endpoint));
        String proxy = ConnectionSettings.proxyMode(preferences, "acc_proxy_");
        if ("INHERIT".equals(proxy)) proxy = ConnectionSettings.proxyMode(preferences, "net_proxy_");
        rows.add(getString(R.string.connection_proxy_value,
                "DIRECT".equals(proxy) ? getString(R.string.connection_direct) : proxy));
        boolean md5 = server.loginMode().isEmpty() ? preferences.getBoolean("net_secure_login", true)
                : "MD5".equals(server.loginMode());
        rows.add(getString(R.string.connect_login_mode,
                getString(md5 ? R.string.connection_mode_md5 : R.string.connection_mode_legacy)));
        if (!server.bosServer().isEmpty()) rows.add(getString(R.string.connect_bos_server, server.bosServer()));
        if (!server.lastStep().isEmpty()) rows.add(getString(R.string.connect_last_step, UiErrors.describeProgress(this, server.lastStep())));
        if (phase == ConnectionState.Phase.CONNECTED) {
            rows.add("");
            if (server.advertised()) {
                rows.add(getString(R.string.connect_announced));
                server.services().forEach((family, version) -> rows.add(familyName(family)
                        + (version == 0 ? "" : " · v" + version)));
            } else rows.add(getString(R.string.connect_no_services));
        }
        String current = String.join("\n", rows);
        if (current.equals(previous)) return;
        previous = current;
        SpannableString display = new SpannableString(current);
        display.setSpan(new StyleSpan(Typeface.BOLD), 0, rows.get(0).length(),
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        details.setText(display);
    }
    private String familyName(int family) {
        int name = switch (family) {
            case 1 -> R.string.connect_session_services;
            case 2 -> R.string.connect_profile_service;
            case 3 -> R.string.connect_presence_service;
            case 4 -> R.string.connect_message_service;
            case 9 -> R.string.ui_privacy;
            case 0x0F -> R.string.connect_search_service;
            case 0x13 -> R.string.connect_ssi_service;
            case 0x15 -> R.string.connect_meta_service;
            default -> R.string.connect_other_service;
        };
        return getString(name) + String.format(java.util.Locale.ROOT, " (0x%04X)", family);
    }
}
