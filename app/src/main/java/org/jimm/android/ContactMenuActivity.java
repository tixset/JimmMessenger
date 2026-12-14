package org.jimm.android;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.Contact;
import org.jimm.android.model.MenuEntry;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.jimm.android.state.AppState.ContactGroup;
import org.jimm.android.ui.MenuEntryAdapter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class ContactMenuActivity extends AppCompatActivity {
    private static final String EXTRA_UIN = "contact_uin";

    private String uin;
    private String fileAccount;
    private final androidx.activity.result.ActivityResultLauncher<String[]> filePicker =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                    this::sendSelectedFile);
    private ListView menu;
    private TextView title;
    private TextView status;

    private record Action(MenuEntry entry, Runnable callback) {
        Action(String title, int icon, Runnable callback) {
            this(new MenuEntry(title, 0, icon), callback);
        }
    }

    static Intent intentFor(Context context, String uin) {
        return new Intent(context, ContactMenuActivity.class).putExtra(EXTRA_UIN, uin);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_list_screen);
        uin = getIntent().getStringExtra(EXTRA_UIN);
        if (savedInstanceState != null) fileAccount = savedInstanceState.getString("file_account");
        menu = findViewById(R.id.screenList);
        title = findViewById(R.id.screenTitle);
        status = findViewById(R.id.screenStatus);
        findViewById(R.id.screenBackButton).setOnClickListener(v -> finish());
        status.setText(uin == null ? "" : getString(R.string.profile_uin, uin));
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderMenu();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("file_account", fileAccount);
    }

    private String activeAccount() {
        return androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
                .getString("acc_uin", "").trim();
    }

    private void pickFile() {
        fileAccount = AccountStore.profile(this);
        filePicker.launch(new String[]{"*/*"});
    }

    private void sendSelectedFile(android.net.Uri file) {
        String account = fileAccount;
        fileAccount = null;
        if (file == null || account == null || account.isEmpty() || !account.equals(AccountStore.profile(this))) return;
        Contact contact = AppState.get(this).findContact(uin);
        if (contact == null) {
            toast(getString(R.string.ui_contact_not_found));
            return;
        }
        AttachmentPreview.show(this, activeAccount(), contact, java.util.Arrays.asList(file), details -> {
            if (!account.equals(AccountStore.profile(this))) return;
            org.jimm.android.net.FileTransfers.enqueue(this, account, contact, file, details.get(0).name());
            startActivity(new Intent(this, FileTransfersActivity.class));
        });
    }

    private void renderMenu() {
        if (isFinishing() || isDestroyed()) return;
        AppState state = AppState.get(this);
        Contact contact = uin == null ? null : state.findContact(uin);
        if (contact == null) {
            finish();
            return;
        }

        title.setText(contact.getName());
        List<Action> actions = new ArrayList<>();
        actions.add(new Action(getString(R.string.ui_send_message), R.drawable.ic_menu_messages, this::openChat));
        boolean group = org.jimm.android.net.GroupChats.active(this).contains(uin);
        if (group) {
            actions.add(new Action(getString(R.string.group_manage), R.drawable.ic_menu_settings, () ->
                    startActivity(GroupChatActivity.managementIntent(this, uin))));
        } else {
            actions.add(new Action(getString(R.string.ui_send_file), R.drawable.ic_send_file, this::pickFile));
        }
        actions.add(new Action(MenuEntry.separator(), null));
        actions.add(new Action(getString(group ? R.string.group_info : R.string.ui_user_details), R.drawable.ic_menu_user_profile,
                () -> startActivity(UserInfoActivity.intentFor(this, uin))));
        actions.add(new Action(getString(R.string.ui_copy_uin_to_clipboard), R.drawable.ic_contact_copy, this::copyUin));
        actions.add(new Action(MenuEntry.separator(), null));
        actions.add(new Action(getString(R.string.ui_add_to_private_list), R.drawable.ic_private, () ->
                PrivateListsActivity.chooseList(this, rule -> runGatewayAction(
                        () -> IcqGateway.get(this).setPrivacyRule(uin, rule, true),
                        getString(R.string.contact_list_added, org.jimm.android.ui.UiStatusLabels.rule(this, rule)), getString(R.string.contact_list_add_failed)))));
        boolean ignored = state.isIgnored(uin);
        actions.add(new Action(ignored ? getString(R.string.ui_remove_from_ignore_list) : getString(R.string.ui_add_to_ignore_list),
                R.drawable.ic_ignore, () -> runGatewayAction(
                        () -> state.setIgnored(uin, !ignored),
                        ignored ? getString(R.string.contact_removed_ignore) : getString(R.string.contact_added_ignore),
                        getString(R.string.contact_ignore_failed))));
        actions.add(new Action(MenuEntry.separator(), null));
        actions.add(new Action(getString(R.string.ui_remove_myself_from_user_s_contact_list), R.drawable.ic_menu_exit,
                () -> showRemoveMyself(contact, false)));
        actions.add(new Action(MenuEntry.separator(), null));
        if (!IcqGateway.hasReceivedAuthorization(this, contact)) {
            boolean pending = IcqGateway.hasPendingOutgoingAuthorization(this, uin);
            actions.add(new Action(getString(pending ? R.string.auth_outgoing_pending : R.string.auth_request),
                    pending ? R.drawable.ic_chat_clock : R.drawable.ic_menu_password,
                    () -> {
                        if (IcqGateway.hasPendingOutgoingAuthorization(this, uin)) {
                            new MaterialAlertDialogBuilder(this).setTitle(R.string.auth_outgoing_pending)
                                    .setMessage(R.string.auth_outgoing_pending_summary)
                                    .setPositiveButton(android.R.string.ok, null)
                                    .setNeutralButton(R.string.auth_resend_request,
                                            (d, w) -> showAuthorizationForm(contact, false)).show();
                        } else showAuthorizationForm(contact, false);
                    }));
        }
        if (IcqGateway.hasGrantedAuthorization(this, contact.getUin())) {
            actions.add(new Action(getString(R.string.auth_revoke), R.drawable.ic_menu_exit,
                    () -> showRemoveMyself(contact, true)));
        } else {
            actions.add(new Action(getString(R.string.auth_allow_add), R.drawable.ic_contact_allow,
                    () -> showAuthorizationForm(contact, true)));
        }
        actions.add(new Action(MenuEntry.separator(), null));
        actions.add(new Action(getString(R.string.ui_move_to_group), R.drawable.ic_contact_groups_enabled,
                () -> showMoveContactMenu(contact)));
        if (!group) actions.add(new Action(getString(R.string.ui_rename_contact), R.drawable.ic_contact_edit,
                () -> showRename(contact)));
        actions.add(new Action(MenuEntry.separator(), null));
        actions.add(new Action(getString(R.string.ui_delete_contact), R.drawable.ic_contact_delete, () -> showDelete(contact)));

        List<MenuEntry> entries = new ArrayList<>();
        for (Action action : actions) {
            entries.add(action.entry());
        }
        menu.setAdapter(new MenuEntryAdapter(this, entries, true));
        menu.setOnItemClickListener((parent, view, position, id) -> {
            Runnable action = actions.get(position).callback();
            if (action != null) action.run();
        });
    }

    private void openChat() {
        Intent intent = new Intent(this, ChatActivity.class);
        intent.putExtra(ChatActivity.EXTRA_CONTACT_UIN, uin);
        startActivity(intent);
    }

    private void copyUin() {
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("uin", uin));
            toast(getString(R.string.contact_uin_copied));
        }
    }

    private void showRename(Contact contact) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(contact.getName());
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_rename_contact)
                .setView(org.jimm.android.ui.FormFields.dialogContent(input))
                .setPositiveButton(R.string.ui_save, (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    runGatewayAction(() -> {
                        if (org.jimm.android.net.GroupChats.active(this).contains(contact.getUin())) {
                            throw new java.io.IOException("Group names can only be changed in group management");
                        }
                        IcqGateway gateway = IcqGateway.get(this);
                        if (gateway.isConnected()) {
                            gateway.renameContactOnServer(contact, name);
                        } else {
                            contact.setName(name);
                        }
                        AppState.get(this).save(this);
                        AppLogger.log("ROSTER", "Renamed contact " + uin);
                    }, getString(R.string.contact_renamed), getString(R.string.contact_rename_failed));
                })
                .setNegativeButton(R.string.ui_cancel, null)
                .show();
    }

    private void showRemoveMyself(Contact contact, boolean revoke) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(revoke ? R.string.auth_revoke : R.string.ui_remove_myself_from_user_s_contact_list)
                .setMessage(revoke ? getString(R.string.auth_revoke_confirm, contact.getUin())
                        : getString(R.string.contact_remove_self_confirm, contact.getName()))
                .setPositiveButton(R.string.ui_remove, (dialog, which) -> new Thread(() -> {
                    try {
                        IcqGateway.get(this).removeMyselfFromContactList(uin, result -> runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed()) {
                                toast(result.text(this));
                                renderMenu();
                            }
                        }));
                    } catch (IOException ex) {
                        runOnUiThread(() -> toast(getString(R.string.contact_remove_self_error, UiErrors.describe(this, ex))));
                    }
                }, "ssi-remove-me").start())
                .setNegativeButton(R.string.ui_cancel, null)
                .show();
    }

    private void showDelete(Contact contact) {
        String scope = AppState.get(this).historyScope();
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_delete_contact)
                .setMessage(getString(R.string.contact_delete_with_history, contact.getName()))
                .setPositiveButton(R.string.ui_delete, (dialog, which) -> runGatewayAction(() -> {
                    IcqGateway gateway = IcqGateway.get(this);
                    synchronized (gateway) {
                        AppState state = AppState.get(this);
                        if (!scope.equals(state.historyScope())) throw new IOException("Active account has changed");
                        if (gateway.isConnected()) gateway.deleteContactFromServer(contact);
                        synchronized (state) {
                            state.clearMessagesFor(uin);
                            state.removeContact(uin);
                            state.save(this);
                        }
                        IcqGateway.clearMessageNotification(this, uin);
                    }
                    AppLogger.log("ROSTER", "Deleted contact " + uin);
                }, getString(R.string.contact_deleted), getString(R.string.contact_delete_failed)))
                .setNegativeButton(R.string.ui_cancel, null)
                .show();
    }

    private void showMoveContactMenu(Contact contact) {
        List<ContactGroup> groups = AppState.get(this).getContactGroups();
        if (contact.getServerItemId() > 0) {
            groups.removeIf(group -> group.id() == contact.getServerGroupId());
        }
        if (groups.isEmpty()) {
            toast(getString(R.string.contact_add_group_first));
            return;
        }
        List<MenuEntry> entries = new ArrayList<>();
        for (ContactGroup group : groups) {
            entries.add(new MenuEntry(group.name(), 0, R.drawable.ic_contact_group_closed));
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_move_to_group)
                .setAdapter(new MenuEntryAdapter(this, entries, true), (dialog, which) -> runGatewayAction(
                        () -> IcqGateway.get(this).moveContactToGroup(contact.getUin(), groups.get(which).id()),
                        getString(R.string.contact_moved), getString(R.string.contact_move_failed)))
                .show();
    }

    private void showAuthorizationForm(Contact contact, boolean futureGrant) {
        EditText reason = new EditText(this);
        reason.setHint(R.string.auth_reason);
        new MaterialAlertDialogBuilder(this)
                .setTitle(futureGrant ? R.string.auth_allow_add : R.string.auth_request)
                .setView(org.jimm.android.ui.FormFields.dialogContent(reason))
                .setPositiveButton(R.string.auth_send, (dialog, which) -> {
                    String text = reason.getText().toString().trim();
                    runGatewayAction(() -> {
                        IcqGateway gateway = IcqGateway.get(this);
                        if (futureGrant) {
                            gateway.grantFutureAuthorization(contact.getUin(), text);
                        } else {
                            gateway.requestAuthorization(contact.getUin(), text);
                        }
                    }, getString(futureGrant ? R.string.auth_future_sent : R.string.auth_request_sent),
                            getString(R.string.auth_send_failed));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void runGatewayAction(GatewayAction action, String success, String failure) {
        menu.setEnabled(false);
        new Thread(() -> {
            String result;
            try {
                action.run();
                result = success;
            } catch (Exception ex) {
                AppLogger.logError("ROSTER", "Contact operation failed for " + uin, ex);
                result = failure + ": " + UiErrors.describe(this, ex);
            }
            String message = result;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                menu.setEnabled(true);
                toast(message);
                renderMenu();
            });
        }, "contact-action").start();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private interface GatewayAction {
        void run() throws Exception;
    }
}
