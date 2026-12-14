package org.jimm.legacy.protocol;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

public final class OscarUserInfo {
    private OscarUserInfo() {}

    public static byte[] locateRequest(String uin) {
        byte[] name = uin.getBytes(StandardCharsets.US_ASCII);
        return ByteBuffer.allocate(5 + name.length).putInt(0).put((byte) name.length).put(name).array();
    }

    public static long registrationMillis(byte[] data, String expectedUin) {
        if (data == null || data.length < 5) return 0;
        var block = ByteBuffer.wrap(data);
        int nameLength = (block.get() & 0xFF);
        if (block.remaining() < nameLength + 4) return 0;
        byte[] name = new byte[nameLength];
        block.get(name);
        if (!expectedUin.equals(new String(name, StandardCharsets.US_ASCII))) return 0;
        block.getShort(); // Warning level.
        int count = (block.getShort() & 0xFFFF);
        for (int i = 0; i < count; i++) {
            if (block.remaining() < 4) return 0;
            int type = (block.getShort() & 0xFFFF);
            int length = (block.getShort() & 0xFFFF);
            if (length > block.remaining()) return 0;
            if (type == 0x0005 && length == 4) {
                long seconds = (block.getInt() & 0xFFFFFFFFL);
                return seconds == 0xffffffffL ? 0 : seconds * 1000L;
            }
            block.position(block.position() + length);
        }
        return 0;
    }
}
