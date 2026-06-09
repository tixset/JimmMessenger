package org.jimm.legacy.protocol;

public class ProtocolException extends Exception {
    private final int errorCode;
    private final int extErrorCode;

    public ProtocolException(int errorCode, int extErrorCode, String message) {
        super(message);
        this.errorCode = errorCode;
        this.extErrorCode = extErrorCode;
    }

    public int getErrorCode() {
        return errorCode;
    }

    public int getExtErrorCode() {
        return extErrorCode;
    }
}
