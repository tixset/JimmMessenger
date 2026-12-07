package org.jimm.legacy.protocol;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class XtrazStatus {
    private static final byte[] PLUGIN_GUID = {
            0x3B, 0x60, (byte) 0xB3, (byte) 0xEF, (byte) 0xD8, 0x2A, 0x6C, 0x45,
            (byte) 0xA4, (byte) 0xE0, (byte) 0x9C, 0x5A, 0x5E, 0x67, (byte) 0xE8, 0x65
    };
    private static final byte[] SERVER_RELAY_GUID = {
            0x09, 0x46, 0x13, 0x49, 0x4C, 0x7F, 0x11, (byte) 0xD1,
            (byte) 0x82, 0x22, 0x44, 0x45, 0x53, 0x54, 0, 0
    };
    private static final byte[] PLUGIN_NAME =
            "Script Plug-in: Remote Notification Arrive".getBytes(StandardCharsets.US_ASCII);
    private static final int MAX_XML_BYTES = 4096;

    private XtrazStatus() {}

    public record Request(int sequence) {}

    public static Request readRequest(byte[] rendezvous, byte[] cookie, String sender) {
        if (rendezvous == null || rendezvous.length < 26 || cookie.length != 8
                || ByteUtil.getWord(rendezvous, 0) != 0
                || !matches(rendezvous, 2, cookie) || !matches(rendezvous, 10, SERVER_RELAY_GUID)) {
            return null;
        }
        int offset = 26;
        while (offset + 4 <= rendezvous.length) {
            int type = ByteUtil.getWord(rendezvous, offset);
            int length = ByteUtil.getWord(rendezvous, offset + 2);
            offset += 4;
            if (length > rendezvous.length - offset) {
                return null;
            }
            if (type == 0x2711) {
                return readPlugin(Arrays.copyOfRange(rendezvous, offset, offset + length), sender);
            }
            offset += length;
        }
        return null;
    }

    private record Script(int sequence, String xml) {}

    private static Request readPlugin(byte[] message, String sender) {
        Script script = readScript(message);
        if (script == null || sender == null || !sender.matches("[0-9]{1,10}")) return null;
        String xml = unescape(script.xml());
        if (!xml.startsWith("<N>") || !xml.contains("<PluginID>srvMng</PluginID>")
                || !xml.contains("<id>cAwaySrv</id>") || !xml.contains("<id>AwayStat</id>")
                || !xml.contains("<senderId>" + sender + "</senderId>")) {
            return null;
        }
        return new Request(script.sequence());
    }

    private static Script readScript(byte[] message) {
        if (message.length < 54) {
            return null;
        }
        int secondChunk = 2 + word(message, 0);
        if (secondChunk < 29 || secondChunk + 2 > message.length) {
            return null;
        }
        int body = secondChunk + 2 + word(message, secondChunk);
        if (body + 8 > message.length || word(message, body) != 0x001A) {
            return null;
        }
        int plugin = body + 8 + word(message, body + 6);
        if (plugin + 20 > message.length || !matches(message, plugin + 2, PLUGIN_GUID)
                || word(message, plugin + 18) != 8) {
            return null;
        }
        int payload = plugin + 2 + word(message, plugin);
        if (payload < plugin + 20 || payload + 8 > message.length) {
            return null;
        }
        long size = ByteUtil.getDWordAsLong(message, payload, false);
        long textLength = ByteUtil.getDWordAsLong(message, payload + 4, false);
        if (size != textLength + 4 || textLength > MAX_XML_BYTES || textLength > message.length - payload - 8) {
            return null;
        }
        String xml = new String(message, payload + 8, (int) textLength, StandardCharsets.UTF_8);
        return new Script(word(message, secondChunk - 2), xml);
    }

    public record Response(String title, String description) {}

    public static Response readResponse(byte[] ack, byte[] cookie, String sender, int sequence) {
        if (ack == null || cookie.length != 8 || ack.length < 13 || !matches(ack, 0, cookie)
                || ByteUtil.getWord(ack, 8) != 2) return null;
        int nameLength = ack[10] & 255;
        int kind = 11 + nameLength;
        if (kind + 2 > ack.length || ByteUtil.getWord(ack, kind) != 3
                || !new String(ack, 11, nameLength, StandardCharsets.US_ASCII).equals(sender)) return null;
        Script script = readScript(Arrays.copyOfRange(ack, kind + 2, ack.length));
        if (script == null || script.sequence() != sequence) return null;
        String result = element(script.xml(), "RES");
        if (result == null) return null;
        String root = element(unescape(result), "Root");
        if (root == null || !sender.equals(element(root, "uin"))) return null;
        String title = element(root, "title");
        String description = element(root, "desc");
        return new Response(title == null ? "" : unescape(title),
                description == null ? "" : unescape(description));
    }

    public static byte[] query(byte[] cookie, String recipient, int sequence, String ownUin) {
        byte[] name = recipient.getBytes(StandardCharsets.US_ASCII);
        String notify = "<srv><id>cAwaySrv</id><req><id>AwayStat</id><trans>1</trans><senderId>"
                + ownUin + "</senderId></req></srv>";
        String xml = "<N><QUERY>" + escape("<Q><PluginID>srvMng</PluginID></Q>")
                + "</QUERY><NOTIFY>" + escape(notify) + "</NOTIFY></N>";
        byte[] plugin = script(sequence, xml, false);
        ByteBuffer data = ByteBuffer.allocate(11 + name.length + 4 + 26 + 10 + 4 + plugin.length);
        data.put(cookie).putShort((short) 2).put((byte) name.length).put(name);
        data.putShort((short) 5).putShort((short) (40 + plugin.length));
        data.putShort((short) 0).put(cookie).put(SERVER_RELAY_GUID);
        data.putShort((short) 0x000A).putShort((short) 2).putShort((short) 1);
        data.putShort((short) 0x000F).putShort((short) 0);
        data.putShort((short) 0x2711).putShort((short) plugin.length).put(plugin);
        return data.array();
    }

    public static byte[] reply(byte[] cookie, String recipient, Request request, String ownUin,
                               QipXStatus status, String description) {
        byte[] name = recipient.getBytes(StandardCharsets.US_ASCII);
        byte[] plugin = script(request.sequence(), responseXml(ownUin, status, description), true);
        return ByteBuffer.allocate(13 + name.length + plugin.length).put(cookie).putShort((short) 2)
                .put((byte) name.length).put(name).putShort((short) 3).put(plugin).array();
    }

    private static byte[] script(int sequence, String text, boolean reply) {
        byte[] xml = text.getBytes(StandardCharsets.UTF_8);
        int pluginHeader = 37 + PLUGIN_NAME.length;
        ByteBuffer data = ByteBuffer.allocate(54 + 2 + pluginHeader + 8 + xml.length).order(ByteOrder.LITTLE_ENDIAN);
        data.putShort((short) 27).putShort((short) (reply ? 9 : 10));
        data.put(new byte[16]).putShort((short) 0).put((byte) (reply ? 1 : 3)).putInt(0)
                .putShort((short) sequence).putShort((short) 14)
                .putShort((short) sequence).put(new byte[12])
                .putShort((short) 0x001A).putShort((short) 0).putShort((short) (reply ? 0 : 1))
                .putShort((short) 1).put((byte) 0);
        data.putShort((short) pluginHeader).put(PLUGIN_GUID)
                .putShort((short) 8).putInt(PLUGIN_NAME.length).put(PLUGIN_NAME);
        data.put(reply ? new byte[] {0, 0, 1, 0} : new byte[4]).put(new byte[11]);
        data.putInt(xml.length + 4).putInt(xml.length).put(xml);
        return data.array();
    }

    private static String element(String xml, String tag) {
        String startTag = "<" + tag + ">";
        int start = xml.indexOf(startTag);
        if (start < 0) return null;
        start += startTag.length();
        int end = xml.indexOf("</" + tag + ">", start);
        return end < 0 ? null : xml.substring(start, end);
    }

    private static String unescape(String text) {
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&");
    }

    private static String responseXml(String uin, QipXStatus status, String description) {
        String body = "<ret event='OnRemoteNotification'><srv><id>cAwaySrv</id><val srv_id='cAwaySrv'>"
                + "<Root><CASXtraSetAwayMessage></CASXtraSetAwayMessage><uin>" + uin
                + "</uin><index>" + status.ordinal() + "</index><title>" + escape(status.label())
                + "</title><desc>" + escape(description) + "</desc></Root></val></srv></ret>";
        return "<NR><RES>" + escape(body) + "</RES></NR>";
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private static int word(byte[] data, int index) {
        return ByteUtil.getWord(data, index, false);
    }

    private static boolean matches(byte[] data, int offset, byte[] expected) {
        for (int i = 0; i < expected.length; i++) {
            if (data[offset + i] != expected[i]) {
                return false;
            }
        }
        return true;
    }
}
