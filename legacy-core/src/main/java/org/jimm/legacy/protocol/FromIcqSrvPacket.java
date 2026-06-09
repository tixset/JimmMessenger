package org.jimm.legacy.protocol;

public class FromIcqSrvPacket extends SnacPacket {
    public static final int SRV_OFFLINEMSG_SUBCMD = 0x0041;
    public static final int SRV_DONEOFFLINEMSGS_SUBCMD = 0x0042;

    public static final int SRV_META_SUBCMD = 0x07DA;
    public static final int SRV_META_GENERAL_TYPE = 0x00C8;
    public static final int META_SET_FULLINFO_ACK = 0x0C3F;

    protected int icqSequence;
    protected String uin;
    protected int subcommand;

    public FromIcqSrvPacket(int sequence, long reference, int snacFlags, int icqSequence, String uin, int subcommand, byte[] extData, byte[] data) {
        super(sequence, SnacPacket.SRV_FROMICQSRV_FAMILY, SnacPacket.SRV_FROMICQSRV_COMMAND, snacFlags, reference, extData, data);
        this.icqSequence = icqSequence;
        this.uin = uin;
        this.subcommand = subcommand;
    }

    public int getIcqSequence() {
        return this.icqSequence;
    }

    void setIcqSequence(int icqSequence) {
        this.icqSequence = icqSequence;
    }

    public String getUin() {
        return this.uin;
    }

    public int getSubcommand() {
        return this.subcommand;
    }

    @Override
    public byte[] toByteArray() {
        byte[] buf = new byte[6 + 10 + 14 + this.data.length + (this.extData.length > 0 ? 2 + this.extData.length : 0)];

        ByteUtil.putByte(buf, 0, 0x2A);
        ByteUtil.putByte(buf, 1, 0x02);
        ByteUtil.putWord(buf, 2, this.sequence);
        ByteUtil.putWord(buf, 4, 10 + 14 + this.data.length + (this.extData.length > 0 ? 2 + this.extData.length : 0));

        ByteUtil.putWord(buf, 6, this.family);
        ByteUtil.putWord(buf, 8, this.command);
        ByteUtil.putWord(buf, 10, (this.extData.length > 0 ? 0x8000 : 0x0000));
        ByteUtil.putDWord(buf, 12, (int) this.reference);
        ByteUtil.putWord(buf, 12, this.icqSequence - 1);

        if (this.extData.length > 0) {
            ByteUtil.putWord(buf, 16, this.extData.length);
            System.arraycopy(this.extData, 0, buf, 18, this.extData.length);
            ByteUtil.putWord(buf, 18 + this.extData.length, 0x0001);
            ByteUtil.putWord(buf, 20 + this.extData.length, 10 + this.data.length);
            ByteUtil.putWord(buf, 22 + this.extData.length, 8 + this.data.length, false);
            ByteUtil.putDWord(buf, 24 + this.extData.length, (int) Long.parseLong(this.uin), false);
            ByteUtil.putWord(buf, 28 + this.extData.length, this.subcommand, false);
            ByteUtil.putWord(buf, 30 + this.extData.length, this.icqSequence, false);
            System.arraycopy(this.data, 0, buf, 32 + this.extData.length, this.data.length);
        } else {
            ByteUtil.putWord(buf, 16, 0x0001);
            ByteUtil.putWord(buf, 18, 10 + this.data.length);
            ByteUtil.putWord(buf, 20, 8 + this.data.length, false);
            ByteUtil.putDWord(buf, 22, (int) Long.parseLong(this.uin), false);
            ByteUtil.putWord(buf, 26, this.subcommand, false);
            ByteUtil.putWord(buf, 28, this.icqSequence, false);
            System.arraycopy(this.data, 0, buf, 30, this.data.length);
        }

        return buf;
    }

    public static Packet parse(byte[] buf, int off, int len) throws ProtocolException {
        int flapSequence = ByteUtil.getWord(buf, off + 2);
        int flapLength = ByteUtil.getWord(buf, off + 4);

        if (flapLength < 24) {
            throw new ProtocolException(137, 0, "FromIcqSrvPacket too short");
        }

        int snacFlags = ByteUtil.getWord(buf, off + 10);
        long snacReference = ByteUtil.getDWordAsLong(buf, off + 12);

        byte[] extData;
        byte[] data;
        String uin;
        int subcommand;
        int icqSequence;
        if (snacFlags == 0x8000) {
            if (flapLength < 36) {
                throw new ProtocolException(137, 1, "FromIcqSrvPacket extData header too short");
            }
            int extDataLength = ByteUtil.getWord(buf, off + 16);
            if (flapLength < 36 + extDataLength) {
                throw new ProtocolException(137, 2, "FromIcqSrvPacket extData length mismatch");
            }

            extData = new byte[extDataLength];
            System.arraycopy(buf, off + 18, extData, 0, extDataLength);

            uin = String.valueOf(ByteUtil.getDWordAsLong(buf, off + 24 + extDataLength, false));
            subcommand = ByteUtil.getWord(buf, off + 28 + extDataLength, false);
            icqSequence = ByteUtil.getWord(buf, off + 30 + extDataLength, false);

            data = new byte[flapLength - 10 - 14 - 2 - extDataLength];
            System.arraycopy(buf, off + 32 + extDataLength, data, 0, data.length);
        } else {
            uin = String.valueOf(ByteUtil.getDWordAsLong(buf, off + 22, false));
            subcommand = ByteUtil.getWord(buf, off + 26, false);
            icqSequence = ByteUtil.getWord(buf, off + 28, false);

            extData = new byte[0];
            data = new byte[flapLength - 10 - 14];
            System.arraycopy(buf, off + 30, data, 0, data.length);
        }

        return new FromIcqSrvPacket(flapSequence, snacReference, snacFlags, icqSequence, uin, subcommand, extData, data);
    }
}
