package org.jimm.android;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.state.AppState;

import java.util.List;

public class TemplatesActivity extends AppCompatActivity {
    private TextView status;
    private ListView list;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_list_screen);

        TextView title = findViewById(R.id.screenTitle);
        status = findViewById(R.id.screenStatus);
        list = findViewById(R.id.screenList);
        ImageButton backButton = findViewById(R.id.screenBackButton);
        ImageButton addButton = findViewById(R.id.screenAddButton);

        title.setText(R.string.ui_templates);
        backButton.setOnClickListener(v -> finish());
        addButton.setOnClickListener(v -> showAddTemplateDialog());
        refresh();

        list.setOnItemClickListener((p, v, pos, id) -> {
            List<String> templates = AppState.get(this).getTemplates();
            if (pos < 0 || pos >= templates.size()) {
                return;
            }
            status.setText(getString(R.string.template_selected, templates.get(pos)));
        });

        list.setOnItemLongClickListener((p, v, pos, id) -> {
            List<String> templates = AppState.get(this).getTemplates();
            if (pos < 0 || pos >= templates.size()) {
                return true;
            }
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.ui_delete_template)
                    .setMessage(R.string.ui_delete_selected_template)
                    .setPositiveButton(R.string.ui_delete, (d, w) -> {
                        AppState state = AppState.get(this);
                        state.removeTemplate(pos);
                        state.save(this);
                        refresh();
                    })
                    .setNegativeButton(R.string.ui_cancel, null)
                    .show();
            return true;
        });

        status.setOnClickListener(v -> showAddTemplateDialog());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        List<String> templates = AppState.get(this).getTemplates();
        if (templates.isEmpty()) {
            status.setText(R.string.ui_no_templates);
            list.setAdapter(new ArrayAdapter<>(this, R.layout.menu_list_item, R.id.menuItemText,
                    new String[]{getString(R.string.ui_no_templates)}));
            return;
        }
        status.setText(getString(R.string.template_total, templates.size()));
        list.setAdapter(new ArrayAdapter<>(this, R.layout.menu_list_item, R.id.menuItemText, templates));
    }

    private void showAddTemplateDialog() {
        EditText input = new EditText(this);
        input.setHint(R.string.ui_template_text);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_new_template)
                .setView(org.jimm.android.ui.FormFields.dialogContent(input))
                .setPositiveButton(R.string.ui_add, (d, w) -> {
                    String value = input.getText().toString().trim();
                    if (value.isEmpty()) {
                        return;
                    }
                    AppState state = AppState.get(this);
                    state.addTemplate(value);
                    state.save(this);
                    refresh();
                })
                .setNegativeButton(R.string.ui_cancel, null)
                .show();
    }
}

