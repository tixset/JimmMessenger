package org.jimm.android.net;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.Contact;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

final class DirectFileTransferSender {
    private final String selfUin;
    private final Contact contact;

    DirectFileTransferSender(String selfUin, Contact contact) {
        this.selfUin = selfUin;
        this.contact = contact;
    }

    void sendFile(File file) throws IOException {
        String targetIp = contact.getDcInternalIp();
        if (targetIp == null || targetIp.isEmpty()) {
            targetIp = contact.getDcExternalIp();
        }
        if (targetIp == null || targetIp.isEmpty() || contact.getDcPort() <= 0) {
            throw new IOException("No direct connection address for contact");
        }

        try (Socket socket = new Socket(targetIp, contact.getDcPort());
             InputStream in = socket.getInputStream();
             OutputStream out = socket.getOutputStream();
             FileInputStream fis = new FileInputStream(file)) {

            int localPort = socket.getLocalPort();
            byte[] localIp = socket.getLocalAddress().getAddress();

            writeDcPacket(out, buildDcInit(localPort, localIp));
            byte[] firstAck = readDcPayload(in);
            if (firstAck.length < 4 || getDword(firstAck, 0) != 0x01000000) {
                throw new IOException("Unexpected DC init ACK");
            }
            writeDcPacket(out, dword(0x01000000));

            writeDcPacket(out, buildFileInit((int) file.length()));
            byte[] secondAck = readDcPayload(in);
            if (secondAck.length < 1 || getByte(secondAck, 0) != 0x01) {
                throw new IOException("Unexpected file init ACK");
            }

            writeDcPacket(out, buildFileStart(file.getName(), (int) file.length()));
            byte[] startAck = readDcPayload(in);
            if (startAck.length < 14 || getByte(startAck, 0) != 0x03 || getByte(startAck, 13) != 0x01) {
                throw new IOException("Unexpected file start ACK");
            }

            byte[] chunk = new byte[2048];
            int read;
            while ((read = fis.read(chunk)) >= 0) {
                byte[] payload = new byte[1 + read];
                payload[0] = 0x06;
                if (read > 0) {
                    System.arraycopy(chunk, 0, payload, 1, read);
                }
                writeDcPacket(out, payload);
                if (read == 0) {
                    break;
                }
            }
        }
    }

    private byte[] buildDcInit(int localPort, byte[] localIp) {
        byte[] dcpacket = new byte[48];
        int marker = 0;
        dcpacket[marker++] = (byte) 0xFF;
        putDwordLE(dcpacket, marker, 8);
        marker += 4;
        putWordBE(dcpacket, marker, 0x2B00);
        marker += 2;
        putDwordLE(dcpacket, marker, parseUin(contact.getUin()));
        marker += 4;
        putWordBE(dcpacket, marker, 0x0000);
        marker += 2;
        putDwordLE(dcpacket, marker, localPort);
        marker += 4;
        putDwordLE(dcpacket, marker, parseUin(selfUin));
        marker += 4;
        if (localIp != null && localIp.length >= 4) {
            System.arraycopy(localIp, 0, dcpacket, marker, 4);
        }
        marker += 4;
        putDwordBE(dcpacket, marker, 0xA9FE0000);
        marker += 4;
        dcpacket[marker++] = 0x04;
        putDwordLE(dcpacket, marker, localPort);
        marker += 4;
        putDwordLE(dcpacket, marker, contact.getDcAuthCookie());
        marker += 4;
        putDwordBE(dcpacket, marker, 0x50000000);
        marker += 4;
        putDwordBE(dcpacket, marker, 0x03000000);
        marker += 4;
        putDwordBE(dcpacket, marker, 0x00000000);
        return dcpacket;
    }

    private byte[] buildFileInit(int fileSize) {
        byte[] nick = (selfUin == null ? "" : selfUin).getBytes();
        byte[] buf = new byte[17 + 2 + nick.length + 1];
        int marker = 0;
        buf[marker++] = 0x00;
        putDwordBE(buf, marker, 0x00000000);
        marker += 4;
        putDwordLE(buf, marker, 1);
        marker += 4;
        putDwordLE(buf, marker, fileSize);
        marker += 4;
        putDwordLE(buf, marker, 64);
        marker += 4;
        buf[marker++] = (byte) (nick.length + 1);
        buf[marker++] = 0x00;
        System.arraycopy(nick, 0, buf, marker, nick.length);
        marker += nick.length;
        buf[marker] = 0x00;
        return buf;
    }

    private byte[] buildFileStart(String fileName, int fileSize) {
        byte[] file = (fileName == null ? "file.bin" : fileName).getBytes();
        byte[] buf = new byte[14 + 2 + file.length + 1 + 3];
        int marker = 0;
        buf[marker++] = 0x02;
        buf[marker++] = 0x00;
        buf[marker++] = (byte) (file.length + 1);
        buf[marker++] = 0x00;
        System.arraycopy(file, 0, buf, marker, file.length);
        marker += file.length;
        buf[marker++] = 0x00;
        putWordBE(buf, marker, 0x0100);
        marker += 2;
        buf[marker++] = 0x00;
        putDwordLE(buf, marker, fileSize);
        marker += 4;
        putDwordBE(buf, marker, 0x00000000);
        marker += 4;
        putDwordLE(buf, marker, 0x00000064);
        return buf;
    }

    private static void writeDcPacket(OutputStream out, byte[] payload) throws IOException {
        int len = payload.length;
        byte[] header = new byte[2];
        header[0] = (byte) (len & 0xFF);
        header[1] = (byte) ((len >>> 8) & 0xFF);
        out.write(header);
        out.write(payload);
        out.flush();
    }

    private static byte[] readDcPayload(InputStream in) throws IOException {
        int l0 = in.read();
        int l1 = in.read();
        if (l0 < 0 || l1 < 0) {
            throw new IOException("DC socket closed");
        }
        int len = (l0 & 0xFF) | ((l1 & 0xFF) << 8);
        byte[] payload = new byte[len];
        int off = 0;
        while (off < len) {
            int read = in.read(payload, off, len - off);
            if (read < 0) {
                throw new IOException("Unexpected EOF in DC payload");
            }
            off += read;
        }
        return payload;
    }

    private static int parseUin(String uin) {
        try {
            long parsed = Long.parseLong(uin == null ? "0" : uin);
            return (int) parsed;
        } catch (NumberFormatException ex) {
            AppLogger.logWarn("FILE", "Invalid UIN in direct transfer path: '" + uin + "'", ex);
            return 0;
        }
    }

    private static int getByte(byte[] b, int o) {
        return b[o] & 0xFF;
    }

    private static int getDword(byte[] b, int o) {
        return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF);
    }

    private static byte[] dword(int val) {
        byte[] out = new byte[4];
        putDwordBE(out, 0, val);
        return out;
    }

    private static void putWordBE(byte[] buf, int offset, int value) {
        buf[offset] = (byte) ((value >>> 8) & 0xFF);
        buf[offset + 1] = (byte) (value & 0xFF);
    }

    private static void putDwordBE(byte[] buf, int offset, int value) {
        buf[offset] = (byte) ((value >>> 24) & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 16) & 0xFF);
        buf[offset + 2] = (byte) ((value >>> 8) & 0xFF);
        buf[offset + 3] = (byte) (value & 0xFF);
    }

    private static void putDwordLE(byte[] buf, int offset, int value) {
        buf[offset] = (byte) (value & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 8) & 0xFF);
        buf[offset + 2] = (byte) ((value >>> 16) & 0xFF);
        buf[offset + 3] = (byte) ((value >>> 24) & 0xFF);
    }
}
