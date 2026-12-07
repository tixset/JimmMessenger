package org.jimm.android.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import org.jimm.android.R;
import org.jimm.android.model.MenuEntry;

import java.util.List;

public class MenuEntryAdapter extends BaseAdapter {
    private final Context context;
    private final List<MenuEntry> entries;
    private final LayoutInflater inflater;
    private final boolean tintDrawables;
    private final boolean compact;

    public MenuEntryAdapter(Context context, List<MenuEntry> entries) {
        this(context, entries, false);
    }

    public MenuEntryAdapter(Context context, List<MenuEntry> entries, boolean tintDrawables) {
        this(context, entries, tintDrawables, false);
    }

    public MenuEntryAdapter(Context context, List<MenuEntry> entries, boolean tintDrawables, boolean compact) {
        this.compact = compact;
        this.context = context;
        this.tintDrawables = tintDrawables;
        this.entries = entries;
        this.inflater = LayoutInflater.from(context);
    }

    @Override
    public int getCount() {
        return entries.size();
    }

    @Override
    public Object getItem(int position) {
        return entries.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override public boolean areAllItemsEnabled() {
        return entries.stream().noneMatch(MenuEntry::isSeparator);
    }

    @Override public boolean isEnabled(int position) {
        return !entries.get(position).isSeparator();
    }

    @Override public int getViewTypeCount() { return 2; }

    @Override public int getItemViewType(int position) { return isEnabled(position) ? 0 : 1; }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (!isEnabled(position)) {
            return convertView != null ? convertView : inflater.inflate(R.layout.menu_separator_item, parent, false);
        }

        View view = convertView;
        if (view == null) {
            view = inflater.inflate(compact ? R.layout.chat_menu_item : R.layout.menu_list_item, parent, false);
        }

        MenuEntry entry = entries.get(position);
        ImageView icon = view.findViewById(R.id.menuItemIcon);
        TextView title = view.findViewById(R.id.menuItemText);

        icon.clearColorFilter();
        boolean extended = entry.getIconIndex() == MiconSpriteProvider.ICON_CURRENT_XSTATUS;
        int size = Math.round((compact ? 16 : extended ? 18 : 20) * context.getResources().getDisplayMetrics().density);
        ViewGroup.LayoutParams params = icon.getLayoutParams();
        params.width = size;
        params.height = size;
        icon.setLayoutParams(params);
        // Use drawable resource if available, otherwise use micon sprite
        if (entry.getDrawableResId() != 0) {
            icon.setImageResource(entry.getDrawableResId());
            if (tintDrawables) {
                icon.setColorFilter(title.getCurrentTextColor());
            }
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        } else {
            Bitmap bitmap = MiconSpriteProvider.getIcon(context, entry.getIconIndex());
            if (bitmap != null && extended) {
                icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                icon.setImageBitmap(bitmap);
            } else if (bitmap != null) {
                PixelArt.setPixelIcon(icon, bitmap);
            } else if (entry.getIconIndex() == MiconSpriteProvider.ICON_CURRENT_XSTATUS) {
                icon.setImageResource(R.drawable.ic_menu_extended_status);
                icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            } else {
                icon.setImageResource(android.R.color.transparent);
            }
        }
        title.setText(entry.getTitle());

        return view;
    }
}
