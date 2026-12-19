package org.jimm.android.net;

import android.util.Base64;

import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class GroupProtectedText {
    private static final int FLAGS = Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP;
    private static final SecureRandom RANDOM = new SecureRandom();

    private GroupProtectedText() {}

    static byte[] envelope(String payload) {
        if (payload.length() < 60 || payload.length() > 2790 || !payload.matches("[A-Za-z0-9_-]+")) return null;
        try {
            byte[] data = Base64.decode(payload, FLAGS);
            return data.length >= 45 && data.length <= 2092 && Base64.encodeToString(data, FLAGS).equals(payload)
                    ? data : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public static String encrypt(String group, String sender, byte[] password, String message)
            throws GeneralSecurityException {
        byte[] clear = message.getBytes(StandardCharsets.UTF_8);
        try {
            if (clear.length < 1 || clear.length > 2048) throw new GeneralSecurityException("Invalid group message length");
            byte[] salt = new byte[16];
            byte[] nonce = new byte[12];
            RANDOM.nextBytes(salt);
            RANDOM.nextBytes(nonce);
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, group, sender, password, salt, nonce).doFinal(clear);
            return Base64.encodeToString(ByteBuffer.allocate(28 + encrypted.length)
                    .put(salt).put(nonce).put(encrypted).array(), FLAGS);
        } finally {
            Arrays.fill(clear, (byte) 0);
        }
    }

    public static String decrypt(String group, String sender, byte[] password, String payload)
            throws GeneralSecurityException, java.nio.charset.CharacterCodingException {
        byte[] data = envelope(payload);
        if (data == null) throw new GeneralSecurityException("Invalid protected group message");
        byte[] clear = cipher(Cipher.DECRYPT_MODE, group, sender, password,
                Arrays.copyOfRange(data, 0, 16), Arrays.copyOfRange(data, 16, 28)).doFinal(data, 28, data.length - 28);
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(clear)).toString();
        } finally {
            Arrays.fill(clear, (byte) 0);
        }
    }

    private static synchronized Cipher cipher(int mode, String group, String sender, byte[] password, byte[] salt, byte[] nonce)
            throws GeneralSecurityException {
        if (!GroupChats.validUin(group) || !GroupChats.validUin(sender) || password.length == 0) {
            throw new GeneralSecurityException("Invalid group password parameters");
        }
        byte[] key = new byte[32];
        var params = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13).withMemoryAsKB(65536)
                .withIterations(3).withParallelism(4).withSalt(salt).build();
        try {
            var generator = new Argon2BytesGenerator();
            generator.init(params);
            generator.generateBytes(password, key);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(("OSCAR-GROUP-PROTECTED:1:" + group + ":" + sender).getBytes(StandardCharsets.US_ASCII));
            return cipher;
        } finally {
            Arrays.fill(key, (byte) 0);
            params.clear();
        }
    }
}
