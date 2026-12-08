package org.jimm.android.ui;

import android.content.ContentResolver;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.preference.PreferenceManager;

import org.jimm.android.R;

public final class EventSounds {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static long lastOnline;
    private static long lastOffline;
    private static long lastTyping;
    private static Ringtone playing;

    public enum Event {
        MESSAGE("message", R.raw.message, R.raw.message1, R.raw.message2),
        ONLINE("online", R.raw.online, R.raw.online1),
        OFFLINE("offline", R.raw.offline),
        TYPING("typing", R.raw.typing, R.raw.typing1);

        public final String key;
        private final int[] tracks;

        Event(String key, int... tracks) {
            this.key = "snd_" + key + "_track";
            this.tracks = tracks;
        }

        public int trackCount() { return tracks.length; }

        public int selection(Context context) {
            String saved = PreferenceManager.getDefaultSharedPreferences(context).getString(key, "0");
            for (int index = 0; index < tracks.length; index++) {
                if (Integer.toString(index).equals(saved)) return index;
            }
            return 0;
        }

        public Uri uri(Context context, int index) {
            return new Uri.Builder().scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
                    .authority(context.getPackageName()).appendPath("raw")
                    .appendPath(context.getResources().getResourceEntryName(tracks[index])).build();
        }
    }

    private EventSounds() { }

    public static AudioAttributes attributes() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    }

    public static void preview(Context context, Event event, int index) {
        Context app = context.getApplicationContext();
        MAIN.post(() -> {
            try {
                if (playing != null) playing.stop();
                playing = RingtoneManager.getRingtone(app, event.uri(app, index));
                if (playing != null) {
                    playing.setAudioAttributes(attributes());
                    playing.play();
                }
            } catch (RuntimeException error) {
                org.jimm.android.logging.AppLogger.logWarn("SOUND", "Could not play event tone", error);
            }
        });
    }

    public static void presence(Context context, boolean online) {
        if (org.jimm.android.QuietHours.active(context)) return;
        var preferences = PreferenceManager.getDefaultSharedPreferences(context);
        boolean onlineEnabled = preferences.getBoolean("snd_online", true);
        if (!(online ? onlineEnabled : preferences.getBoolean("snd_offline", onlineEnabled))) return;
        MAIN.post(() -> {
            long now = SystemClock.elapsedRealtime();
            long previous = online ? lastOnline : lastOffline;
            if (previous != 0 && now - previous < 750) return;
            if (online) lastOnline = now;
            else lastOffline = now;
            Event event = online ? Event.ONLINE : Event.OFFLINE;
            preview(context, event, event.selection(context));
        });
    }

    public static void typing(Context context) {
        if (org.jimm.android.QuietHours.active(context)) return;
        if (!PreferenceManager.getDefaultSharedPreferences(context).getBoolean("snd_typing", false)) return;
        MAIN.post(() -> {
            long now = SystemClock.elapsedRealtime();
            if (lastTyping != 0 && now - lastTyping < 1800) return;
            lastTyping = now;
            preview(context, Event.TYPING, Event.TYPING.selection(context));
        });
    }
}
