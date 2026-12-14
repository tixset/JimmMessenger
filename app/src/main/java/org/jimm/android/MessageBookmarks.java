package org.jimm.android;

import android.content.Context;
import android.content.SharedPreferences;

import org.jimm.android.model.ChatMessage;
import org.jimm.android.state.AppState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class MessageBookmarks {
    private MessageBookmarks() {}

    private static SharedPreferences bookmarks(Context context, String scope) {
        return context.getSharedPreferences("message_bookmarks_" + scope, Context.MODE_PRIVATE);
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

    static List<ChatMessage> load(Context context, String scope) {
        var state = AppState.get(context);
        List<ChatMessage> rows = new ArrayList<>();
        for (var entry : bookmarks(context, scope).getAll().entrySet()) {
            if (!(entry.getValue() instanceof String uin)) continue;
            ChatMessage message = state.findMessage(scope, uin, entry.getKey());
            if (message != null) rows.add(message);
        }
        rows.sort(Comparator.comparingLong(ChatMessage::getTimestamp).reversed());
        return rows;
    }

}
