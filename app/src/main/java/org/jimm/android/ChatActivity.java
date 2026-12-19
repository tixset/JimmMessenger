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
    public static final String EXTRA_FILE_OFFER_ID = "file_offer_id";

    private String contactUin;
    private TextView chatStatus;
    private Button authorizationButton;
    private Button addContactButton;
    private boolean sendingAuthorizationReply;
    private ListView chatList;
    private EditText chatInput;
    private GroupMentions mentions;
    private android.content.SharedPreferences drafts;
    private String draftKey;
    private String profileId;
    private String draftOwner;
    private long localDataRevision;
    private boolean sendingMessage;
    private boolean observingContactStatus;
    private String requestedXStatus = "";
    private final java.util.Set<String> groupAuthors = new java.util.HashSet<>();
    private final IcqGateway.ContactStatusDelegate contactStatusChanged = uin -> runOnUiThread(() -> {
        if (!observingContactStatus) return;
        if (uin.isEmpty() || uin.equals(contactUin)) refreshChatHeader();
        if (isGroupChat() && groupAuthors.contains(uin) && chatList.getAdapter() instanceof android.widget.HeaderViewListAdapter wrapped
                && wrapped.getWrappedAdapter() instanceof android.widget.BaseAdapter adapter) adapter.notifyDataSetChanged();
    });
    private long groupProbeAttempt = -1;
    private final Runnable connectionChanged = () -> {
        refreshChatHeader();
        long attempt = ConnectionState.generation();
        if (groupProbeAttempt != attempt && isGroupChat() && AppState.get(this).isConnected()) {
            groupProbeAttempt = attempt;
            requestGroupExtensions();
            GroupAttachments.sync(this, contactUin);
        }
    };
    private final Runnable fileTransferChanged = this::refreshChatFileTransfer;
    private List<ChatMessage> currentMessages;
    private static final int PAGE_SIZE = 50;
    private int visibleMessages = PAGE_SIZE;
    private Button olderMessages;
    private String anchorId;
    private String anchorScope;
    private String unreadId;
    private boolean locateFirstUnread;
    private boolean useUnreadAsAnchor;
    private int unreadCount;
    private static final java.util.concurrent.ExecutorService HISTORY_WORKER =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private java.util.concurrent.Future<?> pendingHistory;
    private int historyRequest;
    private long newestMessageInView;
    private final Runnable muteIndicator = this::refreshMuteIndicator;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener muteChanged =
            (prefs, key) -> refreshMuteIndicator();
    private String positionedAnchor;
    private ChatMessage quote;
    private android.content.SharedPreferences chatNavigation;
    private String navigationKey;

    private int typingEvent;
    private final Runnable typingIdle = () -> setTypingEvent(0);

    private void updateTyping(int length) {
        if (!observingContactStatus || !chatInput.hasFocus()) return;
        chatInput.removeCallbacks(typingIdle);
        if (length == 0) setTypingEvent(0);
        else {
            setTypingEvent(2);
            chatInput.postDelayed(typingIdle, 3000);
        }
    }

    private void setTypingEvent(int event) {
        if (typingEvent == event) return;
        typingEvent = event;
        if (!isGroupChat()) IcqGateway.get(this).sendTypingEvent(draftOwner, contactUin, event);
    }



    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        contactUin = getIntent().getStringExtra(EXTRA_CONTACT_UIN);
        if (contactUin == null) {
            contactUin = "";
        }

        anchorScope = getIntent().getStringExtra(EXTRA_HISTORY_SCOPE);
        if (savedInstanceState != null) {
            String id = savedInstanceState.getString("group_download_id");
            String name = savedInstanceState.getString("group_download_name");
            if (id != null && name != null) pendingGroupDownload =
                    ChatMessage.systemNotice(id, contactUin, name, 0, true, true);
        }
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
            visibleMessages += PAGE_SIZE;
            refreshMessages();
        });
        findViewById(R.id.chatLatest).setOnClickListener(v -> jumpToLatest());
        findViewById(R.id.chatUnreadBadge).setOnClickListener(v -> jumpToLatest());
        chatList.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(android.widget.AbsListView view, int state) {}
            @Override public void onScroll(android.widget.AbsListView view, int first, int visible, int total) {
                chatList.removeCallbacks(decryptVisibleGroupRows);
                chatList.post(decryptVisibleGroupRows);
                findViewById(R.id.chatLatest).setVisibility(
                        anchorId != null || first + visible < total ? View.VISIBLE : View.GONE);
                if (visible > 0 && first + visible >= total) readVisibleLatest();
            }
        });
        chatInput = findViewById(R.id.chatInput);
        chatInput.setSaveEnabled(false);
        chatInput.setOnKeyListener((view, keyCode, event) -> {
            if ((keyCode != android.view.KeyEvent.KEYCODE_ENTER && keyCode != android.view.KeyEvent.KEYCODE_NUMPAD_ENTER)
                    || !event.hasNoModifiers() || !PreferenceManager.getDefaultSharedPreferences(this)
                            .getBoolean("ui_enter_sends", false)) return false;
            if (event.getAction() == android.view.KeyEvent.ACTION_UP && !event.isCanceled()) sendMessage();
            return true;
        });
        var prefs = PreferenceManager.getDefaultSharedPreferences(this);
        draftOwner = prefs.getString("acc_uin", "").trim();
        profileId = AccountStore.profile(prefs);
        localDataRevision = AccountStore.localDataRevision(this, profileId);
        if (!draftOwner.isEmpty() && !contactUin.isEmpty()) {
            draftKey = AccountStore.draftPrefix(this, prefs) + contactUin;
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
                    updateTyping(s.length());
                }
                @Override public void afterTextChanged(Editable s) {}
            });
        }
        mentions = new GroupMentions(chatInput, contactUin, draftOwner, this::isGroupChat);
        chatInput.addTextChangedListener(mentions);
        ImageButton backButton = findViewById(R.id.chatBackButton);
        ImageButton sendButton = findViewById(R.id.chatSendButton);
        ImageButton chatMenuButton = findViewById(R.id.chatMenuButton);
        findViewById(R.id.chatGroupManageButton).setOnClickListener(v -> openGroupManagement());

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
            chatList.setOnItemClickListener((parent, view, position, id) -> {
                if (currentMessages == null || position < 1 || position > currentMessages.size()) return;
                ChatMessage message = currentMessages.get(position - 1);
                if (message.isProtectedText()) showProtectedMessage(message);
                else if (GroupAttachments.isAttachment(message)) saveGroupAttachment(message);
            });
            chatList.setOnItemLongClickListener((parent, view, position, id) -> {
                if (currentMessages == null || position < 1 || position > currentMessages.size()) {
                    return false;
                }
                showMessageContextMenu(currentMessages.get(position - 1));
                return true;
            });
        }

        String scope = state.historyScope();
        chatNavigation = getSharedPreferences("chat_navigation", MODE_PRIVATE);
        navigationKey = scope + "/" + contactUin + "/";
        if (anchorScope == null) anchorScope = scope;
        if (savedInstanceState != null) {
            unreadId = savedInstanceState.getString("unreadId");
            String quotedNote = savedInstanceState.getString("quotedStatusNote");
            if (quotedNote != null) {
                quote = statusQuote(quotedNote);
            } else {
                String quoteId = savedInstanceState.getString("quoteId", "");
                if (!quoteId.isEmpty()) HISTORY_WORKER.execute(() -> {
                    ChatMessage savedQuote = state.findMessage(scope, contactUin, quoteId);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed() || quote != null
                                || !scope.equals(state.historyScope())) return;
                        showQuote(savedQuote);
                    });
                });
            }
        } else {
            locateFirstUnread = true;
            useUnreadAsAnchor = anchorId == null;
            if (anchorId == null) anchorId = chatNavigation.getString(navigationKey + "position", null);
        }
        findViewById(R.id.chatQuoteDismiss).setOnClickListener(v -> showQuote(null));
        findViewById(R.id.chatQuoteText).setOnClickListener(v -> {
            if (quote != null && !quote.getId().isEmpty()) jumpToMessage(quote.getId());
        });
        showQuote(quote);

    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!profileId.equals(AccountStore.profile(this))) {
            finish();
            return;
        }
        long revision = AccountStore.localDataRevision(this, profileId);
        if (localDataRevision != revision) {
            localDataRevision = revision;
            chatInput.setText(drafts == null ? "" : drafts.getString(draftKey, ""));
            anchorId = null;
        }
        ChatBackground.apply(findViewById(R.id.chatScreen), draftKey);
        requestMissingContactName();
        requestMissingGroupMembers();
        groupProbeAttempt = -1;
        ChatNotifications.showChat(this, profileId, contactUin);
        ChatNotifications.preferences(this).registerOnSharedPreferenceChangeListener(muteChanged);
        refreshMuteIndicator();
        observingContactStatus = true;
        requestedXStatus = "";
        ConnectionState.observe(connectionChanged);
        connectionChanged.run();
        IcqGateway.observeUi(this, uin -> {
            if (contactUin.equals(uin)) refreshMessages();
        }, contactStatusChanged);
        String fileOfferId = getIntent().getStringExtra(EXTRA_FILE_OFFER_ID);
        if (fileOfferId != null) {
            org.jimm.android.net.PendingFileOffer offer = IcqGateway.get(this).fileOffer(fileOfferId);
            if (offer != null && contactUin.equals(offer.getFromUin())) {
                startActivity(ReceiveFileActivity.intent(this, offer.getId()));
            }
            getIntent().removeExtra(EXTRA_FILE_OFFER_ID);
        }
        org.jimm.android.net.FileTransfers.observe(fileTransferChanged);
        refreshChatFileTransfer();
        refreshMessages();
    }

    @Override
    protected void onPause() {
        mentions.dismiss();
        saveReadingPosition();
        chatInput.removeCallbacks(typingIdle);
        setTypingEvent(0);
        observingContactStatus = false;
        clearGroupPreviews();
        historyRequest++;
        if (pendingHistory != null) pendingHistory.cancel(false);
        ChatNotifications.preferences(this).unregisterOnSharedPreferenceChangeListener(muteChanged);
        findViewById(R.id.chatMutedIcon).removeCallbacks(muteIndicator);
        IcqGateway.removeUiObserver(this);
        ChatNotifications.hideChat(this);
        ConnectionState.remove(connectionChanged);
        org.jimm.android.net.FileTransfers.remove(fileTransferChanged);
        super.onPause();
    }

    @Override
    public boolean onFileOffer(PendingFileOffer offer) {
        if (!contactUin.equals(offer.getFromUin()) || isFinishing() || isDestroyed()) return false;
        chatStatus.setText(getString(R.string.transfer_waiting_decision) + " · " + offer.getFileName());
        com.google.android.material.snackbar.Snackbar
                .make(chatList,
                        getString(R.string.transfer_offer_from, offer.getFromUin()) + " · "
                                + getString(R.string.transfer_file_size, offer.getFileName(), offer.getTotalSize()),
                        com.google.android.material.snackbar.Snackbar.LENGTH_INDEFINITE)
                .setAction(R.string.transfer_accept, v -> startActivity(ReceiveFileActivity.intent(this, offer.getId())))
                .show();
        return true;
    }

    private void refreshChatFileTransfer() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            boolean found = false;
            for (org.jimm.android.net.FileTransfers.Row row :
                    org.jimm.android.net.FileTransfers.rowsFor(profileId)) {
                if (!contactUin.equals(row.peer())) continue;
                found = true;
                int percent = row.total() > 0 ? (int) (row.bytes() * 100L / row.total()) : 0;
                String status;
                if (row.phase() == org.jimm.android.net.FileTransfers.Phase.OFFER) {
                    status = getString(R.string.transfer_waiting_decision) + " · " + row.name();
                } else if (row.phase() == org.jimm.android.net.FileTransfers.Phase.FINISHED) {
                    status = getString(R.string.transfer_finished) + " · " + row.name();
                    chatStatus.setText(status);
                    refreshMessages();
                    return;
                } else if (row.phase() == org.jimm.android.net.FileTransfers.Phase.CANCELLING) {
                    status = getString(R.string.transfer_cancelling) + " · " + row.name();
                } else {
                    status = getString(row.incoming() ? R.string.transfer_receiving : R.string.transfer_sending,
                            row.name()) + " · " + percent + "%";
                }
                chatStatus.setText(status);
                refreshMessages();
                return;
            }
            if (!found) refreshMessages();
        });
    }

    private record ChatAction(MenuEntry entry, Runnable action) {
        ChatAction(String label, int icon, Runnable action) {
            this(new MenuEntry(label, 0, icon), action);
        }

        static ChatAction separator() { return new ChatAction(MenuEntry.separator(), null); }
    }

    private boolean isGroupChat() {
        return org.jimm.android.net.GroupChats.active(this).contains(contactUin);
    }

    private void openGroupManagement() {
        startActivity(GroupChatActivity.managementIntent(this, contactUin));
    }

    private void showInputContextMenu(View anchor) {
        showChatActions(anchor, java.util.Arrays.asList(
                new ChatAction(getString(R.string.chat_send_protected), R.drawable.ic_menu_dialog_password, this::sendProtectedMessage),
                new ChatAction(getString(R.string.ui_templates), R.drawable.ic_templates, this::insertTemplate),
                new ChatAction(getString(R.string.ui_send_file), R.drawable.ic_send_file, this::sendFileDirect)
        ));
    }

    private void showChatContextMenu(View anchor) {
        boolean group = isGroupChat();
        var actions = new java.util.ArrayList<>(java.util.Arrays.asList(
                new ChatAction(getString(group ? R.string.group_manage : R.string.ui_user_details),
                        group ? R.drawable.ic_menu_settings : R.drawable.ic_menu_user_profile, group ? this::openGroupManagement : this::showUserDetails),
                new ChatAction(getString(R.string.ui_copy_uin_to_clipboard), R.drawable.ic_contact_copy, this::copyContactUin),
                ChatAction.separator(),
                new ChatAction(getString(R.string.ui_send_file), R.drawable.ic_send_file, this::sendFileDirect),
                new ChatAction(getString(R.string.gallery_title), R.drawable.ic_chat_files, () ->
                        startActivity(new Intent(this, FileTransfersActivity.class)
                                .putExtra(FileTransfersActivity.EXTRA_PEER, contactUin))),
                new ChatAction(getString(R.string.message_history_tools), R.drawable.ic_menu_search_user, () ->
                        startActivity(new Intent(this, MessageSearchActivity.class)
                                .putExtra(EXTRA_CONTACT_UIN, contactUin))),
                new ChatAction(getString(R.string.chat_jump_date), R.drawable.ic_chat_clock, this::chooseChatDate),
                ChatAction.separator(),
                new ChatAction(ChatNotifications.menuLabel(this, profileId, contactUin),
                        R.drawable.ic_notification, () -> ChatNotifications.showMuteOptions(this, profileId, contactUin)),
                ChatAction.separator(),
                new ChatAction(getString(R.string.chat_textures_menu), R.drawable.ic_menu_settings, this::chooseChatTexture),
                new ChatAction(getString(R.string.ui_history_retention), R.drawable.ic_chat_clock, this::chooseHistoryRetention),
                ChatAction.separator(),
                new ChatAction(getString(R.string.ui_save_dialog_as), R.drawable.ic_chat_save, this::saveDialogAs),
                ChatAction.separator(),
                new ChatAction(getString(R.string.ui_clear_dialog), R.drawable.ic_contact_delete, this::clearChat)
        ));
        if (group) {
            actions.removeIf(action -> action.entry().getDrawableResId() == R.drawable.ic_chat_files);
        }
        actions.add(0, new ChatAction(
                getString(dialogPasswordConfigured(group) ? R.string.chat_dialog_password_remove
                        : R.string.chat_dialog_password_set),
                R.drawable.ic_menu_dialog_password, this::configureDialogPassword));
        actions.add(1, ChatAction.separator());
        showChatActions(anchor, actions);
    }

    private void copyContactUin() {
        copyText("uin", contactUin, R.string.contact_uin_copied);
    }

    private void chooseChatTexture() {
        if (draftKey == null) return;
        String[] textures = getResources().getStringArray(R.array.chat_texture_values);
        String[] names = getResources().getStringArray(R.array.chat_texture_entries);
        String[] labels = new String[names.length + 1];
        labels[0] = getString(R.string.chat_texture_default);
        System.arraycopy(names, 0, labels, 1, names.length);
        var overrides = getSharedPreferences(ChatBackground.OVERRIDES_PREFERENCES, MODE_PRIVATE);
        int selected = java.util.Arrays.asList(textures).indexOf(overrides.getString(draftKey, null)) + 1;
        new MaterialAlertDialogBuilder(this).setTitle(R.string.chat_texture)
                .setSingleChoiceItems(labels, selected, (dialog, index) -> {
                    var editor = overrides.edit();
                    if (index == 0) editor.remove(draftKey);
                    else editor.putString(draftKey, textures[index - 1]);
                    editor.apply();
                    ChatBackground.apply(findViewById(R.id.chatScreen), draftKey);
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showChatActions(View anchor, List<ChatAction> actions) {
        var entries = new java.util.ArrayList<MenuEntry>(actions.size());
        for (var action : actions) entries.add(action.entry());
        org.jimm.android.ui.PopupMenuIcons.show(anchor, new MenuEntryAdapter(this, entries, true),
                position -> actions.get(position).action().run());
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
        String defaultName = "dialog_" + contactUin + "_" +
                new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".txt";
        EditText input = new EditText(this);
        input.setText(defaultName);
        input.setSelection(defaultName.length());

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_save_dialog_as)
                .setView(org.jimm.android.ui.FormFields.dialogContent(input))
                .setPositiveButton(R.string.ui_save, (d, w) -> {
                    String fileName = input.getText().toString().trim();
                    if (fileName.isEmpty()) {
                        chatStatus.setText(R.string.ui_file_name_is_required);
                        return;
                    }
                    if (!fileName.endsWith(".txt")) {
                        fileName = fileName + ".txt";
                    }
                    writeDialogToFile(fileName);
                })
                .setNegativeButton(R.string.ui_cancel, null)
                .show();
    }

    private void writeDialogToFile(String fileName) {
        AppState state = AppState.get(this);
        String scope = state.historyScope();
        new Thread(() -> {
            try {
                List<ChatMessage> messages;
                synchronized (state) {
                    if (!scope.equals(state.historyScope())) return;
                    messages = state.getMessagesFor(contactUin);
                }
                if (messages.isEmpty()) {
                    runOnUiThread(() -> chatStatus.setText(R.string.ui_dialog_is_empty));
                    return;
                }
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
                            .append(m.preview(this))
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
                .setView(org.jimm.android.ui.FormFields.dialogContent(reason))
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
        state.putString("unreadId", unreadId);
        if (pendingGroupDownload != null) {
            state.putString("group_download_id", pendingGroupDownload.getId());
            state.putString("group_download_name", pendingGroupDownload.getText());
        }
        if (quote != null) {
            if (quote.getId().isEmpty()) state.putString("quotedStatusNote", quote.getText());
            else state.putString("quoteId", quote.getId());
        }
    }

    private void refreshMuteIndicator() {
        var icon = findViewById(R.id.chatMutedIcon);
        icon.removeCallbacks(muteIndicator);
        long until = ChatNotifications.mutedUntil(this, profileId, contactUin);
        icon.setVisibility(until == 0 ? View.GONE : View.VISIBLE);
        if (until != 0 && until != Long.MAX_VALUE) {
            icon.postDelayed(muteIndicator, Math.max(1, until - System.currentTimeMillis()));
        }
    }

    private void updateUnreadBadge(int count) {
        unreadCount = count;
        org.jimm.android.ui.UnreadBadge.bind(findViewById(R.id.chatUnreadBadge), count);
    }

    private void readVisibleLatest() {
        if (!observingContactStatus || unreadCount == 0 || newestMessageInView == 0
                || !profileId.equals(AccountStore.profile(this))) return;
        AppState state = AppState.get(this);
        long through = newestMessageInView;
        newestMessageInView = 0;
        String scope = state.historyScope();
        HISTORY_WORKER.execute(() -> {
            synchronized (state) {
                if (!scope.equals(state.historyScope())) return;
                state.markContactMessagesReadThrough(contactUin, through);
            }
            int count = state.unreadCount(contactUin);
            runOnUiThread(() -> {
                if (!observingContactStatus || !profileId.equals(AccountStore.profile(this))
                        || !scope.equals(state.historyScope())) return;
                updateUnreadBadge(count);
                if (count == 0) IcqGateway.clearMessageNotification(this, contactUin);
            });
        });
    }

    private void refreshChatHeader() {
        Contact contact = AppState.get(this).findContact(contactUin);
        findViewById(R.id.chatTypingIndicator).setVisibility(
                IcqGateway.get(this).typingPresenceActive(contactUin) ? View.VISIBLE : View.GONE);
        TextView title = findViewById(R.id.chatTitle);
        boolean group = isGroupChat();
        findViewById(R.id.chatGroupManageButton).setVisibility(group ? View.VISIBLE : View.GONE);
        String name = group ? org.jimm.android.net.GroupChats.active(this).name(contactUin) : "";
        if (name.isEmpty()) name = contact == null ? contactUin : contact.getName();
        title.setText(getString(R.string.label_chat_1_s, name));
        TextView note = findViewById(R.id.chatStatusNote);
        String text = contact == null ? "" : contact.getXStatusText();
        note.setVisibility(text.chars().allMatch(Character::isWhitespace) ? View.GONE : View.VISIBLE);
        note.setText(group && !text.chars().allMatch(Character::isWhitespace) ? getString(R.string.group_pinned_text, text) : text);
        note.setOnClickListener(v -> showStatusNote(group, text));
        if (!group && contact != null) requestChatStatusText(contact);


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

    private void showStatusNote(boolean group, String text) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(group ? R.string.group_pinned_title : R.string.label_status_message)
                .setMessage(text)
                .setNeutralButton(R.string.ui_copy, (dialog, which) ->
                        copyText("chat-status", text, R.string.ui_message_copied))
                .setPositiveButton(R.string.chat_quote_status_note, (dialog, which) -> {
                    showQuote(statusQuote(text));
                    chatInput.requestFocus();
                })
                .setNegativeButton(R.string.screen_close, null)
                .show();
    }

    private ChatMessage statusQuote(String text) {
        return new ChatMessage("", contactUin, text, 0, true, true, ChatMessage.Delivery.NONE);
    }

    private void requestChatStatusText(Contact contact) {
        String status = contact.getXStatus();
        if (status == null || status.equalsIgnoreCase("None") || "Offline".equalsIgnoreCase(contact.getStatus())
                || !AppState.get(this).isConnected()) {
            requestedXStatus = "";
            return;
        }
        if (status.equals(requestedXStatus) || !contact.getXStatusText().chars().allMatch(Character::isWhitespace)) return;
        requestedXStatus = status;
        new Thread(() -> {
            try {
                IcqGateway.get(this).requestExtendedStatusText(contactUin, () -> runOnUiThread(() -> {
                    if (observingContactStatus) refreshChatHeader();
                }));
            } catch (java.io.IOException ex) {
                AppLogger.logWarn("CHAT", "Could not read the extended status text", ex);
            }
        }, "chat-status-text").start();
    }

    private void requestMissingContactName() {
        Contact contact = AppState.get(this).findContact(contactUin);
        if (contact == null || !contactUin.equals(contact.getName()) || !AppState.get(this).isConnected()) return;
        new Thread(() -> {
            try {
                IcqGateway.get(this).refreshContactNickname(contactUin);
            } catch (java.io.IOException ex) {
                AppLogger.logWarn("CHAT", "Could not load the contact nickname", ex);
            }
        }, "chat-contact-name").start();
    }

    private void requestMissingGroupMembers() {
        var chats = org.jimm.android.net.GroupChats.active(this);
        if (!isGroupChat() || chats.closed(contactUin) || !chats.members(contactUin).isEmpty()
                || !AppState.get(this).isConnected()
                || IcqGateway.pendingAuthorizationReason(this, contactUin) != null) return;
        String scope = anchorScope;
        new Thread(() -> {
            try {
                IcqGateway.get(this).sendGroupCommand(draftOwner, scope, contactUin, "%MEMBERS");
            } catch (java.io.IOException ex) {
                AppLogger.logWarn("GROUP", "Could not load group members for mentions", ex);
            }
        }, "load-mention-members").start();
    }

    private void loadGroupAuthors() {
        if (!isGroupChat() || !AppState.get(this).isConnected()) return;
        var pending = new java.util.ArrayList<String>();
        for (ChatMessage message : currentMessages) {
            String author = message.getAuthor();
            if (!author.isEmpty() && groupAuthors.add(author)) pending.add(author);
            for (String uin : org.jimm.android.net.GroupChats.eventMembers(message)) {
                if (groupAuthors.add(uin)) pending.add(uin);
            }
        }
        if (pending.isEmpty()) return;
        new Thread(() -> {
            for (String uin : pending) {
                if (isDestroyed() || !anchorScope.equals(AppState.get(this).historyScope())) break;
                try {
                    IcqGateway.get(this).refreshContactNickname(uin);
                } catch (java.io.IOException ex) {
                    AppLogger.logWarn("GROUP", "Could not load author profile: " + uin, ex);
                }
            }
        }, "group-authors").start();
    }

    private void refreshMessages() {
        if (!profileId.equals(AccountStore.profile(this))) return;
        newestMessageInView = 0;
        refreshChatHeader();
        boolean pending = !IcqGateway.quietAuthorizationRequests(this)
                && IcqGateway.pendingAuthorizationReason(this, contactUin) != null;
        authorizationButton.setVisibility(pending ? View.VISIBLE : View.GONE);
        authorizationButton.setEnabled(pending && !sendingAuthorizationReply);
        addContactButton.setVisibility(!isGroupChat() && AddRosterContact.canAdd(this, draftOwner, contactUin)
                ? View.VISIBLE : View.GONE);
        AppState state = AppState.get(this);
        String requestedAnchor = anchorId;
        String scope = anchorScope;
        String activeScope = state.historyScope();
        boolean lookUpUnread = locateFirstUnread;
        boolean preferUnread = useUnreadAsAnchor;
        int limit = visibleMessages;
        int request = ++historyRequest;
        if (pendingHistory != null) pendingHistory.cancel(false);
        pendingHistory = HISTORY_WORKER.submit(() -> {
            ChatMessage firstUnread = lookUpUnread ? state.firstUnreadMessage(contactUin) : null;
            String resolvedAnchor = firstUnread != null && preferUnread ? firstUnread.getId() : requestedAnchor;
            ChatMessage fallback = null;
            boolean offerAnchor = resolvedAnchor != null && resolvedAnchor.startsWith("file-offer-");
            if (resolvedAnchor != null && resolvedAnchor.startsWith("file-")) {
                var transfer = FileTransfers.find(profileId, resolvedAnchor.substring(offerAnchor ? 11 : 5));
                if (transfer != null && contactUin.equals(transfer.peer())) {
                    fallback = ChatMessage.systemNotice(resolvedAnchor, contactUin, transferText(transfer),
                            transfer.created(), transfer.incoming(), true);
                }
            }
            var latest = state.getMessagesFor(contactUin, resolvedAnchor == null ? limit + 1 : 1);
            var results = resolvedAnchor == null ? latest
                    : state.getMessageContext(scope, contactUin, resolvedAnchor, limit, fallback);
            boolean missing = resolvedAnchor != null && results.isEmpty();
            if (missing) results = state.getMessagesFor(contactUin, limit + 1);
            int unread = state.unreadCount(contactUin);
            var loaded = results;
            long through = 0;
            if (unread > 0 && !loaded.isEmpty()) {
                var last = loaded.get(loaded.size() - 1);
                if (resolvedAnchor == null || missing
                        || !latest.isEmpty() && last.getId().equals(latest.get(0).getId())) {
                    through = last.getTimestamp();
                }
            }
            long readThrough = through;
            runOnUiThread(() -> {
                if (request != historyRequest || isFinishing() || isDestroyed()
                        || !profileId.equals(AccountStore.profile(this))
                        || !activeScope.equals(state.historyScope())) return;
                if (lookUpUnread) {
                    locateFirstUnread = false;
                    useUnreadAsAnchor = false;
                    unreadId = firstUnread == null ? null : firstUnread.getId();
                    anchorId = resolvedAnchor;
                }
                if (missing) {
                    anchorId = null;
                    chatNavigation.edit().remove(navigationKey + "position").apply();
                    Toast.makeText(this, R.string.ui_message_is_no_longer_available, Toast.LENGTH_SHORT).show();
                }
                renderMessages(loaded, unread, readThrough);
            });
        });
    }

    private void renderMessages(java.util.List<ChatMessage> loaded, int unread, long readThrough) {
        int first = Math.max(0, chatList.getFirstVisiblePosition() - 1);
        String previousId = currentMessages != null && first < currentMessages.size()
                ? currentMessages.get(first).getId() : null;
        View topRow = chatList.getChildAt(chatList.getFirstVisiblePosition() == 0 ? 1 : 0);
        int top = topRow == null ? 0 : topRow.getTop();
        boolean atBottom = currentMessages == null || chatList.getLastVisiblePosition() >= currentMessages.size();
        boolean reposition = anchorId != null && !anchorId.equals(positionedAnchor);
        currentMessages = new java.util.ArrayList<>(loaded);
        updateUnreadBadge(unread);
        loadGroupAuthors();
        boolean hasOlder = currentMessages.size() > visibleMessages;
        if (anchorId == null && hasOlder) currentMessages.remove(0);
        java.util.ArrayList<ChatMessage> withTransfers = new java.util.ArrayList<>(currentMessages);
        for (org.jimm.android.net.FileTransfers.Row row :
                org.jimm.android.net.FileTransfers.rowsFor(profileId)) {
            if (!contactUin.equals(row.peer()) || row.incoming()) continue;
            String status = transferText(row);
            boolean exists = false;
            for (ChatMessage message : withTransfers) {
                if (message.getId().equals("file-" + row.id())) exists = true;
            }
            if (!exists) {
                withTransfers.add(ChatMessage.systemNotice("file-" + row.id(), contactUin,
                        status, row.created(), false, true));
            } else {
                for (int i = 0; i < withTransfers.size(); i++) {
                    ChatMessage message = withTransfers.get(i);
                    if (message.getId().equals("file-" + row.id()) && message.getAttachment().isEmpty()) {
                        withTransfers.set(i, ChatMessage.systemNotice("file-" + row.id(), contactUin,
                                status, row.created(), false, true));
                        break;
                    }
                }
            }
        }
        currentMessages = withTransfers;
        withTransfers.sort(AppState.MESSAGE_ORDER);
        olderMessages.setVisibility(hasOlder ? View.VISIBLE : View.GONE);
        chatList.setTranscriptMode(ListView.TRANSCRIPT_MODE_DISABLED);
        chatList.setAdapter(new ChatMessageAdapter(this, currentMessages, anchorId, unreadId, groupPreviews::get));
        chatList.removeCallbacks(decryptVisibleGroupRows);
        chatList.post(decryptVisibleGroupRows);
        positionedAnchor = anchorId;
        String keep = reposition ? anchorId : previousId;
        if (reposition || anchorId != null || !atBottom) {
            for (int i = 0; i < currentMessages.size(); i++) {
                if (currentMessages.get(i).getId().equals(keep)) {
                    int index = i;
                    chatList.post(() -> chatList.setSelectionFromTop(index + 1, reposition ? 0 : top));
                    break;
                }
            }
        } else {
            chatList.setSelection(currentMessages.size());
        }
        if (readThrough != 0) {
            long timestamp = readThrough;
            var rendered = currentMessages;
            androidx.core.view.OneShotPreDrawListener.add(chatList, () -> {
                if (rendered != currentMessages) return;
                newestMessageInView = timestamp;
                if (chatList.getChildCount() > 0 && chatList.getLastVisiblePosition() >= rendered.size()) {
                    readVisibleLatest();
                }
            });
        }
        chatStatus.setText(currentMessages.isEmpty() ? getString(R.string.ui_ready)
                : getString(R.string.label_messages_1_d, currentMessages.size()));
    }

    private String transferText(FileTransfers.Row row) {
        if (row.phase() == FileTransfers.Phase.FINISHED) {
            if (row.incoming()) {
                return getString(R.string.transfer_from, row.peer()) + " · " + row.name()
                        + " — " + UiErrors.describe(this, row.result());
            }
            if ("File sent".equals(row.result())) return getString(R.string.transfer_finished) + " · " + row.name();
            return getString(R.string.transfer_failed) + " · " + row.name() + " — " + UiErrors.describe(this, row.result());
        }
        if (row.phase() == FileTransfers.Phase.CANCELLING) {
            return getString(R.string.transfer_cancelling) + " · " + row.name();
        }
        int percent = row.total() > 0 ? (int) (row.bytes() * 100L / row.total()) : 0;
        return getString(row.incoming() ? R.string.transfer_receiving : R.string.transfer_sending, row.name())
                + " · " + percent + "%";
    }

    private void saveReadingPosition() {
        if (currentMessages == null || currentMessages.isEmpty()
                || !AppState.get(this).historyScope().equals(anchorScope)) return;
        var editor = chatNavigation.edit();
        if (anchorId == null && chatList.getLastVisiblePosition() >= currentMessages.size()) {
            editor.remove(navigationKey + "position");
        } else {
            int first = Math.min(currentMessages.size() - 1, Math.max(0, chatList.getFirstVisiblePosition() - 1));
            editor.putString(navigationKey + "position", currentMessages.get(first).getId());
        }
        editor.apply();
    }

    private void jumpToLatest() {
        useUnreadAsAnchor = false;
        anchorId = null;
        unreadId = null;
        visibleMessages = PAGE_SIZE;
        currentMessages = null;
        refreshMessages();
    }

    private void jumpToMessage(String id) {
        useUnreadAsAnchor = false;
        anchorScope = AppState.get(this).historyScope();
        anchorId = id;
        positionedAnchor = null;
        visibleMessages = PAGE_SIZE;
        refreshMessages();
    }

    private void chooseChatDate() {
        var date = java.util.Calendar.getInstance();
        new android.app.DatePickerDialog(this, (picker, year, month, day) -> {
            date.clear();
            date.set(year, month, day);
            long start = date.getTimeInMillis();
            date.add(java.util.Calendar.DAY_OF_MONTH, 1);
            long end = date.getTimeInMillis();
            AppState state = AppState.get(this);
            String scope = state.historyScope();
            HISTORY_WORKER.execute(() -> {
                ChatMessage first = state.firstMessageOnDate(contactUin, start, end);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !scope.equals(state.historyScope())) return;
                    if (first == null) chatStatus.setText(R.string.chat_no_messages_on_date);
                    else jumpToMessage(first.getId());
                });
            });
        }, date.get(java.util.Calendar.YEAR), date.get(java.util.Calendar.MONTH),
                date.get(java.util.Calendar.DAY_OF_MONTH)).show();
    }

    private void showQuote(ChatMessage message) {
        quote = message;
        View panel = findViewById(R.id.chatQuotePanel);
        panel.setVisibility(message == null ? View.GONE : View.VISIBLE);
        if (message != null) ((TextView) findViewById(R.id.chatQuoteText)).setText(quoteExcerpt(message));
    }

    private static String quoteExcerpt(ChatMessage message) {
        String text = message.getText().replaceAll("\\s+", " ").trim();
        int length = text.codePointCount(0, text.length());
        return length <= 120 ? text : text.substring(0, text.offsetByCodePoints(0, 120)) + "…";
    }

    private void showMessageContextMenu(ChatMessage message) {
        String scope = AppState.get(this).historyScope();
        var actions = new java.util.ArrayList<ChatAction>();
        if (GroupAttachments.isAttachment(message)) {
            actions.add(new ChatAction(getString(R.string.group_file_download), R.drawable.ic_send_file,
                    () -> saveGroupAttachment(message)));
        }
        if (message.isProtectedText()) {
            actions.add(new ChatAction(getString(R.string.chat_open_protected), R.drawable.ic_menu_dialog_password,
                    () -> showProtectedMessage(message)));
        } else if (!message.isSystem()) {
            actions.add(new ChatAction(getString(R.string.chat_reply_quote), R.drawable.ic_chat_reply, () -> {
                showQuote(message);
                chatInput.requestFocus();
            }));
            String original = chatNavigation.getString(navigationKey + "reply/" + message.getId(), null);
            if (original != null) {
                actions.add(new ChatAction(getString(R.string.chat_open_original), R.drawable.ic_menu_messages,
                        () -> jumpToMessage(original)));
            }
        }
        if (!message.isSystem() && !message.isProtectedText() && org.jimm.android.net.GroupChats.active(this).canPin(contactUin, draftOwner)) {
            actions.add(new ChatAction(getString(R.string.group_pin_message), R.drawable.ic_chat_pin, () ->
                    new Thread(() -> {
                        try {
                            IcqGateway.get(this).pinGroupMessage(draftOwner, scope, contactUin, message.getText());
                        } catch (java.io.IOException ex) {
                            runOnUiThread(() -> Toast.makeText(this, UiErrors.describe(this, ex), Toast.LENGTH_LONG).show());
                        }
                    }, "pin-group-message").start()));
        }
        boolean bookmarked = MessageBookmarks.contains(this, scope, message);
        actions.add(new ChatAction(getString(bookmarked ? R.string.chat_remove_bookmark : R.string.chat_add_bookmark),
                R.drawable.ic_chat_bookmark, () -> MessageBookmarks.setBookmarked(this, scope, message, !bookmarked)));
        if (!message.isProtectedText()) actions.add(new ChatAction(getString(R.string.label_copy_text), R.drawable.ic_contact_copy,
                () -> copyMessageText(message)));
        var delivery = message.getDelivery();
        if (delivery == ChatMessage.Delivery.QUEUED) {
            actions.add(new ChatAction(getString(R.string.chat_cancel_send), R.drawable.ic_chat_cancel,
                    () -> cancelSend(scope, message)));
        }
        if (delivery == ChatMessage.Delivery.FAILED || delivery == ChatMessage.Delivery.UNKNOWN) {
            actions.add(new ChatAction(getString(R.string.ui_retry_sending), R.drawable.ic_send,
                    () -> retryMessage(message)));
        }
        actions.add(new ChatAction(getString(R.string.label_delete_message), R.drawable.ic_contact_delete,
                () -> deleteMessage(message)));
        var entries = new java.util.ArrayList<MenuEntry>(actions.size());
        for (ChatAction action : actions) entries.add(action.entry());
        new MaterialAlertDialogBuilder(this)
                .setTitle(message.isSystem() ? R.string.chat_system_notice
                        : message.isIncoming() ? R.string.chat_incoming : R.string.chat_outgoing)
                .setAdapter(new MenuEntryAdapter(this, entries, true),
                        (d, which) -> actions.get(which).action().run()).show();
    }

    private void cancelSend(String scope, ChatMessage message) {
        new Thread(() -> {
            boolean cancelled = IcqGateway.get(this).cancelQueuedMessage(scope, message);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                refreshMessages();
                chatStatus.setText(cancelled ? R.string.chat_send_cancelled : R.string.chat_already_submitted);
            });
        }, "cancel-chat-send").start();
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
        copyText("chat-message", org.jimm.android.net.GroupChats.active(this).displayText(this, message),
                R.string.ui_message_copied);
    }

    private void copyText(String label, String text, int confirmation) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            chatStatus.setText(confirmation);
        }
    }

    private void deleteMessage(ChatMessage message) {
        var gateway = IcqGateway.get(this);
        String scope = AppState.get(this).historyScope();
        var dialog = new MaterialAlertDialogBuilder(this).setTitle(R.string.label_delete_message)
                .setNegativeButton(android.R.string.cancel, null);
        var everyone = new androidx.appcompat.widget.AppCompatCheckBox(this);
        everyone.setText(isGroupChat() ? R.string.chat_delete_group_everyone : R.string.chat_delete_everyone);
        if (gateway.canRecall(message)) dialog.setView(org.jimm.android.ui.FormFields.dialogContent(everyone));
        dialog.setPositiveButton(android.R.string.ok, (d, w) -> {
            if (everyone.isChecked()) {
                gateway.recallMessage(message, success -> runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing() || !scope.equals(AppState.get(this).historyScope())) return;
                    if (success) finishMessageDeletion(scope, message);
                    else Toast.makeText(this, R.string.chat_recall_failed, Toast.LENGTH_LONG).show();
                }));
                return;
            }
            finishMessageDeletion(scope, message);
        }).show();
    }

    private void finishMessageDeletion(String scope, ChatMessage message) {
        AppState state = AppState.get(this);
        state.removeMessageById(scope, message.getId());
        MessageBookmarks.setBookmarked(this, scope, message, false);
        refreshMessages();
        chatStatus.setText(R.string.ui_message_deleted);
    }

    private static final java.util.concurrent.Executor GROUP_CRYPTO = new java.util.concurrent.ThreadPoolExecutor(
            1, 1, 0, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.ArrayBlockingQueue<>(1));

    private final android.util.LruCache<String, String> groupPreviews = new android.util.LruCache<>(64);
    private final Runnable decryptVisibleGroupRows = this::decryptVisibleGroupRows;
    private volatile int groupPreviewGeneration;
    private boolean decryptingGroupRows;

    private void clearGroupPreviews() {
        groupPreviewGeneration++;
        groupPreviews.evictAll();
        chatList.removeCallbacks(decryptVisibleGroupRows);
    }

    private void refreshBoundMessages() {
        if (chatList.getAdapter() instanceof android.widget.HeaderViewListAdapter wrapped
                && wrapped.getWrappedAdapter() instanceof ChatMessageAdapter adapter) {
            adapter.notifyDataSetChanged();
        }
    }

    private void decryptVisibleGroupRows() {
        if (decryptingGroupRows || !observingContactStatus || currentMessages == null
                || !profileId.equals(AccountStore.profile(this)) || !GroupDialogPassword.configured(this, profileId, contactUin)) return;
        var pending = new java.util.ArrayList<ChatMessage>();
        for (int i = Math.max(0, chatList.getFirstVisiblePosition() - 1);
             i < currentMessages.size() && i < chatList.getLastVisiblePosition() && pending.size() < 4; i++) {
            var message = currentMessages.get(i);
            if (message.isProtectedText() && !message.getAuthor().isEmpty()
                    && groupPreviews.get(message.getId()) == null) pending.add(message);
        }
        if (pending.isEmpty()) return;
        int generation = groupPreviewGeneration;
        decryptingGroupRows = true;
        try {
            GROUP_CRYPTO.execute(() -> {
                var decoded = new java.util.HashMap<String, String>();
                byte[] password = null;
                try {
                    if (generation == groupPreviewGeneration) password = GroupDialogPassword.read(this, profileId, contactUin);
                    for (var message : pending) {
                        if (password == null || generation != groupPreviewGeneration) break;
                        String clear = "";
                        try {
                            clear = org.jimm.android.net.GroupProtectedText.decrypt(contactUin, message.getAuthor(),
                                    password, message.getText());
                        } catch (java.security.GeneralSecurityException | java.nio.charset.CharacterCodingException ignored) { }
                        decoded.put(message.getId(), clear);
                    }
                } catch (IllegalArgumentException ex) {
                    for (var message : pending) decoded.put(message.getId(), "");
                } finally {
                    if (password != null) java.util.Arrays.fill(password, (byte) 0);
                    runOnUiThread(() -> {
                        decryptingGroupRows = false;
                        if (!observingContactStatus || isFinishing() || isDestroyed()
                                || !profileId.equals(AccountStore.profile(this))) return;
                        if (generation == groupPreviewGeneration) {
                            decoded.forEach(groupPreviews::put);
                            if (!decoded.isEmpty()) refreshBoundMessages();
                        }
                        chatList.post(decryptVisibleGroupRows);
                    });
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ex) {
            decryptingGroupRows = false;
            chatList.postDelayed(decryptVisibleGroupRows, 300);
        }
    }

    private void groupPasswordTask(byte[] password, java.util.function.Consumer<byte[]> task) {
        byte[] copy = password.clone();
        try {
            GROUP_CRYPTO.execute(() -> {
                try { task.accept(copy); }
                finally { java.util.Arrays.fill(copy, (byte) 0); }
            });
        } catch (java.util.concurrent.RejectedExecutionException ex) {
            java.util.Arrays.fill(copy, (byte) 0);
            sendingMessage = false;
            Toast.makeText(this, R.string.group_crypto_busy, Toast.LENGTH_SHORT).show();
        }
    }

    private void sendProtectedGroupMessage(String composed, String text, ChatMessage repliedTo) {
        var gateway = IcqGateway.get(this);
        if (!gateway.supportsProtectedGroup(contactUin)) {
            requestGroupExtensions();
            Toast.makeText(this, R.string.group_protected_unavailable, Toast.LENGTH_LONG).show();
            return;
        }
        if (text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 2048) {
            Toast.makeText(this, R.string.group_protected_limit, Toast.LENGTH_LONG).show();
            return;
        }
        java.util.function.Consumer<byte[]> submit = password -> {
            sendingMessage = true;
            String scope = anchorScope;
            groupPasswordTask(password, secret -> {
                boolean submitted;
                try {
                    String payload = org.jimm.android.net.GroupProtectedText.encrypt(contactUin, draftOwner, secret, text);
                    gateway.sendProtectedGroup(draftOwner, scope, contactUin, payload);
                    submitted = true;
                } catch (java.io.IOException | java.security.GeneralSecurityException ex) {
                    submitted = false;
                }
                boolean sent = submitted;
                runOnUiThread(() -> {
                    sendingMessage = false;
                    if (isFinishing() || isDestroyed() || !profileId.equals(AccountStore.profile(this))) return;
                    if (sent) {
                        if (chatInput.getText().toString().equals(composed)) chatInput.setText("");
                        if (quote == repliedTo) showQuote(null);
                        jumpToLatest();
                    } else Toast.makeText(this, R.string.group_protected_failed, Toast.LENGTH_LONG).show();
                });
            });
        };
        if (dialogPasswordConfigured(true)) {
            try {
                byte[] password = GroupDialogPassword.read(this, profileId, contactUin);
                try { submit.accept(password); }
                finally { java.util.Arrays.fill(password, (byte) 0); }
            } catch (IllegalArgumentException ex) {
                Toast.makeText(this, R.string.group_protected_failed, Toast.LENGTH_LONG).show();
            }
        } else {
            askMessagePassword(R.string.chat_send_protected, true, submit);
        }
    }

    private void requestGroupExtensions() {
        if (!isGroupChat() || !AppState.get(this).isConnected()) return;
        String scope = anchorScope;
        new Thread(() -> {
            try { IcqGateway.get(this).sendGroupCommand(draftOwner, scope, contactUin, "%HELP"); }
            catch (java.io.IOException ignored) { }
        }, "group-extension-check").start();
    }

    private static final java.nio.charset.Charset QIP_TEXT = java.nio.charset.Charset.forName("windows-1251");

    private boolean dialogPasswordConfigured(boolean group) {
        return group ? GroupDialogPassword.configured(this, profileId, contactUin)
                : org.jimm.android.net.ChatProtection.isProtected(this, contactUin);
    }

    private void configureDialogPassword() {
        boolean group = isGroupChat();
        if (dialogPasswordConfigured(group)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.chat_dialog_password_remove)
                    .setMessage(R.string.chat_dialog_password_remove_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.chat_dialog_password_remove, (dialog, which) -> {
                        if (!profileId.equals(AccountStore.profile(this))) return;
                        try {
                            if (group) GroupDialogPassword.save(this, profileId, contactUin, "");
                            else org.jimm.android.net.ChatProtection.clearPassword(this, contactUin);
                        } catch (IllegalArgumentException ex) {
                            Toast.makeText(this, R.string.group_password_storage_failed, Toast.LENGTH_LONG).show();
                            return;
                        }
                        clearGroupPreviews();
                        refreshBoundMessages();
                        Toast.makeText(this, R.string.chat_dialog_password_removed, Toast.LENGTH_SHORT).show();
                    }).show();
            return;
        }

        var input = new EditText(this);
        input.setSingleLine(true);
        input.setSaveEnabled(false);
        input.setHint(R.string.chat_message_password);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        }
        var dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.chat_dialog_password_set)
                .setView(org.jimm.android.ui.FormFields.dialogContent(input))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, null).show();
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = input.getText().toString();
            if (value.isEmpty() || !group && !QIP_TEXT.newEncoder().canEncode(value)) {
                input.setError(getString(group ? R.string.group_password_required : R.string.chat_protected_password_required));
                return;
            }
            if (!profileId.equals(AccountStore.profile(this))) return;
            try {
                if (group) GroupDialogPassword.save(this, profileId, contactUin, value);
                else org.jimm.android.net.ChatProtection.setPassword(this, contactUin, value);
            } catch (IllegalArgumentException ex) {
                input.setError(getString(R.string.group_password_storage_failed));
                return;
            }
            input.getText().clear();
            dialog.dismiss();
            clearGroupPreviews();
            refreshBoundMessages();
            chatList.post(decryptVisibleGroupRows);
            Toast.makeText(this, R.string.chat_dialog_password_set_done, Toast.LENGTH_SHORT).show();
        });
    }

    private void sendProtectedMessage() {
        if (sendingMessage) return;
        String composed = chatInput.getText().toString();
        String text = composed.trim();
        if (text.isEmpty()) {
            Toast.makeText(this, R.string.ui_type_message, Toast.LENGTH_SHORT).show();
            return;
        }
        ChatMessage repliedTo = quote;
        String output = repliedTo == null ? text : "> " + quoteExcerpt(repliedTo) + "\n\n" + text;
        if (isGroupChat()) {
            sendProtectedGroupMessage(composed, output, repliedTo);
            return;
        }
        if (output.length() > 5000 || !QIP_TEXT.newEncoder().canEncode(output)) {
            Toast.makeText(this, R.string.chat_protected_text_limit, Toast.LENGTH_LONG).show();
            return;
        }
        askMessagePassword(R.string.chat_send_protected, password -> {
            String ciphertext = android.util.Base64.encodeToString(org.jimm.legacy.protocol.QipProtectedText.transform(
                    output.getBytes(QIP_TEXT), password, true), android.util.Base64.NO_WRAP);
            sendingMessage = true;
            new Thread(() -> {
                try {
                    IcqGateway.get(this).sendQipProtected(draftOwner, anchorScope, contactUin, ciphertext);
                    runOnUiThread(() -> {
                        sendingMessage = false;
                        if (isFinishing() || isDestroyed()) return;
                        if (chatInput.getText().toString().equals(composed)) chatInput.setText("");
                        if (quote == repliedTo) showQuote(null);
                        jumpToLatest();
                    });
                } catch (Exception ex) {
                    runOnUiThread(() -> {
                        sendingMessage = false;
                        if (!isFinishing() && !isDestroyed()) {
                            Toast.makeText(this, UiErrors.describe(this, ex), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }, "qip-protected-send").start();
        });
    }

    private void showProtectedMessage(ChatMessage message) {
        if (!message.getAuthor().isEmpty()) {
            if (dialogPasswordConfigured(true)) {
                try {
                    byte[] saved = GroupDialogPassword.read(this, profileId, contactUin);
                    try { openGroupProtectedMessage(message, saved, true); }
                    finally { java.util.Arrays.fill(saved, (byte) 0); }
                    return;
                } catch (IllegalArgumentException ignored) {
                    // Ask for the password when the stored credential is unavailable.
                }
            }
            askMessagePassword(R.string.chat_open_protected, true, password -> openGroupProtectedMessage(message, password, false));
            return;
        }
        String stored = org.jimm.android.net.ChatProtection.decrypt(this, message.getContactUin(), message.getText());
        if (stored != null) {
            showProtectedText(stored);
            return;
        }
        askMessagePassword(R.string.chat_open_protected, password -> {
            try {
                byte[] cipher = android.util.Base64.decode(message.getText(), android.util.Base64.NO_WRAP);
                showProtectedText(new String(org.jimm.legacy.protocol.QipProtectedText.transform(cipher, password, false), QIP_TEXT));
            } catch (IllegalArgumentException ex) {
                Toast.makeText(this, R.string.chat_protected_invalid, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void openGroupProtectedMessage(ChatMessage message, byte[] password, boolean savedPassword) {
        groupPasswordTask(password, secret -> {
            String clear = null;
            try {
                clear = org.jimm.android.net.GroupProtectedText.decrypt(contactUin, message.getAuthor(), secret,
                        message.getText());
            } catch (java.security.GeneralSecurityException | java.nio.charset.CharacterCodingException ignored) { }
            String result = clear;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !profileId.equals(AccountStore.profile(this))) return;
                if (result != null) showProtectedText(result);
                else if (savedPassword) askMessagePassword(R.string.chat_open_protected, true,
                        retry -> openGroupProtectedMessage(message, retry, false));
                else Toast.makeText(this, R.string.chat_protected_invalid, Toast.LENGTH_LONG).show();
            });
        });
    }

    private void showProtectedText(String text) {
        new MaterialAlertDialogBuilder(this).setTitle(R.string.chat_protected_message).setMessage(text)
                .setPositiveButton(R.string.screen_close, null)
                .setNeutralButton(R.string.label_copy_text, (d, w) -> {
                    ClipboardManager clipboard = getSystemService(ClipboardManager.class);
                    if (clipboard == null) return;
                    ClipData data = ClipData.newPlainText("chat-message", text);
                    var extras = new android.os.PersistableBundle();
                    extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                    data.getDescription().setExtras(extras);
                    clipboard.setPrimaryClip(data);
                    Toast.makeText(this, R.string.ui_message_copied, Toast.LENGTH_SHORT).show();
                }).show();
    }

    private void askMessagePassword(int title, java.util.function.Consumer<byte[]> callback) {
        askMessagePassword(title, false, callback);
    }

    private void askMessagePassword(int title, boolean group, java.util.function.Consumer<byte[]> callback) {
        var input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(R.string.chat_message_password);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        }
        input.setSaveEnabled(false);
        var dialog = new MaterialAlertDialogBuilder(this).setTitle(title)
                .setView(org.jimm.android.ui.FormFields.dialogContent(input))
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null).show();
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = input.getText().toString();
            if (value.isEmpty() || !group && !QIP_TEXT.newEncoder().canEncode(value)) {
                input.setError(getString(group ? R.string.group_password_required : R.string.chat_protected_password_required));
                return;
            }
            byte[] password = value.getBytes(group ? java.nio.charset.StandardCharsets.UTF_8 : QIP_TEXT);
            input.getText().clear();
            dialog.dismiss();
            try {
                callback.accept(password);
            } finally {
                java.util.Arrays.fill(password, (byte) 0);
            }
        });
    }

    private void sendMessage() {
        if (sendingMessage) return;
        String composed = chatInput.getText().toString();
        String text = composed.trim();
        if (text.isEmpty()) {
            chatStatus.setText(R.string.ui_type_message);
            return;
        }

        if (!profileId.equals(AccountStore.profile(this))) return;
        chatInput.removeCallbacks(typingIdle);
        setTypingEvent(0);
        sendingMessage = true;
        chatStatus.setText(R.string.ui_sending);
        ChatMessage repliedTo = quote;
        String outgoingText = repliedTo == null ? text : "> " + quoteExcerpt(repliedTo) + "\n\n" + text;
        if (isGroupChat() && dialogPasswordConfigured(true)) {
            sendingMessage = false;
            sendProtectedGroupMessage(composed, outgoingText, repliedTo);
            return;
        }
        if (!isGroupChat()) {
            String ciphertext = org.jimm.android.net.ChatProtection.encrypt(this, contactUin, outgoingText);
            if (ciphertext != null) {
                sendingMessage = true;
                chatStatus.setText(R.string.ui_sending);
                ChatMessage protectedReply = repliedTo;
                new Thread(() -> {
                    try {
                        IcqGateway.get(this).sendQipProtected(draftOwner, anchorScope, contactUin, ciphertext);
                        runOnUiThread(() -> {
                            sendingMessage = false;
                            if (drafts != null && composed.equals(drafts.getString(draftKey, ""))) drafts.edit().remove(draftKey).apply();
                            if (isDestroyed() || isFinishing()) return;
                            if (chatInput.getText().toString().equals(composed)) chatInput.setText("");
                            if (quote == protectedReply) showQuote(null);
                            jumpToLatest();
                            chatStatus.setText(getString(R.string.chat_send_done));
                        });
                    } catch (Exception ex) {
                        runOnUiThread(() -> {
                            sendingMessage = false;
                            chatStatus.setText(getString(R.string.chat_send_error, UiErrors.describe(this, ex)));
                        });
                    }
                }, "send-protected-message").start();
                return;
            }
        }
        new Thread(() -> {
            try {
                ChatMessage message;
                if (isGroupChat()) {
                    IcqGateway.get(this).sendGroupCommand(draftOwner, anchorScope, contactUin, "%MESSAGE:" + outgoingText);
                    message = null;
                } else {
                    message = IcqGateway.get(this).sendTextMessage(contactUin, outgoingText, draftOwner);
                }
                if (repliedTo != null && !repliedTo.getId().isEmpty() && message != null) {
                    chatNavigation.edit().putString(navigationKey + "reply/" + message.getId(),
                            repliedTo.getId()).apply();
                }
                runOnUiThread(() -> {
                    sendingMessage = false;
                    if (drafts != null && composed.equals(drafts.getString(draftKey, ""))) {
                        drafts.edit().remove(draftKey).apply();
                    }
                    if (isDestroyed() || isFinishing()) return;
                    if (chatInput.getText().toString().equals(composed)) chatInput.setText("");
                    if (quote == repliedTo) showQuote(null);
                    jumpToLatest();
                    if (message == null) {
                        chatStatus.setText(R.string.group_command_sent);
                        return;
                    }
                    chatStatus.setText(message.getDelivery().text(this));
                    if (message.getDelivery() == ChatMessage.Delivery.QUEUED) {
                        String scope = anchorScope;
                        com.google.android.material.snackbar.Snackbar
                                .make(chatList, R.string.label_queued, 4800)
                                .setAction(R.string.chat_cancel_send, v -> cancelSend(scope, message))
                                .show();
                    }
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

    private ChatMessage pendingGroupDownload;
    private final androidx.activity.result.ActivityResultLauncher<String> groupFileDestination =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.CreateDocument(
                    "application/octet-stream"), uri -> {
                        ChatMessage message = pendingGroupDownload;
                        pendingGroupDownload = null;
                        if (uri == null || message == null || !profileId.equals(AccountStore.profile(this))) return;
                        GroupAttachments.download(this, message, uri, this::showGroupFileOutcome);
                    });

    private void saveGroupAttachment(ChatMessage message) {
        if (GroupAttachments.endpoint(this).isEmpty()) {
            showGroupFileOutcome(R.string.group_webapi_required);
            return;
        }
        pendingGroupDownload = message;
        groupFileDestination.launch(message.getText());
    }

    private void showGroupFileOutcome(int result) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed() && profileId.equals(AccountStore.profile(this))) {
                Toast.makeText(this, result, Toast.LENGTH_LONG).show();
                refreshMessages();
            }
        });
    }

    private void sendFileDirect() {
        filePicker.launch(new String[]{"*/*"});
    }

    private void sendSelectedFile(android.net.Uri file) {
        if (file == null || !profileId.equals(AccountStore.profile(this))) return;
        Contact contact = AppState.get(this).findContact(contactUin);
        if (contact == null) {
            chatStatus.setText(R.string.ui_contact_not_found);
            return;
        }
        AttachmentPreview.show(this, draftOwner, contact, java.util.Arrays.asList(file), details -> {
            if (!profileId.equals(AccountStore.profile(this))) return;
            if (isGroupChat()) {
                GroupAttachments.upload(this, contactUin, details.get(0), this::showGroupFileOutcome);
                return;
            }
            FileTransfers.enqueue(this, profileId, contact, file, details.get(0).name());
            chatStatus.setText(getString(R.string.transfer_starting) + " · " + details.get(0).name());
            refreshChatFileTransfer();
        });
    }
}
