package org.jimm.android.net;

import android.content.Context;
import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.Contact;
import org.jimm.android.state.AppState;
import org.jimm.android.state.ConnectionState;
import org.jimm.android.net.IcqGateway.SearchCallback;
import org.jimm.android.net.IcqGateway.SearchResult;
import org.jimm.android.net.IcqGateway.UserInfo;
import org.jimm.android.net.IcqGateway.UserInfoCallback;
import org.jimm.android.net.IcqGateway.SaveProfileCallback;
import org.jimm.legacy.protocol.*;
import org.jimm.legacy.protocol.IcqProfileFields.Field;
import org.jimm.legacy.transport.MainSession;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

final class MetaService {
    record Session(MainSession transport, SessionReplies replies, long attempt, String account, String profileId) {}
    record PendingUserInfo(UserInfo info, UserInfoCallback callback) {}
    record Search(boolean bootstrap, List<SearchResult> rows) {}
    private static final int SEARCH_TLV_UIN = 0x0136;
    private static final int SEARCH_TLV_NICK = 0x0154;
    private static final int SEARCH_TLV_ONLY_ONLINE = 0x0230;
    private final Context appContext;
    private final Runnable startupReady;
    private final Consumer<String> statusChanged;

    MetaService(Context appContext, Runnable startupReady, Consumer<String> statusChanged) {
        this.appContext = appContext;
        this.startupReady = startupReady;
        this.statusChanged = statusChanged;
    }

    void search(Session session, String query, SearchCallback callback) throws IOException {
        String text = query.trim();
        if (!text.matches("[0-9]{1,10}")) {
            search(session, text, new IcqGateway.SearchFilters(0, 0, 0, 0), callback);
            return;
        }
        openSearch(session, SEARCH_TLV_UIN, text, new IcqGateway.SearchFilters(0, 0, 0, 0), false)
                .onComplete((rows, error) -> callback.onComplete(rows == null ? java.util.Collections.emptyList() : rows,
                        error == null ? null : error.getMessage()));
    }

    void search(Session session, String query, IcqGateway.SearchFilters filters, SearchCallback callback)
            throws IOException {
        String text = query.trim();
        if (text.length() > 255) throw new IOException("Search query is too long");
        var requests = new ArrayList<java.util.concurrent.CompletableFuture<List<SearchResult>>>();
        boolean numericUin = text.matches("[0-9]{1,10}") && Long.parseLong(text) <= 0xFFFFFFFFL;
        Map<Integer, String> fields = new java.util.LinkedHashMap<>();
        if (!text.isEmpty()) {
            if (numericUin) fields.put(SEARCH_TLV_UIN, text);
            if (text.matches("[+0-9(). -]+") && text.replaceAll("[^0-9]", "").length() >= 3) {
                for (int tag : new int[]{0x0276, 0x028A, 0x02C6}) fields.put(tag, text);
            }
            if (text.contains("@")) fields.put(0x015E, text);
            if (!text.contains("@") && (text.contains(".") || text.contains("://"))) {
                fields.put(0x0213, text);
                fields.put(0x02DA, text);
            }
            if (!text.contains("@") && !text.matches("[+0-9(). -]+") && !text.contains("://")) {
                for (int tag : new int[]{SEARCH_TLV_NICK, 0x0140, 0x014A}) fields.put(tag, "*" + text + "*");
            }
        } else {
            fields.put(0, "");
        }
        if (fields.isEmpty()) fields.put(SEARCH_TLV_NICK, "*" + text + "*");
        for (var field : fields.entrySet()) {
            var result = new java.util.concurrent.CompletableFuture<List<SearchResult>>();
            requests.add(result);
            try {
                openSearch(session, field.getKey(), field.getValue(), filters, false)
                        .onComplete((rows, error) -> {
                            if (error == null) result.complete(rows);
                            else result.completeExceptionally(error);
                        });
            } catch (IOException error) {
                result.completeExceptionally(error);
            }
        }
        java.util.concurrent.CompletableFuture.allOf(requests.toArray(
                new java.util.concurrent.CompletableFuture<?>[0])).whenComplete((ignored, error) -> {
            Map<String, SearchResult> rows = new java.util.LinkedHashMap<>();
            for (var request : requests) {
                if (!request.isCompletedExceptionally()) {
                    for (SearchResult row : request.join()) rows.putIfAbsent(row.getUin(), row);
                }
            }
            callback.onComplete(new ArrayList<>(rows.values()),
                    error == null || !rows.isEmpty() ? null : error.getCause().getMessage());
        });
    }

