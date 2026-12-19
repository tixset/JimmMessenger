package org.jimm.android.state;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.ChatMessage;
import org.jimm.android.model.Contact;
import org.jimm.legacy.protocol.OscarClient;
import org.jimm.legacy.protocol.QipXStatus;
import org.jimm.legacy.protocol.SsiPrivacy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

public final class AppState {
    private static final String PREFS = "jimm_state";

    private static AppState instance;

    private final Context appContext;
    private final SharedPreferences preferences;
    private String storageScope = "";
    private final java.util.Map<String, Long> clearedConversations = new java.util.HashMap<>();
    private boolean connected;
    private String server = "";
    private String currentUin = "";
    private String status = "Online";
    private boolean automaticAway;
    private String xStatus = "None";
    private String ownXStatusText = "";
    private boolean birthdayBalloon;
    private String privateStatus = SsiPrivacy.Mode.DEFAULT.label();
    private long trafficSent;
    private long trafficReceived;

    public record ContactGroup(int id, String name) {
        @Override
        public String toString() {
            return name;
        }
    }

    private final List<ContactGroup> groups = new ArrayList<>();
    private String rosterScope = "";
    private final List<Contact> contacts = new ArrayList<>();
    private final List<String> templates = new ArrayList<>();
    private final List<ChatMessage> messages = new ArrayList<>();
    private final List<String> visibleList = new ArrayList<>();
    private final List<String> invisibleList = new ArrayList<>();
    private final List<String> ignoreList = new ArrayList<>();

    private AppState(Context context) {
        appContext = context.getApplicationContext();
        preferences = PreferenceManager.getDefaultSharedPreferences(appContext);
    }

    public static synchronized AppState get(Context context) {
        if (instance == null) {
            instance = new AppState(context);
            String uin = org.jimm.android.AccountStore.profile(instance.preferences);
            instance.storageScope = scopeFor(instance.appContext, uin);
            instance.load(instance.appContext);
        }
        return instance;
    }

    // Keep legacy state and history with the account that first opens them after upgrading.
    private static String scopeFor(Context context, String uin) {
        SharedPreferences legacy = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String owner = legacy.getString("legacyAccountUin", "");
        if (uin.isEmpty()) return owner.isEmpty() ? "" : "signed_out";
        if (!uin.matches("[0-9]{1,10}")) return uin;
        if (owner.isEmpty()) {
            legacy.edit().putString("legacyAccountUin", uin).apply();
            return "";
        }
        return owner.equals(uin) ? "" : uin;
    }

    public synchronized void selectAccount(Context context, String uin) {
        String scope = scopeFor(context, uin);
        if (!scope.equals(storageScope)) {
            save(context);
            storageScope = scope;
            load(context);
        }
        connected = false;
        currentUin = "";
        server = "";
    }

    private SharedPreferences statePreferences(Context context) {
        return context.getSharedPreferences(storageScope.isEmpty() ? PREFS : PREFS + "_" + storageScope,
                Context.MODE_PRIVATE);
    }

    public synchronized boolean isConnected() {
        return connected;
    }

    public synchronized void setConnected(boolean connected) {
        this.connected = connected;
    }

    public synchronized String getServer() {
        return server;
    }

    public synchronized void setServer(String server) {
        this.server = server == null ? "" : server;
    }

    public synchronized String getCurrentUin() {
        return currentUin;
    }

    public synchronized void setCurrentUin(String currentUin) {
        this.currentUin = currentUin == null ? "" : currentUin;
    }

    public synchronized String getStatus() {
        return automaticAway ? "Away" : status;
    }

    public synchronized void setStatus(String status) {
        this.status = status;
        automaticAway = false;
    }

    public synchronized boolean setAutomaticAway(boolean away) {
        if (away && !"Online".equalsIgnoreCase(status)) return false;
        if (automaticAway == away) return false;
        automaticAway = away;
        return true;
    }

    public synchronized String getXStatus() {
        return xStatus;
    }

    public synchronized void setXStatus(String xStatus) {
        this.xStatus = xStatus;
    }

    public synchronized String getOwnXStatusText() {
        return ownXStatusText;
    }

