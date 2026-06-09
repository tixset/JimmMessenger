package org.jimm.legacy.protocol;

import org.junit.Assert;
import org.junit.Test;

public class OldIcqSnacPacketTest {
    @Test
    public void parseToIcqSrvPacket() throws Exception {
        ToIcqSrvPacket packet = new ToIcqSrvPacket(0x11223344L, 7, "123456", ToIcqSrvPacket.CLI_REQOFFLINEMSGS_SUBCMD, new byte[0], new byte[] {0x01, 0x02});
        packet.setSequence(0x2001);

        Packet parsed = Packet.parse(packet.toByteArray());

        Assert.assertTrue(parsed instanceof ToIcqSrvPacket);
        ToIcqSrvPacket p = (ToIcqSrvPacket) parsed;
        Assert.assertEquals(7, p.getIcqSequence());
        Assert.assertEquals("123456", p.getUin());
        Assert.assertEquals(ToIcqSrvPacket.CLI_REQOFFLINEMSGS_SUBCMD, p.getSubcommand());
    }

    @Test
    public void parseFromIcqSrvPacket() throws Exception {
        FromIcqSrvPacket packet = new FromIcqSrvPacket(0x2002, 0x01020304L, 0, 9, "123456", FromIcqSrvPacket.SRV_DONEOFFLINEMSGS_SUBCMD, new byte[0], new byte[] {0x10});

        Packet parsed = Packet.parse(packet.toByteArray());

        Assert.assertTrue(parsed instanceof FromIcqSrvPacket);
        FromIcqSrvPacket p = (FromIcqSrvPacket) parsed;
        Assert.assertEquals(9, p.getIcqSequence());
        Assert.assertEquals("123456", p.getUin());
        Assert.assertEquals(FromIcqSrvPacket.SRV_DONEOFFLINEMSGS_SUBCMD, p.getSubcommand());
    }
}
