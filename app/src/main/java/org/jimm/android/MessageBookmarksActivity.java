package org.jimm.android;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.jimm.android.model.ChatMessage;
import org.jimm.android.model.Contact;
import org.jimm.android.state.AppState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class MessageBookmarksActivity extends AppCompatActivity {
    private String scope;
    private String peer;
    private ListView list;

    private static SharedPreferences bookmarks(Context context, String scope) {
        return context.getSharedPreferences("message_bookmarks_" + scope, MODE_PRIVATE);
    }

    static boolean contains(Context context, String scope, ChatMessage message) {
        return bookmarks(context, scope).contains(message.getId());
    }

    static void setBookmarked(Context context, String scope, ChatMessage message, boolean value) {
        var edit = bookmarks(context, scope).edit();
        if (value) edit.putString(message.getId(), message.getContactUin());
        else edit.remove(message.getId());
        edit.apply();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_list_screen);
        scope = AppState.get(this).historyScope();
        peer = state == null ? getIntent().getStringExtra(ChatActivity.EXTRA_CONTACT_UIN) : state.getString("peer");
        ((TextView) findViewById(R.id.screenTitle)).setText(R.string.chat_bookmarks);
        findViewById(R.id.screenBackButton).setOnClickListener(v -> finish());
        findViewById(R.id.screenStatus).setVisibility(android.view.View.GONE);
        list = findViewById(R.id.screenList);
        TextView empty = findViewById(R.id.screenEmpty);
        empty.setText(R.string.chat_no_bookmarks);
        list.setEmptyView(empty);
        var menu = (android.widget.ImageButton) findViewById(R.id.screenMenuButton);
        menu.setImageResource(R.drawable.ic_more_vert);
        menu.setContentDescription(getString(R.string.chat_bookmark_filter));
        menu.setVisibility(android.view.View.VISIBLE);
        menu.setOnClickListener(v -> selectContact());
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("peer", peer);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!scope.equals(AppState.get(this).historyScope())) finish();
        else refresh();
    }

    private List<ChatMessage> loadBookmarks() {
        var state = AppState.get(this);
        List<ChatMessage> rows = new ArrayList<>();
        for (var entry : bookmarks(this, scope).getAll().entrySet()) {
            if (!(entry.getValue() instanceof String uin)) continue;
            ChatMessage message = state.findMessage(scope, uin, entry.getKey());
            if (message != null) rows.add(message);
        }
        rows.sort(Comparator.comparingLong(ChatMessage::getTimestamp).reversed());
        return rows;
    }

    private void refresh() {
        var rows = loadBookmarks();
        if (peer != null) rows.removeIf(message -> !peer.equals(message.getContactUin()));
        var labels = rows.stream().map(message -> displayName(message.getContactUin()) + "\n"
                + message.getText()).toArray(String[]::new);
        list.setAdapter(new ArrayAdapter<>(this, R.layout.list_text_item, labels));
        list.setOnItemClickListener((parent, view, position, id) -> {
            ChatMessage message = rows.get(position);
            startActivity(new Intent(this, ChatActivity.class)
                    .putExtra(ChatActivity.EXTRA_CONTACT_UIN, message.getContactUin())
                    .putExtra(ChatActivity.EXTRA_HISTORY_SCOPE, scope)
                    .putExtra(ChatActivity.EXTRA_MESSAGE_ID, message.getId()));
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            new MaterialAlertDialogBuilder(this).setTitle(R.string.chat_remove_bookmark)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        setBookmarked(this, scope, rows.get(position), false);
                        refresh();
                    })
                    .setNegativeButton(android.R.string.cancel, null).show();
            return true;
        });
    }

    private void selectContact() {
        var contacts = loadBookmarks().stream().map(ChatMessage::getContactUin).distinct().sorted().collect(java.util.stream.Collectors.toList());
        List<String> names = new ArrayList<>();
        names.add(getString(R.string.chat_bookmark_all));
        for (String uin : contacts) names.add(displayName(uin));
        new MaterialAlertDialogBuilder(this).setTitle(R.string.chat_bookmark_filter)
                .setSingleChoiceItems(names.toArray(new String[0]), peer == null ? 0 : contacts.indexOf(peer) + 1,
                        (dialog, which) -> {
                            peer = which == 0 ? null : contacts.get(which - 1);
                            refresh();
                            dialog.dismiss();
                        }).show();
    }

    private String displayName(String uin) {
        Contact contact = AppState.get(this).findContact(uin);
        return Contact.labelWithUin(uin, contact == null ? null : contact.getName());
    }
}
