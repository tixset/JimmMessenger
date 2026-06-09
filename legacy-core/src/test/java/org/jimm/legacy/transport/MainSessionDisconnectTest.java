package org.jimm.legacy.transport;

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

        main.connect("host", 5190, 1000);

        long started = System.currentTimeMillis();
        main.disconnect();
        long tookMs = System.currentTimeMillis() - started;

        Assert.assertTrue("disconnect() should be quick, took " + tookMs + " ms", tookMs < 1500);
        Assert.assertTrue("close() was not called", session.closeCalled.get());
    }

    private static final class BlockingSession extends LegacyIcqSession {
        private final AtomicBoolean connected = new AtomicBoolean(false);
        private final AtomicBoolean closeCalled = new AtomicBoolean(false);
        private final CountDownLatch readUnblocked = new CountDownLatch(1);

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
            while (connected.get()) {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", ex);
                }
            }
            readUnblocked.countDown();
            throw new IOException("closed");
        }

        @Override
        public void close() {
            closeCalled.set(true);
            connected.set(false);
        }
    }
}
