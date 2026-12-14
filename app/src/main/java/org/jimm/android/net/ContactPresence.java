package org.jimm.android.net;

import android.content.Context;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.ui.EventSounds;
import org.jimm.android.model.Contact;
import org.jimm.android.state.AppState;
import org.jimm.legacy.protocol.IcqPresence;
import org.jimm.legacy.protocol.OscarClient;
import org.jimm.legacy.protocol.QipXStatus;
import org.jimm.legacy.protocol.RelayText;

import java.nio.charset.StandardCharsets;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import static org.jimm.android.net.OscarBytes.getByte;
import static org.jimm.android.net.OscarBytes.getWord;
import static org.jimm.android.net.OscarBytes.getDword;
import static org.jimm.android.net.OscarBytes.getDwordLE;
import static org.jimm.android.net.OscarBytes.getWordLE;
import static org.jimm.android.net.OscarBytes.copyBytes;
import static org.jimm.android.net.OscarBytes.hex;
import static org.jimm.android.net.OscarBytes.hexWord;

final class ContactPresence {
    private final Context appContext;
    private final BiConsumer<String, Boolean> relayCapability;
    private final Consumer<String> changed;
    private final BiConsumer<String, GroupStatusUpdates.Kind> statusChanged;

    ContactPresence(Context appContext, BiConsumer<String, Boolean> relayCapability, Consumer<String> changed,
                    BiConsumer<String, GroupStatusUpdates.Kind> statusChanged) {
        this.appContext = appContext;
        this.relayCapability = relayCapability;
        this.changed = changed;
        this.statusChanged = statusChanged;
    }

