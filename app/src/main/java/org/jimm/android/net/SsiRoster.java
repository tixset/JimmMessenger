package org.jimm.android.net;

import android.content.Context;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.Contact;
import org.jimm.android.state.AppState;
import org.jimm.android.state.AppState.ContactGroup;
import org.jimm.legacy.protocol.SnacPacket;
import org.jimm.legacy.protocol.SsiPrivacy;
import org.jimm.legacy.protocol.SsiPrivacy.RosterEntry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class SsiRoster {
    interface Transport {
        void ensureConnected() throws IOException;
        void send(int family, int command, long reference, byte[] payload) throws IOException;
        SessionReplies replies();
        boolean presenceRegistered();
        void requestAuthorization(String uin, String reason) throws IOException;
    }

    private static final long ROSTER_ACK_TIMEOUT_MS = 10_000;
    private final Context appContext;
    private final Object startupLock;
    private final Transport transport;

    private long nextRosterReference = 0x10000;
    private boolean rosterReceived;
    private boolean privacyRosterValid;
    private boolean privacyRosterComplete;
    private final List<RosterEntry> rosterFragments = new ArrayList<>();
    private final Map<Integer, RosterEntry> rosterGroups = new HashMap<>();
    private final Map<String, RosterEntry> rosterBuddies = new HashMap<>();
    private final Map<SsiPrivacy.Rule, Map<String, RosterEntry>> rosterPrivacyLists =
            new EnumMap<>(SsiPrivacy.Rule.class);
    private SsiPrivacy.Item privacyItem;
    private final BitSet groupZeroItemIds = new BitSet();
    private boolean rosterActivated;

    SsiRoster(Context context, Object startupLock, Transport transport) {
        appContext = context;
        this.startupLock = startupLock;
        this.transport = transport;
    }

    synchronized long nextReference() { return nextRosterReference++ & 0xFFFFFFFFL; }

    void reset() {
        synchronized (startupLock) {
            rosterReceived = false;
            privacyRosterValid = true;
            privacyRosterComplete = false;
            privacyItem = null;
            groupZeroItemIds.clear();
            rosterFragments.clear();
            rosterGroups.clear();
            rosterBuddies.clear();
            rosterActivated = false;
            rosterPrivacyLists.clear();
        }
    }

    boolean claimActivation() {
        synchronized (startupLock) {
            if (!rosterReceived || rosterActivated) return false;
            rosterActivated = true;
            return true;
        }
    }

    boolean isComplete() {
        synchronized (startupLock) { return privacyRosterComplete; }
    }

    boolean needsDefaultPrivacy() {
        synchronized (startupLock) {
            return privacyRosterComplete && (privacyItem == null || privacyItem.mode() == null);
        }
    }

    void authorizationGranted(String uin) {
        synchronized (startupLock) {
            RosterEntry entry = rosterBuddies.get(uin);
            if (entry != null && entry.attribute(0x0066) != null) {
                rosterBuddies.put(uin, entry.withAttribute(0x0066, null));
            }
        }
    }

    void subscribeContact(String uin) {
        if (!transport.presenceRegistered()) return;
        byte[] raw = uin.getBytes(StandardCharsets.US_ASCII);
        byte[] payload = new byte[raw.length + 1];
        payload[0] = (byte) raw.length;
        System.arraycopy(raw, 0, payload, 1, raw.length);
        try {
            sendSnac(0x0003, 0x0004, payload);
        } catch (IOException ex) {
            AppLogger.logWarn("STATUS", "Could not subscribe to contact presence", ex);
        }
    }

    private void sendSnac(int family, int command, byte[] payload) throws IOException {
        sendSnac(family, command, command, payload);
    }

    private void sendSnac(int family, int command, long reference, byte[] payload) throws IOException {
        transport.send(family, command, reference, payload);
    }

    private static int getWord(byte[] data, int offset) {
        return (data[offset] & 255) << 8 | (data[offset + 1] & 255);
    }

    private static String hexWord(int code) { return String.format(java.util.Locale.ROOT, "0x%04X", code); }

    void addContactToServer(Contact contact, boolean requestAuth) throws IOException {
        transport.ensureConnected();
        if (contact == null || contact.getUin() == null || !contact.getUin().matches("\\d+")) {
            throw new IOException("Invalid contact UIN");
        }

        AppState state = AppState.get(appContext);
        Contact existing = state.findContact(contact.getUin());
        if (existing != null && existing.getServerItemId() > 0) {
            throw new IOException("Contact is already in the roster");
        }

        ensureRosterLoaded();
        List<ContactGroup> groups = state.getContactGroups();
        if (groups.isEmpty()) {
            createContactGroup("General");
            groups = state.getContactGroups();
        }
        if (groups.stream().noneMatch(group -> group.id() == contact.getServerGroupId())) {
            contact.setServerGroupId(groups.get(0).id());
        }
        List<Integer> itemIds = buildGroupItemIds(contact.getServerGroupId(), null);
        int firstItemId = Math.floorMod(contact.getUin().hashCode(), 0x7FFF) + 1;
        int itemId = firstItemId;
        while (itemIds.contains(itemId)) {
            itemId = itemId % 0x7FFF + 1;
            if (itemId == firstItemId) {
                throw new IOException("No free roster item ID");
            }
        }
        itemIds.add(itemId);
        Collections.sort(itemIds);
        RosterEntry buddy = new RosterEntry(contact.getUin(), contact.getServerGroupId(), itemId, 0, new byte[0]);
        if (!contact.getUin().equals(contact.getName())) {
            buddy = buddy.withAttribute(0x0131, encodeAlias(contact.getUin(), contact.getName()));
        }
        if (requestAuth) {
            buddy = buddy.withAttribute(0x0066, new byte[0]);
        }
        RosterEntry candidate = buddy;
        RosterEntry[] confirmed = { candidate };
        editContactGroups(() -> {
            confirmed[0] = insertRosterBuddy("add contact " + candidate.name(), candidate);
            syncGroupMembers(candidate.group(), itemIds);
        });
        RosterEntry added = confirmed[0];
        synchronized (startupLock) {
            rosterBuddies.put(added.name(), added);
        }
        if (added.attribute(0x0066) != null) contact.setAuthorized(false);
        contact.setServerItemId(itemId);
        state.confirmRosterContact(contact);
        state.save(appContext);
        subscribeContact(contact.getUin());
        if ((requestAuth || added.attribute(0x0066) != null)
                && androidx.preference.PreferenceManager.getDefaultSharedPreferences(appContext)
                .getBoolean(IcqGateway.REQUEST_AUTH_ON_ADD, true)) {
            try {
                transport.requestAuthorization(contact.getUin(), "");
            } catch (IOException ex) {
                AppLogger.logError("AUTH", "Contact added, but authorization request failed: " + contact.getUin(), ex);
            }
        }
        AppLogger.log("ROSTER", "Contact add acked: uin=" + added.name() + ", group=" + added.group() + ", id=" + added.id());
    }

    void createContactGroup(String name) throws IOException {
        ensureRosterLoaded();
        name = validateGroupName(name, 0);
        AppState state = AppState.get(appContext);
        List<Integer> groupIds = buildGroupItemIds(0, null);
        int groupId = 1;
        while (groupIds.contains(groupId)) {
            groupId++;
        }
        if (groupId > 0xFFFF) {
            throw new IOException("No free group ID");
        }

        RosterEntry master;
        synchronized (startupLock) {
            master = rosterGroups.get(0);
        }
        boolean hasMaster = master != null;
        RosterEntry group = new RosterEntry(name, groupId, 0, 1, new byte[0]);
        groupIds.add(groupId);
        if (master == null) {
            master = new RosterEntry("", 0, 0, 1, new byte[0]);
        }
        final RosterEntry updatedMaster = withGroupMembers(master, groupIds);
        editContactGroups(() -> {
            updateRosterItem("create group " + group.name(), 0x0008, group.wire());
            updateRosterItem("sync master group", hasMaster ? 0x0009 : 0x0008, updatedMaster.wire());
        });
        synchronized (startupLock) {
            rosterGroups.put(0, updatedMaster);
            rosterGroups.put(groupId, group);
        }
        state.addContactGroup(new ContactGroup(groupId, name));
        state.save(appContext);
    }

    void renameContactGroup(int groupId, String name) throws IOException {
        ensureRosterLoaded();
        RosterEntry group = findRosterGroup(groupId);
        String validated = validateGroupName(name, groupId);
        if (group.name().equals(validated)) return;

        RosterEntry renamed = new RosterEntry(validated, groupId, group.id(), group.type(), group.attributes());
        editContactGroups(() -> updateRosterItem("rename group " + groupId, 0x0009, renamed.wire()));
        synchronized (startupLock) {
            rosterGroups.put(groupId, renamed);
        }
        AppState state = AppState.get(appContext);
        state.renameContactGroup(groupId, validated);
        state.save(appContext);
    }

    void deleteContactGroup(int groupId, int destinationId) throws IOException {
        ensureRosterLoaded();
        findRosterGroup(groupId);
        if (destinationId != 0 && destinationId == groupId) {
            throw new IOException("Choose a different destination group");
        }
        if (destinationId != 0) {
            findRosterGroup(destinationId);
            List<String> members = new ArrayList<>();
            synchronized (startupLock) {
                for (RosterEntry buddy : rosterBuddies.values()) {
                    if (buddy.group() == groupId) members.add(buddy.name());
                }
            }
            for (String uin : members) {
                moveContactToGroup(uin, destinationId);
            }
        }
        if (!buildGroupItemIds(groupId, null).isEmpty()) {
            throw new IOException("Move all members to another group before deleting this group");
        }

        RosterEntry group = findRosterGroup(groupId);
        List<Integer> remainingGroups = buildGroupItemIds(0, groupId);
        RosterEntry master;
        synchronized (startupLock) {
            master = rosterGroups.get(0);
        }
        editContactGroups(() -> {
            updateRosterItem("delete group " + groupId, 0x000A, group.wire());
            if (master != null) {
                syncGroupMembers(0, remainingGroups);
            }
        });
        synchronized (startupLock) {
            rosterGroups.remove(groupId);
        }
        AppState state = AppState.get(appContext);
        state.removeContactGroup(groupId);
        state.save(appContext);
    }

    private String validateGroupName(String name, int currentId) throws IOException {
        String trimmed = name.trim();
        if (trimmed.isEmpty() || trimmed.getBytes(StandardCharsets.UTF_8).length > 255) {
            throw new IOException("Enter a group name of up to 255 UTF-8 bytes");
        }
        for (ContactGroup group : AppState.get(appContext).getContactGroups()) {
            if (group.id() != currentId && group.name().equalsIgnoreCase(trimmed)) {
                throw new IOException("A group with this name already exists");
            }
        }
        return trimmed;
    }

    private RosterEntry findRosterGroup(int groupId) throws IOException {
        synchronized (startupLock) {
            RosterEntry group = rosterGroups.get(groupId);
            if (groupId == 0 || group == null) {
                throw new IOException("Server group is missing");
            }
            return group;
        }
    }

    void moveContactToGroup(String uin, int destination) throws IOException {
        ensureRosterLoaded();
        AppState state = AppState.get(appContext);
        Contact contact = state.findContact(uin);
        RosterEntry previous;
        synchronized (startupLock) {
            previous = rosterBuddies.get(uin);
            if (!rosterGroups.containsKey(destination) || destination == 0) {
                throw new IOException("Destination group is no longer available");
            }
        }
        if (contact == null) {
            throw new IOException("Contact is missing from the contact list");
        }
        if (previous == null) {
            Contact added = new Contact(uin, contact.getName(), contact.getStatus(),
                    contact.isAuthorized(), destination, 0);
            addContactToServer(added, !contact.isAuthorized());
            return;
        }
        if (destination == previous.group()) {
            return;
        }

        List<Integer> sourceIds = buildGroupItemIds(previous.group(), previous.id());
        List<Integer> destinationIds = buildGroupItemIds(destination, null);
        int itemId = previous.id();
        while (destinationIds.contains(itemId)) {
            itemId = itemId % 0xFFFF + 1;
            if (itemId == previous.id()) {
                throw new IOException("No free roster item ID");
            }
        }
        destinationIds.add(itemId);
        // The cached SSI entry may predate an authorization grant.
        boolean authorized = contact.isAuthorized() || previous.attribute(0x0066) == null;
        RosterEntry source = authorized ? previous.withAttribute(0x0066, null) : previous;
        RosterEntry moved = new RosterEntry(uin, destination, itemId, 0, source.attributes());
        if (uin.equals(contact.getName())) {
            moved = moved.withAttribute(0x0131, null);
        }
        RosterEntry candidate = moved;
        RosterEntry[] confirmed = { candidate };
        editContactGroups(() -> {
            boolean removedSource = false;
            try {
                confirmed[0] = insertMovedBuddy(candidate, authorized);
            } catch (RosterRejectedException ex) {
                if (ex.code != 0x0002 || authorized) throw ex;
                // A contact already awaiting authorization can be restored with its pending flag.
                updateRosterItem("remove contact from old group", 0x000A, previous.wire());
                removedSource = true;
                try {
                    confirmed[0] = insertMovedBuddy(candidate, authorized);
                } catch (RosterRejectedException rejected) {
                    try {
                        insertRosterBuddy("restore contact in old group", previous);
                    } catch (IOException restoreError) {
                        rejected.addSuppressed(restoreError);
                    }
                    throw rejected;
                }
            }
            if (!removedSource) {
                try {
                    updateRosterItem("remove contact from old group", 0x000A, previous.wire());
                } catch (RosterRejectedException rejected) {
                    try {
                        updateRosterItem("remove incomplete move from new group", 0x000A, confirmed[0].wire());
                    } catch (IOException cleanupError) {
                        rejected.addSuppressed(cleanupError);
                    }
                    throw rejected;
                }
            }
            if (previous.group() != 0) {
                syncGroupMembers(previous.group(), sourceIds);
            }
            syncGroupMembers(destination, destinationIds);
        });
        synchronized (startupLock) {
            rosterBuddies.put(uin, confirmed[0]);
        }
        contact.setServerGroupId(destination);
        contact.setServerItemId(itemId);
        if (authorized) {
            contact.setAuthorized(true);
        }
        state.save(appContext);
    }

    private RosterEntry insertMovedBuddy(RosterEntry buddy, boolean authorized) throws IOException {
        if (!authorized) {
            return insertRosterBuddy("add contact to new group", buddy);
        }
        try {
            updateRosterItem("add authorized contact to new group", 0x0008, buddy.wire());
            return buddy;
        } catch (RosterRejectedException ex) {
            if (ex.code == 0x000E || ex.code == 0x0002) {
                throw new IOException("Server refused to move the contact with its current authorization. "
                        + "The original contact was kept.", ex);
            }
            throw ex;
        }
    }

    private RosterEntry insertRosterBuddy(String action, RosterEntry buddy) throws IOException {
        try {
            updateRosterItem(action, 0x0008, buddy.wire());
            return buddy;
        } catch (RosterRejectedException ex) {
            if (ex.code != 0x000E || buddy.attribute(0x0066) != null) throw ex;
            RosterEntry pending = buddy.withAttribute(0x0066, new byte[0]);
            updateRosterItem(action + " with pending authorization", 0x0008, pending.wire());
            return pending;
        }
    }

    private void ensureRosterLoaded() throws IOException {
        transport.ensureConnected();
        synchronized (startupLock) {
            if (!privacyRosterComplete) {
                throw new IOException("Server contact list has not loaded");
            }
        }
    }

    private interface RosterEdit {
        void run() throws IOException;
    }

    private static final class RosterRejectedException extends IOException {
        final int code;

        RosterRejectedException(int code) {
            super("Roster update rejected: " + describeRosterAckError(code) + " (code=" + hexWord(code) + ")");
            this.code = code;
        }
    }

    private void editContactGroups(RosterEdit edit) throws IOException {
        sendSnac(0x0013, 0x0011, new byte[0]);
        IOException failure = null;
        try {
            edit.run();
        } catch (IOException ex) {
            failure = ex;
        } finally {
            try {
                sendSnac(0x0013, 0x0012, new byte[0]);
            } catch (IOException ex) {
                if (failure == null) failure = ex;
                else failure.addSuppressed(ex);
            }
            if (failure != null) reloadServerRoster();
        }
        if (failure != null) throw failure;
    }

    private void updateRosterItem(String action, int command, byte[] payload) throws IOException {
        long reference = nextReference();
        var request = transport.replies().rosterWrites.open(reference, action,
                ROSTER_ACK_TIMEOUT_MS, "Roster update ACK timeout for " + action);
        try {
            sendSnac(0x0013, command, reference, payload);
            int result = request.await();
            if (result != 0) throw new RosterRejectedException(result);
        } finally {
            request.cancel();
        }
    }

    private void reloadServerRoster() {
        synchronized (startupLock) {
            rosterReceived = false;
            privacyRosterValid = true;
            privacyRosterComplete = false;
            rosterFragments.clear();
            groupZeroItemIds.clear();
            privacyItem = null;
        }
        try {
            sendSnac(0x0013, 0x0004, new byte[0]);
        } catch (IOException ex) {
            AppLogger.logError("ROSTER", "Could not reload server contact list", ex);
        }
    }

    void deleteContactFromServer(Contact contact) throws IOException {
        transport.ensureConnected();
        if (contact == null || contact.getUin() == null || !contact.getUin().matches("\\d+")) {
            throw new IOException("Invalid contact UIN");
        }

        if (contact.getServerItemId() == 0) {
            return;
        }
        ensureRosterLoaded();
        RosterEntry buddy = findRosterBuddy(contact.getUin());
        editContactGroups(() -> {
            updateRosterItem("delete contact " + buddy.name(), 0x000A, buddy.wire());
            if (buddy.group() != 0) {
                syncGroupMembers(buddy.group(), buildGroupItemIds(buddy.group(), buddy.id()));
            }
        });
        synchronized (startupLock) {
            rosterBuddies.remove(buddy.name());
        }

        if (transport.presenceRegistered()) {
            try {
                byte[] uin = buddy.name().getBytes(StandardCharsets.US_ASCII);
                byte[] payload = new byte[uin.length + 1];
                payload[0] = (byte) uin.length;
                System.arraycopy(uin, 0, payload, 1, uin.length);
                sendSnac(0x0003, 0x0005, payload);
            } catch (IOException ex) {
                AppLogger.logWarn("STATUS", "Could not remove presence subscription for " + buddy.name(), ex);
            }
        }
        AppLogger.log("ROSTER", "Contact delete acked: uin=" + buddy.name() + ", group=" + buddy.group() + ", id=" + buddy.id());
    }

    void renameContactOnServer(Contact contact, String newName) throws IOException {
        ensureRosterLoaded();
        RosterEntry buddy = findRosterBuddy(contact.getUin());
        RosterEntry renamed = buddy.withAttribute(0x0131, encodeAlias(contact.getUin(), newName));
        boolean previouslyGranted = SsiAuthorizationManager.hasReceivedGrant(appContext, buddy.name());
        try {
            updateRosterItem("rename contact " + buddy.name(), 0x0009, renamed.wire());
        } catch (RosterRejectedException ex) {
            if (ex.code != 0x000E || renamed.attribute(0x0066) != null || previouslyGranted
                    || SsiAuthorizationManager.hasReceivedGrant(appContext, buddy.name())) {
                throw ex;
            }
            renamed = renamed.withAttribute(0x0066, new byte[0]);
            updateRosterItem("rename contact " + buddy.name() + " with pending authorization",
                    0x0009, renamed.wire());
        }
        synchronized (startupLock) {
            boolean granted = SsiAuthorizationManager.hasReceivedGrant(appContext, buddy.name());
            if (!previouslyGranted && granted) {
                // A grant can arrive while we wait for the SSI update acknowledgement.
                renamed = renamed.withAttribute(0x0066, null);
            } else if (!granted && renamed.attribute(0x0066) != null) {
                contact.setAuthorized(false);
            }
            rosterBuddies.put(buddy.name(), renamed);
        }
        contact.setName(newName);
    }

    void syncGroupAlias(Contact contact, String name) throws IOException {
        if (contact.getServerItemId() == 0 || name.isEmpty()) return;
        RosterEntry entry = findRosterBuddy(contact.getUin());
        byte[] alias = encodeAlias(contact.getUin(), name);
        if (java.util.Arrays.equals(entry.attribute(0x0131), alias)) return;
        try {
            updateRosterItem("synchronize group alias " + entry.name(), 0x0009,
                    entry.withAttribute(0x0131, alias).wire());
        } catch (RosterRejectedException ex) {
            if (ex.code != 0x000E) throw ex;
            // Group membership and SSI authorization are separate. Keep the name supplied by the group.
            AppLogger.log("GROUP", "Server requires SSI authorization to store alias for " + entry.name()
                    + "; using the group name locally");
            return;
        }
        synchronized (startupLock) {
            RosterEntry current = rosterBuddies.get(entry.name());
            if (current != null && current.id() == entry.id() && current.group() == entry.group()) {
                rosterBuddies.put(entry.name(), current.withAttribute(0x0131, alias));
            }
        }
        contact.setName(name);
    }

    private RosterEntry findRosterBuddy(String uin) throws IOException {
        synchronized (startupLock) {
            RosterEntry buddy = rosterBuddies.get(uin);
            if (buddy == null) {
                throw new IOException("Contact is missing from the server roster");
            }
            return buddy;
        }
    }

    void changePrivateStatus(String label) throws IOException {
        transport.ensureConnected();
        SsiPrivacy.Mode mode = SsiPrivacy.Mode.fromLabel(label);
        SsiPrivacy.Item current;
        synchronized (startupLock) {
            if (!privacyRosterComplete) {
                throw new IOException("Server privacy settings are unavailable. Try again after the contact list loads.");
            }
            current = privacyItem;
        }

        if (current == null || current.mode() != mode) {
            SsiPrivacy.Item entry = current;
            if (entry == null) {
                int id;
                synchronized (startupLock) {
                    id = groupZeroItemIds.previousClearBit(0x7FFF);
                }
                if (id <= 0) {
                    throw new IOException("No free server privacy record ID");
                }
                entry = SsiPrivacy.newItem(id);
            }
            SsiPrivacy.Item updated = SsiPrivacy.updated(entry, mode);
            try {
                // QIP updates the privacy record directly, outside SSI contact-edit clusters.
                updateRosterItem("private status", current == null ? 0x0008 : 0x0009, updated.wire());
                synchronized (startupLock) {
                    privacyItem = updated;
                    if (updated.group() == 0) {
                        groupZeroItemIds.set(updated.id());
                    }
                }
            } catch (IOException ex) {
                reloadServerRoster();
                throw ex;
            }
        }

        AppState state = AppState.get(appContext);
        state.setPrivateStatus(label);
        state.save(appContext);
        AppLogger.log("PRIV", "Server privacy mode: " + label);
    }

    void setPrivacyRule(String uin, SsiPrivacy.Rule rule, boolean add) throws IOException {
        ensureRosterLoaded();
        if (uin == null || !uin.matches("[0-9]{1,10}")) {
            throw new IOException("Invalid UIN");
        }

        RosterEntry entry;
        synchronized (startupLock) {
            Map<String, RosterEntry> entries = rosterPrivacyLists.get(rule);
            entry = entries.get(uin);
            if ((entry != null) == add) return;
            if (add) {
                int id = groupZeroItemIds.nextClearBit(1);
                if (id > 0x7FFF) throw new IOException("No free server privacy record ID");
                entry = new RosterEntry(uin, 0, id, rule.type(), new byte[0]);
            }
        }
        RosterEntry edited = entry;
        editContactGroups(() -> updateRosterItem((add ? "add" : "delete") + " privacy rule",
                add ? 0x0008 : 0x000A, edited.wire()));
        synchronized (startupLock) {
            Map<String, RosterEntry> entries = rosterPrivacyLists.get(rule);
            if (add) {
                entries.put(uin, edited);
                groupZeroItemIds.set(edited.id());
            } else {
                entries.remove(uin);
                // Keep the ID reserved until the next complete server roster refresh.
            }
        }
        AppState state = AppState.get(appContext);
        state.setPrivacyListMember(rule, uin, add);
        state.save(appContext);
    }

    RosterRead readRoster(SnacPacket packet, String scope) {
        boolean last = (packet.getFlags() & 0x0001) == 0;
        SsiPrivacy.Mode mode = null;
        boolean rosterUpdated = false;
        synchronized (startupLock) {
            if (packet.getCommand() == 0x0006 && !rosterReceived && privacyRosterValid) {
                try {
                    SsiPrivacy.Fragment fragment = SsiPrivacy.readRoster(packet.getData());
                    groupZeroItemIds.or(fragment.groupZeroIds());
                    rosterFragments.addAll(fragment.entries());
                    if (fragment.item() != null) {
                        privacyItem = fragment.item();
                    }
                } catch (java.nio.BufferUnderflowException ex) {
                    privacyRosterValid = false;
                    AppLogger.logWarn("ROSTER", "Could not decode server roster", ex);
                }
                if (last && privacyRosterValid) {
                    publishServerRoster(scope);
                    rosterUpdated = true;
                    privacyRosterComplete = true;
                    mode = privacyItem == null ? SsiPrivacy.Mode.DEFAULT : privacyItem.mode();
                }
            }
            if (last) {
                rosterReceived = true;
            }
        }
        if (rosterUpdated) {
            AppState state = AppState.get(appContext);
            if (mode != null) state.setPrivateStatus(mode.label());
            state.save(appContext);
        }
        return new RosterRead(last, rosterUpdated, isComplete());
    }

    record RosterRead(boolean last, boolean updated, boolean complete) {}

    private void publishServerRoster(String scope) {
        List<ContactGroup> groups = new ArrayList<>();
        List<Contact> contacts = new ArrayList<>();
        rosterGroups.clear();
        rosterBuddies.clear();
        rosterPrivacyLists.clear();
        for (SsiPrivacy.Rule rule : SsiPrivacy.Rule.values()) {
            rosterPrivacyLists.put(rule, new java.util.LinkedHashMap<>());
        }
        for (RosterEntry entry : rosterFragments) {
            if (entry.type() == 1 && entry.id() == 0) {
                rosterGroups.put(entry.group(), entry);
                if (entry.group() != 0) {
                    groups.add(new ContactGroup(entry.group(), entry.name()));
                }
            }
            SsiPrivacy.Rule rule = SsiPrivacy.Rule.fromType(entry.type());
            if (rule != null) {
                rosterPrivacyLists.get(rule).put(entry.name(), entry);
            }
        }
        for (RosterEntry entry : rosterFragments) {
            if (entry.type() == 0 && entry.id() > 0 && !entry.name().isEmpty()) {
                RosterEntry existing = rosterBuddies.get(entry.name());
                if (existing == null || isGroupMember(entry)) {
                    rosterBuddies.put(entry.name(), entry);
                }
            }
        }
        for (RosterEntry entry : rosterBuddies.values()) {
            byte[] alias = entry.attribute(0x0131);
            String name = Contact.legacyDisplayName(entry.name(),
                    alias == null ? null : decodeAlias(alias));
            contacts.add(new Contact(entry.name(), name, "Offline", entry.attribute(0x0066) == null,
                    entry.group(), entry.id()));
        }
        AppState state = AppState.get(appContext);
        state.replaceServerRoster(scope, groups, contacts);
        state.replacePrivacyLists(new ArrayList<>(rosterPrivacyLists.get(SsiPrivacy.Rule.VISIBLE).keySet()),
                new ArrayList<>(rosterPrivacyLists.get(SsiPrivacy.Rule.INVISIBLE).keySet()));
        rosterFragments.clear();
    }

    private static final java.nio.charset.Charset WINDOWS_1251 = java.nio.charset.Charset.forName("windows-1251");

    private byte[] encodeAlias(String uin, String name) {
        var scope = AppState.get(appContext).historyScope();
        var groups = new GroupChats(appContext, scope);
        return name.getBytes(groups.contains(uin) && WINDOWS_1251.newEncoder().canEncode(name)
                ? WINDOWS_1251 : StandardCharsets.UTF_8);
    }

    private static String decodeAlias(byte[] alias) {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(alias)).toString();
        } catch (java.nio.charset.CharacterCodingException ex) {
            return new String(alias, WINDOWS_1251);
        }
    }

    private boolean isGroupMember(RosterEntry buddy) {
        RosterEntry group = rosterGroups.get(buddy.group());
        byte[] ids = group == null ? null : group.attribute(0x00C8);
        for (int i = 0; ids != null && i + 1 < ids.length; i += 2) {
            if (getWord(ids, i) == buddy.id()) return true;
        }
        return false;
    }

    void handleRosterUpdateAck(SessionReplies replies, long reference, byte[] data) {
        int result = (data != null && data.length >= 2) ? getWord(data, 0) : 0xFFFF;
        var request = replies.rosterWrites.find(reference);
        if (request == null || !request.complete(result)) {
            AppLogger.log("ROSTER", "Unexpected update ACK: reference=" + reference + ", code=" + hexWord(result));
            return;
        }
        AppLogger.log("ROSTER", "Update ACK for " + request.context() + ": code=" + hexWord(result)
                + " (" + describeRosterAckError(result) + ")");
    }

    private static String describeRosterAckError(int code) {
        switch (code) {
            case 0x0000:
                return "ok";
            case 0x0002:
                return "item already exists";
            case 0x0003:
                return "item not found";
            case 0x000A:
                return "list overflow";
            case 0x000C:
                return "invalid operation";
            case 0x000D:
                return "limit exceeded";
            case 0x000E:
                return "authorization required";
            default:
                return "unknown error";
        }
    }

    private void syncGroupMembers(int groupId, List<Integer> itemIds) throws IOException {
        RosterEntry group;
        synchronized (startupLock) {
            group = rosterGroups.get(groupId);
        }
        if (group == null) {
            throw new IOException("Server group is missing");
        }
        RosterEntry updated = withGroupMembers(group, itemIds);
        updateRosterItem("sync group " + groupId, 0x0009, updated.wire());
        synchronized (startupLock) {
            rosterGroups.put(groupId, updated);
        }
    }

    private static RosterEntry withGroupMembers(RosterEntry group, List<Integer> itemIds) {
        java.nio.ByteBuffer members = java.nio.ByteBuffer.allocate(itemIds.size() * 2);
        for (int itemId : itemIds) {
            members.putShort((short) itemId);
        }
        return group.withAttribute(0x00C8, itemIds.isEmpty() ? null : members.array());
    }

    private List<Integer> buildGroupItemIds(int groupId, Integer excludedItemId) {
        Set<Integer> ids = new java.util.TreeSet<>();
        synchronized (startupLock) {
            RosterEntry group = rosterGroups.get(groupId);
            byte[] members = group == null ? null : group.attribute(0x00C8);
            for (int i = 0; members != null && i + 1 < members.length; i += 2) {
                ids.add(getWord(members, i));
            }
            if (groupId == 0) {
                ids.addAll(rosterGroups.keySet());
                ids.remove(0);
            } else {
                for (RosterEntry buddy : rosterBuddies.values()) {
                    if (buddy.group() == groupId) {
                        ids.add(buddy.id());
                    }
                }
            }
        }
        if (excludedItemId != null) ids.remove(excludedItemId);
        return new ArrayList<>(ids);
    }

}
