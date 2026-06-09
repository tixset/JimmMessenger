package org.jimm.legacy.protocol;

import org.jimm.legacy.LegacyTrace;

public class Packet {
    public static final int CHANNEL_CONNECT = 0x01;
    public static final int CHANNEL_SNAC = 0x02;
    public static final int CHANNEL_ERROR = 0x03;
    public static final int CHANNEL_DISCONNECT = 0x04;
    public static final int CHANNEL_PING = 0x05;

    protected int sequence;
    protected int flapChannel;
    protected byte[] flapData;

    public int getSequence() {
        return sequence;
    }

    public void setSequence(int sequence) {
        this.sequence = sequence;
    }

    protected Packet() {
    }

    public Packet(int channel, byte[] data) {
        this.flapChannel = channel;
        this.flapData = data;
    }

    public byte[] toByteArray() {
        byte[] buf = new byte[6 + flapData.length];
        ByteUtil.putByte(buf, 0, 0x2A);
        ByteUtil.putByte(buf, 1, flapChannel);
        ByteUtil.putWord(buf, 2, this.sequence);
        ByteUtil.putWord(buf, 4, flapData.length);
        System.arraycopy(flapData, 0, buf, 6, flapData.length);
        return buf;
    }

    public static Packet parse(byte[] buf, int off, int len) throws ProtocolException {
        LegacyTrace.log("PACKET", "parse len=" + len);
        if (len < 6) {
            throw new ProtocolException(130, 0, "Packet too short");
        }
        if (ByteUtil.getByte(buf, off) != 0x2A) {
            throw new ProtocolException(130, 1, "Invalid FLAP marker");
        }
        int channel = ByteUtil.getByte(buf, off + 1);
        LegacyTrace.log("PACKET", "channel=" + channel + ", seq=" + ByteUtil.getWord(buf, off + 2) + ", bodyLen=" + ByteUtil.getWord(buf, off + 4));
        if (channel < CHANNEL_CONNECT || channel > CHANNEL_PING) {
            throw new ProtocolException(130, 2, "Invalid FLAP channel");
        }
        int length = ByteUtil.getWord(buf, off + 4);
        if (length + 6 != len) {
            throw new ProtocolException(130, 3, "Invalid FLAP length");
        }

        switch (channel) {
            case CHANNEL_CONNECT:
                return ConnectPacket.parse(buf, off, len);
            case CHANNEL_SNAC:
                return SnacPacket.parse(buf, off, len);
            case CHANNEL_DISCONNECT:
                return DisconnectPacket.parse(buf, off, len);
            default:
                return new Packet(channel, new byte[0]);
        }
    }

    public static Packet parse(byte[] buf) throws ProtocolException {
        return parse(buf, 0, buf.length);
    }
}
