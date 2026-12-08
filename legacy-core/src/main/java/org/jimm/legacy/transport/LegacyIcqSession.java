package org.jimm.legacy.transport;

import org.jimm.legacy.LegacyTrace;
import org.jimm.legacy.protocol.ConnectPacket;
import org.jimm.legacy.protocol.DisconnectPacket;
import org.jimm.legacy.protocol.Packet;
import org.jimm.legacy.protocol.ProtocolException;
import org.jimm.legacy.protocol.SnacPacket;
import org.jimm.legacy.protocol.ToIcqSrvPacket;

import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public class LegacyIcqSession {
    public interface StageListener {
        void onStage(String message);
    }

    public static final class AuthCookie {
        private final String server;
        private final byte[] cookie;

        public AuthCookie(String server, byte[] cookie) {
            this.server = server;
            this.cookie = new byte[cookie.length];
            System.arraycopy(cookie, 0, this.cookie, 0, cookie.length);
        }

        public String getServer() {
            return server;
        }

        public byte[] getCookie() {
            byte[] out = new byte[cookie.length];
            System.arraycopy(cookie, 0, out, 0, out.length);
            return out;
        }
    }

    private final FlapSocketTransport transport;
    private final AtomicInteger flapSequence = new AtomicInteger(0);
    private final AtomicInteger icqSequence = new AtomicInteger(0);
    private static final byte[] AIM_MD5_STRING = "AOL Instant Messenger (SM)".getBytes(StandardCharsets.ISO_8859_1);

    public java.net.InetAddress getLocalAddress() {
        return transport.getLocalAddress();
    }

    public LegacyIcqSession() {
        this(new FlapSocketTransport());
    }

    public LegacyIcqSession(FlapSocketTransport transport) {
        this.transport = transport;
    }

    public void connect(String host, int port, int timeoutMs) throws IOException {
        transport.connect(host, port, timeoutMs);
    }

    void clearReadTimeout() throws IOException {
        transport.clearReadTimeout();
    }

    public boolean isConnected() {
        return transport.isConnected();
    }

    public void close() throws IOException {
        transport.close();
    }

    public ConnectPacket buildClientHelloPacket() {
        ConnectPacket packet = new ConnectPacket();
        packet.setSequence(nextFlapSequence());
        return packet;
    }

    public ConnectPacket buildIdentPacket(String uin, String password) {
        ConnectPacket packet = new ConnectPacket(uin, password);
        packet.setSequence(nextFlapSequence());
        return packet;
    }

    public ToIcqSrvPacket buildToIcqSrvPacket(long reference, String uin, int subcommand, byte[] data) {
        ToIcqSrvPacket packet = new ToIcqSrvPacket(reference, nextIcqSequence(), uin, subcommand, new byte[0], data == null ? new byte[0] : data);
        packet.setSequence(nextFlapSequence());
        return packet;
    }

    public void sendPacket(Packet packet) throws IOException {
        transport.sendPacket(packet);
    }

    public Packet readPacket() throws IOException, ProtocolException {
        return transport.readPacket();
    }

    public AuthCookie requestAuthCookie(String uin, String password) throws IOException, ProtocolException {
        return requestAuthCookie(uin, password, false, null);
    }

    public AuthCookie requestAuthCookie(String uin, String password, StageListener stageListener) throws IOException, ProtocolException {
        return requestAuthCookie(uin, password, false, stageListener);
    }

    public AuthCookie requestAuthCookie(String uin, String password, boolean secureLogin, StageListener stageListener) throws IOException, ProtocolException {
        LegacyTrace.log("SESSION", "requestAuthCookie(uin=" + uin + ", secureLogin=" + secureLogin + ")");
        if (stageListener != null) {
            stageListener.onStage("Sending client hello...");
        }
        sendPacket(buildClientHelloPacket());

        if (stageListener != null) {
            stageListener.onStage("Waiting for server hello...");
        }
        Packet hello = readAuthPacket("before sending credentials, while waiting for the FLAP greeting");
        LegacyTrace.log("SESSION", "hello packet type=" + hello.getClass().getSimpleName());
        if (!(hello instanceof ConnectPacket)) {
            throw new ProtocolException(201, 1, "Expected ConnectPacket hello response");
        }

        if (secureLogin) {
            return requestAuthCookieMd5(uin, password, stageListener);
        }

        if (stageListener != null) {
            stageListener.onStage("Sending credentials...");
        }
        sendPacket(buildIdentPacket(uin, password));

        if (stageListener != null) {
            stageListener.onStage("Waiting for auth cookie...");
        }
        Packet response = readAuthPacket("after sending credentials, before receiving the login cookie");
        LegacyTrace.log("SESSION", "auth response packet type=" + response.getClass().getSimpleName());
        if (!(response instanceof DisconnectPacket)) {
            throw new ProtocolException(201, 2, "Expected DisconnectPacket auth response");
        }

        DisconnectPacket disconnect = (DisconnectPacket) response;
        if (disconnect.getError() >= 0) {
            throw new ProtocolException(201, disconnect.getError(), "Server auth error code=" + disconnect.getError());
        }
        if (disconnect.getType() != DisconnectPacket.TYPE_SRV_COOKIE
                || disconnect.getServer() == null
                || disconnect.getCookie() == null) {
            throw new ProtocolException(201, 3, "Auth response does not contain reconnect cookie");
        }

        if (stageListener != null) {
            stageListener.onStage("Auth cookie received");
        }
        return new AuthCookie(disconnect.getServer(), disconnect.getCookie());
    }

    private AuthCookie requestAuthCookieMd5(String uin, String password, StageListener stageListener) throws IOException, ProtocolException {
        if (stageListener != null) {
            stageListener.onStage("Requesting MD5 auth key...");
        }

        // Jimm/QIP-compatible secure login sequence:
        // 1) send empty ConnectPacket on channel 1
        // 2) send SNAC(0x0017,0x0006) with TLV(UIN)
        sendPacket(buildClientHelloPacket());
        sendPacket(buildMd5KeyRequest(uin));

        Packet keyResponse = readAuthPacket("while waiting for the MD5 login key");
        if (!(keyResponse instanceof SnacPacket)) {
            throw new ProtocolException(201, 10, "Expected SNAC auth-key response");
        }
        SnacPacket keySnac = (SnacPacket) keyResponse;
        if (keySnac.getFamily() != 0x0017 || keySnac.getCommand() != 0x0007) {
            throw new ProtocolException(201, 11, "Unexpected SNAC for auth key: family=" + keySnac.getFamily() + ", cmd=" + keySnac.getCommand());
        }

        byte[] authKey = parseAuthKey(keySnac.getData());
        if (authKey == null || authKey.length == 0) {
            throw new ProtocolException(201, 12, "Auth key is empty");
        }

        if (stageListener != null) {
            stageListener.onStage("Sending MD5 credentials...");
        }
        sendPacket(buildMd5LoginRequest(uin, password, authKey));

        if (stageListener != null) {
            stageListener.onStage("Waiting for auth cookie...");
        }
        Packet loginResponse = readAuthPacket("after sending MD5 credentials, before receiving the login cookie");
        if (!(loginResponse instanceof SnacPacket)) {
            throw new ProtocolException(201, 13, "Expected SNAC auth response");
        }
        SnacPacket loginSnac = (SnacPacket) loginResponse;
        if (loginSnac.getFamily() != 0x0017 || loginSnac.getCommand() != 0x0003) {
            throw new ProtocolException(201, 14, "Unexpected SNAC auth response: family=" + loginSnac.getFamily() + ", cmd=" + loginSnac.getCommand());
        }

        Map<Integer, byte[]> tlvs = parseTlvs(loginSnac.getData());
        byte[] err = tlvs.get(0x0008);
        if (err != null && err.length >= 2) {
            int code = ((err[0] & 0xFF) << 8) | (err[1] & 0xFF);
            throw new ProtocolException(201, code, "Server auth error code=" + code);
        }

        byte[] serverRaw = tlvs.get(0x0005);
        byte[] cookie = tlvs.get(0x0006);
        if (serverRaw == null || cookie == null) {
            throw new ProtocolException(201, 16, "Secure auth response has no server/cookie");
        }
        String server = new String(serverRaw, StandardCharsets.ISO_8859_1);

        if (stageListener != null) {
            stageListener.onStage("Auth cookie received");
        }
        return new AuthCookie(server, cookie);
    }

    private Packet readAuthPacket(String stage) throws IOException, ProtocolException {
        try {
            return readPacket();
        } catch (EOFException cause) {
            EOFException error = new EOFException("Server closed the connection " + stage + ".");
            error.initCause(cause);
            throw error;
        }
    }

    private SnacPacket buildMd5KeyRequest(String uin) {
        byte[] uinRaw = uin.getBytes(StandardCharsets.ISO_8859_1);
        byte[] data = new byte[4 + uinRaw.length];
        data[0] = 0x00;
        data[1] = 0x01;
        data[2] = (byte) ((uinRaw.length >>> 8) & 0xFF);
        data[3] = (byte) (uinRaw.length & 0xFF);
        System.arraycopy(uinRaw, 0, data, 4, uinRaw.length);

        SnacPacket packet = new SnacPacket(0x0017, 0x0006, 0, new byte[0], data);
        packet.setSequence(nextFlapSequence());
        return packet;
    }

    private SnacPacket buildMd5LoginRequest(String uin, String password, byte[] authKey) throws ProtocolException {
        byte[] uinRaw = uin.getBytes(StandardCharsets.ISO_8859_1);
        byte[] passRaw = password.getBytes(StandardCharsets.ISO_8859_1);

        byte[] md5Source = new byte[authKey.length + passRaw.length + AIM_MD5_STRING.length];
        int marker = 0;
        System.arraycopy(authKey, 0, md5Source, marker, authKey.length);
        marker += authKey.length;
        System.arraycopy(passRaw, 0, md5Source, marker, passRaw.length);
        marker += passRaw.length;
        System.arraycopy(AIM_MD5_STRING, 0, md5Source, marker, AIM_MD5_STRING.length);

        byte[] md5Hash;
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            md5Hash = md.digest(md5Source);
        } catch (NoSuchAlgorithmException e) {
            throw new ProtocolException(201, 17, "MD5 algorithm is unavailable");
        }

        byte[] data = new byte[2 + 2 + uinRaw.length + 2 + 2 + md5Hash.length];
        marker = 0;
        data[marker++] = 0x00;
        data[marker++] = 0x01;
        data[marker++] = (byte) ((uinRaw.length >>> 8) & 0xFF);
        data[marker++] = (byte) (uinRaw.length & 0xFF);
        System.arraycopy(uinRaw, 0, data, marker, uinRaw.length);
        marker += uinRaw.length;
        data[marker++] = 0x00;
        data[marker++] = 0x25;
        data[marker++] = 0x00;
        data[marker++] = 0x10;
        System.arraycopy(md5Hash, 0, data, marker, md5Hash.length);

        SnacPacket packet = new SnacPacket(0x0017, 0x0002, 0, new byte[0], data);
        packet.setSequence(nextFlapSequence());
        return packet;
    }

    private byte[] parseAuthKey(byte[] data) {
        if (data == null || data.length < 2) {
            return null;
        }
        int len = ((data[0] & 0xFF) << 8) | (data[1] & 0xFF);
        if (2 + len > data.length) {
            return null;
        }
        byte[] key = new byte[len];
        System.arraycopy(data, 2, key, 0, len);
        return key;
    }

    private Map<Integer, byte[]> parseTlvs(byte[] data) {
        Map<Integer, byte[]> out = new LinkedHashMap<>();
        if (data == null) {
            return out;
        }
        int marker = 0;
        while (marker + 4 <= data.length) {
            int type = ((data[marker] & 0xFF) << 8) | (data[marker + 1] & 0xFF);
            int len = ((data[marker + 2] & 0xFF) << 8) | (data[marker + 3] & 0xFF);
            marker += 4;
            if (marker + len > data.length) {
                break;
            }
            byte[] value = new byte[len];
            System.arraycopy(data, marker, value, 0, len);
            out.put(type, value);
            marker += len;
        }
        return out;
    }

    public ConnectPacket buildCookieConnectPacket(byte[] cookie) {
        ConnectPacket packet = new ConnectPacket(cookie);
        packet.setSequence(nextFlapSequence());
        return packet;
    }

    public void connectWithCookie(byte[] cookie) throws IOException {
        sendPacket(buildCookieConnectPacket(cookie));
    }

    public int nextFlapSequence() {
        return flapSequence.incrementAndGet() & 0xFFFF;
    }

    public int nextIcqSequence() {
        return icqSequence.incrementAndGet() & 0xFFFF;
    }
}
