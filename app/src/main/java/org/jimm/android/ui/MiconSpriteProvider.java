package org.jimm.android.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.jimm.android.R;
import org.jimm.android.state.AppState;
import org.jimm.legacy.protocol.SsiPrivacy;

public final class MiconSpriteProvider {
    public static final int ICON_CURRENT_STATUS = 100;
    public static final int ICON_CURRENT_XSTATUS = 101;
    public static final int ICON_CURRENT_PRIVACY = 102;

    private static Bitmap connectIcon;
    private static Bitmap disconnectIcon;
    private static Bitmap settingsIcon;
    private static Bitmap logsIcon;
    private static Bitmap[] cache;

    private MiconSpriteProvider() {
    }

    public static Bitmap getIcon(Context context, int index) {
        ensureLoaded(context);
        if (index == ICON_CURRENT_STATUS) {
            int statusIndex = StatusSpriteProvider.indexForStatus(AppState.get(context).getStatus());
            return StatusSpriteProvider.getIcon(context, statusIndex);
        }
        if (index == ICON_CURRENT_XSTATUS) {
            return XStatusSpriteProvider.getIconForName(context, AppState.get(context).getXStatus());
        }
        if (index == ICON_CURRENT_PRIVACY) {
            SsiPrivacy.Mode mode = SsiPrivacy.Mode.fromLabel(AppState.get(context).getPrivateStatus());
            return StatusSpriteProvider.getPrivacyIcon(context, mode);
        }
        if (cache == null || index < 0 || index >= cache.length) {
            return null;
        }
        return cache[index];
    }

    private static void ensureLoaded(Context context) {
        if (cache != null) {
            return;
        }

        connectIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_menu_connect);
        disconnectIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_menu_disconnect);
        settingsIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_menu_settings);
        logsIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_menu_logs);

        cache = new Bitmap[28];

        // Current menu indices used in MainActivity.
        cache[0] = connectIcon;
        cache[1] = disconnectIcon;
        cache[2] = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_menu_contacts);
        cache[4] = settingsIcon;
        cache[5] = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_menu_search);
        cache[7] = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_menu_statistic);
        cache[8] = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_menu_about);
        cache[9] = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_menu_user_info);
        cache[10] = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_menu_exit);
        cache[11] = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_menu_contacts);
        cache[12] = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_menu_unread_message);
        cache[13] = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_menu_contacts);
        cache[14] = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_menu_change_password);
        cache[26] = logsIcon;
    }
}
