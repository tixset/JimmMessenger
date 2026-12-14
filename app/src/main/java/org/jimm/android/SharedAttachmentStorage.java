package org.jimm.android;

import android.content.Context;
import android.net.Uri;

import java.io.File;

public final class SharedAttachmentStorage {
    private static final long MAX_BYTES = 2L * 1024 * 1024 * 1024;
    private static final long MAX_AGE = java.util.concurrent.TimeUnit.DAYS.toMillis(7);
    private static final java.util.concurrent.locks.ReentrantLock copyLock = new java.util.concurrent.locks.ReentrantLock();
    private static final java.util.Set<File> preparing = new java.util.HashSet<>();

    private SharedAttachmentStorage() {}

    private static File root(Context context) {
        return new File(context.getCacheDir(), "shared-attachments");
    }

    public static Uri stage(Context context, Uri source, String displayName,
                            java.util.function.BooleanSupplier cancelled) throws java.io.IOException {
        String name = displayName.replaceAll("[/\\\\\\p{Cntrl}:*?\"<>|]", "_").trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) name = "attachment";
        while (name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 230) {
            name = name.substring(0, name.offsetByCodePoints(name.length(), -1));
        }
        prune(context, org.jimm.android.net.FileTransfers.activeSharedSources());
        File dir = new File(root(context), java.util.UUID.randomUUID().toString());
        copyLock.lock();
        try {
            long available;
            synchronized (SharedAttachmentStorage.class) {
                available = MAX_BYTES - cachedBytes(context);
                if (available <= 0) throw new java.io.IOException("Attachment cache is full");
                if (!dir.mkdirs()) throw new java.io.IOException("Could not create attachment staging directory");
                preparing.add(dir);
            }
            File file = new File(dir, name);
            try {
                try (var input = context.getContentResolver().openInputStream(source);
                     var output = new java.io.FileOutputStream(file)) {
                    if (input == null) throw new java.io.IOException("Could not read shared attachment");
                    var buffer = new byte[65536];
                    long written = 0;
                    for (int count; (count = input.read(buffer)) != -1; ) {
                        if (cancelled.getAsBoolean()) throw new java.io.IOException("File transfer cancelled");
                        written += count;
                        if (written > Integer.MAX_VALUE || written > available) {
                            throw new java.io.IOException("Attachment cache is full");
                        }
                        output.write(buffer, 0, count);
                    }
                }
                return androidx.core.content.FileProvider.getUriForFile(context, context.getPackageName() + ".downloads", file);
            } catch (java.io.IOException | RuntimeException error) {
                file.delete();
                dir.delete();
                throw error;
            } finally {
                synchronized (SharedAttachmentStorage.class) { preparing.remove(dir); }
            }
        } finally {
            copyLock.unlock();
        }
    }

    private static long cachedBytes(Context context) {
        File[] dirs = root(context).listFiles(File::isDirectory);
        if (dirs == null) return 0;
        long bytes = 0;
        for (File dir : dirs) {
            File[] files = dir.listFiles(File::isFile);
            if (files != null) for (File file : files) bytes += file.length();
        }
        return bytes;
    }

    public static synchronized void prune(Context context, java.util.Set<String> active) {
        long cutoff = System.currentTimeMillis() - MAX_AGE;
        File[] dirs = root(context).listFiles(File::isDirectory);
        if (dirs != null) {
            for (File dir : dirs) {
                if (preparing.contains(dir) || active.contains(dir.getName()) || dir.lastModified() >= cutoff) continue;
                File[] files = dir.listFiles(File::isFile);
                if (files != null) for (File file : files) file.delete();
                dir.delete();
            }
        }
        File[] outgoing = context.getCacheDir().listFiles((dir, name) ->
                name.startsWith("outgoing-") && name.endsWith(".tmp"));
        if (outgoing != null) {
            for (File file : outgoing) if (file.lastModified() < cutoff) file.delete();
        }
    }

    public static boolean owns(Context context, Uri uri) {
        return uri != null && (context.getPackageName() + ".downloads").equals(uri.getAuthority())
                && uri.getPathSegments().size() == 3 && "shared_attachments".equals(uri.getPathSegments().get(0))
                && uri.getPathSegments().get(1).matches("[a-f0-9-]{36}")
                && !uri.getLastPathSegment().matches("\\.{1,2}|.*[/\\\\].*");
    }

    public static void delete(Context context, Uri uri) {
        if (!owns(context, uri)) return;
        File dir = new File(new File(context.getCacheDir(), "shared-attachments"), uri.getPathSegments().get(1));
        new File(dir, uri.getLastPathSegment()).delete();
        dir.delete();
    }
}
