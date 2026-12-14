package org.jimm.android.model;

import org.jimm.legacy.protocol.IcqPresence;
import org.jimm.legacy.protocol.OscarClient;
import org.jimm.legacy.protocol.QipXStatus;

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
    private OscarClient client = OscarClient.UNKNOWN;
    private String xStatus;
    private String xStatusText;
    private volatile long signonMillis;
    private volatile long registrationMillis;
    private volatile boolean qipProtectedText;
    private volatile boolean birthdayBalloon;
    private volatile boolean birthdayCapability;
    private volatile String profileBirthday = "";

    public Contact(String uin, String name, String status) {
        this(uin, name, status, true);
    }

    public Contact(String uin, String name, String status, boolean authorized) {
        this(uin, name, status, authorized, 1, 0);
    }

    public Contact(String uin, String name, String status, boolean authorized, int serverGroupId, int serverItemId) {
        this.uin = uin;
        setName(name);
        this.status = status;
        this.authorized = authorized;
        this.serverGroupId = Math.max(0, serverGroupId);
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
        this.name = name == null || name.trim().isEmpty() ? uin : name.trim();
    }

    public static String legacyDisplayName(String uin, String name) {
        String alias = name == null ? "" : name.trim();
        return alias.isEmpty() || alias.equals("User") || alias.equals("User " + uin) ? uin : alias;
    }

    public static String labelWithUin(String uin, String name) {
        String alias = name == null ? "" : name.trim();
        return alias.isEmpty() || alias.equals(uin) ? uin : alias + " (" + uin + ")";
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
        if ("Offline".equalsIgnoreCase(status)) {
            signonMillis = 0;
            qipProtectedText = false;
            birthdayBalloon = false;
            birthdayCapability = false;
        }
    }

    public boolean supportsQipProtectedText() { return qipProtectedText; }

    public void setQipProtectedText(boolean supported) { qipProtectedText = supported; }

    public long getRegistrationMillis() { return registrationMillis; }

    public void setRegistrationMillis(long time) {
        if (time > 0) registrationMillis = time;
    }

    public long getSignonMillis() {
        return signonMillis;
    }

    public void setSignonMillis(long signonMillis) {
        this.signonMillis = signonMillis;
    }

    public boolean hasBirthdayBalloon() {
        String birthday = profileBirthday;
        return birthdayBalloon || birthdayCapability || (!birthday.isEmpty()
                && IcqPresence.isBirthdayToday(birthday, java.util.Calendar.getInstance()));
    }

    public String getProfileBirthday() {
        return profileBirthday;
    }

    public void setProfileBirthday(String birthday) {
        profileBirthday = birthday == null ? "" : birthday;
    }

    public void setBirthdayBalloon(boolean birthdayBalloon) {
        this.birthdayBalloon = birthdayBalloon;
    }

    public void setBirthdayCapability(boolean enabled) {
        birthdayCapability = enabled;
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
        this.serverGroupId = Math.max(0, serverGroupId);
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

    public OscarClient getClient() {
        return client;
    }

    public void setClient(OscarClient client) {
        this.client = client;
    }

    public String getXStatus() {
        return xStatus;
    }

    public void setXStatus(String xStatus) {
        QipXStatus known = QipXStatus.fromName(xStatus);
        this.xStatus = known == QipXStatus.NONE && xStatus != null && xStatus.startsWith("Mood ")
                ? xStatus : known.label();
    }

    public String getXStatusText() {
        return xStatusText;
    }

    public void setXStatusText(String xStatusText) {
        this.xStatusText = xStatusText == null ? "" : xStatusText;
    }
}
