package org.jimm.android.model;

import android.content.Context;

import org.jimm.android.R;

public class ChatMessage {
    public enum Delivery {
        NONE, QUEUED, WAITING, ACCEPTED, DELIVERED, FAILED, UNKNOWN, CANCELLED;

        public String text(Context context) {
            int id = switch (this) {
                case NONE -> 0;
                case QUEUED -> R.string.label_queued;
                case WAITING -> R.string.label_awaiting_server_confirmation;
                case ACCEPTED -> R.string.label_accepted_by_server;
                case DELIVERED -> R.string.label_delivered;
                case FAILED -> R.string.label_send_failed;
                case UNKNOWN -> R.string.label_delivery_unconfirmed;
                case CANCELLED -> R.string.chat_send_cancelled;
            };
            return id == 0 ? "" : context.getString(id);
        }

        public static Delivery restore(String name) {
            if (name == null) return NONE;
            try {
                return valueOf(name);
            } catch (IllegalArgumentException ex) {
                return NONE;
            }
        }
    }

    private final String id;
    private volatile Delivery delivery;
    private final String contactUin;
    private final String text;
    private final long timestamp;
    private final boolean incoming;
    private boolean read;
    private final boolean system;
    private final String author;
    private final String groupEvent;
    private final boolean protectedText;
    private final String attachment;

    public ChatMessage(String contactUin, String text, long timestamp, boolean incoming, boolean read) {
        this(java.util.UUID.randomUUID().toString(), contactUin, text, timestamp, incoming, read, Delivery.NONE);
    }

    public ChatMessage(String id, String contactUin, String text, long timestamp, boolean incoming, boolean read,
                       Delivery delivery) {
        this(id, contactUin, text, timestamp, incoming, read, delivery, false);
    }

    public ChatMessage(String id, String contactUin, String text, long timestamp, boolean incoming, boolean read,
                       Delivery delivery, boolean system) {
        this(id, contactUin, text, timestamp, incoming, read, delivery, system, "");
    }

    public ChatMessage(String id, String contactUin, String text, long timestamp, boolean incoming, boolean read,
                       Delivery delivery, boolean system, String author) {
        this(id, contactUin, text, timestamp, incoming, read, delivery, system, author, "");
    }

    public ChatMessage(String id, String contactUin, String text, long timestamp, boolean incoming, boolean read,
                       Delivery delivery, boolean system, String author, String groupEvent) {
        this(id, contactUin, text, timestamp, incoming, read, delivery, system, author, groupEvent, false);
    }

    public ChatMessage(String id, String contactUin, String text, long timestamp, boolean incoming, boolean read,
                       Delivery delivery, boolean system, String author, String groupEvent, boolean protectedText) {
        this(id, contactUin, text, timestamp, incoming, read, delivery, system, author, groupEvent, protectedText, "");
    }

    public ChatMessage(String id, String contactUin, String text, long timestamp, boolean incoming, boolean read,
                       Delivery delivery, boolean system, String author, String groupEvent, boolean protectedText,
                       String attachment) {
        this.id = id;
        this.delivery = delivery;
        this.contactUin = contactUin;
        this.text = text;
        this.timestamp = timestamp;
        this.incoming = incoming;
        this.read = read;
        this.system = system;
        this.author = author;
        this.groupEvent = groupEvent;
        this.protectedText = protectedText;
        this.attachment = attachment;
    }

    public static ChatMessage systemNotice(String peer, String text, long timestamp, boolean incoming, boolean read) {
        return new ChatMessage(java.util.UUID.randomUUID().toString(), peer, text, timestamp, incoming, read,
                Delivery.NONE, true);
    }

    public static ChatMessage groupNotice(String group, String text, long timestamp, String event) {
        return new ChatMessage(java.util.UUID.randomUUID().toString(), group, text, timestamp, true, false,
                Delivery.NONE, true, "", event);
    }

    public String getGroupEvent() { return groupEvent; }

    public static ChatMessage systemNotice(String id, String peer, String text, long timestamp, boolean incoming, boolean read) {
        return new ChatMessage(id, peer, text, timestamp, incoming, read,
                incoming ? Delivery.NONE : Delivery.DELIVERED, true, "", "", false);
    }
    public static ChatMessage attachmentNotice(String id, String peer, String text, long timestamp,
                                               boolean incoming, String attachment) {
        return new ChatMessage(id, peer, text, timestamp, incoming, !incoming,
                incoming ? Delivery.NONE : Delivery.DELIVERED, true, "", "", false, attachment);
    }

    public String getAttachment() { return attachment; }

    public static ChatMessage protectedMessage(String peer, String ciphertext, long timestamp, boolean incoming) {
        return new ChatMessage(java.util.UUID.randomUUID().toString(), peer, ciphertext, timestamp,
                incoming, !incoming, Delivery.NONE, false, "", "", true);
    }

    public boolean isProtectedText() { return protectedText; }

    public String preview(Context context) {
        return protectedText ? context.getString(R.string.chat_protected_message) : text;
    }

    public static ChatMessage groupText(String group, String author, String text, long timestamp, boolean incoming) {
        return new ChatMessage(java.util.UUID.randomUUID().toString(), group, text, timestamp, incoming, !incoming,
                incoming ? Delivery.NONE : Delivery.DELIVERED, false, author);
    }

    public String getAuthor() { return author; }

    public boolean isSystem() { return system; }

    public String getId() { return id; }
    public Delivery getDelivery() { return delivery; }
    public void setDelivery(Delivery value) { delivery = value; }

    public String getContactUin() {
        return contactUin;
    }

    public String getText() {
        return text;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public boolean isIncoming() {
        return incoming;
    }

    public boolean isRead() {
        return read;
    }

    public void setRead(boolean read) {
        this.read = read;
    }
}
