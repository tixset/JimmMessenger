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

    private static byte[] record(int presence) {
        return new byte[] {1, 0, 0, 0, 2, 0, 'q', 0, 0, 0, 0, 0, 0, 0, 1, (byte) presence, 0};
    }
}
