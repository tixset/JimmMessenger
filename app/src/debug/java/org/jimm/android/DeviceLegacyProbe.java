package org.jimm.android;

import org.jimm.android.logging.AppLogger;
import org.jimm.legacy.protocol.FromIcqSrvPacket;
import org.jimm.legacy.protocol.SnacPacket;
import org.jimm.legacy.protocol.ToIcqSrvPacket;
import org.jimm.legacy.transport.LegacyIcqSession;
import org.jimm.legacy.transport.MainSession;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

final class DeviceLegacyProbe {
    private static final int SEARCH_TLV_UIN = 0x0136;
    private static final int SEARCH_TLV_ONLY_ONLINE = 0x0230;
    private static final byte[] CLI_SETICBM_DATA = new byte[] {
            0x00, 0x00, 0x00, 0x00, 0x00, 0x0B, 0x1F, 0x40,
            0x03, (byte) 0xE7, 0x03, (byte) 0xE7, 0x00, 0x00, 0x00, 0x00
    };
    private static final byte[] CLI_READY_DATA = hex(
            "00,22,00,01,01,10,16,4f," +
                    "00,01,00,04,01,10,16,4f," +
                    "00,13,00,04,01,10,16,4f," +
                    "00,02,00,01,01,10,16,4f," +
                    "00,03,00,01,01,10,16,4f," +
                    "00,15,00,01,01,10,16,4f," +
                    "00,04,00,01,01,10,16,4f," +
                    "00,06,00,01,01,10,16,4f," +
                    "00,09,00,01,01,10,16,4f," +
                    "00,0a,00,01,01,10,16,4f," +
                    "00,0b,00,01,01,10,16,4f"
    );
    private static final byte[] CAP_AIM_SERVERRELAY = hex("09,46,13,49,4C,7F,11,D1,82,22,44,45,53,54,00,00");
    private static final byte[] CAP_AIM_ISICQ = hex("09,46,13,44,4C,7F,11,D1,82,22,44,45,53,54,00,00");
    private static final byte[] CAP_ICHAT = hex("09,46,00,00,4C,7F,11,D1,82,22,44,45,53,54,00,00");
    private static final byte[] CAP_UTF8 = hex("09,46,13,4E,4C,7F,11,D1,82,22,44,45,53,54,00,00");
    private static final byte[] CAP_VERSION = hex("2A,4A,69,6D,6D,20,32,30,00,00,00,00,00,00,00,00");

    private DeviceLegacyProbe() {
    }

    static void run(LegacyIcqSession.AuthCookie cookie, String uin, String query, int timeoutMs) throws Exception {
        run(cookie, uin, query, timeoutMs, 0);
    }

    static void run(LegacyIcqSession.AuthCookie cookie, String uin, String query, int timeoutMs, int holdAfterSearchMs) throws Exception {
        HostPort reconnect = parseHostPort(cookie.getServer());
        MainSession main = new MainSession();
        CountDownLatch searchLatch = new CountDownLatch(1);
        AtomicReference<String> failure = new AtomicReference<>();

        main.getDispatcher().setSnacHandler(packet -> {
            AppLogger.log("PROBE", "<- family=" + hexWord(packet.getFamily()) + " cmd=" + hexWord(packet.getCommand()) + " len=" + packet.getData().length);
        });
        main.getDispatcher().setFromIcqSrvHandler(packet -> {
            AppLogger.log("PROBE", "<- icqsrv subcmd=" + packet.getSubcommand() + " len=" + packet.getData().length);
            if (packet.getSubcommand() != FromIcqSrvPacket.SRV_META_SUBCMD) {
                return;
            }
            SearchMetaReply reply = parseSearchMeta(packet.getData());
            if (reply == null) {
                return;
            }
            if (!reply.resultUin.isEmpty()) {
                AppLogger.log("PROBE", "search hit: uin=" + reply.resultUin + ", nick=" + reply.nick + ", name=" + reply.name + ", email=" + reply.email);
            }
            if (reply.isLast) {
                searchLatch.countDown();
            }
        });
        main.getDispatcher().setDisconnectHandler(packet -> {
            failure.compareAndSet(null, "disconnect packet received");
            searchLatch.countDown();
        });

        try {
            AppLogger.log("PROBE", "Connecting main session to " + reconnect.host + ":" + reconnect.port);
            main.connectWithCookie(reconnect.host, reconnect.port, timeoutMs, cookie.getCookie());
            sendInitialSnacs(main);
            sendSearch(main, uin, query);
            if (!searchLatch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                throw new IOException("Device legacy probe timed out for query=" + query);
            }
            if (failure.get() != null) {
                throw new IOException("Device legacy probe failed: " + failure.get());
            }
            if (holdAfterSearchMs > 0) {
                AppLogger.log("PROBE", "Holding connected session for " + holdAfterSearchMs + " ms after search");
                Thread.sleep(holdAfterSearchMs);
            }
        } finally {
            try {
                main.disconnect();
            } catch (IOException ex) {
                AppLogger.logError("PROBE", "Failed to stop device legacy probe", ex);
            }
        }
    }

