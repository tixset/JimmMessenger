package org.jimm.legacy.protocol;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class IcqProfileFields {
    public enum Field {
        NICK, FIRST_NAME, LAST_NAME, EMAIL, EXTRA_EMAILS, AUTH_REQUIRED, PUBLISH_EMAIL,
        HOME_CITY, HOME_STATE, HOME_PHONE, HOME_FAX, HOME_ADDRESS, MOBILE, HOME_ZIP, HOME_COUNTRY, TIME_ZONE,
        WORK_CITY, WORK_STATE, WORK_PHONE, WORK_FAX, WORK_ADDRESS, WORK_ZIP, WORK_COUNTRY,
        COMPANY, DEPARTMENT, POSITION, OCCUPATION, WORK_WEB,
        AGE, GENDER, HOME_PAGE, BIRTHDAY, LANGUAGES, LANGUAGE_1, LANGUAGE_2, LANGUAGE_3, MARITAL, ORIGIN_CITY, ORIGIN_STATE, ORIGIN_COUNTRY,
        ABOUT, INTERESTS, PAST, ORGANIZATIONS, WEB_CENTER, EDIT_EMAILS, EDIT_INTERESTS, EDIT_PAST
    }

    private static final Charset LEGACY_TEXT = Charset.forName("windows-1251");

    private IcqProfileFields() {}

    public static boolean supports(int type) {
        return switch (type) {
            case 0x00C8, 0x00D2, 0x00DC, 0x00E6, 0x00EB, 0x00F0, 0x00FA, 0x010E -> true;
            default -> false;
        };
    }

    public static Map<Field, String> decode(int type, byte[] payload) {
        ByteBuffer data = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN);
        data.position(3); // META subtype and result
        Map<Field, String> fields = new EnumMap<>(Field.class);
        switch (type) {
            case 0x00C8 -> {
                readFields(data, fields, Field.NICK, Field.FIRST_NAME, Field.LAST_NAME, Field.EMAIL,
                        Field.HOME_CITY, Field.HOME_STATE, Field.HOME_PHONE, Field.HOME_FAX,
                        Field.HOME_ADDRESS, Field.MOBILE, Field.HOME_ZIP);
                if (data.remaining() >= 2) {
                    put(fields, Field.HOME_COUNTRY, number(word(data)));
                }
                if (data.remaining() >= 2) {
                    put(fields, Field.TIME_ZONE, timeZone(data.get()));
                    put(fields, Field.AUTH_REQUIRED, data.get() == 0 ? "Yes" : "No");
                }
                if (data.remaining() >= 3) {
                    data.getShort(); // web-aware and direct connection flags
                    put(fields, Field.PUBLISH_EMAIL, data.get() == 0 ? "Yes" : "No");
                }
            }
            case 0x00D2 -> {
                readFields(data, fields, Field.WORK_CITY, Field.WORK_STATE, Field.WORK_PHONE,
                        Field.WORK_FAX, Field.WORK_ADDRESS, Field.WORK_ZIP);
                put(fields, Field.WORK_COUNTRY, number(word(data)));
                readFields(data, fields, Field.COMPANY, Field.DEPARTMENT, Field.POSITION);
                put(fields, Field.OCCUPATION, number(word(data)));
                readFields(data, fields, Field.WORK_WEB);
            }
            case 0x00DC -> {
                put(fields, Field.AGE, number(word(data)));
                int gender = octet(data);
                put(fields, Field.GENDER, gender == 1 ? "Female" : gender == 2 ? "Male" : "");
                readFields(data, fields, Field.HOME_PAGE);
                if (data.remaining() >= 4) {
                    int year = word(data);
                    int month = octet(data);
                    int day = octet(data);
                    if (year > 0 && month > 0 && month <= 12 && day > 0 && day <= 31) {
                        put(fields, Field.BIRTHDAY, String.format(Locale.ROOT, "%02d.%02d.%04d", day, month, year));
                    }
                }
                List<String> languages = new ArrayList<>();
                for (Field slot : new Field[]{Field.LANGUAGE_1, Field.LANGUAGE_2, Field.LANGUAGE_3}) {
                    if (!data.hasRemaining()) break;
                    int code = octet(data);
                    put(fields, slot, number(code));
                    if (code != 0) {
                        languages.add(language(code));
                    }
                }
                put(fields, Field.LANGUAGES, String.join(", ", languages));
                if (data.remaining() >= 8) {
                    word(data); // reserved
                    readFields(data, fields, Field.ORIGIN_CITY, Field.ORIGIN_STATE);
                    put(fields, Field.ORIGIN_COUNTRY, number(word(data)));
                }
            }
            case 0x00E6 -> readFields(data, fields, Field.ABOUT);
            case 0x00EB -> {
                List<String> emails = new ArrayList<>();
                List<String> editable = new ArrayList<>();
                for (int i = octet(data); i > 0; i--) {
                    int privacy = octet(data);
                    String email = string(data);
                    if (!email.isEmpty()) editable.add((privacy == 0 ? "Public" : "Private") + " | " + email);
                    if (privacy == 0 && !email.isEmpty()) {
                        emails.add(email);
                    }
                }
                put(fields, Field.EXTRA_EMAILS, String.join("\n", emails));
                fields.put(Field.EDIT_EMAILS, String.join("\n", editable));
            }
            case 0x00F0 -> readCategories(data, fields, Field.INTERESTS, Field.EDIT_INTERESTS);
            case 0x00FA -> {
                readCategories(data, fields, Field.PAST, Field.EDIT_PAST);
                readCategories(data, fields, Field.ORGANIZATIONS, null);
            }
            case 0x010E -> {
                int enabled = octet(data);
                int category = word(data);
                String keywords = string(data);
                if (enabled != 0) {
                    put(fields, Field.WEB_CENTER, categoryText(category, keywords));
                }
            }
        }
        return fields;
    }

    private static void readFields(ByteBuffer data, Map<Field, String> fields, Field... keys) {
        for (Field key : keys) {
            if (!data.hasRemaining()) {
                return;
            }
            put(fields, key, string(data));
        }
    }

    private static void put(Map<Field, String> fields, Field key, String value) {
        if (!value.isEmpty()) {
            fields.put(key, value);
        }
    }

    private static void readCategories(ByteBuffer data, Map<Field, String> fields, Field display, Field edit) {
        List<String> names = new ArrayList<>();
        List<String> editable = new ArrayList<>();
        for (int i = data.hasRemaining() ? octet(data) : 0; i > 0; i--) {
            int code = word(data);
            String text = string(data);
            String name = categoryText(code, text);
            if (!name.isEmpty()) {
                names.add(name);
                editable.add(code + " | " + text);
            }
        }
        put(fields, display, String.join("\n", names));
        if (edit != null) fields.put(edit, String.join("\n", editable));
    }

    private static String categoryText(int code, String keywords) {
        return keywords.isEmpty() ? (code == 0 ? "" : "Category " + code) : keywords;
    }

    private static String string(ByteBuffer data) {
        int length = word(data);
        byte[] text = new byte[length];
        data.get(text);
        if (length > 0 && text[length - 1] == 0) {
            length--;
        }
        ByteBuffer bytes = ByteBuffer.wrap(text, 0, length);
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(bytes).toString().trim();
        } catch (CharacterCodingException ex) {
            return new String(text, 0, length, LEGACY_TEXT).trim();
        }
    }

    private static int octet(ByteBuffer data) {
        return Byte.toUnsignedInt(data.get());
    }

    private static int word(ByteBuffer data) {
        return Short.toUnsignedInt(data.getShort());
    }

    private static String number(int value) {
        return value == 0 || value == 0xFFFF ? "" : Integer.toString(value);
    }

    private static String timeZone(byte code) {
        int minutes = -30 * code;
        if (Math.abs(minutes) > 14 * 60) {
            return "";
        }
        return String.format(Locale.ROOT, "UTC%s%02d:%02d",
                minutes < 0 ? "−" : "+", Math.abs(minutes) / 60, Math.abs(minutes) % 60);
    }

    private static String language(int code) {
        return switch (code) {
            case 7 -> "Chinese";
            case 12 -> "English";
            case 13 -> "Esperanto";
            case 17 -> "French";
            case 19 -> "German";
            case 26 -> "Italian";
            case 27 -> "Japanese";
            case 35 -> "Polish";
            case 36 -> "Portuguese";
            case 38 -> "Russian";
            case 43 -> "Spanish";
            case 50 -> "Ukrainian";
            default -> "Language " + code;
        };
    }
}
