package org.jimm.android.model;

public class Contact {
    private final String uin;
    private String name;
    private String status;
    private boolean authorized;
    private int serverGroupId;
    private int serverItemId;
    private int dcPort;
    private int dcAuthCookie;
    private int dcProtocol;
    private int dcType;
    private String dcInternalIp;
    private String dcExternalIp;
    private String xStatus;
    private String xStatusText;

    public Contact(String uin, String name, String status) {
        this(uin, name, status, true);
    }

    public Contact(String uin, String name, String status, boolean authorized) {
        this(uin, name, status, authorized, 1, 0);
    }

    public Contact(String uin, String name, String status, boolean authorized, int serverGroupId, int serverItemId) {
        this.uin = uin;
        this.name = name;
        this.status = status;
        this.authorized = authorized;
        this.serverGroupId = serverGroupId <= 0 ? 1 : serverGroupId;
        this.serverItemId = Math.max(0, serverItemId);
        this.dcInternalIp = "";
        this.dcExternalIp = "";
        this.xStatus = "None";
        this.xStatusText = "";
    }

    public String getUin() {
        return uin;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public boolean isAuthorized() {
        return authorized;
    }

    public void setAuthorized(boolean authorized) {
        this.authorized = authorized;
    }

    public int getServerGroupId() {
        return serverGroupId;
    }

    public void setServerGroupId(int serverGroupId) {
        this.serverGroupId = serverGroupId <= 0 ? 1 : serverGroupId;
    }

    public int getServerItemId() {
        return serverItemId;
    }

    public void setServerItemId(int serverItemId) {
        this.serverItemId = Math.max(0, serverItemId);
    }

    public int getDcPort() {
        return dcPort;
    }

    public void setDcPort(int dcPort) {
        this.dcPort = Math.max(0, dcPort);
    }

    public int getDcAuthCookie() {
        return dcAuthCookie;
    }

    public void setDcAuthCookie(int dcAuthCookie) {
        this.dcAuthCookie = dcAuthCookie;
    }

    public int getDcProtocol() {
        return dcProtocol;
    }

    public void setDcProtocol(int dcProtocol) {
        this.dcProtocol = Math.max(0, dcProtocol);
    }

    public int getDcType() {
        return dcType;
    }

    public void setDcType(int dcType) {
        this.dcType = Math.max(0, dcType);
    }

    public String getDcInternalIp() {
        return dcInternalIp;
    }

    public void setDcInternalIp(String dcInternalIp) {
        this.dcInternalIp = dcInternalIp == null ? "" : dcInternalIp;
    }

    public String getDcExternalIp() {
        return dcExternalIp;
    }

    public void setDcExternalIp(String dcExternalIp) {
        this.dcExternalIp = dcExternalIp == null ? "" : dcExternalIp;
    }

    public String getXStatus() {
        return xStatus;
    }

    public void setXStatus(String xStatus) {
        this.xStatus = xStatus == null || xStatus.trim().isEmpty() ? "None" : xStatus;
    }

    public String getXStatusText() {
        return xStatusText;
    }

    public void setXStatusText(String xStatusText) {
        this.xStatusText = xStatusText == null ? "" : xStatusText;
    }
}
