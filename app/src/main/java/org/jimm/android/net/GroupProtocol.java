package org.jimm.android.net;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class GroupProtocol {
    static final int CREATE = 0xF101;

    static byte[] create(String owner, int sequence) {
        long value = Long.parseLong(owner);
        if (value < 0 || value > 0xFFFFFFFFL) throw new NumberFormatException("Invalid group owner UIN");
        int uin = (int) value;
        var packet = ByteBuffer.allocate(21);
        packet.putShort((short) 1).putShort((short) 17).order(ByteOrder.LITTLE_ENDIAN);
        return packet.putShort((short) 15).putInt(uin).putShort((short) 0x07D0)
                .putShort((short) sequence).putShort((short) CREATE).putInt(uin).put((byte) 0).array();
    }

    record Created(int status, String uin) {}

    static Created parse(byte[] data) {
        if (data == null || data.length != 7) return null;
        var response = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if ((response.getShort() & 0xFFFF) != CREATE) return null;
        int status = (response.get() & 0xFF);
        String uin = Long.toString(response.getInt() & 0xFFFFFFFFL);
        return new Created(status, uin);
    }
    static boolean announcesMembership(String text, String account) {
        String[] parts = text.split(":", 4);
        return parts.length == 4 && parts[0].equals("SYS")
                && (parts[1].equals("ADD_USER") || parts[1].equals("ACCEPT_AUTH"))
                && GroupChats.validUin(parts[2]) && parts[3].equals(account);
    }

    static java.util.Map<String, GroupChats.Role> readMembers(String text) {
        var roster = new java.util.TreeMap<String, GroupChats.Role>();
        for (String line : text.split("\\r?\\n")) {
            String[] fields = line.split(":", 2);
            if (fields.length != 2 || !GroupChats.validUin(fields[0])) return java.util.Collections.emptyMap();
            try {
                if (roster.putIfAbsent(fields[0], GroupChats.Role.valueOf(fields[1])) != null) {
                    return java.util.Collections.emptyMap();
                }
            } catch (IllegalArgumentException ex) {
                return java.util.Collections.emptyMap();
            }
        }
        return roster.size() <= 100 ? roster : java.util.Collections.emptyMap();
    }

}
