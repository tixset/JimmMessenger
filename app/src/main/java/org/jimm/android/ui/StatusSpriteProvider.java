package org.jimm.android.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;

import org.jimm.android.R;
import org.jimm.legacy.protocol.SsiPrivacy;

import java.util.EnumMap;
import java.util.Map;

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
    private static final Map<SsiPrivacy.Mode, Bitmap> privacyIcons = new EnumMap<>(SsiPrivacy.Mode.class);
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

    public static synchronized Bitmap getPrivacyIcon(Context context, SsiPrivacy.Mode mode) {
        Bitmap base = getIcon(context, IDX_ONLINE);
        if (base == null || mode == SsiPrivacy.Mode.EVERYONE) {
            return base;
        }
        Bitmap cached = privacyIcons.get(mode);
        if (cached != null) {
            return cached;
        }

        float hue = switch (mode) {
            case PERMIT_LIST -> 330f;
            case DENY_LIST -> 50f;
            case CONTACTS -> 0f;
            case NOBODY -> 215f;
            case EVERYONE -> 120f;
        };
        int width = base.getWidth();
        int height = base.getHeight();
        int[] pixels = new int[width * height];
        base.getPixels(pixels, 0, width, 0, 0, width, height);
        float[] hsv = new float[3];
        for (int i = 0; i < pixels.length; i++) {
            int pixel = pixels[i];
            int green = Color.green(pixel);
            // The original petals are pure green at several levels of brightness.
            if (Color.alpha(pixel) != 0 && green > 0 && Color.red(pixel) == 0 && Color.blue(pixel) == 0) {
                Color.colorToHSV(pixel, hsv);
                hsv[0] = hue;
                pixels[i] = Color.HSVToColor(Color.alpha(pixel), hsv);
            }
        }
        Bitmap recolored = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
        recolored.setDensity(base.getDensity());
        privacyIcons.put(mode, recolored);
        return recolored;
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
        if (s.contains("offline") || s.contains("\u043e\u0444\u0444") || s.contains("\u043d\u0435 \u0432 \u0441\u0435\u0442\u0438")) return IDX_OFFLINE;
        if (s.contains("online") || s.contains("\u043e\u043d\u043b\u0430\u0439\u043d") || s.contains("\u0432 \u0441\u0435\u0442\u0438")) return IDX_ONLINE;
        if (s.contains("chat") || s.contains("free for chat") || s.contains("ready for chat") || s.contains("\u0433\u043e\u0442\u043e\u0432 \u043f\u043e\u0431\u043e\u043b\u0442\u0430\u0442\u044c") || s.contains("\u0433\u043e\u0442\u043e\u0432 \u043a \u043e\u0431\u0449\u0435\u043d\u0438\u044e")) return IDX_CHAT;
        if (s.contains("away") || s.contains("\u043e\u0442\u043e\u0448")) return IDX_AWAY;
        if (s.contains("disturb") || s.contains("dnd") || s.contains("\u043d\u0435 \u0431\u0435\u0441\u043f\u043e\u043a\u043e\u0438\u0442\u044c")) return IDX_DND;
        if (s.contains("invisible") || s.contains("\u043d\u0435\u0432\u0438\u0434")) return IDX_INVISIBLE;
        if (s.contains("not available") || s.contains("\u043d\u0435\u0434\u043e\u0441\u0442\u0443\u043f")) return IDX_NA;
        if (s.contains("occupied") || s.contains("\u0437\u0430\u043d\u044f\u0442")) return IDX_OCCUPIED;

        if (s.contains("angry") || s.contains("\u0437\u043b\u043e\u0439")) return IDX_ANGRY;
        if (s.contains("depression") || s.contains("\u0434\u0435\u043f\u0440\u0435\u0441\u0441")) return IDX_DEPRESSION;
        if (s.contains("home") || s.contains("\u0434\u043e\u043c\u0430")) return IDX_HOME;
        if (s.contains("work") || s.contains("\u0440\u0430\u0431\u043e\u0442\u0435")) return IDX_WORK;
        if (s.contains("eating") || s.contains("\u043a\u0443\u0448\u0430\u044e") || s.contains("lunch")) return IDX_FOOD;

        return IDX_ONLINE;
    }
}
