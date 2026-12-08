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
import org.jimm.android.model.Contact;
import org.jimm.android.state.AppState;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ContactListAdapter extends BaseAdapter {
    private final Context context;
    public record GroupRow(int groupId, String name, boolean collapsed, int online, int total) {}

    private List<Object> rows = java.util.Collections.emptyList();
    private final LayoutInflater inflater;
    private final Set<String> unreadUins = new HashSet<>();
    private boolean blinkOn;

    public ContactListAdapter(Context context) {
        this.context = context;
        this.inflater = LayoutInflater.from(context);
        refreshUnread();
    }

    private record ContactSnapshot(String uin, String name, String status, String xStatus, boolean authorized,
                                   boolean birthday, boolean unread) {}
    private record Bound(Object snapshot, ImageView icon, TextView title, ImageView xStatus, ImageView birthday) {}
    private List<Object> snapshots = java.util.Collections.emptyList();

    public void setRows(List<Object> newRows, android.widget.ListView list) {
        List<Object> next = new java.util.ArrayList<>(newRows.size());
        for (Object row : newRows) {
            if (row instanceof Contact contact) {
                next.add(new ContactSnapshot(contact.getUin(), contact.getName(), contact.getStatus(),
                        contact.getXStatus(), contact.isAuthorized(), contact.hasBirthdayBalloon(),
                        unreadUins.contains(contact.getUin())));
            } else next.add(row);
        }
        int first = list.getFirstVisiblePosition();
        int top = list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop() - list.getPaddingTop();
        Object anchor = first >= 0 && first < snapshots.size() ? identity(snapshots.get(first)) : null;
        boolean structureChanged = next.size() != snapshots.size();
        for (int i = 0; !structureChanged && i < next.size(); i++) {
            structureChanged = !identity(next.get(i)).equals(identity(snapshots.get(i)));
        }
        rows = newRows;
        snapshots = next;
        if (structureChanged) {
            notifyDataSetChanged();
            if (anchor != null) {
                for (int i = 0; i < next.size(); i++) {
                    if (anchor.equals(identity(next.get(i)))) {
                        list.setSelectionFromTop(i, top);
                        break;
                    }
                }
            }
        } else {
            for (int child = 0; child < list.getChildCount(); child++) {
                int position = first + child;
                if (position < next.size()) bind(list.getChildAt(child), next.get(position));
            }
        }
    }

    private static Object identity(Object row) {
        if (row instanceof ContactSnapshot contact) return "contact:" + contact.uin();
        if (row instanceof GroupRow group) return group.groupId();
        return row;
    }

    public void blink(android.widget.ListView list, boolean value) {
        blinkOn = value;
        if (unreadUins.isEmpty()) return;
        for (int i = 0; i < list.getChildCount(); i++) {
            int index = list.getFirstVisiblePosition() + i;
            if (index >= snapshots.size() || !(snapshots.get(index) instanceof ContactSnapshot c) || !c.unread()) continue;
            if (list.getChildAt(i).getTag() instanceof Bound bound && c.equals(bound.snapshot())) {
                bindStatus(bound.icon(), c);
            }
        }
    }

    @Override
    public boolean areAllItemsEnabled() {
        return false;
    }

    @Override
    public boolean isEnabled(int position) {
        return !(getItem(position) instanceof String);
    }

    public void setBlinkOn(boolean blinkOn) {
        this.blinkOn = blinkOn;
    }

    public void refreshUnread() {
        unreadUins.clear();
        unreadUins.addAll(AppState.get(context).getUnreadPeers());
    }

    @Override
    public int getCount() {
        return rows.size();
    }

    @Override
    public Object getItem(int position) {
        return rows.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View view = convertView;
        if (view == null) {
            view = inflater.inflate(R.layout.contact_list_item, parent, false);
        }

        bind(view, snapshots.get(position));
        return view;
    }

    private void bind(View view, Object row) {
        Bound previous = view.getTag() instanceof Bound b ? b : null;
        if (previous != null && previous.snapshot().equals(row)) return;
        ImageView icon = previous == null ? view.findViewById(R.id.menuItemIcon) : previous.icon();
        TextView title = previous == null ? view.findViewById(R.id.menuItemText) : previous.title();
        ImageView xStatus = previous == null ? view.findViewById(R.id.contactRowXStatus) : previous.xStatus();
        ImageView birthday = previous == null ? view.findViewById(R.id.contactRowBirthday) : previous.birthday();
        view.setTag(new Bound(row, icon, title, xStatus, birthday));
        xStatus.setVisibility(View.GONE);
        xStatus.setContentDescription(null);
        birthday.setVisibility(View.GONE);
        if (row instanceof GroupRow group) {
            icon.setImageResource(group.collapsed() ? R.drawable.ic_contact_group_closed : R.drawable.ic_contact_group_open);
            icon.setColorFilter(title.getCurrentTextColor());
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setText(context.getString(R.string.group_members_count, group.name(), group.online(), group.total()));
            icon.setContentDescription(context.getString(group.collapsed() ? R.string.contact_group_collapsed : R.string.contact_group_expanded));
            return;
        }
        title.setTypeface(null, android.graphics.Typeface.NORMAL);
        icon.clearColorFilter();
        icon.setContentDescription(null);
        if (row instanceof String text) {
            icon.setImageDrawable(null);
            title.setText(text);
            return;
        }
        ContactSnapshot contact = (ContactSnapshot) row;
        bindStatus(icon, contact);
        Bitmap xStatusIcon = XStatusSpriteProvider.getIconForName(context, contact.xStatus());
        if (xStatusIcon != null) {
            PixelArt.setPixelIcon(xStatus, xStatusIcon, xStatus.getLayoutParams().width);
            xStatus.setContentDescription(context.getString(R.string.contact_xstatus_description, UiStatusLabels.extended(context, contact.xStatus())));
            xStatus.setVisibility(View.VISIBLE);
        }
        birthday.setVisibility(contact.birthday() ? View.VISIBLE : View.GONE);
        title.setText(Contact.labelWithUin(contact.uin(), contact.name()));
    }

    private void bindStatus(ImageView icon, ContactSnapshot contact) {
        Bitmap bitmap = null;
        if (contact.unread() && blinkOn) bitmap = StatusSpriteProvider.getUnreadMessageIcon(context);
        else if (!contact.authorized()) bitmap = StatusSpriteProvider.getNoAuthIcon(context);
        if (bitmap == null) {
            bitmap = StatusSpriteProvider.getIcon(context, StatusSpriteProvider.indexForStatus(contact.status()));
        }
        if (bitmap != null) PixelArt.setPixelIcon(icon, bitmap);
        else icon.setImageResource(android.R.color.transparent);
    }
}
