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
import android.widget.Spinner;
import android.app.DatePickerDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.jimm.android.model.Contact;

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
    private boolean searched;
    private Button filtersButton;
    private Filters filters = new Filters(null, Long.MIN_VALUE, Long.MAX_VALUE, 0);

    private record Filters(String peer, long from, long until, int direction) {
        boolean active() { return peer != null || from != Long.MIN_VALUE || until != Long.MAX_VALUE || direction != 0; }
        Boolean incoming() { return direction == 0 ? null : direction == 1; }
    }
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
        filtersButton = new Button(this);
        filtersButton.setOnClickListener(v -> showFilters());
        root.addView(filtersButton, root.indexOfChild(list));
        updateFiltersLabel();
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
        more.setOnClickListener(v -> load(query, limit + PAGE_SIZE, results.size(), 0));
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
            filters = new Filters(saved.getString("peer"), saved.getLong("from", Long.MIN_VALUE),
                    saved.getLong("until", Long.MAX_VALUE), saved.getInt("direction"));
            updateFiltersLabel();
            if (saved.getBoolean("searched")) load(query, saved.getInt("limit", PAGE_SIZE),
                    saved.getInt("position"), saved.getInt("offset"));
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
        if (list.getChildCount() > 0) saved.putInt("offset", list.getChildAt(0).getTop());
        saved.putBoolean("searched", searched);
        saved.putString("peer", filters.peer());
        saved.putLong("from", filters.from());
        saved.putLong("until", filters.until());
        saved.putInt("direction", filters.direction());
    }

    private void startSearch() {
        String text = input.getText().toString().trim();
        if (!text.isEmpty() || filters.active()) load(text, PAGE_SIZE, 0, 0);
    }

    private void updateFiltersLabel() {
        filtersButton.setText(filters.active() ? R.string.message_search_filters_active : R.string.message_search_filters);
    }

    private void showFilters() {
        var peers = new java.util.HashMap<String, String>();
        for (var message : state.latestConversations()) peers.put(message.getContactUin(), message.getContactUin());
        for (var contact : state.getContacts()) peers.put(contact.getUin(),
                Contact.labelWithUin(contact.getUin(), contact.getName()));
        if (filters.peer() != null) peers.putIfAbsent(filters.peer(), filters.peer());
        var ids = new ArrayList<>(peers.keySet());
        var collator = java.text.Collator.getInstance();
        ids.sort((left, right) -> collator.compare(peers.get(left), peers.get(right)));
        var names = new ArrayList<String>();
        names.add(getString(R.string.message_search_any_peer));
        for (String id : ids) names.add(peers.get(id));

        var form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        form.setPadding(padding, 0, padding, 0);
        Spinner peer = addChoice(form, R.string.message_search_peer, names, ids.indexOf(filters.peer()) + 1);
        Spinner direction = addChoice(form, R.string.message_search_direction, List.of(
                getString(R.string.message_search_any_direction), getString(R.string.chat_incoming),
                getString(R.string.chat_outgoing)), filters.direction());
        long[] dates = {filters.from(), filters.until()};
        for (int i = 0; i < dates.length; i++) {
            int index = i;
            var button = new Button(this);
            showDate(button, index, dates[index]);
            button.setOnClickListener(v -> pickDate(button, index, dates));
            form.addView(button);
        }
        var dialog = new MaterialAlertDialogBuilder(this).setTitle(R.string.message_search_filters)
                .setView(form).setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.message_search_clear_filters, (d, w) -> applyFilters(
                        new Filters(null, Long.MIN_VALUE, Long.MAX_VALUE, 0)))
                .setPositiveButton(R.string.ui_search, null).create();
        dialog.setOnShowListener(v -> dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(button -> {
                    if (dates[0] >= dates[1]) {
                        android.widget.Toast.makeText(this, R.string.message_search_invalid_dates, android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    int selected = peer.getSelectedItemPosition();
                    applyFilters(new Filters(selected <= 0 ? null : ids.get(selected - 1), dates[0], dates[1],
                            direction.getSelectedItemPosition()));
                    dialog.dismiss();
                }));
        dialog.show();
    }

    private Spinner addChoice(LinearLayout form, int label, List<String> options, int selected) {
        var heading = new TextView(this);
        heading.setText(label);
        var spinner = new Spinner(this);
        spinner.setId(View.generateViewId());
        heading.setLabelFor(spinner.getId());
        var adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selected);
        form.addView(heading);
        form.addView(spinner);
        return spinner;
    }

    private void showDate(Button button, int index, long time) {
        String date = time == Long.MIN_VALUE || time == Long.MAX_VALUE ? getString(R.string.message_search_any_date)
                : DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(index == 0 ? time : time - 1));
        button.setText(getString(index == 0 ? R.string.message_search_from : R.string.message_search_until, date));
    }

    private void pickDate(Button button, int index, long[] dates) {
        var day = java.util.Calendar.getInstance();
        if (dates[index] != Long.MIN_VALUE && dates[index] != Long.MAX_VALUE) {
            day.setTimeInMillis(index == 0 ? dates[index] : dates[index] - 1);
        }
        var picker = new DatePickerDialog(this, (view, year, month, date) -> {
            day.clear();
            day.set(year, month, date);
            if (index == 1) day.add(java.util.Calendar.DATE, 1);
            dates[index] = day.getTimeInMillis();
            showDate(button, index, dates[index]);
        }, day.get(java.util.Calendar.YEAR), day.get(java.util.Calendar.MONTH), day.get(java.util.Calendar.DAY_OF_MONTH));
        picker.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, getString(R.string.message_search_any_date),
                (dialog, which) -> {
                    dates[index] = index == 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
                    showDate(button, index, dates[index]);
                });
        picker.show();
    }

    private void applyFilters(Filters selected) {
        filters = selected;
        updateFiltersLabel();
        if (filters.active() || !input.getText().toString().isBlank()) {
            startSearch();
        } else {
            generation++;
            searched = false;
            query = "";
            results = Collections.emptyList();
            list.setAdapter(null);
            more.setVisibility(View.GONE);
            status.setText(R.string.ui_enter_text_to_search_your_chats);
        }
    }

    private void load(String text, int requested, int position, int offset) {
        query = text;
        searched = true;
        Filters selected = filters;
        limit = requested;
        int request = ++generation;
        results = Collections.emptyList();
        list.setAdapter(null);
        more.setVisibility(View.GONE);
        status.setText(R.string.ui_searching);
        new Thread(() -> {
            List<ChatMessage> found = state.searchMessages(scope, selected.peer(), text,
                    selected.from(), selected.until(), selected.incoming(), requested + 1);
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
                if (!rows.isEmpty()) list.setSelectionFromTop(Math.min(position, rows.size() - 1), offset);
                more.setVisibility(hasMore ? View.VISIBLE : View.GONE);
                status.setText(rows.isEmpty() ? getString(R.string.ui_no_matching_messages) : getString(R.string.search_total, rows.size()));
            });
        }, "search-all-dialogs").start();
    }
}
