package org.jimm.android;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.MenuCompat;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.ChatMessage;
import org.jimm.android.model.Contact;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.net.PendingFileOffer;
import org.jimm.android.state.AppState;
import org.jimm.android.ui.ChatMessageAdapter;

import java.util.List;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class ChatActivity extends AppCompatActivity implements IcqGateway.FileOfferDelegate {
    public static final String EXTRA_CONTACT_UIN = "contact_uin";

    private String contactUin;
    private TextView chatStatus;
    private ListView chatList;
    private EditText chatInput;
    private List<ChatMessage> currentMessages;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        contactUin = getIntent().getStringExtra(EXTRA_CONTACT_UIN);
        if (contactUin == null) {
            contactUin = "";
        }

        TextView title = findViewById(R.id.chatTitle);
        chatStatus = findViewById(R.id.chatStatus);
        chatList = findViewById(R.id.chatList);
        chatInput = findViewById(R.id.chatInput);
        ImageButton backButton = findViewById(R.id.chatBackButton);
        ImageButton sendButton = findViewById(R.id.chatSendButton);
        ImageButton chatMenuButton = findViewById(R.id.chatMenuButton);

        AppState state = AppState.get(this);
        Contact contact = state.findContact(contactUin);
        if (title != null) {
            title.setText(contact == null ? ("Chat " + contactUin) : ("Chat: " + contact.getName()));
        }

        if (backButton != null) {
            backButton.setOnClickListener(v -> finish());
        }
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
                if (currentMessages == null || position < 0 || position >= currentMessages.size()) {
                    return false;
                }
                showMessageContextMenu(currentMessages.get(position));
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
        super.onPause();
        IcqGateway.setIncomingMessageDelegate(null);
        IcqGateway.unregisterFileOfferDelegate(this);
    }

    @Override
    public void onFileOffer(PendingFileOffer offer) {
        runOnUiThread(() -> {
            String sizeStr = offer.getTotalSize() > 0 ? " (" + offer.getTotalSize() + " bytes)" : "";
            new AlertDialog.Builder(this)
                    .setTitle("File offer from " + offer.getFromUin())
                    .setMessage(offer.getFileName() + sizeStr)
                    .setPositiveButton("Accept", (d, w) -> offer.accept())
                    .setNegativeButton("Reject", (d, w) -> offer.reject())
                    .setCancelable(false)
                    .show();
        });
    }

    private void showInputContextMenu(android.view.View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.setGravity(Gravity.END);
        popup.getMenu().add(0, 1, 0, "Templates");
        popup.getMenu().add(0, 2, 1, "Send file");
        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                insertTemplate();
                return true;
            } else if (item.getItemId() == 2) {
                sendFileDirect();
                return true;
            }
            return false;
        });
        popup.show();
    }

    private void showChatContextMenu(android.view.View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.setGravity(Gravity.END);
        popup.getMenu().add(1, 1, 0, "User details");
        popup.getMenu().add(2, 2, 1, "Save dialog as ...");
        popup.getMenu().add(2, 3, 2, "Clear dialog");
        MenuCompat.setGroupDividerEnabled(popup.getMenu(), true);
        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                showUserDetails();
                return true;
            }
            if (item.getItemId() == 2) {
                saveDialogAs();
                return true;
            }
            if (item.getItemId() == 3) {
                clearChat();
                return true;
            }
            return false;
        });
        popup.show();
    }

    private void showUserDetails() {
        Intent intent = new Intent(this, UserInfoActivity.class);
        intent.putExtra(UserInfoActivity.EXTRA_UIN, contactUin);
        startActivity(intent);
    }

    private void saveDialogAs() {
        AppState state = AppState.get(this);
        List<ChatMessage> messages = state.getMessagesFor(contactUin);
        if (messages.isEmpty()) {
            chatStatus.setText("Dialog is empty");
            return;
        }

        String defaultName = "dialog_" + contactUin + "_" +
                new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".txt";
        EditText input = new EditText(this);
        input.setText(defaultName);
        input.setSelection(defaultName.length());

        new AlertDialog.Builder(this)
                .setTitle("Save dialog as ...")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    String fileName = input.getText().toString().trim();
                    if (fileName.isEmpty()) {
                        chatStatus.setText("File name is required");
                        return;
                    }
                    if (!fileName.endsWith(".txt")) {
                        fileName = fileName + ".txt";
                    }
                    writeDialogToFile(fileName, messages);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void writeDialogToFile(String fileName, List<ChatMessage> messages) {
        new Thread(() -> {
            try {
                File dir = new File(getExternalFilesDir(null), "dialogs");
                if (!dir.exists() && !dir.mkdirs()) {
                    runOnUiThread(() -> chatStatus.setText("Failed to create dialogs folder"));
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
                runOnUiThread(() -> chatStatus.setText("Saved: " + out.getAbsolutePath()));
            } catch (Exception ex) {
                AppLogger.logError("MSG", "Failed to save dialog", ex);
                runOnUiThread(() -> chatStatus.setText("Save failed: " + ex.getMessage()));
            }
        }, "save-dialog").start();
    }

    private void clearChat() {
        new AlertDialog.Builder(this)
                .setTitle("Clear chat")
                .setMessage("Delete all messages with this contact?")
                .setPositiveButton("Clear", (d, w) -> {
                    AppState state = AppState.get(this);
                    state.clearMessagesFor(contactUin);
                    state.save(this);
                    refreshMessages();
                    chatStatus.setText("Chat cleared");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void refreshMessages() {
        AppState state = AppState.get(this);
        currentMessages = state.getMessagesFor(contactUin);
        if (chatList != null) {
            chatList.setAdapter(new ChatMessageAdapter(this, currentMessages));
        }
        if (chatStatus != null) {
            chatStatus.setText(currentMessages.isEmpty() ? "Ready" : "Messages: " + currentMessages.size());
        }
    }

    private void showMessageContextMenu(ChatMessage message) {
        String[] actions = {"Copy text", "Delete message"};
        new AlertDialog.Builder(this)
                .setTitle(message.isIncoming() ? "Incoming message" : "Outgoing message")
                .setItems(actions, (d, which) -> {
                    if (which == 0) {
                        copyMessageText(message);
                    } else if (which == 1) {
                        deleteMessage(message);
                    }
                })
                .show();
    }

    private void copyMessageText(ChatMessage message) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("chat-message", message.getText()));
            chatStatus.setText("Message copied");
        }
    }

    private void deleteMessage(ChatMessage message) {
        AppState state = AppState.get(this);
        state.removeMessage(message);
        state.save(this);
        refreshMessages();
        chatStatus.setText("Message deleted");
    }

    private void sendMessage() {
        String text = chatInput.getText().toString().trim();
        if (text.isEmpty()) {
            chatStatus.setText("Type message");
            return;
        }

        chatStatus.setText("Sending...");
        String outgoingText = text;
        new Thread(() -> {
            try {
                IcqGateway.get(this).sendTextMessage(contactUin, outgoingText);
                runOnUiThread(() -> {
                    chatInput.setText("");
                    refreshMessages();
                    chatStatus.setText("Sent");
                });
            } catch (Exception ex) {
                AppLogger.logError("MSG", "Failed to send message to " + contactUin, ex);
                runOnUiThread(() -> chatStatus.setText("Send failed: " + ex.getMessage()));
            }
        }, "send-message").start();
    }

    private void insertTemplate() {
        AppState state = AppState.get(this);
        List<String> templates = state.getTemplates();
        if (templates.isEmpty()) {
            chatStatus.setText("No templates");
            return;
        }
        String[] arr = templates.toArray(new String[0]);
        new AlertDialog.Builder(this)
            .setTitle("Templates")
            .setItems(arr, (d, i) -> {
                String current = chatInput.getText().toString();
                String next = current.isEmpty() ? arr[i] : current + " " + arr[i];
                chatInput.setText(next);
                chatInput.setSelection(next.length());
            })
            .show();
    }

    private void sendFileDirect() {
        AppState state = AppState.get(this);
        Contact contact = state.findContact(contactUin);
        if (contact == null) {
            chatStatus.setText("Contact not found");
            return;
        }

        LinearLayout input = new LinearLayout(this);
        input.setOrientation(LinearLayout.VERTICAL);

        EditText filePath = new EditText(this);
        filePath.setHint("Absolute file path");
        input.addView(filePath);

        EditText description = new EditText(this);
        description.setHint("Description (optional)");
        input.addView(description);

        new AlertDialog.Builder(this)
                .setTitle("Direct file transfer")
                .setView(input)
                .setPositiveButton("Send", (d, w) -> {
                    String path = filePath.getText().toString().trim();
                    String descr = description.getText().toString().trim();
                    if (path.isEmpty()) {
                        chatStatus.setText("File path is required");
                        return;
                    }
                    chatStatus.setText("Sending file...");
                    new Thread(() -> {
                        try {
                            IcqGateway.get(this).sendDirectFile(contact, path, descr);
                            runOnUiThread(() -> chatStatus.setText("File sent"));
                        } catch (Exception ex) {
                            AppLogger.logError("FILE", "Direct file transfer failed to " + contact.getUin(), ex);
                            runOnUiThread(() -> chatStatus.setText("File transfer failed: " + ex.getMessage()));
                        }
                    }, "send-file").start();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
