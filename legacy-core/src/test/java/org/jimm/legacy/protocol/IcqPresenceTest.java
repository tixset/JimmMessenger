package org.jimm.legacy.protocol;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class IcqPresenceTest {
    @Test
    public void detectsQipBirthdayGuidInCapabilityList() {
        byte[] capabilities = new byte[32];
        byte[] guid = IcqPresence.qipBirthdayCapability();
        System.arraycopy(guid, 0, capabilities, 16, guid.length);
        org.junit.Assert.assertTrue(IcqPresence.hasQipBirthdayCapability(capabilities));
        capabilities[31] = 0x70;
        org.junit.Assert.assertFalse(IcqPresence.hasQipBirthdayCapability(capabilities));
        org.junit.Assert.assertFalse(IcqPresence.hasQipBirthdayCapability(null));
    }

    @Test
    public void matchesBirthdayByDayAndMonthRegardlessOfBirthYear() {
        java.util.Calendar today = new java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 3);
        org.junit.Assert.assertTrue(IcqPresence.isBirthdayToday("03.12.1990", today));
        org.junit.Assert.assertFalse(IcqPresence.isBirthdayToday("12.03.1990", today));
        org.junit.Assert.assertFalse(IcqPresence.isBirthdayToday("", today));
    }

    @Test
    public void usesServerSignonTimeBeforeElapsedOnlineTime() {
        assertEquals(1_750_000_000_000L, IcqPresence.signonMillis(1_750_000_000, 30, 1_750_000_120_000L));
        assertEquals(1_750_000_090_000L, IcqPresence.signonMillis(0, 30, 1_750_000_120_000L));
        assertEquals(0, IcqPresence.signonMillis(0, -1, 1_750_000_120_000L));
    }

    @Test
    public void framesUnicodeAndExplicitClearingAsBartRecords() {
        assertArrayEquals(new byte[] {0, 2, 4, 6, 0, 2, (byte) 0xD0, (byte) 0x81, 0, 0},
                IcqPresence.statusText("\u0401"));
        assertArrayEquals(new byte[] {0, 2, 4, 4, 0, 0, 0, 0}, IcqPresence.statusText(""));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsTextThatWouldOverflowBartLength() {
        IcqPresence.statusText("\u042f".repeat(126));
    }
}
