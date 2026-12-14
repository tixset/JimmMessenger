package org.jimm.android.logging;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Pattern;

public final class DiagnosticReport {
    private static final Pattern SNAC = Pattern.compile(
            "(?:<-|->) family=0x[0-9A-Fa-f]{4} cmd=0x[0-9A-Fa-f]{4} len=[0-9]{1,9}");
    private static final Pattern ICQSRV = Pattern.compile("<- (?:icqsrv )?subcmd=0x[0-9A-Fa-f]{4} len=[0-9]{1,9}");
    private static final Pattern FLAP = Pattern.compile(
            "(?:sendPacket len=[0-9]{1,9}, ch=[0-9]{1,3}|read FLAP marker=[0-9]{1,3}, ch=[0-9]{1,3}, len=[0-9]{1,9})");
    private static final Pattern RESULT = Pattern.compile(".*: code=(0x[0-9A-Fa-f]{4})(?: |$).*");
    private static final Pattern TYPING = Pattern.compile(
            "(Sent|Received) (started|stopped|paused|closed) (?:to|from) peer=[0-9]{1,10}");
    private static final Pattern HEADER = Pattern.compile("^[0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3} \\[[^\\]]+\\] ");

    private DiagnosticReport() {}

    public static String create(long since) {
        StringBuilder report = new StringBuilder("Jimm Messenger diagnostic report\n");
        report.append("Scope: retained events from this app session\n\n");
        SimpleDateFormat time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US);
        int included = 0;
        for (AppLogger.Entry entry : AppLogger.getEntries()) {
            if (entry.timestamp < since) continue;
            String metadata = metadata(entry);
            if (metadata == null) continue;
            report.append(time.format(new Date(entry.timestamp))).append(" ")
                    .append(entry.level.name()).append(" ").append(metadata).append('\n');
            included++;
        }
        if (included == 0) report.append("No diagnostic events for this period.\n");
        return report.toString();
    }

    private static String metadata(AppLogger.Entry entry) {
        String message = HEADER.matcher(entry.line).replaceFirst("");
        if (AppLogger.isReleaseLog()) return message;
        return safeMetadata(entry.tag, message, entry.level);
    }

    static String releaseMessage(String tag, String line, AppLogger.Level level, Throwable error) {
        String message = HEADER.matcher(line).replaceFirst("");
        String metadata = safeMetadata(tag, message, level);
        if (metadata != null) return metadata;
        if (level.priority < AppLogger.Level.WARN.priority) return null;
        String severity = level == AppLogger.Level.ERROR ? "error" : "warning";
        return error == null ? severity : severity + " (" + error.getClass().getSimpleName() + ")";
    }

    private static String safeMetadata(String tag, String message, AppLogger.Level level) {
        return switch (tag) {
            case "SNAC" -> SNAC.matcher(message).matches() ? "SNAC " + message : null;
            case "ICQSRV" -> ICQSRV.matcher(message).matches() ? "ICQSRV " + message : null;
            case "LEGACY-TRANSPORT" -> FLAP.matcher(message).matches() ? "FLAP " + message : null;
            case "ROSTER" -> {
                var match = RESULT.matcher(message);
                yield match.matches() ? "SSI update result " + match.group(1) : null;
            }
            case "LEGACY-AUTH" -> {
                if (message.startsWith("execute() ")) yield "Authorization started";
                if (message.startsWith("complete() ")) yield "Authorization completed";
                if (message.startsWith("Authorization ") && level == AppLogger.Level.ERROR) {
                    yield "Authorization failed";
                }
                yield null;
            }
            case "TYPING" -> {
                var match = TYPING.matcher(message);
                if (match.matches()) yield "Typing " + match.group(1).toLowerCase(Locale.ROOT) + " " + match.group(2);
                yield "Outgoing indicator disabled".equals(message) ? "Outgoing typing indicator disabled" : null;
            }
            case "NET" -> {
                if (message.startsWith("Main session connected:")) yield "BOS session connected";
                if (message.startsWith("Main session lost")) yield "Main session lost";
                yield null;
            }
            case "STARTUP" -> {
                if (SNAC.matcher(message).matches()) yield "BOS " + message;
                if (ICQSRV.matcher(message).matches()) yield "BOS " + message;
                yield "Startup handshake complete on BOS service ready SNAC".equals(message)
                        ? "BOS handshake complete" : null;
            }
            case "INFO" -> {
                if (message.startsWith("User info request sent:")) yield "Profile request sent";
                if ("User info received".equals(message)) yield "Profile received";
                if (message.startsWith("User info incomplete:")) yield "Profile incomplete";
                yield null;
            }
            case "MSG" -> message.matches("Incoming ICBM channel [0-9]{1,5}")
                    ? message : "Offline messages acknowledged".equals(message) ? message : null;
            default -> null;
        };
    }
}
