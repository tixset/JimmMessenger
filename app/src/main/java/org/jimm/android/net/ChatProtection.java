package org.jimm.android.net;

import android.content.Context;
import android.util.Base64;

import androidx.preference.PreferenceManager;

import org.jimm.legacy.protocol.QipProtectedText;

import java.nio.charset.Charset;
public final class ChatProtection {
    private static final String KEY_PREFIX = "chat_dialog_password_";
    private static final Charset TEXT = java.nio.charset.Charset.forName("windows-1251");

    private ChatProtection() {}

    public static boolean isProtected(Context context, String peer) {
        return password(context, peer) != null;
    }

    public static void setPassword(Context context, String peer, String password) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putString(KEY_PREFIX + peer.trim(), password)
                .apply();
    }

    public static void clearPassword(Context context, String peer) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .remove(KEY_PREFIX + peer.trim())
                .apply();
    }

    public static byte[] password(Context context, String peer) {
        String password = PreferenceManager.getDefaultSharedPreferences(context)
                .getString(KEY_PREFIX + peer.trim(), "");
        return password.isEmpty() ? null : password.getBytes(TEXT);
    }

    public static String encrypt(Context context, String peer, String clearText) {
        byte[] password = password(context, peer);
        if (password == null) return null;
        try {
            byte[] cipher = QipProtectedText.transform(clearText.getBytes(TEXT), password, true);
            return Base64.encodeToString(cipher, Base64.NO_WRAP);
        } finally {
            java.util.Arrays.fill(password, (byte) 0);
        }
    }

    public static String decrypt(Context context, String peer, String ciphertext) {
        byte[] password = password(context, peer);
        if (password == null) return null;
        try {
            byte[] cipher = Base64.decode(ciphertext, Base64.NO_WRAP);
            return new String(QipProtectedText.transform(cipher, password, false), TEXT);
        } catch (IllegalArgumentException ex) {
            return null;
        } finally {
            java.util.Arrays.fill(password, (byte) 0);
        }
    }
}
