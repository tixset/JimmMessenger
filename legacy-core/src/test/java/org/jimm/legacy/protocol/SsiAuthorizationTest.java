package org.jimm.legacy.protocol;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class SsiAuthorizationTest {
    @Test
    public void requestIncludesReservedWord() throws Exception {
        assertArrayEquals(new byte[] {3, '1', '2', '3', 0, 3, 'a', 's', 'k', 0, 0},
                SsiAuthorization.encode(SsiAuthorization.REQUEST, "123", "ask", false));
    }

    @Test
    public void futureGrantUsesMessageTerminatorAndNoDecisionByte() throws Exception {
        assertArrayEquals(new byte[] {3, '1', '2', '3', 0, 2, 'o', 'k', 0, 0, 0},
                SsiAuthorization.encode(SsiAuthorization.GRANT, "123", "ok", true));
        assertEquals(new SsiAuthorization.Event("123", true, "ok"),
                SsiAuthorization.decode(SsiAuthorization.GRANTED,
                        new byte[] {3, '1', '2', '3', 0, 2, 'o', 'k', 0, 0, 0}));
    }

    @Test
    public void replyIncludesDecisionAndOptionalDeclineReason() throws Exception {
        assertArrayEquals(new byte[] {3, '1', '2', '3', 1, 0, 0},
                SsiAuthorization.encode(SsiAuthorization.REPLY, "123", "", true));
        byte[] decline = {3, '1', '2', '3', 0, 0, 2, 'n', 'o'};
        assertArrayEquals(decline, SsiAuthorization.encode(SsiAuthorization.REPLY, "123", "no", false));
        assertEquals(new SsiAuthorization.Event("123", false, "no"),
                SsiAuthorization.decode(SsiAuthorization.REPLIED, decline));
    }

    @Test
    public void readsWindows1251AndUtf8Reasons() throws Exception {
        byte[] russian = {3, '1', '2', '3', 0, 2, (byte) 0xC4, (byte) 0xE0, 0, 0};
        assertArrayEquals(russian, SsiAuthorization.encode(SsiAuthorization.REQUEST, "123", "\u0414\u0430", false));
        assertEquals(new SsiAuthorization.Event("123", false, "\u0414\u0430"),
                SsiAuthorization.decode(SsiAuthorization.REQUESTED, russian));

        byte[] utf8 = {3, '1', '2', '3', 0, 4, (byte) 0xD0, (byte) 0x94, (byte) 0xD0, (byte) 0xB0};
        assertEquals(new SsiAuthorization.Event("123", false, "\u0414\u0430"),
                SsiAuthorization.decode(SsiAuthorization.REQUESTED, utf8));
    }

    @Test
    public void decodesLegacyAuthorizationRequestAndDecisions() {
        byte separator = (byte) 0xFE;
        byte[] request = {123, 0, 0, 0, 6, 0, 10, 0, 'q', separator, separator,
                separator, separator, '0', separator, 'h', 'i', 0};
        assertEquals(new SsiAuthorization.LegacyEvent(SsiAuthorization.REQUESTED,
                        new SsiAuthorization.Event("123", false, "hi")),
                SsiAuthorization.decodeChannel4("123", request));
        assertNull(SsiAuthorization.decodeChannel4("456", request));
        assertEquals(new SsiAuthorization.LegacyEvent(SsiAuthorization.REPLIED,
                        new SsiAuthorization.Event("123", true, "")),
                SsiAuthorization.decodeChannel4("123", new byte[] {0, 0, 0, 0, 8, 0, 0, 0}));
        assertEquals(new SsiAuthorization.LegacyEvent(SsiAuthorization.REPLIED,
                        new SsiAuthorization.Event("123", false, "no")),
                SsiAuthorization.decodeLegacy("123", 7, new byte[] {2, 0, 'n', 'o'}, 0));
    }

    @Test
    public void acceptsSsiWithExtendedInfoAndAdditionalFlags() throws Exception {
        byte[] body = {3, '1', '2', '3', 0, 1, 'a'};
        byte[] frame = new SnacPacket(1, SsiAuthorization.FAMILY, SsiAuthorization.REQUESTED,
                0, 0, new byte[] {0, 1, 0, 2, 0, 2}, body).toByteArray();
        frame[11] = 1;
        SnacPacket packet = (SnacPacket) Packet.parse(frame);
        assertEquals(new SsiAuthorization.Event("123", false, "a"),
                SsiAuthorization.decode(packet.getCommand(), packet.getData()));
    }

    @Test
    public void rejectsTruncatedReasonsAndInvalidDecisions() {
        assertNull(SsiAuthorization.decode(SsiAuthorization.REQUESTED,
                new byte[] {3, '1', '2', '3', 0, 2, 'a'}));
        assertNull(SsiAuthorization.decode(SsiAuthorization.REPLIED,
                new byte[] {3, '1', '2', '3', 2, 0, 0}));
    }
}
