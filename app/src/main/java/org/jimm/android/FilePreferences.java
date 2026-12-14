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

    static final String WARN_METERED = "files_warn_metered";
    static final String WARN_SIZE = "files_warn_size";
    static final String DEFAULT_WARN_MIB = "10";

    static boolean shouldWarn(Context context, long bytes) {
        var prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!prefs.getBoolean(WARN_METERED, false)) return false;
        int threshold;
        try { threshold = Integer.parseInt(prefs.getString(WARN_SIZE, DEFAULT_WARN_MIB)); }
        catch (NumberFormatException ex) { threshold = 10; }
        var manager = context.getSystemService(android.net.ConnectivityManager.class);
        return (bytes < 0 || bytes >= threshold * 1_048_576L) && manager != null
                && manager.getActiveNetwork() != null && manager.isActiveNetworkMetered();
    }

    static void confirmMetered(androidx.appcompat.app.AppCompatActivity activity, long bytes,
                               Runnable proceed, Runnable cancel) {
        if (!shouldWarn(activity, bytes)) {
            proceed.run();
            return;
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.files_metered_warning)
                .setMessage(R.string.files_metered_confirm)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> proceed.run())
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> cancel.run())
                .setOnCancelListener(dialog -> cancel.run()).show();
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
