package org.jimm.legacy.transport;

import org.jimm.legacy.LegacyTrace;
import org.jimm.legacy.protocol.Packet;
import org.jimm.legacy.protocol.ProtocolException;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Proxy;
import java.net.Socket;

public class FlapSocketTransport {
    private final ProxyTunnel proxy;
    private final boolean oscarTls;
    private volatile Socket socket;

    public java.net.InetAddress getLocalAddress() {
        Socket current = socket;
        return current == null ? null : current.getLocalAddress();
    }

    private InputStream input;
    private OutputStream output;

    public FlapSocketTransport() {
        this(ProxyTunnel.DIRECT);
    }

    public FlapSocketTransport(ProxyTunnel proxy) {
        this(proxy, false);
    }

    public FlapSocketTransport(ProxyTunnel proxy, boolean oscarTls) {
        this.proxy = proxy;
        this.oscarTls = oscarTls;
    }

    public static final class NonTlsResponseException extends javax.net.ssl.SSLException {
        NonTlsResponseException(javax.net.ssl.SSLException cause) {
            super("Server responded without a recognizable TLS record", cause);
        }
    }

    public void connect(String host, int port, int timeoutMs) throws IOException {
        LegacyTrace.log("TRANSPORT", "connect(" + host + ":" + port + ", timeoutMs=" + timeoutMs + ")");
        Socket raw;
        synchronized (this) {
            close();
            raw = new Socket(Proxy.NO_PROXY);
            socket = raw;
        }
        try {
            Socket tunnel = proxy.open(raw, host, port, timeoutMs);
            if (oscarTls) {
                var factory = (javax.net.ssl.SSLSocketFactory) javax.net.ssl.SSLSocketFactory.getDefault();
                var tls = (javax.net.ssl.SSLSocket) factory.createSocket(tunnel, host, port, true);
                var parameters = tls.getSSLParameters();
                parameters.setEndpointIdentificationAlgorithm("HTTPS");
                tls.setSSLParameters(parameters);
                tls.setSoTimeout(timeoutMs);
                try {
                    tls.startHandshake();
                } catch (javax.net.ssl.SSLException error) {
                    String detail = String.valueOf(error.getMessage()).toLowerCase(java.util.Locale.ROOT);
                    if (detail.contains("unrecognized ssl message") || detail.contains("wrong_version_number")
                            || detail.contains("wrong version number") || detail.contains("not an ssl/tls record")
                            || detail.contains("unable to parse tls packet header")) {
                        throw new NonTlsResponseException(error);
                    }
                    throw error;
                }
                tunnel = tls;
            }
            synchronized (this) {
                if (socket != raw || raw.isClosed()) {
                    throw new IOException("Connection cancelled");
                }
                tunnel.setTcpNoDelay(true);
                tunnel.setKeepAlive(true);
                tunnel.setSoTimeout(timeoutMs);
                input = tunnel.getInputStream();
                output = tunnel.getOutputStream();
                socket = tunnel;
            }
        } catch (IOException ex) {
            try {
                raw.close();
            } catch (IOException closeError) {
                ex.addSuppressed(closeError);
            }
            throw ex;
        }
    }

    public void clearReadTimeout() throws IOException {
        Socket current = socket;
        if (current != null) current.setSoTimeout(0);
    }

    public boolean isConnected() {
        Socket current = socket;
        return current != null && current.isConnected() && !current.isClosed();
    }

    public void sendPacket(Packet packet) throws IOException {
        ensureConnected();
        byte[] payload = packet.toByteArray();
        int channel = payload.length > 1 ? (payload[1] & 0xFF) : -1;
        LegacyTrace.log("TRANSPORT", "sendPacket len=" + payload.length + ", ch=" + channel);

        if (channel == 1) {
            // Sign-on TLV values can contain passwords and session cookies.
            int offset = 10; // FLAP header and sign-on version
            while (offset + 4 <= payload.length) {
                int type = ((payload[offset] & 0xFF) << 8) | (payload[offset + 1] & 0xFF);
                int length = ((payload[offset + 2] & 0xFF) << 8) | (payload[offset + 3] & 0xFF);
                if (length > payload.length - offset - 4) {
                    break;
                }
                LegacyTrace.log("TRANSPORT", String.format("  TLV type=0x%04X len=%d", type, length));
                offset += 4 + length;
            }
        }

        output.write(payload);
        output.flush();
    }

    public Packet readPacket() throws IOException, ProtocolException {
        ensureConnected();
        DataInputStream dis = new DataInputStream(input);

        int marker = dis.read();
        if (marker < 0) {
            LegacyTrace.log("TRANSPORT", "readPacket EOF before FLAP marker");
            throw new EOFException("Connection closed while reading FLAP marker");
        }
        byte[] headerTail = new byte[5];
        dis.readFully(headerTail);

        int len = ((headerTail[3] & 0xFF) << 8) | (headerTail[4] & 0xFF);
        LegacyTrace.log("TRANSPORT", "read FLAP marker=" + marker + ", ch=" + (headerTail[0] & 0xFF) + ", len=" + len);
        byte[] body = new byte[len];
        dis.readFully(body);

        byte[] packetBytes = new byte[6 + len];
        packetBytes[0] = (byte) marker;
        System.arraycopy(headerTail, 0, packetBytes, 1, 5);
        System.arraycopy(body, 0, packetBytes, 6, len);

        Packet parsed = Packet.parse(packetBytes);
        LegacyTrace.log("TRANSPORT", "packet parsed: " + parsed.getClass().getSimpleName());
        return parsed;
    }

    public synchronized void close() throws IOException {
        LegacyTrace.log("TRANSPORT", "close() called");
        IOException first = null;
        if (input != null) {
            try {
                input.close();
            } catch (IOException e) {
                LegacyTrace.logError("TRANSPORT", "Failed to close input stream", e);
                first = e;
            }
        }
        if (output != null) {
            try {
                output.close();
            } catch (IOException e) {
                LegacyTrace.logError("TRANSPORT", "Failed to close output stream", e);
                if (first == null) {
                    first = e;
                }
            }
        }
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException e) {
                LegacyTrace.logError("TRANSPORT", "Failed to close socket", e);
                if (first == null) {
                    first = e;
                }
            }
        }
        input = null;
        output = null;
        socket = null;
        if (first != null) {
            throw first;
        }
    }

    private void ensureConnected() throws IOException {
        if (!isConnected() || input == null || output == null) {
            throw new IOException("Socket transport is not connected");
        }
    }
}
