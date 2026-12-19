package org.jimm.android.net;

import android.content.Context;
import android.content.SharedPreferences;

import org.jimm.android.model.ChatMessage;
import org.jimm.android.state.AppState;
import org.jimm.android.state.ConnectionState;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

final class MessageRecall {
    interface Transport { void send(int command, long request, byte[] body) throws IOException; }

    private final Context context;
    private final SharedPreferences store;
    private final Transport wire;
    private final Consumer<String> changed;
    private long next = 0x52000000L;
    private long attempt = -1;
    private String scope;
    private String account;
    private String prefix;
    private long negotiation;
    private long page;
    private int version;
    private int requestedVersion;
    private boolean retrieveOffline;
    private long failedPage;
    private final java.util.Map<Long, Pending> recalls = new java.util.HashMap<>();
    private record Pending(long id, ChatMessage message, Consumer<Boolean> callback) {}

    MessageRecall(Context context, Transport wire, Consumer<String> changed) {
        this.context = context;
        this.store = context.getSharedPreferences("oscar_message_recall", Context.MODE_PRIVATE);
        this.wire = wire;
        this.changed = changed;
    }

    synchronized void start(long attempt, String scope, String account, String server) {
        recalls.values().forEach(p -> p.callback().accept(false));
        recalls.clear();
        this.attempt = attempt;
        this.scope = scope;
        this.account = account;
        this.prefix = scope.length() + ":" + scope + "/" + account.length() + ":" + account + "/" + server + "/";
        version = 0;
        page = 0;
        failedPage = 0;
        retrieveOffline = true;
        receivingOffline = false;
        negotiate(2);
    }