    public synchronized void setOwnXStatusText(String text) {
        ownXStatusText = text;
    }

    public synchronized boolean isBirthdayBalloonEnabled() {
        return birthdayBalloon;
    }

    public synchronized void setBirthdayBalloonEnabled(boolean enabled) {
        birthdayBalloon = enabled;
    }

    public synchronized String getPrivateStatus() {
        return privateStatus;
    }

    public synchronized void setPrivateStatus(String privateStatus) {
        this.privateStatus = privateStatus;
    }

    public synchronized long getTrafficSent() {
        return trafficSent;
    }

    public synchronized long getTrafficReceived() {
        return trafficReceived;
    }

    public synchronized void addTrafficSent(long bytes) {
        this.trafficSent += Math.max(0, bytes);
    }

    public synchronized void addTrafficReceived(long bytes) {
        this.trafficReceived += Math.max(0, bytes);
    }

    public synchronized void resetTraffic() {
        this.trafficSent = 0L;
        this.trafficReceived = 0L;
    }

    public synchronized List<Contact> getContacts() {
        return new ArrayList<>(contacts);
    }

    public synchronized List<ContactGroup> getContactGroups() {
        return new ArrayList<>(groups);
    }

    public synchronized String getRosterScope() {
        return rosterScope;
    }

    public synchronized void replaceServerRoster(String scope, List<ContactGroup> serverGroups,
                                                 List<Contact> serverContacts) {
        if (!rosterScope.isEmpty() && !rosterScope.equals(scope)) {
            if (rosterScope.endsWith("|" + scope)) {
                String oldPrefix = "contact_group_collapsed/" + rosterScope + "/";
                String newPrefix = "contact_group_collapsed/" + scope + "/";
                var edit = preferences.edit();
                preferences.getAll().forEach((key, value) -> {
                    if (key.startsWith(oldPrefix) && value instanceof Boolean collapsed) {
                        String newKey = newPrefix + key.substring(oldPrefix.length());
                        if (!preferences.contains(newKey)) edit.putBoolean(newKey, collapsed);
                    }
                });
                edit.apply();
            } else {
                contacts.clear();
            }
        }
        rosterScope = scope;
        groups.clear();
        groups.addAll(serverGroups);
        java.util.Set<String> serverUins = new java.util.HashSet<>();
        for (Contact contact : serverContacts) {
            serverUins.add(contact.getUin());
            confirmRosterContact(contact);
        }
        contacts.removeIf(contact -> contact.getServerItemId() > 0
                && !serverUins.contains(contact.getUin()));
    }

    public synchronized void addContactGroup(ContactGroup group) {
        groups.add(group);
    }

    public synchronized void renameContactGroup(int id, String name) {
        for (int i = 0; i < groups.size(); i++) {
            if (groups.get(i).id() == id) {
                groups.set(i, new ContactGroup(id, name));
                break;
            }
        }
    }

    public synchronized void removeContactGroup(int id) {
        groups.removeIf(group -> group.id() == id);
    }

    public synchronized Contact findContact(String uin) {
        for (Contact c : contacts) {
            if (c.getUin().equals(uin)) {
                return c;
            }
        }
        return null;
    }

    public synchronized void addContact(Contact contact) {
        if (findContact(contact.getUin()) == null) {
            new org.jimm.android.net.GroupChats(appContext, storageScope).restoreContactName(contact, null);
            contacts.add(contact);
        }
    }

    public synchronized void confirmRosterContact(Contact contact) {
        Contact existing = findContact(contact.getUin());
        new org.jimm.android.net.GroupChats(appContext, storageScope).restoreContactName(contact, existing);
        if (existing == null) {
            contacts.add(contact);
            return;
        }

        existing.setName(contact.getName());
        existing.setRegistrationMillis(contact.getRegistrationMillis());
        existing.setAuthorized(contact.isAuthorized());
        existing.setServerGroupId(contact.getServerGroupId());
        existing.setServerItemId(contact.getServerItemId());
    }

    public synchronized void removeContact(String uin) {
        for (Iterator<Contact> it = contacts.iterator(); it.hasNext();) {
            if (it.next().getUin().equals(uin)) {
                it.remove();
                break;
            }
        }
    }

