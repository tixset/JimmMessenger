package org.jimm.android.model;

public class ChatMessage {
    private final String contactUin;
    private final String text;
    private final long timestamp;
    private final boolean incoming;
    private boolean read;

    public ChatMessage(String contactUin, String text, long timestamp, boolean incoming, boolean read) {
        this.contactUin = contactUin;
        this.text = text;
        this.timestamp = timestamp;
        this.incoming = incoming;
        this.read = read;
    }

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
