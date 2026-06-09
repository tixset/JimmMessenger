package org.jimm.legacy.protocol;

import java.nio.charset.StandardCharsets;

final class ByteUtil {
    private ByteUtil() {
    }

    static int getByte(byte[] buf, int off) {
        return buf[off] & 0xFF;
    }

    static void putByte(byte[] buf, int off, int val) {
        buf[off] = (byte) (val & 0xFF);
    }

    static int getWord(byte[] buf, int off, boolean bigEndian) {
        if (bigEndian) {
            return ((buf[off] & 0xFF) << 8) | (buf[off + 1] & 0xFF);
        }
        return (buf[off] & 0xFF) | ((buf[off + 1] & 0xFF) << 8);
    }

    static int getWord(byte[] buf, int off) {
        return getWord(buf, off, true);
    }

    static void putWord(byte[] buf, int off, int val) {
        buf[off] = (byte) ((val >>> 8) & 0xFF);
        buf[off + 1] = (byte) (val & 0xFF);
    }

    static void putWord(byte[] buf, int off, int val, boolean bigEndian) {
        if (bigEndian) {
            putWord(buf, off, val);
        } else {
            buf[off] = (byte) (val & 0xFF);
            buf[off + 1] = (byte) ((val >>> 8) & 0xFF);
        }
    }

    static int getDWord(byte[] buf, int off, boolean bigEndian) {
        if (bigEndian) {
            return ((buf[off] & 0xFF) << 24)
                    | ((buf[off + 1] & 0xFF) << 16)
                    | ((buf[off + 2] & 0xFF) << 8)
                    | (buf[off + 3] & 0xFF);
        }
        return (buf[off] & 0xFF)
                | ((buf[off + 1] & 0xFF) << 8)
                | ((buf[off + 2] & 0xFF) << 16)
                | ((buf[off + 3] & 0xFF) << 24);
    }

    static long getDWordAsLong(byte[] buf, int off, boolean bigEndian) {
        return getDWord(buf, off, bigEndian) & 0xFFFFFFFFL;
    }

    static long getDWordAsLong(byte[] buf, int off) {
        return getDWordAsLong(buf, off, true);
    }

    static void putDWord(byte[] buf, int off, int val) {
        buf[off] = (byte) ((val >>> 24) & 0xFF);
        buf[off + 1] = (byte) ((val >>> 16) & 0xFF);
        buf[off + 2] = (byte) ((val >>> 8) & 0xFF);
        buf[off + 3] = (byte) (val & 0xFF);
    }

    static void putDWord(byte[] buf, int off, int val, boolean bigEndian) {
        if (bigEndian) {
            putDWord(buf, off, val);
        } else {
            buf[off] = (byte) (val & 0xFF);
            buf[off + 1] = (byte) ((val >>> 8) & 0xFF);
            buf[off + 2] = (byte) ((val >>> 16) & 0xFF);
            buf[off + 3] = (byte) ((val >>> 24) & 0xFF);
        }
    }

    static byte[] stringToByteArray(String value) {
        return value.getBytes(StandardCharsets.ISO_8859_1);
    }

    static String byteArrayToString(byte[] value) {
        return new String(value, StandardCharsets.ISO_8859_1);
    }

    static byte[] getTlv(byte[] buf, int off) {
        if (off + 4 > buf.length) {
            return null;
        }
        int length = getWord(buf, off + 2);
        if (off + 4 + length > buf.length) {
            return null;
        }
        byte[] value = new byte[length];
        System.arraycopy(buf, off + 4, value, 0, length);
        return value;
    }

    static byte[] decipherPassword(byte[] buf) {
        byte[] key = {
                (byte) 0xF3, 0x26, (byte) 0x81, (byte) 0xC4, 0x39, (byte) 0x86, (byte) 0xDB, (byte) 0x92,
                0x71, (byte) 0xA3, (byte) 0xB9, (byte) 0xE6, 0x53, 0x7A, (byte) 0x95, 0x7C
        };
        byte[] out = new byte[buf.length];
        for (int i = 0; i < buf.length; i++) {
            out[i] = (byte) (buf[i] ^ key[i % key.length]);
        }
        return out;
    }
}
