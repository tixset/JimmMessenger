package org.jimm.android.model;

public class MenuEntry {
    private final String title;
    private final int iconIndex;
    private final int drawableResId;

    public MenuEntry(String title, int iconIndex) {
        this(title, iconIndex, 0);
    }

    public MenuEntry(String title, int iconIndex, int drawableResId) {
        this.title = title;
        this.iconIndex = iconIndex;
        this.drawableResId = drawableResId;
    }

    public String getTitle() {
        return title;
    }

    public int getIconIndex() {
        return iconIndex;
    }

    public int getDrawableResId() {
        return drawableResId;
    }
}

