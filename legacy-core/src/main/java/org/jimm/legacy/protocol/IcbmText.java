package org.jimm.legacy.protocol;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

public final class IcbmText {
    private static final int UNICODE = 0x0002;

    private IcbmText() {}

    public static byte[] encodeFragments(String text) throws IOException {
        boolean ascii = text.chars().allMatch(character -> character < 0x80);
        byte[] raw = text.getBytes(ascii ? StandardCharsets.US_ASCII : StandardCharsets.UTF_16BE);
        byte[] capabilities = ascii ? new byte[] {1} : new byte[] {1, 6};
        int length = 12 + capabilities.length + raw.length;
        // The entire fragment list must fit inside a FLAP/SNAC frame and its TLVs.
        if (length > 65_200) {
            throw new IOException("Message is too long");
        }
        return ByteBuffer.allocate(length)
                .putShort((short) 0x0501).putShort((short) capabilities.length).put(capabilities)
                .putShort((short) 0x0101).putShort((short) (4 + raw.length))
                .putShort((short) (ascii ? 0 : UNICODE)).putShort((short) 0).put(raw).array();
    }

    public static String decodeTextFragment(byte[] message) {
        if (message == null || message.length < 4) {
            return null;
        }
        int charset = ByteUtil.getWord(message, 0);
        return new String(message, 4, message.length - 4,
                charset == UNICODE ? StandardCharsets.UTF_16BE : StandardCharsets.ISO_8859_1);
    }
}
