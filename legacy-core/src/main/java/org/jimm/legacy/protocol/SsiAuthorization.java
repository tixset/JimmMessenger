package org.jimm.legacy.protocol;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

public final class SsiAuthorization {
    public static final int FAMILY = 0x0013;
    public static final int GRANT = 0x0014;
    public static final int GRANTED = 0x0015;
    public static final int REQUEST = 0x0018;
    public static final int REQUESTED = 0x0019;
    public static final int REPLY = 0x001A;
    public static final int REPLIED = 0x001B;

    private static final Charset LEGACY_TEXT = Charset.forName("windows-1251");

    private SsiAuthorization() {}

    public record Event(String uin, boolean accepted, String reason) {}

    public static boolean isEvent(int command) {
        return command == REQUESTED || command == REPLIED || command == GRANTED;
    }

    public static byte[] encode(int command, String uin, String reason, boolean accepted) throws IOException {
        if (command != REQUEST && command != GRANT && command != REPLY) {
            throw new IllegalArgumentException("Invalid outgoing authorization command");
        }
        if (uin == null || !uin.matches("[0-9]{1,255}")) {
            throw new IOException("Invalid ICQ number");
        }
        byte[] name = uin.getBytes(StandardCharsets.US_ASCII);
        String message = reason == null ? "" : reason.replace("\u0000", "");
        byte[] text = message.getBytes(LEGACY_TEXT.newEncoder().canEncode(message)
                ? LEGACY_TEXT : StandardCharsets.UTF_8);
        if (text.length > 200) {
            throw new IOException("Authorization message exceeds 200 bytes");
        }

        boolean reply = command == REPLY;
        int trailer = reply ? 0 : 2;
        if (command == GRANT && text.length > 0) {
            trailer++;
        }
        ByteBuffer data = ByteBuffer.allocate(1 + name.length + (reply ? 1 : 0) + 2 + text.length + trailer);
        data.put((byte) name.length).put(name);
        if (reply) {
            data.put((byte) (accepted ? 1 : 0));
        }
        data.putShort((short) text.length).put(text);
        // The zero-filled tail holds the optional grant terminator and reserved word.
        return data.array();
    }

    public static Event decode(int command, byte[] payload) {
        if (!isEvent(command) || payload == null || payload.length == 0) {
            return null;
        }
        ByteBuffer data = ByteBuffer.wrap(payload);
        int nameLength = Byte.toUnsignedInt(data.get());
        boolean reply = command == REPLIED;
        if (nameLength == 0 || data.remaining() < nameLength + (reply ? 3 : 2)) {
            return null;
        }
        String uin = new String(payload, data.position(), nameLength, StandardCharsets.US_ASCII);
        if (!uin.matches("[0-9]+")) {
            return null;
        }
        data.position(data.position() + nameLength);
        int result = reply ? Byte.toUnsignedInt(data.get()) : command == GRANTED ? 1 : 0;
        int length = Short.toUnsignedInt(data.getShort());
        if (result > 1 || length > data.remaining()) {
            return null;
        }
        return new Event(uin, result == 1, decodeText(payload, data.position(), length));
    }

    public record LegacyEvent(int command, Event event) {}

    public static LegacyEvent decodeChannel4(String sender, byte[] payload) {
        if (payload == null || payload.length < 8) {
            return null;
        }
        String embeddedUin = Long.toString(ByteUtil.getDWordAsLong(payload, 0, false));
        // Some servers synthesize authorization messages with a zero embedded UIN.
        // The server-provided ICBM sender is authoritative.
        if (!embeddedUin.equals("0") && !embeddedUin.equals(sender)) {
            return null;
        }
        return decodeLegacy(sender, ByteUtil.getByte(payload, 4), payload, 6);
    }

    public static LegacyEvent decodeLegacy(String sender, int type, byte[] payload, int lengthOffset) {
        boolean request = type == 0x06;
        if ((!request && type != 0x07 && type != 0x08) || sender == null || !sender.matches("[0-9]+")
                || payload == null || lengthOffset < 0 || lengthOffset > payload.length - 2) {
            return null;
        }
        int length = ByteUtil.getWord(payload, lengthOffset, false);
        int start = lengthOffset + 2;
        if (length > payload.length - start) {
            return null;
        }

        if (request) {
            // Nick, first name, last name, email and auth flag precede the reason.
            int separators = 0;
            for (int i = start; i < start + length; i++) {
                if (payload[i] == (byte) 0xFE && ++separators == 5) {
                    length -= i + 1 - start;
                    start = i + 1;
                    break;
                }
            }
        }
        String reason = decodeText(payload, start, length);
        return new LegacyEvent(request ? REQUESTED : REPLIED, new Event(sender, type == 0x08, reason));
    }

    private static String decodeText(byte[] payload, int start, int length) {
        while (length > 0 && payload[start + length - 1] == 0) {
            length--;
        }
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(payload, start, length)).toString();
        } catch (CharacterCodingException ex) {
            return new String(payload, start, length, LEGACY_TEXT);
        }
    }
}
