package org.jimm.legacy.protocol;

import org.junit.Test;

import java.nio.ByteBuffer;

import static org.junit.Assert.assertEquals;

public class OscarClientTest {
    @Test
    public void identifiesExplicitAndroidAndQipSignatures() {
        byte[] qip = {0x56, 0x3F, (byte) 0xC8, 0x09, 0x0B, 0x6F, 0x41, (byte) 0xBD,
                (byte) 0x9F, 0x79, 0x42, 0x26, 0x09, (byte) 0xDF, (byte) 0xA2, (byte) 0xF3};
        assertEquals(OscarClient.QIP_2005, OscarClient.fromCapabilities(qip));
        assertEquals(OscarClient.JIMM_ANDROID, OscarClient.fromCapabilities(
                ByteBuffer.allocate(32).put(new byte[16]).put(OscarClient.androidCapability()).array()));
        assertEquals(OscarClient.UNKNOWN, OscarClient.fromCapabilities(QipXStatus.ANGRY.capability()));
    }
}
