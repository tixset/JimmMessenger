package org.jimm.legacy.protocol;

public class DisconnectPacket extends Packet {
    public static final int TYPE_SRV_COOKIE = 1;
    public static final int TYPE_SRV_GOODBYE = 2;
    public static final int TYPE_CLI_GOODBYE = 3;

    protected String uin;
    protected String server;
    protected byte[] cookie;
    protected int error;
    protected String description;

    public DisconnectPacket(int sequence, String uin, String server, byte[] cookie) {
        this.sequence = sequence;
        this.uin = uin;
        this.server = server;
        this.cookie = new byte[cookie.length];
        System.arraycopy(cookie, 0, this.cookie, 0, cookie.length);
        this.error = -1;
    }

    public DisconnectPacket(int sequence, int error, String description) {
        this.sequence = sequence;
        this.error = error;
        this.description = description;
    }

    public DisconnectPacket(int error, String description) {
        this(-1, error, description);
    }

    public DisconnectPacket(int sequence) {
        this.sequence = sequence;
        this.error = -1;
    }

    public DisconnectPacket() {
        this(-1);
    }

    public int getType() {
        if (this.uin != null) {
            return TYPE_SRV_COOKIE;
        } else if (this.error >= 0) {
            return TYPE_SRV_GOODBYE;
        }
        return TYPE_CLI_GOODBYE;
    }

    public int getError() {
        return this.getType() == TYPE_SRV_GOODBYE ? this.error : -1;
    }

    public String getDescription() {
        return this.getType() == TYPE_SRV_GOODBYE ? this.description : null;
    }

    public String getUin() {
        return this.getType() == TYPE_SRV_COOKIE ? this.uin : null;
    }

    public String getServer() {
        return this.getType() == TYPE_SRV_COOKIE ? this.server : null;
    }

    public byte[] getCookie() {
        if (this.getType() != TYPE_SRV_COOKIE || this.cookie == null) {
            return null;
        }
        byte[] out = new byte[this.cookie.length];
        System.arraycopy(this.cookie, 0, out, 0, out.length);
        return out;
    }

    @Override
    public byte[] toByteArray() {
        int length = 6;
        if (this.getType() == TYPE_SRV_COOKIE) {
            length += 4 + this.uin.length();
            length += 4 + this.server.length();
            length += 4 + this.cookie.length;
        } else if (this.getType() == TYPE_SRV_GOODBYE) {
            length += 4 + this.description.length();
            length += 4 + 2;
        }

        byte[] buf = new byte[length];
        ByteUtil.putByte(buf, 0, 0x2A);
        ByteUtil.putByte(buf, 1, 0x04);
        ByteUtil.putWord(buf, 2, this.sequence);
        ByteUtil.putWord(buf, 4, length - 6);

        int pos = 6;
        if (this.getType() == TYPE_SRV_COOKIE) {
            ByteUtil.putWord(buf, pos, 0x0001);
            ByteUtil.putWord(buf, pos + 2, this.uin.length());
            byte[] uinRaw = ByteUtil.stringToByteArray(this.uin);
            System.arraycopy(uinRaw, 0, buf, pos + 4, uinRaw.length);
            pos += 4 + uinRaw.length;

            ByteUtil.putWord(buf, pos, 0x0005);
            ByteUtil.putWord(buf, pos + 2, this.server.length());
            byte[] serverRaw = ByteUtil.stringToByteArray(this.server);
            System.arraycopy(serverRaw, 0, buf, pos + 4, serverRaw.length);
            pos += 4 + serverRaw.length;

            ByteUtil.putWord(buf, pos, 0x0006);
            ByteUtil.putWord(buf, pos + 2, this.cookie.length);
            System.arraycopy(this.cookie, 0, buf, pos + 4, cookie.length);
        } else if (this.getType() == TYPE_SRV_GOODBYE) {
            ByteUtil.putWord(buf, pos, 0x0004);
            ByteUtil.putWord(buf, pos + 2, this.description.length());
            byte[] descriptionRaw = ByteUtil.stringToByteArray(this.description);
            System.arraycopy(descriptionRaw, 0, buf, pos + 4, descriptionRaw.length);
            pos += 4 + descriptionRaw.length;

            ByteUtil.putWord(buf, pos, 0x0008);
            ByteUtil.putWord(buf, pos + 2, 0x0002);
            ByteUtil.putWord(buf, pos + 4, this.error);
        }
        return buf;
    }

    public static Packet parse(byte[] buf, int off, int len) throws ProtocolException {
        int flapSequence = ByteUtil.getWord(buf, off + 2);

        String uin = null;
        String server = null;
        byte[] cookie = null;
        int error = -1;
        String description = null;

        int marker = off + 6;
        while (marker < (off + len)) {
            byte[] tlvValue = ByteUtil.getTlv(buf, marker);
            if (tlvValue == null) {
                throw new ProtocolException(135, 0, "Broken disconnect TLV");
            }
            int tlvType = ByteUtil.getWord(buf, marker);
            marker += 4 + tlvValue.length;

            switch (tlvType) {
                case 0x0001:
                    uin = ByteUtil.byteArrayToString(tlvValue);
                    break;
                case 0x0005:
                    server = ByteUtil.byteArrayToString(tlvValue);
                    break;
                case 0x0006:
                    cookie = tlvValue;
                    break;
                case 0x0008:
                case 0x0009:
                    error = ByteUtil.getWord(tlvValue, 0);
                    break;
                case 0x0004:
                case 0x000B:
                    description = ByteUtil.byteArrayToString(tlvValue);
                    break;
                default:
                    break;
            }
        }

        if (uin == null && server == null && cookie == null && error == -1 && description == null) {
            return new DisconnectPacket(flapSequence);
        } else if (uin != null && server != null && cookie != null && error == -1 && description == null) {
            return new DisconnectPacket(flapSequence, uin, server, cookie);
        } else if (server == null && cookie == null && error != -1) {
            return new DisconnectPacket(flapSequence, error, description == null ? "" : description);
        }
        throw new ProtocolException(135, 2, "Invalid disconnect TLV combination");
    }
}
