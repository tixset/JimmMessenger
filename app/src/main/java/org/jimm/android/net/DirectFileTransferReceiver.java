package org.jimm.android.net;

import org.jimm.android.logging.AppLogger;

import java.io.File;
import java.io.FileOutputStream;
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
        void onFileReceived(String fromUin, String fileName, File savedFile, int bytesReceived);
        void onReceiveError(String error);
    }

    private final File targetDir;
    private final Listener listener;

    private volatile boolean running;
    private ServerSocket serverSocket;
    private Thread serverThread;

    DirectFileTransferReceiver(File targetDir, Listener listener) {
        this.targetDir = targetDir;
        this.listener = listener;
    }

    synchronized int start() throws IOException {
        if (running && serverSocket != null) {
            return serverSocket.getLocalPort();
        }
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw new IOException("Cannot create target dir: " + targetDir.getAbsolutePath());
        }
        serverSocket = new ServerSocket(0);
        running = true;
        serverThread = new Thread(this::acceptLoop, "dc-receiver");
        serverThread.start();
        return serverSocket.getLocalPort();
    }

    synchronized void stop() {
        running = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
                AppLogger.logWarn("FILE", "Failed to close direct receiver socket", ignored);
            }
            serverSocket = null;
        }
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = serverSocket.accept();
                handleIncoming(socket);
            } catch (IOException ex) {
                if (running && listener != null) {
                    AppLogger.logError("FILE", "Receiver socket error", ex);
                    listener.onReceiveError("Receiver socket error: " + ex.getMessage());
                }
            }
        }
    }

    private void handleIncoming(Socket socket) {
        try (Socket s = socket;
             InputStream in = s.getInputStream();
             OutputStream out = s.getOutputStream()) {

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
            if (totalSize < 0) totalSize = 0;

            // 3. Read file-start (we now know filename) — before ACKing, ask user
            byte[] startFt = readFrame(in);
            if (startFt.length < 8 || getByte(startFt, 0) != 0x02) {
                throw new IOException("Unexpected file-start packet");
            }
            int nameLen = getByte(startFt, 2);
            if (nameLen <= 0 || 4 + nameLen > startFt.length) nameLen = 1;
            String fileName = new String(startFt, 4, Math.max(0, nameLen - 1)).trim();
            if (fileName.isEmpty()) fileName = "received.bin";

            // 4. Ask user accept/reject
            PendingFileOffer offer = null;
            if (listener != null) {
                offer = listener.onFileOffer(fromUin, fileName, totalSize);
            }
            boolean proceed = true;
            if (offer != null) {
                try {
                    proceed = offer.waitForDecision();
                } catch (InterruptedException e) {
                    AppLogger.logWarn("FILE", "Interrupted while waiting for incoming file decision", e);
                    Thread.currentThread().interrupt();
                    proceed = false;
                }
            }
            if (!proceed) {
                // send reject — close socket without sending ACKs
                return;
            }

            // 5. Send ACKs to start the transfer
            writeFrame(out, new byte[]{0x01});

            byte[] startAck = new byte[14];
            startAck[0] = 0x03;
            startAck[13] = 0x01;
            writeFrame(out, startAck);

            // 6. Receive file data with progress and cancel support
            File outFile = uniqueFile(new File(targetDir, sanitize(fileName)));
            int written = 0;
            final PendingFileOffer finalOffer = offer;
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                while (written < totalSize) {
                    if (finalOffer != null && finalOffer.isCancelled()) {
                        break;
                    }
                    byte[] chunk = readFrame(in);
                    if (chunk.length < 1 || getByte(chunk, 0) != 0x06) {
                        break;
                    }
                    int payloadLen = chunk.length - 1;
                    int remains = totalSize - written;
                    int toWrite = Math.min(payloadLen, remains);
                    if (toWrite > 0) {
                        fos.write(chunk, 1, toWrite);
                        written += toWrite;
                        if (finalOffer != null) {
                            finalOffer.reportProgress(written, totalSize);
                        }
                    }
                    if (payloadLen <= 0) break;
                }
                fos.flush();
            }

            if (finalOffer == null || !finalOffer.isCancelled()) {
                if (listener != null) {
                    listener.onFileReceived(fromUin, fileName, outFile, written);
                }
            } else {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
            }
        } catch (IOException ex) {
            AppLogger.logError("FILE", "Direct receive failed", ex);
            if (listener != null) {
                listener.onReceiveError("Direct receive failed: " + ex.getMessage());
            }
        }
    }

    private static File uniqueFile(File base) {
        if (!base.exists()) {
            return base;
        }
        String name = base.getName();
        String stem = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            stem = name.substring(0, dot);
            ext = name.substring(dot);
        }
        int i = 1;
        while (true) {
            File next = new File(base.getParentFile(), stem + "_" + i + ext);
            if (!next.exists()) {
                return next;
            }
            i++;
        }
    }

    private static String sanitize(String name) {
        if (name == null || name.trim().isEmpty()) {
            return "received.bin";
        }
        return name.replaceAll("[\\\\/:*?\"<>|]", "_");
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
