package org.jimm.android.ui;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.content.Context;
import android.text.InputType;
import android.widget.EditText;
import org.jimm.android.R;

import androidx.appcompat.app.AlertDialog;

import org.jimm.android.state.AppState;
import org.jimm.legacy.protocol.IcqPresence;
import org.jimm.legacy.protocol.QipXStatus;

import java.nio.charset.StandardCharsets;

public final class OwnXStatusDialog {
    private OwnXStatusDialog() {}

    public static void select(Context context, String name, Runnable onSaved) {
        AppState state = AppState.get(context);
        if (QipXStatus.fromName(name) == QipXStatus.NONE) {
            state.setXStatus("None");
            state.setOwnXStatusText("");
            state.save(context);
            onSaved.run();
            return;
        }

        EditText text = new EditText(context);
        text.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        text.setHint(R.string.ui_extended_status_text_optional);
        text.setMinLines(2);
        text.setText(state.getOwnXStatusText());

        AlertDialog dialog = new MaterialAlertDialogBuilder(context)
                .setTitle(UiStatusLabels.extended(context, name))
                .setView(org.jimm.android.ui.FormFields.dialogContent(text))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.ui_save, null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String message = text.getText().toString().trim();
            if (message.getBytes(StandardCharsets.UTF_8).length > IcqPresence.MAX_STATUS_TEXT_BYTES) {
                text.setError(context.getString(R.string.status_text_limit));
                return;
            }
            state.setXStatus(name);
            state.setOwnXStatusText(message);
            state.save(context);
            dialog.dismiss();
            onSaved.run();
        });
    }
}
