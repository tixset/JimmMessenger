package org.jimm.android;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.content.Context;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;

final class AddRosterContact {
    private AddRosterContact() { }

    static boolean canAdd(Context context, String account, String uin) {
        if (account == null || account.isEmpty() || uin == null || !uin.matches("[0-9]{1,10}")
                || account.equals(uin) || !account.equals(PreferenceManager.getDefaultSharedPreferences(context)
                .getString("acc_uin", "").trim())) return false;
        var state = AppState.get(context);
        var contact = state.findContact(uin);
        return contact == null || contact.getServerItemId() == 0;
    }

    static void offer(AppCompatActivity activity, String account, String uin, Runnable refresh) {
        if (!canAdd(activity, account, uin)) return;
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.ui_add_contact)
                .setMessage(activity.getString(R.string.auth_add_contact_explanation, uin))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.ui_add, (dialog, button) -> new Thread(() -> {
                    String result;
                    try {
                        IcqGateway.get(activity).addConversationContact(account, uin);
                        result = activity.getString(R.string.search_added_contact, uin);
                    } catch (java.io.IOException ex) {
                        org.jimm.android.logging.AppLogger.logWarn("ROSTER", "Could not add conversation contact", ex);
                        result = activity.getString(R.string.search_add_error, UiErrors.describe(activity, ex));
                    }
                    String feedback = result;
                    activity.runOnUiThread(() -> {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        refresh.run();
                        Toast.makeText(activity, feedback, Toast.LENGTH_LONG).show();
                    });
                }, "add-conversation-contact").start())
                .show();
    }
}
