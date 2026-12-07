package org.jimm.android.ui;

import android.content.Context;

import org.jimm.android.state.AppState;

public final class OwnStatusMenu {
    public static final String MODE_COMBINED = "combined";
    public static final String HIDE_FROM_EVERYONE = "Invisible for all";
    private static final String SEPARATOR = "__separator__";

    public static final String[] ITEMS = {
            "Free for chat",
            "Angry",
            "Depression",
            "At home",
            "At work",
            SEPARATOR,
            "Eating",
            "Away",
            "Not available",
            "Occupied",
            "Do not disturb",
            SEPARATOR,
            "Online",
            "Invisible",
            HIDE_FROM_EVERYONE
    };

    private OwnStatusMenu() {
    }

    public static boolean isSeparator(String item) {
        return item == null || SEPARATOR.equals(item);
    }

    public static boolean applySelection(Context context, String selected) {
        AppState state = AppState.get(context);
        if (selected == null || isSeparator(selected)) {
            return false;
        }

        if (HIDE_FROM_EVERYONE.equals(selected)) {
            return false;
        }

        state.setStatus(selected);
        // Keep user-selected xStatus when switching to QIP-extended statuses.
        if (!isQipExtendedStatus(selected)) {
            state.setXStatus("None");
        }
        state.save(context);
        return true;
    }

    private static boolean isQipExtendedStatus(String status) {
        return "Angry".equals(status)
                || "Depression".equals(status)
                || "At home".equals(status)
                || "At work".equals(status)
                || "Eating".equals(status);
    }

    public static int iconIndexForItem(String item) {
        if (isSeparator(item)) {
            return -1;
        }
        if (HIDE_FROM_EVERYONE.equals(item)) {
            return StatusSpriteProvider.indexForStatus("Invisible");
        }
        return StatusSpriteProvider.indexForStatus(item);
    }

}
