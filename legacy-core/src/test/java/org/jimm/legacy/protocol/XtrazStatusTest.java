package org.jimm.legacy.protocol;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class XtrazStatusTest {
    @Test
    public void readsQipAwayStatRequestAndRejectsAnUnrelatedSender() {
        byte[] cookie = {1, 2, 3, 4, 5, 6, 7, 8};
        byte[] rendezvous = qipRequest(cookie);
        XtrazStatus.Request request = XtrazStatus.readRequest(rendezvous, cookie, "123");
        assertNotNull(request);
        assertEquals(0xfffe, request.sequence());
        assertNull(XtrazStatus.readRequest(rendezvous, cookie, "456"));
        assertNull(XtrazStatus.readRequest(rendezvous, new byte[8], "123"));
    }

    @Test
    public void writesTheAckCookieAndEscapesUserProvidedText() {
        byte[] cookie = {1, 2, 3, 4, 5, 6, 7, 8};
        byte[] reply = XtrazStatus.reply(cookie, "123", new XtrazStatus.Request(0xfffe),
                "456", QipXStatus.ANGRY, "\u0401 & <test>");
        ByteBuffer data = ByteBuffer.wrap(reply);
        assertEquals(ByteBuffer.wrap(cookie).getLong(), data.getLong());
        assertEquals(2, data.getShort());
        assertEquals(3, data.get());
        data.position(data.position() + 3);
        assertEquals(3, data.getShort());
        String xml = new String(reply, StandardCharsets.UTF_8);
        assertTrue(xml.contains("&lt;index&gt;1&lt;/index&gt;"));
        assertTrue(xml.contains("\u0401 &amp;amp; &amp;lt;test&amp;gt;"));
    }

    @Test
    public void buildsQueryAndParsesMatchingReply() {
        byte[] cookie = {1, 2, 3, 4, 5, 6, 7, 8};
        byte[] query = XtrazStatus.query(cookie, "456", 123, "123");
        ByteBuffer data = ByteBuffer.wrap(query);
        data.position(14);
        assertEquals(5, data.getShort());
        assertEquals(data.remaining() - 2, data.getShort());
        byte[] rendezvous = new byte[data.remaining()];
        data.get(rendezvous);
        XtrazStatus.Request request = XtrazStatus.readRequest(rendezvous, cookie, "123");
        assertNotNull(request);
        byte[] reply = XtrazStatus.reply(cookie, "456", request, "456", QipXStatus.ANGRY, "Custom & <text>");
        assertEquals(new XtrazStatus.Response("Angry", "Custom & <text>"),
                XtrazStatus.readResponse(reply, cookie, "456", 123));
        assertNull(XtrazStatus.readResponse(reply, cookie, "456", 124));
    }

    private static byte[] qipRequest(byte[] cookie) {
        byte[] xml = ("<N><QUERY>&lt;Q&gt;&lt;PluginID&gt;srvMng&lt;/PluginID&gt;&lt;/Q&gt;</QUERY>"
                + "<NOTIFY>&lt;srv&gt;&lt;id&gt;cAwaySrv&lt;/id&gt;&lt;req&gt;&lt;id&gt;AwayStat&lt;/id&gt;"
                + "&lt;senderId&gt;123&lt;/senderId&gt;&lt;/req&gt;&lt;/srv&gt;</NOTIFY></N>")
                .getBytes(StandardCharsets.UTF_8);
        byte[] pluginName = "Script Plug-in: Remote Notification Arrive".getBytes(StandardCharsets.US_ASCII);
        ByteBuffer plugin = ByteBuffer.allocate(54 + 2 + 79 + 8 + xml.length).order(ByteOrder.LITTLE_ENDIAN);
        plugin.putShort((short) 27).putShort((short) 10).put(new byte[16]).putShort((short) 0)
                .put((byte) 3).putInt(0).putShort((short) 0xfffe).putShort((short) 14)
                .putShort((short) 0xfffe).put(new byte[12]).putShort((short) 0x1A)
                .putShort((short) 0).putShort((short) 1).putShort((short) 1).put((byte) 0)
                .putShort((short) 79).put(hex("3B60B3EFD82A6C45A4E09C5A5E67E865"))
                .putShort((short) 8).putInt(pluginName.length).put(pluginName).put(new byte[15])
                .putInt(xml.length + 4).putInt(xml.length).put(xml);
        return ByteBuffer.allocate(30 + plugin.position()).putShort((short) 0).put(cookie)
                .put(hex("094613494C7F11D18222444553540000")).putShort((short) 0x2711)
                .putShort((short) plugin.position()).put(plugin.array(), 0, plugin.position()).array();
    }

    private static byte[] hex(String value) {
        byte[] bytes = new byte[value.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        }
        return bytes;
    }
}