    public synchronized List<String> getTemplates() {
        return new ArrayList<>(templates);
    }

    public synchronized void addTemplate(String template) {
        if (template != null && !template.trim().isEmpty()) {
            templates.add(template.trim());
        }
    }

    public synchronized void removeTemplate(int index) {
        if (index >= 0 && index < templates.size()) {
            templates.remove(index);
        }
    }

    public synchronized List<ChatMessage> latestConversations() {
        var latest = new java.util.HashMap<String, ChatMessage>();
        for (var row : history().latestConversations(storageScope)) {
            latest.put(row.peer, row.toMessage());
        }
        for (ChatMessage message : messages) {
            latest.merge(message.getContactUin(), message,
                    (previous, current) -> current.getTimestamp() >= previous.getTimestamp() ? current : previous);
        }
        return new ArrayList<>(latest.values());
    }

    public static final java.util.Comparator<ChatMessage> MESSAGE_ORDER =
            java.util.Comparator.comparingLong(ChatMessage::getTimestamp).thenComparing(ChatMessage::getId);

    public synchronized List<ChatMessage> getMessagesFor(String uin) {
        return getMessagesFor(uin, -1);
    }

    public synchronized List<ChatMessage> getMessagesFor(String uin, int limit) {
        List<ChatMessage> out = new ArrayList<>();
        var rows = history().recent(storageScope, uin, limit);
        for (int i = rows.size() - 1; i >= 0; i--) {
            out.add(rows.get(i).toMessage());
        }
        for (ChatMessage message : messages) {
            if (message.getContactUin().equals(uin)) out.add(message);
        }
        out.sort(MESSAGE_ORDER);
        if (limit >= 0 && out.size() > limit) return new ArrayList<>(out.subList(out.size() - limit, out.size()));
        return out;
    }

    public synchronized List<ChatMessage> linkCandidates(String scope, String peer, ChatMessage cursor,
                                                            boolean newer, int limit) {
        var result = new ArrayList<ChatMessage>();
        if (!scope.equals(storageScope)) return result;
        var rows = newer && cursor != null
                ? history().linksAfter(scope, peer, cursor.getTimestamp(), cursor.getId(), limit)
                : history().linkCandidates(scope, peer, cursor == null ? 0 : cursor.getTimestamp(),
                        cursor == null ? null : cursor.getId(), limit);
        for (var row : rows) result.add(row.toMessage());
        for (ChatMessage message : messages) {
            if (!peer.equals(message.getContactUin()) || message.isProtectedText()) continue;
            if (cursor != null) {
                int comparison = MESSAGE_ORDER.compare(message, cursor);
                if (newer ? comparison <= 0 : comparison >= 0) continue;
            }
            String text = message.getText().toLowerCase(java.util.Locale.ROOT);
            if (text.contains("http://") || text.contains("https://")) result.add(message);
        }
        result.sort(newer && cursor != null ? MESSAGE_ORDER : MESSAGE_ORDER.reversed());
        return result.size() <= limit ? result : new ArrayList<>(result.subList(0, limit));
    }

    public synchronized List<ChatMessage> searchMessages(String scope, String uin, String text, int limit) {
        return searchMessages(scope, uin, text, Long.MIN_VALUE, Long.MAX_VALUE, null, limit);
    }

    public synchronized List<ChatMessage> searchMessages(String scope, String uin, String text,
            long from, long until, Boolean incoming, int limit) {
        if (!storageScope.equals(scope)) return Collections.emptyList();
        String query = text.toLowerCase(java.util.Locale.ROOT);
        List<ChatMessage> out = new ArrayList<>();
        for (var row : history().searchFiltered(scope, uin, query, from, until, incoming, limit)) {
            out.add(row.toMessage());
        }
        for (ChatMessage message : messages) {
            if ((uin == null || message.getContactUin().equals(uin))
                    && message.getTimestamp() >= from && message.getTimestamp() < until
                    && (incoming == null || message.isIncoming() == incoming)
                    && message.getText().toLowerCase(java.util.Locale.ROOT).contains(query)) out.add(message);
        }
        out.sort(java.util.Comparator.comparingLong(ChatMessage::getTimestamp).reversed()
                .thenComparing(ChatMessage::getId, java.util.Comparator.reverseOrder()));
        return out.size() <= limit ? out : new ArrayList<>(out.subList(0, limit));
    }

