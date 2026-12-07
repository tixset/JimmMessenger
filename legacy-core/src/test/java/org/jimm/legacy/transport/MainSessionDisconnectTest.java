package org.jimm.legacy.transport;

import org.jimm.legacy.protocol.DisconnectPacket;
import org.jimm.legacy.protocol.Packet;
import org.jimm.legacy.protocol.ProtocolException;
import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainSessionDisconnectTest {
    @Test
    public void disconnectShouldNotWaitFiveSeconds() throws Exception {
        BlockingSession session = new BlockingSession();
        MainSession main = new MainSession(session);

        AtomicBoolean disconnectNotified = new AtomicBoolean(false);
        main.getDispatcher().setDisconnectHandler(packet -> disconnectNotified.set(true));
        main.connect("host", 5190, 1000);

        long started = System.currentTimeMillis();
        main.disconnect();
        long tookMs = System.currentTimeMillis() - started;

        Assert.assertTrue("disconnect() should be quick, took " + tookMs + " ms", tookMs < 1500);
        Assert.assertTrue("close() was not called", session.closeCalled.get());
        Assert.assertFalse("Explicit disconnect must not trigger reconnect delegates", disconnectNotified.get());
    }

    @Test
    public void peerClosureStillNotifiesDisconnectDelegates() throws Exception {
        BlockingSession session = new BlockingSession();
        MainSession main = new MainSession(session);
        CountDownLatch disconnectNotified = new CountDownLatch(1);
        main.getDispatcher().setDisconnectHandler(packet -> disconnectNotified.countDown());
        main.connect("host", 5190, 1000);
        try {
            Assert.assertTrue(session.readStarted.await(1, TimeUnit.SECONDS));
            session.close();
            Assert.assertTrue(disconnectNotified.await(1, TimeUnit.SECONDS));
        } finally {
            main.disconnect();
        }
    }

    @Test
    public void serverDisconnectClosesTransportBeforeNotification() throws Exception {
        BlockingSession session = new BlockingSession() {
            @Override
            public Packet readPacket() {
                return new DisconnectPacket(0, "server disconnected");
            }
        };
        MainSession main = new MainSession(session);
        CountDownLatch notified = new CountDownLatch(1);
        AtomicBoolean connectedDuringNotification = new AtomicBoolean(true);
        main.getDispatcher().setDisconnectHandler(packet -> {
            connectedDuringNotification.set(main.isConnected());
            notified.countDown();
        });
        main.connect("host", 5190, 1000);
        try {
            Assert.assertTrue(notified.await(1, TimeUnit.SECONDS));
            Assert.assertFalse(connectedDuringNotification.get());
        } finally {
            main.disconnect();
        }
    }

    private static class BlockingSession extends LegacyIcqSession {
        private final AtomicBoolean connected = new AtomicBoolean(false);
        private final AtomicBoolean closeCalled = new AtomicBoolean(false);
        private final CountDownLatch readStarted = new CountDownLatch(1);

        @Override
        public void connect(String host, int port, int timeoutMs) {
            connected.set(true);
        }

        @Override
        public boolean isConnected() {
            return connected.get();
        }

        @Override
        public Packet readPacket() throws IOException, ProtocolException {
            readStarted.countDown();
            while (connected.get()) {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", ex);
                }
            }
            throw new IOException("closed");
        }

        @Override
        public void close() {
            closeCalled.set(true);
            connected.set(false);
        }
    }
}
