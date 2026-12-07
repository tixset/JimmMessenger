package org.jimm.android;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.model.ChatMessage;
import org.jimm.android.state.AppState;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

public class MessageSearchActivity extends AppCompatActivity {
    private static final int PAGE_SIZE = 50;
    private AppState state;
    private String scope;
    private EditText input;
    private TextView status;
    private ListView list;
    private Button more;
    private String query = "";
    private int limit = PAGE_SIZE;
    private int generation;
    private List<ChatMessage> results = Collections.emptyList();

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.activity_list_screen);
        state = AppState.get(this);
        scope = saved == null ? state.historyScope() : saved.getString("scope");
        ((TextView) findViewById(R.id.screenTitle)).setText(R.string.ui_search_messages);
        findViewById(R.id.screenBackButton).setOnClickListener(v -> finish());
        list = findViewById(R.id.screenList);
        status = findViewById(R.id.screenStatus);
        LinearLayout root = (LinearLayout) list.getParent();
        LinearLayout form = new LinearLayout(this);
        input = new EditText(this);
        input.setHint(R.string.ui_search_all_chats);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        form.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        Button search = new Button(this);
        search.setText(R.string.ui_search);
        form.addView(search);
        root.addView(form, root.indexOfChild(list));
        more = new Button(this);
        more.setText(R.string.ui_more_results);
        more.setVisibility(View.GONE);
        root.addView(more, root.indexOfChild(status));
        search.setOnClickListener(v -> startSearch());
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            startSearch();
            return true;
        });
        more.setOnClickListener(v -> load(query, limit + PAGE_SIZE, results.size()));
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (!state.historyScope().equals(scope) || position >= results.size()) return;
            ChatMessage message = results.get(position);
            startActivity(new Intent(this, ChatActivity.class)
                    .putExtra(ChatActivity.EXTRA_CONTACT_UIN, message.getContactUin())
                    .putExtra(ChatActivity.EXTRA_MESSAGE_ID, message.getId())
                    .putExtra(ChatActivity.EXTRA_HISTORY_SCOPE, scope));
        });
        status.setText(R.string.ui_enter_text_to_search_your_chats);
        if (saved != null) {
            query = saved.getString("query", "");
            input.setText(saved.getString("input", query));
            if (!query.isEmpty()) load(query, saved.getInt("limit", PAGE_SIZE), saved.getInt("position"));
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (!state.historyScope().equals(scope)) finish();
    }

    @Override protected void onSaveInstanceState(Bundle saved) {
        super.onSaveInstanceState(saved);
        saved.putString("scope", scope);
        saved.putString("query", query);
        saved.putString("input", input.getText().toString());
        saved.putInt("limit", limit);
        saved.putInt("position", list.getFirstVisiblePosition());
    }

    private void startSearch() {
        String text = input.getText().toString().trim();
        if (!text.isEmpty()) load(text, PAGE_SIZE, 0);
    }

    private void load(String text, int requested, int position) {
        query = text;
        limit = requested;
        int request = ++generation;
        results = Collections.emptyList();
        list.setAdapter(null);
        more.setVisibility(View.GONE);
        status.setText(R.string.ui_searching);
        new Thread(() -> {
            List<ChatMessage> found = state.searchMessages(scope, null, text, requested + 1);
            runOnUiThread(() -> {
                if (request != generation || isDestroyed() || isFinishing() || !state.historyScope().equals(scope)) return;
                boolean hasMore = found.size() > requested;
                results = hasMore ? new ArrayList<>(found.subList(0, requested)) : found;
                List<String> rows = new ArrayList<>();
                DateFormat date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
                for (ChatMessage message : results) {
                    var contact = state.findContact(message.getContactUin());
                    String peer = contact == null ? message.getContactUin() : contact.getName();
                    String body = message.getText().replace('\n', ' ');
                    if (body.length() > 160) {
                        int match = body.toLowerCase(java.util.Locale.ROOT).indexOf(text.toLowerCase(java.util.Locale.ROOT));
                        int start = Math.max(0, Math.min(match - 35, body.length() - 160));
                        body = (start == 0 ? "" : "…") + body.substring(start, start + 160)
                                + (start + 160 < body.length() ? "…" : "");
                    }
                    rows.add(peer + " · " + date.format(new Date(message.getTimestamp())) + "\n" + body);
                }
                list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows));
                if (!rows.isEmpty()) list.setSelection(Math.min(position, rows.size() - 1));
                more.setVisibility(hasMore ? View.VISIBLE : View.GONE);
                status.setText(rows.isEmpty() ? getString(R.string.ui_no_matching_messages) : getString(R.string.search_total, rows.size()));
            });
        }, "search-all-dialogs").start();
    }
}