    public synchronized ChatMessage findMessage(String scope, String peer, String id) {
        if (!storageScope.equals(scope)) return null;
        for (ChatMessage message : messages) {
            if (peer.equals(message.getContactUin()) && id.equals(message.getId())) return message;
        }
        var stored = history().find(scope, peer, id);
        return stored == null ? null : stored.toMessage();
    }

    public synchronized ChatMessage firstUnreadMessage(String peer) {
        var row = history().firstUnread(storageScope, peer);
        return firstMatching(peer, row, message -> message.isIncoming() && !message.isRead());
    }

    public synchronized ChatMessage firstMessageOnDate(String peer, long from, long to) {
        var row = history().firstOnDate(storageScope, peer, from, to);
        return firstMatching(peer, row, message -> message.getTimestamp() >= from && message.getTimestamp() < to);
    }

    private ChatMessage firstMatching(String peer, HistoryDatabase.Message row,
                                      java.util.function.Predicate<ChatMessage> matches) {
        ChatMessage earliest = row == null ? null : row.toMessage();
        for (ChatMessage message : messages) {
            if (peer.equals(message.getContactUin()) && matches.test(message)
                    && (earliest == null || MESSAGE_ORDER.compare(message, earliest) < 0)) earliest = message;
        }
        return earliest;
    }

    public synchronized List<ChatMessage> getMessageContext(String scope, String peer, String id, int radius) {
        return getMessageContext(scope, peer, id, radius, null);
    }

    public synchronized List<ChatMessage> getMessageContext(String scope, String peer, String id, int radius,
                                                            ChatMessage fallback) {
        List<ChatMessage> result = new ArrayList<>();
        if (!storageScope.equals(scope)) return result;
        var stored = history().find(scope, peer, id);
        ChatMessage anchor = stored == null ? null : stored.toMessage();
        if (anchor == null) {
            for (ChatMessage message : messages) {
                if (peer.equals(message.getContactUin()) && id.equals(message.getId())) {
                    anchor = message;
                    break;
                }
            }
        }
        if (anchor == null) anchor = fallback;
        if (anchor == null) return result;
        long time = anchor.getTimestamp();
        var before = new ArrayList<ChatMessage>();
        var after = new ArrayList<ChatMessage>();
        for (var row : history().before(scope, peer, id, time, radius)) {
            if (!id.equals(row.id)) before.add(row.toMessage());
        }
        for (var row : history().after(scope, peer, id, time, radius)) after.add(row.toMessage());
        for (ChatMessage message : messages) {
            if (peer.equals(message.getContactUin()) && !id.equals(message.getId())) {
                (MESSAGE_ORDER.compare(message, anchor) < 0 ? before : after).add(message);
            }
        }
        var ascending = MESSAGE_ORDER;
        before.sort(ascending);
        after.sort(ascending);
        result.addAll(before.subList(Math.max(0, before.size() - radius), before.size()));
        result.add(anchor);
        result.addAll(after.subList(0, Math.min(radius, after.size())));
        return result;
    }

    private static final long DAY_MS = 86_400_000L;
    private long nextHistoryPrune;

    public synchronized int historyRetentionDays() {
        return statePreferences(appContext).getInt("historyRetentionDays", 0);
    }

    public synchronized void setHistoryRetentionDays(int days, String expectedScope) {
        if (!storageScope.equals(expectedScope)) return;
        statePreferences(appContext).edit().putInt("historyRetentionDays", days).apply();
        nextHistoryPrune = 0;
        pruneHistory();
    }

    private void pruneHistory() {
        long now = System.currentTimeMillis();
        if (now < nextHistoryPrune) return;
        int days = historyRetentionDays();
        if (days > 0) history().prune(storageScope, now - days * DAY_MS);
        nextHistoryPrune = now + DAY_MS;
    }

