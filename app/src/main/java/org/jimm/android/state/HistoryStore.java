package org.jimm.android.state;

import android.content.Context;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.ChatMessage;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

final class HistoryStore {
    private static final String DIR_NAME = "history";

    private static final String SNAPSHOT_NAME = "messages.snapshot";

    private HistoryStore() {
    }

    static synchronized List<ChatMessage> loadAll(Context context, String scope) {
        File dir = historyDirectory(context, scope);
        File snapshot = new File(dir, SNAPSHOT_NAME);
        List<ChatMessage> out = new ArrayList<>();
        if (snapshot.exists()) {
            readFile(snapshot, out);
        } else {
            File[] legacyFiles = listLegacyFiles(dir);
            if (legacyFiles != null) {
                for (File file : legacyFiles) {
                    readFile(file, out);
                }
            }
            if (out.isEmpty()) {
                return null;
            }
        }
        Collections.sort(out, Comparator.comparingLong(ChatMessage::getTimestamp));
        return out;
    }

    static void removeImportedFiles(Context context, String scope) {
        File dir = historyDirectory(context, scope);
        File[] imported = dir.listFiles(file -> file.isFile()
                && (file.getName().endsWith(".log") || file.getName().equals(SNAPSHOT_NAME)
                || file.getName().equals(SNAPSHOT_NAME + ".tmp")));
        if (imported == null) return;
        for (File file : imported) {
            if (!file.delete()) AppLogger.logWarn("HISTORY", "Could not remove an imported history file");
        }
    }

    private static File historyDirectory(Context context, String scope) {
        File root = new File(context.getFilesDir(), DIR_NAME);
        return scope.isEmpty() ? root : new File(root, scope);
    }

    private static File[] listLegacyFiles(File dir) {
        return dir.listFiles(file -> file.isFile() && file.getName().endsWith(".log"));
    }

    private static void readFile(File file, List<ChatMessage> messages) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                ChatMessage message = decode(line);
                if (message != null) {
                    messages.add(message);
                }
            }
        } catch (IOException ex) {
            throw new java.io.UncheckedIOException("Could not import legacy chat history", ex);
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

    static String unescape(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder decoded = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char current = text.charAt(i);
            if (current == '\\' && i + 1 < text.length()) {
                char next = text.charAt(i + 1);
                switch (next) {
                    case '\\':
                        i++;
                        break;
                    case 'p':
                        current = '|';
                        i++;
                        break;
                    case 'n':
                        current = '\n';
                        i++;
                        break;
                    case 'r':
                        current = '\r';
                        i++;
                        break;
                    default:
                        break;
                }
            }
            decoded.append(current);
        }
        return decoded.toString();
    }
}
