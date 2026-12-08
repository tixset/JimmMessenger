package org.jimm.legacy.protocol;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

public final class TypingNotification {
    public static final int FAMILY = 4;
    public static final int COMMAND = 0x14;
    public static final int STOPPED = 0;
    public static final int PAUSED = 1;
    public static final int TYPING = 2;
    public static final int CLOSED = 0x0F;

    public record Event(String peer, int state) {}

    private TypingNotification() {}

    public static byte[] encode(String peer, int state) {
        byte[] uin = peer.getBytes(StandardCharsets.US_ASCII);
        return ByteBuffer.allocate(13 + uin.length)
                .putLong(0).putShort((short) 1).put((byte) uin.length).put(uin).putShort((short) state).array();
    }

    public static Event decode(byte[] payload) {
        if (payload == null || payload.length < 14) return null;
        ByteBuffer data = ByteBuffer.wrap(payload);
        data.position(10);
        int length = Byte.toUnsignedInt(data.get());
        if (length == 0 || length > 10 || data.remaining() < length + 2) return null;
        byte[] peer = new byte[length];
        data.get(peer);
        for (byte digit : peer) {
            if (digit < '0' || digit > '9') return null;
        }
        int state = Short.toUnsignedInt(data.getShort());
        return state <= TYPING || state == CLOSED ? new Event(new String(peer, StandardCharsets.US_ASCII), state) : null;
    }
}
