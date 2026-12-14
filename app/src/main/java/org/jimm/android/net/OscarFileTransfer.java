package org.jimm.android.net;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class OscarFileTransfer {
    static final byte[] CAPABILITY = {(byte) 0x09, 0x46, 0x13, 0x43, 0x4c, 0x7f, 0x11, (byte) 0xd1,
            (byte) 0x82, 0x22, 0x44, 0x45, 0x53, 0x54, 0, 0};
    static final int OFFER = 0, CANCEL = 1, ACCEPT = 2;
    static final int PROMPT = 0x0101, ACK = 0x0202, DONE = 0x0204;
    static final int RESUME = 0x0205, RESUME_REPLY = 0x0106, RESUME_ACK = 0x0207;
    private static final int MAGIC = 0x4F465432;
    static final int INITIAL_CHECKSUM = 0xffff0000;

    record Proposal(long cookie, String name, int size, int port, List<InetAddress> addresses,
                    InetAddress relayAddress, int sequence) {
        boolean relayed() { return relayAddress != null; }
    }

    static boolean isUsable(InetAddress ip) {
        return !ip.isAnyLocalAddress() && !ip.isLoopbackAddress() && !ip.isMulticastAddress()
                && !ip.isLinkLocalAddress();
    }

    static boolean matches(byte[] data) {
        return data.length >= 26 && Arrays.equals(CAPABILITY, Arrays.copyOfRange(data, 10, 26));
    }

    static byte[] message(String peer, long cookie, int action, byte[] address, int port,
                          String name, int size) throws IOException {
        return message(peer, cookie, action, address, port, name, size, 1, false);
    }

    static byte[] message(String peer, long cookie, int action, byte[] address, int port,
                          String name, int size, int sequence, boolean relay) throws IOException {
        var outer = new ByteArrayOutputStream();
        var out = new DataOutputStream(outer);
        byte[] uin = peer.getBytes(StandardCharsets.US_ASCII);
        out.writeLong(cookie);
        out.writeShort(2);
        out.writeByte(uin.length);
        out.write(uin);
        var inner = new ByteArrayOutputStream();
        var rv = new DataOutputStream(inner);
        rv.writeShort(action);
        rv.writeLong(cookie);
        rv.write(CAPABILITY);
        if (action == OFFER) {
            // 0x0003 can be rewritten by BOS with the observed address. Keep the LAN candidate in 0x0002.
            tlv(rv, 2, address);
            tlv(rv, 3, address);
            tlv(rv, 5, word(port));
            tlv(rv, 10, word(sequence));
            if (relay) {
                tlv(rv, 0x10, new byte[0]);
                byte[] complement = address.clone();
                for (int i = 0; i < complement.length; i++) complement[i] = (byte) ~complement[i];
                tlv(rv, 0x16, complement);
                tlv(rv, 0x17, word(~port));
            }
            var service = new ByteArrayOutputStream();
            var fields = new DataOutputStream(service);
            fields.writeShort(1);
            fields.writeShort(1);
            fields.writeInt(size);
            fields.write(name.getBytes(StandardCharsets.UTF_8));
            fields.writeByte(0);
            tlv(rv, 0x2711, service.toByteArray());
            tlv(rv, 0x2712, "UTF-8".getBytes(StandardCharsets.US_ASCII));
        } else if (action == CANCEL) {
            tlv(rv, 11, word(1));
        }
        tlv(out, 5, inner.toByteArray());
        return outer.toByteArray();
    }

    static Proposal readProposal(ByteBuffer packet, long cookie) throws IOException {
        ByteBuffer fields = packet.slice();
        if (fields.remaining() < 26 || (fields.getShort() & 0xFFFF) != OFFER
                || fields.getLong() != cookie) throw new IOException("Invalid file proposal header");
        byte[] capability = new byte[16];
        fields.get(capability);
        if (!Arrays.equals(capability, CAPABILITY)) throw new IOException("Invalid file proposal capability");
        int size = -1;
        int port = 0;
        int sequence = 1;
        boolean relay = false;
        InetAddress relayAddress = null;
        byte[] rawFilename = null;
        var charset = StandardCharsets.ISO_8859_1;
        List<InetAddress> addresses = new ArrayList<>();
        while (fields.hasRemaining()) {
            if (fields.remaining() < 4) throw new IOException("Truncated file proposal TLV header");
            int type = fields.getShort() & 0xFFFF;
            int length = fields.getShort() & 0xFFFF;
            if (length > fields.remaining()) throw new IOException("Truncated file proposal TLV value");
            ByteBuffer value = fields.slice();
            value.limit(length);
            fields.position(fields.position() + length);
            if ((type == 2 || type == 3 || type == 4) && length == 4) {
                byte[] bytes = new byte[4];
                value.get(bytes);
                InetAddress ip = InetAddress.getByAddress(bytes);
                if (isUsable(ip)) {
                    if (type == 2 && relayAddress == null) relayAddress = ip;
                    if (!addresses.contains(ip)) addresses.add(ip);
                }
            } else if (type == 5 && (length == 2 || length == 4)) {
                int candidate = length == 2 ? value.getShort() & 0xFFFF : value.getInt() & 0xFFFF;
                if (port != 0 && candidate != port) throw new IOException("Conflicting file proposal ports");
                port = candidate;
            } else if (type == 10 && length == 2) {
                sequence = value.getShort() & 0xFFFF;
            } else if (type == 0x10 && length == 0) {
                relay = true;
            } else if (type == 0x2711 && length >= 9) {
                if (value.getShort() != 1 || value.getShort() != 1) {
                    throw new IOException("Only single files are supported");
                }
                int candidateSize = value.getInt();
                byte[] bytes = new byte[value.remaining()];
                value.get(bytes);
                int end = 0;
                while (end < bytes.length && bytes[end] != 0) end++;
                byte[] candidateName = Arrays.copyOf(bytes, end);
                if (rawFilename != null && (size != candidateSize || !Arrays.equals(rawFilename, candidateName))) {
                    throw new IOException("Conflicting file details");
                }
                size = candidateSize;
                rawFilename = candidateName;
            } else if (type == 0x2712 && length > 0) {
                byte[] bytes = new byte[length];
                value.get(bytes);
                String encoding = new String(bytes, StandardCharsets.US_ASCII).replace("\u0000", "").trim();
                if (encoding.equalsIgnoreCase("UTF-8")) charset = StandardCharsets.UTF_8;
                else if (encoding.equalsIgnoreCase("windows-1251")) charset = java.nio.charset.Charset.forName("windows-1251");
            }
        }
        String filename = rawFilename == null || rawFilename.length == 0 ? null : new String(rawFilename, charset);
        if (filename == null || size < 0 || port == 0 || sequence == 0
                || (relay ? relayAddress == null : addresses.isEmpty())) {
            throw new IOException("Unsupported or incomplete file proposal");
        }
        return new Proposal(cookie, filename, size, port,
                java.util.Collections.unmodifiableList(addresses), relay ? relayAddress : null, sequence);
    }
    static byte[] header(String name, int size, int checksum) {
        boolean ascii = name.chars().allMatch(c -> c < 128);
        byte[] filename = name.getBytes(ascii ? StandardCharsets.US_ASCII : StandardCharsets.UTF_16BE);
        ByteBuffer header = ByteBuffer.allocate(192 + Math.max(64, filename.length + (ascii ? 1 : 2)));
        header.putInt(MAGIC).putShort((short) header.capacity()).putShort((short) PROMPT);
        header.position(20);
        for (int i = 0; i < 4; i++) header.putShort((short) 1);
        header.putInt(size).putInt(size).putInt(0).putInt(checksum);
        header.putInt(INITIAL_CHECKSUM).putInt(0).putInt(0).putInt(INITIAL_CHECKSUM).putInt(0).putInt(INITIAL_CHECKSUM);
        header.put("Cool FileXfer".getBytes(StandardCharsets.US_ASCII));
        header.position(100);
        header.put((byte) 0x20).put((byte) 0x1c).put((byte) 0x11);
        header.position(188);
        header.putShort((short) (ascii ? 0 : 2)).putShort((short) 0).put(filename);
        return header.array();
    }

    static ByteBuffer readHeader(DataInputStream in, int... acceptedTypes) throws IOException {
        if (in.readInt() != MAGIC) throw new IOException("Invalid OFT2 signature");
        int length = in.readUnsignedShort();
        int type = in.readUnsignedShort();
        if (length < 256 || length > 4096 || Arrays.stream(acceptedTypes).noneMatch(value -> value == type)) {
            throw new IOException("Unexpected OFT2 header");
        }
        byte[] header = new byte[length];
        ByteBuffer result = ByteBuffer.wrap(header);
        result.putInt(MAGIC).putShort((short) length).putShort((short) type);
        in.readFully(header, 8, length - 8);
        return result;
    }

    static void reply(OutputStream out, ByteBuffer header, int type, long cookie, int size, int checksum)
            throws IOException {
        header.putShort(6, (short) type).putLong(8, cookie);
        if (type == DONE || type == RESUME || type == RESUME_REPLY || type == RESUME_ACK) {
            header.putInt(60, size).putInt(64, checksum);
        }
        out.write(header.array());
        out.flush();
    }

    static int checksum(int previous, int offset, byte[] buffer, int count) {
        int sum = previous >>> 16;
        for (int i = 0; i < count; i++) {
            int value = (buffer[i] & 255) << (((offset + i) & 1) == 0 ? 8 : 0);
            sum -= value;
            if (sum < 0) sum += 0xffff;
        }
        return sum << 16;
    }

    static int prefixChecksum(InputStream in, int size, FileTransferTask task) throws IOException {
        return copy(in, null, size, 0, INITIAL_CHECKSUM, task);
    }

    static int copy(InputStream in, OutputStream out, int size, int offset, int checksum,
                    FileTransferTask task) throws IOException {
        int sent = offset;
        long lastPercent = -1;
        byte[] buffer = new byte[16384];
        while (sent < size) {
            task.checkCancelled();
            int count = in.read(buffer, 0, Math.min(buffer.length, size - sent));
            if (count < 0) throw new EOFException("File transfer ended early");
            if (count == 0) continue;
            if (out != null) out.write(buffer, 0, count);
            checksum = checksum(checksum, sent, buffer, count);
            sent += count;
            long percent = sent * 100L / size;
            if (out != null && percent != lastPercent) task.report(sent, size);
            lastPercent = percent;
        }
        if (out != null) out.flush();
        return checksum;
    }

    private static byte[] word(int value) { return ByteBuffer.allocate(2).putShort((short) value).array(); }

    private static void tlv(DataOutputStream out, int type, byte[] bytes) throws IOException {
        out.writeShort(type);
        out.writeShort(bytes.length);
        out.write(bytes);
    }
}
