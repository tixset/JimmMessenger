package org.jimm.legacy.protocol;

import java.util.Locale;

/** Capability GUIDs from QIP 2005 and the historical custom X-status extensions. */
public enum QipXStatus {
    NONE("None", 0, ""),
    ANGRY("Angry", 1, "01D8D7EEAC3B492AA58DD3D877E66B92"),
    DUCK("Duck", 2, "5A581EA1E580430CA06F612298B7E4C7"),
    TIRED("Tired", 3, "83C9B78E77E74378B2C5FB6CFCC35BEC"),
    PARTY("Party", 4, "E601E41C33734BD1BC06811D6C323D81"),
    BEER("Beer", 5, "8C50DBAE81ED4786ACCA16CC3213C7B7"),
    THINKING("Thinking", 6, "3FB0BD36AF3B4A609EEFCF190F6A5A7F"),
    EATING("Eating", 7, "F8E8D7B282C4414290F810C6CE0A89A6"),
    TV("TV", 8, "80537DE2A4674A76B3546DFD075F5EC6"),
    FRIENDS("Friends", 9, "F18AB52EDC57491D99DC6444502457AF"),
    COFFEE("Coffee", 10, "1B78AE31FA0B4D3893D1997EEEAFB218"),
    MUSIC("Music", 11, "61BEE0DD8BDD475D8DEE5F4BAACF19A7"),
    BUSINESS("Business", 12, "488E14898ACA4A0882AA77CE7A165208"),
    CAMERA("Camera", 13, "107A9A1812324DA4B6CD0879DB780F09"),
    FUNNY("Funny", 14, "6F4930984F7C4AFFA27634A03BCEAEA7"),
    PHONE("Phone", 15, "1292E5501B644F66B206B29AF378E48D"),
    GAMES("Games", 16, "D4A611D08F014EC09223C5B6BEC6CCF0"),
    COLLEGE("College", 17, "609D52F8A29A49A6B2A02524C5E9D260"),
    SHOPPING("Shopping", 18, "63627337A03F49FF80E5F709CDE0A4EE"),
    SICK("Sick", 19, "1F7A4071BF3B4E60BC324C5787B04CF1"),
    SLEEPING("Sleeping", 20, "785E8C4840D34C65886F04CF3F3F43DF"),
    SURFING("Surfing", 21, "A6ED557E6BF744D4A5D4D2E7D95CE81F"),
    INTERNET("Internet", 22, "12D07E3EF885489E8E97A72A6551E58D"),
    ENGINEERING("Engineering", 23, "BA74DB3E9E24434B87B62F6B8DFEE50F"),
    TYPING("Typing", 24, "634F6BD8ADD24AA1AAB9115BC26D05A1"),
    CHINA1("Picnic", 25, "2CE0E4E57C6443709C3A7A1CE878A7DC"),
    CHINA2("PPC", 26, "101117C9A3B040F981AC49E159FBD5D4"),
    CHINA3("Mobile", 27, "160C60BBDD4443F39140050F00E6C009"),
    CHINA4("Relaxing", 28, "6443C6AF22604517B58CD7DF8E290352"),
    CHINA5("WC", 29, "16F5B76FA9D240358CC5C084703C98FA"),
    DE1("Question", 30, "631436FF3F8A40D0A5CB7B66E051B364"),
    DE2("Ironing clothes", 31, "B70867F538254327A1FFCF4CC1939797"),
    DE3("Heart", 32, "DDCF0EA971954048A9C6413206D6F280"),
    RU_LOVE("In love", 34, "CD5643A2C94C4724B52CDC0124A1D0CD"),
    RU_SEARCH("Search", 33, "D4E2B0BA334E4FA598D0117DBF4D3CC8"),
    RU_JOURNAL("Diary", 35, "0072D9084AD143DD91996F026966026F"),
    SEX("Sex", 36, "E601E41C33734BD1BC06811D6C323D82"),
    SMOKING("Smoking", 37, "3FB0BD36AF3B4A609EEFCF190F6A5A7E");

    private static final QipXStatus[] STATUSES = values();

    private final String label;
    private final int sprite;
    private final byte[] capability;

    QipXStatus(String label, int sprite, String guid) {
        this.label = label;
        this.sprite = sprite;
        capability = new byte[guid.length() / 2];
        for (int i = 0; i < capability.length; i++) {
            capability[i] = (byte) Integer.parseInt(guid.substring(i * 2, i * 2 + 2), 16);
        }
    }

    public String label() {
        return label;
    }

    public int sprite() {
        return sprite;
    }

    public byte[] capability() {
        return capability.clone();
    }

    public static QipXStatus fromName(String name) {
        if (name == null) {
            return NONE;
        }
        String label = name.trim();
        for (QipXStatus status : STATUSES) {
            if (status.label.equalsIgnoreCase(label)) {
                return status;
            }
        }
        return switch (label.toLowerCase(Locale.ROOT)) {
            case "shoping" -> SHOPPING;
            case "@", "@internet" -> INTERNET;
            case "china1", "unknown" -> CHINA1;
            case "china2" -> CHINA2;
            case "china3" -> CHINA3;
            case "china4", "man" -> CHINA4;
            case "china5" -> CHINA5;
            case "de1" -> DE1;
            case "de2", "way" -> DE2;
            case "de3" -> DE3;
            case "rulove" -> RU_LOVE;
            case "rusearch" -> RU_SEARCH;
            case "rujournal" -> RU_JOURNAL;
            case "smoke", "cigarette" -> SMOKING;
            default -> NONE;
        };
    }

    public static QipXStatus fromCapabilities(byte[] data) {
        if (data == null) {
            return NONE;
        }
        for (int offset = 0; offset + 16 <= data.length; offset++) {
            for (QipXStatus status : STATUSES) {
                if (status != NONE && status.matches(data, offset)) {
                    return status;
                }
            }
        }
        return NONE;
    }

    private boolean matches(byte[] data, int offset) {
        for (int i = 0; i < capability.length; i++) {
            if (capability[i] != data[offset + i]) {
                return false;
            }
        }
        return true;
    }

    // BART mood IDs are a different namespace. Prefer the actual QIP capability if present.
    public static String labelForMood(int mood) {
        return switch (mood) {
            case 0 -> SHOPPING.label;
            case 1 -> DUCK.label;
            case 2 -> TIRED.label;
            case 3 -> PARTY.label;
            case 4 -> BEER.label;
            case 5 -> THINKING.label;
            case 6 -> EATING.label;
            case 7 -> TV.label;
            case 8 -> FRIENDS.label;
            case 9 -> COFFEE.label;
            case 10 -> MUSIC.label;
            case 11 -> BUSINESS.label;
            case 12 -> CAMERA.label;
            case 13 -> FUNNY.label;
            case 14 -> PHONE.label;
            case 15, 81 -> GAMES.label;
            case 16 -> COLLEGE.label;
            case 17 -> SICK.label;
            case 18, 70 -> SLEEPING.label;
            case 19 -> SURFING.label;
            case 20 -> INTERNET.label;
            case 21 -> ENGINEERING.label;
            case 22 -> TYPING.label;
            case 23 -> ANGRY.label;
            case 61 -> DE3.label;
            case 76 -> RU_LOVE.label;
            case 68 -> CHINA5.label;
            case 71 -> CHINA3.label;
            case 77 -> DE1.label;
            case 83 -> "On the way";
            case 84 -> RU_JOURNAL.label;
            case 85 -> RU_SEARCH.label;
            default -> mood < 0 ? NONE.label : "Mood " + mood;
        };
    }
}
