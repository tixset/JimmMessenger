package org.jimm.android.net;

import android.content.Context;

import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.Contact;
import org.jimm.android.state.AppState;
import org.jimm.android.state.ConnectionState;

import java.io.File;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class FileTransferCoordinator {
    record SessionEndpoint(String account, InetAddress address) {}

    interface SessionAccess {
        SessionEndpoint endpoint(long attempt) throws IOException;
        long nextReference(long attempt) throws IOException;
        void send(long attempt, long reference, byte[] payload) throws IOException;
    }

    interface OfferEvents {
        void publish(String account, PendingFileOffer offer);
        void received(long attempt, String peer, String name, int size);
        void finished(PendingFileOffer offer);
    }

    private final Context appContext;
    private final SessionAccess session;
    private final OfferEvents events;
    private final java.security.SecureRandom random = new java.security.SecureRandom();
    private DirectFileTransferReceiver directFileTransferReceiver;
    private int localDcPort;
    private int localDcCookie;

    FileTransferCoordinator(Context context, SessionAccess session, OfferEvents events) {
        appContext = context;
        this.session = session;
        this.events = events;
    }

    void sessionClosed(String account) {
        for (FileRendezvous transfer : fileRendezvous.values()) transfer.reject("Connection closed");
        FileTransfers.cancelOutgoing(account);
        stopLegacyReceiver();
    }

    boolean handleServerError(long reference, byte[] payload) {
        for (FileRendezvous transfer : fileRendezvous.values()) {
            if (transfer.listener == null || transfer.reference == 0 || transfer.reference != reference) continue;
            String detail = payload != null && payload.length >= 2
                    ? String.format(java.util.Locale.ROOT, " (0x%04X)", Short.toUnsignedInt(ByteBuffer.wrap(payload).getShort()))
                    : "";
            transfer.reject("Server rejected the file offer" + detail);
            return true;
        }
        return false;
    }

    byte[] legacyConnectionInfo(InetAddress address) {
        if (localDcPort <= 0) return null;
        ByteBuffer data = ByteBuffer.allocate(37);
        if (address instanceof Inet4Address) data.put(address.getAddress());
        data.position(4);
        data.putInt(localDcPort).put((byte) 4).putShort((short) 8).putInt(localDcCookie);
        return data.array();
    }

    private static final class FileRendezvous {
        final String peer;
        final java.net.ServerSocket listener;
        final PendingFileOffer offer;
        volatile long reference;
        volatile String error;
        volatile java.net.Socket connection;
        volatile OscarFileTransfer.Proposal relayProposal;

        synchronized void proposeRelay(OscarFileTransfer.Proposal proposal) {
            if (connection != null || error != null
                    || (relayProposal != null && relayProposal.sequence() >= proposal.sequence())) return;
            relayProposal = proposal;
            if (listener != null && !listener.isClosed()) {
                try {
                    listener.close();
                } catch (IOException ignored) {
                    // The sending worker owns the listener.
                }
            }
            notifyAll();
        }

        synchronized void attach(java.net.Socket socket) throws IOException {
            connection = socket;
            if (error != null) throw new IOException(error);
        }

        synchronized OscarFileTransfer.Proposal waitForRelay(FileTransferTask task) throws IOException, InterruptedException {
            long deadline = android.os.SystemClock.elapsedRealtime() + 25_000;
            while (relayProposal == null && error == null) {
                task.checkCancelled();
                long remaining = deadline - android.os.SystemClock.elapsedRealtime();
                if (remaining <= 0) break;
                wait(Math.min(remaining, 250));
            }
            if (error != null) throw new IOException(error);
            task.checkCancelled();
            return relayProposal;
        }

        FileRendezvous(String peer, java.net.ServerSocket listener, PendingFileOffer offer) {
            this.peer = peer;
            this.listener = listener;
            this.offer = offer;
        }

        synchronized void reject(String reason) {
            error = reason;
            notifyAll();
            if (listener != null) {
                try {
                    listener.close();
                } catch (IOException ignored) {
                    // The sending worker also owns the listener.
                }
            }
            var socket = connection;
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                    // The sending worker also owns the socket.
                }
            }
            if (offer != null) offer.cancel();
        }
    }

    private final Map<Long, FileRendezvous> fileRendezvous = new ConcurrentHashMap<>();

    void send(Contact contact, android.net.Uri uri, FileTransferTask task, long attempt) throws IOException {
        var resolver = appContext.getContentResolver();
        String name = "file.bin";
        try (var row = resolver.query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (row != null && row.moveToFirst() && !row.isNull(0)) name = row.getString(0);
        }
        name = ReceivedDownload.sanitize(name);
        File cached = File.createTempFile("outgoing-", ".tmp", appContext.getCacheDir());
        try {
            int checksum = OscarFileTransfer.INITIAL_CHECKSUM;
            int size = 0;
            try (var source = resolver.openInputStream(uri);
                 var out = new java.io.FileOutputStream(cached)) {
                if (source == null) throw new IOException("Unable to open selected file");
                task.setSource(source);
                byte[] buffer = new byte[16384];
                for (int count; (count = source.read(buffer)) != -1;) {
                    task.checkCancelled();
                    if (count > Integer.MAX_VALUE - size) throw new IOException("File is too large");
                    out.write(buffer, 0, count);
                    checksum = OscarFileTransfer.checksum(checksum, size, buffer, count);
                    size += count;
                }
            }
            sendFileRendezvous(contact.getUin(), cached, name, size, checksum, task, attempt);
        } finally {
            task.clear();
            if (!cached.delete()) AppLogger.logWarn("FILE", "Could not remove outgoing temporary file");
        }
    }

    private void sendFileRendezvous(String peer, File file, String name, int size, int checksum,
                                    FileTransferTask task, long attempt) throws IOException {
        long cookie = random.nextLong();
        boolean completed = false;
        SessionEndpoint endpoint = session.endpoint(attempt);
        String account = endpoint.account();
        java.net.InetAddress address = endpoint.address();
        String relay = PreferenceManager.getDefaultSharedPreferences(appContext)
                .getString("net_file_relay", "").trim();
        try (var listener = new java.net.ServerSocket()) {
            FileRendezvous transfer = new FileRendezvous(peer, listener, null);
            fileRendezvous.put(cookie, transfer);
            try (var socket = openSendRoute(transfer, account, cookie, attempt, address, relay, name, size, task);
                 var source = new java.io.FileInputStream(file)) {
                transfer.attach(socket);
                task.setSocket(socket);
                task.setSource(source);
                socket.setSoTimeout(30_000);
                var in = new java.io.DataInputStream(socket.getInputStream());
                var out = socket.getOutputStream();
                out.write(OscarFileTransfer.header(name, size, checksum));
                out.flush();
                var ack = OscarFileTransfer.readHeader(in, OscarFileTransfer.ACK);
                if (ack.getLong(8) != cookie) throw new IOException("Incorrect file transfer cookie");
                task.report(0, size);
                OscarFileTransfer.copy(source, out, size, task);
                var done = OscarFileTransfer.readHeader(in, OscarFileTransfer.DONE);
                if (done.getLong(8) != cookie || done.getInt(60) != size) {
                    throw new IOException("Recipient did not confirm the whole file");
                }
                completed = true;
            } catch (IOException ex) {
                if (transfer.error != null) throw new IOException(transfer.error, ex);
                throw ex;
            } finally {
                if (fileRendezvous.remove(cookie, transfer) && transfer.reference != 0 && !completed && transfer.error == null) {
                    sendFileSignal(attempt, peer, cookie, OscarFileTransfer.CANCEL);
                }
            }
        }
        AppLogger.log("FILE", "Recipient confirmed the OFT2 transfer");
    }

    private java.net.Socket openSendRoute(FileRendezvous transfer, String account, long cookie, long attempt,
                                         java.net.InetAddress address, String relay, String name, int size,
                                         FileTransferTask task) throws IOException {
        IOException directFailure;
        try {
            if (!(address instanceof java.net.Inet4Address)) {
                throw new IOException("Direct file transfer requires a local IPv4 address");
            }
            task.setEndpoint(transfer.listener);
            transfer.listener.bind(new java.net.InetSocketAddress(address, 0));
            transfer.listener.setSoTimeout(relay.isEmpty() ? 75_000 : 12_000);
            sendFileProposal(transfer, attempt, cookie, address, transfer.listener.getLocalPort(), name, size, 1, false);
            return transfer.listener.accept();
        } catch (IOException ex) {
            directFailure = ex;
            transfer.listener.close();
        }
        task.checkCancelled();
        if (transfer.error != null) throw new IOException(transfer.error);
        var counter = transfer.relayProposal;
        if (counter != null) {
            if (counter.size() != size) throw new IOException("Relay proposal has a different file size");
            return joinFileRelay(counter, account, task);
        }
        if (relay.isEmpty()) throw directFailure;

        AppLogger.log("FILE", "Direct route unavailable; trying configured OSCAR relay");
        var socket = OscarFileRelay.connect(relay, task);
        try {
            transfer.attach(socket);
            var slot = OscarFileRelay.create(socket, account, cookie);
            sendFileProposal(transfer, attempt, cookie, slot.address(), slot.pin(), name, size,
                    transfer.reference == 0 ? 1 : 2, true);
            OscarFileRelay.ready(socket);
            return socket;
        } catch (IOException | RuntimeException ex) {
            socket.close();
            ex.addSuppressed(directFailure);
            throw ex;
        }
    }

    private java.net.Socket joinFileRelay(OscarFileTransfer.Proposal proposal, String account,
                                          FileTransferTask task) throws IOException {
        var socket = OscarFileRelay.connect(proposal.relayAddress().getHostAddress(), task);
        try {
            OscarFileRelay.join(socket, account, proposal.cookie(), proposal.port());
            return socket;
        } catch (IOException | RuntimeException ex) {
            socket.close();
            throw ex;
        }
    }

    private void sendFileProposal(FileRendezvous transfer, long attempt, long cookie,
                                  java.net.InetAddress address, int port, String name, int size,
                                  int sequence, boolean viaRelay) throws IOException {
        long reference = session.nextReference(attempt);
        transfer.reference = reference;
        session.send(attempt, reference, OscarFileTransfer.message(transfer.peer, cookie, OscarFileTransfer.OFFER,
                address.getAddress(), port, name, size, sequence, viaRelay));
    }

    private void sendFileSignal(long attempt, String peer, long cookie, int action) {
        if (!ConnectionState.isCurrent(attempt)) return;
        try {
            session.send(attempt, 0x0006, OscarFileTransfer.message(peer, cookie, action, null, 0, "", 0));
        } catch (IOException ex) {
            AppLogger.logWarn("FILE", "Could not send file transfer response", ex);
        }
    }

    void handleIncoming(String account, long attempt, String peer, byte[] outerCookie, byte[] payload) {
        if (!ConnectionState.isCurrent(attempt)) return;
        var data = java.nio.ByteBuffer.wrap(payload);
        int action = Short.toUnsignedInt(data.getShort());
        long cookie = data.getLong();
        if (cookie != java.nio.ByteBuffer.wrap(outerCookie).getLong()) return;
        if (action == OscarFileTransfer.CANCEL) {
            FileRendezvous transfer = fileRendezvous.get(cookie);
            if (transfer != null && transfer.peer.equals(peer)) transfer.reject("Recipient declined or cancelled the transfer");
            return;
        }
        if (action != OscarFileTransfer.OFFER) return;
        data.position(26);
        try {
            var proposal = OscarFileTransfer.readProposal(data, cookie);
            FileRendezvous existing = fileRendezvous.get(cookie);
            if (existing != null) {
                if (existing.peer.equals(peer) && proposal.relayed()
                        && (existing.offer == null || proposal.size() == existing.offer.getTotalSize())) {
                    existing.proposeRelay(proposal);
                }
                return;
            }
            String filename = ReceivedDownload.sanitize(proposal.name());
            PendingFileOffer offer = new PendingFileOffer(java.util.UUID.randomUUID().toString(), peer, filename, proposal.size());
            var transfer = new FileRendezvous(peer, null, offer);
            if (fileRendezvous.putIfAbsent(cookie, transfer) != null) return;
            events.publish(account, offer);
            new Thread(() -> receiveFileRendezvous(proposal, transfer, account, attempt), "oft-receive").start();
        } catch (IOException ex) {
            AppLogger.logWarn("FILE", ex.getMessage());
            new Thread(() -> sendFileSignal(attempt, peer, cookie, OscarFileTransfer.CANCEL), "oft-decline").start();
        }
    }

    private void receiveFileRendezvous(OscarFileTransfer.Proposal proposal, FileRendezvous transfer, String account, long attempt) {
        PendingFileOffer offer = transfer.offer;
        int size = proposal.size();
        String result = "File transfer interrupted";
        boolean saved = false;
        var task = new FileTransferTask(offer::reportProgress);
        offer.setCancelAction(task::cancel);
        try {
            if (!offer.waitForDecision()) {
                result = offer.timedOut() ? "File offer expired" : "File declined";
                return;
            }
            if (!ConnectionState.isCurrent(attempt)) throw new IOException("The connection changed");
            try (var socket = openReceiveRoute(proposal, transfer, account, task)) {
                transfer.attach(socket);
                sendFileSignal(attempt, transfer.peer, proposal.cookie(), OscarFileTransfer.ACCEPT);
                socket.setSoTimeout(30_000);
                var in = new java.io.DataInputStream(socket.getInputStream());
                var out = socket.getOutputStream();
                var header = OscarFileTransfer.readHeader(in, OscarFileTransfer.PROMPT);
                if (header.getInt(32) != size || header.getShort(20) != 1
                        || header.getShort(16) != 0 || header.getShort(18) != 0
                        || (header.getLong(8) != 0 && header.getLong(8) != proposal.cookie())) {
                    throw new IOException("File header differs from the accepted offer");
                }
                try (var download = ReceivedDownload.create(appContext, offer.getFileName())) {
                    OscarFileTransfer.reply(out, header, OscarFileTransfer.ACK, proposal.cookie(), 0, 0);
                    int checksum;
                    try (var destination = download.open()) {
                        checksum = OscarFileTransfer.copy(in, destination, size, task);
                    }
                    if (checksum != header.getInt(40)) throw new IOException("File checksum differs from the offer");
                    task.checkCancelled();
                    download.publish();
                    saved = true;
                    result = "Saved to " + download.path();
                    events.received(attempt, transfer.peer, download.path(), size);
                    OscarFileTransfer.reply(out, header, OscarFileTransfer.DONE, proposal.cookie(), size, checksum);
                }
            }
        } catch (IOException | RuntimeException ex) {
            if (!saved) result = FileTransferTask.describe(ex);
            if (!offer.isCancelled()) AppLogger.logWarn("FILE", "OFT2 receive ended", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            task.clear();
            fileRendezvous.remove(proposal.cookie(), transfer);
            if (!saved && transfer.error == null) {
                sendFileSignal(attempt, transfer.peer, proposal.cookie(), OscarFileTransfer.CANCEL);
            }
            offer.finish(saved ? result : transfer.error != null ? transfer.error
                    : offer.isCancelled() ? "File transfer cancelled" : result);
            events.finished(offer);
        }
    }

    private java.net.Socket openReceiveRoute(OscarFileTransfer.Proposal proposal, FileRendezvous transfer,
                                             String account, FileTransferTask task) throws IOException, InterruptedException {
        var alternate = transfer.relayProposal;
        if (alternate != null) return joinFileRelay(alternate, account, task);
        if (proposal.relayed()) return joinFileRelay(proposal, account, task);
        try {
            return connectForFile(proposal, task);
        } catch (IOException failure) {
            task.checkCancelled();
            alternate = transfer.waitForRelay(task);
            if (alternate == null) throw failure;
            return joinFileRelay(alternate, account, task);
        }
    }

    private java.net.Socket connectForFile(OscarFileTransfer.Proposal proposal, FileTransferTask task) throws IOException {
        IOException failure = new IOException("No reachable address in the file offer");
        for (var address : proposal.addresses()) {
            var socket = new java.net.Socket();
            try {
                task.setSocket(socket);
                socket.connect(new java.net.InetSocketAddress(address, proposal.port()), 5_000);
                return socket;
            } catch (IOException ex) {
                socket.close();
                task.checkCancelled();
                failure = ex;
            }
        }
        throw failure;
    }

    void startLegacyReceiver(String receiverAccount, long receiverAttempt) {
        stopLegacyReceiver();
        try {
            localDcCookie = random.nextInt();
            directFileTransferReceiver = new DirectFileTransferReceiver(appContext, new DirectFileTransferReceiver.Listener() {
                @Override
                public PendingFileOffer onFileOffer(String fromUin, String fileName, int totalSize) {
                    if (!ConnectionState.isCurrent(receiverAttempt) || AppState.get(appContext).isIgnored(fromUin)) return null;
                    String offerId = java.util.UUID.randomUUID().toString();
                    PendingFileOffer offer = new PendingFileOffer(offerId, fromUin, fileName, totalSize);
                    events.publish(receiverAccount, offer);
                    return offer;
                }

                @Override
                public void onFileReceived(String fromUin, String fileName, int bytesReceived) {
                    events.received(receiverAttempt, fromUin, fileName, bytesReceived);
                }

                @Override
                public void onOfferFinished(PendingFileOffer offer) {
                    events.finished(offer);
                }

                @Override
                public void onReceiveError(String error) {
                    AppLogger.log("FILE", error);
                }
            });
            localDcPort = directFileTransferReceiver.start();
            AppLogger.log("FILE", "Direct receiver started on port " + localDcPort);
        } catch (IOException ex) {
            localDcPort = 0;
            directFileTransferReceiver = null;
            AppLogger.logError("FILE", "Direct receiver start failed", ex);
        }
    }

    void stopLegacyReceiver() {
        if (directFileTransferReceiver != null) {
            directFileTransferReceiver.stop();
            directFileTransferReceiver = null;
        }
        localDcPort = 0;
    }

}
