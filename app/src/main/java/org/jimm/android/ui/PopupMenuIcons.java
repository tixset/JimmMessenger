package org.jimm.android.ui;

import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.widget.ListPopupWindow;
import androidx.appcompat.widget.PopupMenu;

import org.jimm.android.R;
import org.jimm.android.model.MenuEntry;

import java.util.ArrayList;

public final class PopupMenuIcons {
    private PopupMenuIcons() {}

    public static void show(PopupMenu popup, View anchor) {
        var menu = popup.getMenu();
        var ids = new ArrayList<Integer>();
        var entries = new ArrayList<MenuEntry>();
        for (int i = 0; i < menu.size(); i++) {
            var item = menu.getItem(i);
            if (!item.isVisible()) continue;
            ids.add(item.getItemId());
            entries.add(new MenuEntry(item.getTitle().toString(), 0));
        }

        var adapter = new MenuEntryAdapter(anchor.getContext(), entries) {
            @Override public boolean areAllItemsEnabled() { return false; }

            @Override public boolean isEnabled(int position) {
                return menu.findItem(ids.get(position)).isEnabled();
            }

            @Override public View getView(int position, View recycled, ViewGroup parent) {
                View row = super.getView(position, recycled, parent);
                var item = menu.findItem(ids.get(position));
                ImageView image = row.findViewById(R.id.menuItemIcon);
                TextView title = row.findViewById(R.id.menuItemText);
                image.setImageDrawable(item.getIcon());
                image.clearColorFilter();
                if (item.getItemId() != R.string.show_birthday_balloon) image.setColorFilter(title.getCurrentTextColor());
                title.setEnabled(item.isEnabled());
                title.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0,
                        item.isCheckable() ? (item.isChecked() ? R.drawable.ic_menu_check_on : R.drawable.ic_menu_check_off) : 0, 0);
                return row;
            }
        };
        show(anchor, adapter, position -> menu.performIdentifierAction(ids.get(position), 0));
    }

    public static void show(View anchor, android.widget.ListAdapter adapter, java.util.function.IntConsumer onPick) {
        var list = new ListPopupWindow(anchor.getContext());
        list.setAnchorView(anchor);
        list.setDropDownGravity(android.view.Gravity.END);
        list.setModal(true);
        var context = anchor.getContext();
        list.setBackgroundDrawable(context.getDrawable(R.drawable.bg_menu_popup));
        list.setListSelector(context.getDrawable(R.drawable.list_selector));
        var metrics = anchor.getResources().getDisplayMetrics();
        list.setContentWidth(Math.min(Math.round(312 * metrics.density), metrics.widthPixels - Math.round(32 * metrics.density)));
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (!adapter.isEnabled(position)) return;
            list.dismiss();
            onPick.accept(position);
        });
        list.show();
    }
}
