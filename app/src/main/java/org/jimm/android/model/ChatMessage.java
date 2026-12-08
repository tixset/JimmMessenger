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

    public ChatMessage(String contactUin, String text, long timestamp, boolean incoming, boolean read) {
        this(java.util.UUID.randomUUID().toString(), contactUin, text, timestamp, incoming, read, Delivery.NONE);
    }

    public ChatMessage(String id, String contactUin, String text, long timestamp, boolean incoming, boolean read,
                       Delivery delivery) {
        this.id = id;
        this.delivery = delivery;
        this.contactUin = contactUin;
        this.text = text;
        this.timestamp = timestamp;
        this.incoming = incoming;
        this.read = read;
    }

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
