package org.jimm.legacy.protocol;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public record IcqSearchRecord(String uin, String nick, String firstName, String lastName,
                              String email, boolean requiresAuthorization, Presence presence) {
    public enum Presence {
        OFFLINE, ONLINE, UNKNOWN
    }

    public static IcqSearchRecord decode(byte[] payload, int offset) {
        if (offset < 0 || offset > payload.length) {
            return null;
        }
        ByteBuffer data = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN);
        data.position(offset);
        try {
            String uin = Long.toString(data.getInt() & 0xFFFFFFFFL);
            String nick = readString(data);
            String firstName = readString(data);
            String lastName = readString(data);
            String email = readString(data);
            boolean requiresAuthorization = data.get() == 0;
            Presence presence = switch ((data.getShort() & 0xFFFF)) {
                case 0 -> Presence.OFFLINE;
                case 1 -> Presence.ONLINE;
                default -> Presence.UNKNOWN;
            };
            return new IcqSearchRecord(uin, nick, firstName, lastName, email, requiresAuthorization, presence);
        } catch (BufferUnderflowException ex) {
            return null;
        }
    }

    private static String readString(ByteBuffer data) {
        int length = (data.getShort() & 0xFFFF);
        if (length > data.remaining()) {
            throw new BufferUnderflowException();
        }
        int start = data.position();
        data.position(start + length);
        return LegacyText.decodeTerminated(data.array(), start, length);
    }
}
