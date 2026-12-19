package org.jimm.android.net;

import android.content.Context;
import android.os.Handler;

import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.ChatMessage;
import org.jimm.android.state.AppState;
import org.jimm.legacy.protocol.IcbmText;
import org.jimm.legacy.protocol.RelayText;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import static org.jimm.android.net.OscarBytes.getByte;
import static org.jimm.android.net.OscarBytes.getWord;
import static org.jimm.android.net.OscarBytes.writeDword;
import static org.jimm.android.net.OscarBytes.writeWord;
import static org.jimm.android.net.OscarBytes.writeTlv;

final class OutgoingMessages {
    interface Transport {
        boolean connected();
        boolean recallAvailable();
        long nextReference();
        void send(long reference, byte[] payload) throws IOException;
    }

    private final Context appContext;
    private final Handler userInfoTimeout;
    private final Set<String> relayPeers;
    private final Transport transport;
    private final Consumer<String> changed;
    private final Random random = new Random();

    OutgoingMessages(Context appContext, Handler timer, Set<String> relayPeers,
                     Transport transport, Consumer<String> changed) {
        this.appContext = appContext;
        this.userInfoTimeout = timer;
        this.relayPeers = relayPeers;
        this.transport = transport;
        this.changed = changed;
    }

    private record Outgoing(long cookie, long reference, int channel, String scope, ChatMessage message) {}
    private final Map<Long, Outgoing> outgoingMessages = new ConcurrentHashMap<>();

    ChatMessage sendTextMessage(String toUin, String text, String expectedAccount)
            throws IOException {
        var prefs = PreferenceManager.getDefaultSharedPreferences(appContext);
        if (!expectedAccount.equals(prefs.getString("acc_uin", "").trim())) {
            throw new IOException("Active account has changed");
        }
        IcbmText.encodeFragments(text);
        ChatMessage message = new ChatMessage(toUin, text, System.currentTimeMillis(), false, true);
        message.setDelivery(ChatMessage.Delivery.QUEUED);
        AppState.get(appContext).addMessage(message);
        AppLogger.log("MSG", "Outgoing message queued");
        return message;
    }

    void submitQueued(String scope, ChatMessage message, boolean sameConnection) throws IOException {
        if (!sameConnection) {
            updateOutgoing(scope, message, ChatMessage.Delivery.FAILED);
            return;
        }
        sendOutgoing(scope, message, IcbmText.encodeFragments(message.getText()));
    }

    void cancelQueued(String scope, ChatMessage message) {
        updateOutgoing(scope, message, ChatMessage.Delivery.CANCELLED);
    }

    void retryTextMessage(ChatMessage message, String expectedAccount) throws IOException {
        var prefs = PreferenceManager.getDefaultSharedPreferences(appContext);
        if (!expectedAccount.equals(prefs.getString("acc_uin", "").trim())) {
            throw new IOException("Active account has changed");
        }
        AppState state = AppState.get(appContext);
        ChatMessage.Delivery current = state.currentDelivery(message.getId());
        if (current != ChatMessage.Delivery.FAILED && current != ChatMessage.Delivery.UNKNOWN) return;
        outgoingMessages.values().removeIf(previous -> previous.message().getId().equals(message.getId()));
        sendOutgoing(state.historyScope(), message, IcbmText.encodeFragments(message.getText()));
    }

    private void sendOutgoing(String scope, ChatMessage message, byte[] fragments) {
        if (!transport.connected()) {
            updateOutgoing(scope, message, ChatMessage.Delivery.FAILED);
            return;
        }
        long cookie = random.nextLong();
        long reference = transport.nextReference();
        String peer = message.getContactUin();
        boolean relay = !transport.recallAvailable() && relayPeers.contains(peer) && RelayText.canSend(message.getText());
        byte[] payload;
        if (relay) {
            payload = RelayText.message(cookie, peer, random.nextInt(0x7fff) + 1, message.getText());
        } else {
            payload = formatOne(cookie, peer, fragments, true);
        }
        updateOutgoing(scope, message, ChatMessage.Delivery.WAITING);
        Outgoing pending = new Outgoing(cookie, reference, relay ? 2 : 1, scope, message);
        outgoingMessages.put(cookie, pending);
        try {
            transport.send(reference, payload);
            userInfoTimeout.postDelayed(() -> expireOutgoing(pending), 15_000);
            if (relay) userInfoTimeout.postDelayed(() -> outgoingMessages.remove(cookie, pending), 120_000);
        } catch (IOException ex) {
            finishOutgoing(pending, ChatMessage.Delivery.UNKNOWN);
            AppLogger.logWarn("MSG", "Could not finish writing the outgoing message", ex);
        }
    }

    private record GroupPending(long reference, String scope, String group, String text, long timestamp) {}
    private final Map<Long, GroupPending> groupPending = new ConcurrentHashMap<>();

