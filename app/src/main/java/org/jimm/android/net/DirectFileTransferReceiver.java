package org.jimm.android.net;

import org.jimm.android.logging.AppLogger;

import android.content.Context;

import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;

final class DirectFileTransferReceiver {
    interface Listener {
        /**
         * Called before accepting an incoming file.
         * Implementations must return a {@link PendingFileOffer} and eventually call
         * {@link PendingFileOffer#accept()}, {@link PendingFileOffer#reject()}, or
         * {@link PendingFileOffer#cancel()} on it (or the transfer will time out in 60 s).
         */
        PendingFileOffer onFileOffer(String fromUin, String fileName, int totalSize);
        void onFileReceived(PendingFileOffer offer, String fileName, int bytesReceived, android.net.Uri document);
        void onReceiveError(String error);
        void onOfferFinished(PendingFileOffer offer);
    }

    private final Context context;
    private final Listener listener;

    private volatile boolean running;
    private ServerSocket serverSocket;
    private Thread serverThread;
    private Socket activeSocket;

    DirectFileTransferReceiver(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
    }

    synchronized int start() throws IOException {
        if (running && serverSocket != null) {
            return serverSocket.getLocalPort();
        }
        ServerSocket bound = new ServerSocket(0);
        serverSocket = bound;
        running = true;
        serverThread = new Thread(() -> acceptLoop(bound), "dc-receiver");
        serverThread.start();
        return serverSocket.getLocalPort();
    }

    synchronized void stop() {
        running = false;
        if (serverThread != null) serverThread.interrupt();
        if (activeSocket != null) {
            try {
                activeSocket.close();
            } catch (IOException ex) {
                AppLogger.logWarn("FILE", "Failed to close incoming transfer socket", ex);
            }
        }
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
                AppLogger.logWarn("FILE", "Failed to close direct receiver socket", ignored);
            }
            serverSocket = null;
        }
    }

    private void acceptLoop(ServerSocket bound) {
        while (running) {
            try {
                try (Socket socket = bound.accept()) {
                    synchronized (this) {
                        if (!running) return;
                        activeSocket = socket;
                    }
                    try {
                        handleIncoming(socket);
                    } finally {
                        synchronized (this) { activeSocket = null; }
                    }
                }
            } catch (IOException ex) {
                if (running && listener != null) {
                    AppLogger.logError("FILE", "Receiver socket error", ex);
                    listener.onReceiveError("Receiver socket error: " + ex.getMessage());
                }
            }
        }
    }

    private void handleIncoming(Socket socket) {
        PendingFileOffer offer = null;
        String outcome = "File transfer interrupted";
        try (Socket s = socket;
             InputStream in = s.getInputStream();
             OutputStream out = s.getOutputStream()) {

            s.setSoTimeout(30_000);
            // 1. DC init handshake
            byte[] init = readFrame(in);
            if (init.length < 21 || getByte(init, 0) != 0xFF) {
                throw new IOException("Unexpected DC init packet");
            }
            String fromUin = String.valueOf(getDwordLE(init, 17) & 0xFFFFFFFFL);
            writeFrame(out, dword(0x01000000));

            byte[] peerAck = readFrame(in);
            if (peerAck.length < 4 || getDword(peerAck, 0) != 0x01000000) {
                throw new IOException("Expected peer ACK");
            }

            // 2. Read file-init (we now know size)
            byte[] initFt = readFrame(in);
            if (initFt.length < 13 || getByte(initFt, 0) != 0x00) {
                throw new IOException("Unexpected file-init packet");
            }
            int totalSize = getDwordLE(initFt, 9);
            if (totalSize < 0 || getDwordLE(initFt, 5) != 1) {
                throw new IOException("Unsupported file size or file count");
            }
            writeFrame(out, new byte[]{0x01});

            byte[] startFt = readFrame(in);
            if (startFt.length < 8 || getByte(startFt, 0) != 0x02) {
                throw new IOException("Unexpected file-start packet");
            }
            int nameLen = getByte(startFt, 2);
            if (nameLen <= 0 || 4 + nameLen > startFt.length) {
                throw new IOException("Invalid filename length");
            }
            String fileName = ReceivedDownload.sanitize(new String(startFt, 4, nameLen - 1, StandardCharsets.UTF_8));

            offer = listener.onFileOffer(fromUin, fileName, totalSize);
            if (offer == null) return;
            offer.setCancelAction(() -> {
                try {
                    socket.close();
                } catch (IOException ex) {
                    AppLogger.logWarn("FILE", "Could not close cancelled transfer", ex);
                }
            });
            if (!offer.waitForDecision()) {
                outcome = offer.timedOut() ? "File offer expired" : "File declined";
                return;
            }

            try (ReceivedDownload download = ReceivedDownload.create(context, fileName)) {
                int written = 0;
                try (OutputStream destination = download.open()) {
                    byte[] startAck = new byte[14];
                    startAck[0] = 0x03;
                    startAck[13] = 0x01;
                    writeFrame(out, startAck);
                    while (written < totalSize) {
                        if (offer.isCancelled()) return;
                        byte[] chunk = readFrame(in);
                        int size = chunk.length - 1;
                        if (size <= 0 || size > totalSize - written || getByte(chunk, 0) != 0x06) {
                            throw new IOException("Invalid file data frame");
                        }
                        destination.write(chunk, 1, size);
                        written += size;
                        offer.reportProgress(written, totalSize);
                    }
                }
                if (offer.isCancelled() || !running) return;
                download.publish();
                outcome = "Saved to " + download.path();
                listener.onFileReceived(offer, download.path(), written, download.reference());
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException ex) {
            outcome = FileTransferTask.describe(ex);
            if (running && (offer == null || !offer.isCancelled())) {
                AppLogger.logError("FILE", "Direct receive failed", ex);
                listener.onReceiveError("Direct receive failed: " + ex.getMessage());
            }
        } finally {
            if (offer != null) {
                offer.finish(offer.isCancelled() ? "File transfer cancelled" : outcome);
                listener.onOfferFinished(offer);
            }
        }
    }

    private static byte[] readFrame(InputStream in) throws IOException {
        int l0 = in.read();
        int l1 = in.read();
        if (l0 < 0 || l1 < 0) {
            throw new IOException("Socket closed while reading frame header");
        }
        int len = (l0 & 0xFF) | ((l1 & 0xFF) << 8);
        byte[] out = new byte[len];
        int off = 0;
        while (off < len) {
            int read = in.read(out, off, len - off);
            if (read < 0) {
                throw new IOException("Socket closed while reading frame payload");
            }
            off += read;
        }
        return out;
    }

    private static void writeFrame(OutputStream out, byte[] payload) throws IOException {
        int len = payload == null ? 0 : payload.length;
        out.write(len & 0xFF);
        out.write((len >>> 8) & 0xFF);
        if (len > 0) {
            out.write(payload);
        }
        out.flush();
    }

    private static int getByte(byte[] b, int o) {
        return b[o] & 0xFF;
    }

    private static int getDword(byte[] b, int o) {
        return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
    }

    private static int getDwordLE(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }

    private static byte[] dword(int val) {
        byte[] out = new byte[4];
        out[0] = (byte) ((val >>> 24) & 0xFF);
        out[1] = (byte) ((val >>> 16) & 0xFF);
        out[2] = (byte) ((val >>> 8) & 0xFF);
        out[3] = (byte) (val & 0xFF);
        return out;
    }
}
