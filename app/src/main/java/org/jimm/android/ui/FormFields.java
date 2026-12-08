package org.jimm.android.ui;

import android.view.View;
import android.widget.FrameLayout;

public final class FormFields {
    private FormFields() {}

    public static View dialogContent(View field) {
        var container = new FrameLayout(field.getContext());
        float density = field.getResources().getDisplayMetrics().density;
        int inset = Math.round(24 * density);
        container.setPaddingRelative(inset, Math.round(8 * density), inset, 0);
        container.addView(field, new FrameLayout.LayoutParams(-1, -2));
        return container;
    }
}
