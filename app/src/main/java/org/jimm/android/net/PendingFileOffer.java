package org.jimm.android.net;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Represents an incoming file transfer offer that is waiting for user accept/reject.
 * The receiver thread blocks on {@link #waitForDecision()} until the user decides
 * or the 60-second timeout expires.
 */
public class PendingFileOffer {
    static final int DECISION_TIMEOUT_MS = 60_000;

    public interface ProgressListener {
        void onProgress(int received, int total);
    }

    private final String id;
    private final String fromUin;
    private final String fileName;
    private final int totalSize;
    private final CountDownLatch latch = new CountDownLatch(1);
    private final long decisionDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(DECISION_TIMEOUT_MS);

    private volatile boolean accepted = false;
    private volatile boolean cancelled = false;
    private ProgressListener progressListener;
    private Runnable cancelAction;
    private int received;
    private boolean timedOut;
    private String result;
    private Runnable completionListener;
    private boolean finished;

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
    public synchronized boolean accept() {
        if (latch.getCount() == 0) return false;
        if (System.nanoTime() - decisionDeadline >= 0) {
            timedOut = true;
            latch.countDown();
            return false;
        }
        accepted = true;
        latch.countDown();
        return true;
    }

    /** Reject the incoming file transfer. */
    public synchronized void reject() {
        latch.countDown(); // accepted stays false
    }

    /** Cancel an in-progress transfer that was already accepted. */
    public synchronized void cancel() {
        if (finished || cancelled) return;
        cancelled = true;
        latch.countDown();
        if (cancelAction != null) cancelAction.run();
    }

    public synchronized void setProgressListener(ProgressListener listener) {
        progressListener = listener;
        if (listener != null && !finished) listener.onProgress(received, totalSize);
    }

    synchronized void setCancelAction(Runnable action) {
        cancelAction = action;
        if (cancelled) action.run();
    }

    public synchronized String getResult() { return result; }

    public synchronized void setCompletionListener(Runnable listener) {
        if (finished && listener != null) listener.run();
        else completionListener = listener;
    }

    synchronized void finish(String outcome) {
        result = outcome;
        cancelAction = null;
        finished = true;
        if (completionListener != null) completionListener.run();
        completionListener = null;
        progressListener = null;
    }

    synchronized void reportProgress(int count, int total) {
        long previous = received * 100L / Math.max(1, total);
        received = count;
        if (count * 100L / Math.max(1, total) == previous) return;
        FileTransfers.progress(id, count, total);
        if (progressListener != null) progressListener.onProgress(count, total);
    }

    /**
     * Called by the receiver thread. Blocks up to 60 seconds waiting for the user's decision.
     * @return true if the user accepted and has not cancelled yet.
     */
    boolean waitForDecision() throws InterruptedException {
        if (!latch.await(Math.max(0, decisionDeadline - System.nanoTime()), TimeUnit.NANOSECONDS)) {
            synchronized (this) {
                if (latch.getCount() != 0) {
                    timedOut = true;
                    latch.countDown();
                }
            }
        }
        return accepted && !cancelled;
    }

    boolean timedOut() { return timedOut; }

    boolean isCancelled() { return cancelled; }
}
