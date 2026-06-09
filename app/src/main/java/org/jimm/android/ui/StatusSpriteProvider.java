package org.jimm.android.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.jimm.android.R;

public final class StatusSpriteProvider {
    private static final int IDX_AWAY = 0;
    private static final int IDX_CHAT = 1;
    private static final int IDX_DND = 2;
    private static final int IDX_INVISIBLE = 3;
    private static final int IDX_NA = 4;
    private static final int IDX_OCCUPIED = 5;
    private static final int IDX_OFFLINE = 6;
    private static final int IDX_ONLINE = 7;
    private static final int IDX_ANGRY = 8;
    private static final int IDX_DEPRESSION = 9;
    private static final int IDX_HOME = 10;
    private static final int IDX_WORK = 11;
    private static final int IDX_FOOD = 12;
    private static final int IDX_NO_AUTH = 13;

    private static Bitmap[] cache;
    private static Bitmap messageIcon;
    private static Bitmap noAuthIcon;

    private StatusSpriteProvider() {
    }

    public static Bitmap getIcon(Context context, int index) {
        ensureLoaded(context);
        if (cache == null || index < 0 || index >= cache.length) {
            return null;
        }
        return cache[index];
    }

    public static Bitmap getUnreadMessageIcon(Context context) {
        ensureLoaded(context);
        return messageIcon;
    }

    public static Bitmap getNoAuthIcon(Context context) {
        ensureLoaded(context);
        return noAuthIcon;
    }

    private static void ensureLoaded(Context context) {
        if (cache != null) {
            return;
        }
        // Keep legacy index mapping, but resolve from dedicated 16x16 files.
        cache = new Bitmap[14];
        cache[IDX_AWAY] = decode(context, R.drawable.ic_status_away);
        cache[IDX_CHAT] = decode(context, R.drawable.ic_status_chat);
        cache[IDX_DND] = decode(context, R.drawable.ic_status_dnd);
        cache[IDX_INVISIBLE] = decode(context, R.drawable.ic_status_invisible);
        cache[IDX_NA] = decode(context, R.drawable.ic_status_na);
        cache[IDX_OCCUPIED] = decode(context, R.drawable.ic_status_occupied);
        cache[IDX_OFFLINE] = decode(context, R.drawable.ic_status_offline);
        cache[IDX_ONLINE] = decode(context, R.drawable.ic_status_online);

        cache[IDX_ANGRY] = decodeOrFallback(context, R.drawable.ic_status_angry, IDX_DND);
        cache[IDX_DEPRESSION] = decodeOrFallback(context, R.drawable.ic_status_depression, IDX_NA);
        cache[IDX_HOME] = decodeOrFallback(context, R.drawable.ic_status_home, IDX_AWAY);
        cache[IDX_WORK] = decodeOrFallback(context, R.drawable.ic_status_work, IDX_ONLINE);
        cache[IDX_FOOD] = decodeOrFallback(context, R.drawable.ic_status_food, IDX_OCCUPIED);

        noAuthIcon = decode(context, R.drawable.ic_status_noauth);
        cache[IDX_NO_AUTH] = noAuthIcon;
        messageIcon = decode(context, R.drawable.ic_status_unread);
    }

    private static Bitmap decode(Context context, int resId) {
        return BitmapFactory.decodeResource(context.getResources(), resId);
    }

    private static Bitmap decodeOrFallback(Context context, int resId, int fallbackIndex) {
        Bitmap specific = decode(context, resId);
        if (specific != null) {
            return specific;
        }
        return (fallbackIndex >= 0 && fallbackIndex < cache.length) ? cache[fallbackIndex] : null;
    }

    public static int indexForStatus(String status) {
        if (status == null) {
            return IDX_OFFLINE;
        }
        String s = status.trim().toLowerCase();
        // English + Russian words, mapped to legacy sprite indexes.
        if (s.contains("offline") || s.contains("офф") || s.contains("не в сети")) return IDX_OFFLINE;
        if (s.contains("online") || s.contains("онлайн") || s.contains("в сети")) return IDX_ONLINE;
        if (s.contains("chat") || s.contains("free for chat") || s.contains("ready for chat") || s.contains("готов поболтать") || s.contains("готов к общению")) return IDX_CHAT;
        if (s.contains("away") || s.contains("отош")) return IDX_AWAY;
        if (s.contains("disturb") || s.contains("dnd") || s.contains("не беспокоить")) return IDX_DND;
        if (s.contains("invisible") || s.contains("невид")) return IDX_INVISIBLE;
        if (s.contains("not available") || s.contains("недоступ")) return IDX_NA;
        if (s.contains("occupied") || s.contains("занят")) return IDX_OCCUPIED;

        if (s.contains("angry") || s.contains("злой")) return IDX_ANGRY;
        if (s.contains("depression") || s.contains("депресс")) return IDX_DEPRESSION;
        if (s.contains("home") || s.contains("дома")) return IDX_HOME;
        if (s.contains("work") || s.contains("работе")) return IDX_WORK;
        if (s.contains("eating") || s.contains("кушаю") || s.contains("lunch")) return IDX_FOOD;

        return IDX_ONLINE;
    }
}
