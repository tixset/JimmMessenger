package org.jimm.legacy.protocol;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.Locale;

public final class IcqPresence {
    public static final int BIRTHDAY = 0x00080000;
    // QIP 2005 announces its birthday balloon in its full capabilities as well as in TLV 0x0006.
    private static final byte[] QIP_BIRTHDAY_CAPABILITY = {
            (byte) 0xB7, 0x07, 0x43, 0x78, (byte) 0xF5, 0x0C, 0x77, 0x77,
            (byte) 0x97, 0x77, 0x57, 0x78, 0x50, 0x2D, 0x07, 0x77
    };
    public static final int MAX_STATUS_TEXT_BYTES = 251;

    private IcqPresence() {}

    public static byte[] qipBirthdayCapability() {
        return QIP_BIRTHDAY_CAPABILITY.clone();
    }

    public static boolean hasQipBirthdayCapability(byte[] capabilities) {
        if (capabilities == null) return false;
        int length = QIP_BIRTHDAY_CAPABILITY.length;
        for (int offset = 0; offset + length <= capabilities.length; offset += length) {
            int index = 0;
            while (index < length && capabilities[offset + index] == QIP_BIRTHDAY_CAPABILITY[index]) {
                index++;
            }
            if (index == length) return true;
        }
        return false;
    }

    public static long signonMillis(long signonSeconds, long onlineSeconds, long nowMillis) {
        if (signonSeconds > 0) {
            return signonSeconds * 1000;
        }
        return onlineSeconds >= 0 && onlineSeconds <= nowMillis / 1000
                ? nowMillis - onlineSeconds * 1000 : 0;
    }

    public static boolean isBirthdayToday(String birthday, Calendar today) {
        if (birthday == null || birthday.length() != 10) return false;
        String dayAndMonth = String.format(Locale.ROOT, "%02d.%02d.",
                today.get(Calendar.DAY_OF_MONTH), today.get(Calendar.MONTH) + 1);
        return birthday.startsWith(dayAndMonth);
    }

    public static byte[] statusText(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_STATUS_TEXT_BYTES) {
            throw new IllegalArgumentException("Extended status text is too long");
        }
        // BART status string, followed by an empty list of attached BART IDs.
        return ByteBuffer.allocate(8 + bytes.length).putShort((short) 2).put((byte) 4)
                .put((byte) (4 + bytes.length)).putShort((short) bytes.length).put(bytes)
                .putShort((short) 0).array();
    }
}