    void sendGroupText(String scope, String group, String text) throws IOException {
        byte[] fragments = IcbmText.encodeFragments(text);
        long cookie = random.nextLong();
        long reference = transport.nextReference();
        var pending = new GroupPending(reference, scope, group, text, System.currentTimeMillis());
        groupPending.put(cookie, pending);
        try {
            transport.send(reference, formatOne(cookie, group, fragments, true));
        } catch (IOException error) {
            groupPending.remove(cookie, pending);
            throw error;
        }
        userInfoTimeout.postDelayed(() -> groupPending.remove(cookie, pending), 15_000);
    }

    void sendChannelOne(String peer, String text) throws IOException {
        transport.send(transport.nextReference(), formatOne(random.nextLong(), peer, IcbmText.encodeFragments(text), false));
    }

    private static byte[] formatOne(long cookie, String peer, byte[] fragments, boolean requestAck) {
        byte[] uinRaw = peer.getBytes(StandardCharsets.ISO_8859_1);
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        writeDword(buf, (int) (cookie >>> 32), true);
        writeDword(buf, (int) cookie, true);
        writeWord(buf, 1, true);
        buf.write(uinRaw.length);
        buf.write(uinRaw, 0, uinRaw.length);
        writeTlv(buf, 0x0002, fragments);
        if (requestAck) {
            writeTlv(buf, 0x0003, new byte[0]);
            writeTlv(buf, 0x0006, new byte[0]);
        }
        return buf.toByteArray();
    }

    private void updateOutgoing(String scope, ChatMessage message, ChatMessage.Delivery delivery) {
        AppState state = AppState.get(appContext);
        state.updateDelivery(scope, message, delivery);
        AppLogger.log("MSG", "Outgoing delivery state=" + delivery.name());
        if (scope.equals(state.historyScope())) changed.accept(message.getContactUin());
    }

    private void finishOutgoing(Outgoing pending, ChatMessage.Delivery delivery) {
        synchronized (pending) {
            if (outgoingMessages.remove(pending.cookie(), pending)) updateOutgoing(pending.scope(), pending.message(), delivery);
        }
    }

    private void expireOutgoing(Outgoing pending) {
        synchronized (pending) {
            if (outgoingMessages.get(pending.cookie()) != pending
                    || pending.message().getDelivery() != ChatMessage.Delivery.WAITING) return;
            if (pending.channel() == 1) finishOutgoing(pending, ChatMessage.Delivery.UNKNOWN);
            else updateOutgoing(pending.scope(), pending.message(), ChatMessage.Delivery.UNKNOWN);
        }
    }

    void handleRecallAccepted(long reference, byte[] payload, MessageRecall recall) {
        if (payload == null || payload.length != 17) return;
        var data = java.nio.ByteBuffer.wrap(payload);
        long cookie = data.getLong();
        var pending = outgoingMessages.get(cookie);
        long id = data.getLong();
        int queued = data.get() & 255;
        if (id == 0 || queued > 1) return;
        var group = groupPending.get(cookie);
        if (group != null) {
            if (group.reference() == reference && queued == 0 && groupPending.remove(cookie, group)) {
                recall.acceptedGroup(group.scope(), group.group(), group.text(), id, group.timestamp());
            }
            return;
        }
        if (pending == null || pending.channel() != 1 || pending.reference() != reference) return;
        recall.accepted(pending.message(), id);
        finishOutgoing(pending, ChatMessage.Delivery.ACCEPTED);
    }

    void handleMessageAck(long reference, byte[] payload) {
        if (payload == null || payload.length < 11) return;
        int length = getByte(payload, 10);
        if (length == 0 || 11 + length > payload.length) return;
        Outgoing pending = outgoingMessages.get(java.nio.ByteBuffer.wrap(payload).getLong());
        if (pending == null || getWord(payload, 8) != pending.channel()
                || !pending.message().getContactUin().equals(
                new String(payload, 11, length, StandardCharsets.ISO_8859_1))) return;
        if (reference != pending.reference() && reference != 0) return;
        if (pending.channel() == 1) {
            finishOutgoing(pending, ChatMessage.Delivery.ACCEPTED);
        } else {
            synchronized (pending) {
                if (outgoingMessages.get(pending.cookie()) == pending) {
                    updateOutgoing(pending.scope(), pending.message(), ChatMessage.Delivery.ACCEPTED);
                }
            }
        }
    }

    boolean handleDeliveryReceipt(byte[] payload) {
        var receipt = RelayText.readReceipt(payload);
        if (receipt == null) return false;
        var pending = outgoingMessages.get(receipt.cookie());
        if (pending != null && pending.channel() == 2 && pending.message().getContactUin().equals(receipt.peer())) {
            finishOutgoing(pending, ChatMessage.Delivery.DELIVERED);
        }
        return true;
    }

    void abandonOutgoing() {
        for (Outgoing pending : outgoingMessages.values()) {
            synchronized (pending) {
                if (pending.message().getDelivery() == ChatMessage.Delivery.ACCEPTED) {
                    outgoingMessages.remove(pending.cookie(), pending);
                } else finishOutgoing(pending, ChatMessage.Delivery.UNKNOWN);
            }
        }
    }


    void reject(long reference) {
        for (Outgoing pending : outgoingMessages.values()) {
            if (pending.reference() == reference) {
                finishOutgoing(pending, ChatMessage.Delivery.FAILED);
                return;
            }
        }
    }
}
