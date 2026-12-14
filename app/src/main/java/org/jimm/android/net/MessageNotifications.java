package org.jimm.android.net;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;

import androidx.preference.PreferenceManager;

import org.jimm.android.ChatActivity;
import org.jimm.android.ChatNotifications;
import org.jimm.android.ContactListActivity;
import org.jimm.android.ConversationsActivity;
import org.jimm.android.JimmApp;
import org.jimm.android.R;
import org.jimm.android.model.Contact;
import org.jimm.android.state.AppState;
import org.jimm.android.ui.EventSounds;

final class MessageNotifications {
    private static final String MESSAGE_CHANNEL_ID = "jimm_messages_v2";
    private static final int MESSAGE_NOTIFICATION_ID = 1;
    private static final int SUMMARY_NOTIFICATION_ID = 2;
    private static final int TYPING_NOTIFICATION_ID = 3;
    private static final int AUTHORIZATION_NOTIFICATION_ID = 4;
    static final String ACTION_READ = "org.jimm.android.action.MARK_MESSAGE_READ";

    private MessageNotifications() { }

    static void clear(Context context, String uin) {
        if (context == null || uin == null || uin.length() == 0) {
            return;
        }
        try {
            NotificationManager nm = (NotificationManager) context.getApplicationContext()
                    .getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                String account = org.jimm.android.AccountStore.profile(context);
                nm.cancel(tag(account, uin), MESSAGE_NOTIFICATION_ID);
                nm.cancel(tag(account, uin), TYPING_NOTIFICATION_ID);
                nm.cancel(uin, MESSAGE_NOTIFICATION_ID);
                updateSummary(context, nm, account, null, uin);
            }
        } catch (Exception ignored) {
            // Notification cleanup should never break chat open flow.
        }
    }

    static void show(Context appContext, String account, String fromUin, String text, long received) {
        show(appContext, account, fromUin, text, received, false);
    }

    static void showAuthorization(Context appContext, String account, String fromUin, String text, long received) {
        show(appContext, account, fromUin, text, received, true);
    }

    private static void show(Context appContext, String account, String fromUin, String text, long received,
                             boolean authorization) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(appContext);
        boolean enabled = prefs.getBoolean("notif_enabled", true);
        if (!enabled || !account.equals(account(appContext)) || ChatNotifications.suppressMessage(appContext, fromUin)) {
            return;
        }
        String profile = org.jimm.android.AccountStore.profile(prefs);
        boolean quiet = org.jimm.android.QuietHours.active(appContext);
        boolean soundEnabled = !quiet && prefs.getBoolean("notif_sound", true) && prefs.getBoolean("snd_message", true);
        int track = EventSounds.Event.MESSAGE.selection(appContext);
        Uri soundUri = soundEnabled ? EventSounds.Event.MESSAGE.uri(appContext, track) : null;
        boolean vibrateEnabled = !quiet && prefs.getBoolean("notif_vibrate", true);

        NotificationManager nm = (NotificationManager) appContext.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }

        String displayName = fromUin;
        Contact contact = AppState.get(appContext).findContact(fromUin);
        if (contact != null && contact.getName() != null && contact.getName().length() > 0) {
            displayName = contact.getName();
        }

        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }

        String scope = AppState.get(appContext).historyScope();
        Intent openChat = new Intent(appContext, ChatActivity.class)
                .setData(actionUri(profile, fromUin))
                .putExtra(ChatActivity.EXTRA_CONTACT_UIN, fromUin)
                .putExtra(ChatActivity.EXTRA_HISTORY_SCOPE, scope)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openChatPi = PendingIntent.getActivity(
                appContext,
                fromUin.hashCode(),
                openChat,
                piFlags
        );

        Context localized = JimmApp.localizedContext(appContext);
        Intent markRead = new Intent(appContext, MessageNotificationReceiver.class)
                .setAction(ACTION_READ).setData(actionUri(profile, fromUin).buildUpon()
                        .appendPath(Long.toString(received)).build())
                .putExtra("account", account).putExtra("scope", scope).putExtra("peer", fromUin).putExtra("through", received);
        PendingIntent markReadPi = PendingIntent.getBroadcast(appContext, 0, markRead, piFlags);
        android.app.Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            String category = authorization ? "jimm_authorization" : MESSAGE_CHANNEL_ID;
            String channelId = quiet ? category + "_quiet" : category + "_" + (soundEnabled ? track : "silent")
                    + (vibrateEnabled ? "_vibrate" : "");
            NotificationChannel ch = new NotificationChannel(
                    channelId,
                    localized.getString(authorization ? R.string.auth_requests_title : R.string.sound_incoming_channel),
                    quiet ? NotificationManager.IMPORTANCE_LOW : NotificationManager.IMPORTANCE_HIGH
            );
            ch.enableVibration(vibrateEnabled);
            if (vibrateEnabled) {
                ch.setVibrationPattern(new long[] {0, 220, 120, 220});
            }
            ch.setSound(soundUri, EventSounds.attributes());
            nm.createNotificationChannel(ch);
            builder = new android.app.Notification.Builder(appContext, channelId);
        } else {
            //noinspection deprecation
            builder = new android.app.Notification.Builder(appContext);
            int defaults = 0;
            if (soundEnabled) builder.setSound(soundUri);
            if (vibrateEnabled) {
                defaults |= android.app.Notification.DEFAULT_VIBRATE;
            }
            if (defaults != 0) {
                //noinspection deprecation
                builder.setDefaults(defaults);
            }
        }

        String preview = prefs.getString("notif_preview", "full");
        String body = text == null ? "" : text;
        if (body.length() > 200) body = body.substring(0, 200) + "…";
        String generic = localized.getString(authorization ? R.string.auth_requests_title : R.string.notification_new_message);
        if (!"full".equals(preview)) body = generic;
        if ("generic".equals(preview)) displayName = localized.getString(R.string.app_name);

        builder.setSmallIcon(R.drawable.ic_menu_unread_message)
                .setContentTitle(displayName)
                .setContentText(body)
                .setVisibility(android.app.Notification.VISIBILITY_PRIVATE)
                .setAutoCancel(true).setWhen(received);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setGroupAlertBehavior(android.app.Notification.GROUP_ALERT_CHILDREN);
        }
        if (authorization) {
            var openRequests = new Intent(appContext, org.jimm.android.AuthorizationRequestsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            builder.setContentIntent(PendingIntent.getActivity(appContext, 0, openRequests, piFlags));
            nm.notify(tag(profile, fromUin), AUTHORIZATION_NOTIFICATION_ID, builder.build());
            return;
        }
        builder.setGroup(group(profile)).setContentIntent(openChatPi)
                .addAction(android.R.drawable.ic_menu_agenda, localized.getString(R.string.notification_mark_read), markReadPi);
        nm.notify(tag(profile, fromUin), MESSAGE_NOTIFICATION_ID, builder.build());
        org.jimm.android.logging.AppLogger.log("NOTIFY", quiet ? "Message notification posted during quiet hours"
                : "Message notification posted");
        updateSummary(appContext, nm, profile, fromUin, null);
    }

    static void clearAuthorization(Context context, String account, String group) {
        var manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(tag(org.jimm.android.AccountStore.profile(context), group), AUTHORIZATION_NOTIFICATION_ID);
    }

    static void clearTyping(Context context, String peer) {
        var manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(tag(org.jimm.android.AccountStore.profile(context), peer), TYPING_NOTIFICATION_ID);
    }

    static void showTyping(Context context, String account, String peer) {
        String profile = org.jimm.android.AccountStore.profile(context);
        var prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!account.equals(account(context)) || !prefs.getBoolean("notif_enabled", true)
                || ChatNotifications.isChatVisible(profile, peer) || ChatNotifications.isMuted(context, peer)
                || AppState.get(context).firstUnreadMessage(peer) != null) return;
        var manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;

        Context localized = JimmApp.localizedContext(context);
        android.app.Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            String id = "jimm_typing";
            var channel = new NotificationChannel(id, localized.getString(R.string.chat_peer_typing),
                    NotificationManager.IMPORTANCE_LOW);
            channel.setSound(null, null);
            manager.createNotificationChannel(channel);
            builder = new android.app.Notification.Builder(context, id).setTimeoutAfter(TypingPresence.TIMEOUT_MS);
        } else {
            builder = new android.app.Notification.Builder(context);
        }
        Contact contact = AppState.get(context).findContact(peer);
        boolean hideName = "generic".equals(prefs.getString("notif_preview", "full"));
        String name = hideName ? localized.getString(R.string.app_name)
                : Contact.labelWithUin(peer, contact == null ? null : contact.getName());
        var open = new Intent(context, ChatActivity.class).setData(actionUri(profile, peer))
                .putExtra(ChatActivity.EXTRA_CONTACT_UIN, peer)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        builder.setSmallIcon(R.drawable.ic_status_typing_notification).setContentTitle(name)
                .setContentText(localized.getString(R.string.chat_peer_typing))
                .setVisibility(android.app.Notification.VISIBILITY_PRIVATE)
                .setContentIntent(PendingIntent.getActivity(context, peer.hashCode(), open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .setShowWhen(false).setOnlyAlertOnce(true).setAutoCancel(true);
        manager.notify(tag(profile, peer), TYPING_NOTIFICATION_ID, builder.build());
        org.jimm.android.logging.AppLogger.log("NOTIFY", "Typing notification posted");
    }

    static void clearAccount(Context context, String account) {
        var nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        String group = group(account);
        for (var entry : nm.getActiveNotifications()) {
            String tag = entry.getTag();
            if (((entry.getId() == TYPING_NOTIFICATION_ID || entry.getId() == AUTHORIZATION_NOTIFICATION_ID)
                    && tag != null && tag.startsWith(account + "/"))
                    || group.equals(entry.getNotification().getGroup())
                    || (entry.getId() == MESSAGE_NOTIFICATION_ID && tag != null && tag.matches("[0-9]{1,10}"))) {
                nm.cancel(tag, entry.getId());
            }
        }
    }

    private static String account(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getString("acc_uin", "").trim();
    }

    private static Uri actionUri(String account, String peer) {
        return new Uri.Builder().scheme("jimm").authority("message").appendPath(account).appendPath(peer).build();
    }

    private static String group(String account) { return "jimm.messages." + account; }
    private static String tag(String account, String peer) { return account + "/" + peer; }

    private static void updateSummary(Context context, NotificationManager nm, String account, String added, String removed) {
        String group = group(account);
        var peers = new java.util.HashSet<String>();
        for (var entry : nm.getActiveNotifications()) {
            if (entry.getId() == MESSAGE_NOTIFICATION_ID && group.equals(entry.getNotification().getGroup())) {
                peers.add(entry.getTag());
            }
        }
        if (added != null) peers.add(tag(account, added));
        if (removed != null) peers.remove(tag(account, removed));
        int size = peers.size();
        if (size == 0) {
            nm.cancel(group, SUMMARY_NOTIFICATION_ID);
            return;
        }
        Context localized = JimmApp.localizedContext(context);
        String channel = MESSAGE_CHANNEL_ID + "_summary";
        android.app.Notification.Builder summary;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            var silent = new NotificationChannel(channel, localized.getString(R.string.sound_incoming_channel),
                    NotificationManager.IMPORTANCE_LOW);
            silent.setSound(null, null);
            nm.createNotificationChannel(silent);
            summary = new android.app.Notification.Builder(context, channel)
                    .setGroupAlertBehavior(android.app.Notification.GROUP_ALERT_CHILDREN);
        } else {
            summary = new android.app.Notification.Builder(context);
        }
        boolean showConversations = ConversationsActivity.isEnabled(context);
        Intent openUnread = new Intent(context, showConversations ? ConversationsActivity.class : ContactListActivity.class)
                .setData(actionUri(account, "unread"))
                .putExtra(ConversationsActivity.EXTRA_UNREAD, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent open = PendingIntent.getActivity(context, 0, openUnread,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        nm.notify(group, SUMMARY_NOTIFICATION_ID, summary.setSmallIcon(R.drawable.ic_menu_unread_message)
                .setContentTitle(localized.getString(R.string.app_name))
                .setContentText(localized.getString(R.string.notification_unread_chats, size))
                .setVisibility(android.app.Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(true)
                .setGroup(group).setGroupSummary(true).setAutoCancel(true).setContentIntent(open).build());
    }
}
