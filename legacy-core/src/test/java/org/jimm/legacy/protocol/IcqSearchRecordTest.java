package org.jimm.legacy.protocol;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class IcqSearchRecordTest {
    @Test
    public void interpretsDirectoryPresenceSeparatelyFromBuddyStatus() {
        assertEquals(IcqSearchRecord.Presence.OFFLINE, IcqSearchRecord.decode(record(0), 0).presence());
        assertEquals(IcqSearchRecord.Presence.ONLINE, IcqSearchRecord.decode(record(1), 0).presence());
        assertEquals(IcqSearchRecord.Presence.UNKNOWN, IcqSearchRecord.decode(record(2), 0).presence());
    }

    @Test
    public void rejectsTruncatedFields() {
        assertNull(IcqSearchRecord.decode(new byte[] {1, 0, 0, 0, 8, 0, 'a'}, 0));
    }

    @Test
    public void decodesCyrillicNamesInLegacyAndUtf8SearchResults() {
        for (var charset : new java.nio.charset.Charset[]{java.nio.charset.Charset.forName("windows-1251"),
                java.nio.charset.StandardCharsets.UTF_8}) {
            byte[] nick = "Ёжик".getBytes(charset);
            var result = java.nio.ByteBuffer.allocate(16 + nick.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            result.putInt(123).putShort((short) (nick.length + 1)).put(nick).put((byte) 0);
            result.putShort((short) 0).putShort((short) 0).putShort((short) 0);
            result.put((byte) 1).putShort((short) 2);
            var decoded = IcqSearchRecord.decode(result.array(), 0);
            assertEquals("Ёжик", decoded.nick());
            assertEquals(IcqSearchRecord.Presence.UNKNOWN, decoded.presence());
            assertEquals("Ёжик", LegacyText.decodeTerminated(result.array(), 6, nick.length + 1));
        }
    }

    private static byte[] record(int presence) {
        return new byte[] {1, 0, 0, 0, 2, 0, 'q', 0, 0, 0, 0, 0, 0, 0, 1, (byte) presence, 0};
    }
}
