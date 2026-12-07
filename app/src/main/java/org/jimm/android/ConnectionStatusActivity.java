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

import org.jimm.android.state.ConnectionState;
import org.jimm.android.net.IcqGateway;

import java.util.ArrayList;
import java.util.List;

public class ConnectionStatusActivity extends AppCompatActivity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView details;
    private Button reconnect;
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
        var menu = (android.widget.ImageButton) findViewById(R.id.textScreenMenuButton);
        menu.setImageResource(R.drawable.ic_more_vert);
        menu.setVisibility(View.VISIBLE);
        menu.setOnClickListener(anchor -> {
            var popup = new PopupMenu(this, anchor);
            popup.getMenu().add(R.string.profile_copy_all).setOnMenuItemClickListener(item -> {
                update();
                ClipboardManager clipboard = getSystemService(ClipboardManager.class);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText(
                            getString(R.string.connection_title), details.getText().toString()));
                }
                return true;
            });
            popup.show();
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
        reconnect.setVisibility(phase == ConnectionState.Phase.CONNECTED
                || phase == ConnectionState.Phase.AUTHORIZING
                || phase == ConnectionState.Phase.OPENING_SESSION ? View.GONE : View.VISIBLE);
        if (phase == ConnectionState.Phase.RETRY_SCHEDULED && state.deadline() > 0) {
            long seconds = Math.max(0, (state.deadline() - SystemClock.elapsedRealtime() + 999) / 1000);
            rows.add(getString(R.string.connect_next_attempt, seconds));
        } else {
            rows.add(phase.text(this));
        }
        if (phase == ConnectionState.Phase.CONNECTED) {
            String sync = ConnectionState.contactSync().text(this);
            if (!sync.isEmpty()) rows.add(sync);
        } else {
            String reason = state.reason().isEmpty() ? IcqGateway.lastDisconnectReason() : state.reason();
            String localizedReason = reason.isEmpty() ? "" : UiErrors.describe(this, reason);
            var timeout = ConnectionState.lastTimeout();
            if (timeout != null) rows.add(timeout.text(this));
            if (!localizedReason.isEmpty() && !rows.contains(localizedReason)) rows.add(localizedReason);
        }
        var server = ConnectionState.serverDetails();
        if (!server.loginServer().isEmpty() || !server.loginMode().isEmpty()
                || !server.bosServer().isEmpty() || !server.lastStep().isEmpty()) rows.add("");
        if (!server.loginServer().isEmpty()) rows.add(getString(R.string.connect_login_server, server.loginServer()));
        if (!server.loginMode().isEmpty()) rows.add(getString(R.string.connect_login_mode, server.loginMode()));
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
