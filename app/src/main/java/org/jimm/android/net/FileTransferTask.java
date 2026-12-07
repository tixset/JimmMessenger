package org.jimm.android.net;

import java.io.Closeable;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.Socket;

public final class FileTransferTask {
    @FunctionalInterface
    public interface Progress {
        void onProgress(int transferred, int total);
    }

    private final Progress progress;
    private Closeable endpoint;
    private Closeable source;
    private volatile boolean cancelled;

    public FileTransferTask(Progress progress) { this.progress = progress; }

    public boolean isCancelled() { return cancelled; }

    public synchronized void cancel() {
        if (cancelled) return;
        cancelled = true;
        close(endpoint);
        // Document providers can block on close. The file worker owns the source.
        Closeable input = source;
        if (input != null) new Thread(() -> close(input), "close-file-source").start();
    }

    synchronized void setSocket(Socket value) throws IOException {
        setEndpoint(value);
    }

    synchronized void setEndpoint(Closeable value) throws IOException {
        endpoint = value;
        if (cancelled) {
            close(endpoint);
            checkCancelled();
        }
    }

    synchronized void setSource(Closeable value) throws IOException {
        source = value;
        checkCancelled();
    }

    void checkCancelled() throws InterruptedIOException {
        if (cancelled) throw new InterruptedIOException("File transfer cancelled");
    }

    void report(int transferred, int total) { progress.onProgress(transferred, total); }

    synchronized void clear() {
        endpoint = null;
        source = null;
    }

    private static void close(Closeable resource) {
        if (resource == null) return;
        try {
            resource.close();
        } catch (IOException ignored) {
            // Closing the resource is best effort when a transfer is cancelled.
        }
    }

    public static String describe(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.net.SocketTimeoutException) return "File transfer timed out";
            if (cause instanceof android.system.ErrnoException errno && errno.errno == android.system.OsConstants.ENOSPC) {
                return "Not enough storage space";
            }
            String message = cause.getMessage();
            if (message != null && message.toLowerCase(java.util.Locale.ROOT).contains("no space left")) {
                return "Not enough storage space";
            }
        }
        String message = error.getMessage();
        return message == null || message.isEmpty() ? "File transfer interrupted" : message;
    }
}