    void bootstrap(Session session) throws IOException {
        if (!session.account().matches("[0-9]{1,10}")) return;
        var pending = openSearch(session, SEARCH_TLV_UIN, session.account(),
                new IcqGateway.SearchFilters(0, 0, 0, 0), true);
        pending.onComplete((rows, error) -> {
            if (error == null && ConnectionState.isCurrent(session.attempt())) startupReady.run();
        });
    }

    private SessionReplies.Pending<Search, List<SearchResult>> openSearch(Session session, int field,
            String query, IcqGateway.SearchFilters filters, boolean bootstrap) throws IOException {
        var payload = new ByteArrayOutputStream();
        writeWord(payload, field == SEARCH_TLV_UIN && filters.isEmpty() ? 0x0569 : 0x055F, false);
        if (field == SEARCH_TLV_UIN) {
            writeWord(payload, SEARCH_TLV_UIN, false);
            writeWord(payload, 4, false);
            long uin = Long.parseLong(query);
            if (uin > 0xFFFFFFFFL) throw new IOException("Invalid UIN");
            for (int i = 0; i < 4; i++) payload.write((int) (uin >>> (8 * i)));
        } else if (field != 0) {
            writeAsciizSearchTlv(payload, field, query);
        }
        if (filters.minimumAge() != 0 || filters.maximumAge() != 0) {
            writeWord(payload, 0x0168, false);
            writeWord(payload, 4, false);
            writeWord(payload, filters.minimumAge(), false);
            writeWord(payload, filters.maximumAge() == 0 ? 0xFFFF : filters.maximumAge(), false);
        }
        if (filters.gender() != 0) {
            writeWord(payload, 0x017C, false);
            writeWord(payload, 1, false);
            payload.write(filters.gender());
        }
        if (filters.marital() != 0) {
            writeWord(payload, 0x012C, false);
            writeWord(payload, 2, false);
            writeWord(payload, filters.marital(), false);
        }
        writeWord(payload, SEARCH_TLV_ONLY_ONLINE, false);
        writeWord(payload, 1, false);
        payload.write(bootstrap ? 1 : 0);
        var packet = session.transport().getSession().buildToIcqSrvPacket(2, session.account(),
                ToIcqSrvPacket.CLI_META_SUBCMD, payload.toByteArray());
        var request = session.replies().searches.open(packet.getIcqSequence(), new Search(bootstrap, new ArrayList<>()),
                20_000, "Server search timed out");
        try {
            session.transport().sendPacket(packet);
            return request;
        } catch (IOException ex) {
            request.fail(ex);
            throw ex;
        }
    }

    void receive(SessionReplies replies, FromIcqSrvPacket packet) {
        if (handleMetaSetFullInfoAck(replies, packet)) return;
        var pending = replies.searches.find(packet.getIcqSequence());
        if (pending != null) {
            byte[] data = packet.getData();
            if (data == null || data.length < 3) {
                if (pending.context().bootstrap()) pending.complete(java.util.Collections.emptyList());
                else pending.fail(new IOException("Empty search response"));
                return;
            }
            int type = getWord(data, 0);
            if (type != 0xA401 && type != 0xAE01) return;
            boolean success = getByte(data, 2) == 0x0A;
            if (!pending.context().bootstrap() && success) {
                IcqSearchRecord record = IcqSearchRecord.decode(data, 5);
                if (record == null) {
                    pending.fail(new IOException("Corrupted search response"));
                    return;
                }
                String status = switch (record.presence()) {
                    case ONLINE -> "Online";
                    case OFFLINE -> "Offline";
                    case UNKNOWN -> "Unknown";
                };
                pending.context().rows().add(new SearchResult(record.uin(), record.nick(),
                        (record.firstName() + " " + record.lastName()).trim(), record.email(),
                        record.requiresAuthorization(), status));
            }
            if (!success || type == 0xAE01) pending.complete(new ArrayList<>(pending.context().rows()));
            return;
        }
        handleUserInfoMeta(replies, packet);
    }

