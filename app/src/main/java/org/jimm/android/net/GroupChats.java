package org.jimm.android.net;

import android.content.Context;
import android.content.SharedPreferences;

import org.jimm.android.JimmApp;
import org.jimm.android.R;
import org.jimm.android.model.ChatMessage;
import org.jimm.android.state.AppState;

import java.util.Map;
import java.util.TreeMap;

public final class GroupChats {
    public enum Role {
        OWNER, ADMIN, MODER, USER;
        public boolean managesMembers() { return this != USER; }
        public boolean managesSettings() { return this == OWNER || this == ADMIN; }
        public int label() {
            return switch (this) {
                case OWNER -> R.string.group_owner;
                case ADMIN -> R.string.group_admin;
                case MODER -> R.string.group_moderator;
                case USER -> R.string.group_member;
            };
        }
    }

    private final SharedPreferences store;

    public GroupChats(Context context, String scope) {
        store = context.getSharedPreferences("group_chats_" + scope, Context.MODE_PRIVATE);
    }

    public SharedPreferences preferences() { return store; }
    public static boolean validUin(String uin) { return uin != null && uin.matches("[1-9][0-9]{0,9}") && Long.parseLong(uin) <= 0xFFFFFFFFL; }
    public boolean contains(String uin) { return store.contains("group/" + uin); }
    public java.util.Set<String> groups() {
        var result = new java.util.TreeSet<String>();
        store.getAll().keySet().forEach(key -> {
            if (key.startsWith("group/")) result.add(key.substring("group/".length()));
        });
        return result;
    }

    public boolean closed(String uin) { return store.getBoolean("closed/" + uin, false); }
    public String name(String uin) {
        String saved = store.getString("group/" + uin, "");
        return usableName(uin, saved) ? saved : "";
    }

    public void register(String uin) {
        if (!contains(uin)) store.edit().putString("group/" + uin, "").apply();
    }

    void created(String group, String owner, String nickname, String server) {
        store.edit().putString("group/" + group, nickname)
                .putString("auto_authorize/" + group, server)
                .putString("pending_roster/" + group, server)
                .putBoolean("visible/" + group, false)
                .putString(memberKey(group, owner), Role.OWNER.name()).apply();
    }

    public boolean visibleInSearch(String group) {
        return store.getBoolean("visible/" + group, false);
    }

    void discovered(String group, Map<String, Role> members, boolean moreMembers, long received) {
        var edit = store.edit().putString("group/" + group, name(group));
        members.forEach((uin, role) -> edit.putString(memberKey(group, uin), role.name()));
        if (moreMembers) edit.putLong("members_until/" + group, received + 15_000);
        edit.apply();
    }

    String profileNickname(String uin) { return store.getString("nickname/" + uin, ""); }

    void rememberBirthday(String uin, String birthday) {
        if (!birthday.isEmpty()) store.edit().putString("birthday/" + uin, birthday).apply();
    }

    public boolean memberBirthdayToday(String uin) {
        String birthday = store.getString("birthday/" + uin, "");
        return !birthday.isEmpty() && org.jimm.legacy.protocol.IcqPresence.isBirthdayToday(
                birthday, java.util.Calendar.getInstance());
    }

    public boolean canPin(String group, String account) {
        return canManageSettings(group, account);
    }

    boolean canManageSettings(String group, String account) {
        Role role = members(group).get(account);
        return contains(group) && !closed(group) && role != null && role.managesSettings();
    }

    void rememberGroupName(String uin, String nickname) {
        if (contains(uin) && name(uin).isEmpty() && usableName(uin, nickname)) {
            store.edit().putString("group/" + uin, nickname).apply();
        }
    }

    public void restoreContactName(org.jimm.android.model.Contact contact,
                                   org.jimm.android.model.Contact cached) {
        String uin = contact.getUin();
        if (!contains(uin)) return;
        String groupName = name(uin);
        if (!usableName(uin, groupName)) {
            groupName = profileNickname(uin);
            if (!usableName(uin, groupName) && cached != null) groupName = cached.getName();
            if (!usableName(uin, groupName)) groupName = contact.getName();
            rememberGroupName(uin, groupName);
        }
        if (usableName(uin, groupName)) contact.setName(groupName);
    }

    private static boolean usableName(String uin, String value) {
        return value != null && !value.chars().allMatch(Character::isWhitespace) && !uin.equals(value);
    }

    void rememberNickname(String uin, String nickname) {
        if (!nickname.isEmpty() && !nickname.equals(uin)) store.edit().putString("nickname/" + uin, nickname).apply();
    }

