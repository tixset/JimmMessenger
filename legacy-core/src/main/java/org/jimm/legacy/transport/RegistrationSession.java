package org.jimm.legacy.transport;

import org.jimm.legacy.protocol.ConnectPacket;
import org.jimm.legacy.protocol.ProtocolException;
import org.jimm.legacy.protocol.SnacPacket;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

public final class RegistrationSession {
    private static final int TIMEOUT_MS = 8_000;
    private static final int AUTH = 0x0017;

    private RegistrationSession() { }

    public static void test(String host, int port, ProxyTunnel proxy) throws IOException, ProtocolException {
        test(host, port, proxy, false);
    }

    public static void test(String host, int port, ProxyTunnel proxy, boolean tls) throws IOException, ProtocolException {
        test(host, port, proxy, tls, TIMEOUT_MS);
    }

    public static void test(String host, int port, ProxyTunnel proxy, boolean tls, int timeoutMs)
            throws IOException, ProtocolException {
        FlapSocketTransport transport = new FlapSocketTransport(proxy, tls);
        try {
            connect(transport, host, port, timeoutMs);
        } finally {
            transport.close();
        }
    }

    public static String register(String host, int port, ProxyTunnel proxy, String password)
            throws IOException, ProtocolException {
        return register(host, port, proxy, password, false);
    }

    public static String register(String host, int port, ProxyTunnel proxy, String password, boolean tls)
            throws IOException, ProtocolException {
        if (!password.matches("[ -~]{1,8}")) throw new IllegalArgumentException("Invalid registration password");
        FlapSocketTransport transport = new FlapSocketTransport(proxy, tls);
        try {
            connect(transport, host, port, TIMEOUT_MS);
            transport.sendPacket(new SnacPacket(AUTH, 4, 1, new byte[0], registrationPayload(password)));
            if (!(transport.readPacket() instanceof SnacPacket reply) || reply.getFamily() != AUTH
                    || reply.getCommand() != 5 || (reply.getReference() != 0 && reply.getReference() != 1)) {
                throw new IOException("Registration was not confirmed");
            }
            byte[] data = reply.getData();
            // The legacy registration response stores the assigned UIN after its 40-byte prefix.
            if (data.length < 44) throw new IOException("Invalid registration reply");
            long uin = (ByteBuffer.wrap(data, 40, 4).order(ByteOrder.LITTLE_ENDIAN).getInt() & 0xFFFFFFFFL);
            if (uin == 0) throw new IOException("Invalid registration reply");
            return Long.toString(uin);
        } finally {
            try { transport.close(); } catch (IOException ignored) { }
        }
    }

    private static void connect(FlapSocketTransport transport, String host, int port, int timeoutMs)
            throws IOException, ProtocolException {
        transport.connect(host, port, timeoutMs);
        transport.sendPacket(new ConnectPacket());
        if (!(transport.readPacket() instanceof ConnectPacket)) throw new IOException("Expected OSCAR server greeting");
    }

    private static byte[] registrationPayload(String password) {
        byte[] secret = password.getBytes(StandardCharsets.US_ASCII);
        var data = ByteBuffer.allocate(55 + secret.length);
        data.putShort((short) 1).putShort((short) (51 + secret.length));
        data.putInt(0).putInt(0x28000000);
        data.position(44);
        data.order(ByteOrder.LITTLE_ENDIAN).putShort((short) (secret.length + 1)).put(secret).put((byte) 0);
        data.order(ByteOrder.BIG_ENDIAN).putInt(0).putInt(0xF2070000);
        return data.array();
    }
}
