package org.jimm.legacy.protocol;

public class ConnectPacket extends Packet {
    public static final int SRV_CLI_HELLO = 1;
    public static final int CLI_COOKIE = 2;
    public static final int CLI_IDENT = 3;

    protected byte[] cookie;
    protected String uin;
    protected String password;

    public ConnectPacket(int sequence) {
        this.sequence = sequence;
    }

    public ConnectPacket() {
        this(-1);
    }

    public ConnectPacket(int sequence, byte[] cookie) {
        this.sequence = sequence;
        this.cookie = new byte[cookie.length];
        System.arraycopy(cookie, 0, this.cookie, 0, cookie.length);
    }

    public ConnectPacket(byte[] cookie) {
        this(-1, cookie);
    }

    public ConnectPacket(int sequence, String uin, String password) {
        this.sequence = sequence;
        this.uin = uin;
        this.password = password;
    }

    public ConnectPacket(String uin, String password) {
        this(-1, uin, password);
    }

    public int getType() {
        if (this.cookie == null && this.uin == null) {
            return SRV_CLI_HELLO;
        } else if (this.uin != null) {
            return CLI_IDENT;
        }
        return CLI_COOKIE;
    }

    public byte[] toByteArray() {
        int length = 10;
        if (this.getType() == CLI_COOKIE) {
            length += 4 + this.cookie.length;
        } else if (this.getType() == CLI_IDENT) {
            length += 4 + this.uin.length();
            length += 4 + this.password.length();
        }

        byte[] buf = new byte[length];
        int marker = 0;

        ByteUtil.putByte(buf, marker, 0x2A);
        ByteUtil.putByte(buf, marker + 1, 0x01);
        ByteUtil.putWord(buf, marker + 2, this.sequence);
        ByteUtil.putWord(buf, marker + 4, length - 6);
        marker += 6;

        ByteUtil.putDWord(buf, marker, 0x00000001);
        marker += 4;

        if (this.getType() == CLI_COOKIE) {
            ByteUtil.putWord(buf, marker, 0x0006);
            ByteUtil.putWord(buf, marker + 2, this.cookie.length);
            System.arraycopy(this.cookie, 0, buf, marker + 4, this.cookie.length);
            marker += 4 + this.cookie.length;
        } else if (this.getType() == CLI_IDENT) {
            ByteUtil.putWord(buf, marker, 0x0001);
            ByteUtil.putWord(buf, marker + 2, this.uin.length());
            byte[] uinRaw = ByteUtil.stringToByteArray(this.uin);
            System.arraycopy(uinRaw, 0, buf, marker + 4, uinRaw.length);
            marker += 4 + uinRaw.length;

            ByteUtil.putWord(buf, marker, 0x0002);
            ByteUtil.putWord(buf, marker + 2, this.password.length());
            byte[] passwordRaw = ByteUtil.decipherPassword(ByteUtil.stringToByteArray(this.password));
            System.arraycopy(passwordRaw, 0, buf, marker + 4, passwordRaw.length);
            marker += 4 + passwordRaw.length;
        }

        return buf;
    }

    public static ConnectPacket parse(byte[] buf, int off, int len) throws ProtocolException {
        int flapSequence = ByteUtil.getWord(buf, off + 2, true);
        int flapLength = ByteUtil.getWord(buf, off + 4, true);

        if (flapLength < 4 || ByteUtil.getDWord(buf, off + 6, true) != 0x00000001) {
            throw new ProtocolException(132, 0, "Invalid HELLO packet");
        }

        if (flapLength == 4) {
            return new ConnectPacket(flapSequence);
        }

        // Iterate over all TLVs; only cookie (0x0006) is interesting,
        // all unknown types are silently skipped (same as DisconnectPacket.parse).
        byte[] cookie = null;
        int marker = off + 10;
        int end = off + 6 + flapLength;
        while (marker + 4 <= end) {
            int tlvType = ByteUtil.getWord(buf, marker, true);
            int tlvLength = ByteUtil.getWord(buf, marker + 2, true);
            marker += 4;
            if (marker + tlvLength > end) {
                break; // malformed, stop gracefully
            }
            if (tlvType == 0x0006) {
                cookie = new byte[tlvLength];
                System.arraycopy(buf, marker, cookie, 0, tlvLength);
            }
            // other TLV types (e.g. 0x0001 version) are intentionally ignored
            marker += tlvLength;
        }

        if (cookie != null) {
            return new ConnectPacket(flapSequence, cookie);
        }
        return new ConnectPacket(flapSequence);
    }
}