    void handleUserOnline(byte[] buf) {
        if (buf == null || buf.length < 4) {
            AppLogger.log("NET", "handleUserOnline: buf too short len=" + (buf == null ? 0 : buf.length));
            return;
        }
        int uinLen = getByte(buf, 0);
        if (buf.length < 1 + uinLen + 2 + 2) {
            AppLogger.log("NET", "handleUserOnline: buf too short for UIN uinLen=" + uinLen + " bufLen=" + buf.length);
            return;
        }
        String uin = new String(buf, 1, uinLen, StandardCharsets.ISO_8859_1);
        AppLogger.log("NET", "handleUserOnline: uin='" + uin + "' bufLen=" + buf.length);
        AppState st = AppState.get(appContext);
        Contact contact = st.findContact(uin);
        boolean hadOfflineStatus = contact != null && "Offline".equalsIgnoreCase(contact.getStatus());
        if (contact == null) {
            contact = new Contact(uin, uin, "Online", true);
            st.addContact(contact);
        }
        contact.setRegistrationMillis(org.jimm.legacy.protocol.OscarUserInfo.registrationMillis(buf, uin));
        int marker = 1 + uinLen + 2;
        int tlvCount = getWord(buf, marker);
        marker += 2;
        String status = "Online";
        String qipStatus = null;
        String xStatus = "None";
        String xStatusText = "";
        long signonSeconds = 0;
        long onlineSeconds = -1;
        boolean fullStatusReceived = false;
        int statusRawCode = 0x0000;
        int statusFlags = 0x0000;
        int statusWordPart = -1;
        byte[] capabilitiesOld = null;
        boolean statusTextAdvertised = false;
        int parsedTlvs = 0;
        boolean extraTlvSeen = false;
        while (marker + 4 <= buf.length && parsedTlvs < 256) {
            if (parsedTlvs >= tlvCount) {
                extraTlvSeen = true;
            }
            if (marker + 4 > buf.length) {
                break;
            }
            int type = getWord(buf, marker);
            int len = getWord(buf, marker + 2);
            marker += 4;
            if (marker + len > buf.length) {
                break;
            }
            if (type == 0x0003 && len == 4) {
                signonSeconds = (getDword(buf, marker) & 0xFFFFFFFFL);
            } else if (type == 0x000F && len == 4) {
                onlineSeconds = (getDword(buf, marker) & 0xFFFFFFFFL);
            }
            if (type == 0x000A && len >= 4) {
                contact.setDcExternalIp(ipFromDword(getDword(buf, marker)));
            }
            if (type == 0x0006 && len >= 4) {
                fullStatusReceived = true;
                int statusRawBe = getDword(buf, marker);
                int statusRawLe = getDwordLE(buf, marker);
                int statusCode = statusRawBe;
                int statusWord = statusRawBe & 0xFFFF;
                statusFlags = (statusRawBe >>> 16) & 0xFFFF;
                statusRawCode = statusCode;
                status = mapStatus(statusWord);
                qipStatus = mapQipStatus(statusWord);
                AppLogger.log("NET", "handleUserOnline: status TLV for " + uin
                    + " rawBE=" + String.format("0x%08X", statusRawBe)
                    + ", rawLE=" + String.format("0x%08X", statusRawLe)
                    + ", flags=" + String.format("0x%04X", statusFlags)
                    + ", statusWord=" + String.format("0x%04X", statusWord));
                AppLogger.log("STATUS", "QIP Status check: uin=" + uin + ", raw="
                        + String.format("0x%08X", statusCode) + ", detected=" + (qipStatus == null ? "none" : qipStatus));
                if (qipStatus != null) {
                    AppLogger.log("STATUS", "QIP Status: uin=" + uin + ", raw="
                            + String.format("0x%08X", statusCode) + ", qipStatus=" + qipStatus);
                }
            } else if (type == 0x0006 && len == 2) {
                int statusWordBe = getWord(buf, marker);
                int statusWordLe = getWordLE(buf, marker);
                statusWordPart = statusWordBe;
                AppLogger.log("NET", "handleUserOnline: status TLV(2) for " + uin
                        + " wordBE=" + String.format("0x%04X", statusWordBe)
                        + ", wordLE=" + String.format("0x%04X", statusWordLe));
            }
            if (type == 0x000D) {
                capabilitiesOld = copyBytes(buf, marker, len);
            }
            if (type == 0x001D) {
                statusTextAdvertised = true;
            }
            if (type == 0x001D && len > 0) {
                AppLogger.log("NET", "handleUserOnline: xstatus TLV for " + uin + " len=" + len);
                XStatusData parsed = parseXStatusTlv(buf, marker, len);
                if (parsed != null) {
                    xStatus = parsed.name;
                    xStatusText = parsed.message;
                    AppLogger.log("STATUS", "QIP xStatus TLV: uin=" + uin + ", xStatus=" + xStatus
                            + ", has text=" + !xStatusText.isEmpty());
                }
            }
            if (type == 0x000C && len >= 21) {
                contact.setDcInternalIp(ipFromBytes(buf, marker));
                contact.setDcPort(getDword(buf, marker + 4));
                contact.setDcType(getByte(buf, marker + 8));
                contact.setDcProtocol(getWord(buf, marker + 9));
                contact.setDcAuthCookie(getDword(buf, marker + 11));
            }
            marker += len;
            parsedTlvs++;
        }

        if (extraTlvSeen) {
            AppLogger.log("STATUS", "handleUserOnline: parsed extra TLVs beyond header count for " + uin
                    + " (declared=" + tlvCount + ", parsed=" + parsedTlvs + ")");
        }

        if (statusWordPart >= 0) {
            int combined = (statusRawCode & 0xFFFF0000) | (statusWordPart & 0xFFFF);
            if (combined != statusRawCode) {
                statusRawCode = combined;
            int combinedWord = statusRawCode & 0xFFFF;
            status = mapStatus(combinedWord);
            qipStatus = mapQipStatus(combinedWord);
                AppLogger.log("STATUS", "QIP Status combined from TLV16: uin=" + uin
                        + ", combinedRaw=" + String.format("0x%08X", statusRawCode)
                        + ", flags=" + String.format("0x%04X", statusFlags)
                        + ", detected=" + (qipStatus == null ? "none" : qipStatus));
                if (qipStatus != null) {
                    AppLogger.log("STATUS", "QIP Status: uin=" + uin + ", raw="
                            + String.format("0x%08X", statusRawCode) + ", qipStatus=" + qipStatus);
                }
            }
        }
        if (capabilitiesOld != null) {
            if (RelayText.advertised(capabilitiesOld)) relayCapability.accept(uin, true);
            else relayCapability.accept(uin, false);
            contact.setClient(OscarClient.fromCapabilities(capabilitiesOld));
            contact.setQipProtectedText(org.jimm.legacy.protocol.QipProtectedText.advertised(capabilitiesOld));
            contact.setBirthdayCapability(IcqPresence.hasQipBirthdayCapability(capabilitiesOld));
        }
        QipXStatus advertisedXStatus = QipXStatus.fromCapabilities(capabilitiesOld);
        if (advertisedXStatus != QipXStatus.NONE) {
            xStatus = advertisedXStatus.label();
            AppLogger.log("STATUS", "QIP xStatus capability: uin=" + uin + ", xStatus=" + xStatus);
        }

        if (qipStatus == null) {
            String inferred = inferQipStatusFromXStatus(xStatus);
            if (inferred != null) {
                qipStatus = inferred;
                AppLogger.log("STATUS", "QIP Status inferred from xStatus: uin=" + uin
                        + ", statusRaw=" + String.format("0x%08X", statusRawCode)
                        + ", xStatus=" + xStatus + ", qipStatus=" + qipStatus);
            }
        }

        if (qipStatus == null) {
            String fromCaps = detectQipStatusFromCapabilities(capabilitiesOld);
            if (fromCaps != null) {
                qipStatus = fromCaps;
                AppLogger.log("STATUS", "QIP Status capabilities: uin=" + uin
                        + ", qipStatus=" + qipStatus
                        + ", capsOldLen=" + (capabilitiesOld == null ? 0 : capabilitiesOld.length));
            }
        }

        if (qipStatus != null) {
            status = qipStatus;
        }

        if (isQipExtraStatus(statusRawCode)) {
            AppLogger.log("STATUS", "QIP extra status code: uin=" + uin + ", raw=" + String.format("0x%08X", statusRawCode) + ", mapped=" + status);
        }
        long signon = IcqPresence.signonMillis(signonSeconds, onlineSeconds, System.currentTimeMillis());
        if (signon > 0) {
            contact.setSignonMillis(signon);
        }
        if (fullStatusReceived) {
            contact.setBirthdayBalloon((statusRawCode & IcqPresence.BIRTHDAY) != 0);
        }
        if (capabilitiesOld == null && !statusTextAdvertised) {
            xStatus = contact.getXStatus();
            xStatusText = contact.getXStatusText();
        }
        if (!statusTextAdvertised && xStatus.equals(contact.getXStatus())) {
            xStatusText = contact.getXStatusText();
        }
        boolean presenceUpdated = fullStatusReceived && !status.equals(contact.getStatus());
        boolean extendedUpdated = !xStatus.equals(contact.getXStatus())
                || statusTextAdvertised && !xStatusText.equals(contact.getXStatusText());
        setContactStatus(uin, status, xStatus, xStatusText, contact.isAuthorized());
        if (presenceUpdated) statusChanged.accept(uin, GroupStatusUpdates.Kind.PRESENCE);
        if (extendedUpdated) statusChanged.accept(uin, GroupStatusUpdates.Kind.EXTENDED);
        if (hadOfflineStatus && !"Offline".equalsIgnoreCase(status) && !st.isIgnored(uin)) {
            EventSounds.presence(appContext, true);
        }
    }

