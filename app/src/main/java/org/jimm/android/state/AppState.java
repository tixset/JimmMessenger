package org.jimm.android.state;

import android.content.Context;
import android.content.SharedPreferences;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.ChatMessage;
import org.jimm.android.model.Contact;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

public final class AppState {
    private static final String PREFS = "jimm_state";

    private static AppState instance;

    private boolean connected;
    private String server = "";
    private String currentUin = "";
    private String status = "Online";
    private String xStatus = "None";
    private String privateStatus = "Visible to all";
    private long trafficSent;
    private long trafficReceived;

    private final List<Contact> contacts = new ArrayList<>();
    private final List<String> templates = new ArrayList<>();
    private final List<ChatMessage> messages = new ArrayList<>();
    private final List<String> visibleList = new ArrayList<>();
    private final List<String> invisibleList = new ArrayList<>();
    private final List<String> ignoreList = new ArrayList<>();

    private AppState() {
    }

    public static synchronized AppState get(Context context) {
        if (instance == null) {
            instance = new AppState();
            instance.load(context.getApplicationContext());
        }
        return instance;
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
        return status;
    }

    public synchronized void setStatus(String status) {
        this.status = status;
    }

    public synchronized String getXStatus() {
        return xStatus;
    }

    public synchronized void setXStatus(String xStatus) {
        this.xStatus = xStatus;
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
            contacts.add(contact);
        }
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

    public synchronized List<ChatMessage> getMessagesFor(String uin) {
        List<ChatMessage> out = new ArrayList<>();
        for (ChatMessage m : messages) {
            if (m.getContactUin().equals(uin)) {
                out.add(m);
            }
        }
        return out;
    }

    public synchronized long getLastMessageTimestamp(String uin) {
        long lastTs = 0L;
        for (ChatMessage m : messages) {
            if (m.getContactUin().equals(uin) && m.getTimestamp() > lastTs) {
                lastTs = m.getTimestamp();
            }
        }
        return lastTs;
    }

    public synchronized void addMessage(ChatMessage message) {
        messages.add(message);
        if (!message.isIncoming()) {
            addTrafficSent(message.getText().length());
        } else {
            addTrafficReceived(message.getText().length());
        }
    }

    public synchronized List<ChatMessage> getUnreadMessages() {
        List<ChatMessage> out = new ArrayList<>();
        for (ChatMessage m : messages) {
            if (m.isIncoming() && !m.isRead()) {
                out.add(m);
            }
        }
        return out;
    }

    public synchronized void markContactMessagesRead(String uin) {
        for (ChatMessage m : messages) {
            if (m.getContactUin().equals(uin) && m.isIncoming()) {
                m.setRead(true);
            }
        }
    }

    public synchronized void clearMessagesFor(String uin) {
        messages.removeIf(m -> m.getContactUin().equals(uin));
    }

    public synchronized void removeMessage(ChatMessage target) {
        if (target == null) {
            return;
        }
        messages.removeIf(m -> m.getTimestamp() == target.getTimestamp()
                && m.isIncoming() == target.isIncoming()
                && same(m.getContactUin(), target.getContactUin())
                && same(m.getText(), target.getText()));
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

    public synchronized void addToVisible(String uin) {
        addUnique(visibleList, uin);
    }

    public synchronized void addToInvisible(String uin) {
        addUnique(invisibleList, uin);
    }

    public synchronized void addToIgnore(String uin) {
        addUnique(ignoreList, uin);
    }

    public synchronized void removeFromVisible(String uin) {
        visibleList.remove(uin);
    }

    public synchronized void removeFromInvisible(String uin) {
        invisibleList.remove(uin);
    }

    public synchronized void removeFromIgnore(String uin) {
        ignoreList.remove(uin);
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
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        SharedPreferences.Editor e = sp.edit();

        e.putBoolean("connected", connected);
        e.putString("server", server);
        e.putString("currentUin", currentUin);
        e.putString("status", status);
        e.putString("xStatus", xStatus);
        e.putString("privateStatus", privateStatus);
        e.putLong("trafficSent", trafficSent);
        e.putLong("trafficReceived", trafficReceived);
        e.putString("contacts", encodeContacts(contacts));
        e.putString("templates", encodeList(templates));
        e.putString("messages", "");
        e.putString("visibleList", encodeList(visibleList));
        e.putString("invisibleList", encodeList(invisibleList));
        e.putString("ignoreList", encodeList(ignoreList));

        e.apply();
        HistoryStore.saveAll(context.getApplicationContext(), messages);
    }

    private synchronized void load(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);

        connected = sp.getBoolean("connected", false);
        server = sp.getString("server", "");
        currentUin = sp.getString("currentUin", "");
        status = sp.getString("status", "Online");
        xStatus = sp.getString("xStatus", "None");
        privateStatus = sp.getString("privateStatus", "Visible to all");
        trafficSent = sp.getLong("trafficSent", 0L);
        trafficReceived = sp.getLong("trafficReceived", 0L);

        contacts.clear();
        contacts.addAll(decodeContacts(sp.getString("contacts", "")));
        templates.clear();
        templates.addAll(decodeList(sp.getString("templates", "")));
        if (templates.isEmpty()) {
            Collections.addAll(templates, "Hello!", "How are you?", "I will reply later.");
        }
        messages.clear();
        List<ChatMessage> fromFiles = HistoryStore.loadAll(context.getApplicationContext());
        if (!fromFiles.isEmpty()) {
            messages.addAll(fromFiles);
        } else {
            messages.addAll(decodeMessages(sp.getString("messages", "")));
            if (!messages.isEmpty()) {
                HistoryStore.saveAll(context.getApplicationContext(), messages);
            }
        }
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
                    .append(escape(c.getDcExternalIp()));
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
                Contact c = new Contact(unescape(p[0]), unescape(p[1]), unescape(p[2]), authorized, groupId, itemId);
                c.setXStatus(xStatus);
                c.setXStatusText(xStatusText);
                c.setDcPort(parseIntSafe(p, 6 + shift, 0));
                c.setDcAuthCookie(parseIntSafe(p, 7 + shift, 0));
                c.setDcProtocol(parseIntSafe(p, 8 + shift, 0));
                c.setDcType(parseIntSafe(p, 9 + shift, 0));
                c.setDcInternalIp(unescape(parseStringSafe(p, 10 + shift)));
                c.setDcExternalIp(unescape(parseStringSafe(p, 11 + shift)));
                out.add(c);
            }
        }
        return out;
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

    private static String encodeMessages(List<ChatMessage> messages) {
        StringBuilder b = new StringBuilder();
        for (ChatMessage m : messages) {
            if (b.length() > 0) {
                b.append("\n");
            }
            b.append(escape(m.getContactUin())).append("|")
                    .append(escape(m.getText())).append("|")
                    .append(m.getTimestamp()).append("|")
                    .append(m.isIncoming() ? "1" : "0").append("|")
                    .append(m.isRead() ? "1" : "0");
        }
        return b.toString();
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
                        unescape(p[0]),
                        unescape(p[1]),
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
