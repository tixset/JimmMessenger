package org.jimm.android;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import androidx.appcompat.widget.ListPopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.ChatMessage;
import org.jimm.android.model.Contact;
import org.jimm.android.model.MenuEntry;
import org.jimm.android.ui.MenuEntryAdapter;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.net.FileTransfers;
import org.jimm.android.net.PendingFileOffer;
import org.jimm.android.state.AppState;
import org.jimm.android.state.ConnectionState;
import android.text.TextWatcher;
import android.text.Editable;
import androidx.preference.PreferenceManager;
import org.jimm.android.ui.ChatMessageAdapter;
import org.jimm.android.ui.ChatBackground;
import org.jimm.android.ui.PixelArt;
import org.jimm.android.ui.StatusSpriteProvider;
import org.jimm.android.ui.UiStatusLabels;
import org.jimm.android.ui.XStatusSpriteProvider;

import java.util.List;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class ChatActivity extends AppCompatActivity implements IcqGateway.FileOfferDelegate {
    public static final String EXTRA_CONTACT_UIN = "contact_uin";
    public static final String EXTRA_MESSAGE_ID = "message_id";
    public static final String EXTRA_HISTORY_SCOPE = "history_scope";

    private String contactUin;
    private TextView chatStatus;
    private Button authorizationButton;
    private Button addContactButton;
    private boolean sendingAuthorizationReply;
    private ListView chatList;
    private EditText chatInput;
    private android.content.SharedPreferences drafts;
    private String draftKey;
    private String draftOwner;
    private long localDataRevision;
    private boolean sendingMessage;
    private boolean observingContactStatus;
    private final IcqGateway.ContactStatusDelegate contactStatusChanged = uin -> {
        if (uin.isEmpty() || uin.equals(contactUin)) {
            runOnUiThread(() -> {
                if (observingContactStatus) refreshChatHeader();
            });
        }
    };
    private final Runnable connectionChanged = this::refreshChatHeader;
    private List<ChatMessage> currentMessages;
    private static final int PAGE_SIZE = 50;
    private int visibleMessages = PAGE_SIZE;
    private Button olderMessages;
    private String anchorId;
    private String anchorScope;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        contactUin = getIntent().getStringExtra(EXTRA_CONTACT_UIN);
        if (contactUin == null) {
            contactUin = "";
        }

        anchorScope = getIntent().getStringExtra(EXTRA_HISTORY_SCOPE);
        anchorId = savedInstanceState == null ? getIntent().getStringExtra(EXTRA_MESSAGE_ID)
                : savedInstanceState.getString(EXTRA_MESSAGE_ID);

        chatStatus = findViewById(R.id.chatStatus);
        authorizationButton = findViewById(R.id.chatAuthorizationButton);
        authorizationButton.setOnClickListener(v -> showAuthorizationRequest());
        addContactButton = findViewById(R.id.chatAddContactButton);
        addContactButton.setOnClickListener(v ->
                AddRosterContact.offer(this, draftOwner, contactUin, this::refreshMessages));
        chatList = findViewById(R.id.chatList);
        olderMessages = new Button(this);
        olderMessages.setText(R.string.ui_load_older_messages);
        chatList.addHeaderView(olderMessages, null, false);
        olderMessages.setOnClickListener(v -> {
            if (anchorId != null) {
                anchorId = null;
                chatList.setTranscriptMode(ListView.TRANSCRIPT_MODE_ALWAYS_SCROLL);
                refreshMessages();
                chatList.setSelection(currentMessages.size());
                return;
            }
            int before = currentMessages.size();
            visibleMessages += PAGE_SIZE;
            refreshMessages();
            chatList.setSelection(currentMessages.size() - before + 1);
        });
        chatInput = findViewById(R.id.chatInput);
        chatInput.setSaveEnabled(false);
        var prefs = PreferenceManager.getDefaultSharedPreferences(this);
        draftOwner = prefs.getString("acc_uin", "").trim();
        localDataRevision = AccountStore.localDataRevision(this, draftOwner);
        if (!draftOwner.isEmpty() && !contactUin.isEmpty()) {
            ConnectionSettings settings = null;
            try {
                settings = ConnectionSettings.read(prefs);
            } catch (IllegalArgumentException ignored) {
                // Keep drafts available while connection settings are incomplete.
            }
            String server = settings == null ? "" : settings.server() + ":" + settings.port();
            draftKey = draftOwner + "/" + server + "/" + contactUin;
            drafts = getSharedPreferences("chat_drafts", MODE_PRIVATE);
            chatInput.setText(drafts.getString(draftKey, ""));
            chatInput.setSelection(chatInput.length());
            chatInput.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    var edit = drafts.edit();
                    if (s.length() == 0) edit.remove(draftKey);
                    else edit.putString(draftKey, s.toString());
                    edit.apply();
                }
                @Override public void afterTextChanged(Editable s) {}
            });
        }
        ImageButton backButton = findViewById(R.id.chatBackButton);
        ImageButton sendButton = findViewById(R.id.chatSendButton);
        ImageButton chatMenuButton = findViewById(R.id.chatMenuButton);

        AppState state = AppState.get(this);
        if (backButton != null) {
            backButton.setOnClickListener(v -> finish());
        }
        findViewById(R.id.chatSmilesButton).setOnClickListener(v ->
                org.jimm.android.ui.ChatSmiles.get(this).showPicker(this, token -> {
                    int start = Math.max(0, chatInput.getSelectionStart());
                    int end = Math.max(0, chatInput.getSelectionEnd());
                    chatInput.getText().replace(Math.min(start, end), Math.max(start, end), token);
                }));
        if (sendButton != null) {
            sendButton.setOnClickListener(v -> sendMessage());
            sendButton.setOnLongClickListener(v -> {
                showInputContextMenu(v);
                return true;
            });
        }
        if (chatMenuButton != null) {
            chatMenuButton.setOnClickListener(v -> showChatContextMenu(v));
        }
        if (chatList != null) {
            chatList.setOnItemLongClickListener((parent, view, position, id) -> {
                if (currentMessages == null || position < 1 || position > currentMessages.size()) {
                    return false;
                }
                showMessageContextMenu(currentMessages.get(position - 1));
                return true;
            });
        }

        state.markContactMessagesRead(contactUin);
        state.save(this);
        IcqGateway.clearMessageNotification(this, contactUin);
        refreshMessages();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!draftOwner.equals(PreferenceManager.getDefaultSharedPreferences(this)
                .getString("acc_uin", "").trim())) {
            finish();
            return;
        }
        long revision = AccountStore.localDataRevision(this, draftOwner);
        if (localDataRevision != revision) {
            localDataRevision = revision;
            chatInput.setText(drafts == null ? "" : drafts.getString(draftKey, ""));
            anchorId = null;
        }
        ChatBackground.apply(findViewById(R.id.chatScreen));
        ChatNotifications.showChat(this, draftOwner, contactUin);
        observingContactStatus = true;
        IcqGateway.setContactStatusDelegate(contactStatusChanged);
        ConnectionState.observe(connectionChanged);
        connectionChanged.run();
        IcqGateway.clearMessageNotification(this, contactUin);
        IcqGateway.setIncomingMessageDelegate(uin -> {
            if (contactUin.equals(uin)) {
                runOnUiThread(this::refreshMessages);
            }
        });
        IcqGateway.registerFileOfferDelegate(this);
        refreshMessages();
    }

    @Override
    protected void onPause() {
        observingContactStatus = false;
        if (IcqGateway.peekContactStatusDelegate() == contactStatusChanged) {
            IcqGateway.setContactStatusDelegate(null);
        }
        ChatNotifications.hideChat(this);
        ConnectionState.remove(connectionChanged);
        super.onPause();
        IcqGateway.setIncomingMessageDelegate(null);
        IcqGateway.unregisterFileOfferDelegate(this);
    }

    @Override
    public void onFileOffer(PendingFileOffer offer) {
        runOnUiThread(() -> ReceiveFileActivity.showOffer(this, offer));
    }

    private record ChatAction(MenuEntry entry, Runnable action) {
        ChatAction(String label, int icon, Runnable action) {
            this(new MenuEntry(label, 0, icon), action);
        }

        static ChatAction separator() { return new ChatAction(MenuEntry.separator(), null); }
    }

    private void showInputContextMenu(View anchor) {
        showChatActions(anchor, List.of(
                new ChatAction(getString(R.string.ui_templates), R.drawable.ic_templates, this::insertTemplate),
                new ChatAction(getString(R.string.ui_send_file), R.drawable.ic_send_file, this::sendFileDirect)
        ));
    }

    private void showChatContextMenu(View anchor) {
        boolean muted = ChatNotifications.isMuted(this, draftOwner, contactUin);
        showChatActions(anchor, List.of(
                new ChatAction(getString(R.string.ui_user_details), R.drawable.ic_menu_user_profile, this::showUserDetails),
                ChatAction.separator(),
                new ChatAction(getString(R.string.ui_copy_uin_to_clipboard), R.drawable.ic_contact_copy, this::copyContactUin),
                ChatAction.separator(),
                new ChatAction(getString(R.string.ui_send_file), R.drawable.ic_send_file, this::sendFileDirect),
                new ChatAction(getString(R.string.dialog_files), R.drawable.ic_chat_files, () ->
                        startActivity(new Intent(this, FileTransfersActivity.class)
                                .putExtra(FileTransfersActivity.EXTRA_PEER, contactUin))),
                new ChatAction(getString(R.string.ui_search_messages), R.drawable.ic_menu_search_user, this::searchHistory),
                ChatAction.separator(),
                new ChatAction(getString(muted ? R.string.chat_enable_notifications : R.string.chat_mute_notifications),
                        R.drawable.ic_notification, () -> toggleChatNotifications(muted)),
                ChatAction.separator(),
                new ChatAction(getString(R.string.chat_textures_menu), R.drawable.ic_menu_settings, this::chooseChatTexture),
                new ChatAction(getString(R.string.ui_history_retention), R.drawable.ic_chat_clock, this::chooseHistoryRetention),
                ChatAction.separator(),
                new ChatAction(getString(R.string.ui_save_dialog_as), R.drawable.ic_chat_save, this::saveDialogAs),
                ChatAction.separator(),
                new ChatAction(getString(R.string.ui_clear_dialog), R.drawable.ic_contact_delete, this::clearChat)
        ));
    }

    private void copyContactUin() {
        copyText("uin", contactUin, R.string.contact_uin_copied);
    }

    private void chooseChatTexture() {
        var preferences = PreferenceManager.getDefaultSharedPreferences(this);
        String[] values = getResources().getStringArray(R.array.chat_texture_values);
        int selected = java.util.Arrays.asList(values)
                .indexOf(preferences.getString(ChatBackground.PREFERENCE_KEY, "none"));
        new MaterialAlertDialogBuilder(this).setTitle(R.string.chat_texture)
                .setSingleChoiceItems(R.array.chat_texture_entries, selected, (dialog, index) -> {
                    preferences.edit().putString(ChatBackground.PREFERENCE_KEY, values[index]).apply();
                    ChatBackground.apply(findViewById(R.id.chatScreen));
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void toggleChatNotifications(boolean muted) {
        String active = PreferenceManager.getDefaultSharedPreferences(this).getString("acc_uin", "").trim();
        if (!draftOwner.equals(active)) return;
        ChatNotifications.setMuted(this, draftOwner, contactUin, !muted);
        if (!muted) IcqGateway.clearMessageNotification(this, contactUin);
    }

    private void showChatActions(View anchor, List<ChatAction> actions) {
        var entries = new java.util.ArrayList<MenuEntry>(actions.size());
        for (var action : actions) entries.add(action.entry());
        var popup = new ListPopupWindow(this);
        popup.setAnchorView(anchor);
        popup.setDropDownGravity(Gravity.END);
        popup.setModal(true);
        popup.setBackgroundDrawable(getDrawable(R.drawable.bg_menu_popup));
        popup.setListSelector(getDrawable(R.drawable.list_selector));
        var metrics = getResources().getDisplayMetrics();
        popup.setContentWidth(Math.min(Math.round(272 * metrics.density),
                metrics.widthPixels - Math.round(32 * metrics.density)));
        popup.setAdapter(new MenuEntryAdapter(this, entries, true, true));
        popup.setOnItemClickListener((parent, view, position, id) -> {
            Runnable action = actions.get(position).action();
            if (action == null) return;
            popup.dismiss();
            action.run();
        });
        popup.show();
    }

    private void searchHistory() {
        String scope = AppState.get(this).historyScope();
        EditText query = new EditText(this);
        query.setSingleLine(true);
        query.setHint(R.string.ui_search_this_chat);
        new MaterialAlertDialogBuilder(this).setTitle(R.string.ui_search_messages).setView(query)
                .setPositiveButton(R.string.ui_search, (dialog, button) -> {
                    String text = query.getText().toString().trim();
                    if (text.isEmpty()) return;
                    new Thread(() -> {
                        List<ChatMessage> results = AppState.get(this).searchMessages(scope, contactUin, text, 50);
                        runOnUiThread(() -> showSearchResults(results));
                    }, "search-history").start();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void showSearchResults(List<ChatMessage> results) {
        if (isFinishing() || isDestroyed()) return;
        if (results.isEmpty()) {
            chatStatus.setText(R.string.ui_no_matching_messages);
            return;
        }
        SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        String[] rows = new String[results.size()];
        for (int i = 0; i < rows.length; i++) {
            ChatMessage message = results.get(i);
            String body = message.getText();
            if (body.length() > 200) body = body.substring(0, 200) + "…";
            rows[i] = date.format(message.getTimestamp()) + "\n" + body;
        }
        new MaterialAlertDialogBuilder(this).setTitle(R.string.ui_matching_messages_up_to_50)
                .setItems(rows, (dialog, index) -> {
                    ChatMessage message = results.get(index);
                    new MaterialAlertDialogBuilder(this).setTitle(date.format(message.getTimestamp()))
                            .setMessage(message.getText()).setPositiveButton(R.string.ui_copy, (d, w) -> copyMessageText(message))
                            .setNegativeButton(android.R.string.cancel, null).show();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void chooseHistoryRetention() {
        AppState state = AppState.get(this);
        String scope = state.historyScope();
        String[] labels = {getString(R.string.history_forever), getString(R.string.history_days, 30),
                getString(R.string.history_days, 90), getString(R.string.history_days, 365)};
        int[] days = {0, 30, 90, 365};
        int selected = java.util.Arrays.binarySearch(days, state.historyRetentionDays());
        new MaterialAlertDialogBuilder(this).setTitle(R.string.ui_history_retention_for_this_account)
                .setSingleChoiceItems(labels, selected, (dialog, index) -> {
                    dialog.dismiss();
                    Runnable apply = () -> new Thread(() -> {
                        state.setHistoryRetentionDays(days[index], scope);
                        runOnUiThread(() -> {
                            if (!isDestroyed() && !isFinishing()) refreshMessages();
                        });
                    }, "history-retention").start();
                    if (index == 0) apply.run();
                    else new MaterialAlertDialogBuilder(this).setTitle(R.string.ui_delete_old_messages)
                            .setMessage(getString(R.string.chat_retention_confirm, labels[index]))
                            .setPositiveButton(R.string.ui_apply, (d, w) -> apply.run())
                            .setNegativeButton(android.R.string.cancel, null).show();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void showUserDetails() {
        startActivity(UserInfoActivity.intentFor(this, contactUin));
    }

    private void saveDialogAs() {
        AppState state = AppState.get(this);
        List<ChatMessage> messages = state.getMessagesFor(contactUin);
        if (messages.isEmpty()) {
            chatStatus.setText(R.string.ui_dialog_is_empty);
            return;
        }

        String defaultName = "dialog_" + contactUin + "_" +
                new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".txt";
        EditText input = new EditText(this);
        input.setText(defaultName);
        input.setSelection(defaultName.length());

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_save_dialog_as)
                .setView(input)
                .setPositiveButton(R.string.ui_save, (d, w) -> {
                    String fileName = input.getText().toString().trim();
                    if (fileName.isEmpty()) {
                        chatStatus.setText(R.string.ui_file_name_is_required);
                        return;
                    }
                    if (!fileName.endsWith(".txt")) {
                        fileName = fileName + ".txt";
                    }
                    writeDialogToFile(fileName, messages);
                })
                .setNegativeButton(R.string.ui_cancel, null)
                .show();
    }

    private void writeDialogToFile(String fileName, List<ChatMessage> messages) {
        new Thread(() -> {
            try {
                File dir = new File(getExternalFilesDir(null), "dialogs");
                if (!dir.exists() && !dir.mkdirs()) {
                    runOnUiThread(() -> chatStatus.setText(R.string.ui_failed_to_create_dialogs_folder));
                    return;
                }
                File out = new File(dir, fileName.replaceAll("[^0-9A-Za-z._-]", "_"));
                SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
                StringBuilder sb = new StringBuilder();
                for (ChatMessage m : messages) {
                    sb.append(m.isIncoming() ? "IN" : "OUT")
                            .append(" [")
                            .append(fmt.format(new Date(m.getTimestamp())))
                            .append("] ")
                            .append(m.getText() == null ? "" : m.getText())
                            .append('\n');
                }
                try (FileOutputStream fos = new FileOutputStream(out, false)) {
                    fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                }
                runOnUiThread(() -> chatStatus.setText(getString(R.string.chat_export_saved, out.getAbsolutePath())));
            } catch (Exception ex) {
                AppLogger.logError("MSG", "Failed to save dialog", ex);
                runOnUiThread(() -> chatStatus.setText(getString(R.string.chat_export_error, UiErrors.describe(this, ex))));
            }
        }, "save-dialog").start();
    }

    private void clearChat() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_clear_chat)
                .setMessage(R.string.ui_delete_all_messages_with_this_contact)
                .setPositiveButton(R.string.ui_clear, (d, w) -> {
                    AppState state = AppState.get(this);
                    state.clearMessagesFor(contactUin);
                    state.save(this);
                    refreshMessages();
                    chatStatus.setText(R.string.ui_chat_cleared);
                })
                .setNegativeButton(R.string.ui_cancel, null)
                .show();
    }

    private void showAuthorizationRequest() {
        if (IcqGateway.quietAuthorizationRequests(this)) return;
        String reason = IcqGateway.pendingAuthorizationReason(this, contactUin);
        if (reason == null) {
            refreshMessages();
            return;
        }
        String message = getString(R.string.auth_requested_by, contactUin);
        if (!reason.isEmpty()) {
            message += "\n\n" + reason;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.auth_incoming_request)
                .setMessage(message)
                .setPositiveButton(R.string.auth_accept, (dialog, which) -> sendAuthorizationResponse(true, ""))
                .setNeutralButton(R.string.auth_decline, (dialog, which) -> showAuthorizationDecline())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showAuthorizationDecline() {
        EditText reason = new EditText(this);
        reason.setHint(R.string.auth_reason);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.auth_decline)
                .setView(reason)
                .setPositiveButton(R.string.auth_send, (dialog, which) ->
                        sendAuthorizationResponse(false, reason.getText().toString().trim()))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void sendAuthorizationResponse(boolean accepted, String reason) {
        sendingAuthorizationReply = true;
        authorizationButton.setEnabled(false);
        new Thread(() -> {
            try {
                IOException addError = IcqGateway.get(this)
                        .respondToAuthorization(draftOwner, contactUin, null, accepted, reason).addError();
                runOnUiThread(() -> {
                    sendingAuthorizationReply = false;
                    refreshMessages();
                    if (addError != null) {
                        chatStatus.setText(getString(R.string.auth_accepted_add_failed, UiErrors.describe(this, addError)));
                    }
                });
            } catch (IOException ex) {
                AppLogger.logError("AUTH", "Failed to send authorization response", ex);
                runOnUiThread(() -> {
                    sendingAuthorizationReply = false;
                    refreshMessages();
                    chatStatus.setText(getString(R.string.auth_send_error, UiErrors.describe(this, ex)));
                });
            }
        }, "authorization-reply").start();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(EXTRA_MESSAGE_ID, anchorId);
    }

    private void refreshChatHeader() {
        Contact contact = AppState.get(this).findContact(contactUin);
        TextView title = findViewById(R.id.chatTitle);
        title.setText(getString(R.string.label_chat_1_s, contact == null ? contactUin : contact.getName()));

        ImageView presenceIcon = findViewById(R.id.chatPresenceIcon);
        ImageView extendedIcon = findViewById(R.id.chatExtendedStatusIcon);
        String presence = contact == null ? null : contact.getStatus();
        String extended = contact == null ? null : contact.getXStatus();
        var presenceBitmap = presence == null ? null
                : StatusSpriteProvider.getIcon(this, StatusSpriteProvider.indexForStatus(presence));
        var extendedBitmap = XStatusSpriteProvider.getIconForName(this, extended);

        PixelArt.setPixelIcon(presenceIcon, presenceBitmap, presenceIcon.getLayoutParams().width);
        presenceIcon.setContentDescription(UiStatusLabels.presence(this, presence));
        presenceIcon.setVisibility(presenceBitmap == null ? View.GONE : View.VISIBLE);
        PixelArt.setPixelIcon(extendedIcon, extendedBitmap, extendedIcon.getLayoutParams().width);
        extendedIcon.setContentDescription(UiStatusLabels.extended(this, extended));
        extendedIcon.setVisibility(extendedBitmap == null ? View.GONE : View.VISIBLE);
    }

    private void refreshMessages() {
        refreshChatHeader();
        boolean pending = !IcqGateway.quietAuthorizationRequests(this)
                && IcqGateway.pendingAuthorizationReason(this, contactUin) != null;
        authorizationButton.setVisibility(pending ? View.VISIBLE : View.GONE);
        authorizationButton.setEnabled(pending && !sendingAuthorizationReply);
        addContactButton.setVisibility(AddRosterContact.canAdd(this, draftOwner, contactUin)
                ? View.VISIBLE : View.GONE);
        AppState state = AppState.get(this);
        if (anchorId != null) {
            currentMessages = state.getMessageContext(anchorScope, contactUin, anchorId, PAGE_SIZE / 2);
            if (!currentMessages.isEmpty()) {
                chatList.setTranscriptMode(ListView.TRANSCRIPT_MODE_DISABLED);
                olderMessages.setText(R.string.ui_back_to_latest_messages);
                olderMessages.setVisibility(View.VISIBLE);
                olderMessages.setEnabled(true);
                chatList.setAdapter(new ChatMessageAdapter(this, currentMessages, anchorId));
                for (int i = 0; i < currentMessages.size(); i++) {
                    if (anchorId.equals(currentMessages.get(i).getId())) {
                        chatList.setSelection(i + 1);
                        break;
                    }
                }
                chatStatus.setText(R.string.ui_search_result);
                return;
            }
            anchorId = null;
            Toast.makeText(this, R.string.ui_message_is_no_longer_available, Toast.LENGTH_SHORT).show();
        }
        olderMessages.setText(R.string.ui_load_older_messages);
        currentMessages = state.getMessagesFor(contactUin, visibleMessages + 1);
        boolean hasOlder = currentMessages.size() > visibleMessages;
        if (hasOlder) currentMessages.remove(0);
        olderMessages.setVisibility(hasOlder ? View.VISIBLE : View.GONE);
        olderMessages.setEnabled(hasOlder);
        if (chatList != null) {
            chatList.setAdapter(new ChatMessageAdapter(this, currentMessages));
        }
        if (chatStatus != null) {
            chatStatus.setText(currentMessages.isEmpty() ? getString(R.string.ui_ready) : getString(R.string.label_messages_1_d, currentMessages.size()));
        }
    }

    private void showMessageContextMenu(ChatMessage message) {
        boolean retry = message.getDelivery() == ChatMessage.Delivery.FAILED
                || message.getDelivery() == ChatMessage.Delivery.UNKNOWN;
        String[] actions = retry ? new String[]{getString(R.string.label_copy_text), getString(R.string.label_delete_message), getString(R.string.ui_retry_sending)}
                : new String[]{getString(R.string.label_copy_text), getString(R.string.label_delete_message)};
        new MaterialAlertDialogBuilder(this)
                .setTitle(message.isIncoming() ? R.string.chat_incoming : R.string.chat_outgoing)
                .setItems(actions, (d, which) -> {
                    if (which == 0) {
                        copyMessageText(message);
                    } else if (which == 1) {
                        deleteMessage(message);
                    } else if (which == 2) {
                        retryMessage(message);
                    }
                })
                .show();
    }

    private void retryMessage(ChatMessage message) {
        Runnable retry = () -> new Thread(() -> {
            try {
                IcqGateway.get(this).retryTextMessage(message, draftOwner);
                runOnUiThread(this::refreshMessages);
            } catch (IOException ex) {
                runOnUiThread(() -> chatStatus.setText(UiErrors.describe(this, ex)));
            }
        }, "retry-message").start();
        if (message.getDelivery() == ChatMessage.Delivery.UNKNOWN) {
            new MaterialAlertDialogBuilder(this).setTitle(R.string.ui_retry_sending)
                    .setMessage(R.string.ui_the_first_message_may_have_arrived_retrying_can_send_a_duplicate)
                    .setPositiveButton(R.string.ui_retry, (d, w) -> retry.run())
                    .setNegativeButton(android.R.string.cancel, null).show();
        } else retry.run();
    }

    private void copyMessageText(ChatMessage message) {
        copyText("chat-message", message.getText(), R.string.ui_message_copied);
    }

    private void copyText(String label, String text, int confirmation) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            chatStatus.setText(confirmation);
        }
    }

    private void deleteMessage(ChatMessage message) {
        AppState state = AppState.get(this);
        state.removeMessage(message);
        state.save(this);
        refreshMessages();
        chatStatus.setText(R.string.ui_message_deleted);
    }

    private void sendMessage() {
        if (sendingMessage) return;
        String composed = chatInput.getText().toString();
        String text = composed.trim();
        if (text.isEmpty()) {
            chatStatus.setText(R.string.ui_type_message);
            return;
        }

        if (!draftOwner.equals(PreferenceManager.getDefaultSharedPreferences(this)
                .getString("acc_uin", "").trim())) return;
        sendingMessage = true;
        chatStatus.setText(R.string.ui_sending);
        String outgoingText = text;
        new Thread(() -> {
            try {
                ChatMessage message = IcqGateway.get(this).sendTextMessage(contactUin, outgoingText, draftOwner);
                runOnUiThread(() -> {
                    sendingMessage = false;
                    if (drafts != null && composed.equals(drafts.getString(draftKey, ""))) {
                        drafts.edit().remove(draftKey).apply();
                    }
                    if (isDestroyed() || isFinishing()) return;
                    if (chatInput.getText().toString().equals(composed)) chatInput.setText("");
                    refreshMessages();
                    chatStatus.setText(message.getDelivery().text(this));
                });
            } catch (Exception ex) {
                AppLogger.logError("MSG", "Failed to send message to " + contactUin, ex);
                runOnUiThread(() -> {
                    sendingMessage = false;
                    chatStatus.setText(getString(R.string.chat_send_error, UiErrors.describe(this, ex)));
                });
            }
        }, "send-message").start();
    }

    private void insertTemplate() {
        AppState state = AppState.get(this);
        List<String> templates = state.getTemplates();
        if (templates.isEmpty()) {
            chatStatus.setText(R.string.ui_no_templates);
            return;
        }
        String[] arr = templates.toArray(new String[0]);
        new MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ui_templates)
            .setItems(arr, (d, i) -> {
                String current = chatInput.getText().toString();
                String next = current.isEmpty() ? arr[i] : current + " " + arr[i];
                chatInput.setText(next);
                chatInput.setSelection(next.length());
            })
            .show();
    }

    private final androidx.activity.result.ActivityResultLauncher<String[]> filePicker =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                    this::sendSelectedFile);

    private void sendFileDirect() {
        filePicker.launch(new String[]{"*/*"});
    }

    private void sendSelectedFile(android.net.Uri file) {
        if (file == null || !draftOwner.equals(PreferenceManager.getDefaultSharedPreferences(this)
                .getString("acc_uin", "").trim())) return;
        Contact contact = AppState.get(this).findContact(contactUin);
        if (contact == null) {
            chatStatus.setText(R.string.ui_contact_not_found);
            return;
        }
        FileTransfers.enqueue(this, draftOwner, contact, file);
        startActivity(new android.content.Intent(this, FileTransfersActivity.class));
    }
}
