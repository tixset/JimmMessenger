package org.jimm.legacy.protocol;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.regex.Pattern;

/** QIP 2005 PPM, a legacy password-based obfuscation carried by ICQ server relay. */
public final class QipProtectedText {
    private static final byte[] CAPABILITY = {(byte) 0xd3, (byte) 0xd4, 0x53, 0x19, (byte) 0x8b, 0x32, 0x40, 0x3b,
            (byte) 0xac, (byte) 0xc7, (byte) 0xd1, (byte) 0xa9, (byte) 0xe2, (byte) 0xb5, (byte) 0x81, 0x3e};
    private static final byte[] PLUGIN = "{D3D45319-8B32-403B-ACC7-D1A9E2B5813E}".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] RELAY = {9, 0x46, 0x13, 0x49, 0x4c, 0x7f, 0x11, (byte) 0xd1,
            (byte) 0x82, 0x22, 0x44, 0x45, 0x53, 0x54, 0, 0};
    private static final int PREFIX_LENGTH = 53;
    private static final int MAX_CIPHER_LENGTH = 6668;
    private static final Pattern BASE64 = Pattern.compile("[A-Za-z0-9+/]+={0,2}");

    private QipProtectedText() {}

    public static byte[] capability() { return CAPABILITY.clone(); }

    public static boolean advertised(byte[] capabilities) {
        if (capabilities == null) return false;
        for (int i = 0; i + CAPABILITY.length <= capabilities.length; i += CAPABILITY.length) {
            if (matches(capabilities, i, CAPABILITY)) return true;
        }
        return false;
    }

    public static byte[] transform(byte[] input, byte[] password, boolean encrypt) {
        if (password.length == 0) throw new IllegalArgumentException("Enter a message password");
        int seed = 0x1b5f;
        int passwordSum = 0;
        for (byte value : password) passwordSum += value & 255;
        byte[] result = new byte[input.length];
        for (int i = 0; i < input.length; i++) {
            result[i] = (byte) (input[i] ^ (seed >>> 8));
            int cipher = (encrypt ? result[i] : input[i]) & 255;
            seed = (seed + cipher) * 0xa8c3 + passwordSum + 0x3e9;
        }
        return result;
    }

    public record Incoming(String ciphertext, int sequence) {}

    public static byte[] message(long cookie, String peer, int sequence, String ciphertext) {
        if (!validCiphertext(ciphertext)) throw new IllegalArgumentException("Invalid QIP protected message");
        byte[] raw = ciphertext.getBytes(StandardCharsets.US_ASCII);
        byte[] name = peer.getBytes(StandardCharsets.US_ASCII);
        var body = ByteBuffer.allocate(104 + raw.length).order(ByteOrder.LITTLE_ENDIAN);
        body.putShort((short) 27).putShort((short) 10).put(new byte[16]).putInt(3).put(new byte[3])
                .putShort((short) sequence).putShort((short) 14).putShort((short) sequence).put(new byte[12])
                .put((byte) 1).put((byte) 0).putShort((short) 0).putShort((short) 4)
                .putShort((short) (raw.length + 1)).put(raw).put((byte) 0)
                .putInt(0).put(new byte[]{(byte) 0xff, (byte) 0xff, (byte) 0xff, 0})
                .putInt(PLUGIN.length).put(PLUGIN);
        int rendezvousSize = 26 + 6 + 4 + 4 + body.capacity();
        return ByteBuffer.allocate(11 + name.length + 4 + rendezvousSize + 4)
                .putLong(cookie).putShort((short) 2).put((byte) name.length).put(name)
                .putShort((short) 5).putShort((short) rendezvousSize)
                .putShort((short) 0).putLong(cookie).put(RELAY)
                .putShort((short) 10).putShort((short) 2).putShort((short) 1)
                .putShort((short) 15).putShort((short) 0)
                .putShort((short) 0x2711).putShort((short) body.capacity()).put(body.array())
                .putShort((short) 3).putShort((short) 0).array();
    }

    public static Incoming readMessage(byte[] wrapper, long cookie) {
        if (wrapper == null || wrapper.length < 26 || !matches(wrapper, 10, RELAY)) return null;
        ByteBuffer packet = ByteBuffer.wrap(wrapper);
        if (packet.getShort() != 0 || packet.getLong() != cookie) return null;
        packet.position(26);
        while (packet.remaining() >= 4) {
            int type = (packet.getShort() & 0xFFFF);
            int length = (packet.getShort() & 0xFFFF);
            if (length > packet.remaining()) return null;
            if (type == 0x2711) return readBody(Arrays.copyOfRange(wrapper, packet.position(), packet.position() + length));
            packet.position(packet.position() + length);
        }
        return null;
    }

    private static Incoming readBody(byte[] bytes) {
        var body = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (bytes.length < 104 || body.getShort(0) != 27 || body.getShort(29) != 14
                || bytes[45] != 1 || bytes[46] != 0 || body.getShort(49) != 4) return null;
        int size = (body.getShort(51) & 0xFFFF);
        int end = PREFIX_LENGTH + size;
        if (size < 2 || end + 12 + PLUGIN.length > bytes.length || bytes[end - 1] != 0
                || body.getInt(end + 8) != PLUGIN.length || !matches(bytes, end + 12, PLUGIN)) return null;
        String ciphertext = new String(bytes, PREFIX_LENGTH, size - 1, StandardCharsets.US_ASCII);
        return validCiphertext(ciphertext) ? new Incoming(ciphertext, (body.getShort(27) & 0xFFFF)) : null;
    }

    private static boolean validCiphertext(String text) {
        return !text.isEmpty() && text.length() <= MAX_CIPHER_LENGTH && (text.length() & 3) == 0
                && BASE64.matcher(text).matches();
    }

    private static boolean matches(byte[] source, int offset, byte[] pattern) {
        if (offset < 0 || source.length - offset < pattern.length) return false;
        for (int i = 0; i < pattern.length; i++) if (source[offset + i] != pattern[i]) return false;
        return true;
    }
}
