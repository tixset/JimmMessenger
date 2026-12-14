package org.jimm.android.logging;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.preference.PreferenceManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class AppLogger {
    private static final String TAG = "Jimm";
    private static final int MAX_IN_MEMORY = 40000;
    private static final Object LOCK = new Object();
    private static final Object DISK_LOCK = new Object();
    private static final int MAX_PENDING_CHARS = 256 * 1024;
    private static final int MAX_ENTRY_CHARS = 32 * 1024;
    private static final int MAX_STRUCTURED_CHARS = 160 * 1024;
    private static final java.util.ArrayDeque<String> PENDING = new java.util.ArrayDeque<>();
    private static int pendingChars;
    private static final java.util.concurrent.ScheduledExecutorService WRITER =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread thread = new Thread(r, "log-writer");
                thread.setDaemon(true);
                return thread;
            });
    private static boolean flushScheduled;
    private static int skippedEntries;
    private static int entryChars;
    private static final StringBuilder MEMORY = new StringBuilder(MAX_IN_MEMORY);
    private static Context appContext;
    private static volatile boolean releaseLog;
    private static volatile boolean enabled = true;
    private static volatile Level minLevel = Level.DEBUG;
    private static volatile boolean duplicateToPublicFile = true;
    private static final long ROTATE_MAX_BYTES = 1024L * 1024L;
    private static final int ROTATE_FILE_COUNT = 4;
    private static final int PAGE_BYTES = 24 * 1024;
    private static long activeFileStart;
    private static long logGeneration;

    public enum PageDirection { LATEST, OLDER, NEWER }

    public record LogPage(String text, long generation, long start, long end, boolean hasOlder, boolean hasNewer, boolean replace) {}

    private record LogFile(File file, long start, long end) {}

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
        releaseLog = (appContext.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0;
        reloadConfig(appContext);
        log("APP", "Logger initialized");
    }

    static boolean isReleaseLog() { return releaseLog; }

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
        if (releaseLog) {
            String metadata = DiagnosticReport.releaseMessage(tag, line, level, error);
            if (metadata == null) return;
            String levelSuffix = level == Level.ERROR ? "/ERR" : level == Level.WARN ? "/WARN" : "";
            line = line.substring(0, 13) + "[" + tag + levelSuffix + "] " + metadata;
            error = null;
        }
        if (line.length() > MAX_ENTRY_CHARS / 2) {
            line = line.substring(0, MAX_ENTRY_CHARS / 2) + " [truncated]";
        }
        Entry entry = new Entry(line, tag, level);
        if (asError) {
            Log.e(TAG, line, error);
        } else {
            Log.d(TAG, line);
        }
        String text = line + "\n" + stackTraceToString(error);
        if (text.length() > MAX_ENTRY_CHARS) text = text.substring(0, MAX_ENTRY_CHARS) + "\n[truncated]\n";
        boolean crash = "CRASH".equals(tag);
        synchronized (LOCK) {
            MEMORY.append(text);
            if (MEMORY.length() > MAX_IN_MEMORY) {
                MEMORY.delete(0, MEMORY.length() - MAX_IN_MEMORY);
            }
            while (ENTRIES.size() >= MAX_ENTRIES || entryChars + line.length() > MAX_STRUCTURED_CHARS) {
                entryChars -= ENTRIES.removeFirst().line.length();
            }
            ENTRIES.addLast(entry);
            entryChars += line.length();
            if (level.priority >= Level.WARN.priority) {
                while (pendingChars + text.length() > MAX_PENDING_CHARS) {
                    pendingChars -= PENDING.removeFirst().length();
                    skippedEntries++;
                }
            }
            if (pendingChars + text.length() <= MAX_PENDING_CHARS) {
                PENDING.addLast(text);
                pendingChars += text.length();
            } else {
                skippedEntries++;
            }
            if (!crash && !flushScheduled) {
                flushScheduled = true;
                WRITER.schedule(AppLogger::flushScheduled, 250, java.util.concurrent.TimeUnit.MILLISECONDS);
            }
        }
        if (crash) flush();
        for (Listener listener : LISTENERS) {
            listener.onLogAppended(entry);
        }
    }

    private static void flushScheduled() {
        synchronized (DISK_LOCK) {
            synchronized (LOCK) { flushScheduled = false; }
            flushPending();
        }
    }

    public static void flush() {
        synchronized (DISK_LOCK) { flushPending(); }
    }

    private static void flushPending() {
        String batch;
        synchronized (LOCK) {
            if (PENDING.isEmpty() && skippedEntries == 0) return;
            var text = new StringBuilder(pendingChars + 80);
            if (skippedEntries > 0) {
                text.append("[Log writer skipped ").append(skippedEntries).append(" entries during a burst]\n");
                skippedEntries = 0;
            }
            while (!PENDING.isEmpty()) text.append(PENDING.removeFirst());
            pendingChars = 0;
            batch = text.toString();
        }
        appendToDisk(batch);
    }

    private static String memoryLogs() {
        synchronized (LOCK) { return MEMORY.toString(); }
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

    public static LogPage readPage(Context context, PageDirection direction, long generation, long position)
            throws IOException {
        synchronized (DISK_LOCK) {
            flushPending();
            var files = logFiles(context);
            if (files.isEmpty()) {
                return new LogPage(memoryLogs(), logGeneration, 0, 0, false, false, true);
            }
            long first = files.get(0).start();
            long last = files.get(files.size() - 1).end();
            boolean replace = direction == PageDirection.LATEST || generation != logGeneration
                    || position < first || position > last;
            long end = !replace && direction == PageDirection.OLDER ? position : last;
            long start = !replace && direction == PageDirection.NEWER ? position : Math.max(first, end - PAGE_BYTES);
            if (!replace && direction == PageDirection.NEWER) end = Math.min(end, start + PAGE_BYTES);
            byte[] data = readBytes(files, start, end);
            int length = data.length;
            if (end < last && !replace && direction == PageDirection.NEWER && length > 0) {
                int boundary = length;
                while (boundary > 0 && data[boundary - 1] != '\n') boundary--;
                if (boundary == 0) {
                    // A long line continues on the next page. Keep UTF-8 characters intact.
                    boundary = length;
                    while (boundary > 0 && (readBytes(files, start + boundary, start + boundary + 1)[0] & 0xC0) == 0x80) {
                        boundary--;
                    }
                }
                length = boundary;
                end = start + length;
            }
            int skip = 0;
            if (start > first && (replace || direction == PageDirection.OLDER)
                    && readBytes(files, start - 1, start)[0] != '\n') {
                while (skip < data.length && data[skip] != '\n') skip++;
                if (skip < data.length - 1) skip++;
                else {
                    // A single line can be longer than a page. Split it at a UTF-8 character boundary.
                    skip = 0;
                    while (skip < data.length && (data[skip] & 0xC0) == 0x80) skip++;
                }
            }
            start += skip;
            return new LogPage(new String(data, skip, length - skip, StandardCharsets.UTF_8),
                    logGeneration, start, end, start > first, end < last, replace);
        }
    }

    public static String getAllLogs(Context context) {
        synchronized (DISK_LOCK) {
            flushPending();
            var files = logFiles(context);
            if (files.isEmpty()) return memoryLogs();
            try {
                byte[] data = readBytes(files, files.get(0).start(), files.get(files.size() - 1).end());
                return data.length == 0 ? memoryLogs() : new String(data, StandardCharsets.UTF_8);
            } catch (IOException ex) {
                Log.e(TAG, "Failed to read runtime log", releaseLog ? null : ex);
                return memoryLogs();
            }
        }
    }

    /** Returns null when the full log is too large for an inline clipboard item. */
    public static String inlineLogs(Context context, int maxBytes) throws IOException {
        synchronized (DISK_LOCK) {
            flushPending();
            var files = logFiles(context);
            if (files.isEmpty()) return memoryLogs();
            long start = files.get(0).start();
            long end = files.get(files.size() - 1).end();
            return end - start > maxBytes ? null : new String(readBytes(files, start, end), StandardCharsets.UTF_8);
        }
    }

    public static void writeSnapshot(Context context, java.io.OutputStream stream) throws IOException {
        synchronized (DISK_LOCK) {
            flushPending();
            var files = logFiles(context);
            if (files.isEmpty()) {
                stream.write(memoryLogs().getBytes(StandardCharsets.UTF_8));
                return;
            }
            byte[] buffer = new byte[16 * 1024];
            for (LogFile log : files) {
                try (var input = new java.io.FileInputStream(log.file())) {
                    for (int count; (count = input.read(buffer)) != -1;) stream.write(buffer, 0, count);
                }
            }
        }
    }

    public static Level storedLevel(String tag, String message) {
        if (tag.endsWith("/WARN")) return Level.WARN;
        if (tag.endsWith("/ERR")) return Level.ERROR;
        return inferLevel(tag, message);
    }

    public static File saveSnapshot(Context context) throws IOException {
        String fileName = "jimm-log-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
        return saveSnapshot(context, fileName);
    }

    public static File saveSnapshot(Context context, String fileName) throws IOException {
        Context c = context.getApplicationContext();
        File root = c.getExternalFilesDir(null);
        if (root == null) throw new IOException("Log export storage is unavailable");
        File dir = new File(root, "logs");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("Cannot create logs directory");
        }
        File out = new File(dir, sanitizeSnapshotName(fileName));
        try (FileOutputStream stream = new FileOutputStream(out, false)) {
            writeSnapshot(c, stream);
        }
        return out;
    }

    public static void clear(Context context) {
        Context c = context.getApplicationContext();
        synchronized (DISK_LOCK) {
            synchronized (LOCK) {
                MEMORY.setLength(0);
                ENTRIES.clear();
                entryChars = 0;
                PENDING.clear();
                pendingChars = 0;
                skippedEntries = 0;
            }
            logGeneration++;
            activeFileStart = 0;
            deleteLogFiles(runtimeFile(c));
            deleteLogFiles(resolvePublicRuntimeFile(c));
        }
    }

    private static void deleteLogFiles(File file) {
        if (file == null) return;
        for (int i = 0; i <= ROTATE_FILE_COUNT; i++) {
            File part = logPart(file, i);
            if (part.exists() && !part.delete()) Log.w(TAG, "Could not delete " + part.getName());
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
        File file = runtimeFile(c);
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        activeFileStart += rotateIfNeeded(file, bytes.length);
        try (FileOutputStream fos = new FileOutputStream(file, true)) {
            fos.write(bytes);
        } catch (IOException ignored) {
            Log.e(TAG, "Failed to append to runtime log", releaseLog ? null : ignored);
        }

        if (duplicateToPublicFile) {
            File publicFile = resolvePublicRuntimeFile(c);
            if (publicFile != null) {
                rotateIfNeeded(publicFile, bytes.length);
                try (FileOutputStream fos = new FileOutputStream(publicFile, true)) {
                    fos.write(bytes);
                } catch (IOException ignored) {
                    Log.e(TAG, "Failed to append to public runtime log", releaseLog ? null : ignored);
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
        return new File(dir, releaseLog ? "runtime-release-public.log" : "runtime-public.log");
    }

    private static File runtimeFile(Context context) {
        return new File(new File(context.getFilesDir(), "logs"), releaseLog ? "runtime-release.log" : "runtime.log");
    }

    private static File logPart(File active, int number) {
        return number == 0 ? active : new File(active.getParentFile(), active.getName() + "." + number);
    }

    private static long rotateIfNeeded(File activeFile, int incoming) {
        long size = activeFile.length();
        if (size == 0 || size + incoming <= ROTATE_MAX_BYTES) return 0;
        for (int i = ROTATE_FILE_COUNT; i >= 1; i--) {
            File from = logPart(activeFile, i - 1);
            File to = logPart(activeFile, i);
            if (to.exists() && !to.delete()) return 0;
            if (from.exists() && !from.renameTo(to)) return 0;
        }
        return size;
    }

    private static java.util.List<LogFile> logFiles(Context context) {
        File active = runtimeFile(context);
        var files = new java.util.ArrayList<LogFile>();
        long end = activeFileStart + active.length();
        for (int i = 0; i <= ROTATE_FILE_COUNT; i++) {
            File file = logPart(active, i);
            long start = end - file.length();
            if (end > start) files.add(new LogFile(file, start, end));
            end = start;
        }
        java.util.Collections.reverse(files);
        return files;
    }

    private static byte[] readBytes(java.util.List<LogFile> files, long start, long end) throws IOException {
        byte[] bytes = new byte[Math.toIntExact(end - start)];
        for (LogFile file : files) {
            long from = Math.max(start, file.start());
            long to = Math.min(end, file.end());
            if (to <= from) continue;
            try (RandomAccessFile input = new RandomAccessFile(file.file(), "r")) {
                input.seek(from - file.start());
                input.readFully(bytes, (int) (from - start), (int) (to - from));
            }
        }
        return bytes;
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

