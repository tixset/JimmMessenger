package org.jimm.android;

import android.app.AlertDialog;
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

        title.setText("Templates");
        backButton.setOnClickListener(v -> finish());
        addButton.setOnClickListener(v -> showAddTemplateDialog());
        refresh();

        list.setOnItemClickListener((p, v, pos, id) -> {
            List<String> templates = AppState.get(this).getTemplates();
            if (pos < 0 || pos >= templates.size()) {
                return;
            }
            status.setText("Template: " + templates.get(pos));
        });

        list.setOnItemLongClickListener((p, v, pos, id) -> {
            List<String> templates = AppState.get(this).getTemplates();
            if (pos < 0 || pos >= templates.size()) {
                return true;
            }
            new AlertDialog.Builder(this)
                    .setTitle("Delete template")
                    .setMessage("Delete selected template?")
                    .setPositiveButton("Delete", (d, w) -> {
                        AppState state = AppState.get(this);
                        state.removeTemplate(pos);
                        state.save(this);
                        refresh();
                    })
                    .setNegativeButton("Cancel", null)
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
            status.setText("No templates");
            list.setAdapter(new ArrayAdapter<>(this, R.layout.menu_list_item, R.id.menuItemText,
                    new String[]{"No templates"}));
            return;
        }
        status.setText("Templates: " + templates.size());
        list.setAdapter(new ArrayAdapter<>(this, R.layout.menu_list_item, R.id.menuItemText, templates));
    }

    private void showAddTemplateDialog() {
        EditText input = new EditText(this);
        input.setHint("Template text");
        new AlertDialog.Builder(this)
                .setTitle("New template")
                .setView(input)
                .setPositiveButton("Add", (d, w) -> {
                    String value = input.getText().toString().trim();
                    if (value.isEmpty()) {
                        return;
                    }
                    AppState state = AppState.get(this);
                    state.addTemplate(value);
                    state.save(this);
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}