    public synchronized java.util.Map<String, Long> getLastMessageTimestamps() {
        java.util.Map<String, Long> timestamps = new java.util.HashMap<>();
        for (var row : history().last(storageScope)) timestamps.put(row.peer, row.timestamp);
        for (ChatMessage message : messages) {
            timestamps.merge(message.getContactUin(), message.getTimestamp(), Math::max);
        }
        return timestamps;
    }

    public static void attachSavedFile(Context context, String profile, String peer, String id, String uri) {
        HistoryDatabase.get(context).messages().attachSavedFile(scopeFor(context, profile), peer, id, uri);
    }

    public static boolean referencesAttachment(Context context, String uri) {
        AppState state = get(context);
        synchronized (state) {
            for (ChatMessage message : state.messages) {
                if (uri.equals(message.getAttachment())) return true;
            }
        }
        return HistoryDatabase.get(context).messages().referencesAttachment(uri);
    }

    public synchronized String historyScope() { return storageScope; }

    public synchronized void addMessage(ChatMessage message) {
        if (message.isIncoming() && !message.isSystem() && preferences.getBoolean("ui_unarchive_on_message", true)) {
            var archive = appContext.getSharedPreferences("conversation_archive", Context.MODE_PRIVATE);
            String key = storageScope + "/" + message.getContactUin();
            if (archive.contains(key)) archive.edit().remove(key).apply();
        }
        if (saveHistoryEnabled()) {
            history().put(HistoryDatabase.Message.from(storageScope, message));
            pruneHistory();
        }
        else messages.add(message);
        if (message.isIncoming()) addTrafficReceived(message.getText().length());
        else addTrafficSent(message.getText().length());
    }

    public synchronized ChatMessage.Delivery currentDelivery(String id) {
        for (ChatMessage message : messages) {
            if (message.getId().equals(id)) return message.getDelivery();
        }
        return ChatMessage.Delivery.restore(history().delivery(storageScope, id));
    }

    public synchronized void updateDelivery(String scope, ChatMessage message, ChatMessage.Delivery delivery) {
        message.setDelivery(delivery);
        history().updateDelivery(scope, message.getId(), delivery.name());
        if (!scope.equals(storageScope)) return;
        for (ChatMessage transientMessage : messages) {
            if (transientMessage.getId().equals(message.getId())) transientMessage.setDelivery(delivery);
        }
    }

    public synchronized java.util.Set<String> getUnreadPeers() {
        var peers = new java.util.HashSet<>(history().unreadPeers(storageScope));
        for (ChatMessage message : messages) {
            if (message.isIncoming() && !message.isRead()) peers.add(message.getContactUin());
        }
        return peers;
    }

    public synchronized int unreadCount(String peer) {
        int count = history().unreadCount(storageScope, peer);
        for (ChatMessage message : messages) {
            if (message.isIncoming() && !message.isRead() && peer.equals(message.getContactUin())) count++;
        }
        return count;
    }

    public synchronized java.util.Map<String, Integer> unreadCounts() {
        var counts = new java.util.HashMap<String, Integer>();
        for (var row : history().unreadCounts(storageScope)) counts.put(row.peer, row.count);
        for (ChatMessage message : messages) {
            if (message.isIncoming() && !message.isRead()) counts.merge(message.getContactUin(), 1, Integer::sum);
        }
        return counts;
    }

    public synchronized List<ChatMessage> getUnreadMessages() {
        List<ChatMessage> out = new ArrayList<>();
        for (var row : history().unread(storageScope)) out.add(row.toMessage());
        for (ChatMessage message : messages) {
            if (message.isIncoming() && !message.isRead()) out.add(message);
        }
        out.sort(MESSAGE_ORDER);
        return out;
    }

    public synchronized void markContactMessagesRead(String uin) {
        history().markRead(storageScope, uin);
        for (ChatMessage message : messages) {
            if (message.getContactUin().equals(uin) && message.isIncoming()) message.setRead(true);
        }
    }

    public synchronized void markContactMessagesReadThrough(String uin, long through) {
        history().markReadThrough(storageScope, uin, through);
        for (ChatMessage message : messages) {
            if (message.isIncoming() && message.getContactUin().equals(uin) && message.getTimestamp() <= through) {
                message.setRead(true);
            }
        }
    }

