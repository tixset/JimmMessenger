package org.jimm.android;

import android.text.Editable;
import android.text.TextWatcher;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListPopupWindow;

import org.jimm.android.net.GroupChats;

import java.util.Comparator;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

final class GroupMentions implements TextWatcher {
    private static final Pattern QUERY = Pattern.compile("(?<![\\p{L}\\p{N}_@])@([\\p{L}\\p{M}\\p{N}_.-]*)$");

    private final EditText input;
    private final ListPopupWindow popup;
    private final String group;
    private final String account;
    private final BooleanSupplier groupChat;
    private final Runnable suggest = this::suggest;

    GroupMentions(EditText input, String group, String account, BooleanSupplier groupChat) {
        this.input = input;
        this.group = group;
        this.account = account;
        this.groupChat = groupChat;
        popup = new ListPopupWindow(input.getContext());
        popup.setAnchorView(input);
        popup.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NEEDED);
    }

    @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
    @Override public void onTextChanged(CharSequence value, int start, int before, int count) {}

    @Override public void afterTextChanged(Editable value) {
        input.removeCallbacks(suggest);
        input.post(suggest);
    }

    void dismiss() {
        input.removeCallbacks(suggest);
        popup.dismiss();
    }

    private void suggest() {
        int cursor = input.getSelectionStart();
        if (!input.hasFocus() || !groupChat.getAsBoolean() || cursor <= 0 || cursor != input.getSelectionEnd()) {
            popup.dismiss();
            return;
        }
        var matcher = QUERY.matcher(input.getText().subSequence(0, cursor));
        if (!matcher.find()) {
            popup.dismiss();
            return;
        }
        String query = matcher.group(1).toLowerCase(Locale.ROOT);
        var context = input.getContext();
        var chats = GroupChats.active(context);
        record Candidate(String uin, String label) {}
        var matches = chats.members(group).keySet().stream().filter(uin -> !uin.equals(account))
                .map(uin -> new Candidate(uin, chats.label(context, uin)))
                .filter(member -> member.label().toLowerCase(Locale.ROOT).contains(query))
                .sorted(Comparator.comparing(Candidate::label, String.CASE_INSENSITIVE_ORDER))
                .limit(30).collect(java.util.stream.Collectors.toList());
        if (matches.isEmpty()) {
            popup.dismiss();
            return;
        }
        int start = matcher.start();
        String token = matcher.group();
        popup.setWidth(input.getWidth());
        popup.setAdapter(new ArrayAdapter<>(context, R.layout.menu_list_item, R.id.menuItemText,
                matches.stream().map(Candidate::label).collect(java.util.stream.Collectors.toList())));
        popup.setOnItemClickListener((parent, view, position, id) -> {
            if (input.length() >= cursor && input.getText().subSequence(start, cursor).toString().equals(token)) {
                input.getText().replace(start, cursor, "@" + matches.get(position).uin() + " ");
            }
            popup.dismiss();
        });
        popup.show();
    }
}
