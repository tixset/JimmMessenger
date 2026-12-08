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
                      Phase phase, int bytes, int total, String result, Uri source, long created) {}

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Map<String, Row> ROWS = new LinkedHashMap<>();
    private static final Map<String, FileTransferTask> TASKS = new LinkedHashMap<>();
    private static final java.util.concurrent.ExecutorService SENDER =
            Executors.newSingleThreadExecutor(r -> new Thread(r, "file-transfer-queue"));
    private static boolean updatePosted;
    private static Context storage;
    private static final Map<String, Long> lastCheckpoint = new LinkedHashMap<>();
    private static final int MAX_FINISHED = 100;

    public static synchronized void initialize(Context context) {
        if (storage != null) return;
        storage = context.getApplicationContext();
        List<Row> restored = new ArrayList<>();
        for (var entry : preferences().getAll().entrySet()) {
            if (!(entry.getValue() instanceof String value)) continue;
            try {
                var fields = new org.json.JSONArray(value);
                Phase phase = Phase.valueOf(fields.getString(4));
                String uri = fields.optString(8);
                restored.add(new Row(entry.getKey(), fields.getString(0), fields.getString(1),
                        fields.getString(2), fields.getBoolean(3), Phase.FINISHED, fields.getInt(5),
                        fields.getInt(6), phase == Phase.FINISHED ? fields.getString(7) : "File transfer interrupted",
                        uri.isEmpty() ? null : Uri.parse(uri), fields.getLong(9)));
            } catch (org.json.JSONException | IllegalArgumentException ex) {
                preferences().edit().remove(entry.getKey()).apply();
                AppLogger.logWarn("FILE", "Could not restore a saved transfer");
            }
        }
        restored.sort(java.util.Comparator.comparingLong(Row::created));
        if (!restored.isEmpty()) AppLogger.log("FILE", "Restored transfer records: count=" + restored.size());
        for (Row row : restored) {
            ROWS.put(row.id(), row);
            persist(row);
        }
        for (String account : restored.stream().map(Row::account).distinct().collect(java.util.stream.Collectors.toList())) trim(account);
    }

    private static android.content.SharedPreferences preferences() {
        return storage.getSharedPreferences("file_transfer_history", Context.MODE_PRIVATE);
    }

    private static void persist(Row row) {
        var fields = new org.json.JSONArray().put(row.account()).put(row.peer()).put(row.name()).put(row.incoming())
                .put(row.phase().name()).put(row.bytes()).put(row.total()).put(row.result())
                .put(row.source() == null ? "" : row.source().toString()).put(row.created());
        preferences().edit().putString(row.id(), fields.toString()).apply();
    }

    private FileTransfers() {}

    public static void observe(Runnable listener) { LISTENERS.addIfAbsent(listener); }
    public static void remove(Runnable listener) { LISTENERS.remove(listener); }

    public static synchronized List<Row> rowsFor(String account) {
        List<Row> rows = new ArrayList<>();
        for (Row row : ROWS.values()) if (row.account().equals(account)) rows.add(row);
        rows.sort(java.util.Comparator.comparingInt((Row row) -> switch (row.phase()) {
            case OFFER, STARTING, RUNNING, CANCELLING -> 0;
            case QUEUED -> 1;
            case FINISHED -> 2;
        }).thenComparing(java.util.Comparator.comparingLong(Row::created).reversed()));
        return rows;
    }

    public static void enqueue(Context context, String account, Contact contact, Uri uri) {
        Context app = context.getApplicationContext();
        initialize(app);
        long attempt = ConnectionState.generation();
        try {
            app.getContentResolver().takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException | IllegalArgumentException ignored) {
            // This provider only grants access for the current session.
        }
        String id = UUID.randomUUID().toString();
        FileTransferTask task = new FileTransferTask((bytes, size) -> progress(id, bytes, size));
        synchronized (FileTransfers.class) {
            TASKS.put(id, task);
            var row = new Row(id, account, contact.getUin(), "Selected file", false, Phase.QUEUED, 0, -1, "",
                    hasReadGrant(app, uri) ? uri : null, System.currentTimeMillis());
            ROWS.put(id, row);
            persist(row);
            notifyChanged();
        }
        AppLogger.log("FILE", "Outgoing transfer queued");
        SENDER.execute(() -> {
            String result;
            try {
                task.checkCancelled();
                startOutgoing(id, fileName(app, uri));
                task.checkCancelled();
                if (!account.equals(androidx.preference.PreferenceManager.getDefaultSharedPreferences(app)
                        .getString("acc_uin", "").trim())) throw new java.io.IOException("Active account has changed");
                IcqGateway.get(app).sendDirectFile(contact, uri, task, attempt);
                result = "File sent";
            } catch (Exception ex) {
                if (!task.isCancelled()) AppLogger.logError("FILE", "Outgoing transfer failed", ex);
                result = task.isCancelled() ? "File transfer cancelled" : FileTransferTask.describe(ex);
            }
            finish(id, result);
        });
    }

    private static String fileName(Context context, Uri uri) {
        try (var row = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (row != null && row.moveToFirst() && !row.isNull(0)) return row.getString(0);
        } catch (RuntimeException ex) {
            AppLogger.logWarn("FILE", "Could not resolve the selected document name", ex);
        }
        return "Selected file";
    }

    private static synchronized void startOutgoing(String id, String name) {
        Row row = ROWS.get(id);
        if (row == null || row.phase() != Phase.QUEUED) return;
        var updated = new Row(row.id(), row.account(), row.peer(), name, false,
                Phase.STARTING, 0, -1, "", row.source(), row.created());
        ROWS.put(id, updated);
        persist(updated);
        notifyChanged();
    }

    static synchronized void offer(String account, PendingFileOffer offer) {
        var row = new Row(offer.getId(), account, offer.getFromUin(), offer.getFileName(),
                true, Phase.OFFER, 0, offer.getTotalSize(), "", null, System.currentTimeMillis());
        ROWS.put(row.id(), row);
        persist(row);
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
        if ("File sent".equals(result) && row.source() != null) {
            var completed = new Row(row.id(), row.account(), row.peer(), row.name(), false,
                    Phase.FINISHED, row.bytes(), row.total(), result, null, row.created());
            ROWS.put(row.id(), completed);
            persist(completed);
            releaseUnusedGrant(row.source());
            notifyChanged();
        } else {
            update(row, Phase.FINISHED, row.bytes(), row.total(), result);
        }
        String outcome = result.equals("File sent") || result.startsWith("Received: ") ? "completed"
                : result.equals("File transfer cancelled") ? "cancelled" : "closed";
        AppLogger.log("FILE", (row.incoming() ? "Incoming" : "Outgoing") + " transfer " + outcome
                + ": bytes=" + row.bytes());
        lastCheckpoint.remove(id);
        trim(row.account());
    }

    private static void trim(String account) {
        List<Row> finished = ROWS.values().stream()
                .filter(row -> row.phase() == Phase.FINISHED && row.account().equals(account))
                .sorted(java.util.Comparator.comparingLong(Row::created)).collect(java.util.stream.Collectors.toList());
        for (int i = 0; i < finished.size() - MAX_FINISHED; i++) removeRow(finished.get(i));
    }

    public static synchronized void clearAccount(Context context, String account) {
        initialize(context);
        var rows = new ArrayList<>(ROWS.values());
        for (Row row : rows) {
            if (!row.account().equals(account)) continue;
            removeRow(row);
            var task = TASKS.remove(row.id());
            if (task != null) task.cancel();
        }
        notifyChanged();
    }

    private static void removeRow(Row row) {
        ROWS.remove(row.id());
        lastCheckpoint.remove(row.id());
        preferences().edit().remove(row.id()).apply();
        releaseUnusedGrant(row.source());
    }

    private static void releaseUnusedGrant(Uri uri) {
        if (uri == null || ROWS.values().stream().anyMatch(other -> uri.equals(other.source()))) return;
        try {
            storage.getContentResolver().releasePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // The grant may already have been revoked.
        }
    }

    private static boolean hasReadGrant(Context context, Uri uri) {
        return context.getContentResolver().getPersistedUriPermissions().stream()
                .anyMatch(grant -> grant.isReadPermission() && uri.equals(grant.getUri()));
    }

    public static boolean canRetry(Context context, Row row) {
        return row.phase() == Phase.FINISHED && !row.incoming() && !"File sent".equals(row.result())
                && row.source() != null && hasReadGrant(context, row.source());
    }

    public static void retry(Context context, Row row, java.util.function.IntConsumer error) {
        Context app = context.getApplicationContext();
        SENDER.execute(() -> {
            var prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(app);
            if (!row.account().equals(prefs.getString("acc_uin", "").trim()) || !IcqGateway.get(app).isConnected()) {
                MAIN.post(() -> error.accept(org.jimm.android.R.string.transfer_retry_connect));
                return;
            }
            try (var source = canRetry(app, row) ? app.getContentResolver().openInputStream(row.source()) : null) {
                if (source == null) throw new java.io.IOException("No file");
            } catch (java.io.IOException | RuntimeException ex) {
                MAIN.post(() -> error.accept(org.jimm.android.R.string.transfer_retry_unavailable));
                return;
            }
            synchronized (FileTransfers.class) {
                if (ROWS.get(row.id()) != row) return;
            }
            var contact = org.jimm.android.state.AppState.get(app).findContact(row.peer());
            enqueue(app, row.account(), contact == null ? new Contact(row.peer(), row.peer(), "Unknown", false)
                    : contact, row.source());
        });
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
        var updated = new Row(row.id(), row.account(), row.peer(), row.name(), row.incoming(),
                phase, bytes, size, result, row.source(), row.created());
        ROWS.put(row.id(), updated);
        long now = android.os.SystemClock.elapsedRealtime();
        Long checked = lastCheckpoint.get(row.id());
        if (phase != row.phase() || checked == null || now - checked >= 5000) {
            persist(updated);
            lastCheckpoint.put(row.id(), now);
        }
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
