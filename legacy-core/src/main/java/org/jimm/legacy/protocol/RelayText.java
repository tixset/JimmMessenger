package org.jimm.legacy.protocol;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Plain ICQ text and peer acknowledgement on ICBM channel 2. */
public final class RelayText {
    private static final byte[] RELAY = {9, 0x46, 0x13, 0x49, 0x4c, 0x7f, 0x11, (byte) 0xd1,
            (byte) 0x82, 0x22, 0x44, 0x45, 0x53, 0x54, 0, 0};
    private static final byte[] UTF8 = "{0946134E-4C7F-11D1-8222-444553540000}".getBytes(StandardCharsets.US_ASCII);
    private static final int PREFIX = 51;

    private RelayText() {}

    public record Incoming(String text, int sequence) {}
    public record Receipt(long cookie, String peer) {}

    public static boolean advertised(byte[] capabilities) {
        if (capabilities == null) return false;
        for (int i = 0; i + 16 <= capabilities.length; i += 16) {
            if (matches(capabilities, i, RELAY)) return true;
        }
        return false;
    }

    public static boolean canSend(String value) {
        return value.length() <= 8192 && value.chars().allMatch(c -> c > 0 && c < 128);
    }

    public static byte[] message(long cookie, String peer, int sequence, String text) {
        if (!canSend(text)) throw new IllegalArgumentException("Text cannot use the legacy relay format");
        byte[] body = body(sequence, text);
        byte[] name = peer.getBytes(StandardCharsets.US_ASCII);
        ByteBuffer packet = ByteBuffer.allocate(11 + name.length + 4 + 4 + 26 + 6 + 4 + body.length);
        packet.putLong(cookie).putShort((short) 2).put((byte) name.length).put(name);
        packet.putShort((short) 3).putShort((short) 0);
        packet.putShort((short) 5).putShort((short) (36 + body.length));
        packet.putShort((short) 0).putLong(cookie).put(RELAY);
        packet.putShort((short) 10).putShort((short) 2).putShort((short) 1);
        packet.putShort((short) 0x2711).putShort((short) body.length).put(body);
        return packet.array();
    }

    public static Incoming readMessage(byte[] wrapper, long cookie) {
        if (wrapper == null || wrapper.length < 26 || !matches(wrapper, 10, RELAY)) return null;
        ByteBuffer in = ByteBuffer.wrap(wrapper);
        if (in.getShort() != 0 || in.getLong() != cookie) return null;
        in.position(26);
        while (in.remaining() >= 4) {
            int type = Short.toUnsignedInt(in.getShort());
            int length = Short.toUnsignedInt(in.getShort());
            if (length > in.remaining()) return null;
            if (type == 0x2711) return readBody(Arrays.copyOfRange(wrapper, in.position(), in.position() + length));
            in.position(in.position() + length);
        }
        return null;
    }

    public static byte[] acknowledge(long cookie, String peer, int sequence) {
        byte[] name = peer.getBytes(StandardCharsets.US_ASCII);
        byte[] body = body(sequence, "");
        return ByteBuffer.allocate(13 + name.length + body.length).putLong(cookie).putShort((short) 2)
                .put((byte) name.length).put(name).putShort((short) 3).put(body).array();
    }

    public static Receipt readReceipt(byte[] packet) {
        if (packet == null || packet.length < 13 + PREFIX + 1) return null;
        ByteBuffer in = ByteBuffer.wrap(packet);
        long cookie = in.getLong();
        if (in.getShort() != 2) return null;
        int length = Byte.toUnsignedInt(in.get());
        if (length < 1 || length > 10 || in.remaining() < length + 2 + PREFIX + 1) return null;
        String peer = new String(packet, 11, length, StandardCharsets.US_ASCII);
        in.position(11 + length);
        if (!peer.matches("[0-9]+") || in.getShort() != 3) return null;
        var body = readBody(Arrays.copyOfRange(packet, in.position(), packet.length));
        return body == null || !body.text().isEmpty() ? null : new Receipt(cookie, peer);
    }

    private static byte[] body(int sequence, String text) {
        byte[] raw = text.getBytes(StandardCharsets.US_ASCII);
        return ByteBuffer.allocate(PREFIX + 2 + raw.length + 1).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short) 27).putShort((short) 8).put(new byte[16]).putInt(3)
                .put(new byte[]{0, 0, 4}).putShort((short) sequence)
                .putShort((short) 14).putShort((short) sequence).put(new byte[12])
                .put((byte) 1).put((byte) 0).putShort((short) 0).putShort((short) 0x0001)
                .putShort((short) (raw.length + 1)).put(raw).put((byte) 0).array();
    }

    private static Incoming readBody(byte[] body) {
        if (body.length < PREFIX + 3) return null;
        ByteBuffer in = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN);
        if (in.getShort(0) != 27 || in.getShort(29) != 14 || body[45] != 1 || body[46] != 0) return null;
        for (int i = 4; i < 20; i++) if (body[i] != 0) return null;
        int size = Short.toUnsignedInt(in.getShort(PREFIX));
        int end = PREFIX + 2 + size;
        if (size == 0 || end > body.length || body[end - 1] != 0) return null;
        boolean unicode = end + 12 <= body.length && in.getInt(end + 8) == UTF8.length
                && matches(body, end + 12, UTF8);
        var charset = unicode ? StandardCharsets.UTF_8 : java.nio.charset.Charset.forName("windows-1251");
        return new Incoming(new String(body, PREFIX + 2, size - 1, charset), Short.toUnsignedInt(in.getShort(27)));
    }

    private static boolean matches(byte[] source, int offset, byte[] pattern) {
        if (offset > source.length - pattern.length) return false;
        for (int i = 0; i < pattern.length; i++) if (source[offset + i] != pattern[i]) return false;
        return true;
    }
}
