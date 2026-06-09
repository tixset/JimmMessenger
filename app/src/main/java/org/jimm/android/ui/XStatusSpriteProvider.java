package org.jimm.android.ui;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

public final class XStatusSpriteProvider {
    private static final String[] ITEMS = {
            "None",
            "Angry",
            "Duck",
            "Tired",
            "Party",
            "Beer",
            "Thinking",
            "Eating",
            "TV",
            "Friends",
            "Coffee",
            "Music",
            "Business",
            "Camera",
            "Funny",
            "Phone",
            "Games",
            "College",
            "Shopping",
            "Sick",
            "Sleeping",
            "Surfing",
            "Internet",
            "Engineering",
            "Typing",
            "Unknown",
            "PPC",
            "Mobile",
            "Man",
            "WC",
            "Question",
            "Way",
            "Heart",
            "Cigarette",
            "Sex",
            "Search",
            "Diary"
    };

    private static Bitmap[] cache;

    private XStatusSpriteProvider() {
    }

    public static String[] getItems() {
        return ITEMS.clone();
    }

    public static Bitmap getIcon(Context context, int index) {
        ensureLoaded(context);
        if (cache == null || index < 0 || index >= cache.length) {
            return null;
        }
        return cache[index];
    }

    public static Bitmap getIconForName(Context context, String xStatus) {
        return getIcon(context, indexForName(xStatus));
    }

    public static int indexForName(String xStatus) {
        if (xStatus == null || xStatus.trim().isEmpty()) {
            return 0;
        }
        String normalized = xStatus.trim();
        for (int i = 0; i < ITEMS.length; i++) {
            if (ITEMS[i].equalsIgnoreCase(normalized)) {
                return i;
            }
        }
        return 0;
    }

    private static void ensureLoaded(Context context) {
        if (cache != null) {
            return;
        }
        cache = new Bitmap[ITEMS.length];
        Resources resources = context.getResources();
        String packageName = context.getPackageName();
        for (int i = 0; i < ITEMS.length; i++) {
            int resId = resources.getIdentifier("xstatus_" + (i + 1), "drawable", packageName);
            if (resId != 0) {
                cache[i] = BitmapFactory.decodeResource(resources, resId);
            }
        }
    }
}