    private static int getByte(byte[] data, int offset) { return data[offset] & 255; }
    private static int getWord(byte[] data, int offset) { return getByte(data, offset) << 8 | getByte(data, offset + 1); }
    private static int getWordLE(byte[] data, int offset) { return getByte(data, offset) | getByte(data, offset + 1) << 8; }
    private static String hexWord(int value) { return String.format(java.util.Locale.ROOT, "0x%04X", value); }
    private static void putWordLE(byte[] data, int at, int value) {
        data[at] = (byte) value;
        data[at + 1] = (byte) (value >>> 8);
    }
    private static void putDwordLE(byte[] data, int at, int value) {
        putWordLE(data, at, value);
        putWordLE(data, at + 2, value >>> 16);
    }
    private static void writeWord(ByteArrayOutputStream out, int value, boolean big) {
        out.write(big ? value >>> 8 : value);
        out.write(big ? value : value >>> 8);
    }

    void requestUserInfo(Session session, String uin, UserInfoCallback callback) throws IOException {
        if (uin == null || !uin.matches("\\d+")) {
            callback.onComplete(null, "Invalid UIN");
            return;
        }

        byte[] payload = new byte[6];
        putWordLE(payload, 0, ToIcqSrvPacket.CLI_META_REQMOREINFO_TYPE);
        putDwordLE(payload, 2, (int) Long.parseLong(uin));

        ToIcqSrvPacket packet = session.transport().getSession()
                .buildToIcqSrvPacket(0x0002, session.account(), ToIcqSrvPacket.CLI_META_SUBCMD, payload);
        var context = new PendingUserInfo(new UserInfo(uin), callback);
        var replies = session.replies();
        long attempt = session.attempt();
        var request = replies.profileReads.open(packet.getIcqSequence(), context, 20_000L, "Profile request timed out");
        try {
            session.transport().sendPacket(packet);
        } catch (IOException ex) {
            request.fail(ex);
            throw ex;
        }
        request.onComplete((info, failure) -> {
            UserInfo snapshot;
            synchronized (context) {
                snapshot = info != null ? info : context.info().fields.isEmpty() ? null : context.info().copy();
            }
            boolean current = ConnectionState.isCurrent(attempt);
            if (!current || failure instanceof SessionReplies.Closed) {
                context.callback().onComplete(null, current ? failure.getMessage() : "Session changed before the profile arrived");
                return;
            }
            finishUserInfo(context, snapshot, failure == null ? null : failure.getMessage(), attempt);
        });
        AppLogger.log("INFO", "User info request sent: " + uin);
    }

    void requestOwnProfile(Session session, UserInfoCallback callback) throws IOException {
        if (session.account() == null || !session.account().matches("\\d+")) {
            callback.onComplete(null, "Current UIN is not set");
            return;
        }
        requestUserInfo(session, session.account(), (profile, error) -> {
            if (profile != null && (error == null || profile.fields.containsKey(Field.NICK))) {
                saveOwnNickname(session.profileId(), profile.getNick());
            }
            callback.onComplete(profile, error);
        });
    }

