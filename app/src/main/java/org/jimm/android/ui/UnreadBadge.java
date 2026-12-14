package org.jimm.android.ui;

import android.view.View;
import android.widget.TextView;

import org.jimm.android.R;

public final class UnreadBadge {
    private UnreadBadge() {}

    public static void bind(TextView view, int count) {
        view.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
        if (count <= 0) return;
        var format = java.text.NumberFormat.getIntegerInstance(
                view.getResources().getConfiguration().getLocales().get(0));
        view.setText(count > 99 ? format.format(99) + "+" : format.format(count));
        view.setContentDescription(view.getResources().getQuantityString(R.plurals.chat_unread_badge, count, count));
    }
}
