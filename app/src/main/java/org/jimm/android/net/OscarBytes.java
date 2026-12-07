package org.jimm.android.net;

import java.io.ByteArrayOutputStream;

final class OscarBytes {
    private OscarBytes() { }

    static String hexWord(int value) {
        return String.format("0x%04X", value & 0xFFFF);
    }

    static String toHex(byte[] data) {
        if (data == null || data.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(String.format("%02X", b & 0xFF));
        }
        return sb.toString();
    }

    static byte[] hex(String csv) {
        String[] parts = csv.split(",");
        byte[] out = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = (byte) Integer.parseInt(parts[i].trim(), 16);
        }
        return out;
    }

    static int getByte(byte[] b, int o) { return b[o] & 0xFF; }

    static byte[] copyBytes(byte[] src, int offset, int len) {
        if (src == null || len <= 0 || offset < 0 || offset + len > src.length) {
            return new byte[0];
        }
        byte[] out = new byte[len];
        System.arraycopy(src, offset, out, 0, len);
        return out;
    }

    static int getWord(byte[] b, int o) { return ((b[o] & 0xFF) << 8) | (b[o + 1] & 0xFF); }

    static int getWordLE(byte[] b, int o) { return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8); }

    static int getDword(byte[] b, int o) { return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF); }

    static int getDwordLE(byte[] b, int o) { return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24); }

    static void writeWord(ByteArrayOutputStream out, int val, boolean bigEndian) {
        if (bigEndian) {
            out.write((val >>> 8) & 0xFF);
            out.write(val & 0xFF);
        } else {
            out.write(val & 0xFF);
            out.write((val >>> 8) & 0xFF);
        }
    }

    static void writeDword(ByteArrayOutputStream out, int val, boolean bigEndian) {
        if (bigEndian) {
            out.write((val >>> 24) & 0xFF);
            out.write((val >>> 16) & 0xFF);
            out.write((val >>> 8) & 0xFF);
            out.write(val & 0xFF);
        } else {
            out.write(val & 0xFF);
            out.write((val >>> 8) & 0xFF);
            out.write((val >>> 16) & 0xFF);
            out.write((val >>> 24) & 0xFF);
        }
    }

    static void writeTlv(ByteArrayOutputStream out, int type, byte[] value) {
        writeWord(out, type, true);
        writeWord(out, value == null ? 0 : value.length, true);
        if (value != null && value.length > 0) {
            out.write(value, 0, value.length);
        }
    }
}
