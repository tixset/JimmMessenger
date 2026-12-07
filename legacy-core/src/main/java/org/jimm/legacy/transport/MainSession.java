package org.jimm.legacy.transport;

import org.jimm.legacy.LegacyTrace;
import org.jimm.legacy.protocol.DisconnectPacket;
import org.jimm.legacy.protocol.Packet;
import org.jimm.legacy.protocol.ProtocolException;
import org.jimm.legacy.protocol.ConnectPacket;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainSession {
    private final LegacyIcqSession session;
    private final PacketDispatcher dispatcher = new PacketDispatcher();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread readerThread;

    public MainSession() {
        this.session = new LegacyIcqSession();
    }

    public MainSession(LegacyIcqSession session) {
        this.session = session;
    }

    public LegacyIcqSession getSession() {
        return session;
    }

    public PacketDispatcher getDispatcher() {
        return dispatcher;
    }

    public void connect(String host, int port, int timeoutMs) throws IOException {
        session.connect(host, port, timeoutMs);
        session.clearReadTimeout();
        startReader();
    }

    public void connectWithCookie(String host, int port, int timeoutMs, byte[] cookie) throws IOException, ProtocolException {
        session.connect(host, port, timeoutMs);
        Packet hello = session.readPacket();
        if (!(hello instanceof ConnectPacket)) {
            throw new ProtocolException(301, 1, "Expected hello ConnectPacket on main session");
        }
        session.connectWithCookie(cookie);
        session.clearReadTimeout();
        startReader();
    }

    public void connectWithCookieNoReader(String host, int port, int timeoutMs, byte[] cookie) throws IOException, ProtocolException {
        session.connect(host, port, timeoutMs);
        Packet hello = session.readPacket();
        if (!(hello instanceof ConnectPacket)) {
            throw new ProtocolException(301, 1, "Expected hello ConnectPacket on main session");
        }
        session.connectWithCookie(cookie);
    }

    public void startReaderLoop() throws IOException {
        session.clearReadTimeout();
        startReader();
    }

    public boolean isConnected() {
        return session.isConnected();
    }

    public void disconnect() throws IOException {
        IOException closeError = null;
        running.set(false);
        // Close socket first to unblock readPacket() immediately.
        try {
            session.close();
        } catch (IOException ex) {
            LegacyTrace.logError("MAIN", "Failed to close session during disconnect", ex);
            closeError = ex;
        }
        stopReader();
        if (closeError != null) {
            throw closeError;
        }
    }

    private void startReader() {
        if (running.getAndSet(true)) {
            return;
        }
        readerThread = new Thread(() -> {
            try {
                while (running.get() && session.isConnected()) {
                    try {
                        Packet packet = session.readPacket();
                        if (packet instanceof DisconnectPacket disconnect) {
                            signalDisconnect(disconnect);
                            return;
                        }
                        dispatcher.dispatch(packet);
                    } catch (ProtocolException ex) {
                        LegacyTrace.logError("MAIN", "Protocol error in reader loop", ex);
                    }
                }
            } catch (IOException ex) {
                if (running.get()) {
                    LegacyTrace.logError("MAIN", "Reader loop stopped due to I/O error", ex);
                    signalDisconnect(new DisconnectPacket(0, ex.getClass().getSimpleName() + ": " + ex.getMessage()));
                }
            }
        });
        readerThread.setName("IcqPacketReader");
        readerThread.start();
    }

    private void signalDisconnect(DisconnectPacket disconnect) {
        if (!running.getAndSet(false)) return;
        try {
            session.close();
        } catch (IOException ex) {
            LegacyTrace.logError("MAIN", "Failed to close lost session", ex);
        }
        try {
            dispatcher.dispatch(disconnect);
        } catch (ProtocolException ex) {
            LegacyTrace.logError("MAIN", "Failed to dispatch disconnect", ex);
        }
    }

    private void stopReader() {
        running.set(false);
        if (readerThread != null && readerThread != Thread.currentThread()) {
            try {
                readerThread.join(5000);
            } catch (InterruptedException ex) {
                LegacyTrace.logError("MAIN", "Interrupted while waiting for reader thread", ex);
                Thread.currentThread().interrupt();
            }
        }
    }

    public void sendPacket(Packet packet) throws IOException {
        try {
            session.sendPacket(packet);
        } catch (IOException ex) {
            signalDisconnect(new DisconnectPacket(0, "Write failed: " + ex.getMessage()));
            throw ex;
        }
    }
}
