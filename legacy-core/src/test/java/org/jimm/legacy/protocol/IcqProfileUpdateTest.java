package org.jimm.legacy.protocol;

import org.jimm.legacy.protocol.IcqProfileFields.Field;
import org.junit.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.EnumMap;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class IcqProfileUpdateTest {
    @Test
    public void encodesChangedFieldsAndRetainsEmailPrivacy() throws IOException {
        var edits = new EnumMap<Field, String>(Field.class);
        edits.put(Field.EMAIL, "a@b");
        edits.put(Field.HOME_ZIP, "4294967295");
        edits.put(Field.TIME_ZONE, "UTC+05:30");
        edits.put(Field.BIRTHDAY, "");
        edits.put(Field.LANGUAGE_1, "12");
        edits.put(Field.LANGUAGE_2, "");
        edits.put(Field.LANGUAGE_3, "38");
        ByteBuffer data = ByteBuffer.wrap(IcqProfileUpdate.encode(edits, false)).order(ByteOrder.LITTLE_ENDIAN);

        assertEquals(0x0C3A, data.getShort());
        assertTlv(data, 0x015E, 4, 0, 'a', '@', 'b', 0, 1);
        assertTlv(data, 0x026C, 255, 255, 255, 255);
        assertTlv(data, 0x0316, 245);
        assertTlv(data, 0x023A, 0, 0, 0, 0, 0, 0);
        assertTlv(data, 0x0186, 12);
        assertTlv(data, 0x0186, 0);
        assertTlv(data, 0x0186, 38);
        assertFalse(data.hasRemaining());
    }

    @Test(expected = IOException.class)
    public void rejectsInvalidBirthday() throws IOException {
        var edits = new EnumMap<Field, String>(Field.class);
        edits.put(Field.BIRTHDAY, "29.02.2025");
        IcqProfileUpdate.encode(edits, false);
    }

    private static void assertTlv(ByteBuffer data, int tag, int... bytes) {
        assertEquals(tag, Short.toUnsignedInt(data.getShort()));
        assertEquals(bytes.length, Short.toUnsignedInt(data.getShort()));
        byte[] expected = new byte[bytes.length];
        byte[] value = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) expected[i] = (byte) bytes[i];
        data.get(value);
        assertArrayEquals(expected, value);
    }
}
