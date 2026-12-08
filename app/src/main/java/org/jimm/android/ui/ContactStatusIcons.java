package org.jimm.android.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.View;
import android.widget.ImageView;

import org.jimm.android.R;
import org.jimm.android.model.Contact;

public final class ContactStatusIcons {
    public record Status(String presence, String extended, boolean authorized, boolean birthday,
                         boolean unread, boolean typing) {
        public static Status from(Contact contact, boolean unread, boolean typing) {
            return contact == null ? new Status("Offline", null, true, false, unread, typing)
                    : new Status(contact.getStatus(), contact.getXStatus(), contact.isAuthorized(),
                            contact.hasBirthdayBalloon(), unread, typing);
        }

        public boolean blinking() { return unread || typing; }
    }

    private static Bitmap typingIcon;

    private ContactStatusIcons() {}

    public static void bind(View row, Status status, boolean blinkOn) {
        ImageView presence = row.findViewById(R.id.menuItemIcon);
        bindPresence(presence, status, blinkOn);
        ImageView extended = row.findViewById(R.id.contactRowXStatus);
        Context context = row.getContext();
        Bitmap icon = XStatusSpriteProvider.getIconForName(context, status.extended());
        extended.setVisibility(icon == null ? View.GONE : View.VISIBLE);
        if (icon != null) PixelArt.setPixelIcon(extended, icon, extended.getLayoutParams().width);
        extended.setContentDescription(icon == null ? null : context.getString(R.string.contact_xstatus_description,
                UiStatusLabels.extended(context, status.extended())));
        row.findViewById(R.id.contactRowBirthday).setVisibility(status.birthday() ? View.VISIBLE : View.GONE);
    }

    public static void bindPresence(ImageView image, Status status, boolean blinkOn) {
        Context context = image.getContext();
        Bitmap icon;
        if (status.unread() && blinkOn) {
            icon = StatusSpriteProvider.getUnreadMessageIcon(context);
        } else if (status.typing() && blinkOn != status.unread()) {
            if (typingIcon == null) typingIcon = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_status_typing);
            icon = typingIcon;
        } else {
            icon = status.authorized() ? null : StatusSpriteProvider.getNoAuthIcon(context);
            if (icon == null) icon = StatusSpriteProvider.getIcon(context, StatusSpriteProvider.indexForStatus(status.presence()));
        }
        if (icon == null) image.setImageResource(android.R.color.transparent);
        else PixelArt.setPixelIcon(image, icon, image.getLayoutParams().width);
        // Keep the accessible label stable across blink phases.
        image.setContentDescription(status.typing() ? context.getString(R.string.chat_peer_typing)
                : status.unread() ? context.getString(R.string.ui_unread_messages)
                : UiStatusLabels.presence(context, status.presence()));
    }
}