    void handleUserOffline(byte[] buf) {
        if (buf == null || buf.length < 1) {
            return;
        }
        int uinLen = getByte(buf, 0);
        if (buf.length < 1 + uinLen) {
            return;
        }
        String uin = new String(buf, 1, uinLen, StandardCharsets.ISO_8859_1);
        relayCapability.accept(uin, false);
        Contact contact = AppState.get(appContext).findContact(uin);
        if (contact != null) {
            boolean wasOnline = !"Offline".equalsIgnoreCase(contact.getStatus());
            setContactStatus(uin, "Offline", contact.isAuthorized());
            if (wasOnline && !AppState.get(appContext).isIgnored(uin)) EventSounds.presence(appContext, false);
        }
    }

    void setContactStatus(String uin, String status, boolean authorized) {
        setContactStatus(uin, status, "None", "", authorized);
    }

    private void setContactStatus(String uin, String status, String xStatus, String xStatusText, boolean authorized) {
        AppState st = AppState.get(appContext);
        Contact c = st.findContact(uin);
        if (c == null) {
            c = new Contact(uin, uin, status, authorized);
            st.addContact(c);
        } else {
            c.setStatus(status);
            c.setAuthorized(authorized);
        }
        c.setXStatus(xStatus);
        c.setXStatusText(xStatusText);
        st.save(appContext);
        String xStatusLog = c.getXStatus();
        if (c.getXStatusText() != null && c.getXStatusText().length() > 0) {
            xStatusLog = xStatusLog + " (" + c.getXStatusText() + ")";
        }
        AppLogger.log("NET", "Status update: " + uin + " -> " + status + ", xStatus=" + xStatusLog);
        changed.accept(uin);
    }

    private static final class XStatusData {
        final String name;
        final String message;

        XStatusData(String name, String message) {
            this.name = name;
            this.message = message;
        }
    }

    private XStatusData parseXStatusTlv(byte[] data, int offset, int len) {
        int end = offset + len;
        int marker = offset;
        int xStatusCode = -1;
        String xStatusMessage = "";
        while (marker + 4 <= end && marker + 4 <= data.length) {
            int bartId = getWord(data, marker);
            int bartFlag = getByte(data, marker + 2);
            int bartLen = getByte(data, marker + 3);
            marker += 4;
            if (marker + bartLen > end || marker + bartLen > data.length) {
                break;
            }
            if (bartId == 0x0002 && bartLen >= 2) {
                int textLen = getWord(data, marker);
                if (textLen > 0 && textLen <= bartLen - 2) {
                    xStatusMessage = new String(data, marker + 2, textLen, StandardCharsets.UTF_8);
                }
            } else if (bartId == 0x000E && bartLen > 0) {
                String markerText = new String(data, marker, bartLen, StandardCharsets.ISO_8859_1);
                int moodIdx = markerText.indexOf("icqmood");
                if (moodIdx >= 0) {
                    try {
                        xStatusCode = Integer.parseInt(markerText.substring(moodIdx + 7));
                    } catch (NumberFormatException ignored) {
                        xStatusCode = -1;
                    }
                }
            }
            marker += bartLen;
        }
        if (xStatusCode < 0 && xStatusMessage.length() == 0) {
            return null;
        }
        return new XStatusData(QipXStatus.labelForMood(xStatusCode), xStatusMessage);
    }

