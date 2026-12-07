package org.jimm.android;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

public final class ChatNotifications {
    private record VisibleChat(Object owner, String account, String peer) {}
    private static volatile VisibleChat visible;

    private ChatNotifications() { }

    static void showChat(Object owner, String account, String peer) {
        visible = new VisibleChat(owner, account, peer);
    }

    static void hideChat(Object owner) {
        VisibleChat chat = visible;
        if (chat != null && chat.owner() == owner) visible = null;
    }

    public static boolean suppressMessage(Context context, String peer) {
        var prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String account = prefs.getString("acc_uin", "").trim();
        VisibleChat chat = visible;
        return isMuted(context, account, peer) || (chat != null
                && prefs.getBoolean("notif_only_closed", true)
                && chat.account().equals(account) && chat.peer().equals(peer));
    }

    public static boolean isMuted(Context context, String peer) {
        String account = PreferenceManager.getDefaultSharedPreferences(context).getString("acc_uin", "").trim();
        return isMuted(context, account, peer);
    }

    static boolean isMuted(Context context, String account, String peer) {
        return !account.isEmpty() && preferences(context).getBoolean(account + "/" + peer, false);
    }

    static void setMuted(Context context, String account, String peer, boolean muted) {
        if (account.isEmpty()) return;
        var editor = preferences(context).edit();
        String key = account + "/" + peer;
        if (muted) editor.putBoolean(key, true);
        else editor.remove(key);
        editor.apply();
    }

    static void clearAccount(Context context, String account) {
        var preferences = preferences(context);
        var editor = preferences.edit();
        for (String key : preferences.getAll().keySet()) {
            if (key.startsWith(account + "/")) editor.remove(key);
        }
        editor.apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("chat_notifications", Context.MODE_PRIVATE);
    }
}
