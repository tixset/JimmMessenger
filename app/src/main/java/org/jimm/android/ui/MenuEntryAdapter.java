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

    public MenuEntryAdapter(Context context, List<MenuEntry> entries) {
        this.context = context;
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

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View view = convertView;
        if (view == null) {
            view = inflater.inflate(R.layout.menu_list_item, parent, false);
        }

        MenuEntry entry = entries.get(position);
        ImageView icon = view.findViewById(R.id.menuItemIcon);
        TextView title = view.findViewById(R.id.menuItemText);

        // Use drawable resource if available, otherwise use micon sprite
        if (entry.getDrawableResId() != 0) {
            icon.setImageResource(entry.getDrawableResId());
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        } else {
            Bitmap bitmap = MiconSpriteProvider.getIcon(context, entry.getIconIndex());
            if (bitmap != null) {
                PixelArt.setPixelIcon(icon, bitmap);
            } else {
                icon.setImageResource(android.R.color.transparent);
            }
        }
        title.setText(entry.getTitle());

        return view;
    }
}