    public record LocalDataSummary(long messages, int contacts, int groups) {}

    public synchronized LocalDataSummary localDataSummary() {
        return new LocalDataSummary(history().countAccount(storageScope) + messages.size(), contacts.size(), groups.size());
    }

    public synchronized void clearLocalAccountData(Context context) {
        history().clearAccount(storageScope);
        HistoryStore.removeImportedFiles(context, storageScope);
        messages.clear();
        contacts.clear();
        groups.clear();
        visibleList.clear();
        invisibleList.clear();
        rosterScope = "";
        currentUin = "";
        server = "";
        connected = false;
        save(context);
    }

    public synchronized boolean clearAccountHistory(String expectedScope) {
        if (!storageScope.equals(expectedScope)) return false;
        history().clearAccount(storageScope);
        messages.clear();
        return true;
    }

    public synchronized void clearMessagesFor(String uin) {
        history().clear(storageScope, uin);
        messages.removeIf(message -> message.getContactUin().equals(uin));
        clearedConversations.put(storageScope + "/" + uin, android.os.SystemClock.elapsedRealtimeNanos());
    }

    public synchronized boolean clearedSinceReceipt(String uin, long receivedAt) {
        Long clearedAt = clearedConversations.get(storageScope + "/" + uin);
        return clearedAt != null && receivedAt <= clearedAt;
    }

    public synchronized void removeMessageById(String scope, String id) {
        if (!scope.equals(storageScope)) return;
        history().remove(scope, id);
        messages.removeIf(row -> row.getId().equals(id));
    }

    public synchronized void removeMessage(ChatMessage message) {
        if (message == null) return;
        history().remove(storageScope, message.getId());
        messages.removeIf(row -> row.getId().equals(message.getId()));
    }

    private HistoryDatabase.Messages history() { return HistoryDatabase.get(appContext).messages(); }

    private boolean saveHistoryEnabled() {
        return preferences.getBoolean("ui_save_history", true);
    }

    public synchronized List<String> getVisibleList() {
        return new ArrayList<>(visibleList);
    }

    public synchronized List<String> getInvisibleList() {
        return new ArrayList<>(invisibleList);
    }

    public synchronized List<String> getIgnoreList() {
        return new ArrayList<>(ignoreList);
    }

    public synchronized void replacePrivacyLists(List<String> visible, List<String> invisible) {
        visibleList.clear();
        visibleList.addAll(visible);
        invisibleList.clear();
        invisibleList.addAll(invisible);
    }

    public synchronized void setPrivacyListMember(SsiPrivacy.Rule rule, String uin, boolean add) {
        List<String> list = rule == SsiPrivacy.Rule.VISIBLE ? visibleList : invisibleList;
        if (add) {
            addUnique(list, uin);
        } else {
            list.remove(uin);
        }
    }

    public synchronized boolean isIgnored(String uin) {
        return ignoreList.contains(uin);
    }

    public synchronized void setIgnored(String uin, boolean ignored) {
        if (ignored) {
            addUnique(ignoreList, uin);
        } else {
            ignoreList.remove(uin);
        }
        save(appContext);
    }

    private static void addUnique(List<String> list, String value) {
        if (value != null && !value.trim().isEmpty() && !list.contains(value.trim())) {
            list.add(value.trim());
        }
    }

    private static boolean same(String left, String right) {
        if (left == null) {
            return right == null;
        }
        return left.equals(right);
    }

    public synchronized void save(Context context) {
        SharedPreferences sp = statePreferences(context);
        SharedPreferences.Editor e = sp.edit();

        e.putBoolean("connected", connected);
        e.putString("server", server);
        e.putString("currentUin", currentUin);
        e.putString("status", status);
        e.putString("xStatus", xStatus);
        e.putString("ownXStatusText", ownXStatusText);
        e.putBoolean("birthdayBalloon", birthdayBalloon);
        e.putString("privateStatus", privateStatus);
        e.putLong("trafficSent", trafficSent);
        e.putLong("trafficReceived", trafficReceived);
        e.putString("contacts", encodeContacts(contacts));
        e.putString("rosterScope", rosterScope);
        List<String> encodedGroups = new ArrayList<>();
        for (ContactGroup group : groups) {
            encodedGroups.add(group.id() + ":" + group.name());
        }
        e.putString("contactGroups", encodeList(encodedGroups));
        e.putString("templates", encodeList(templates));
        e.putString("visibleList", encodeList(visibleList));
        e.putString("invisibleList", encodeList(invisibleList));
        e.putString("ignoreList", encodeList(ignoreList));

        e.apply();
    }

