package org.jimm.android.net;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.Contact;
import org.jimm.android.state.ConnectionState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

public final class FileTransfers {
    public enum Phase {
        OFFER("Awaiting your decision"), QUEUED("Queued"), STARTING("Preparing or awaiting acceptance"),
        RUNNING("Transferring"), CANCELLING("Cancelling"), FINISHED("");

        public final String label;
        Phase(String label) { this.label = label; }
    }

    public record Row(String id, String account, String peer, String name, boolean incoming,
                      Phase phase, int bytes, int total, String result) {}

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Map<String, Row> ROWS = new LinkedHashMap<>();
    private static final Map<String, FileTransferTask> TASKS = new LinkedHashMap<>();
    private static final java.util.concurrent.ExecutorService SENDER =
            Executors.newSingleThreadExecutor(r -> new Thread(r, "file-transfer-queue"));
    private static boolean updatePosted;

    private FileTransfers() {}

    public static void observe(Runnable listener) { LISTENERS.addIfAbsent(listener); }
    public static void remove(Runnable listener) { LISTENERS.remove(listener); }

    public static synchronized List<Row> rowsFor(String account) {
        List<Row> rows = new ArrayList<>();
        for (Row row : ROWS.values()) if (row.account().equals(account)) rows.add(row);
        rows.sort(java.util.Comparator.comparingInt(row -> switch (row.phase()) {
            case OFFER, STARTING, RUNNING, CANCELLING -> 0;
            case QUEUED -> 1;
            case FINISHED -> 2;
        }));
        return rows;
    }

    public static void enqueue(Context context, String account, Contact contact, Uri uri) {
        Context app = context.getApplicationContext();
        long attempt = ConnectionState.generation();
        String id = UUID.randomUUID().toString();
        FileTransferTask task = new FileTransferTask((bytes, size) -> progress(id, bytes, size));
        synchronized (FileTransfers.class) {
            TASKS.put(id, task);
            ROWS.put(id, new Row(id, account, contact.getUin(), "Selected file", false, Phase.QUEUED, 0, -1, ""));
            notifyChanged();
        }
        SENDER.execute(() -> {
            String result;
            try {
                task.checkCancelled();
                String name = displayName(app, uri);
                startOutgoing(id, name);
                task.checkCancelled();
                IcqGateway.get(app).sendDirectFile(contact, uri, task, attempt);
                result = "File sent";
            } catch (Exception ex) {
                if (!task.isCancelled()) AppLogger.logError("FILE", "Outgoing transfer failed", ex);
                result = task.isCancelled() ? "File transfer cancelled" : FileTransferTask.describe(ex);
            }
            finish(id, result);
        });
    }

    private static String displayName(Context context, Uri uri) {
        try (var row = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (row != null && row.moveToFirst() && !row.isNull(0)) return row.getString(0);
        }
        return "Selected file";
    }

    private static synchronized void startOutgoing(String id, String name) {
        Row row = ROWS.get(id);
        if (row == null || row.phase() != Phase.QUEUED) return;
        ROWS.put(id, new Row(id, row.account(), row.peer(), name, false, Phase.STARTING, 0, -1, ""));
        notifyChanged();
    }

    static synchronized void offer(String account, PendingFileOffer offer) {
        ROWS.put(offer.getId(), new Row(offer.getId(), account, offer.getFromUin(), offer.getFileName(),
                true, Phase.OFFER, 0, offer.getTotalSize(), ""));
        notifyChanged();
    }

    static synchronized void receiving(PendingFileOffer offer) {
        Row row = ROWS.get(offer.getId());
        if (row != null && row.phase() == Phase.OFFER) update(row, Phase.RUNNING, row.bytes(), row.total(), "");
    }

    static synchronized void progress(String id, int bytes, int total) {
        Row row = ROWS.get(id);
        if (row == null || row.phase() == Phase.FINISHED || row.phase() == Phase.CANCELLING) return;
        update(row, Phase.RUNNING, bytes, total, "");
    }

    static synchronized void finish(String id, String result) {
        TASKS.remove(id);
        Row row = ROWS.get(id);
        if (row == null || row.phase() == Phase.FINISHED) return;
        update(row, Phase.FINISHED, row.bytes(), row.total(), result);
        List<String> finished = new ArrayList<>();
        for (Row entry : ROWS.values()) {
            if (entry.phase() == Phase.FINISHED) finished.add(entry.id());
        }
        for (int i = 0; i < finished.size() - 100; i++) ROWS.remove(finished.get(i));
    }

    public static void cancel(String id) {
        Row row;
        FileTransferTask task;
        synchronized (FileTransfers.class) {
            row = ROWS.get(id);
            if (row == null || row.phase() == Phase.FINISHED || row.phase() == Phase.CANCELLING) return;
            update(row, Phase.CANCELLING, row.bytes(), row.total(), "");
            task = TASKS.get(id);
        }
        if (row.incoming()) {
            IcqGateway.cancelFileOffer(id);
        } else if (task != null) {
            task.cancel();
            if (row.phase() == Phase.QUEUED) finish(id, "File transfer cancelled");
        }
    }

    static void cancelOutgoing(String account) {
        List<String> ids = new ArrayList<>();
        synchronized (FileTransfers.class) {
            for (Row row : ROWS.values()) {
                if (!row.incoming() && row.account().equals(account)) ids.add(row.id());
            }
        }
        ids.forEach(FileTransfers::cancel);
    }

    private static void update(Row row, Phase phase, int bytes, int size, String result) {
        ROWS.put(row.id(), new Row(row.id(), row.account(), row.peer(), row.name(), row.incoming(),
                phase, bytes, size, result));
        notifyChanged();
    }

    private static void notifyChanged() {
        if (updatePosted) return;
        updatePosted = true;
        MAIN.post(() -> {
            synchronized (FileTransfers.class) { updatePosted = false; }
            LISTENERS.forEach(Runnable::run);
        });
    }
}
