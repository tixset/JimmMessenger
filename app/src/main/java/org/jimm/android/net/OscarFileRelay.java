package org.jimm.android.net;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

public final class OscarFileRelay {
    public static final int PORT = 5190;
    private static final int VERSION = 0x044a;
    private static final int CREATE = 2, CREATED = 3, JOIN = 4, READY = 5;

    record Slot(InetAddress address, int pin) {}

    private OscarFileRelay() {}

    public static void test(String host, int port, String account) throws IOException {
        try (Socket socket = connect(host, port, new FileTransferTask((bytes, size) -> {}))) {
            create(socket, account, new java.security.SecureRandom().nextLong());
        }
    }

    static Socket connect(String host, FileTransferTask task) throws IOException {
        return connect(host, PORT, task);
    }

    static Socket connect(String host, int port, FileTransferTask task) throws IOException {
        Socket socket = new Socket();
        try {
            task.setSocket(socket);
            socket.connect(new InetSocketAddress(host, port), 5_000);
            socket.setSoTimeout(10_000);
            return socket;
        } catch (IOException | RuntimeException ex) {
            socket.close();
            throw ex;
        }
    }

    static Slot create(Socket socket, String account, long cookie) throws IOException {
        send(socket, CREATE, account, cookie, 0);
        ByteBuffer payload = read(socket, CREATED);
        if (payload.remaining() != 6) throw new IOException("Invalid OSCAR relay allocation");
        int pin = (payload.getShort() & 0xFFFF);
        byte[] raw = new byte[4];
        payload.get(raw);
        InetAddress ip = InetAddress.getByAddress(raw);
        if (pin == 0 || !OscarFileTransfer.isUsable(ip)) throw new IOException("Invalid OSCAR relay address");
        return new Slot(ip, pin);
    }

    static void join(Socket socket, String account, long cookie, int pin) throws IOException {
        send(socket, JOIN, account, cookie, pin);
        ready(socket);
    }

    static void ready(Socket socket) throws IOException {
        socket.setSoTimeout(75_000);
        read(socket, READY);
    }

    private static void send(Socket socket, int command, String account, long cookie, int pin) throws IOException {
        byte[] name = account.getBytes(StandardCharsets.US_ASCII);
        if (!account.matches("[0-9]{1,10}")) throw new IOException("Invalid relay account");
        boolean join = command == JOIN;
        var out = new DataOutputStream(socket.getOutputStream());
        out.writeShort(10 + 1 + name.length + (join ? 2 : 0) + 8 + 4 + OscarFileTransfer.CAPABILITY.length);
        out.writeShort(VERSION);
        out.writeShort(command);
        out.writeInt(0);
        out.writeShort(0);
        out.writeByte(name.length);
        out.write(name);
        if (join) out.writeShort(pin);
        out.writeLong(cookie);
        out.writeShort(1);
        out.writeShort(OscarFileTransfer.CAPABILITY.length);
        out.write(OscarFileTransfer.CAPABILITY);
        out.flush();
    }

    private static ByteBuffer read(Socket socket, int expected) throws IOException {
        var in = new DataInputStream(socket.getInputStream());
        int length = in.readUnsignedShort();
        int version = in.readUnsignedShort();
        int type = in.readUnsignedShort();
        if (length < 10 || length > 1024 || version != VERSION) {
            throw new IOException("Server did not respond as an OSCAR file relay");
        }
        in.readInt();
        in.readUnsignedShort();
        byte[] payload = new byte[length - 10];
        in.readFully(payload);
        ByteBuffer data = ByteBuffer.wrap(payload);
        if (type == 1) {
            String code = payload.length < 2 ? "" : " (" + (data.getShort() & 0xFFFF) + ")";
            throw new IOException("OSCAR file relay rejected the request" + code);
        }
        if (type != expected) throw new IOException("Unexpected OSCAR file relay response");
        return data;
    }
}