    public String label(Context context, String uin) {
        var contact = AppState.get(context).findContact(uin);
        String nickname = contains(uin) ? name(uin) : "";
        if (!usableName(uin, nickname) && contact != null) nickname = contact.getName();
        if (!usableName(uin, nickname)) nickname = profileNickname(uin);
        if (nickname.isEmpty() && uin.equals(AppState.get(context).getCurrentUin())) {
            nickname = IcqGateway.cachedOwnNickname(context, uin);
        }
        return org.jimm.android.model.Contact.labelWithUin(uin, nickname);
    }

    boolean shouldAcceptCreationRequest(String group, String server) {
        return !closed(group) && server.equals(store.getString("auto_authorize/" + group, null));
    }

    boolean needsRosterEntry(String group, String server) {
        return !closed(group) && server.equals(store.getString("pending_roster/" + group, null));
    }

    void rosterEntryAdded(String group) {
        store.edit().remove("pending_roster/" + group).apply();
    }

    void creationRequestAccepted(String group) {
        store.edit().remove("auto_authorize/" + group).apply();
    }

    private static String memberKey(String group, String uin) { return "member/" + group + "/" + uin; }

    public Map<String, Role> members(String group) {
        var result = new TreeMap<String, Role>();
        String prefix = memberKey(group, "");
        store.getAll().forEach((key, value) -> {
            if (key.startsWith(prefix) && value instanceof String role) {
                result.put(key.substring(prefix.length()), Role.valueOf(role));
            }
        });
        return result;
    }

    public Map<String, String> requests(String group) {
        var result = new TreeMap<String, String>();
        String prefix = "request/" + group + "/";
        store.getAll().forEach((key, value) -> {
            if (key.startsWith(prefix) && value instanceof String reason) result.put(key.substring(prefix.length()), reason);
        });
        return result;
    }

    synchronized void refreshMembers(String group) {
        // Keep the last snapshot visible until the first reply. Replies can arrive in batches of 100.
        store.edit().putBoolean("replace/" + group, true)
                .putLong("members_until/" + group, System.currentTimeMillis() + 15_000).apply();
    }

    synchronized ChatMessage receive(Context context, String group, String self, String text, long timestamp) {
        if (text.startsWith("%HELP:")) return null;
        var roster = GroupProtocol.readMembers(text);
        if (!roster.isEmpty() && store.getLong("members_until/" + group, 0) >= timestamp) {
            var edit = store.edit();
            if (store.getBoolean("replace/" + group, false)) {
                members(group).keySet().forEach(uin -> edit.remove(memberKey(group, uin)));
                edit.remove("replace/" + group);
            }
            if (roster.size() < 100) edit.remove("members_until/" + group);
            roster.forEach((uin, role) -> edit.putString(memberKey(group, uin), role.name()));
            edit.apply();
            return null;
        }
        String[] fields = text.split(":", 3);
        if (fields.length == 3 && fields[0].equals("SYS")) {
            applyEvent(group, self, fields[1], fields[2]);
            return ChatMessage.groupNotice(group, formatEvent(context, fields[1], fields[2]), timestamp, text);
        }
        int separator = text.indexOf(':');
        if (separator > 0) {
            String author = text.substring(0, separator);
            if (validUin(author)) return ChatMessage.groupText(group, author, text.substring(separator + 1), timestamp,
                    !self.equals(author));
        }
        return ChatMessage.systemNotice(group, text, timestamp, true, false);
    }

    public String displayText(Context context, ChatMessage message) {
        String[] parts = message.getGroupEvent().split(":", 3);
        return parts.length == 3 ? formatEvent(context, parts[1], parts[2]) : message.preview(context);
    }

    public record StatusChange(boolean extended, String status) {}

    public static StatusChange statusChange(ChatMessage message) {
        String[] parts = message.getGroupEvent().split(":", 4);
        if (parts.length != 4) return null;
        return switch (parts[1]) {
            case "CHANGE_STATUS" -> new StatusChange(false, parts[3]);
            case "CHANGE_XSTATUS" -> new StatusChange(true, parts[3]);
            default -> null;
        };
    }

    public static java.util.List<String> eventMembers(ChatMessage message) {
        String[] parts = message.getGroupEvent().split(":", 3);
        if (parts.length != 3) return java.util.Collections.emptyList();
        String[] details = parts[2].split(":", 3);
        if (!validUin(details[0])) return java.util.Collections.emptyList();
        if (details.length > 1 && hasTargetMember(parts[1]) && validUin(details[1])) {
            return java.util.Arrays.asList(details[0], details[1]);
        }
        return java.util.Arrays.asList(details[0]);
    }

