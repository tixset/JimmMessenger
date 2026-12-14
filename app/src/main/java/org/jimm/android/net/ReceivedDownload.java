package org.jimm.android.net;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.DocumentsContract;

import org.jimm.android.FilePreferences;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

final class ReceivedDownload implements AutoCloseable {
    private static final String DIRECTORY = Environment.DIRECTORY_DOWNLOADS + "/Jimm/";
    private final Context context;
    private final Uri uri;
    private final File file;
    final String name;
    private boolean published;
    private boolean document;
    private String location = "Downloads/Jimm/";

    private ReceivedDownload(Context context, Uri uri, File file, String name) {
        this.context = context;
        this.uri = uri;
        this.file = file;
        this.name = name;
    }

    static synchronized ReceivedDownload create(Context context, String name) throws IOException {
        Uri tree = FilePreferences.folder(context);
        if (tree != null) return createDocument(context, tree, name);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = context.getContentResolver();
            Uri downloads = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            Set<String> names = new HashSet<>();
            try (Cursor rows = resolver.query(downloads, new String[]{MediaStore.MediaColumns.DISPLAY_NAME},
                    MediaStore.MediaColumns.RELATIVE_PATH + "=?", new String[]{DIRECTORY}, null)) {
                if (rows != null) {
                    while (rows.moveToNext()) names.add(rows.getString(0));
                }
            }
            String candidate = name;
            for (int i = 1; names.contains(candidate); i++) candidate = numbered(name, i);
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, candidate);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType(name));
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, DIRECTORY);
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = resolver.insert(downloads, values);
            if (uri == null) throw new IOException("Unable to create download");
            try (Cursor row = resolver.query(uri, new String[]{MediaStore.MediaColumns.DISPLAY_NAME},
                    null, null, null)) {
                if (row != null && row.moveToFirst()) candidate = row.getString(0);
            } catch (RuntimeException error) {
                resolver.delete(uri, null, null);
                throw error;
            }
            return new ReceivedDownload(context, uri, null, candidate);
        }

        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Jimm");
        if (!dir.mkdirs() && !dir.isDirectory()) throw new IOException("Unable to create Downloads/Jimm");
        File file = new File(dir, name);
        for (int i = 1; !file.createNewFile(); i++) file = new File(dir, numbered(name, i));
        return new ReceivedDownload(context, null, file, file.getName());
    }

    private static ReceivedDownload createDocument(Context context, Uri tree, String name) throws IOException {
        var resolver = context.getContentResolver();
        try {
            String id = DocumentsContract.getTreeDocumentId(tree);
            Uri directory = DocumentsContract.buildDocumentUriUsingTree(tree, id);
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id);
            var names = new HashSet<String>();
            String column = DocumentsContract.Document.COLUMN_DISPLAY_NAME;
            try (Cursor cursor = resolver.query(children, new String[]{column}, null, null, null)) {
                if (cursor == null) throw new IOException("Unable to open download folder");
                while (cursor.moveToNext()) names.add(cursor.getString(0));
            }
            String candidate = name;
            for (int i = 1; names.contains(candidate); i++) candidate = numbered(name, i);
            Uri uri = DocumentsContract.createDocument(resolver, directory, mimeType(candidate), candidate);
            if (uri == null) throw new IOException("Unable to create download");
            var result = new ReceivedDownload(context, uri, null, candidate);
            result.document = true;
            result.location = "";
            return result;
        } catch (IllegalArgumentException | SecurityException ex) {
            throw new IOException("Unable to open download folder", ex);
        }
    }

    String path() { return location + name; }

    Uri reference() { return uri == null ? Uri.fromFile(file) : uri; }

    static Uri openableUri(Context context, Uri reference) {
        if (!ContentResolver.SCHEME_FILE.equals(reference.getScheme())) return reference;
        File saved = new File(reference.getPath());
        if (!saved.isFile()) return null;
        return androidx.core.content.FileProvider.getUriForFile(context, context.getPackageName() + ".downloads", saved);
    }

    static Uri findExisting(Context context, String result) {
        String prefix = result.startsWith("Saved to ") ? "Saved to " : "Received: ";
        if (!result.startsWith(prefix)) return null;
        String expected = result.substring(prefix.length());
        if (!expected.startsWith(DIRECTORY)) return null;
        String name = expected.substring(DIRECTORY.length());
        if (!name.equals(sanitize(name))) return null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Uri downloads = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            try (Cursor rows = context.getContentResolver().query(downloads, new String[]{MediaStore.Downloads._ID},
                    MediaStore.MediaColumns.RELATIVE_PATH + "=? AND " + MediaStore.MediaColumns.DISPLAY_NAME + "=?",
                    new String[]{DIRECTORY, name}, null)) {
                if (rows != null && rows.moveToFirst()) {
                    return android.content.ContentUris.withAppendedId(downloads, rows.getLong(0));
                }
            }
            return null;
        }
        File directory = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        return openableUri(context, Uri.fromFile(new File(new File(directory, "Jimm"), name)));
    }

    OutputStream open() throws IOException {
        OutputStream out = uri != null ? context.getContentResolver().openOutputStream(uri) : new FileOutputStream(file);
        if (out == null) throw new IOException("Unable to open download");
        return out;
    }

    void publish() throws IOException {
        if (document) {
            published = true;
            return;
        }
        if (uri != null) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (context.getContentResolver().update(uri, values, null, null) != 1) {
                throw new IOException("Unable to publish download");
            }
        } else {
            MediaScannerConnection.scanFile(context, new String[]{file.getPath()}, null, null);
        }
        published = true;
    }

    @Override public void close() throws IOException {
        if (published) return;
        if (document) {
            if (!DocumentsContract.deleteDocument(context.getContentResolver(), uri)) {
                throw new IOException("Unable to remove incomplete download");
            }
        } else if (uri != null) {
            context.getContentResolver().delete(uri, null, null);
        } else if (file.exists() && !file.delete()) {
            throw new IOException("Unable to remove incomplete download");
        }
    }

    static String sanitize(String name) {
        String safe = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (safe.isEmpty() || safe.equals(".") || safe.equals("..")) return "received.bin";
        while (safe.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 230) {
            safe = safe.substring(0, safe.offsetByCodePoints(safe.length(), -1));
        }
        return safe;
    }

    private static String numbered(String name, int number) {
        int dot = name.lastIndexOf('.');
        if (dot <= 0) dot = name.length();
        return name.substring(0, dot) + " (" + number + ")" + name.substring(dot);
    }

    private static String mimeType(String name) {
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        return type == null ? "application/octet-stream" : type;
    }
}
