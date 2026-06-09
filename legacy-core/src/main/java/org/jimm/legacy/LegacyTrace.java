package org.jimm.legacy;

import java.io.PrintWriter;
import java.io.StringWriter;

public final class LegacyTrace {
    public interface Listener {
        void onLog(String tag, String message);
    }

    private static volatile Listener listener;

    private LegacyTrace() {
    }

    public static void setListener(Listener l) {
        listener = l;
    }

    public static void log(String tag, String message) {
        Listener l = listener;
        if (l != null) {
            l.onLog(tag, message);
        }
    }

    public static void logError(String tag, String message, Throwable error) {
        if (error == null) {
            log(tag, message);
            return;
        }
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        error.printStackTrace(pw);
        pw.flush();
        log(tag, message + "\n" + sw);
    }
}
