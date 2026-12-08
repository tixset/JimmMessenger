package org.jimm.android;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import androidx.appcompat.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.state.AppState;

import java.util.List;

public class IgnoreListActivity extends AppCompatActivity {
    private ListView list;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_list_screen);

        TextView title = findViewById(R.id.screenTitle);
        title.setText(R.string.ui_ignore_list);
        list = findViewById(R.id.screenList);
        status = findViewById(R.id.screenStatus);
        findViewById(R.id.screenBackButton).setOnClickListener(v -> finish());
        findViewById(R.id.screenAddButton).setOnClickListener(v -> showAddDialog());
        list.setOnItemClickListener((parent, view, position, id) -> {
            String uin = (String) parent.getItemAtPosition(position);
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.ui_remove_from_ignore_list)
                    .setMessage(getString(R.string.ignore_stop, uin))
                    .setPositiveButton(R.string.ui_remove, (dialog, which) -> setIgnored(uin, false))
                    .setNegativeButton(R.string.ui_cancel, null)
                    .show();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        List<String> ignored = AppState.get(this).getIgnoreList();
        list.setAdapter(new ArrayAdapter<>(this, R.layout.menu_list_item, R.id.menuItemText, ignored));
        status.setText(ignored.isEmpty() ? getString(R.string.ignore_empty) : getString(R.string.ignore_total, ignored.size()));
    }

    private void showAddDialog() {
        EditText input = new EditText(this);
        input.setHint(R.string.ui_uin);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_add_to_ignore_list)
                .setView(org.jimm.android.ui.FormFields.dialogContent(input))
                .setPositiveButton(R.string.ui_add, null)
                .setNegativeButton(R.string.ui_cancel, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String uin = input.getText().toString().trim();
            if (!uin.matches("[0-9]{1,10}")) {
                input.setError(getString(R.string.valid_uin));
                return;
            }
            dialog.dismiss();
            setIgnored(uin, true);
        }));
        dialog.show();
    }

    private void setIgnored(String uin, boolean ignored) {
        new Thread(() -> {
            AppState.get(this).setIgnored(uin, ignored);
            runOnUiThread(this::refresh);
        }, "ignore-list-edit").start();
    }
}
