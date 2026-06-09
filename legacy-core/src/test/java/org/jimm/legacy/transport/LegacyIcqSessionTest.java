package org.jimm.legacy.transport;

import org.jimm.legacy.protocol.ConnectPacket;
import org.jimm.legacy.protocol.DisconnectPacket;
import org.jimm.legacy.protocol.Packet;
import org.jimm.legacy.protocol.ToIcqSrvPacket;
import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public class LegacyIcqSessionTest {
    private static final class FakeTransport extends FlapSocketTransport {
        private boolean connected;
        private final Deque<Packet> responses = new ArrayDeque<Packet>();
        private final List<Packet> sentPackets = new ArrayList<Packet>();

        @Override
        public void connect(String host, int port, int timeoutMs) {
            connected = true;
        }

        @Override
        public boolean isConnected() {
            return connected;
        }

        @Override
        public void close() {
            connected = false;
        }

        @Override
        public void sendPacket(Packet packet) {
            sentPackets.add(packet);
        }

        @Override
        public Packet readPacket() throws IOException {
            Packet packet = responses.pollFirst();
            if (packet == null) {
                throw new IOException("No queued packet in FakeTransport");
            }
            return packet;
        }

        void enqueue(Packet packet) {
            responses.addLast(packet);
        }
    }

    @Test
    public void sequenceCountersAdvance() {
        LegacyIcqSession session = new LegacyIcqSession();
        Assert.assertEquals(1, session.nextFlapSequence());
        Assert.assertEquals(2, session.nextFlapSequence());
        Assert.assertEquals(1, session.nextIcqSequence());
        Assert.assertEquals(2, session.nextIcqSequence());
    }

    @Test
    public void buildersAssignSequences() {
        LegacyIcqSession session = new LegacyIcqSession();

        ConnectPacket hello = session.buildClientHelloPacket();
        ConnectPacket ident = session.buildIdentPacket("123456", "pass");
        ToIcqSrvPacket toIcq = session.buildToIcqSrvPacket(0x100L, "123456", ToIcqSrvPacket.CLI_REQOFFLINEMSGS_SUBCMD, new byte[] {0x01});

        Assert.assertEquals(1, hello.getSequence());
        Assert.assertEquals(2, ident.getSequence());
        Assert.assertEquals(3, toIcq.getSequence());
        Assert.assertEquals(1, toIcq.getIcqSequence());
    }

    @Test
    public void requestAuthCookieFlow() throws Exception {
        FakeTransport transport = new FakeTransport();
        LegacyIcqSession session = new LegacyIcqSession(transport);

        transport.enqueue(new ConnectPacket(100));
        transport.enqueue(new DisconnectPacket(101, "123456", "login.icq.com:5190", new byte[] {0x10, 0x20, 0x30}));

        LegacyIcqSession.AuthCookie authCookie = session.requestAuthCookie("123456", "pass");

        Assert.assertEquals("login.icq.com:5190", authCookie.getServer());
        Assert.assertEquals(3, authCookie.getCookie().length);
        Assert.assertEquals(2, transport.sentPackets.size());
        Assert.assertTrue(transport.sentPackets.get(0) instanceof ConnectPacket);
        Assert.assertTrue(transport.sentPackets.get(1) instanceof ConnectPacket);
        Assert.assertEquals(1, transport.sentPackets.get(0).getSequence());
        Assert.assertEquals(2, transport.sentPackets.get(1).getSequence());
    }

    @Test
    public void connectWithCookieSendsCookiePacket() throws Exception {
        FakeTransport transport = new FakeTransport();
        LegacyIcqSession session = new LegacyIcqSession(transport);

        session.connectWithCookie(new byte[] {0x01, 0x02});

        Assert.assertEquals(1, transport.sentPackets.size());
        Assert.assertTrue(transport.sentPackets.get(0) instanceof ConnectPacket);
        ConnectPacket cookieConnect = (ConnectPacket) transport.sentPackets.get(0);
        Assert.assertEquals(ConnectPacket.CLI_COOKIE, cookieConnect.getType());
        Assert.assertEquals(1, cookieConnect.getSequence());
    }
}
