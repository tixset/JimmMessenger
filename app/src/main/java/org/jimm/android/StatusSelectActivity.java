package org.jimm.android;

import android.os.Bundle;
import org.jimm.android.ui.UiStatusLabels;
import android.widget.ImageButton;
import android.widget.ListView;
import androidx.appcompat.widget.PopupMenu;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.jimm.android.ui.OwnStatusMenu;
import org.jimm.android.ui.OwnXStatusDialog;
import org.jimm.android.ui.StatusTextListAdapter;
import org.jimm.legacy.protocol.SsiPrivacy;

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
            screenTitle = getString(R.string.select_item);
        }
        if (items == null) {
            items = new String[0];
        }
        final String[] finalItems = items;

        title.setText(screenTitle);
        backButton.setOnClickListener(v -> finish());
        List<String> rows = Arrays.asList(finalItems);
        String selectedPrivacy = MODE_PRIVATE.equals(mode) ? AppState.get(this).getPrivateStatus() : null;
        StatusTextListAdapter adapter = new StatusTextListAdapter(this, rows, MODE_XSTATUS.equals(mode), selectedPrivacy);
        list.setAdapter(adapter);
        if (MODE_XSTATUS.equals(mode) || MODE_STATUS.equals(mode) || OwnStatusMenu.MODE_COMBINED.equals(mode)) {
            ImageButton menu = findViewById(R.id.screenMenuButton);
            menu.setVisibility(View.VISIBLE);
            menu.setImageResource(R.drawable.ic_more_vert);
            menu.setOnClickListener(this::showStatusOptions);
        }
        if (MODE_PRIVATE.equals(mode)) {
            status.setText(UiStatusLabels.privacy(this, SsiPrivacy.Mode.fromLabel(AppState.get(this).getPrivateStatus())));
        }
        list.setOnItemClickListener((p, v, pos, id) -> {
            String selected = finalItems[pos];
            if (OwnStatusMenu.isSeparator(selected)) {
                return;
            }

            if (MODE_PRIVATE.equals(mode) || (OwnStatusMenu.MODE_COMBINED.equals(mode)
                    && OwnStatusMenu.HIDE_FROM_EVERYONE.equals(selected))) {
                String label = MODE_PRIVATE.equals(mode) ? selected : SsiPrivacy.Mode.NOBODY.label();
                pushPrivateStatus(list, status, label);
                return;
            }

            if (MODE_XSTATUS.equals(mode)) {
                OwnXStatusDialog.select(this, selected, () -> {
                    adapter.notifyDataSetChanged();
                    pushStatusToServer(status, UiStatusLabels.extended(this, selected), false);
                });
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
                }
                state.save(this);
            }
            adapter.notifyDataSetChanged();
            status.setText(getString(R.string.status_selected, UiStatusLabels.presence(this, selected)));
            if (shouldSync) {
                pushStatusToServer(status, getString(R.string.status_selected, UiStatusLabels.presence(this, selected)), true);
            }
        });
    }

    private void showStatusOptions(View anchor) {
        AppState state = AppState.get(this);
        PopupMenu options = new PopupMenu(this, anchor);
        options.getMenu().add(0, R.string.show_birthday_balloon, 0, R.string.show_birthday_balloon).setIcon(R.drawable.ic_birthday_balloon)
                .setCheckable(true).setChecked(state.isBirthdayBalloonEnabled());
        options.setOnMenuItemClickListener(item -> {
            boolean enabled = !item.isChecked();
            state.setBirthdayBalloonEnabled(enabled);
            state.save(this);
            pushStatusToServer(findViewById(R.id.screenStatus),
                    enabled ? getString(R.string.birthday_enabled) : getString(R.string.birthday_disabled), true);
            return true;
        });
        org.jimm.android.ui.PopupMenuIcons.show(options, anchor);
    }

    private void pushPrivateStatus(ListView list, TextView status, String label) {
        list.setEnabled(false);
        status.setText(R.string.ui_updating_server_privacy);
        new Thread(() -> {
            try {
                IcqGateway.get(this).changePrivateStatus(label);
                runOnUiThread(() -> {
                    android.widget.Toast.makeText(this, R.string.ui_server_privacy_confirmed, android.widget.Toast.LENGTH_SHORT).show();
                    finish();
                });
            } catch (Exception ex) {
                AppLogger.logError("PRIV", "Could not update private status", ex);
                runOnUiThread(() -> {
                    list.setEnabled(true);
                    status.setText(getString(R.string.privacy_update_error, UiErrors.describe(this, ex)));
                });
            }
        }, "privacy-status").start();
    }

    private int statusRequest;

    private void pushStatusToServer(TextView statusView, String success, boolean verifyStatus) {
        int request = ++statusRequest;
        new Thread(() -> {
            try {
                IcqGateway gateway = IcqGateway.get(this);
                if (gateway.isConnected()) {
                    gateway.refreshStatus(result -> runOnUiThread(() -> {
                        if (request == statusRequest && !isFinishing() && !isDestroyed()) {
                            statusView.setText(success + " · " + result.text(this));
                        }
                    }), verifyStatus);
                } else {
                    runOnUiThread(() -> {
                        if (request != statusRequest) return;
                        statusView.setText(success);
                        finish();
                    });
                }
            } catch (Exception ex) {
                AppLogger.logError("STATUS", "Failed to sync status to server", ex);
                runOnUiThread(() -> statusView.setText(getString(R.string.status_sync_error, UiErrors.describe(this, ex))));
            }
        }, "status-sync").start();
    }
}
