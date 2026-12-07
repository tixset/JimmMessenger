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
import org.jimm.android.JimmApp;
import org.jimm.android.R;
import org.jimm.android.model.Contact;
import org.jimm.android.state.AppState;
import org.jimm.android.ui.EventSounds;

final class MessageNotifications {
    private static final String MESSAGE_CHANNEL_ID = "jimm_messages_v2";
    private static final int MESSAGE_NOTIFICATION_ID = 1;

    private MessageNotifications() { }

    static void clear(Context context, String uin) {
        if (context == null || uin == null || uin.length() == 0) {
            return;
        }
        try {
            NotificationManager nm = (NotificationManager) context.getApplicationContext()
                    .getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(uin, MESSAGE_NOTIFICATION_ID);
            }
        } catch (Exception ignored) {
            // Notification cleanup should never break chat open flow.
        }
    }

    static void show(Context appContext, String fromUin, String text) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(appContext);
        boolean enabled = prefs.getBoolean("notif_enabled", true);
        if (!enabled || ChatNotifications.suppressMessage(appContext, fromUin)) {
            return;
        }
        boolean soundEnabled = prefs.getBoolean("notif_sound", true) && prefs.getBoolean("snd_message", true);
        int track = EventSounds.Event.MESSAGE.selection(appContext);
        Uri soundUri = soundEnabled ? EventSounds.Event.MESSAGE.uri(appContext, track) : null;
        boolean vibrateEnabled = prefs.getBoolean("notif_vibrate", true);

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

        Intent openChat = new Intent(appContext, ChatActivity.class)
                .putExtra(ChatActivity.EXTRA_CONTACT_UIN, fromUin)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openChatPi = PendingIntent.getActivity(
                appContext,
                fromUin.hashCode(),
                openChat,
                piFlags
        );

        android.app.Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            String channelId = MESSAGE_CHANNEL_ID + "_" + (soundEnabled ? track : "silent")
                    + (vibrateEnabled ? "_vibrate" : "");
            NotificationChannel ch = new NotificationChannel(
                    channelId,
                    JimmApp.localizedContext(appContext).getString(R.string.sound_incoming_channel),
                    NotificationManager.IMPORTANCE_HIGH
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

        String body = text == null ? "" : text;
        if (body.length() > 200) {
            body = body.substring(0, 200) + "...";
        }

        builder.setSmallIcon(R.drawable.ic_menu_unread_message)
                .setContentTitle(displayName)
                .setContentText(body)
                .setContentIntent(openChatPi)
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis());

        nm.notify(fromUin, MESSAGE_NOTIFICATION_ID, builder.build());
    }

}