    public static String cachedOwnNickname(Context context, String uin) {
        var prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context);
        String profile = uin.equals(prefs.getString("acc_uin", "").trim()) ? org.jimm.android.AccountStore.profile(prefs) : uin;
        return context.getSharedPreferences("own_nicknames", Context.MODE_PRIVATE).getString(profile, "");
    }

    private void saveOwnNickname(String uin, String nickname) {
        appContext.getSharedPreferences("own_nicknames", Context.MODE_PRIVATE)
                .edit().putString(uin, nickname.trim()).apply();
    }

    void saveOwnProfile(Session session, UserInfo profile, boolean publishEmail,
                                             SaveProfileCallback callback) throws IOException {
        if (profile == null || !session.account().equals(profile.getUin())) {
            throw new IOException("Active account has changed");
        }
        Map<Field, String> main = new EnumMap<>(profile.fields);
        String additionalEmails = main.remove(Field.EDIT_EMAILS);
        Set<Field> saved = java.util.EnumSet.noneOf(Field.class);
        if (!main.isEmpty()) {
            String error = sendProfileUpdate(session, IcqProfileUpdate.encode(main, publishEmail),
                    FromIcqSrvPacket.META_SET_FULLINFO_ACK);
            if (error != null) {
                callback.onComplete(saved, error);
                return;
            }
            saved.addAll(main.keySet());
            if (main.containsKey(Field.NICK)) saveOwnNickname(session.profileId(), profile.getNick());
        }
        if (additionalEmails == null) {
            callback.onComplete(saved, null);
            return;
        }
        try {
            byte[] expected = IcqProfileUpdate.encodeAdditionalEmails(additionalEmails);
            String error = sendProfileUpdate(session, expected, IcqProfileUpdate.ADDITIONAL_EMAILS_ACK);
            if (error != null) {
                callback.onComplete(saved, error);
                return;
            }
            requestOwnProfile(session, (actual, readError) -> {
                if (actual != null && actual.fields.containsKey(Field.EDIT_EMAILS)) {
                    try {
                        if (java.util.Arrays.equals(expected, IcqProfileUpdate.encodeAdditionalEmails(actual.get(Field.EDIT_EMAILS)))) {
                            saved.add(Field.EDIT_EMAILS);
                            callback.onComplete(saved, null);
                            return;
                        }
                    } catch (IOException ignored) {
                        // The server returned a list that differs from the submitted entries.
                    }
                }
                callback.onComplete(saved, "The server did not confirm the additional email addresses");
            });
        } catch (IOException ex) {
            callback.onComplete(saved, ex.getMessage());
        }
    }

    private String sendProfileUpdate(Session session, byte[] payload, int ackType) throws IOException {
        ToIcqSrvPacket packet = session.transport().getSession()
                .buildToIcqSrvPacket(0x0002, session.account(), ToIcqSrvPacket.CLI_META_SUBCMD, payload);
        var request = session.replies().profileWrites.open(packet.getIcqSequence(), ackType, 10_000L, "Profile save timed out");
        try {
            session.transport().sendPacket(packet);
            int result = request.await();
            return result == 0x0A ? null : "Server rejected profile save: code=" + hexWord(result);
        } finally {
            request.cancel();
        }
    }

    private void handleUserInfoMeta(SessionReplies replies, FromIcqSrvPacket packet) {
        byte[] data = packet.getData();
        if (data == null || data.length < 3) {
            return;
        }

        int type = getWordLE(data, 0);
        if (!IcqProfileFields.supports(type)) {
            return;
        }

        var request = replies.profileReads.find(packet.getIcqSequence());
        if (request == null) return;
        var context = request.context();
        UserInfo completed = null;
        String error = null;
        synchronized (context) {
            if (getByte(data, 2) != 0x0A) {
                if (type == 0x00C8 || type == 0x00FA) error = "Server did not return the full profile";
            } else {
                try {
                    context.info().fields.putAll(IcqProfileFields.decode(type, data));
                } catch (java.nio.BufferUnderflowException ex) {
                    AppLogger.logWarn("INFO", "Truncated user info section " + hexWord(type));
                }
            }
            // Older servers omit the continuation flag. Affiliations end the profile.
            if (error == null && type == 0x00FA) completed = context.info().copy();
        }
        if (error != null) request.fail(new IOException(error));
        else if (completed != null) request.complete(completed);
    }

    private void finishUserInfo(PendingUserInfo request, UserInfo info, String error, long attempt) {
        if (ConnectionState.isCurrent(attempt) && info != null && (error == null || !info.getBirthday().isEmpty())) {
            AppState state = AppState.get(appContext);
            Contact contact = state.findContact(info.getUin());
            if (contact != null && !contact.getProfileBirthday().equals(info.getBirthday())) {
                contact.setProfileBirthday(info.getBirthday());
                state.save(appContext);
                statusChanged.accept(info.getUin());
            }
        }
        request.callback().onComplete(info, error);
        AppLogger.log("INFO", error == null ? "User info received" : "User info incomplete: " + error);
    }

    private boolean handleMetaSetFullInfoAck(SessionReplies replies, FromIcqSrvPacket packet) {
        byte[] data = packet.getData();
        if (data == null || data.length < 3) return false;
        var pending = replies.profileWrites.find(packet.getIcqSequence());
        if (pending == null || getWordLE(data, 0) != pending.context()) return false;
        pending.complete(getByte(data, 2));
        return true;
    }

    private static void writeAsciizSearchTlv(ByteArrayOutputStream out, int type, String value) {
        writeWord(out, type, false);
        byte[] raw = value.getBytes(java.nio.charset.Charset.forName("windows-1251"));
        writeWord(out, raw.length + 3, false);
        writeWord(out, raw.length + 1, false);
        out.write(raw, 0, raw.length);
        out.write(0);
    }

}
