package org.jimm.android.logging;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.preference.PreferenceManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class AppLogger {
    private static final String TAG = "Jimm";
    private static final int MAX_IN_MEMORY = 40000;
    private static final Object LOCK = new Object();
    private static final StringBuilder MEMORY = new StringBuilder(MAX_IN_MEMORY);
    private static Context appContext;
    private static volatile boolean enabled = true;
    private static volatile Level minLevel = Level.DEBUG;
    private static volatile boolean duplicateToPublicFile = true;
    private static final long ROTATE_MAX_BYTES = 1024L * 1024L;
    private static final int ROTATE_FILE_COUNT = 4;

    public enum Level {
        DEBUG(10, 0xFF888888),
        INFO(20, 0xFF2196F3),
        WARN(30, 0xFFFF9800),
        ERROR(40, 0xFFF44336);

        public final int priority;
        public final int color;
        Level(int priority, int color) {
            this.priority = priority;
            this.color = color;
        }
    }

    public static final class Entry {
        public final String line;
        public final String tag;
        public final Level level;
        public final long timestamp;

        Entry(String line, String tag, Level level) {
            this.line = line;
            this.tag = tag;
            this.level = level;
            this.timestamp = System.currentTimeMillis();
        }
    }

    public interface Listener {
        void onLogAppended(Entry entry);
    }

    // Keep a small ring buffer of structured entries for the log viewer
    private static final int MAX_ENTRIES = 2000;
    private static final java.util.ArrayDeque<Entry> ENTRIES = new java.util.ArrayDeque<>(MAX_ENTRIES);
    private static final java.util.concurrent.CopyOnWriteArrayList<Listener> LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    private AppLogger() {
    }

    public static void init(Context context) {
        appContext = context.getApplicationContext();
        reloadConfig(appContext);
        log("APP", "Logger initialized");
    }

    public static void reloadConfig(Context context) {
        Context c = context == null ? appContext : context.getApplicationContext();
        if (c == null) {
            return;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(c);
        enabled = prefs.getBoolean("debug_enabled", true);
        minLevel = parseLevel(prefs.getString("debug_log_level", "debug"));
        duplicateToPublicFile = prefs.getBoolean("debug_public_log_duplication", false);
    }

    public static boolean isDebugEnabled(Context context) {
        reloadConfig(context);
        return enabled;
    }

    public static void log(String tag, String message) {
        Level level = inferLevel(tag, message);
        String ts = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        String line = ts + " [" + tag + "] " + message;
        writeLine(tag, line, level, false, null);
    }

    public static void logWarn(String tag, String message, Throwable error) {
        String suffix = error == null ? "" : (" | " + error.getClass().getSimpleName() + ": " + error.getMessage());
        String ts = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        String line = ts + " [" + tag + "/WARN] " + message + suffix;
        writeLine(tag, line, Level.WARN, true, error);
    }

    public static void logWarn(String tag, String message) {
        String ts = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        String line = ts + " [" + tag + "/WARN] " + message;
        writeLine(tag, line, Level.WARN, false, null);
    }

    public static void logError(String tag, String message, Throwable error) {
        String err = error == null ? "" : (" | " + error.getClass().getSimpleName() + ": " + error.getMessage());
        String ts = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        String line = ts + " [" + tag + "/ERR] " + message + err;
        writeLine(tag, line, Level.ERROR, true, error);
    }

    private static void writeLine(String tag, String line, Level level, boolean asError, Throwable error) {
        reloadConfig(appContext);
        if (!enabled || level.priority < minLevel.priority) {
            return;
        }
        Entry entry = new Entry(line, tag, level);
        if (asError) {
            Log.e(TAG, line, error);
        } else {
            Log.d(TAG, line);
        }
        synchronized (LOCK) {
            MEMORY.append(line).append('\n');
            if (MEMORY.length() > MAX_IN_MEMORY) {
                MEMORY.delete(0, MEMORY.length() - MAX_IN_MEMORY);
            }
            if (ENTRIES.size() >= MAX_ENTRIES) {
                ENTRIES.pollFirst();
            }
            ENTRIES.addLast(entry);
            if (error != null) {
                String trace = stackTraceToString(error);
                MEMORY.append(trace);
                if (MEMORY.length() > MAX_IN_MEMORY) {
                    MEMORY.delete(0, MEMORY.length() - MAX_IN_MEMORY);
                }
            }
        }
        appendToDisk(line + "\n");
        if (error != null) {
            appendToDisk(stackTraceToString(error));
        }
        for (Listener listener : LISTENERS) {
            listener.onLogAppended(entry);
        }
    }

    public static void addListener(Listener listener) {
        if (listener != null) {
            LISTENERS.addIfAbsent(listener);
        }
    }

    public static void removeListener(Listener listener) {
        if (listener != null) {
            LISTENERS.remove(listener);
        }
    }

    public static java.util.List<Entry> getEntries() {
        synchronized (LOCK) {
            return new java.util.ArrayList<>(ENTRIES);
        }
    }

    public static String getAllLogs(Context context) {
        String fileContent = readDisk(context.getApplicationContext());
        String memory;
        synchronized (LOCK) {
            memory = MEMORY.toString();
        }
        return fileContent.isEmpty() ? memory : fileContent;
    }

    public static File saveSnapshot(Context context) throws IOException {
        String fileName = "jimm-log-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
        return saveSnapshot(context, fileName);
    }

    public static File saveSnapshot(Context context, String fileName) throws IOException {
        Context c = context.getApplicationContext();
        File dir = new File(c.getExternalFilesDir(null), "logs");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Cannot create logs directory");
        }
        File out = new File(dir, sanitizeSnapshotName(fileName));
        String all = getAllLogs(c);
        try (FileOutputStream fos = new FileOutputStream(out, false)) {
            fos.write(all.getBytes(StandardCharsets.UTF_8));
        }
        return out;
    }

    public static void clear(Context context) {
        Context c = context.getApplicationContext();
        synchronized (LOCK) {
            MEMORY.setLength(0);
            ENTRIES.clear();
        }
        File file = new File(new File(c.getFilesDir(), "logs"), "runtime.log");
        if (file.exists() && !file.delete()) {
            // Best effort cleanup: ignore if OS denies delete.
        }
        File publicFile = resolvePublicRuntimeFile(c);
        if (publicFile != null && publicFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            publicFile.delete();
        }
    }

    private static Level inferLevel(String tag, String message) {
        if (tag == null) return Level.DEBUG;
        String t = tag.toUpperCase(Locale.US);
        String m = message == null ? "" : message.toUpperCase(Locale.US);
        if (t.contains("ERR") || m.contains("FAILED") || m.contains("EXCEPTION")) return Level.ERROR;
        if (t.equals("SNAC") || t.equals("ICQSRV") || t.equals("STARTUP") || t.equals("PROBE")
                || t.startsWith("LEGACY-") || t.equals("LIFECYCLE") || t.endsWith("-PROGRESS")
                || m.contains("TRACE ")) return Level.DEBUG;
        if (t.contains("WARN")) return Level.WARN;
        if (t.equals("APP") || t.equals("INFO") || t.equals("LOAD") || t.equals("MENU")
                || t.equals("AUTH") || t.equals("STATE") || t.equals("SVC") || t.equals("DEBUG")
                || t.equals("AUTO") || t.equals("LOG") || t.equals("FILE") || t.equals("SEARCH")
                || t.equals("STATUS") || t.equals("NET") || t.equals("MSG") || t.equals("ROSTER")
                || t.equals("PRIV") || t.equals("HISTORY") || t.equals("TYPING") || t.equals("NOTIFY")) {
            return Level.INFO;
        }
        return Level.DEBUG;
    }

    private static Level parseLevel(String raw) {
        if (raw == null) {
            return Level.DEBUG;
        }
        switch (raw.toLowerCase(Locale.US)) {
            case "error":
                return Level.ERROR;
            case "warn":
                return Level.WARN;
            case "info":
                return Level.INFO;
            default:
                return Level.DEBUG;
        }
    }

    private static void appendToDisk(String text) {
        Context c = appContext;
        if (c == null) {
            return;
        }
        File dir = new File(c.getFilesDir(), "logs");
        if (!dir.exists() && !dir.mkdirs()) {
            return;
        }
        File file = new File(dir, "runtime.log");
        rotateIfNeeded(file);
        try (FileOutputStream fos = new FileOutputStream(file, true)) {
            fos.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            Log.e(TAG, "Failed to append to runtime log", ignored);
        }

        if (duplicateToPublicFile) {
            File publicFile = resolvePublicRuntimeFile(c);
            if (publicFile != null) {
                rotateIfNeeded(publicFile);
                try (FileOutputStream fos = new FileOutputStream(publicFile, true)) {
                    fos.write(text.getBytes(StandardCharsets.UTF_8));
                } catch (IOException ignored) {
                    Log.e(TAG, "Failed to append to public runtime log", ignored);
                }
            }
        }
    }

    private static File resolvePublicRuntimeFile(Context context) {
        File root = context.getExternalFilesDir(null);
        if (root == null) {
            return null;
        }
        File dir = new File(root, "logs");
        if (!dir.exists() && !dir.mkdirs()) {
            return null;
        }
        return new File(dir, "runtime-public.log");
    }

    private static void rotateIfNeeded(File activeFile) {
        if (activeFile == null || !activeFile.exists() || activeFile.length() < ROTATE_MAX_BYTES) {
            return;
        }
        File dir = activeFile.getParentFile();
        String baseName = activeFile.getName();
        if (dir == null) {
            return;
        }
        for (int i = ROTATE_FILE_COUNT; i >= 1; i--) {
            File from = (i == 1) ? activeFile : new File(dir, baseName + "." + (i - 1));
            File to = new File(dir, baseName + "." + i);
            if (to.exists() && !to.delete()) {
                continue;
            }
            if (from.exists()) {
                //noinspection ResultOfMethodCallIgnored
                from.renameTo(to);
            }
        }
    }

    private static String readDisk(Context c) {
        File file = new File(new File(c.getFilesDir(), "logs"), "runtime.log");
        if (!file.exists()) {
            return "";
        }
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = fis.read(buffer)) != -1) {
                bos.write(buffer, 0, read);
            }
            return bos.toString(StandardCharsets.UTF_8.name());
        } catch (IOException ignored) {
            Log.e(TAG, "Failed to read runtime log", ignored);
            return "";
        }
    }

    private static String stackTraceToString(Throwable error) {
        if (error == null) {
            return "";
        }
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        error.printStackTrace(pw);
        pw.flush();
        return sw.toString();
    }

    private static String sanitizeSnapshotName(String fileName) {
        String raw = fileName == null ? "" : fileName.trim();
        if (raw.isEmpty()) {
            raw = "jimm-log.txt";
        }
        raw = raw.replaceAll("[^0-9A-Za-z._-]", "_");
        if (!raw.endsWith(".txt")) {
            raw = raw + ".txt";
        }
        return raw;
    }
}

