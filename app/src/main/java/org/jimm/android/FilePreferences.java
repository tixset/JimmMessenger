package org.jimm.android;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.preference.PreferenceManager;

public final class FilePreferences {
    static final String RECEIVE = "files_receive";
    private static final String FOLDER = "files_folder";
    private static final int ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;

    private FilePreferences() { }

    public static boolean receivesFiles(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getBoolean(RECEIVE, true);
    }

    public static Uri folder(Context context) {
        String value = PreferenceManager.getDefaultSharedPreferences(context).getString(FOLDER, "");
        return value.isEmpty() ? null : Uri.parse(value);
    }

    static void setFolder(Context context, Uri uri) {
        var prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (uri != null) context.getContentResolver().takePersistableUriPermission(uri, ACCESS);
        if (uri == null) prefs.edit().remove(FOLDER).apply();
        else prefs.edit().putString(FOLDER, uri.toString()).apply();
    }
}