    private synchronized void load(Context context) {
        SharedPreferences sp = statePreferences(context);

        connected = sp.getBoolean("connected", false);
        server = sp.getString("server", "");
        currentUin = sp.getString("currentUin", "");
        status = sp.getString("status", "Online");
        automaticAway = false;
        xStatus = QipXStatus.fromName(sp.getString("xStatus", "None")).label();
        ownXStatusText = sp.getString("ownXStatusText", "");
        birthdayBalloon = sp.getBoolean("birthdayBalloon", false);
        try {
            privateStatus = SsiPrivacy.Mode.fromLabel(sp.getString("privateStatus", null)).label();
        } catch (IllegalArgumentException ex) {
            privateStatus = SsiPrivacy.Mode.DEFAULT.label();
        }
        trafficSent = sp.getLong("trafficSent", 0L);
        trafficReceived = sp.getLong("trafficReceived", 0L);

        contacts.clear();
        contacts.addAll(decodeContacts(sp.getString("contacts", "")));
        var groupChats = new org.jimm.android.net.GroupChats(appContext, storageScope);
        for (Contact contact : contacts) groupChats.restoreContactName(contact, null);
        rosterScope = sp.getString("rosterScope", "");
        groups.clear();
        for (String encoded : decodeList(sp.getString("contactGroups", ""))) {
            int separator = encoded.indexOf(':');
            if (separator > 0) {
                groups.add(new ContactGroup(Integer.parseInt(encoded.substring(0, separator)),
                        encoded.substring(separator + 1)));
            }
        }
        templates.clear();
        templates.addAll(decodeList(sp.getString("templates", "")));
        if (templates.isEmpty()) {
            Collections.addAll(templates, "Hello!", "How are you?", "I will reply later.");
        }
        messages.clear();
        HistoryDatabase.get(context).importOnce(storageScope, () -> {
            List<ChatMessage> fromFiles = HistoryStore.loadAll(context, storageScope);
            return fromFiles == null ? decodeMessages(sp.getString("messages", "")) : fromFiles;
        });
        HistoryStore.removeImportedFiles(context, storageScope);
        if (sp.contains("messages")) sp.edit().remove("messages").apply();
        history().recoverInterrupted(storageScope);
        nextHistoryPrune = 0;
        pruneHistory();
        visibleList.clear();
        visibleList.addAll(decodeList(sp.getString("visibleList", "")));
        invisibleList.clear();
        invisibleList.addAll(decodeList(sp.getString("invisibleList", "")));
        ignoreList.clear();
        ignoreList.addAll(decodeList(sp.getString("ignoreList", "")));
    }

    private static String encodeContacts(List<Contact> contacts) {
        StringBuilder b = new StringBuilder();
        for (Contact c : contacts) {
            if (b.length() > 0) {
                b.append("\n");
            }
            b.append(escape(c.getUin())).append("|")
                    .append(escape(c.getName())).append("|")
                    .append(escape(c.getStatus())).append("|")
                    .append(escape(c.getXStatus())).append("|")
                    .append(escape(c.getXStatusText())).append("|")
                    .append(c.isAuthorized() ? "1" : "0").append("|")
                    .append(c.getServerGroupId()).append("|")
                    .append(c.getServerItemId()).append("|")
                    .append(c.getDcPort()).append("|")
                    .append(c.getDcAuthCookie()).append("|")
                    .append(c.getDcProtocol()).append("|")
                    .append(c.getDcType()).append("|")
                    .append(escape(c.getDcInternalIp())).append("|")
                    .append(escape(c.getDcExternalIp())).append("|")
                    .append(c.getClient().name()).append("|")
                    .append(escape(c.getProfileBirthday())).append("|")
                    .append(c.getRegistrationMillis());
        }
        return b.toString();
    }

