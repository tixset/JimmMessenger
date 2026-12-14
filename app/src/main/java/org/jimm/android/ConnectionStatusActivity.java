package org.jimm.android;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.content.Intent;
import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.preference.PreferenceManager;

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
    private String dnsStatus = "Проверка…";
    private String dnsHost = "";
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

    private void startManualConnection() {
        var prefs = PreferenceManager.getDefaultSharedPreferences(this);
        String uin = prefs.getString("acc_uin", "").trim();
        String password;
        try {
            password = CredentialStore.password(prefs);
        } catch (IllegalArgumentException ex) {
            startActivity(new Intent(this, AuthorizationActivity.class));
            return;
        }
        if (uin.isEmpty() || password.isEmpty()) {
            startActivity(new Intent(this, AuthorizationActivity.class));
            return;
        }
        ConnectionSettings settings;
        try {
            settings = ConnectionSettings.read(prefs);
        } catch (IllegalArgumentException ex) {
            startActivity(new Intent(this, ConnectionStatusActivity.class));
            return;
        }
        Intent intent = LoadingActivity.createIntent(this, uin, settings);
        intent.putExtra(LoadingActivity.EXTRA_MIN_SHOW_MS, 1000);
        startActivity(intent);
    }

    private void update() {
        var retry = IcqConnectionService.retryState();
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

        boolean connecting = phase == ConnectionState.Phase.AUTHORIZING
                || phase == ConnectionState.Phase.OPENING_SESSION
                || retry.attempting() || retry.waitingForNetwork() || retry.deadline() > 0;
        reconnect.setVisibility(View.VISIBLE);
        reconnect.setEnabled(true);
        if (phase == ConnectionState.Phase.CONNECTED) {
            reconnect.setText(R.string.ui_disconnect);
            reconnect.setOnClickListener(v -> IcqConnectionService.stop(this));
        } else if (connecting) {
            reconnect.setText(R.string.ui_cancel);
            reconnect.setOnClickListener(v -> IcqConnectionService.stop(this));
        } else {
            reconnect.setText(R.string.connect_reconnect_now);
            reconnect.setOnClickListener(v -> startManualConnection());
        }

        var preferences = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this);
        var server = ConnectionState.serverDetails();
        String uin = org.jimm.android.state.AppState.get(this).getCurrentUin();
        if (uin.isEmpty()) uin = preferences.getString("acc_uin", "").trim();

        String endpoint = server.loginServer();
        if (endpoint.isEmpty()) {
            try {
                var configured = ConnectionSettings.endpoint(preferences, true);
                endpoint = configured.host() + ":" + configured.port();
            } catch (IllegalArgumentException ex) {
                endpoint = getString(R.string.connection_not_configured);
            }
        }
        String hostOnly = endpoint.contains(":") ? endpoint.substring(0, endpoint.lastIndexOf(':')) : endpoint;
        if (!java.util.Objects.equals(dnsHost, hostOnly)) {
            dnsHost = hostOnly;
            dnsStatus = getString(R.string.connection_dns_checking);
            String lookupHost = hostOnly;
            new Thread(() -> {
                long started = android.os.SystemClock.elapsedRealtime();
                try {
                    var addresses = java.net.InetAddress.getAllByName(lookupHost);
                    long elapsed = android.os.SystemClock.elapsedRealtime() - started;
                    StringBuilder ips = new StringBuilder();
                    for (var address : addresses) {
                        if (ips.length() > 0) ips.append(", ");
                        ips.append(address.getHostAddress());
                    }
                    String result = getString(R.string.connection_dns_ok,
                            elapsed, ips.toString());
                    runOnUiThread(() -> {
                        dnsStatus = result;
                        update();
                    });
                } catch (Exception ex) {
                    runOnUiThread(() -> {
                        dnsStatus = getString(R.string.connection_dns_failed,
                                android.os.SystemClock.elapsedRealtime() - started);
                        update();
                    });
                }
            }, "connection-dns-check").start();
        }

        String transport = getString(R.string.connection_no_network);
        boolean internetAvailable = false;
        var connectivity = getSystemService(android.net.ConnectivityManager.class);
        if (connectivity != null) {
            var active = connectivity.getActiveNetwork();
            var capabilities = active == null ? null : connectivity.getNetworkCapabilities(active);
            if (capabilities != null) {
                internetAvailable = capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
                if (capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) transport = "VPN";
                else if (capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) transport = "Wi-Fi";
                else if (capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)) transport = "Ethernet";
                else if (capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) transport = getString(R.string.connection_mobile_network);
                else transport = getString(R.string.connection_other_network);
            }
        }

        java.util.ArrayList<String> sections = new java.util.ArrayList<>();
        java.util.ArrayList<Integer> sectionStarts = new java.util.ArrayList<>();
        java.util.ArrayList<String> lines = new java.util.ArrayList<>();

        sections.add(getString(R.string.connection_section_state));
        sectionStarts.add(lines.size());
        lines.add("• " + getString(R.string.connection_phase_value, phase.text(this)));
        if (!uin.isEmpty()) lines.add("• " + getString(R.string.connection_account_value, uin));
        if (phase == ConnectionState.Phase.CONNECTED) {
            String sync = ConnectionState.contactSync().text(this);
            if (!sync.isEmpty()) lines.add("• " + sync);
        }

        sections.add(getString(R.string.connection_section_retry));
        sectionStarts.add(lines.size());
        lines.add("• " + getString(R.string.connection_retry_enabled,
                getString(preferences.getBoolean("net_auto_reconnect", true)
                        ? R.string.connection_flag_on : R.string.connection_flag_off)));
        if (retry.waitingForNetwork() && !ConnectionSettings.automaticAllowed(this)
                && connectivity != null && connectivity.getActiveNetwork() != null) {
            lines.add("• " + getString(R.string.wait_unmetered));
        }
        if (retry.attemptNumber() > 0) lines.add("• " + getString(R.string.connection_retry_number, retry.attemptNumber()));
        else lines.add("• " + getString(R.string.connection_retry_number, 0));
        if (phase == ConnectionState.Phase.RETRY_SCHEDULED && retry.deadline() > 0) {
            long seconds = Math.max(0, (retry.deadline() - SystemClock.elapsedRealtime() + 999) / 1000);
            lines.add("• " + getString(R.string.connect_next_attempt, seconds));
        } else if (retry.attempting()) {
            lines.add("• " + getString(R.string.connection_retry_in_progress));
        }
        String reason = retry.reason().isEmpty() ? IcqGateway.lastDisconnectReason() : retry.reason();
        if (!reason.isEmpty()) lines.add("• " + getString(R.string.connection_retry_reason,
                UiErrors.describe(this, reason)));

        sections.add(getString(R.string.connection_section_network));
        sectionStarts.add(lines.size());
        lines.add("• " + getString(R.string.connection_network_value, transport));
        lines.add("• " + getString(R.string.connection_internet_value,
                getString(internetAvailable ? R.string.connection_flag_on : R.string.connection_flag_off)));
        lines.add("• " + dnsStatus);
        lines.add("• " + getString(R.string.connection_network_changes, ConnectionState.networkChanges()));
        if (connectivity != null) {
            lines.add("• " + getString(R.string.connection_metered_value,
                    getString(connectivity.isActiveNetworkMetered() ? R.string.connection_flag_on : R.string.connection_flag_off)));
        }

        sections.add(getString(R.string.connection_section_quality));
        sectionStarts.add(lines.size());
        String quality = getString(R.string.connection_quality_unknown);
        if (connectivity != null) {
            var active = connectivity.getActiveNetwork();
            var capabilities = active == null ? null : connectivity.getNetworkCapabilities(active);
            if (capabilities != null) {
                if (capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                    quality = getString(R.string.connection_quality_good);
                } else {
                    quality = getString(R.string.connection_quality_limited);
                }
            }
            if (capabilities != null && capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) {
                try {
                    var wifi = getApplicationContext().getSystemService(android.net.wifi.WifiManager.class);
                    var info = wifi == null ? null : wifi.getConnectionInfo();
                    if (info != null && info.getRssi() > -127) {
                        int rssi = info.getRssi();
                        String wifiLevel = rssi >= -50 ? getString(R.string.connection_quality_excellent)
                                : rssi >= -60 ? getString(R.string.connection_quality_good)
                                : rssi >= -70 ? getString(R.string.connection_quality_fair)
                                : getString(R.string.connection_quality_poor);
                        quality = wifiLevel + " · " + rssi + " dBm";
                    }
                } catch (SecurityException ignored) {
                    // Wi-Fi signal strength is optional on this screen.
                }
            }
        }
        lines.add("• " + getString(R.string.connection_quality_value, quality));

        sections.add(getString(R.string.connection_section_stability));
        sectionStarts.add(lines.size());
        long uptime = 0;
        if (phase == ConnectionState.Phase.CONNECTED && ConnectionState.connectedSinceMs() > 0) {
            uptime = android.os.SystemClock.elapsedRealtime() - ConnectionState.connectedSinceMs();
        }
        lines.add("• " + getString(R.string.connection_uptime_value, formatDuration(uptime)));
        lines.add("• " + getString(R.string.connection_disconnect_count, ConnectionState.disconnectCount()));
        lines.add("• " + getString(R.string.connection_last_duration, formatDuration(ConnectionState.lastConnectedDurationMs())));

        sections.add(getString(R.string.connection_section_server));
        sectionStarts.add(lines.size());
        lines.add("• " + getString(R.string.connect_login_server, endpoint));
        boolean md5 = server.loginMode().isEmpty()
                ? preferences.getBoolean("net_secure_login", true)
                : "MD5".equals(server.loginMode());
        lines.add("• " + getString(R.string.connect_login_mode,
                getString(md5 ? R.string.connection_mode_md5 : R.string.connection_mode_legacy)));
        if (!server.bosServer().isEmpty()) lines.add("• " + getString(R.string.connect_bos_server, server.bosServer()));
        if (!server.lastStep().isEmpty()) lines.add("• " + getString(R.string.connect_last_step,
                UiErrors.describeProgress(this, server.lastStep())));

        sections.add(getString(R.string.connection_section_timing));
        sectionStarts.add(lines.size());
        var timings = ConnectionState.timings();
        lines.add("• " + getString(R.string.connection_timing_tcp, formatMs(timings.tcpMs())));
        lines.add("• " + getString(R.string.connection_timing_flap, formatMs(timings.flapMs())));
        lines.add("• " + getString(R.string.connection_timing_auth, formatMs(timings.authMs())));
        lines.add("• " + getString(R.string.connection_timing_bos, formatMs(timings.bosMs())));

        sections.add(getString(R.string.connection_section_route));
        sectionStarts.add(lines.size());
        lines.add("• " + getString(R.string.connection_timeouts_value,
                ConnectionSettings.timeoutSeconds(preferences, "net_authorization_timeout"),
                ConnectionSettings.timeoutSeconds(preferences, "net_bos_timeout")));
        String proxy = ConnectionSettings.proxyMode(preferences, "acc_proxy_");
        if ("INHERIT".equals(proxy)) proxy = ConnectionSettings.proxyMode(preferences, "net_proxy_");
        if ("DIRECT".equals(proxy)) proxy = getString(R.string.connection_direct);
        else {
            try {
                var configured = ConnectionSettings.proxy(preferences);
                proxy += " · " + configured.host() + ':' + configured.port();
            } catch (IllegalArgumentException ex) {
                proxy += " · " + getString(R.string.connection_not_configured);
            }
        }
        lines.add("• " + getString(R.string.connection_proxy_value, proxy));

        if (phase != ConnectionState.Phase.CONNECTED) {
            String reasonText = issue != null ? issue.text(this) : reason;
            if (!reasonText.isEmpty()) {
                sections.add(getString(R.string.connection_section_error));
        sectionStarts.add(lines.size());
                lines.add("• " + getString(R.string.connection_issue_value, reasonText));
                var timeout = ConnectionState.lastTimeout();
                if (timeout != null) lines.add("• " + timeout.text(this));
            }
        }

        if (phase == ConnectionState.Phase.CONNECTED) {
            sections.add(getString(R.string.connection_section_services));
        sectionStarts.add(lines.size());
            if (server.advertised()) {
                lines.add("• " + getString(R.string.connect_announced));
                server.services().forEach((family, version) -> lines.add("• " + familyName(family)
                        + (version == 0 ? "" : " · v" + version)));
            } else {
                lines.add("• " + getString(R.string.connect_no_services));
            }
        }

        String current = buildPlainStatus(sections, sectionStarts, lines);
        if (current.equals(previous)) return;
        previous = current;
        SpannableString display = buildFormattedStatus(sections, sectionStarts, lines);
        details.setText(display);
        details.setLineSpacing(5 * getResources().getDisplayMetrics().density, 1f);
    }

    private String buildPlainStatus(java.util.List<String> sections,
                                   java.util.List<Integer> sectionStarts,
                                   java.util.List<String> lines) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < sections.size(); i++) {
            int sectionStart = sectionStarts.get(i);
            int sectionEnd = i + 1 < sections.size() ? sectionStarts.get(i + 1) : lines.size();
            text.append(sections.get(i)).append("\n");
            for (int j = sectionStart; j < sectionEnd; j++) text.append(lines.get(j)).append("\n");
            text.append("\n");
        }
        return text.toString();
    }

    private SpannableString buildFormattedStatus(java.util.List<String> sections,
                                                   java.util.List<Integer> sectionStarts,
                                                   java.util.List<String> lines) {
        StringBuilder text = new StringBuilder();
        java.util.ArrayList<int[]> headings = new java.util.ArrayList<>();
        for (int i = 0; i < sections.size(); i++) {
            int sectionStart = sectionStarts.get(i);
            int sectionEnd = i + 1 < sections.size() ? sectionStarts.get(i + 1) : lines.size();
            int headingStart = text.length();
            text.append(sections.get(i)).append("\n");
            headings.add(new int[]{headingStart, text.length() - 1});
            for (int j = sectionStart; j < sectionEnd; j++) text.append(lines.get(j)).append("\n");
            text.append("\n");
        }
        var display = new SpannableString(text.toString());
        int primary = com.google.android.material.color.MaterialColors.getColor(details,
                com.google.android.material.R.attr.colorPrimary);
        for (int[] heading : headings) {
            display.setSpan(new StyleSpan(Typeface.BOLD), heading[0], heading[1], Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            display.setSpan(new android.text.style.RelativeSizeSpan(1.12f), heading[0], heading[1], Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            display.setSpan(new android.text.style.ForegroundColorSpan(primary), heading[0], heading[1], Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return display;
    }

    private String formatDuration(long ms) {
        if (ms <= 0) return getString(R.string.connection_timing_pending);
        long seconds = ms / 1000;
        if (seconds < 60) return seconds + " с";
        long minutes = seconds / 60;
        if (minutes < 60) return minutes + " мин";
        long hours = minutes / 60;
        if (hours < 24) return hours + " ч";
        return (hours / 24) + " дн";
    }

    private String formatMs(long ms) {
        if (ms <= 0) return getString(R.string.connection_timing_pending);
        if (ms < 1000) return ms + " мс";
        return String.format(java.util.Locale.ROOT, "%.1f с", ms / 1000f);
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
