package org.jimm.android;

import android.content.Context;
import androidx.preference.PreferenceManager;

final class GroupDialogPassword {
    private GroupDialogPassword() {}

    private static String key(String profile, String group) {
        return "group_dialog_password." + profile + "." + group;
    }

    static boolean configured(Context context, String profile, String group) {
        return CredentialStore.contains(PreferenceManager.getDefaultSharedPreferences(context), key(profile, group));
    }

    static byte[] read(Context context, String profile, String group) {
        return CredentialStore.read(PreferenceManager.getDefaultSharedPreferences(context), key(profile, group))
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    static void save(Context context, String profile, String group, String value) {
        var edit = PreferenceManager.getDefaultSharedPreferences(context).edit();
        CredentialStore.write(edit, key(profile, group), value);
        if (!edit.commit()) throw new IllegalArgumentException("Could not save group protection password");
    }

    static void clearAccount(Context context, String profile) {
        CredentialStore.clearPrefix(PreferenceManager.getDefaultSharedPreferences(context), key(profile, ""));
    }
}
