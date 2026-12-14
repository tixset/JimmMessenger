package org.jimm.legacy.protocol;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class IcbmTextTest {
    @Test
    public void preservesCyrillicInUnicodeTextFragment() throws Exception {
        String text = "\u041f\u0440\u0438\u0432\u0435\u0442, \u0401\u0436!";
        ByteBuffer data = ByteBuffer.wrap(IcbmText.encodeFragments(text));
        assertEquals(0x0501, data.getShort());
        assertEquals(2, data.getShort());
        assertEquals(1, data.get());
        assertEquals(6, data.get());
        assertEquals(0x0101, data.getShort());
        byte[] fragment = new byte[data.getShort()];
        data.get(fragment);
        ByteBuffer message = ByteBuffer.wrap(fragment);
        assertEquals(2, message.getShort());
        assertEquals(0, message.getShort());
        byte[] content = new byte[message.remaining()];
        message.get(content);
        assertArrayEquals(text.getBytes(StandardCharsets.UTF_16BE), content);
        assertEquals(text, IcbmText.decodeTextFragment(fragment));
    }

    @Test
    public void keepsAsciiWireFormatForAsciiMessages() throws Exception {
        assertArrayEquals(new byte[] {5, 1, 0, 1, 1, 1, 1, 0, 6, 0, 0, 0, 0, 'O', 'K'},
                IcbmText.encodeFragments("OK"));
    }
    @Test
    public void enforcesPacketLimitForAsciiAndUnicode() throws Exception {
        String ascii = "A".repeat(65_187);
        String cyrillic = "Я".repeat(32_593);
        assertEquals(65_200, IcbmText.encodeFragments(ascii).length);
        assertEquals(65_200, IcbmText.encodeFragments(cyrillic).length);
        org.junit.Assert.assertThrows(java.io.IOException.class, () -> IcbmText.encodeFragments(ascii + "A"));
        org.junit.Assert.assertThrows(java.io.IOException.class, () -> IcbmText.encodeFragments(cyrillic + "Я"));
    }
}
