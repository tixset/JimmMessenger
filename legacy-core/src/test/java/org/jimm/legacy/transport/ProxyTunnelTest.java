package org.jimm.legacy.transport;

import org.jimm.legacy.protocol.ConnectPacket;
import org.junit.Test;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ProxyTunnelTest {
    private static final byte[] HELLO = {42, 1, 0, 1, 0, 4, 0, 0, 0, 1};

    @Test
    public void forwardsFlapThroughHttpConnectWithBasicCredentials() throws Exception {
        checkTunnel(ProxyTunnel.Type.HTTP, "server.invalid", "user", "secret", (in, out) -> {
            assertEquals("CONNECT server.invalid:5190 HTTP/1.1", readLine(in));
            assertEquals("Host: server.invalid:5190", readLine(in));
            assertEquals("Proxy-Authorization: Basic dXNlcjpzZWNyZXQ=", readLine(in));
            assertEquals("", readLine(in));
            out.writeBytes("HTTP/1.1 200 Connection established\r\n\r\n");
        });
    }

    @Test
    public void forwardsFlapThroughSocks5WithUsernameAndPassword() throws Exception {
        checkTunnel(ProxyTunnel.Type.SOCKS5, "server.invalid", "user", "secret", (in, out) -> {
            assertBytes(in, 5, 1, 2);
            out.write(new byte[]{5, 2});
            assertBytes(in, 1, 4, 'u', 's', 'e', 'r', 6, 's', 'e', 'c', 'r', 'e', 't');
            out.write(new byte[]{1, 0});
            assertBytes(in, 5, 1, 0, 3, 14);
            assertEquals("server.invalid", new String(read(in, 14), StandardCharsets.US_ASCII));
            assertEquals(5190, in.readUnsignedShort());
            out.write(new byte[]{5, 0, 0, 1, 127, 0, 0, 1, 0, 0});
        });
    }

    @Test
    public void forwardsFlapThroughSocks4AndSocks4a() throws Exception {
        checkTunnel(ProxyTunnel.Type.SOCKS4, "127.0.0.1", "user", "", (in, out) -> {
            assertBytes(in, 4, 1, 20, 70, 127, 0, 0, 1, 'u', 's', 'e', 'r', 0);
            out.write(new byte[]{0, 90, 0, 0, 0, 0, 0, 0});
        });
        checkTunnel(ProxyTunnel.Type.SOCKS4A, "server.invalid", "", "", (in, out) -> {
            assertBytes(in, 4, 1, 20, 70, 0, 0, 0, 1, 0);
            assertArrayEquals("server.invalid\0".getBytes(StandardCharsets.US_ASCII), read(in, 15));
            out.write(new byte[]{0, 90, 0, 0, 0, 0, 0, 0});
        });
    }

    @Test
    public void refusedProxyCredentialsDoNotOpenTheTransport() throws Exception {
        try (ServerSocket server = listen()) {
            FutureTask<Void> exchange = serve(server, (in, out) -> {
                assertBytes(in, 5, 1, 2);
                out.write(new byte[]{5, 2});
                assertBytes(in, 1, 1, 'u', 1, 'p');
                out.write(new byte[]{1, 1});
            }, false);
            FlapSocketTransport transport = transport(server, ProxyTunnel.Type.SOCKS5, "u", "p");
            try {
                transport.connect("server.invalid", 5190, 3000);
                fail("Expected authentication failure");
            } catch (IOException ex) {
                assertEquals("SOCKS5 proxy authentication failed", ex.getMessage());
                assertTrue(!transport.isConnected());
            } finally {
                transport.close();
            }
            exchange.get(3, TimeUnit.SECONDS);
        }
    }

    private static void checkTunnel(ProxyTunnel.Type type, String destination, String user,
                                    String password, Exchange exchange) throws Exception {
        try (ServerSocket server = listen()) {
            FutureTask<Void> work = serve(server, exchange, true);
            FlapSocketTransport transport = transport(server, type, user, password);
            try {
                transport.connect(destination, 5190, 3000);
                assertTrue(transport.readPacket() instanceof ConnectPacket);
            } finally {
                transport.close();
            }
            work.get(3, TimeUnit.SECONDS);
        }
    }

    private static ServerSocket listen() throws IOException {
        ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        server.setSoTimeout(3000);
        return server;
    }

    private static FlapSocketTransport transport(ServerSocket server, ProxyTunnel.Type type,
                                                 String user, String password) {
        return new FlapSocketTransport(new ProxyTunnel(type, server.getInetAddress().getHostAddress(),
                server.getLocalPort(), user, password));
    }

    private static FutureTask<Void> serve(ServerSocket server, Exchange exchange, boolean sendHello) {
        FutureTask<Void> work = new FutureTask<>(() -> {
            try (Socket client = server.accept()) {
                client.setSoTimeout(3000);
                DataOutputStream out = new DataOutputStream(client.getOutputStream());
                exchange.run(new DataInputStream(client.getInputStream()), out);
                if (sendHello) out.write(HELLO);
                out.flush();
            }
            return null;
        });
        Thread thread = new Thread(work, "test-icq-proxy");
        thread.setDaemon(true);
        thread.start();
        return work;
    }

    private static String readLine(DataInputStream in) throws IOException {
        StringBuilder text = new StringBuilder();
        int value;
        while ((value = in.readUnsignedByte()) != '\r') {
            text.append((char) value);
        }
        assertEquals('\n', in.readUnsignedByte());
        return text.toString();
    }

    private static byte[] read(DataInputStream in, int size) throws IOException {
        byte[] bytes = new byte[size];
        in.readFully(bytes);
        return bytes;
    }

    private static void assertBytes(DataInputStream in, int... expected) throws IOException {
        for (int value : expected) {
            assertEquals(value, in.readUnsignedByte());
        }
    }

    private interface Exchange {
        void run(DataInputStream in, DataOutputStream out) throws Exception;
    }
}
