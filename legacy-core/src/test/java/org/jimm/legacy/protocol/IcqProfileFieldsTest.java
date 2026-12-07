package org.jimm.legacy.protocol;

import org.jimm.legacy.protocol.IcqProfileFields.Field;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class IcqProfileFieldsTest {
    @Test
    public void readsWorkCoordinatesAndCompanyFieldsInWireOrder() {
        ByteBuffer data = payload(0x00D2);
        for (String value : new String[] {"Paris", "Île-de-France", "555", "556", "Street", "75000"}) {
            putString(data, value);
        }
        data.putShort((short) 33);
        for (String value : new String[] {"Company", "Engineering", "Developer"}) {
            putString(data, value);
        }
        data.putShort((short) 5);
        putString(data, "https://example.test");
        Map<Field, String> fields = IcqProfileFields.decode(0x00D2, written(data));

        assertEquals("555", fields.get(Field.WORK_PHONE));
        assertEquals("33", fields.get(Field.WORK_COUNTRY));
        assertEquals("Company", fields.get(Field.COMPANY));
        assertEquals("Engineering", fields.get(Field.DEPARTMENT));
        assertEquals("Developer", fields.get(Field.POSITION));
        assertEquals("https://example.test", fields.get(Field.WORK_WEB));
    }

    @Test
    public void readsPersonalFieldsAndInterests() {
        ByteBuffer personal = payload(0x00DC);
        personal.putShort((short) 30).put((byte) 2);
        putString(personal, "https://example.test");
        personal.putShort((short) 1996).put((byte) 12).put((byte) 2);
        personal.put(new byte[] {38, 12, 0});
        Map<Field, String> details = IcqProfileFields.decode(0x00DC, written(personal));
        assertEquals("02.12.1996", details.get(Field.BIRTHDAY));
        assertEquals("Russian, English", details.get(Field.LANGUAGES));

        ByteBuffer interests = payload(0x00F0);
        interests.put((byte) 2).putShort((short) 108);
        putString(interests, "\u041c\u0443\u0437\u044b\u043a\u0430");
        interests.putShort((short) 0);
        putString(interests, "");
        assertEquals("\u041c\u0443\u0437\u044b\u043a\u0430", IcqProfileFields.decode(0x00F0, written(interests)).get(Field.INTERESTS));
    }

    private static ByteBuffer payload(int type) {
        return ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN).putShort((short) type).put((byte) 0x0A);
    }

    private static void putString(ByteBuffer buffer, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        buffer.putShort((short) (bytes.length + 1)).put(bytes).put((byte) 0);
    }

    private static byte[] written(ByteBuffer buffer) {
        return Arrays.copyOf(buffer.array(), buffer.position());
    }
}
