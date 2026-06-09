package org.jimm.legacy.protocol;

import org.junit.Assert;
import org.junit.Test;

public class ConnectPacketTest {
    @Test
    public void serializeCookiePacket() {
        byte[] cookie = new byte[] {0x01, 0x02, 0x03, 0x04};
        ConnectPacket packet = new ConnectPacket(0x1234, cookie);

        byte[] raw = packet.toByteArray();

        Assert.assertEquals(0x2A, raw[0] & 0xFF);
        Assert.assertEquals(0x01, raw[1] & 0xFF);
        Assert.assertEquals(0x12, raw[2] & 0xFF);
        Assert.assertEquals(0x34, raw[3] & 0xFF);
        Assert.assertEquals(4 + 4 + 4, ((raw[4] & 0xFF) << 8) | (raw[5] & 0xFF));
    }
}
