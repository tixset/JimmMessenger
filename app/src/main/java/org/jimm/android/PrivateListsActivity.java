package org.jimm.android;

import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;

import java.util.List;

public class PrivateListsActivity extends AppCompatActivity {
    private static final int MODE_VISIBLE = 0;
    private static final int MODE_INVISIBLE = 1;
    private static final int MODE_IGNORE = 2;

    private TextView title;
    private TextView status;
    private ListView list;
    private int mode = MODE_VISIBLE;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_list_screen);

        title = findViewById(R.id.screenTitle);
        status = findViewById(R.id.screenStatus);
        list = findViewById(R.id.screenList);
        ImageButton backButton = findViewById(R.id.screenBackButton);
        ImageButton addButton = findViewById(R.id.screenAddButton);

        backButton.setOnClickListener(v -> finish());
        addButton.setOnClickListener(v -> showAddDialog());

        status.setOnClickListener(v -> showCategoryDialog());
        list.setOnItemClickListener((p, v, pos, id) -> showAddDialog());
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            List<String> current = getCurrentList();
            if (pos < 0 || pos >= current.size()) {
                return true;
            }
            String uin = current.get(pos);
            new AlertDialog.Builder(this)
                    .setTitle("Remove from list")
                    .setMessage("Remove " + uin + "?")
                    .setPositiveButton("Remove", (d, w) -> {
                        AppState state = AppState.get(this);
                        if (mode == MODE_VISIBLE) {
                            state.removeFromVisible(uin);
                        } else if (mode == MODE_INVISIBLE) {
                            state.removeFromInvisible(uin);
                        } else {
                            state.removeFromIgnore(uin);
                        }
                        state.save(this);
                        refresh();
                        syncPrivacyRule(uin, false);
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            return true;
        });

        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        title.setText("Private lists");
        String modeTitle = getModeTitle();
        List<String> items = getCurrentList();
        if (items.isEmpty()) {
            list.setAdapter(new ArrayAdapter<>(this, R.layout.menu_list_item, R.id.menuItemText,
                    new String[]{"No UINs in " + modeTitle}));
        } else {
            list.setAdapter(new ArrayAdapter<>(this, R.layout.menu_list_item, R.id.menuItemText, items));
        }
        status.setText(modeTitle + " | count: " + items.size() + " (tap status: switch list)");
    }

    private List<String> getCurrentList() {
        AppState state = AppState.get(this);
        if (mode == MODE_VISIBLE) {
            return state.getVisibleList();
        }
        if (mode == MODE_INVISIBLE) {
            return state.getInvisibleList();
        }
        return state.getIgnoreList();
    }

    private String getModeTitle() {
        if (mode == MODE_VISIBLE) {
            return "Visible list";
        }
        if (mode == MODE_INVISIBLE) {
            return "Invisible list";
        }
        return "Ignore list";
    }

    private void showCategoryDialog() {
        String[] items = {"Visible list", "Invisible list", "Ignore list"};
        new AlertDialog.Builder(this)
                .setTitle("Select list")
                .setItems(items, (d, which) -> {
                    mode = which;
                    refresh();
                })
                .show();
    }

    private void showAddDialog() {
        EditText input = new EditText(this);
        input.setHint("UIN");
        new AlertDialog.Builder(this)
                .setTitle("Add to " + getModeTitle())
                .setView(input)
                .setPositiveButton("Add", (d, w) -> {
                    String uin = input.getText().toString().trim();
                    if (uin.isEmpty()) {
                        return;
                    }
                    AppState state = AppState.get(this);
                    if (mode == MODE_VISIBLE) {
                        state.addToVisible(uin);
                    } else if (mode == MODE_INVISIBLE) {
                        state.addToInvisible(uin);
                    } else {
                        state.addToIgnore(uin);
                    }
                    state.save(this);
                    refresh();
                    syncPrivacyRule(uin, true);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void syncPrivacyRule(String uin, boolean add) {
        new Thread(() -> {
            try {
                IcqGateway gateway = IcqGateway.get(this);
                if (!gateway.isConnected()) {
                    return;
                }
                gateway.setPrivacyRule(uin, getPrivacyTypeForMode(), add);
                runOnUiThread(() -> status.setText((add ? "Added" : "Removed") + " in server " + getModeTitle()));
            } catch (Exception ex) {
                AppLogger.logError("PRIV", "Failed to sync privacy rule for " + uin, ex);
                runOnUiThread(() -> status.setText("Local update only: " + ex.getMessage()));
            }
        }, "privacy-sync").start();
    }

    private int getPrivacyTypeForMode() {
        if (mode == MODE_VISIBLE) {
            return 0x0002;
        }
        if (mode == MODE_INVISIBLE) {
            return 0x0003;
        }
        return 0x000E;
    }
}
