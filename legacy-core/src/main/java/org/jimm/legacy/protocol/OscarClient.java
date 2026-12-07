package org.jimm.legacy.protocol;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public enum OscarClient {
    UNKNOWN("Unknown", "Unknown"),
    JIMM_ANDROID("Jimm for Android", "Android device"),
    QIP_2005("QIP 2005", "Windows desktop client"),
    JIMM("Jimm", "Mobile client");

    private static final byte[] ANDROID = marker("*Jimm Android");
    private static final byte[] LEGACY_JIMM = "*Jimm ".getBytes(StandardCharsets.US_ASCII);
    // Present among the capability GUIDs in the bundled QIP 2005 executable.
    private static final byte[] QIP = {
            0x56, 0x3F, (byte) 0xC8, 0x09, 0x0B, 0x6F, 0x41, (byte) 0xBD,
            (byte) 0x9F, 0x79, 0x42, 0x26, 0x09, (byte) 0xDF, (byte) 0xA2, (byte) 0xF3
    };

    private final String label;
    private final String device;

    OscarClient(String label, String device) {
        this.label = label;
        this.device = device;
    }

    public String label() { return label; }
    public String device() { return device; }

    public static byte[] androidCapability() {
        return ANDROID.clone();
    }

    public static OscarClient fromCapabilities(byte[] data) {
        if (data == null) {
            return UNKNOWN;
        }
        OscarClient legacy = UNKNOWN;
        for (int i = 0; i + 16 <= data.length; i += 16) {
            if (matches(data, i, ANDROID)) {
                return JIMM_ANDROID;
            }
            if (matches(data, i, QIP)) {
                return QIP_2005;
            }
            if (matches(data, i, LEGACY_JIMM)) {
                legacy = JIMM;
            }
        }
        return legacy;
    }

    public static OscarClient fromStoredValue(String name) {
        try {
            return valueOf(name);
        } catch (IllegalArgumentException ex) {
            return UNKNOWN;
        }
    }

    private static byte[] marker(String label) {
        return Arrays.copyOf(label.getBytes(StandardCharsets.US_ASCII), 16);
    }

    private static boolean matches(byte[] data, int offset, byte[] marker) {
        for (int i = 0; i < marker.length; i++) {
            if (data[offset + i] != marker[i]) {
                return false;
            }
        }
        return true;
    }
}
