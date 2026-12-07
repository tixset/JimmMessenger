package org.jimm.legacy.protocol;

public class SnacPacket extends Packet {
    public static final int CLI_TOICQSRV_FAMILY = 0x0015;
    public static final int CLI_TOICQSRV_COMMAND = 0x0002;
    public static final int SRV_FROMICQSRV_FAMILY = 0x0015;
    public static final int SRV_FROMICQSRV_COMMAND = 0x0003;

    protected int family;
    protected int command;
    protected int snacFlags;
    protected long reference;
    protected byte[] extData;
    protected byte[] data;

    public SnacPacket(int sequence, int family, int command, int snacFlags, long reference, byte[] extData, byte[] data) {
        this.sequence = sequence;
        this.family = family;
        this.command = command;
        this.snacFlags = snacFlags;
        this.reference = reference;
        this.extData = extData;
        this.data = data;
    }

    public SnacPacket(int family, int command, long reference, byte[] extData, byte[] data) {
        this(-1, family, command, 0, reference, extData, data);
    }

    public int getFamily() {
        return this.family;
    }

    public int getCommand() {
        return this.command;
    }

    public int getFlags() {
        return snacFlags;
    }

    public long getReference() {
        return this.reference;
    }

    public byte[] getExtData() {
        byte[] out = new byte[this.extData.length];
        System.arraycopy(this.extData, 0, out, 0, out.length);
        return out;
    }

    public byte[] getData() {
        byte[] out = new byte[this.data.length];
        System.arraycopy(this.data, 0, out, 0, out.length);
        return out;
    }

    @Override
    public byte[] toByteArray() {
        byte[] buf = new byte[6 + 10 + data.length + (this.extData.length > 0 ? 2 + this.extData.length : 0)];

        ByteUtil.putByte(buf, 0, 0x2A);
        ByteUtil.putByte(buf, 1, 0x02);
        ByteUtil.putWord(buf, 2, this.sequence);
        ByteUtil.putWord(buf, 4, 10 + this.data.length + (this.extData.length > 0 ? 2 + this.extData.length : 0));

        ByteUtil.putWord(buf, 6, this.family);
        ByteUtil.putWord(buf, 8, this.command);
        ByteUtil.putWord(buf, 10, (this.extData.length > 0 ? 0x8000 : 0x0000));
        ByteUtil.putDWord(buf, 12, (int) this.reference);

        if (this.extData.length > 0) {
            ByteUtil.putWord(buf, 16, this.extData.length);
            System.arraycopy(this.extData, 0, buf, 18, this.extData.length);
            System.arraycopy(this.data, 0, buf, 18 + this.extData.length, this.data.length);
        } else {
            System.arraycopy(this.data, 0, buf, 16, this.data.length);
        }

        return buf;
    }

    public static Packet parse(byte[] buf, int off, int len) throws ProtocolException {
        int flapSequence = ByteUtil.getWord(buf, off + 2);
        int flapLength = ByteUtil.getWord(buf, off + 4);

        if (flapLength < 10) {
            throw new ProtocolException(133, 0, "SNAC packet too short");
        }

        int snacFamily = ByteUtil.getWord(buf, off + 6);
        int snacCommand = ByteUtil.getWord(buf, off + 8);

        if (snacFamily == CLI_TOICQSRV_FAMILY && snacCommand == CLI_TOICQSRV_COMMAND) {
            return ToIcqSrvPacket.parse(buf, off, len);
        } else if (snacFamily == SRV_FROMICQSRV_FAMILY && snacCommand == SRV_FROMICQSRV_COMMAND) {
            return FromIcqSrvPacket.parse(buf, off, len);
        }

        int snacFlags = ByteUtil.getWord(buf, off + 10);
        long snacReference = ByteUtil.getDWordAsLong(buf, off + 12);

        byte[] extData;
        byte[] data;
        if ((snacFlags & 0x8000) != 0) {
            if (flapLength < 12) {
                throw new ProtocolException(133, 1, "SNAC packet with extData too short");
            }

            int extDataLength = ByteUtil.getWord(buf, off + 16);
            if (flapLength < 12 + extDataLength) {
                throw new ProtocolException(133, 2, "SNAC extData length mismatch");
            }

            extData = new byte[extDataLength];
            System.arraycopy(buf, off + 18, extData, 0, extDataLength);

            data = new byte[flapLength - 10 - 2 - extDataLength];
            System.arraycopy(buf, off + 18 + extDataLength, data, 0, data.length);
        } else {
            extData = new byte[0];
            data = new byte[flapLength - 10];
            System.arraycopy(buf, off + 16, data, 0, data.length);
        }

        return new SnacPacket(flapSequence, snacFamily, snacCommand, snacFlags, snacReference, extData, data);
    }
}
