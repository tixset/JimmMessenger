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

import java.util.List;

public class StatusTextListAdapter extends BaseAdapter {
    private static final int VIEW_TYPE_STATUS = 0;
    private static final int VIEW_TYPE_SEPARATOR = 1;

    private final Context context;
    private final List<String> items;
    private final LayoutInflater inflater;
    private final boolean useXStatusIcons;

    public StatusTextListAdapter(Context context, List<String> items) {
        this(context, items, false);
    }

    public StatusTextListAdapter(Context context, List<String> items, boolean useXStatusIcons) {
        this.context = context;
        this.items = items;
        this.inflater = LayoutInflater.from(context);
        this.useXStatusIcons = useXStatusIcons;
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public Object getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public boolean areAllItemsEnabled() {
        return false;
    }

    @Override
    public boolean isEnabled(int position) {
        return getItemViewType(position) == VIEW_TYPE_STATUS;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int position) {
        String text = items.get(position);
        return !useXStatusIcons && OwnStatusMenu.isSeparator(text) ? VIEW_TYPE_SEPARATOR : VIEW_TYPE_STATUS;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        String text = items.get(position);
        if (!useXStatusIcons && OwnStatusMenu.isSeparator(text)) {
            if (convertView == null || convertView.findViewById(R.id.menuItemText) != null) {
                return inflater.inflate(R.layout.menu_separator_item, parent, false);
            }
            return convertView;
        }

        View view = convertView;
        if (view == null || view.findViewById(R.id.menuItemText) == null) {
            view = inflater.inflate(R.layout.menu_list_item, parent, false);
        }
        ImageView icon = view.findViewById(R.id.menuItemIcon);
        TextView title = view.findViewById(R.id.menuItemText);

        Bitmap bitmap;
        if (useXStatusIcons) {
            bitmap = XStatusSpriteProvider.getIconForName(context, text);
        } else {
            int iconIndex = OwnStatusMenu.iconIndexForItem(text);
            bitmap = iconIndex >= 0 ? StatusSpriteProvider.getIcon(context, iconIndex) : null;
        }
        if (bitmap != null) {
            PixelArt.setPixelIcon(icon, bitmap);
        } else {
            icon.setImageResource(android.R.color.transparent);
        }
        title.setText(text);
        return view;
    }
}
