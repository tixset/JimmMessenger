package org.jimm.legacy.protocol;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

public final class LegacyText {
    private static final Charset WINDOWS_1251 = Charset.forName("windows-1251");

    private LegacyText() {}

    public static String decodeTerminated(byte[] data, int offset, int length) {
        while (length > 0 && data[offset + length - 1] == 0) length--;
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data, offset, length)).toString();
        } catch (CharacterCodingException ex) {
            return new String(data, offset, length, WINDOWS_1251);
        }
    }
}