    static String mapStatus(int raw) {
        if (raw == -1 || raw == 0xFFFFFFFF) return "Offline";

        int s = raw & 0xFFFF;

        if (s == 0x0000) return "Online";
        if (s == 0x0001) return "Away";
        if (s == 0x0002) return "Do not disturb";
        if (s == 0x0004) return "Not available";
        if (s == 0x0010) return "Occupied";
        if (s == 0x0020) return "Free for chat";
        if (s == 0x0100) return "Invisible";

        if ((s & 0x0002) != 0) return "Do not disturb";
        if ((s & 0x0100) != 0) return "Invisible";
        if ((s & 0x0020) != 0) return "Free for chat";
        if ((s & 0x0010) != 0) return "Occupied";
        if ((s & 0x0004) != 0) return "Not available";
        if ((s & 0x0001) != 0) return "Away";
        return "Online";
    }

    private String mapQipStatus(int raw) {
        int s = raw & 0xFFFF;

        int extended = s & 0x7000;
        if (extended == 0x3000) return "Angry";
        if (extended == 0x4000) return "Depression";
        if (extended == 0x5000) return "At home";
        if (extended == 0x6000) return "At work";
        if ((s & 0x2000) != 0) return "Eating";
        return null;
    }

    private String detectQipStatusFromCapabilities(byte[] capabilitiesOld) {
        if (capabilitiesOld == null || capabilitiesOld.length < 16) {
            return null;
        }
        final byte[] marker = hex("B7,07,43,78,F5,0C,77,77,97,77,57,78,50,2D,05");
        for (int i = 0; i + 15 < capabilitiesOld.length; i++) {
            boolean markerMatch = true;
            for (int k = 0; k < marker.length; k++) {
                if (capabilitiesOld[i + k] != marker[k]) {
                    markerMatch = false;
                    break;
                }
            }
            if (!markerMatch) {
                continue;
            }
            int code = capabilitiesOld[i + 15] & 0xFF;
            switch (code) {
                case 0x70:
                    return "Depression";
                case 0x71:
                    return "Angry";
                case 0x72:
                    return "At home";
                case 0x73:
                    return "At work";
                case 0x74:
                    return "Eating";
                case 0x75:
                    return "Free for chat";
                case 0x76:
                    return "At home";
                case 0x77:
                    return "At work";
                case 0x78:
                    return "Eating";
                case 0x79:
                    return "Angry";
                default:
                    AppLogger.log("STATUS", "QIP capabilities marker found with unknown code=0x"
                            + String.format("%02X", code));
                    return null;
            }
        }
        return null;
    }

    private String inferQipStatusFromXStatus(String xStatus) {
        if (xStatus == null || "None".equals(xStatus)) {
            return null;
        }
        if ("Thinking".equals(xStatus)) return "Free for chat";
        if ("Angry".equals(xStatus)) return "Angry";
        if ("Depression".equals(xStatus)) return "Depression";
        if ("At home".equals(xStatus)) return "At home";
        if ("At work".equals(xStatus)) return "At work";
        if ("Eating".equals(xStatus)) return "Eating";
        return null;
    }

    private boolean isQipExtraStatus(int raw) {
        return mapQipStatus(raw) != null
                || raw == 0x00002000
                || raw == 0x00002001
                || raw == 0x00003000
                || raw == 0x00004000
                || raw == 0x00005000
                || raw == 0x00006000
                || raw == 0x10002001
                || raw == 0x10003000
                || raw == 0x10004000
                || raw == 0x10005000
                || raw == 0x10006000;
    }

    private static String ipFromDword(int dword) {
        int b0 = (dword >>> 24) & 0xFF;
        int b1 = (dword >>> 16) & 0xFF;
        int b2 = (dword >>> 8) & 0xFF;
        int b3 = dword & 0xFF;
        return b0 + "." + b1 + "." + b2 + "." + b3;
    }

    private static String ipFromBytes(byte[] buf, int offset) {
        if (buf == null || offset + 4 > buf.length) {
            return "";
        }
        int b0 = getByte(buf, offset);
        int b1 = getByte(buf, offset + 1);
        int b2 = getByte(buf, offset + 2);
        int b3 = getByte(buf, offset + 3);
        return b0 + "." + b1 + "." + b2 + "." + b3;
    }

}
