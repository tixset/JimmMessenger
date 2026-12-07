package org.jimm.android.ui;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.jimm.legacy.protocol.QipXStatus;

public final class XStatusSpriteProvider {
    private static Bitmap[] cache;

    private XStatusSpriteProvider() {
    }

    public static String[] getItems() {
        QipXStatus[] statuses = QipXStatus.values();
        String[] items = new String[statuses.length];
        for (int i = 0; i < statuses.length; i++) {
            items[i] = statuses[i].label();
        }
        return items;
    }

    public static Bitmap getIconForName(Context context, String xStatus) {
        QipXStatus status = QipXStatus.fromName(xStatus);
        if (status == QipXStatus.NONE) {
            return null;
        }
        ensureLoaded(context);
        return cache[status.ordinal()];
    }

    private static synchronized void ensureLoaded(Context context) {
        if (cache != null) {
            return;
        }
        QipXStatus[] statuses = QipXStatus.values();
        cache = new Bitmap[statuses.length];
        Resources resources = context.getResources();
        String packageName = context.getPackageName();
        for (QipXStatus status : statuses) {
            if (status == QipXStatus.NONE) {
                continue;
            }
            int resId = resources.getIdentifier("xstatus_" + status.sprite(), "drawable", packageName);
            if (resId != 0) {
                cache[status.ordinal()] = BitmapFactory.decodeResource(resources, resId);
            }
        }
    }
}
