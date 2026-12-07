package org.jimm.legacy.protocol;

import org.jimm.legacy.protocol.IcqProfileFields.Field;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Map;

public final class IcqProfileUpdate {
    private IcqProfileUpdate() {}

    public static byte[] encode(Map<Field, String> fields, boolean publishEmail) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        word(out, ToIcqSrvPacket.CLI_SET_FULLINFO);
        for (Map.Entry<Field, String> entry : fields.entrySet()) {
            Field field = entry.getKey();
            String value = entry.getValue();
            switch (field) {
                case NICK -> string(out, 0x0154, value);
                case FIRST_NAME -> string(out, 0x0140, value);
                case LAST_NAME -> string(out, 0x014A, value);
                case EMAIL -> string(out, 0x015E, value, publishEmail ? 0 : 1);
                case GENDER -> number(out, 0x017C,
                        "Female".equals(value) ? 1 : "Male".equals(value) ? 2 : 0, 1);
                case BIRTHDAY -> birthday(out, value);
                case HOME_PAGE -> string(out, 0x0213, value);
                case LANGUAGE_1, LANGUAGE_2, LANGUAGE_3 ->
                        number(out, 0x0186, parseUnsigned(value, 255, "Language code"), 1);
                case HOME_COUNTRY -> number(out, 0x01A4, parseUnsigned(value, 65534, "Home country code"), 2);
                case HOME_CITY -> string(out, 0x0190, value);
                case HOME_STATE -> string(out, 0x019A, value);
                case HOME_ZIP -> number(out, 0x026C, parseUnsigned(value, 0xFFFFFFFFL, "Home postal code"), 4);
                case HOME_PHONE -> string(out, 0x0276, value);
                case HOME_FAX -> string(out, 0x0280, value);
                case MOBILE -> string(out, 0x028A, value);
                case HOME_ADDRESS -> string(out, 0x0262, value);
                case ORIGIN_COUNTRY -> number(out, 0x0334, parseUnsigned(value, 65534, "Place of birth country code"), 2);
                case ORIGIN_CITY -> string(out, 0x0320, value);
                case ORIGIN_STATE -> string(out, 0x032A, value);
                case TIME_ZONE -> number(out, 0x0316, timeZone(value), 1);
                case WORK_COUNTRY -> number(out, 0x02B2, parseUnsigned(value, 65534, "Work country code"), 2);
                case WORK_CITY -> string(out, 0x029E, value);
                case WORK_STATE -> string(out, 0x02A8, value);
                case WORK_ZIP -> number(out, 0x02BC, parseUnsigned(value, 0xFFFFFFFFL, "Work postal code"), 4);
                case WORK_PHONE -> string(out, 0x02C6, value);
                case WORK_FAX -> string(out, 0x02D0, value);
                case WORK_ADDRESS -> string(out, 0x0294, value);
                case COMPANY -> string(out, 0x01AE, value);
                case DEPARTMENT -> string(out, 0x01B8, value);
                case OCCUPATION -> number(out, 0x01CC, parseUnsigned(value, 65534, "Occupation code"), 2);
                case POSITION -> string(out, 0x01C2, value);
                case WORK_WEB -> string(out, 0x02DA, value);
                case ABOUT -> string(out, 0x0258, value);
                case EDIT_INTERESTS -> categories(out, 0x01EA, value, 4);
                case EDIT_PAST -> categories(out, 0x01D6, value, 3);
                default -> throw new IOException("Field is not supported by this profile update: " + field);
            }
        }
        if (out.size() > 0xFF00) throw new IOException("Profile update is too large");
        return out.toByteArray();
    }

    public static final int ADDITIONAL_EMAILS_ACK = 0x0087;

    public static final int MAX_ADDITIONAL_EMAILS = 16;

    public static byte[] encodeAdditionalEmails(String value) throws IOException {
        var lines = lines(value, MAX_ADDITIONAL_EMAILS);
        var out = new ByteArrayOutputStream();
        word(out, 0x040B);
        out.write(lines.length);
        for (String line : lines) {
            String[] parts = line.split("\\|", 2);
            if (parts.length != 2 || !(parts[0].trim().equalsIgnoreCase("Public")
                    || parts[0].trim().equalsIgnoreCase("Private"))) {
                throw new IOException("Use one address per line: Public | email or Private | email");
            }
            String email = parts[1].trim();
            if (!email.matches("[^\\s@|]+@[^\\s@|]+") || email.length() > 254) {
                throw new IOException("Enter a valid email address");
            }
            out.write(parts[0].trim().equalsIgnoreCase("Public") ? 0 : 1);
            packedText(out, email);
        }
        return out.toByteArray();
    }

    private static String[] lines(String value, int max) throws IOException {
        String[] result = java.util.Arrays.stream(value.split("\\r?\\n", -1)).map(String::trim).filter(line -> !line.isEmpty()).toArray(String[]::new);
        if (result.length > max) throw new IOException("Enter at most " + max + " entries");
        return result;
    }

    private static void categories(ByteArrayOutputStream out, int tag, String value, int max) throws IOException {
        String[] rows = lines(value, max);
        if (rows.length == 0) rows = new String[]{"0 |"};
        for (String row : rows) {
            String[] parts = row.split("\\|", 2);
            if (parts.length != 2) throw new IOException("Use one entry per line: category code | description");
            var item = new ByteArrayOutputStream();
            word(item, (int) parseUnsigned(parts[0].trim(), 65535, "Category code"));
            packedText(item, parts[1].trim());
            word(out, tag);
            word(out, item.size());
            byte[] data = item.toByteArray();
            out.write(data, 0, data.length);
        }
    }

    private static void packedText(ByteArrayOutputStream out, String text) throws IOException {
        byte[] raw = text.getBytes(StandardCharsets.UTF_8);
        if (raw.length > 4096 || text.indexOf(0) >= 0) {
            throw new IOException("Profile text contains an invalid character or exceeds 4096 bytes");
        }
        word(out, raw.length + 1);
        out.write(raw, 0, raw.length);
        out.write(0);
    }

    private static void string(ByteArrayOutputStream out, int tag, String value, int... trailing) throws IOException {
        byte[] text = value.getBytes(StandardCharsets.UTF_8);
        if (text.length > 4096 || value.indexOf(0) >= 0) {
            throw new IOException("Profile text contains an invalid character or exceeds 4096 bytes");
        }
        word(out, tag);
        word(out, text.length + 3 + trailing.length);
        word(out, text.length + 1);
        out.write(text, 0, text.length);
        out.write(0);
        for (int item : trailing) out.write(item);
    }

    private static long parseUnsigned(String value, long max, String label) throws IOException {
        if (value.isEmpty()) return 0;
        try {
            if (value.matches("[0-9]+")) {
                long number = Long.parseLong(value);
                if (number <= max) return number;
            }
        } catch (NumberFormatException ignored) {
            // Report the same validation message for invalid or oversized values.
        }
        throw new IOException(label + " must be a whole number from 0 to " + max);
    }

    private static void birthday(ByteArrayOutputStream out, String value) throws IOException {
        int day = 0, month = 0, year = 0;
        if (!value.isEmpty()) {
            if (!value.matches("[0-9]{2}\\.[0-9]{2}\\.[0-9]{4}")) {
                throw new IOException("Enter a valid birthday in DD.MM.YYYY format");
            }
            day = Integer.parseInt(value.substring(0, 2));
            month = Integer.parseInt(value.substring(3, 5));
            year = Integer.parseInt(value.substring(6, 10));
            Calendar calendar = new GregorianCalendar();
            calendar.clear();
            calendar.setLenient(false);
            calendar.set(year, month - 1, day);
            try {
                calendar.getTimeInMillis();
            } catch (IllegalArgumentException ex) {
                throw new IOException("Enter a valid birthday in DD.MM.YYYY format", ex);
            }
        }
        word(out, 0x023A);
        word(out, 6);
        word(out, year);
        word(out, month);
        word(out, day);
    }

    private static int timeZone(String value) throws IOException {
        if (!value.matches("UTC[+\\-\u2212][0-9]{2}:(00|30)")) {
            throw new IOException("Enter a time zone in UTC±HH:MM format");
        }
        int hours = Integer.parseInt(value.substring(4, 6));
        int minutes = hours * 60 + Integer.parseInt(value.substring(7, 9));
        if (minutes > 14 * 60) throw new IOException("Time zone must be within 14 hours of UTC");
        int halves = minutes / 30;
        return value.charAt(3) == '+' ? -halves : halves;
    }

    private static void number(ByteArrayOutputStream out, int tag, long value, int width) {
        word(out, tag);
        word(out, width);
        for (int i = 0; i < width; i++) out.write((int) (value >>> (8 * i)));
    }

    private static void word(ByteArrayOutputStream out, int value) {
        out.write(value & 255);
        out.write(value >>> 8 & 255);
    }
}
