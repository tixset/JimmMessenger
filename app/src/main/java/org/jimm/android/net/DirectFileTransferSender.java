package org.jimm.android.net;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.Contact;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

final class DirectFileTransferSender {
    private final String selfUin;
    private final Contact contact;

    DirectFileTransferSender(String selfUin, Contact contact) {
        this.selfUin = selfUin;
        this.contact = contact;
    }

    void sendFile(InputStream source, String name, int size, FileTransferTask task) throws IOException {
        if (name.getBytes(StandardCharsets.UTF_8).length > 254) throw new IOException("Filename is too long");
        try (Socket socket = connect(task);
             InputStream in = socket.getInputStream();
             OutputStream out = socket.getOutputStream()) {
            socket.setSoTimeout(75_000);

            int localPort = socket.getLocalPort();
            byte[] localIp = socket.getLocalAddress().getAddress();

            writeDcPacket(out, buildDcInit(localPort, localIp));
            byte[] firstAck = readDcPayload(in);
            if (firstAck.length < 4 || getDword(firstAck, 0) != 0x01000000) {
                throw new IOException("Unexpected DC init ACK");
            }
            writeDcPacket(out, dword(0x01000000));

            writeDcPacket(out, buildFileInit(size));
            byte[] secondAck = readDcPayload(in);
            if (secondAck.length < 1 || getByte(secondAck, 0) != 0x01) {
                throw new IOException("Unexpected file init ACK");
            }

            writeDcPacket(out, buildFileStart(name, size));
            byte[] startAck;
            try {
                startAck = readDcPayload(in);
            } catch (java.io.EOFException ex) {
                throw new IOException("Recipient declined or connection was lost before acceptance", ex);
            }
            if (startAck.length < 14 || getByte(startAck, 0) != 0x03 || getByte(startAck, 13) != 0x01) {
                throw new IOException("Unexpected file start ACK");
            }

            byte[] chunk = new byte[2048];
            task.report(0, size);
            int lastPercent = 0;
            for (int remaining = size; remaining > 0;) {
                task.checkCancelled();
                int read = source.read(chunk, 0, Math.min(chunk.length, remaining));
                if (read < 0) throw new IOException("Source file ended before its reported size");
                if (read == 0) continue;
                byte[] payload = new byte[1 + read];
                payload[0] = 0x06;
                System.arraycopy(chunk, 0, payload, 1, read);
                writeDcPacket(out, payload);
                remaining -= read;
                int percent = (int) ((size - (long) remaining) * 100 / size);
                if (percent != lastPercent) {
                    task.report(size - remaining, size);
                    lastPercent = percent;
                }
            }
        }
    }

    private Socket connect(FileTransferTask task) throws IOException {
        int port = contact.getDcPort();
        if (port < 1 || port > 65535) throw new IOException("Contact has no direct file transfer endpoint");
        IOException failure = new IOException("Contact has no direct file transfer address");
        String previous = null;
        for (String address : new String[]{contact.getDcInternalIp(), contact.getDcExternalIp()}) {
            if (address == null || address.isEmpty() || address.equals("0.0.0.0") || address.equals(previous)) continue;
            previous = address;
            Socket socket = new Socket();
            try {
                task.setSocket(socket);
                socket.connect(new InetSocketAddress(address, port), 5_000);
                return socket;
            } catch (IOException ex) {
                try {
                    socket.close();
                } catch (IOException closeError) {
                    ex.addSuppressed(closeError);
                }
                task.checkCancelled();
                failure = ex;
            }
        }
        throw failure;
    }

    private byte[] buildDcInit(int localPort, byte[] localIp) {
        byte[] dcpacket = new byte[50];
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
        byte[] nick = (selfUin == null ? "" : selfUin).getBytes(StandardCharsets.UTF_8);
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
        byte[] file = (fileName == null ? "file.bin" : fileName).getBytes(StandardCharsets.UTF_8);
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
            throw new java.io.EOFException("DC socket closed");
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
