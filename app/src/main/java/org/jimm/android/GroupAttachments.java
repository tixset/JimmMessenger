package org.jimm.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import androidx.preference.PreferenceManager;

import org.jimm.android.model.ChatMessage;
import org.jimm.android.net.GroupChats;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class GroupAttachments {
    private static final long LIMIT = 16L * 1024 * 1024;
    private static final String MESSAGE = "group-file/";
    private static final String NOTICE = "SYS:FILE:";
    private static final ThreadPoolExecutor WORK = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(64));
    private static final java.util.Set<String> SYNCS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final java.util.Set<String> RESYNC = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private record Session(Context app, String profile, String scope, String account, String base,
                           SharedPreferences store) {
        String key(String group) { return profile + "/" + account + "/" + base + "/" + group + "/"; }
        boolean current() {
            return profile.equals(AccountStore.profile(app)) && scope.equals(AppState.get(app).historyScope())
                    && base.equals(endpoint(app));
        }
    }

    private record Attachment(String id, String sender, String name, long size, long created, long expires, long sequence) {}

    private GroupAttachments() {}

    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("group_webapi", Context.MODE_PRIVATE);
    }

    public static void clearLocalData(Context context, String profile) {
        var store = settings(context);
        var edit = store.edit();
        for (String key : store.getAll().keySet()) if (key.startsWith(profile + "/")) edit.remove(key);
        edit.apply();
    }

    static void removeProfile(Context context, String profile) {
        settings(context).edit().remove("base/" + profile).apply();
    }

    static String endpoint(Context context) {
        return settings(context).getString("base/" + AccountStore.profile(context), "");
    }

    static String normalizeEndpoint(String input) {
        if (input.trim().isEmpty()) return "";
        URI uri = URI.create(input.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("Invalid WebAPI URL");
        }
        return uri.toASCIIString().replaceFirst("/+$", "");
    }

    static void setEndpoint(Context context, String input) {
        settings(context).edit().putString("base/" + AccountStore.profile(context), normalizeEndpoint(input)).apply();
    }

    private static Session session(Context context) {
        Context app = context.getApplicationContext();
        return new Session(app, AccountStore.profile(app), AppState.get(app).historyScope(),
                PreferenceManager.getDefaultSharedPreferences(app).getString("acc_uin", "").trim(),
                endpoint(app), settings(app));
    }

    public static boolean isAttachment(ChatMessage message) { return message.getId().startsWith(MESSAGE); }

    public static boolean notice(Context context, String group, String text) {
        if (!text.startsWith(NOTICE)) return false;
        String[] parts = text.substring(NOTICE.length()).split(":", -1);
        if (parts.length == 2 && GroupChats.validUin(parts[0]) && validUuid(parts[1])) sync(context, group);
        return true;
    }

    public static void syncAll(Context context) {
        if (endpoint(context).isEmpty()) return;
        for (String group : GroupChats.active(context).groups()) sync(context, group);
    }

    public static void sync(Context context, String group) {
        Session session = session(context);
        String key = session.key(group);
        if (session.base().isEmpty() || !GroupChats.validUin(group)) return;
        synchronized (SYNCS) {
            if (!SYNCS.add(key)) {
                RESYNC.add(key);
                return;
            }
        }
        submit(() -> {
            try {
                String cursorKey = key + "cursor";
                boolean persistentHistory = PreferenceManager.getDefaultSharedPreferences(session.app())
                        .getBoolean("ui_save_history", true);
                long after = persistentHistory ? session.store().getLong(cursorKey, 0) : 0;
                while (session.current()) {
                    long cursor = after;
                    JSONObject page = json(authorized(session, "GET", path(group) + "?after=" + after, null));
                    var files = page.getJSONArray("files");
                    if (files.length() > 100) throw new IOException("Invalid attachment page");
                    for (int i = 0; i < files.length(); i++) {
                        Attachment attachment = parse(files.getJSONObject(i));
                        if (attachment.sequence() <= cursor) throw new IOException("Invalid attachment sequence");
                        cursor = attachment.sequence();
                        if (!save(session, group, attachment)) return;
                    }
                    long next = page.getLong("cursor");
                    boolean more = page.getBoolean("hasMore");
                    if (next != cursor || more && next <= after) throw new IOException("Invalid attachment cursor");
                    if (persistentHistory && !session.store().edit().putLong(cursorKey, next).commit()) return;
                    if (!more) return;
                    after = next;
                }
            } catch (Exception ignored) {
                // A failed page is replayed from the last committed cursor.
            } finally {
                boolean again;
                synchronized (SYNCS) {
                    SYNCS.remove(key);
                    again = RESYNC.remove(key);
                }
                if (again && session.current()) sync(session.app(), group);
            }
        }, () -> {
            synchronized (SYNCS) {
                SYNCS.remove(key);
                RESYNC.remove(key);
            }
        });
    }

    static void upload(Context context, String group, AttachmentPreview.FileInfo file, Consumer<Integer> result) {
        Session session = session(context);
        if (session.base().isEmpty()) { result.accept(R.string.group_webapi_required); return; }
        if (file.bytes() == 0 || file.bytes() > LIMIT) { result.accept(R.string.group_file_limit); return; }
        String key = session.key(group) + "upload/" + file.uri() + "/" + file.name();
        submit(() -> {
            int outcome = R.string.group_file_failed;
            try {
                String id = session.store().getString(key, null);
                if (id == null) {
                    id = UUID.randomUUID().toString();
                    if (!session.store().edit().putString(key, id).commit()) throw new IOException("Could not save upload ID");
                }
                String name = file.name().replaceAll("[\\\\/\\p{Cntrl}]", "_").trim();
                if (name.isEmpty() || name.equals(".") || name.equals("..")
                        || name.getBytes(StandardCharsets.UTF_8).length > 255) {
                    result.accept(R.string.group_file_name_invalid);
                    return;
                }
                JSONObject response = json(authorized(session, "PUT", path(group) + "/" + id, connection -> {
                    connection.setRequestProperty("Content-Type", "application/octet-stream");
                    connection.setRequestProperty("Content-Disposition", "attachment; filename*=UTF-8''" + Uri.encode(name));
                    connection.setDoOutput(true);
                    if (file.bytes() > 0) connection.setFixedLengthStreamingMode(file.bytes());
                    else connection.setChunkedStreamingMode(8192);
                    try (InputStream input = session.app().getContentResolver().openInputStream(file.uri());
                         OutputStream output = connection.getOutputStream()) {
                        copy(input, output, LIMIT);
                    }
                }));
                Attachment attachment = parse(response);
                if (!id.equals(attachment.id()) || !session.account().equals(attachment.sender())) {
                    throw new IOException("Invalid upload response");
                }
                if (save(session, group, attachment)) {
                    session.store().edit().remove(key).commit();
                    outcome = R.string.group_file_sent;
                }
            } catch (HttpError error) {
                outcome = status(error.code);
                if (error.code == 409) session.store().edit().remove(key).commit();
            } catch (Exception ignored) { }
            result.accept(outcome);
        }, () -> result.accept(R.string.group_file_failed));
    }

    static void download(Context context, ChatMessage message, Uri destination, Consumer<Integer> result) {
        Session session = session(context);
        String group = message.getContactUin();
        String id = message.getId().substring(message.getId().lastIndexOf('/') + 1);
        submit(() -> {
            int outcome = R.string.group_file_failed;
            java.io.File temporary = null;
            boolean saved = false;
            try {
                if (session.base().isEmpty() || !validUuid(id)) throw new IOException("Attachment unavailable");
                temporary = java.io.File.createTempFile("group-file-", ".part", session.app().getCacheDir());
                downloadBytes(session, group, id, temporary);
                if (!session.current()) throw new IOException("Account changed");
                try (var input = new java.io.FileInputStream(temporary);
                     var output = session.app().getContentResolver().openOutputStream(destination, "w")) {
                    if (output == null) throw new IOException("Could not open destination");
                    copy(input, output, LIMIT);
                }
                saved = true;
                outcome = R.string.group_file_downloaded;
            } catch (HttpError error) { outcome = status(error.code); }
            catch (Exception ignored) { }
            finally {
                if (temporary != null) temporary.delete();
                if (!saved) deleteDestination(session.app(), destination);
            }
            result.accept(outcome);
        }, () -> {
            deleteDestination(session.app(), destination);
            result.accept(R.string.group_file_failed);
        });
    }

    private static void downloadBytes(Session session, String group, String id, java.io.File temporary)
            throws Exception {
        for (int attempt = 0; attempt < 2; attempt++) {
            long offset = temporary.length();
            var response = authorized(session, "GET", path(group) + "/" + id, offset == 0 ? null
                    : connection -> connection.setRequestProperty("Range", "bytes=" + offset + "-"));
            try {
                boolean appended = offset > 0 && response.getResponseCode() == HttpURLConnection.HTTP_PARTIAL;
                String range = response.getHeaderField("Content-Range");
                if (appended && (range == null || !range.startsWith("bytes " + offset + "-"))) {
                    throw new IOException("Unexpected attachment range");
                }
                long expected = response.getContentLengthLong();
                try (var input = response.getInputStream();
                     var output = new java.io.FileOutputStream(temporary, appended)) {
                    long count = copy(input, output, LIMIT - (appended ? offset : 0));
                    if (expected >= 0 && expected != count) throw new IOException("Incomplete attachment");
                }
                return;
            } catch (IOException error) {
                if (attempt != 0 || error instanceof HttpError) throw error;
            } finally {
                response.disconnect();
            }
        }
    }

    private static void deleteDestination(Context context, Uri destination) {
        try { android.provider.DocumentsContract.deleteDocument(context.getContentResolver(), destination); }
        catch (Exception ignored) { }
    }

    private static int status(int code) {
        return switch (code) {
            case 404 -> R.string.group_file_unavailable;
            case 409 -> R.string.group_file_conflict;
            case 413 -> R.string.group_file_limit;
            case 503 -> R.string.group_file_retry;
            case 507 -> R.string.group_file_quota;
            default -> R.string.group_file_failed;
        };
    }

    private static boolean save(Session session, String group, Attachment file) {
        AppState state = AppState.get(session.app());
        synchronized (state) {
            if (!session.current()) return false;
            // Keep the ID stable across upload acknowledgments, notices and list pages.
            String id = MESSAGE + group + "/" + file.id();
            if (state.findMessage(session.scope(), group, id) == null) {
                state.addMessage(ChatMessage.systemNotice(id, group, file.name(), file.created() * 1000,
                        !session.account().equals(file.sender()), false));
            }
        }
        IcqGateway.get(session.app()).refreshConversation(group);
        return true;
    }

    private static Attachment parse(JSONObject json) throws Exception {
        var file = new Attachment(json.getString("id"), json.getString("sender"), json.getString("name"),
                json.getLong("size"), json.getLong("createdAt"), json.getLong("expiresAt"), json.getLong("sequence"));
        if (!validUuid(file.id()) || !GroupChats.validUin(file.sender()) || file.size() < 1 || file.size() > LIMIT
                || file.sequence() <= 0 || file.created() < 1 || file.created() > Long.MAX_VALUE / 1000
                || file.name().isEmpty() || file.name().matches("(?s).*[\\\\/\\p{Cntrl}].*")
                || file.name().getBytes(StandardCharsets.UTF_8).length > 255) throw new IOException("Invalid attachment");
        return file;
    }

    private static boolean validUuid(String id) { return id.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"); }

    private static String path(String group) {
        if (!GroupChats.validUin(group)) throw new IllegalArgumentException("Invalid group");
        return "/icq/groups/" + group + "/files";
    }

    private interface Body { void write(HttpURLConnection connection) throws Exception; }
    private static final class HttpError extends IOException {
        final int code;
        HttpError(int code) { super("WebAPI HTTP " + code); this.code = code; }
    }

    private static HttpURLConnection connect(Session session, String method, String path) throws Exception {
        if (!session.current()) throw new IOException("Account changed");
        var connection = (HttpURLConnection) URI.create(session.base() + path).toURL().openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(12_000);
        connection.setReadTimeout(20_000);
        connection.setInstanceFollowRedirects(false);
        return connection;
    }

    private static String login(Session session) throws Exception {
        String password = CredentialStore.password(PreferenceManager.getDefaultSharedPreferences(session.app()));
        if (!session.current() || password.isEmpty()) throw new IOException("Account changed or password missing");
        var connection = connect(session, "POST", "/auth/clientLogin?f=json");
        byte[] body = new JSONObject().put("username", session.account()).put("password", password)
                .toString().getBytes(StandardCharsets.UTF_8);
        try {
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(body.length);
            try (var output = connection.getOutputStream()) { output.write(body); }
            check(connection);
            String token = json(connection).getJSONObject("response").getJSONObject("data").getJSONObject("token").getString("a");
            if (token.isEmpty() || token.indexOf('\r') >= 0 || token.indexOf('\n') >= 0) throw new IOException("Invalid token");
            return token;
        } finally {
            java.util.Arrays.fill(body, (byte) 0);
            connection.disconnect();
        }
    }

    // Only the single HTTP worker accesses this cache. Tokens stay in memory.
    private static final android.util.LruCache<String, String> TOKENS = new android.util.LruCache<>(12);
    private static final android.util.LruCache<String, Long> RETRY_AT = new android.util.LruCache<>(12);

    private static HttpURLConnection authorized(Session session, String method, String path, Body body) throws Exception {
        String key = session.key("");
        Long retryAt = RETRY_AT.get(key);
        if (retryAt != null && System.currentTimeMillis() < retryAt) throw new HttpError(503);
        for (int attempt = 0; attempt < 2; attempt++) {
            String token = TOKENS.get(key);
            if (token == null) {
                token = login(session);
                TOKENS.put(key, token);
            }
            var connection = connect(session, method, path);
            try {
                connection.setRequestProperty("Authorization", "Bearer " + token);
                if (body != null) body.write(connection);
                check(connection);
                return connection;
            } catch (Exception error) {
                if (error instanceof HttpError http && http.code == 503) {
                    RETRY_AT.put(key, retryAfter(connection.getHeaderField("Retry-After")));
                }
                connection.disconnect();
                if (!(error instanceof HttpError http) || http.code != 401) throw error;
                TOKENS.remove(key);
            }
        }
        throw new HttpError(401);
    }

    private static long retryAfter(String header) {
        long now = System.currentTimeMillis();
        if (header != null) {
            try {
                long seconds = Long.parseLong(header.trim());
                if (seconds >= 0 && seconds < (Long.MAX_VALUE - now) / 1000) return now + seconds * 1000;
            } catch (NumberFormatException ignored) {
                try {
                    var httpDate = new java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US);
                    httpDate.setLenient(false);
                    var parsed = httpDate.parse(header);
                    if (parsed != null) return parsed.getTime();
                } catch (java.text.ParseException invalid) { }
            }
        }
        return now + 5_000;
    }

    private static void check(HttpURLConnection connection) throws IOException {
        int status = connection.getResponseCode();
        if (status < 200 || status >= 300) throw new HttpError(status);
    }

    private static JSONObject json(HttpURLConnection connection) throws Exception {
        try (var input = connection.getInputStream(); var output = new java.io.ByteArrayOutputStream()) {
            copy(input, output, 256 * 1024);
            return new JSONObject(new String(output.toByteArray(), StandardCharsets.UTF_8));
        } finally { connection.disconnect(); }
    }

    private static long copy(InputStream input, OutputStream output, long limit) throws IOException {
        if (input == null) throw new IOException("Could not open attachment");
        byte[] buffer = new byte[16384];
        long total = 0;
        for (int count; (count = input.read(buffer)) != -1;) {
            total += count;
            if (total > limit) throw new HttpError(413);
            output.write(buffer, 0, count);
        }
        if (total == 0) throw new IOException("Empty attachment");
        return total;
    }

    private static void submit(Runnable action, Runnable rejected) {
        try { WORK.execute(action); }
        catch (java.util.concurrent.RejectedExecutionException ex) { rejected.run(); }
    }
}
