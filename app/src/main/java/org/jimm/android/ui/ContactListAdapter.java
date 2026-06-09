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
import org.jimm.android.model.ChatMessage;
import org.jimm.android.model.Contact;
import org.jimm.android.state.AppState;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ContactListAdapter extends BaseAdapter {
    private final Context context;
    private final List<Contact> contacts;
    private final LayoutInflater inflater;
    private final Set<String> unreadUins = new HashSet<>();
    private boolean blinkOn;

    public ContactListAdapter(Context context, List<Contact> contacts) {
        this.context = context;
        this.contacts = contacts;
        this.inflater = LayoutInflater.from(context);
        refreshUnread();
    }

    public void setBlinkOn(boolean blinkOn) {
        this.blinkOn = blinkOn;
    }

    public void refreshUnread() {
        unreadUins.clear();
        for (ChatMessage m : AppState.get(context).getUnreadMessages()) {
            unreadUins.add(m.getContactUin());
        }
    }

    @Override
    public int getCount() {
        return contacts.size();
    }

    @Override
    public Object getItem(int position) {
        return contacts.get(position);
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
        Contact c = contacts.get(position);

        ImageView icon = view.findViewById(R.id.menuItemIcon);
        TextView title = view.findViewById(R.id.menuItemText);

        Bitmap bitmap;
        if (unreadUins.contains(c.getUin()) && blinkOn) {
            bitmap = StatusSpriteProvider.getUnreadMessageIcon(context);
        } else if (!c.isAuthorized()) {
            bitmap = StatusSpriteProvider.getNoAuthIcon(context);
            if (bitmap == null) {
                bitmap = StatusSpriteProvider.getIcon(context, StatusSpriteProvider.indexForStatus(c.getStatus()));
            }
        } else {
            bitmap = StatusSpriteProvider.getIcon(context, StatusSpriteProvider.indexForStatus(c.getStatus()));
        }
        if (bitmap != null) {
            PixelArt.setPixelIcon(icon, bitmap);
        } else {
            icon.setImageResource(android.R.color.transparent);
        }

        title.setText(c.getName() + " (" + c.getUin() + ")");
        return view;
    }
}
