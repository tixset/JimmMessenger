package org.jimm.android.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import org.jimm.android.R;
import org.jimm.android.state.AppState;
import org.jimm.legacy.protocol.SsiPrivacy;

import java.util.List;

public class StatusTextListAdapter extends BaseAdapter {
    private static final int VIEW_TYPE_STATUS = 0;
    private static final int VIEW_TYPE_SEPARATOR = 1;

    private final Context context;
    private final List<String> items;
    private final LayoutInflater inflater;
    private final boolean useXStatusIcons;
    private final String selectedPrivacy;

    public StatusTextListAdapter(Context context, List<String> items) {
        this(context, items, false);
    }

    public StatusTextListAdapter(Context context, List<String> items, boolean useXStatusIcons) {
        this(context, items, useXStatusIcons, null);
    }

    public StatusTextListAdapter(Context context, List<String> items, boolean useXStatusIcons, String selectedPrivacy) {
        this.context = context;
        this.items = items;
        this.inflater = LayoutInflater.from(context);
        this.useXStatusIcons = useXStatusIcons;
        this.selectedPrivacy = selectedPrivacy;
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

        AppState state = AppState.get(context);
        String current = selectedPrivacy != null ? selectedPrivacy
                : useXStatusIcons ? state.getXStatus() : state.getStatus();
        boolean selected = text.equalsIgnoreCase(current);
        title.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        view.setSelected(selected);

        Bitmap bitmap;
        if (selectedPrivacy != null) {
            SsiPrivacy.Mode mode = SsiPrivacy.Mode.fromLabel(text);
            bitmap = StatusSpriteProvider.getPrivacyIcon(context, mode);
            title.setSingleLine(false);
        } else if (useXStatusIcons) {
            bitmap = XStatusSpriteProvider.getIconForName(context, text);
        } else {
            int iconIndex = OwnStatusMenu.iconIndexForItem(text);
            bitmap = iconIndex >= 0 ? StatusSpriteProvider.getIcon(context, iconIndex) : null;
        }
        if (useXStatusIcons) {
            int size = Math.round(22 * context.getResources().getDisplayMetrics().density);
            android.view.ViewGroup.LayoutParams params = icon.getLayoutParams();
            params.width = size;
            params.height = size;
            icon.setLayoutParams(params);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if (bitmap != null) icon.setImageBitmap(bitmap);
            else icon.setImageResource(R.drawable.ic_xstatus_none);
        } else if (bitmap != null) {
            PixelArt.setPixelIcon(icon, bitmap);
        } else {
            icon.setImageResource(android.R.color.transparent);
        }
        title.setText(selectedPrivacy != null ? UiStatusLabels.privacy(context, SsiPrivacy.Mode.fromLabel(text))
                : useXStatusIcons ? UiStatusLabels.extended(context, text) : UiStatusLabels.presence(context, text));
        return view;
    }
}
