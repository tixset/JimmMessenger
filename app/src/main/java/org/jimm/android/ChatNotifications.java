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

    public static boolean isChatVisible(String account, String peer) {
        VisibleChat chat = visible;
        return chat != null && chat.account().equals(account) && chat.peer().equals(peer);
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

    private static long mutedUntil(Context context, String account, String peer) {
        if (account.isEmpty()) return 0;
        var preferences = preferences(context);
        String key = account + "/" + peer;
        if (preferences.getBoolean(key, false)) return Long.MAX_VALUE;
        long until = preferences.getLong(key + "/until", 0);
        return until > System.currentTimeMillis() ? until : 0;
    }

    static boolean isMuted(Context context, String account, String peer) {
        return mutedUntil(context, account, peer) != 0;
    }

    static String menuLabel(Context context, String account, String peer) {
        long until = mutedUntil(context, account, peer);
        if (until == 0) return context.getString(R.string.chat_mute_notifications);
        if (until == Long.MAX_VALUE) return context.getString(R.string.chat_enable_notifications);
        return context.getString(R.string.chat_muted_until, formatTime(until));
    }

    static void showMuteOptions(androidx.appcompat.app.AppCompatActivity activity, String account, String peer) {
        if (!isActive(activity, account)) return;
        long until = mutedUntil(activity, account, peer);
        var actions = new java.util.ArrayList<Runnable>();
        var entries = new java.util.ArrayList<org.jimm.android.model.MenuEntry>();
        if (until != 0) {
            entries.add(new org.jimm.android.model.MenuEntry(activity.getString(R.string.chat_enable_notifications),
                    0, R.drawable.ic_notification));
            actions.add(() -> setMutedUntil(activity, account, peer, 0));
        }
        entries.add(new org.jimm.android.model.MenuEntry(activity.getString(R.string.chat_mute_one_hour),
                0, R.drawable.ic_chat_clock));
        actions.add(() -> setMutedUntil(activity, account, peer, System.currentTimeMillis() + 3_600_000));
        entries.add(new org.jimm.android.model.MenuEntry(activity.getString(R.string.chat_mute_choose_time),
                0, R.drawable.ic_chat_clock));
        actions.add(() -> chooseMuteDeadline(activity, account, peer));

        entries.add(new org.jimm.android.model.MenuEntry(activity.getString(R.string.chat_mute_indefinitely),
                0, R.drawable.ic_notification));
        actions.add(() -> setMutedUntil(activity, account, peer, Long.MAX_VALUE));
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle(until == 0 ? activity.getString(R.string.ui_notification_settings) : until == Long.MAX_VALUE
                        ? activity.getString(R.string.chat_mute_indefinitely)
                        : activity.getString(R.string.chat_muted_until, formatTime(until)))
                .setAdapter(new org.jimm.android.ui.MenuEntryAdapter(activity, entries, true),
                        (dialog, index) -> actions.get(index).run())
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private static String formatTime(long time) {
        return java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                .format(new java.util.Date(time));
    }

    private static void chooseMuteDeadline(androidx.appcompat.app.AppCompatActivity activity, String account, String peer) {
        var date = java.util.Calendar.getInstance();
        date.add(java.util.Calendar.HOUR_OF_DAY, 1);
        var picker = new android.app.DatePickerDialog(activity, (view, year, month, day) -> {
            date.set(year, month, day);
            new android.app.TimePickerDialog(activity, (clock, hour, minute) -> {
                date.set(java.util.Calendar.HOUR_OF_DAY, hour);
                date.set(java.util.Calendar.MINUTE, minute);
                date.set(java.util.Calendar.SECOND, 0);
                date.set(java.util.Calendar.MILLISECOND, 0);
                long deadline = date.getTimeInMillis();
                if (deadline <= System.currentTimeMillis()) {
                    android.widget.Toast.makeText(activity, R.string.chat_mute_future_time, android.widget.Toast.LENGTH_SHORT).show();
                    chooseMuteDeadline(activity, account, peer);
                    return;
                }
                setMutedUntil(activity, account, peer, deadline);
            }, date.get(java.util.Calendar.HOUR_OF_DAY), date.get(java.util.Calendar.MINUTE),
                    android.text.format.DateFormat.is24HourFormat(activity)).show();
        }, date.get(java.util.Calendar.YEAR), date.get(java.util.Calendar.MONTH), date.get(java.util.Calendar.DAY_OF_MONTH));
        picker.getDatePicker().setMinDate(System.currentTimeMillis());
        picker.show();
    }

    private static boolean isActive(Context context, String account) {
        return !account.isEmpty() && account.equals(PreferenceManager.getDefaultSharedPreferences(context)
                .getString("acc_uin", "").trim());
    }

    private static void setMutedUntil(Context context, String account, String peer, long until) {
        if (!isActive(context, account)) return;
        var editor = preferences(context).edit();
        String key = account + "/" + peer;
        if (until == Long.MAX_VALUE) editor.putBoolean(key, true);
        else editor.remove(key);
        if (until > 0 && until < Long.MAX_VALUE) editor.putLong(key + "/until", until);
        else editor.remove(key + "/until");
        editor.apply();
        if (until != 0) org.jimm.android.net.IcqGateway.clearMessageNotification(context, peer);
        org.jimm.android.logging.AppLogger.log("NOTIFY", until == 0 ? "Conversation notifications enabled"
                : until == Long.MAX_VALUE ? "Conversation notifications muted indefinitely" : "Conversation notifications muted temporarily");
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
