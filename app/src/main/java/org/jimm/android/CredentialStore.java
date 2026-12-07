package org.jimm.android;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class CredentialStore {
    private static final String ALIAS = "jimm.credentials";
    private static final String PREFIX = "encrypted.";
    private static final String ACTIVE_PASSWORD = "acc_password";

    private CredentialStore() {}

    static synchronized void migrate(SharedPreferences prefs) {
        String active = prefs.getString("acc_uin", "").trim();
        var legacyKeys = new ArrayList<String>();
        for (String key : prefs.getAll().keySet()) {
            if (key.equals(ACTIVE_PASSWORD) || key.equals("acc_proxy_password") || key.equals("net_proxy_password")
                    || key.matches("saved_account\\.[0-9]{1,10}\\.(password|proxy_password)")) legacyKeys.add(key);
        }
        // The active account can contain edits newer than its saved account entry.
        legacyKeys.sort((left, right) -> Boolean.compare(!left.startsWith("saved_account."), !right.startsWith("saved_account.")));
        if (legacyKeys.isEmpty()) return;
        SharedPreferences.Editor edit = prefs.edit();
        for (String key : legacyKeys) {
            String destination = switch (key) {
                case ACTIVE_PASSWORD -> active.isEmpty() ? null : accountKey(active, false);
                case "acc_proxy_password" -> active.isEmpty() ? null : accountKey(active, true);
                default -> key;
            };
            if (destination == null) destination = key;
            write(edit, destination, prefs.getString(key, ""));
            edit.remove(key);
        }
        if (!edit.commit()) throw new IllegalArgumentException("Could not migrate saved credentials");
    }

    static synchronized String password(SharedPreferences prefs) {
        String uin = prefs.getString("acc_uin", "").trim();
        return read(prefs, uin.isEmpty() ? ACTIVE_PASSWORD : accountKey(uin, false));
    }

    static synchronized String proxyPassword(SharedPreferences prefs, String prefix) {
        return read(prefs, proxyKey(prefs, prefix));
    }

    static String passwordForEditing(SharedPreferences prefs, String prefix) {
        try {
            return proxyPassword(prefs, prefix);
        } catch (IllegalArgumentException ex) {
            return "";
        }
    }

    static synchronized void savePassword(SharedPreferences prefs, String password) {
        String uin = prefs.getString("acc_uin", "").trim();
        if (uin.isEmpty()) throw new IllegalArgumentException("Select an account first");
        SharedPreferences.Editor edit = prefs.edit();
        write(edit, accountKey(uin, false), password);
        if (!edit.commit()) throw new IllegalArgumentException("Could not save credentials");
    }

    static synchronized void write(SharedPreferences.Editor edit, String key, String value) {
        if (value.isEmpty()) {
            edit.remove(PREFIX + key);
            return;
        }
        try {
            Cipher cipher = cipher(key, Cipher.ENCRYPT_MODE, null);
            edit.putString(PREFIX + key, Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + "."
                    + Base64.encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP));
        } catch (Exception ex) {
            throw new IllegalArgumentException("Secure credential storage is unavailable", ex);
        }
    }

    static synchronized void copyUnassigned(SharedPreferences prefs, SharedPreferences.Editor edit, String uin) {
        for (boolean proxy : new boolean[]{false, true}) {
            String unassigned = proxy ? "acc_proxy_password" : ACTIVE_PASSWORD;
            String value = read(prefs, unassigned);
            String key = accountKey(uin, proxy);
            if (!value.isEmpty() && !prefs.contains(PREFIX + key)) write(edit, key, value);
            edit.remove(PREFIX + unassigned);
        }
    }

    static String proxyKey(SharedPreferences prefs, String prefix) {
        String uin = prefs.getString("acc_uin", "").trim();
        return prefix.equals("acc_proxy_") && !uin.isEmpty() ? accountKey(uin, true) : prefix + "password";
    }

    static String accountKey(String uin, boolean proxy) {
        return "saved_account." + uin + (proxy ? ".proxy_password" : ".password");
    }

    private static String read(SharedPreferences prefs, String key) {
        migrate(prefs);
        String encoded = prefs.getString(PREFIX + key, "");
        if (encoded.isEmpty()) return "";
        try {
            String[] parts = encoded.split("\\.", 2);
            Cipher cipher = cipher(key, Cipher.DECRYPT_MODE, Base64.decode(parts[0], Base64.NO_WRAP));
            return new String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Saved credentials are unavailable. Enter the password again.", ex);
        }
    }

    private static Cipher cipher(String entry, int mode, byte[] iv) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey key = (SecretKey) store.getKey(ALIAS, null);
        if (key == null && mode == Cipher.ENCRYPT_MODE) {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            key = generator.generateKey();
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        if (iv == null) cipher.init(mode, key);
        else cipher.init(mode, key, new GCMParameterSpec(128, iv));
        cipher.updateAAD(entry.getBytes(StandardCharsets.UTF_8));
        return cipher;
    }
}
