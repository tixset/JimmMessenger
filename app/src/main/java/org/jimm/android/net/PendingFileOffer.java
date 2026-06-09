package org.jimm.android.net;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Represents an incoming file transfer offer that is waiting for user accept/reject.
 * The receiver thread blocks on {@link #waitForDecision()} until the user decides
 * or the 60-second timeout expires.
 */
public class PendingFileOffer {

    public interface ProgressListener {
        void onProgress(int received, int total);
    }

    private final String id;
    private final String fromUin;
    private final String fileName;
    private final int totalSize;
    private final CountDownLatch latch = new CountDownLatch(1);

    private volatile boolean accepted = false;
    private volatile boolean cancelled = false;
    private volatile ProgressListener progressListener;

    PendingFileOffer(String id, String fromUin, String fileName, int totalSize) {
        this.id = id;
        this.fromUin = fromUin;
        this.fileName = fileName;
        this.totalSize = totalSize;
    }

    public String getId() { return id; }
    public String getFromUin() { return fromUin; }
    public String getFileName() { return fileName; }
    public int getTotalSize() { return totalSize; }

    /** Accept the incoming file transfer. */
    public void accept() {
        accepted = true;
        latch.countDown();
    }

    /** Reject the incoming file transfer. */
    public void reject() {
        latch.countDown(); // accepted stays false
    }

    /** Cancel an in-progress transfer that was already accepted. */
    public void cancel() {
        cancelled = true;
        latch.countDown();
    }

    public void setProgressListener(ProgressListener l) {
        progressListener = l;
    }

    void reportProgress(int received, int total) {
        ProgressListener l = progressListener;
        if (l != null) {
            l.onProgress(received, total);
        }
    }

    /**
     * Called by the receiver thread. Blocks up to 60 seconds waiting for the user's decision.
     * @return true if the user accepted and has not cancelled yet.
     */
    boolean waitForDecision() throws InterruptedException {
        latch.await(60, TimeUnit.SECONDS);
        return accepted && !cancelled;
    }

    boolean isCancelled() { return cancelled; }
}
