package org.jimm.legacy.transport;

import org.jimm.legacy.LegacyTrace;
import org.jimm.legacy.protocol.Packet;
import org.jimm.legacy.protocol.ProtocolException;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

public class FlapSocketTransport {
    private Socket socket;
    private InputStream input;
    private OutputStream output;

    public void connect(String host, int port, int timeoutMs) throws IOException {
        LegacyTrace.log("TRANSPORT", "connect(" + host + ":" + port + ", timeoutMs=" + timeoutMs + ")");
        close();
        socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), timeoutMs);
        socket.setTcpNoDelay(true);
        input = socket.getInputStream();
        output = socket.getOutputStream();
    }

    public boolean isConnected() {
        return socket != null && socket.isConnected() && !socket.isClosed();
    }

    public void sendPacket(Packet packet) throws IOException {
        ensureConnected();
        byte[] payload = packet.toByteArray();
        int channel = payload.length > 1 ? (payload[1] & 0xFF) : -1;
        int bodyLen = payload.length - 6;
        LegacyTrace.log("TRANSPORT", "sendPacket len=" + payload.length + ", ch=" + channel);
        
        // Log hex dump for any non-trivial packet on channel 1 (CONNECT channel)
        if (channel == 1 && payload.length >= 10) {
            StringBuilder hexDump = new StringBuilder("HEX:");
            for (byte b : payload) {
                hexDump.append(String.format("%02X", b & 0xFF));
            }
            LegacyTrace.log("TRANSPORT", hexDump.toString());
            
            if (bodyLen >= 4) {
                // Log structure
                int version = ((payload[6] & 0xFF) << 24) | ((payload[7] & 0xFF) << 16) 
                           | ((payload[8] & 0xFF) << 8) | (payload[9] & 0xFF);
                LegacyTrace.log("TRANSPORT", "STRUCT: version=0x" + String.format("%08X", version));
                
                // Log TLVs
                int offset = 10;
                int end = payload.length;
                int tlvCount = 0;
                while (offset + 4 <= end) {
                    int tlvType = ((payload[offset] & 0xFF) << 8) | (payload[offset+1] & 0xFF);
                    int tlvLen = ((payload[offset+2] & 0xFF) << 8) | (payload[offset+3] & 0xFF);
                    
                    if (offset + 4 + tlvLen > end) break;
                    
                    StringBuilder tlvHex = new StringBuilder();
                    for (int i = 0; i < tlvLen && i < 20; i++) {
                        tlvHex.append(String.format("%02X", payload[offset+4+i] & 0xFF));
                    }
                    if (tlvLen > 20) tlvHex.append("...");
                    
                    LegacyTrace.log("TRANSPORT", "  TLV#" + (tlvCount++) + " type=0x" + 
                            String.format("%04X", tlvType) + " len=" + tlvLen + " hex=" + tlvHex);
                    offset += 4 + tlvLen;
                }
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

    public void close() throws IOException {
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
