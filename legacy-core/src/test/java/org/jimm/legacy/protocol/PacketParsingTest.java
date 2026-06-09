package org.jimm.legacy.protocol;

import org.junit.Assert;
import org.junit.Test;

public class PacketParsingTest {
    @Test
    public void parseConnectCookiePacket() throws Exception {
        byte[] cookie = new byte[] {0x01, 0x02, 0x03};
        ConnectPacket packet = new ConnectPacket(0x1001, cookie);

        Packet parsed = Packet.parse(packet.toByteArray());
        Assert.assertTrue(parsed instanceof ConnectPacket);
        Assert.assertEquals(0x1001, parsed.getSequence());
    }

    @Test
    public void snacRoundTripWithoutExtData() throws Exception {
        SnacPacket packet = new SnacPacket(0x2002, 0x0001, 0x0002, 0, 0x01020304L, new byte[0], new byte[] {0x11, 0x22});
        Packet parsed = Packet.parse(packet.toByteArray());

        Assert.assertTrue(parsed instanceof SnacPacket);
        SnacPacket snac = (SnacPacket) parsed;
        Assert.assertEquals(0x0001, snac.getFamily());
        Assert.assertEquals(0x0002, snac.getCommand());
        Assert.assertEquals(2, snac.getData().length);
    }

    @Test
    public void parseDisconnectGoodbye() throws Exception {
        byte[] raw = new byte[] {
                0x2A, 0x04, 0x00, 0x10, 0x00, 0x10,
                0x00, 0x08, 0x00, 0x02, 0x00, 0x01,
                0x00, 0x04, 0x00, 0x06, 'b', 'y', 'e', 'b', 'y', 'e'
        };

        Packet parsed = Packet.parse(raw);
        Assert.assertTrue(parsed instanceof DisconnectPacket);
        DisconnectPacket dp = (DisconnectPacket) parsed;
        Assert.assertEquals(1, dp.getError());
        Assert.assertEquals("byebye", dp.getDescription());
    }
}
