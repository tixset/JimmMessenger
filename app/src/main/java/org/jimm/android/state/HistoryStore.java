package org.jimm.android.state;

import android.content.Context;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.ChatMessage;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

final class HistoryStore {
    private static final String DIR_NAME = "history";

    private HistoryStore() {
    }

    static synchronized void saveAll(Context context, List<ChatMessage> messages) {
        File dir = new File(context.getFilesDir(), DIR_NAME);
        if (!dir.exists() && !dir.mkdirs()) {
            AppLogger.logWarn("HISTORY", "Cannot create history dir: " + dir.getAbsolutePath());
            return;
        }

        List<File> old = listFiles(dir);
        for (File f : old) {
            if (!f.delete()) {
                AppLogger.logWarn("HISTORY", "Failed to delete old history snapshot: " + f.getAbsolutePath());
            }
        }

        for (ChatMessage m : messages) {
            String uin = sanitizeFileName(m.getContactUin());
            if (uin.isEmpty()) {
                continue;
            }
            File file = new File(dir, uin + ".log");
            append(file, encode(m));
        }
    }

    static synchronized List<ChatMessage> loadAll(Context context) {
        File dir = new File(context.getFilesDir(), DIR_NAME);
        if (!dir.exists()) {
            return new ArrayList<>();
        }
        List<ChatMessage> out = new ArrayList<>();
        for (File file : listFiles(dir)) {
            if (!file.getName().endsWith(".log")) {
                continue;
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    ChatMessage m = decode(line);
                    if (m != null) {
                        out.add(m);
                    }
                }
            } catch (IOException ignored) {
                AppLogger.logError("HISTORY", "Failed to read history file: " + file.getAbsolutePath(), ignored);
            }
        }
        Collections.sort(out, Comparator.comparingLong(ChatMessage::getTimestamp));
        return out;
    }

    private static void append(File file, String line) {
        try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8))) {
            writer.write(line);
            writer.newLine();
        } catch (IOException ignored) {
            AppLogger.logError("HISTORY", "Failed to append history file: " + file.getAbsolutePath(), ignored);
        }
    }

    private static ChatMessage decode(String line) {
        String[] p = line.split("\\|", -1);
        if (p.length < 5) {
            return null;
        }
        long ts;
        try {
            ts = Long.parseLong(p[2]);
        } catch (NumberFormatException ex) {
            AppLogger.logWarn("HISTORY", "Invalid history timestamp, fallback to current time", ex);
            ts = System.currentTimeMillis();
        }
        return new ChatMessage(
                unescape(p[0]),
                unescape(p[1]),
                ts,
                "1".equals(p[3]),
                "1".equals(p[4])
        );
    }

    private static String encode(ChatMessage m) {
        return escape(m.getContactUin()) + "|"
                + escape(m.getText()) + "|"
                + m.getTimestamp() + "|"
                + (m.isIncoming() ? "1" : "0") + "|"
                + (m.isRead() ? "1" : "0");
    }

    private static List<File> listFiles(File dir) {
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) {
            return new ArrayList<>();
        }
        List<File> out = new ArrayList<>();
        Collections.addAll(out, files);
        return out;
    }

    private static String sanitizeFileName(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("[^0-9A-Za-z._-]", "");
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("|", "\\p").replace("\n", "\\n");
    }

    private static String unescape(String s) {
        if (s == null) {
            return "";
        }
        String x = s.replace("\\n", "\n").replace("\\p", "|");
        return x.replace("\\\\", "\\");
    }
}
