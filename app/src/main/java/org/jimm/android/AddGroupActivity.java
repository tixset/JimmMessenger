package org.jimm.android;

import android.os.Bundle;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.net.IcqGateway;

import java.io.IOException;

public final class AddGroupActivity extends AppCompatActivity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_settings);
        ((TextView) findViewById(R.id.settingsTitle)).setText(R.string.ui_add_group);
        findViewById(R.id.settingsBackButton).setOnClickListener(v -> finish());
        FrameLayout container = findViewById(R.id.settings_container);
        getLayoutInflater().inflate(R.layout.form_add_group, container);
        TextInputLayout field = findViewById(R.id.groupNameField);
        TextInputEditText input = findViewById(R.id.groupNameInput);
        Button add = findViewById(R.id.createGroupButton);
        add.setOnClickListener(v -> {
            String name = input.getText() == null ? "" : input.getText().toString().trim();
            if (name.isEmpty()) {
                field.setError(getString(R.string.group_name_required));
                input.requestFocus();
                return;
            }
            field.setError(null);
            input.setEnabled(false);
            add.setEnabled(false);
            new Thread(() -> {
                try {
                    IcqGateway.get(this).createContactGroup(name);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        Toast.makeText(this, R.string.ui_group_added, Toast.LENGTH_SHORT).show();
                        finish();
                    });
                } catch (IOException ex) {
                    AppLogger.logError("ROSTER", "Could not add group", ex);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        input.setEnabled(true);
                        add.setEnabled(true);
                        field.setError(UiErrors.describe(this, ex));
                    });
                }
            }, "add-contact-group").start();
        });
        input.setOnEditorActionListener((view, action, event) ->
                action == EditorInfo.IME_ACTION_DONE && add.isEnabled() && add.performClick());
    }
}
