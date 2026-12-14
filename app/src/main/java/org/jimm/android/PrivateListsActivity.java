package org.jimm.android;

import org.jimm.android.ui.MenuEntryAdapter;
import org.jimm.android.model.MenuEntry;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.jimm.android.ui.UiStatusLabels;

import androidx.appcompat.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.jimm.legacy.protocol.SsiPrivacy.Rule;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class PrivateListsActivity extends AppCompatActivity {
    private ListView list;
    private TextView status;
    private ListedPeers peers;

    private record Row(Rule rule, String uin, String text) {
        @Override
        public String toString() {
            return text;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_list_screen);
        peers = new ListedPeers(this, this::refresh);

        TextView title = findViewById(R.id.screenTitle);
        title.setText(R.string.ui_private_lists);
        status = findViewById(R.id.screenStatus);
        list = findViewById(R.id.screenList);
        ImageButton back = findViewById(R.id.screenBackButton);
        ImageButton add = findViewById(R.id.screenAddButton);
        back.setOnClickListener(v -> finish());
        add.setOnClickListener(v -> chooseList(this, this::showAddDialog));

        list.setOnItemClickListener((parent, view, position, id) ->
                showActions((Row) parent.getItemAtPosition(position)));
        list.setOnItemLongClickListener((parent, view, position, id) ->
                showActions((Row) parent.getItemAtPosition(position)));
    }

    private boolean showActions(Row row) {
        if (row.uin() == null) return false;
        peers.showMenu(row.uin(), () -> new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.label_remove_from_1_s, UiStatusLabels.rule(this, row.rule())))
                .setMessage(getString(R.string.privacy_remove_uin, peers.label(row.uin())))
                .setPositiveButton(R.string.ui_remove, (dialog, which) -> editRule(row.rule(), row.uin(), false))
                .setNegativeButton(R.string.ui_cancel, null)
                .show());
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        AppState state = AppState.get(this);
        List<String> visible = state.getVisibleList();
        List<String> invisible = state.getInvisibleList();
        List<Row> rows = new ArrayList<>();
        addListRows(rows, Rule.VISIBLE, visible);
        addListRows(rows, Rule.INVISIBLE, invisible);
        peers.resolve(visible);
        peers.resolve(invisible);
        int first = list.getFirstVisiblePosition();
        list.setAdapter(new ArrayAdapter<Row>(this, R.layout.menu_list_item, R.id.menuItemText, rows) {
            @Override
            public boolean areAllItemsEnabled() {
                return false;
            }

            @Override
            public boolean isEnabled(int position) {
                return rows.get(position).uin() != null;
            }

            @Override
            public android.view.View getView(int position, android.view.View view, android.view.ViewGroup parent) {
                android.view.View row = super.getView(position, view, parent);
                TextView text = row.findViewById(R.id.menuItemText);
                text.setTypeface(null, isEnabled(position)
                        ? android.graphics.Typeface.NORMAL : android.graphics.Typeface.BOLD);
                return row;
            }
        });
        list.setSelection(first);
        status.setText(getString(R.string.privacy_counts, visible.size(), invisible.size()));
    }

    private void addListRows(List<Row> rows, Rule rule, List<String> members) {
        rows.add(new Row(rule, null, UiStatusLabels.rule(this, rule) + " (" + members.size() + ")"));
        for (String uin : members) {
            rows.add(new Row(rule, uin, peers.label(uin)));
        }
    }

    static void chooseList(AppCompatActivity activity, Consumer<Rule> onSelected) {
        Rule[] choices = {Rule.VISIBLE, Rule.INVISIBLE};
        List<MenuEntry> entries = java.util.Arrays.asList(
                new MenuEntry(UiStatusLabels.rule(activity, Rule.VISIBLE), 0, R.drawable.ic_contacts_offline_visible),
                new MenuEntry(UiStatusLabels.rule(activity, Rule.INVISIBLE), 0, R.drawable.ic_contacts_offline_hidden));
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.ui_add_to_private_list)
                .setAdapter(new MenuEntryAdapter(activity, entries, true),
                        (dialog, which) -> onSelected.accept(choices[which]))
                .show();
    }

    private void showAddDialog(Rule rule) {
        EditText uinInput = new EditText(this);
        uinInput.setSingleLine(true);
        uinInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        uinInput.setHint(R.string.ui_uin);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.label_add_to_1_s, UiStatusLabels.rule(this, rule)))
                .setView(org.jimm.android.ui.FormFields.dialogContent(uinInput))
                .setPositiveButton(R.string.ui_add, null)
                .setNegativeButton(R.string.ui_cancel, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String uin = uinInput.getText().toString().trim();
            if (!uin.matches("[0-9]{1,10}")) {
                uinInput.setError(getString(R.string.valid_uin));
                return;
            }
            dialog.dismiss();
            editRule(rule, uin, true);
        }));
        dialog.show();
    }

    private void editRule(Rule rule, String uin, boolean add) {
        new Thread(() -> {
            try {
                IcqGateway.get(this).setPrivacyRule(uin, rule, add);
                runOnUiThread(this::refresh);
            } catch (Exception ex) {
                AppLogger.logError("PRIV", "Could not update " + rule.label(), ex);
                runOnUiThread(() -> Toast.makeText(this, getString(R.string.list_update_failed) + " · " + UiErrors.describe(this, ex),
                        Toast.LENGTH_LONG).show());
            }
        }, "privacy-list-edit").start();
    }
}