    private void negotiate(int requested) {
        requestedVersion = requested;
        negotiation = send(0xF100, new byte[]{0, (byte) requested});
        if (negotiation == 0) return;
        long reference = negotiation;
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> rejected(reference), 5_000);
    }

    private String cursorKey() { return prefix + (version == 2 ? "cursor/2" : "cursor"); }

    synchronized boolean groupAvailable() { return available() && version == 2; }

    void clearAccount(String scope, String account) {
        String accountKey = scope.length() + ":" + scope + "/" + account.length() + ":" + account + "/";
        var editor = store.edit();
        for (String key : store.getAll().keySet()) if (key.startsWith(accountKey)) editor.remove(key);
        editor.apply();
    }

    synchronized void rejected(long request) {
        if (!active()) return;
        if (request != 0 && request == negotiation) {
            negotiation = 0;
            if (requestedVersion == 2) negotiate(1);
        }
        if (request == page) page = 0;
        Pending pending = recalls.remove(request);
        if (pending != null) pending.callback().accept(false);
    }

    synchronized boolean available() {
        return version != 0 && active();
    }

    private boolean active() {
        return ConnectionState.isCurrent(attempt) && scope != null && scope.equals(AppState.get(context).historyScope());
    }

    private long send(int command, byte[] data) {
        long request = ++next & 0x7FFFFFFFL;
        try {
            wire.send(command, request, data);
            return request;
        } catch (IOException ignored) {
            return 0;
        }
    }

    private static byte[] number(long value) { return ByteBuffer.allocate(8).putLong(value).array(); }

    synchronized void sync() {
        if (!available() || page != 0) return;
        long request = send(0xF104, number(store.getLong(cursorKey(), 0)));
        page = request;
        failedPage = 0;
        if (request != 0) new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            synchronized (this) {
                if (page == request) {
                    page = 0;
                    sync();
                }
            }
        }, 15_000);
    }

    synchronized boolean incomingOffline() { return available() && !retrieveOffline && receivingOffline; }
    private boolean receivingOffline;

    synchronized String incomingId(long id) { return prefix == null ? "" : "recall/" + prefix + id; }

    synchronized boolean recalled(long id) {
        return id != 0 && prefix != null && store.getBoolean(prefix + "deleted/" + id, false);
    }

    synchronized boolean canRecall(ChatMessage message) {
        return available() && !message.isIncoming() && !message.isSystem()
                && (message.getAuthor().isEmpty() ? !message.isProtectedText() : version == 2)
                && store.getLong(prefix + "local/" + message.getId(), 0) != 0;
    }

    synchronized void recall(ChatMessage message, Consumer<Boolean> callback) {
        if (!canRecall(message)) { callback.accept(false); return; }
        long id = store.getLong(prefix + "local/" + message.getId(), 0);
        long request = send(0xF102, number(id));
        if (request == 0) { callback.accept(false); return; }
        recalls.put(request, new Pending(id, message, callback));
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            synchronized (this) {
                var pending = recalls.remove(request);
                if (pending != null) pending.callback().accept(false);
            }
        }, 15_000);
    }

    synchronized void accepted(ChatMessage message, long id) {
        if (!available() || id == 0) return;
        if (!store.edit().putLong(prefix + "local/" + message.getId(), id)
                .putString(prefix + "remote/" + id, message.getId()).commit()) return;
        if (recalled(id)) AppState.get(context).removeMessage(message);
    }

    synchronized void acceptedGroup(String scope, String group, String text, long id, long timestamp) {
        if (!groupAvailable() || !this.scope.equals(scope) || id == 0) return;
        boolean protectedText = text.startsWith("%PROTECTED:1:");
        String body = text.substring(protectedText ? "%PROTECTED:1:".length() : "%MESSAGE:".length());
        var message = new ChatMessage(incomingId(id), group, body, timestamp, false, true,
                ChatMessage.Delivery.ACCEPTED, false, account, "", protectedText);
        accepted(message, id);
        AppState state = AppState.get(context);
        synchronized (state) {
            if (!scope.equals(state.historyScope()) || recalled(id)) return;
            if (state.findMessage(scope, group, message.getId()) == null) state.addMessage(message);
        }
        changed.accept(group);
    }

    synchronized void packet(int command, long request, byte[] body) {
        if (!active() || body == null) return;
        var data = ByteBuffer.wrap(body);
        switch (command) {
            case 0xF101 -> {
                if (negotiation == 0 || request != negotiation || body.length != 4) return;
                int offered = data.getShort() & 0xFFFF;
                int status = data.getShort() & 0xFFFF;
                if (status != 0 || offered != requestedVersion) {
                    rejected(request);
                    return;
                }
                version = offered;
                negotiation = 0;
                sync();
            }
            case 0xF103 -> {
                if (body.length != 10) return;
                var pending = recalls.get(request);
                if (pending == null || data.getLong() != pending.id()) return;
                recalls.remove(request);
                boolean success = data.getShort() == 0 && apply(pending.id(), pending.message().getContactUin());
                pending.callback().accept(success);
            }
            case 0xF105 -> {
                if (page == 0 || request != page || body.length != 11) return;
                long cursor = data.getLong();
                int more = data.get() & 255;
                page = 0;
                long previous = store.getLong(cursorKey(), 0);
                if (data.getShort() != 0 || failedPage == request || more > 1
                        || (cursor ^ Long.MIN_VALUE) < (previous ^ Long.MIN_VALUE) || more == 1 && cursor == previous) return;
                if (!store.edit().putLong(cursorKey(), cursor).commit()) return;
                if (more == 1) sync();
                else if (retrieveOffline) {
                    retrieveOffline = false;
                    receivingOffline = send(0x0010, new byte[0]) != 0;
                }
            }
            case 0xF107 -> {
                boolean paged = page != 0 && request == page;
                if (version == 0 || request != 0x80000000L && !paged) return;
                if (body.length < 18) {
                    if (paged) failedPage = request;
                    return;
                }
                long cursor = data.getLong();
                long id = data.getLong();
                String sender = name(data);
                String recipient = name(data);
                if (cursor == 0 || id == 0 || sender == null || recipient == null || data.hasRemaining()) {
                    if (paged) failedPage = request;
                    return;
                }
                String peer = account.equalsIgnoreCase(sender) ? recipient
                        : account.equalsIgnoreCase(recipient) ? sender
                        : version == 2 && GroupChats.validUin(sender) && GroupChats.validUin(recipient) ? recipient : null;
                if (peer == null) {
                    if (paged) failedPage = request;
                    return;
                }
                try {
                    if (!apply(id, peer) && paged) failedPage = request;
                } catch (RuntimeException error) {
                    if (paged) failedPage = request;
                    org.jimm.android.logging.AppLogger.logWarn("MSG", "Could not apply recall event", error);
                }
            }
            case 0x0017 -> receivingOffline = false;
            default -> { }
        }
    }

    private boolean apply(long id, String peer) {
        if (!store.edit().putBoolean(prefix + "deleted/" + id, true).commit()) return false;
        AppState state = AppState.get(context);
        String outgoing = store.getString(prefix + "remote/" + id, null);
        synchronized (state) {
            if (!scope.equals(state.historyScope())) return false;
            state.removeMessageById(scope, incomingId(id));
            if (outgoing != null) state.removeMessageById(scope, outgoing);
        }
        changed.accept(peer);
        return true;
    }

    private static String name(ByteBuffer data) {
        if (!data.hasRemaining()) return null;
        int length = data.get() & 255;
        if (length == 0 || length > data.remaining()) return null;
        byte[] bytes = new byte[length];
        data.get(bytes);
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }
}
