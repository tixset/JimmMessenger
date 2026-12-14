package org.jimm.android;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.jimm.android.model.Contact;
import org.jimm.android.model.MenuEntry;
import org.jimm.android.net.GroupChats;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.jimm.android.ui.FormFields;
import org.jimm.android.ui.MenuEntryAdapter;
import org.jimm.android.ui.PixelArt;
import org.jimm.android.ui.StatusSpriteProvider;
import org.jimm.android.ui.UiStatusLabels;
import org.jimm.android.ui.XStatusSpriteProvider;

import java.util.ArrayList;
import java.util.function.Consumer;

public final class GroupChatActivity extends AppCompatActivity {
    static final String EXTRA_CREATE = "create_group_chat";
    private static final String EXTRA_GROUP = "group_chat_uin";
    private static final String EXTRA_INVITE = "invite_from_contacts";

    static Intent managementIntent(android.content.Context context, String uin) {
        return new Intent(context, GroupChatActivity.class).putExtra(EXTRA_GROUP, uin);
    }

    private static final String EXTRA_SETUP_WARNING = "group_setup_warning";

    private String account;
    private String scope;
    private String group;
    private GroupChats chats;
    private ListView list;
    private TextView status;
    private TextView title;
    private boolean busy;
    private boolean inviting;
    private boolean choosing;
    private final java.util.Set<String> selectedInvitees = new java.util.LinkedHashSet<>();
    private String inviteQuery = "";
    private final java.util.Set<String> requestedMembers = new java.util.HashSet<>();
    private final IcqGateway.ContactStatusDelegate presenceChanged = uin -> runOnUiThread(this::refresh);
    private final SharedPreferences.OnSharedPreferenceChangeListener observer =
            (prefs, key) -> runOnUiThread(this::refresh);

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.activity_list_screen);
        account = PreferenceManager.getDefaultSharedPreferences(this).getString("acc_uin", "").trim();
        scope = AppState.get(this).historyScope();
        group = getIntent().getStringExtra(EXTRA_GROUP);
        inviting = group != null && getIntent().getBooleanExtra(EXTRA_INVITE, false);
        choosing = group == null && getIntent().getBooleanExtra(EXTRA_CREATE, false);
        if (saved != null) {
            inviteQuery = saved.getString("invite_query", "");
            var selected = saved.getStringArrayList("selected_invitees");
            if (selected != null) selectedInvitees.addAll(selected);
        }
        chats = new GroupChats(this, scope);
        list = findViewById(R.id.screenList);
        status = findViewById(R.id.screenStatus);
        title = findViewById(R.id.screenTitle);
        findViewById(R.id.screenBackButton).setOnClickListener(v -> finish());
        if (saved == null && getIntent().getBooleanExtra(EXTRA_SETUP_WARNING, false)) {
            new MaterialAlertDialogBuilder(this).setTitle(R.string.group_chats)
                    .setMessage(R.string.group_setup_warning).setPositiveButton(android.R.string.ok, null).show();
        }
        if (inviting || choosing) {
            addInviteSearch();
            addSelectionButton();
        } else if (group == null) {
            finish();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("invite_query", inviteQuery);
        state.putStringArrayList("selected_invitees", new ArrayList<>(selectedInvitees));
    }

    @Override protected void onStart() {
        super.onStart();
        chats.preferences().registerOnSharedPreferenceChangeListener(observer);
        refresh();
        if (group != null && !chats.closed(group) && AppState.get(this).isConnected()
                && IcqGateway.pendingAuthorizationReason(this, group) == null) command("%MEMBERS", false);
    }

    @Override protected void onResume() {
        super.onResume();
        IcqGateway.observeUi(this, null, presenceChanged);
        refresh();
    }

    @Override protected void onPause() {
        IcqGateway.removeUiObserver(this);
        super.onPause();
    }

    @Override protected void onStop() {
        chats.preferences().unregisterOnSharedPreferenceChangeListener(observer);
        super.onStop();
    }

    private record Action(MenuEntry entry, Runnable click, String subtitle, String member) {
        Action(MenuEntry entry, Runnable click) { this(entry, click, null, null); }
    }

    private void refresh() {
        if (isFinishing() || isDestroyed()) return;
        if (!scope.equals(AppState.get(this).historyScope()) || !account.equals(
                PreferenceManager.getDefaultSharedPreferences(this).getString("acc_uin", "").trim())) {
            finish();
            return;
        }
        if (inviting || choosing) {
            refreshInviteContacts();
            return;
        }
        var rows = new ArrayList<Action>();
        title.setText(groupLabel(group));
        add(rows, R.string.conversation_open, R.drawable.ic_menu_messages, () -> openChat(group));
        add(rows, R.string.ui_copy_uin_to_clipboard, R.drawable.ic_contact_copy, () -> {
            var clipboard = getSystemService(android.content.ClipboardManager.class);
            if (clipboard != null) clipboard.setPrimaryClip(android.content.ClipData.newPlainText("UIN", group));
            Toast.makeText(this, R.string.contact_uin_copied, Toast.LENGTH_SHORT).show();
        });
        if (!chats.closed(group)) {
            var members = chats.members(group);
            var role = members.get(account);
            if (IcqGateway.pendingAuthorizationReason(this, group) != null) {
                add(rows, R.string.group_invitation, R.drawable.ic_private, () -> openChat(group));
            } else if (role == null) {
                add(rows, R.string.group_request_membership, R.drawable.ic_private, () -> work(() -> {
                    IcqGateway.get(this).joinGroupChat(account, scope, group);
                    return group;
                }, id -> Toast.makeText(this, R.string.group_command_sent, Toast.LENGTH_SHORT).show()));
            }
            add(rows, R.string.group_refresh_members, R.drawable.ic_contact_groups_enabled,
                    () -> command("%MEMBERS", true));
            if (role != null && role.managesMembers()) {
                add(rows, R.string.group_add_member, R.drawable.ic_plus,
                        () -> uinPrompt(R.string.group_add_member, id -> command("%ADD_USER:" + id, true)));
                add(rows, R.string.group_invite_contact, R.drawable.ic_plus, this::inviteContact);
                chats.requests(group).forEach((uin, reason) -> {
                    String name = userLabel(uin);
                    rows.add(new Action(new MenuEntry(getString(R.string.group_request_row, name, reason), 0,
                            R.drawable.ic_private), () -> showRequest(uin, reason)));
                });
            }
            if (role != null && role.managesSettings()) add(rows, R.string.group_settings,
                    R.drawable.ic_menu_settings, () -> settings(role));
            rows.add(new Action(new MenuEntry(getString(R.string.group_participants), 0), null));
            var sort = java.text.Collator.getInstance(getResources().getConfiguration().getLocales().get(0));
            var ordered = new ArrayList<>(members.entrySet());
            ordered.sort(java.util.Map.Entry.<String, GroupChats.Role>comparingByValue()
                    .thenComparing(entry -> userLabel(entry.getKey()), sort));
            for (var member : ordered) {
                String uin = member.getKey();
                GroupChats.Role memberRole = member.getValue();
                rows.add(new Action(new MenuEntry(userLabel(uin), 0, R.drawable.ic_menu_user_profile),
                        () -> memberMenu(role, uin, memberRole), getString(memberRole.label()), uin));
            }
            var profileUins = new java.util.HashSet<>(members.keySet());
            if (chats.name(group).isEmpty()) profileUins.add(group);
            loadMemberProfiles(profileUins);
        }
        list.setAdapter(new MenuEntryAdapter(this, entries(rows), true) {
            @Override public int getViewTypeCount() { return 4; }
            @Override public int getItemViewType(int position) {
                Action action = rows.get(position);
                if (action.click() == null) return 2;
                return action.subtitle() == null ? super.getItemViewType(position) : 3;
            }
            @Override public boolean areAllItemsEnabled() { return false; }
            @Override public boolean isEnabled(int position) { return rows.get(position).click() != null; }
            @Override public View getView(int position, View recycled, android.view.ViewGroup parent) {
                Action action = rows.get(position);
                if (action.click() == null) {
                    var heading = (TextView) (recycled == null
                            ? getLayoutInflater().inflate(R.layout.group_members_heading, parent, false) : recycled);
                    heading.setText(action.entry().getTitle());
                    return heading;
                }
                if (action.subtitle() != null) {
                    View row = recycled == null ? getLayoutInflater().inflate(R.layout.group_member_item, parent, false) : recycled;
                    ((TextView) row.findViewById(R.id.groupMemberName)).setText(action.entry().getTitle());
                    ((TextView) row.findViewById(R.id.groupMemberRole)).setText(action.subtitle());
                    org.jimm.android.ui.ContactStatusIcons.bind(row, memberStatus(action.member()), false);
                    return row;
                }
                return super.getView(position, recycled, parent);
            }
        });
        list.setOnItemClickListener((parent, view, position, id) -> {
            Runnable click = rows.get(position).click();
            if (click != null) click.run();
        });
        status.setVisibility(group != null && chats.closed(group) ? View.VISIBLE : View.GONE);
        if (status.getVisibility() == View.VISIBLE) status.setText(R.string.group_chat_deleted);
    }

    private void add(ArrayList<Action> rows, int title, int icon, Runnable click) {
        rows.add(new Action(new MenuEntry(getString(title), 0, icon), click));
    }

    private String groupLabel(String uin) {
        String name = chats.name(uin);
        var contact = AppState.get(this).findContact(uin);
        if (name.isEmpty() && contact != null) name = contact.getName();
        return Contact.labelWithUin(uin, name);
    }

    private String userLabel(String uin) {
        return chats.label(this, uin);
    }

    private org.jimm.android.ui.ContactStatusIcons.Status memberStatus(String uin) {
        AppState state = AppState.get(this);
        if (uin.equals(account)) {
            return new org.jimm.android.ui.ContactStatusIcons.Status(state.getStatus(), state.getXStatus(), true,
                    false, false, false);
        }
        var status = org.jimm.android.ui.ContactStatusIcons.Status.from(state.findContact(uin), false, false);
        return new org.jimm.android.ui.ContactStatusIcons.Status(status.presence(), status.extended(), true,
                status.birthday() || chats.memberBirthdayToday(uin), false, false);
    }

    private void loadMemberProfiles(java.util.Set<String> members) {
        if (!AppState.get(this).isConnected()) return;
        var pending = new ArrayList<String>();
        for (String uin : members) {
            if (!uin.equals(account) && requestedMembers.add(uin)) pending.add(uin);
        }
        if (pending.isEmpty()) return;
        new Thread(() -> {
            for (String uin : pending) {
                if (isFinishing() || isDestroyed() || !scope.equals(AppState.get(this).historyScope())) break;
                try {
                    IcqGateway.get(this).refreshContactNickname(uin);
                } catch (java.io.IOException ex) {
                    runOnUiThread(() -> requestedMembers.remove(uin));
                    org.jimm.android.logging.AppLogger.logWarn("GROUP", "Could not load member profile: " + uin, ex);
                }
            }
        }, "group-member-profiles").start();
    }

    private void openChat(String uin) {
        startActivity(new Intent(this, ChatActivity.class).putExtra(ChatActivity.EXTRA_CONTACT_UIN, uin));
    }

    private void addSelectionButton() {
        var next = new com.google.android.material.button.MaterialButton(this);
        next.setText(choosing ? R.string.group_next : R.string.group_invite_selected);
        var parent = (android.widget.LinearLayout) list.getParent();
        int inset = Math.round(16 * getResources().getDisplayMetrics().density);
        var params = new android.widget.LinearLayout.LayoutParams(-1, -2);
        params.setMarginStart(inset);
        params.setMarginEnd(inset);
        parent.addView(next, params);
        next.setOnClickListener(v -> {
            if (busy) return;
            if (!AppState.get(this).isConnected()) {
                Toast.makeText(this, R.string.ui_connect_first, Toast.LENGTH_SHORT).show();
                return;
            }
            var selected = new ArrayList<>(selectedInvitees);
            if (choosing) nameGroup(selected);
            else if (!selected.isEmpty()) inviteSelected(selected);
            else Toast.makeText(this, R.string.group_select_at_least_one, Toast.LENGTH_SHORT).show();
        });
    }

    private void inviteSelected(java.util.List<String> selected) {
        work(() -> {
            var gateway = IcqGateway.get(this);
            var failed = new ArrayList<String>();
            for (String uin : selected) {
                try {
                    gateway.sendGroupCommand(account, scope, group, "%ADD_USER:" + uin);
                } catch (java.io.IOException ex) {
                    failed.add(uin);
                    org.jimm.android.logging.AppLogger.logWarn("GROUP", "Could not invite " + uin, ex);
                }
            }
            return failed;
        }, failed -> {
            if (failed.isEmpty()) {
                Toast.makeText(this, R.string.group_command_sent, Toast.LENGTH_SHORT).show();
                finish();
            } else {
                selectedInvitees.retainAll(failed);
                refreshInviteContacts();
                Toast.makeText(this, getString(R.string.group_invite_failed, failed.size()), Toast.LENGTH_LONG).show();
            }
        });
    }

    private java.util.List<Contact> inviteCandidates(java.util.Set<String> members) {
        var collator = java.text.Collator.getInstance(getResources().getConfiguration().getLocales().get(0));
        return AppState.get(this).getContacts().stream()
                .filter(contact -> {
                    String uin = contact.getUin();
                    return contact.getServerItemId() > 0 && GroupChats.validUin(uin) && !uin.equals(account)
                            && !chats.contains(uin) && !members.contains(uin);
                })
                .sorted((left, right) -> collator.compare(left.getName(), right.getName()))
                .collect(java.util.stream.Collectors.toList());
    }

    private void inviteContact() {
        startActivity(managementIntent(this, group).putExtra(EXTRA_INVITE, true));
    }

    private void addInviteSearch() {
        var search = new androidx.appcompat.widget.SearchView(this);
        search.setIconifiedByDefault(false);
        search.setQueryHint(getString(R.string.contact_find_hint));
        search.setMaxWidth(Integer.MAX_VALUE);
        var screen = (android.view.ViewGroup) list.getParent();
        screen.addView(search, screen.indexOfChild(list));
        search.setOnQueryTextListener(new androidx.appcompat.widget.SearchView.OnQueryTextListener() {
            @Override public boolean onQueryTextSubmit(String query) { return false; }
            @Override public boolean onQueryTextChange(String query) {
                inviteQuery = query.trim().toLowerCase(java.util.Locale.ROOT);
                refreshInviteContacts();
                return true;
            }
        });
        search.setQuery(inviteQuery, false);
        search.clearFocus();
    }

    private void refreshInviteContacts() {
        title.setText(choosing ? R.string.group_choose_members : R.string.group_invite_contact);
        var contacts = inviteCandidates(choosing ? java.util.Collections.emptySet() : chats.members(group).keySet());
        var visible = contacts.stream().filter(contact ->
                userLabel(contact.getUin()).toLowerCase(java.util.Locale.ROOT).contains(inviteQuery))
                .collect(java.util.stream.Collectors.toList());
        status.setVisibility(visible.isEmpty() ? View.VISIBLE : View.GONE);
        if (visible.isEmpty()) status.setText(contacts.isEmpty()
                ? (choosing ? R.string.group_no_contacts_to_invite : R.string.group_no_eligible_contacts)
                : R.string.ui_no_results);
        int scrollPosition = list.getFirstVisiblePosition();
        int scrollTop = list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop();
        selectedInvitees.retainAll(contacts.stream().map(Contact::getUin).collect(java.util.stream.Collectors.toSet()));
        list.setAdapter(new android.widget.ArrayAdapter<Contact>(this, R.layout.group_contact_choice_item, visible) {
            @Override public View getView(int position, View recycled, android.view.ViewGroup parent) {
                View row = recycled == null ? getLayoutInflater().inflate(R.layout.group_contact_choice_item, parent, false) : recycled;
                Contact contact = getItem(position);
                ((TextView) row.findViewById(R.id.menuItemText)).setText(userLabel(contact.getUin()));
                boolean checked = selectedInvitees.contains(contact.getUin());
                ((android.widget.CheckBox) row.findViewById(R.id.groupContactSelected)).setChecked(checked);
                androidx.core.view.ViewCompat.setStateDescription(row, getString(checked
                        ? R.string.group_contact_selected : R.string.group_contact_not_selected));
                org.jimm.android.ui.ContactStatusIcons.bind(row, memberStatus(contact.getUin()), false);
                return row;
            }
        });
        if (!visible.isEmpty()) list.setSelectionFromTop(Math.min(scrollPosition, visible.size() - 1), scrollTop);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (busy) return;
            String uin = visible.get(position).getUin();
            if (!selectedInvitees.remove(uin)) selectedInvitees.add(uin);
            refreshInviteContacts();
        });
    }

    private java.util.List<MenuEntry> entries(java.util.List<Action> rows) {
        return rows.stream().map(Action::entry).collect(java.util.stream.Collectors.toList());
    }

    private void nameGroup(java.util.List<String> invitees) {
        var field = new EditText(this);
        field.setSingleLine(true);
        field.setHint(R.string.group_name);
        var naming = new MaterialAlertDialogBuilder(this).setTitle(R.string.group_name)
                .setView(FormFields.dialogContent(field)).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.group_create, null).show();
        naming.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = field.getText().toString().trim();
            if (name.isEmpty()) {
                field.setError(getString(R.string.group_name_required));
                return;
            }
            naming.dismiss();
            createGroup(name, invitees);
        });
    }

    private void createGroup(String name, java.util.List<String> invitees) {
        record Created(String id, boolean setupWarning) {}
        work(() -> {
            var gateway = IcqGateway.get(this);
            String id = gateway.createGroupChat(account, scope, name);
            boolean warning = !sendInitialGroupCommand(gateway, id, "%CHANGE_NAME:" + name);
            try {
                gateway.acceptNewGroupAuthorization(account, scope, id);
            } catch (java.io.IOException ex) {
                warning = true;
                org.jimm.android.logging.AppLogger.logWarn("GROUP", "Could not accept authorization from group " + id, ex);
            }
            try {
                gateway.addCreatedGroupContact(account, scope, id);
            } catch (java.io.IOException ex) {
                warning = true;
                org.jimm.android.logging.AppLogger.logWarn("GROUP", "Could not add group " + id + " to contacts", ex);
            }
            for (String invitee : invitees) {
                if (!sendInitialGroupCommand(gateway, id, "%ADD_USER:" + invitee)) warning = true;
            }
            return new Created(id, warning);
        }, created -> {
            startActivity(managementIntent(this, created.id()).putExtra(EXTRA_SETUP_WARNING, created.setupWarning()));
            finish();
        });
    }

    private boolean sendInitialGroupCommand(IcqGateway gateway, String id, String command) {
        try {
            gateway.sendGroupCommand(account, scope, id, command);
            return true;
        } catch (java.io.IOException ex) {
            org.jimm.android.logging.AppLogger.logWarn("GROUP", "Could not finish setting up group " + id, ex);
            return false;
        }
    }

    static void showJoinDialog(AppCompatActivity activity) {
        var input = new EditText(activity);
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint(R.string.group_uin);
        var dialog = new MaterialAlertDialogBuilder(activity).setTitle(R.string.group_join)
                .setView(FormFields.dialogContent(input)).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, null).show();
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            String uin = input.getText().toString().trim();
            if (!uin.matches("[1-9][0-9]{8}")) {
                input.setError(activity.getString(R.string.group_invalid_uin));
                return;
            }
            dialog.dismiss();
            if (GroupChats.active(activity).contains(uin)) {
                activity.startActivity(managementIntent(activity, uin));
                return;
            }
            String account = PreferenceManager.getDefaultSharedPreferences(activity).getString("acc_uin", "").trim();
            String scope = AppState.get(activity).historyScope();
            new Thread(() -> {
                try {
                    IcqGateway.get(activity).joinGroupChat(account, scope, uin);
                    activity.runOnUiThread(() -> {
                        if (!activity.isFinishing() && !activity.isDestroyed()
                                && scope.equals(AppState.get(activity).historyScope())) {
                            activity.startActivity(managementIntent(activity, uin));
                        }
                    });
                } catch (java.io.IOException ex) {
                    activity.runOnUiThread(() -> {
                        if (!activity.isFinishing() && !activity.isDestroyed()) {
                            Toast.makeText(activity, UiErrors.describe(activity, ex), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }, "join-group-chat").start();
        });
    }

    private void showRequest(String uin, String reason) {
        new MaterialAlertDialogBuilder(this).setTitle(userLabel(uin)).setMessage(reason)
                .setPositiveButton(R.string.auth_accept, (d, w) -> command("%ACCEPT_AUTH:" + uin, true))
                .setNegativeButton(R.string.auth_decline, (d, w) -> command("%REJECT_AUTH:" + uin, true))
                .setNeutralButton(android.R.string.cancel, null).show();
    }

    private void memberMenu(GroupChats.Role role, String uin, GroupChats.Role memberRole) {
        var actions = new ArrayList<Action>();
        if (!account.equals(uin)) {
            add(actions, R.string.group_private_message, R.drawable.ic_menu_messages, () -> openChat(uin));
        }
        add(actions, R.string.ui_user_details, R.drawable.ic_menu_user_profile,
                () -> startActivity(UserInfoActivity.intentFor(this, uin)));
        if (AddRosterContact.canAdd(this, account, uin)) {
            add(actions, R.string.ui_add_contact, R.drawable.ic_plus,
                    () -> AddRosterContact.offer(this, account, uin, this::refresh));
        }
        if (role != null && memberRole != GroupChats.Role.OWNER && !account.equals(uin)) {
            if (role.managesSettings()) add(actions, R.string.group_assign_role, R.drawable.ic_contact_edit,
                    () -> chooseRole(uin));
            if (role.managesMembers()) add(actions, R.string.group_remove, R.drawable.ic_contact_delete,
                    () -> confirm(R.string.group_remove, "%DEL_USER:" + uin));
            if (role == GroupChats.Role.OWNER) add(actions, R.string.group_transfer, R.drawable.ic_contact_allow,
                    () -> confirm(R.string.group_transfer, "%CHANGE_OWNER:" + uin));
        }
        new MaterialAlertDialogBuilder(this).setTitle(userLabel(uin))
                .setAdapter(new MenuEntryAdapter(this, entries(actions), true),
                        (d, index) -> actions.get(index).click().run()).show();
    }

    private void chooseRole(String uin) {
        GroupChats.Role[] choices = {GroupChats.Role.ADMIN, GroupChats.Role.MODER, GroupChats.Role.USER};
        String[] labels = java.util.Arrays.stream(choices).map(role -> getString(role.label())).toArray(String[]::new);
        new MaterialAlertDialogBuilder(this).setTitle(R.string.group_assign_role)
                .setItems(labels, (d, index) -> command("%CHANGE_ROLE:" + uin + ":" + choices[index], true))
                .show();
    }

    private void settings(GroupChats.Role role) {
        var rows = new ArrayList<Action>();
        add(rows, R.string.group_name, R.drawable.ic_menu_user_profile,
                () -> input(R.string.group_name, R.string.group_name, chats.name(group), false,
                        name -> { if (!name.isEmpty()) command("%CHANGE_NAME:" + name, true); }));
        add(rows, R.string.group_status, R.drawable.ic_menu_settings, this::chooseStatus);
        add(rows, R.string.group_xstatus, R.drawable.ic_menu_extended_status, this::chooseExtendedStatus);
        var contact = AppState.get(this).findContact(group);
        var panel = new android.widget.LinearLayout(this);
        panel.setOrientation(android.widget.LinearLayout.VERTICAL);
        var scroll = new android.widget.ScrollView(this);
        scroll.addView(panel);
        var dialog = new MaterialAlertDialogBuilder(this).setTitle(R.string.group_settings)
                .setView(scroll).setPositiveButton(android.R.string.ok, null).create();
        var adapter = new MenuEntryAdapter(this, entries(rows), true);
        for (int i = 0; i < rows.size(); i++) {
            Action action = rows.get(i);
            View row = adapter.getView(i, null, panel);
            if (i == 1 || i == 2) {
                var icon = (android.widget.ImageView) row.findViewById(R.id.menuItemIcon);
                if (i == 1) setStatusIcon(icon, contact == null ? "Offline" : contact.getStatus(), false);
                else setStatusIcon(icon, contact == null ? null : contact.getXStatus(), true);
            }
            row.setOnClickListener(v -> {
                dialog.dismiss();
                action.click().run();
            });
            panel.addView(row);
        }
        addFlag(panel, R.string.group_birthday, "%CHANGE_BDAY:", contact != null && contact.hasBirthdayBalloon());
        if (role == GroupChats.Role.OWNER) {
            addFlag(panel, R.string.group_visibility, "%CHANGE_VISIBILITY:", chats.visibleInSearch(group));
            var delete = new MenuEntry(getString(R.string.group_delete), 0, R.drawable.ic_contact_delete);
            var row = new MenuEntryAdapter(this, java.util.Arrays.asList(delete), true).getView(0, null, panel);
            row.setOnClickListener(v -> {
                dialog.dismiss();
                confirm(R.string.group_delete, "%DELETE_GROUP:TRUE");
            });
            panel.addView(row);
        }
        dialog.show();
    }

    private void addFlag(android.widget.LinearLayout panel, int title, String prefix, boolean checked) {
        var toggle = new com.google.android.material.materialswitch.MaterialSwitch(this);
        toggle.setText(title);
        toggle.setChecked(checked);
        int padding = Math.round(16 * getResources().getDisplayMetrics().density);
        toggle.setPaddingRelative(padding, 0, padding, 0);
        toggle.setMinHeight(padding * 3);
        panel.addView(toggle, new android.widget.LinearLayout.LayoutParams(-1, -2));
        toggle.setOnClickListener(v -> {
            boolean desired = toggle.isChecked();
            if (busy) {
                toggle.setChecked(!desired);
                return;
            }
            toggle.setEnabled(false);
            work(() -> {
                try {
                    IcqGateway.get(this).sendGroupCommand(account, scope, group, prefix + (desired ? "TRUE" : "FALSE"));
                    return null;
                } catch (java.io.IOException ex) {
                    return ex;
                }
            }, failure -> {
                toggle.setEnabled(true);
                if (failure != null) {
                    toggle.setChecked(!desired);
                    error(failure);
                }
            });
        });
    }

    private void chooseStatus() {
        var names = java.util.Arrays.asList("Online", "Away", "Not available", "Occupied", "Do not disturb", "Free for chat");
        int[] codes = {0, 1, 4, 16, 2, 32};
        chooseStatusWithIcons(R.string.group_status, names, false,
                index -> command("%CHANGE_STATUS:" + codes[index], true));
    }

    private void chooseExtendedStatus() {
        var moods = new ArrayList<Integer>();
        var names = new ArrayList<String>();
        for (int code = 0; code <= 85; code++) {
            String name = code == 0 ? "None" : org.jimm.legacy.protocol.QipXStatus.labelForMood(code);
            if (name.startsWith("Mood ") || name.equals("On the way")) continue;
            moods.add(code);
            names.add(name);
        }
        chooseStatusWithIcons(R.string.group_xstatus, names, true, index -> {
            int code = moods.get(index);
            if (code == 0) command("%CHANGE_XSTATUS:0:", true);
            else {
                var contact = AppState.get(this).findContact(group);
                command("%CHANGE_XSTATUS:" + code + ":" + (contact == null ? "" : contact.getXStatusText()), true);
            }
        });
    }

    private void chooseStatusWithIcons(int title, java.util.List<String> names, boolean extended,
                                       java.util.function.IntConsumer onPick) {
        var entries = names.stream().map(name -> new MenuEntry(extended ? UiStatusLabels.extended(this, name)
                        : UiStatusLabels.presence(this, name), 0)).collect(java.util.stream.Collectors.toList());
        var adapter = new MenuEntryAdapter(this, entries) {
            @Override public View getView(int position, View recycled, android.view.ViewGroup parent) {
                View row = super.getView(position, recycled, parent);
                setStatusIcon(row.findViewById(R.id.menuItemIcon), names.get(position), extended);
                return row;
            }
        };
        new MaterialAlertDialogBuilder(this).setTitle(title)
                .setAdapter(adapter, (d, index) -> onPick.accept(index)).show();
    }

    private void setStatusIcon(android.widget.ImageView icon, String name, boolean extended) {
        icon.clearColorFilter();
        var bitmap = extended ? XStatusSpriteProvider.getIconForName(this, name)
                : StatusSpriteProvider.getIcon(this, StatusSpriteProvider.indexForStatus(name));
        if (extended && bitmap == null) icon.setImageResource(R.drawable.ic_xstatus_none);
        else PixelArt.setPixelIcon(icon, bitmap, icon.getLayoutParams().width);
    }

    private void confirm(int title, String value) {
        new MaterialAlertDialogBuilder(this).setTitle(title).setMessage(R.string.group_confirm)
                .setPositiveButton(android.R.string.ok, (d, w) -> command(value, true))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void uinPrompt(int title, Consumer<String> callback) {
        input(title, R.string.group_uin, "", true, value -> {
            if (GroupChats.validUin(value)) callback.accept(value);
            else Toast.makeText(this, R.string.group_invalid_uin, Toast.LENGTH_SHORT).show();
        });
    }

    private void input(int title, int hint, String initial, boolean numeric, Consumer<String> callback) {
        var field = new EditText(this);
        field.setSingleLine(true);
        if (numeric) field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        field.setHint(hint);
        field.setText(initial);
        new MaterialAlertDialogBuilder(this).setTitle(title).setView(FormFields.dialogContent(field))
                .setPositiveButton(android.R.string.ok, (d, w) -> callback.accept(field.getText().toString().trim()))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void command(String value, boolean feedback) {
        work(() -> {
            IcqGateway.get(this).sendGroupCommand(account, scope, group, value);
            return group;
        }, id -> {
            if (feedback) Toast.makeText(this, R.string.group_command_sent, Toast.LENGTH_SHORT).show();
        });
    }

    private interface Request<T> { T execute() throws Exception; }

    private <T> void work(Request<T> request, Consumer<T> success) {
        if (busy) return;
        busy = true;
        new Thread(() -> {
            try {
                T result = request.execute();
                runOnUiThread(() -> {
                    busy = false;
                    if (!isFinishing() && !isDestroyed() && scope.equals(AppState.get(this).historyScope())) success.accept(result);
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    busy = false;
                    if (!isFinishing() && !isDestroyed()) error(ex);
                });
            }
        }, "group-command").start();
    }

    private void error(Exception ex) {
        org.jimm.android.logging.AppLogger.logWarn("GROUP", "Group action failed", ex);
        var message = "Group creation was not confirmed".equals(ex.getMessage())
                ? getString(R.string.group_create_unconfirmed) : UiErrors.describe(this, ex);
        new MaterialAlertDialogBuilder(this).setTitle(R.string.group_chats).setMessage(message)
                .setPositiveButton(android.R.string.ok, null).show();
    }
}
