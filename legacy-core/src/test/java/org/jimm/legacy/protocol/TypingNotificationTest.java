package org.jimm.legacy.protocol;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class TypingNotificationTest {
    @Test
    public void usesQipChannelAndState() {
        byte[] typing = {0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 6, '1', '0', '0', '0', '0', '3', 0, 2};
        assertArrayEquals(typing, TypingNotification.encode("100003", TypingNotification.TYPING));
        assertEquals(new TypingNotification.Event("100003", TypingNotification.TYPING), TypingNotification.decode(typing));
        typing[typing.length - 1] = 0;
        assertArrayEquals(typing, TypingNotification.encode("100003", TypingNotification.STOPPED));
        assertEquals(new TypingNotification.Event("100003", TypingNotification.STOPPED), TypingNotification.decode(typing));
    }

    @Test
    public void ignoresTruncatedAndInvalidEvents() {
        byte[] payload = TypingNotification.encode("100003", TypingNotification.TYPING);
        assertNull(TypingNotification.decode(java.util.Arrays.copyOf(payload, payload.length - 1)));
        payload[11] = 'x';
        assertNull(TypingNotification.decode(payload));
    }
}