    private static void sendInitialSnacs(MainSession main) throws IOException {
        int[] familiesAndVersions = {
                0x0022, 0x0001,
                0x0001, 0x0004,
                0x0013, 0x0004,
                0x0002, 0x0001,
                0x0003, 0x0001,
                0x0015, 0x0001,
                0x0004, 0x0001,
                0x0006, 0x0001,
                0x0009, 0x0001,
                0x000A, 0x0001,
                0x000B, 0x0001
        };
        ByteArrayOutputStream fv = new ByteArrayOutputStream();
        for (int v : familiesAndVersions) {
            writeWord(fv, v, false);
        }
        sendSnac(main, 0x0001, 0x0017, fv.toByteArray());
        sendSnac(main, 0x0001, 0x000E, new byte[0]);
        sendSnac(main, 0x0013, 0x0004, new byte[0]);
        sendSnac(main, 0x0002, 0x0002, new byte[0]);

        byte[] reqBuddyPayload = new byte[6];
        putWord(reqBuddyPayload, 0, 0x0005);
        putWord(reqBuddyPayload, 2, 0x0002);
        putWord(reqBuddyPayload, 4, 0x0003);
        sendSnac(main, 0x0003, 0x0002, reqBuddyPayload);

        sendSnac(main, 0x0004, 0x0004, new byte[0]);
        sendSnac(main, 0x0006, 0x0002, new byte[0]);
        sendSnac(main, 0x0009, 0x0002, new byte[0]);
        sendSnac(main, 0x000A, 0x0002, new byte[0]);
        sendSnac(main, 0x000B, 0x0002, new byte[0]);
        sendClientUserInfo(main);
        sendSetIcbm(main);
        sendClientStatus(main);
        sendSnac(main, 0x0001, 0x0002, CLI_READY_DATA);
    }

