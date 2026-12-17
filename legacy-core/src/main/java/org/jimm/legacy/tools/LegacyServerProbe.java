package org.jimm.legacy.tools;

import org.jimm.legacy.protocol.FromIcqSrvPacket;
import org.jimm.legacy.protocol.SnacPacket;
import org.jimm.legacy.protocol.ToIcqSrvPacket;
import org.jimm.legacy.transport.LegacyIcqSession;
import org.jimm.legacy.transport.MainSession;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class LegacyServerProbe {
    private static final int SEARCH_TLV_UIN = 0x0136;
    private static final int SEARCH_TLV_NICK = 0x0154;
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

    private LegacyServerProbe() {
    }

    public static void main(String[] args) throws Exception {
        Config cfg = Config.fromArgs(args);
        if (cfg.uin.isEmpty() || cfg.password.isEmpty() || cfg.host.isBlank()) {
            System.err.println("Usage: --uin=... --password=... --host=oscar.example.com [--port=5190] [--search=100002,100003]");
            System.exit(2);
        }

        System.out.println("== Legacy server probe ==");
        System.out.println("target=" + cfg.host + ":" + cfg.port + " uin=" + cfg.uin + " secure=" + cfg.secureLogin);

        LegacyIcqSession auth = new LegacyIcqSession();
        auth.connect(cfg.host, cfg.port, cfg.timeoutMs);
        LegacyIcqSession.AuthCookie cookie = auth.requestAuthCookie(cfg.uin, cfg.password, cfg.secureLogin,
                stage -> System.out.println("[AUTH] " + stage));
        auth.close();

        HostPort reconnect = parseHostPort(cookie.getServer(), cfg.host, cfg.port);
        System.out.println("[AUTH] reconnect=" + reconnect.host + ":" + reconnect.port);
        System.out.println("[AUTH] Using UIN=" + cfg.uin + " for main session queries");

        MainSession main = new MainSession();
        ProbeState state = new ProbeState();
        installHandlers(main, state);

        System.out.println("[CONN] Connecting with cookie...");
        main.connectWithCookie(reconnect.host, reconnect.port, cfg.timeoutMs, cookie.getCookie());
        System.out.println("[CONN] Connected, reader thread started");

        System.out.println("[INIT] Sending initial SNACs...");
        sendInitialSnacs(main, cfg.uin);
        System.out.println("[INIT] Sent initial SNACs, NO WAIT before search...");

        // TEMP: Skip presencewait to try search immediately  
        // Thread.sleep(cfg.afterLoginWaitMs);
        System.out.println("[STATUS] Skipping presence check");

        System.out.println("[SEARCH] Starting search queries...");
        for (String query : cfg.searchQueries) {
            System.out.println("[SEARCH] Query: " + query);
            // Only run one variant per query for now to avoid connection close
            runSearch(main, cfg.uin, state, query, true, true, cfg.searchTimeoutMs);
            // Uncomment after debugging:
            // runSearch(main, cfg.uin, state, query, true, false, cfg.searchTimeoutMs);
            // runSearch(main, cfg.uin, state, query, false, false, cfg.searchTimeoutMs);
        }
        System.out.println("[SEARCH] All queries completed");

        long t0 = System.currentTimeMillis();
        main.disconnect();
        long disconnectMs = System.currentTimeMillis() - t0;
        System.out.println("[DISCONNECT] tookMs=" + disconnectMs);

        System.out.println("\n== Summary ==");
        System.out.println("presenceEvents=" + (state.onlineEvents.get() + state.offlineEvents.get()));
        System.out.println("searchZeroResultsSeen=" + state.searchZeroResultsSeen.get());
        System.out.println("disconnectMs=" + disconnectMs);
    }

    private static void installHandlers(MainSession main, ProbeState state) {
        main.getDispatcher().setSnacHandler(packet -> {
            System.out.println("[SNAC] <- family=" + hexWord(packet.getFamily()) + " cmd=" + hexWord(packet.getCommand()) + " len=" + packet.getData().length);
            if (packet.getFamily() == 0x0003 && packet.getCommand() == 0x000B) {
                String uin = parseStatusUin(packet.getData());
                if (!uin.isEmpty()) {
                    state.seenContacts.add(uin);
                }
                state.onlineEvents.incrementAndGet();
                System.out.println("[SNAC] BuddyArrived uin=" + (uin.isEmpty() ? "?" : uin));
            }
            if (packet.getFamily() == 0x0003 && packet.getCommand() == 0x000C) {
                String uin = parseStatusUin(packet.getData());
                if (!uin.isEmpty()) {
                    state.seenContacts.add(uin);
                }
                state.offlineEvents.incrementAndGet();
                System.out.println("[SNAC] BuddyDeparted uin=" + (uin.isEmpty() ? "?" : uin));
            }
        });

        main.getDispatcher().setFromIcqSrvHandler(packet -> {
            System.out.println("[FROM_ICQSRV] subcmd=" + packet.getSubcommand() + " len=" + packet.getData().length);
            if (packet.getSubcommand() != FromIcqSrvPacket.SRV_META_SUBCMD) {
                return;
            }
            SearchProbe active = state.activeSearch;
            if (active == null) {
                System.out.println("[FROM_ICQSRV] Meta reply but no active search");
                return;
            }
            SearchMetaReply reply = parseSearchMeta(packet.getData());
            if (reply == null) {
                return;
            }
            active.addReply(reply);
        });
    }

    private static void runSearch(MainSession main,
                                  String selfUin,
                                  ProbeState state,
                                  String query,
                                  boolean includeOnlineTlv,
                                  boolean onlineOnly,
                                  int timeoutMs) throws IOException, InterruptedException {
        SearchProbe probe = new SearchProbe(query, includeOnlineTlv, onlineOnly);
        state.activeSearch = probe;
        sendSearch(main, selfUin, query, includeOnlineTlv, onlineOnly);
        System.out.println("[SEARCH] query='" + query + "' includeOnlineTlv=" + includeOnlineTlv + " onlineOnly=" + onlineOnly);

        boolean done = probe.await(timeoutMs);
        state.activeSearch = null;

        if (!done) {
            System.out.println("[SEARCH] timeout");
            state.searchZeroResultsSeen.set(true);
            return;
        }

        System.out.println("[SEARCH] replies=" + probe.replies.size() + " results=" + probe.resultCount + " successBytes=" + probe.successBytes());
        if (probe.resultCount == 0) {
            state.searchZeroResultsSeen.set(true);
        }
    }

    private static void sendSearch(MainSession main,
                                   String selfUin,
                                   String query,
                                   boolean includeOnlineTlv,
                                   boolean onlineOnly) throws IOException {
        System.out.println("[SEARCH] Sending: query='" + query + "' uin=" + selfUin + " includeOnlineTlv=" + includeOnlineTlv + " onlineOnly=" + onlineOnly);
        String normalized = query == null ? "" : query.trim();
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        if (normalized.matches("\\d+")) {
            writeWord(payload, 0x0569, true);
            writeWord(payload, SEARCH_TLV_UIN, true);
            writeWord(payload, 0x0004, true);
            writeDword(payload, (int) Long.parseLong(normalized), true);
        } else {
                writeWord(payload, 0x5F05, true);
            writeAsciizSearchTlv(payload, SEARCH_TLV_NICK, normalized);
        }
        // IMPORTANT: Always include SEARCH_TLV_ONLY_ONLINE like IcqGateway does (even if off)
        writeWord(payload, SEARCH_TLV_ONLY_ONLINE, true);
        writeWord(payload, 1, true);
        payload.write(onlineOnly ? 1 : 0);

        System.out.println("[SEARCH] Building packet with reference=0x0002...");
        ToIcqSrvPacket packet = main.getSession().buildToIcqSrvPacket(0x0002, selfUin,
                ToIcqSrvPacket.CLI_META_SUBCMD, payload.toByteArray());
        System.out.println("[SEARCH] Packet built, sending...");
        try {
            main.sendPacket(packet);
            System.out.println("[SEARCH] Sent search packet, payload size=" + payload.size());
        } catch (Exception ex) {
            System.out.println("[SEARCH] ERROR sending: " + ex.getClass().getSimpleName() + ": " + ex.getMessage());
            throw new IOException(ex);
        }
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
        out.replyType = replyType;
        out.isLast = (replyType == 0xAE01);
        out.successByte = getByte(data, 2);

        if (out.successByte != 0x0A) {
            return out;
        }

        int marker = 5;
        if (marker + 4 > data.length) {
            return out;
        }

        String uin = String.valueOf(getDwordLE(data, marker) & 0xFFFFFFFFL);
        marker += 4;

        String nick = readSearchString(data, marker);
        marker += 2 + getWordLE(data, marker);
        String firstName = readSearchString(data, marker);
        marker += 2 + getWordLE(data, marker);
        String lastName = readSearchString(data, marker);
        marker += 2 + getWordLE(data, marker);
        String email = readSearchString(data, marker);

        out.results.add("uin=" + uin + " nick='" + nick + "' name='" + (firstName + " " + lastName).trim() + "' email='" + email + "'");
        return out;
    }

    private static void sendInitialSnacs(MainSession main, String selfUin) throws IOException {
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
            writeWord(fv, v, false); // OSCAR protocol uses big-endian for SNAC family/version pairs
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

        ToIcqSrvPacket offlineReq = main.getSession().buildToIcqSrvPacket(0, selfUin,
                ToIcqSrvPacket.CLI_REQOFFLINEMSGS_SUBCMD, new byte[0]);
        main.sendPacket(offlineReq);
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
        // TLV 0x0006 (OServiceUserInfoStatus) = Online (0x00000000)
        // All OSCAR TLV headers are big-endian
        writeWord(status, 0x0006, false);  // TLV type BE
        writeWord(status, 4, false);       // TLV length BE
        writeDword(status, 0x00000000, false); // status = Online, BE
        sendSnac(main, 0x0001, 0x001E, status.toByteArray());
    }

    private static void sendSnac(MainSession main, int family, int command, byte[] data) throws IOException {
        SnacPacket p = new SnacPacket(family, command, command, new byte[0], data == null ? new byte[0] : data);
        p.setSequence(main.getSession().nextFlapSequence());
        main.sendPacket(p);
        System.out.println("[SNAC] -> family=" + hexWord(family) + " cmd=" + hexWord(command) + " len=" + (data == null ? 0 : data.length));
    }

    private static String hexWord(int val) {
        return "0x" + String.format("%04X", val & 0xFFFF);
    }

    private static String parseStatusUin(byte[] buf) {
        if (buf == null || buf.length < 1) {
            return "";
        }
        int uinLen = getByte(buf, 0);
        if (buf.length < 1 + uinLen) {
            return "";
        }
        return new String(buf, 1, uinLen, StandardCharsets.ISO_8859_1);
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

    private static HostPort parseHostPort(String reconnectServer, String fallbackHost, int fallbackPort) {
        if (reconnectServer == null || reconnectServer.trim().isEmpty()) {
            return new HostPort(fallbackHost, fallbackPort);
        }
        String s = reconnectServer.trim();
        int idx = s.lastIndexOf(':');
        if (idx <= 0 || idx >= s.length() - 1) {
            return new HostPort(s, fallbackPort);
        }
        String host = s.substring(0, idx);
        try {
            int port = Integer.parseInt(s.substring(idx + 1));
            return new HostPort(host, port);
        } catch (NumberFormatException ex) {
            return new HostPort(host, fallbackPort);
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

    private static void writeAsciizSearchTlv(ByteArrayOutputStream out, int type, String value) {
        byte[] raw = value == null ? new byte[0] : value.getBytes(StandardCharsets.ISO_8859_1);
        writeWord(out, type, true);
        writeWord(out, raw.length + 1, true);
        out.write(raw, 0, raw.length);
        out.write(0);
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

    private static final class Config {
        String host = "";
        int port = 5190;
        String uin = "";
        String password = "";
        boolean secureLogin = true;
        int timeoutMs = 120_000;
        int searchTimeoutMs = 8_000;
        int afterLoginWaitMs = 4_000;
        List<String> searchQueries = new ArrayList<>(Arrays.asList("100002", "100003"));

        static Config fromArgs(String[] args) {
            Config c = new Config();
            for (String arg : args) {
                if (!arg.startsWith("--") || !arg.contains("=")) {
                    continue;
                }
                String key = arg.substring(2, arg.indexOf('='));
                String value = arg.substring(arg.indexOf('=') + 1);
                switch (key) {
                    case "host":
                        c.host = value;
                        break;
                    case "port":
                        c.port = parseInt(value, c.port);
                        break;
                    case "uin":
                        c.uin = value;
                        break;
                    case "password":
                        c.password = value;
                        break;
                    case "secure-login":
                        c.secureLogin = Boolean.parseBoolean(value);
                        break;
                    case "timeout-ms":
                        c.timeoutMs = parseInt(value, c.timeoutMs);
                        break;
                    case "search-timeout-ms":
                        c.searchTimeoutMs = parseInt(value, c.searchTimeoutMs);
                        break;
                    case "after-login-wait-ms":
                        c.afterLoginWaitMs = parseInt(value, c.afterLoginWaitMs);
                        break;
                    case "search":
                        if (value.trim().isEmpty()) {
                            c.searchQueries = Collections.emptyList();
                        } else {
                            c.searchQueries = Arrays.asList(value.split(","));
                        }
                        break;
                    default:
                        break;
                }
            }
            return c;
        }

        private static int parseInt(String value, int fallback) {
            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException ex) {
                return fallback;
            }
        }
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
        int replyType;
        int successByte;
        boolean isLast;
        List<String> results = new ArrayList<>();
    }

    private static final class SearchProbe {
        final String query;
        final boolean includeOnlineTlv;
        final boolean onlineOnly;
        final List<SearchMetaReply> replies = new CopyOnWriteArrayList<>();
        final CountDownLatch done = new CountDownLatch(1);
        volatile int resultCount;

        SearchProbe(String query, boolean includeOnlineTlv, boolean onlineOnly) {
            this.query = query;
            this.includeOnlineTlv = includeOnlineTlv;
            this.onlineOnly = onlineOnly;
        }

        void addReply(SearchMetaReply reply) {
            replies.add(reply);
            resultCount += reply.results.size();
            for (String row : reply.results) {
                System.out.println("[SEARCH][RESULT] " + row);
            }
            if (reply.isLast || reply.successByte != 0x0A) {
                done.countDown();
            }
        }

        boolean await(long timeoutMs) throws InterruptedException {
            return done.await(timeoutMs, TimeUnit.MILLISECONDS);
        }

        String successBytes() {
            List<String> values = new ArrayList<>();
            for (SearchMetaReply reply : replies) {
                values.add(String.format("0x%02X", reply.successByte));
            }
            return values.toString();
        }
    }

    private static final class ProbeState {
        final AtomicInteger onlineEvents = new AtomicInteger();
        final AtomicInteger offlineEvents = new AtomicInteger();
        final AtomicBoolean searchZeroResultsSeen = new AtomicBoolean(false);
        final List<String> seenContacts = new CopyOnWriteArrayList<>();
        volatile SearchProbe activeSearch;
    }
}
