package org.jimm.android.net;

import org.jimm.android.state.ConnectionState;

import java.io.IOException;

final class BosStartup {
    private boolean startupReady;
    private String startupFailure;

    synchronized boolean isReady() { return startupReady; }

    synchronized void reset() {
        startupReady = false;
        startupFailure = null;
    }

    void markStartupReady() {
        synchronized (this) {
            if (startupReady) {
                return;
            }
            startupReady = true;
            notifyAll();
        }
    }

    void awaitStartupReady(long deadline, long attempt) throws IOException {
        synchronized (this) {
            while (!startupReady && startupFailure == null && ConnectionState.isCurrent(attempt)) {
                long remaining = deadline - android.os.SystemClock.elapsedRealtime();
                if (remaining <= 0) throw new java.net.SocketTimeoutException("Opening the BOS session timed out");
                try {
                    wait(remaining);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while waiting for main session startup", ex);
                }
            }
            if (!ConnectionState.isCurrent(attempt)) throw new IOException("Connection attempt was superseded");
            if (!startupReady) {
                throw new IOException(startupFailure == null ? "Main session startup failed" : startupFailure);
            }
        }
    }

    void failStartup(String message) {
        synchronized (this) {
            if (startupReady || startupFailure != null) {
                return;
            }
            startupFailure = message;
            notifyAll();
        }
    }

}