    private static void sendSearch(MainSession main, String selfUin, String query) throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        String normalized = query == null ? "" : query.trim();
        writeWord(payload, 0x0569, true);
        writeWord(payload, SEARCH_TLV_UIN, true);
        writeWord(payload, 0x0004, true);
        writeDword(payload, (int) Long.parseLong(normalized), true);
        writeWord(payload, SEARCH_TLV_ONLY_ONLINE, true);
        writeWord(payload, 1, true);
        payload.write(1);
        ToIcqSrvPacket packet = main.getSession().buildToIcqSrvPacket(0x0002, selfUin, ToIcqSrvPacket.CLI_META_SUBCMD, payload.toByteArray());
        AppLogger.log("PROBE", "search packet=" + toHex(packet.toByteArray()));
        main.sendPacket(packet);
        AppLogger.log("PROBE", "search sent for query=" + normalized);
    }

    private static void sendClientUserInfo(MainSession main) throws IOException {
        ByteArrayOutputStream caps = new ByteArrayOutputStream();
        caps.write(0x00);
        caps.write(0x05);
        caps.write(0x00);
        caps.write(0x00);
        caps.write(CAP_AIM_SERVERRELAY, 0, CAP_AIM_SERVERRELAY.length);
        caps.write(CAP_AIM_ISICQ, 0, CAP_AIM_ISICQ.length);
        caps.write(CAP_ICHAT, 0, CAP_ICHAT.length);
        caps.write(CAP_UTF8, 0, CAP_UTF8.length);
        caps.write(CAP_VERSION, 0, CAP_VERSION.length);
        byte[] packet = caps.toByteArray();
        putWord(packet, 2, packet.length - 4);
        sendSnac(main, 0x0002, 0x0004, packet);
        byte[] shortInfo = new byte[4];
        putDword(shortInfo, 0, 0x00040000);
        sendSnac(main, 0x0002, 0x0004, shortInfo);
    }

    private static void sendSetIcbm(MainSession main) throws IOException {
        sendSnac(main, 0x0004, 0x0002, CLI_SETICBM_DATA);
    }

    private static void sendClientStatus(MainSession main) throws IOException {
        ByteArrayOutputStream status = new ByteArrayOutputStream();
        writeWord(status, 0x0006, false);
        writeWord(status, 4, false);
        writeDword(status, 0x00000000, false);
        sendSnac(main, 0x0001, 0x001E, status.toByteArray());
    }

    private static void sendSnac(MainSession main, int family, int command, byte[] data) throws IOException {
        SnacPacket packet = new SnacPacket(family, command, command, new byte[0], data == null ? new byte[0] : data);
        packet.setSequence(main.getSession().nextFlapSequence());
        main.sendPacket(packet);
        AppLogger.log("PROBE", "-> family=" + hexWord(family) + " cmd=" + hexWord(command) + " len=" + (data == null ? 0 : data.length));
    }

    private static SearchMetaReply parseSearchMeta(byte[] data) {
        if (data == null || data.length < 3) {
            return null;
        }
        int replyType = getWord(data, 0);
        if (replyType != 0xA401 && replyType != 0xAE01) {
            return null;
        }
        SearchMetaReply out = new SearchMetaReply();
        out.isLast = (replyType == 0xAE01);
        if (getByte(data, 2) != 0x0A) {
            return out;
        }
        int marker = 5;
        if (marker + 4 > data.length) {
            return out;
        }
        out.resultUin = String.valueOf(getDwordLE(data, marker) & 0xFFFFFFFFL);
        marker += 4;
        out.nick = readSearchString(data, marker);
        marker += 2 + getWordLE(data, marker);
        String firstName = readSearchString(data, marker);
        marker += 2 + getWordLE(data, marker);
        String lastName = readSearchString(data, marker);
        marker += 2 + getWordLE(data, marker);
        out.email = readSearchString(data, marker);
        out.name = (firstName + " " + lastName).trim();
        return out;
    }

    private static String readSearchString(byte[] data, int marker) {
        if (marker + 2 > data.length) {
            return "";
        }
        int len = getWordLE(data, marker);
        marker += 2;
        if (len < 0 || marker + len > data.length) {
            return "";
        }
        return new String(data, marker, len, StandardCharsets.ISO_8859_1);
    }

    private static HostPort parseHostPort(String reconnectServer) {
        String s = reconnectServer == null ? "" : reconnectServer.trim();
        int idx = s.lastIndexOf(':');
        if (idx <= 0 || idx >= s.length() - 1) {
            return new HostPort(s, 5190);
        }
        try {
            return new HostPort(s.substring(0, idx), Integer.parseInt(s.substring(idx + 1)));
        } catch (NumberFormatException ex) {
            return new HostPort(s.substring(0, idx), 5190);
        }
    }

    private static byte[] hex(String csv) {
        String[] parts = csv.split(",");
        byte[] out = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = (byte) Integer.parseInt(parts[i].trim(), 16);
        }
        return out;
    }

    private static void writeWord(ByteArrayOutputStream out, int value, boolean little) {
        if (little) {
            out.write(value & 0xFF);
            out.write((value >>> 8) & 0xFF);
        } else {
            out.write((value >>> 8) & 0xFF);
            out.write(value & 0xFF);
        }
    }

    private static void writeDword(ByteArrayOutputStream out, int value, boolean little) {
        if (little) {
            out.write(value & 0xFF);
            out.write((value >>> 8) & 0xFF);
            out.write((value >>> 16) & 0xFF);
            out.write((value >>> 24) & 0xFF);
        } else {
            out.write((value >>> 24) & 0xFF);
            out.write((value >>> 16) & 0xFF);
            out.write((value >>> 8) & 0xFF);
            out.write(value & 0xFF);
        }
    }

    private static void putWord(byte[] data, int off, int value) {
        data[off] = (byte) ((value >>> 8) & 0xFF);
        data[off + 1] = (byte) (value & 0xFF);
    }

    private static void putDword(byte[] data, int off, int value) {
        data[off] = (byte) ((value >>> 24) & 0xFF);
        data[off + 1] = (byte) ((value >>> 16) & 0xFF);
        data[off + 2] = (byte) ((value >>> 8) & 0xFF);
        data[off + 3] = (byte) (value & 0xFF);
    }

    private static int getWord(byte[] data, int off) {
        return ((data[off] & 0xFF) << 8) | (data[off + 1] & 0xFF);
    }

    private static int getWordLE(byte[] data, int off) {
        return ((data[off + 1] & 0xFF) << 8) | (data[off] & 0xFF);
    }

    private static int getDwordLE(byte[] data, int off) {
        return ((data[off + 3] & 0xFF) << 24)
                | ((data[off + 2] & 0xFF) << 16)
                | ((data[off + 1] & 0xFF) << 8)
                | (data[off] & 0xFF);
    }

    private static int getByte(byte[] data, int off) {
        return data[off] & 0xFF;
    }

    private static String hexWord(int value) {
        return "0x" + String.format("%04X", value & 0xFFFF);
    }

    private static String toHex(byte[] data) {
        if (data == null || data.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(String.format("%02X", b & 0xFF));
        }
        return sb.toString();
    }

    private static final class HostPort {
        final String host;
        final int port;

        HostPort(String host, int port) {
            this.host = host;
            this.port = port;
        }
    }

    private static final class SearchMetaReply {
        boolean isLast;
        String resultUin = "";
        String nick = "";
        String name = "";
        String email = "";
    }
}