    private static boolean hasTargetMember(String event) {
        return switch (event) {
            case "CHANGE_OWNER", "ADD_USER", "DEL_USER", "CHANGE_ROLE", "ACCEPT_AUTH", "REJECT_AUTH" -> true;
            default -> false;
        };
    }

    private String formatEvent(Context context, String event, String details) {
        Context localized = JimmApp.localizedContext(context);
        int label = switch (event) {
            case "GROUP_CREATED" -> R.string.group_event_created;
            case "CHANGE_OWNER" -> R.string.group_event_owner;
            case "CHANGE_VISIBILITY" -> R.string.group_event_visibility;
            case "CHANGE_NAME" -> R.string.group_event_name;
            case "CHANGE_STATUS", "CHANGE_XSTATUS", "CHANGE_BDAY" -> R.string.group_event_status;
            case "ADD_USER" -> R.string.group_event_add;
            case "DEL_USER" -> R.string.group_event_remove;
            case "CHANGE_ROLE" -> R.string.group_event_role;
            case "AUTH_REQUEST" -> R.string.group_event_request;
            case "ACCEPT_AUTH" -> R.string.group_event_accept;
            case "REJECT_AUTH" -> R.string.group_event_reject;
            case "DELETE_GROUP" -> R.string.group_event_deleted;
            default -> R.string.group_event_other;
        };
        return localized.getString(label, eventLabels(context, event, details));
    }

    private String eventLabels(Context context, String event, String details) {
        String[] parts = details.split(":", 2);
        if (!validUin(parts[0])) return details;
        String actor = label(context, parts[0]);
        if (parts.length == 1) return actor;
        String rest = parts[1];
        if (event.equals("CHANGE_STATUS")) {
            rest = org.jimm.android.ui.UiStatusLabels.presence(context, rest);
        } else if (event.equals("CHANGE_XSTATUS")) {
            rest = org.jimm.android.ui.UiStatusLabels.extended(context, rest);
        } else if (hasTargetMember(event)) {
            String[] target = rest.split(":", 2);
            if (validUin(target[0])) rest = label(context, target[0])
                    + (target.length == 2 ? " · " + target[1] : "");
        }
        return actor + " · " + rest;
    }

    private void applyEvent(String group, String self, String event, String details) {
        String[] args = details.split(":", 3);
        String actor = args[0];
        if (!validUin(actor)) return;
        String rest = details.substring(actor.length() + (args.length > 1 ? 1 : 0));
        String target = args.length > 1 && validUin(args[1]) ? args[1] : "";
        String request = "request/" + group + "/";
        var edit = store.edit();
        switch (event) {
            case "GROUP_CREATED" -> edit.putString(memberKey(group, actor), Role.OWNER.name());
            case "AUTH_REQUEST" -> edit.putString(request + actor, rest);
            case "DELETE_GROUP" -> edit.putBoolean("closed/" + group, true);
            case "CHANGE_VISIBILITY" -> {
                if (rest.equals("TRUE") || rest.equals("FALSE")) edit.putBoolean("visible/" + group, rest.equals("TRUE"));
            }
            case "CHANGE_NAME" -> {
                if (!rest.chars().allMatch(Character::isWhitespace)) edit.putString("group/" + group, rest.trim());
            }
            case "CHANGE_OWNER" -> {
                if (!target.isEmpty()) {
                    // The next member refresh resolves the former owner's server-assigned role.
                    edit.remove(memberKey(group, actor));
                    edit.putString(memberKey(group, target), Role.OWNER.name());
                }
            }
            case "ADD_USER", "ACCEPT_AUTH" -> {
                if (!target.isEmpty()) {
                    if (!store.contains(memberKey(group, target))) edit.putString(memberKey(group, target), Role.USER.name());
                    if (target.equals(self)) edit.remove("closed/" + group);
                    edit.remove(request + target);
                }
            }
            case "REJECT_AUTH" -> { if (!target.isEmpty()) edit.remove(request + target); }
            case "DEL_USER" -> {
                if (!target.isEmpty()) edit.remove(memberKey(group, target));
            }
            case "CHANGE_ROLE" -> {
                if (!target.isEmpty() && args.length == 3) {
                    try {
                        edit.putString(memberKey(group, target), Role.valueOf(args[2]).name());
                    } catch (IllegalArgumentException ignored) { }
                }
            }
            default -> { }
        }
        edit.apply();
    }

    public static GroupChats active(Context context) {
        return new GroupChats(context, AppState.get(context).historyScope());
    }
}