    private static List<Contact> decodeContacts(String raw) {
        List<Contact> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        String[] lines = raw.split("\\n");
        for (String l : lines) {
            String[] p = l.split("\\|", -1);
            if (p.length >= 3) {
                int shift = 0;
                String xStatus = "None";
                String xStatusText = "";
                if (p.length >= 5 && !"0".equals(p[3]) && !"1".equals(p[3])) {
                    xStatus = unescape(p[3]);
                    xStatusText = unescape(p[4]);
                    shift = 2;
                }
                boolean authorized = p.length < 4 + shift || "1".equals(p[3 + shift]);
                int groupId = parseIntSafe(p, 4 + shift, 1);
                int itemId = parseIntSafe(p, 5 + shift, 0);
                String uin = unescape(p[0]);
                Contact c = new Contact(uin, Contact.legacyDisplayName(uin, unescape(p[1])),
                        unescape(p[2]), authorized, groupId, itemId);
                c.setXStatus(xStatus);
                c.setXStatusText(xStatusText);
                c.setDcPort(parseIntSafe(p, 6 + shift, 0));
                c.setDcAuthCookie(parseIntSafe(p, 7 + shift, 0));
                c.setDcProtocol(parseIntSafe(p, 8 + shift, 0));
                c.setDcType(parseIntSafe(p, 9 + shift, 0));
                c.setDcInternalIp(unescape(parseStringSafe(p, 10 + shift)));
                c.setDcExternalIp(unescape(parseStringSafe(p, 11 + shift)));
                c.setClient(OscarClient.fromStoredValue(parseStringSafe(p, 12 + shift)));
                c.setProfileBirthday(unescape(parseStringSafe(p, 13 + shift)));
                c.setRegistrationMillis(parseLongSafe(p, 14 + shift));
                out.add(c);
            }
        }
        return out;
    }

    private static long parseLongSafe(String[] parts, int index) {
        try {
            return Long.parseLong(parseStringSafe(parts, index));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static String parseStringSafe(String[] parts, int index) {
        if (index >= parts.length) {
            return "";
        }
        return parts[index];
    }

    private static int parseIntSafe(String[] parts, int index, int fallback) {
        if (index >= parts.length) {
            return fallback;
        }
        try {
            return Integer.parseInt(parts[index]);
        } catch (NumberFormatException ex) {
            AppLogger.logWarn("STATE", "Invalid integer in persisted state at index " + index + ", using fallback=" + fallback, ex);
            return fallback;
        }
    }

    private static List<ChatMessage> decodeMessages(String raw) {
        List<ChatMessage> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        String[] lines = raw.split("\\n");
        for (String l : lines) {
            String[] p = l.split("\\|", -1);
            if (p.length >= 5) {
                long ts;
                try {
                    ts = Long.parseLong(p[2]);
                } catch (NumberFormatException ex) {
                    AppLogger.logWarn("STATE", "Invalid persisted message timestamp, using current time", ex);
                    ts = System.currentTimeMillis();
                }
                out.add(new ChatMessage(
                        HistoryStore.unescape(p[0]),
                        HistoryStore.unescape(p[1]),
                        ts,
                        "1".equals(p[3]),
                        "1".equals(p[4])
                ));
            }
        }
        return out;
    }

    private static String encodeList(List<String> values) {
        StringBuilder b = new StringBuilder();
        for (String v : values) {
            if (b.length() > 0) {
                b.append("\n");
            }
            b.append(escape(v));
        }
        return b.toString();
    }

    private static List<String> decodeList(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        String[] lines = raw.split("\\n");
        for (String l : lines) {
            out.add(unescape(l));
        }
        return out;
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("|", "\\p").replace("\n", "\\n");
    }

    private static String unescape(String s) {
        if (s == null) {
            return "";
        }
        String x = s.replace("\\n", "\n").replace("\\p", "|");
        return x.replace("\\\\", "\\");
    }
}
