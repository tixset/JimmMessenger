package org.jimm.android;

import android.os.Bundle;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.jimm.android.ui.OwnStatusMenu;
import org.jimm.android.ui.StatusTextListAdapter;

import java.util.Arrays;
import java.util.List;

public class StatusSelectActivity extends AppCompatActivity {
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_ITEMS = "items";
    public static final String EXTRA_MODE = "mode";

    public static final String MODE_STATUS = "status";
    public static final String MODE_XSTATUS = "xstatus";
    public static final String MODE_PRIVATE = "private";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_list_screen);

        TextView title = findViewById(R.id.screenTitle);
        TextView status = findViewById(R.id.screenStatus);
        ListView list = findViewById(R.id.screenList);
        ImageButton backButton = findViewById(R.id.screenBackButton);

        String screenTitle = getIntent().getStringExtra(EXTRA_TITLE);
        String[] items = getIntent().getStringArrayExtra(EXTRA_ITEMS);
        String mode = getIntent().getStringExtra(EXTRA_MODE);
        if (screenTitle == null) {
            screenTitle = "Select";
        }
        if (items == null) {
            items = new String[0];
        }
        final String[] finalItems = items;

        title.setText(screenTitle);
        backButton.setOnClickListener(v -> finish());
        List<String> rows = Arrays.asList(finalItems);
        StatusTextListAdapter adapter = new StatusTextListAdapter(this, rows, MODE_XSTATUS.equals(mode));
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> {
            String selected = finalItems[pos];
            if (OwnStatusMenu.isSeparator(selected)) {
                return;
            }

            AppState state = AppState.get(this);
            boolean shouldSync = false;
            if (OwnStatusMenu.MODE_COMBINED.equals(mode)) {
                shouldSync = OwnStatusMenu.applySelection(this, selected);
            } else {
                if (MODE_STATUS.equals(mode)) {
                    state.setStatus(selected);
                    shouldSync = true;
                } else if (MODE_XSTATUS.equals(mode)) {
                    state.setXStatus(selected);
                    shouldSync = true;
                } else if (MODE_PRIVATE.equals(mode)) {
                    state.setPrivateStatus(selected);
                }
                state.save(this);
            }
            status.setText("Selected: " + selected);
            if (shouldSync || MODE_STATUS.equals(mode) || MODE_XSTATUS.equals(mode)) {
                pushStatusToServer(status, selected);
            }
        });
    }

    private void pushStatusToServer(TextView statusView, String selected) {
        new Thread(() -> {
            try {
                IcqGateway gateway = IcqGateway.get(this);
                if (gateway.isConnected()) {
                    gateway.refreshStatus();
                }
                runOnUiThread(() -> {
                    statusView.setText("Selected: " + selected);
                    finish();
                });
            } catch (Exception ex) {
                AppLogger.logError("STATUS", "Failed to sync status to server", ex);
                runOnUiThread(() -> statusView.setText("Status sync failed: " + ex.getMessage()));
            }
        }, "status-sync").start();
    }
}
