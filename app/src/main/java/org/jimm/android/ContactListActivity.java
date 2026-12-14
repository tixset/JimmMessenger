package org.jimm.android;

import org.jimm.android.ui.MenuEntryAdapter;
import org.jimm.android.model.MenuEntry;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.os.Bundle;
import android.content.Intent;
import androidx.appcompat.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import android.view.View;
import android.view.ViewGroup;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.Contact;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.jimm.android.state.ConnectionState;
import org.jimm.android.state.AppState.ContactGroup;
import org.jimm.android.ui.ContactListAdapter.GroupRow;
import org.jimm.android.ui.ContactListAdapter;
import org.jimm.android.ui.OwnStatusMenu;
import org.jimm.android.ui.OwnXStatusDialog;
import org.jimm.android.ui.PixelArt;
import org.jimm.android.ui.StatusTextListAdapter;
import org.jimm.android.ui.StatusSpriteProvider;
import org.jimm.android.ui.XStatusSpriteProvider;
import org.jimm.legacy.protocol.SsiPrivacy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class ContactListActivity extends AppCompatActivity {
    private ListView list;
    private TextView status;
    private ImageView ownStatusIcon;
    private ImageView ownXStatusIcon;
    private String requestedNicknameFor = "";
    private static final String HIDE_OFFLINE = "ui_hide_offline";
    private static final String SHOW_GROUPS = "ui_contact_groups";
    private ImageView offlineToggle;
    private ImageView groupsToggle;
    private final Runnable connectionChanged = () -> {
        refreshContacts();
        runOnUiThread(this::updateOwnStatusIcon);
    };
    private ContactListAdapter contactListAdapter;
    private final Handler blinkHandler = new Handler(Looper.getMainLooper());
    private boolean blinkOn;
    private final Runnable blinkRunnable = new Runnable() {
        @Override
        public void run() {
            if (contactListAdapter != null) {
                blinkOn = !blinkOn;
                contactListAdapter.blink(list, blinkOn);
            }
            blinkHandler.postDelayed(this, 600);
        }
    };
    private String contactQuery = "";
    private boolean refreshPending;
    private final Runnable refreshAfterEvent = () -> {
        refreshPending = false;
        refreshContacts();
    };

    private void scheduleContactRefresh() {
        if (refreshPending) return;
        refreshPending = true;
        blinkHandler.postDelayed(refreshAfterEvent, 32);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("contact_query", contactQuery);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_list_screen);

        TextView title = findViewById(R.id.screenTitle);
        status = findViewById(R.id.screenStatus);
        list = findViewById(R.id.screenList);


        LinearLayout headerRow = (LinearLayout) title.getParent();
        ownStatusIcon = createStatusButton(getString(R.string.ui_change_status));
        ownXStatusIcon = createStatusButton(getString(R.string.ui_extended_status));
        int statusButtonWidth = Math.round(28 * getResources().getDisplayMetrics().density);
        var statusParams = (LinearLayout.LayoutParams) ownStatusIcon.getLayoutParams();
        statusParams.width = statusButtonWidth;
        statusParams.setMarginStart(Math.round(8 * getResources().getDisplayMetrics().density));
        statusParams.setMarginEnd(0);
        var extendedParams = (LinearLayout.LayoutParams) ownXStatusIcon.getLayoutParams();
        extendedParams.width = statusButtonWidth;
        extendedParams.setMarginStart(Math.round(3 * getResources().getDisplayMetrics().density));
        headerRow.addView(ownStatusIcon, 0);
        headerRow.addView(ownXStatusIcon, 1);
        ownStatusIcon.setOnClickListener(v -> showStatusMenu());
        ownXStatusIcon.setOnClickListener(v -> showExtendedStatusMenu());
        updateOwnStatusIcon();

        // Show hamburger button that opens MainActivity
        ImageButton menuBtn = findViewById(R.id.screenMenuButton);
        ImageButton backBtn = findViewById(R.id.screenBackButton);
        backBtn.setVisibility(View.GONE);
        menuBtn.setVisibility(View.VISIBLE);
        menuBtn.setImageResource(R.drawable.ic_menu_hamburger);

        androidx.appcompat.widget.AppCompatImageButton addBtn = new androidx.appcompat.widget.AppCompatImageButton(this);
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(
            (int) (48 * getResources().getDisplayMetrics().density),
            (int) (48 * getResources().getDisplayMetrics().density));
        addBtn.setLayoutParams(addParams);
        addBtn.setBackground(obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackgroundBorderless}).getDrawable(0));
        addBtn.setImageResource(R.drawable.ic_plus);
        addBtn.setColorFilter(getHeaderContentColor());
        addBtn.setContentDescription(getString(R.string.ui_add_contact));
        ViewGroup parent = (ViewGroup) menuBtn.getParent();
        int menuIndex = parent.indexOfChild(menuBtn);
        offlineToggle = addToggle(parent, menuIndex, getString(R.string.ui_hide_offline), HIDE_OFFLINE);
        groupsToggle = addToggle(parent, menuIndex + 1, getString(R.string.ui_contact_groups), SHOW_GROUPS);
        parent.addView(addBtn, menuIndex + 2);
        addBtn.setOnClickListener(anchor -> {
            var popup = new androidx.appcompat.widget.PopupMenu(this, anchor);
            popup.getMenu().add(0, R.string.ui_add_find_user, 0, R.string.ui_add_find_user)
                    .setIcon(R.drawable.ic_menu_search_user)
                    .setOnMenuItemClickListener(item -> {
                        startActivity(new Intent(this, SearchActivity.class));
                        return true;
                    });
            popup.getMenu().add(0, R.string.ui_add_group, 0, R.string.ui_add_group)
                    .setIcon(R.drawable.ic_plus)
                    .setEnabled(AppState.get(this).isConnected()).setOnMenuItemClickListener(item -> {
                        startActivity(new Intent(this, AddGroupActivity.class));
                        return true;
                    });
            popup.getMenu().add(0, R.string.group_create, 0, R.string.group_create)
                    .setIcon(R.drawable.ic_plus)
                    .setOnMenuItemClickListener(item -> {
                        startActivity(new Intent(this, GroupChatActivity.class)
                                .putExtra(GroupChatActivity.EXTRA_CREATE, true));
                        return true;
                    });
            org.jimm.android.ui.PopupMenuIcons.show(popup, anchor);
        });

        menuBtn.setOnClickListener(v -> {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            startActivity(i);
        });

        var search = new androidx.appcompat.widget.SearchView(this);
        search.setIconifiedByDefault(false);
        search.setQueryHint(getString(R.string.contact_find_hint));
        search.setMaxWidth(Integer.MAX_VALUE);
        search.setFocusable(false);
        ViewGroup screen = (ViewGroup) list.getParent();
        screen.addView(search, screen.indexOfChild(list));
        if (savedInstanceState != null) {
            contactQuery = savedInstanceState.getString("contact_query", "");
            search.setQuery(contactQuery, false);
        }
        search.setOnQueryTextListener(new androidx.appcompat.widget.SearchView.OnQueryTextListener() {
            @Override public boolean onQueryTextSubmit(String query) {
                search.clearFocus();
                return true;
            }

            @Override public boolean onQueryTextChange(String query) {
                contactQuery = query;
                refreshContacts();
                return true;
            }
        });
        search.clearFocus();
        refreshContacts();

        list.setOnItemClickListener((p, v, pos, id) -> {
            Object row = p.getItemAtPosition(pos);
            if (row instanceof GroupRow) {
                if (!contactQuery.trim().isEmpty()) return;
                GroupRow group = (GroupRow) row;
                preferences().edit().putBoolean(collapseKey(group.groupId()), !group.collapsed()).apply();
                refreshContacts();
            } else if (row instanceof Contact) {
                Contact contact = (Contact) row;
                Intent i = new Intent(this, ChatActivity.class);
                i.putExtra(ChatActivity.EXTRA_CONTACT_UIN, contact.getUin());
                startActivity(i);
            }
        });

        list.setOnItemLongClickListener((p, v, pos, id) -> {
            Object row = p.getItemAtPosition(pos);
            if (row instanceof Contact) {
                startActivity(ContactMenuActivity.intentFor(this, ((Contact) row).getUin()));
                return true;
            }
            if (row instanceof GroupRow && ((GroupRow) row).groupId() != 0) {
                showGroupContextMenu((GroupRow) row);
                return true;
            }
            return false;
        });
    }

    private ImageView addToggle(ViewGroup parent, int index, String label, String key) {
        ImageView icon = createStatusButton(label);
        icon.setColorFilter(getHeaderContentColor());
        icon.setScaleType(ImageView.ScaleType.CENTER);
        icon.setOnClickListener(v -> {
            SharedPreferences prefs = preferences();
            prefs.edit().putBoolean(key, !prefs.getBoolean(key, false)).apply();
            refreshContacts();
        });
        parent.addView(icon, index);
        return icon;
    }

    private SharedPreferences preferences() {
        return PreferenceManager.getDefaultSharedPreferences(this);
    }

    private String collapseKey(int groupId) {
        return "contact_group_collapsed/" + AppState.get(this).getRosterScope() + "/" + groupId;
    }

    private ImageView createStatusButton(String description) {
        ImageView icon = new ImageView(this);
        float density = getResources().getDisplayMetrics().density;
        int size = Math.round(32 * density);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
        params.setMarginStart(Math.round(4 * density));
        params.setMarginEnd(Math.round(4 * density));
        params.gravity = android.view.Gravity.CENTER_VERTICAL;
        icon.setLayoutParams(params);
        android.content.res.TypedArray attributes =
                obtainStyledAttributes(new int[] {android.R.attr.selectableItemBackgroundBorderless});
        icon.setBackground(attributes.getDrawable(0));
        attributes.recycle();
        icon.setFocusable(true);
        icon.setContentDescription(description);
        return icon;
    }

    private void updateOwnStatusIcon() {
        if (ownStatusIcon == null) return;
        int iconSize = Math.round(24 * getResources().getDisplayMetrics().density);
        AppState state = AppState.get(this);
        TextView title = findViewById(R.id.screenTitle);
        String uin = state.getCurrentUin();
        if (uin.isEmpty()) uin = preferences().getString("acc_uin", "").trim();
        String nickname = IcqGateway.cachedOwnNickname(this, uin);
        String label = nickname.isEmpty() ? uin : nickname;
        if (label.isEmpty()) label = getString(R.string.ui_contact_list);
        title.setText(label);
        title.setCompoundDrawablePadding(Math.round(4 * getResources().getDisplayMetrics().density));
        title.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0,
                state.isBirthdayBalloonEnabled() ? R.drawable.ic_birthday_balloon : 0, 0);
        title.setContentDescription(state.isBirthdayBalloonEnabled() ? label + ", birthday balloon" : label);
        ConnectionState.Phase phase = ConnectionState.phase();
        ownXStatusIcon.setVisibility(View.VISIBLE);
        int idx;
        if (phase == ConnectionState.Phase.CONNECTED) {
            idx = StatusSpriteProvider.indexForStatus(state.getStatus());
        } else if (phase == ConnectionState.Phase.AUTHORIZING
                || phase == ConnectionState.Phase.OPENING_SESSION
                || phase == ConnectionState.Phase.RETRY_SCHEDULED
                || phase == ConnectionState.Phase.WAITING_NETWORK) {
            android.graphics.Bitmap connecting = android.graphics.BitmapFactory.decodeResource(
                    getResources(), R.drawable.ic_status_connecting);
            if (connecting != null) {
                PixelArt.setPixelIcon(ownStatusIcon, connecting, iconSize);
                ownStatusIcon.setContentDescription(getString(R.string.connect_reconnecting));
                idx = -1;
            } else {
                idx = StatusSpriteProvider.indexForStatus("Away");
            }
        } else {
            idx = StatusSpriteProvider.indexForStatus("Offline");
        }
        if (idx >= 0) {
            android.graphics.Bitmap bm = StatusSpriteProvider.getIcon(this, idx);
            if (bm != null) {
                PixelArt.setPixelIcon(ownStatusIcon, bm, iconSize);
            } else {
                ownStatusIcon.setImageResource(android.R.drawable.presence_online);
            }
        }
        android.graphics.Bitmap extended = XStatusSpriteProvider.getIconForName(this, state.getXStatus());
        if (extended != null) {
            ownXStatusIcon.clearColorFilter();
            PixelArt.setPixelIcon(ownXStatusIcon, extended, iconSize);
        } else {
            ownXStatusIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            ownXStatusIcon.setImageResource(R.drawable.ic_xstatus_none);
            ownXStatusIcon.setColorFilter(getHeaderContentColor());
        }
        ownXStatusIcon.setContentDescription(getString(R.string.contact_change_xstatus, org.jimm.android.ui.UiStatusLabels.extended(this, state.getXStatus())));
    }

    private void showExtendedStatusMenu() {
        List<String> rows = java.util.Arrays.asList(XStatusSpriteProvider.getItems());
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_extended_status)
                .setAdapter(new StatusTextListAdapter(this, rows, true), (dialog, which) ->
                        OwnXStatusDialog.select(this, rows.get(which), () -> {
                            updateOwnStatusIcon();
                            pushOwnStatus(true);
                        }))
                .show();
    }

    private void showStatusMenu() {
        List<String> rows = java.util.Arrays.asList(OwnStatusMenu.ITEMS);
        StatusTextListAdapter adapter = new StatusTextListAdapter(this, rows);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_select_status)
                .setAdapter(adapter, (d, which) -> {
                    String chosen = rows.get(which);
                    if (OwnStatusMenu.isSeparator(chosen)) {
                        return;
                    }
                    if (OwnStatusMenu.HIDE_FROM_EVERYONE.equals(chosen)) {
                        runGatewayAction(() -> IcqGateway.get(this).changePrivateStatus(SsiPrivacy.Mode.NOBODY.label()),
                                org.jimm.android.ui.UiStatusLabels.privacy(this, SsiPrivacy.Mode.NOBODY), getString(R.string.list_update_failed));
                        return;
                    }
                    boolean shouldSync = OwnStatusMenu.applySelection(this, chosen);
                    updateOwnStatusIcon();
                    if (shouldSync) {
                        pushOwnStatus(false);
                    }
                })
                .show();
    }

    private void pushOwnStatus(boolean verifyStatus) {
        new Thread(() -> {
            try {
                IcqGateway gateway = IcqGateway.get(this);
                if (gateway.isConnected()) {
                    gateway.refreshStatus(result -> runOnUiThread(() -> {
                        if (!isFinishing() && (result == IcqGateway.CommandResult.SENT
                                || result == IcqGateway.CommandResult.CONFIRMED
                                || result == IcqGateway.CommandResult.REJECTED)) toast(result.text(this));
                    }), verifyStatus);
                }
            } catch (Exception ex) {
                AppLogger.logError("STATUS", "Failed to send status change", ex);
                runOnUiThread(() -> toast(getString(R.string.status_sync_error, UiErrors.describe(this, ex))));
            }
        }, "status-update").start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        IcqGateway.observeUi(this, uin -> scheduleContactRefresh(), uin -> {
            scheduleContactRefresh();
            if (uin.isEmpty()) {
                updateOwnStatusIcon();
                requestOwnNickname();
            }
        });
        ConnectionState.observe(connectionChanged);
        refreshContacts();
        updateOwnStatusIcon();
        requestOwnNickname();
        blinkHandler.removeCallbacks(blinkRunnable);
        blinkHandler.post(blinkRunnable);
    }

    private void requestOwnNickname() {
        AppState state = AppState.get(this);
        String uin = state.getCurrentUin();
        if (!state.isConnected() || uin.isEmpty() || uin.equals(requestedNicknameFor)) return;
        requestedNicknameFor = uin;
        new Thread(() -> {
            try {
                IcqGateway.get(this).requestOwnProfile((profile, error) -> runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) updateOwnStatusIcon();
                }));
            } catch (java.io.IOException ex) {
                AppLogger.logWarn("INFO", "Could not load own nickname", ex);
            }
        }, "contact-list-nickname").start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        IcqGateway.removeUiObserver(this);
        ConnectionState.remove(connectionChanged);
        blinkHandler.removeCallbacks(blinkRunnable);
        blinkHandler.removeCallbacks(refreshAfterEvent);
        refreshPending = false;
    }

    private void refreshContacts() {
        AppState state = AppState.get(this);
        List<Contact> contacts = state.getContacts();
        applyContactSorting(state, contacts);
        SharedPreferences prefs = preferences();
        boolean hideOffline = prefs.getBoolean(HIDE_OFFLINE, false);
        boolean showGroups = prefs.getBoolean(SHOW_GROUPS, false);
        offlineToggle.setImageResource(hideOffline ? R.drawable.ic_contacts_offline_hidden
                : R.drawable.ic_contacts_offline_visible);
        offlineToggle.setContentDescription(hideOffline ? getString(R.string.contact_show_offline) : getString(R.string.contact_hide_offline));
        groupsToggle.setImageResource(showGroups ? R.drawable.ic_contact_groups_enabled
                : R.drawable.ic_contact_groups_disabled);
        groupsToggle.setContentDescription(showGroups ? getString(R.string.contact_hide_groups) : getString(R.string.contact_show_groups));

        String query = contactQuery.trim().toLowerCase(java.util.Locale.ROOT);
        boolean filtering = !query.isEmpty();
        List<Contact> visible = new ArrayList<>();
        int online = 0;
        var knownGroups = new java.util.HashSet<Integer>();
        for (ContactGroup group : state.getContactGroups()) knownGroups.add(group.id());
        var totals = new java.util.HashMap<Integer, Integer>();
        var onlineCounts = new java.util.HashMap<Integer, Integer>();
        for (Contact contact : contacts) {
            String presence = contact.getStatus();
            boolean isOnline = presence != null && !"Offline".equalsIgnoreCase(presence)
                    && !"Unknown".equalsIgnoreCase(presence);
            int groupId = contact.getServerItemId() > 0 && knownGroups.contains(contact.getServerGroupId())
                    ? contact.getServerGroupId() : 0;
            totals.merge(groupId, 1, Integer::sum);
            if (isOnline) onlineCounts.merge(groupId, 1, Integer::sum);
            if (isOnline) online++;
            if ((isOnline || !hideOffline || IcqGateway.get(this).typingPresenceActive(contact.getUin())) && (!filtering || contact.getUin().contains(query)
                    || safe(contact.getName()).toLowerCase(java.util.Locale.ROOT).contains(query))) {
                visible.add(contact);
            }
        }

        int found = visible.size();
        List<Object> rows = new ArrayList<>();
        if (showGroups) {
            for (ContactGroup group : state.getContactGroups()) {
                List<Contact> members = new ArrayList<>();
                for (Contact contact : visible) {
                    if (contact.getServerItemId() > 0 && contact.getServerGroupId() == group.id()) {
                        members.add(contact);
                    }
                }
                if (filtering && members.isEmpty()) continue;
                boolean collapsed = !filtering && prefs.getBoolean(collapseKey(group.id()), false);
                rows.add(new GroupRow(group.id(), group.name(), collapsed, onlineCounts.getOrDefault(group.id(), 0), totals.getOrDefault(group.id(), 0),
                        androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
                                .getBoolean("ui_group_counters", true)));
                if (!collapsed) rows.addAll(members);
                visible.removeAll(members);
            }
            if (!visible.isEmpty() || (!filtering && totals.getOrDefault(0, 0) > 0)) {
                boolean collapsed = !filtering && prefs.getBoolean(collapseKey(0), false);
                rows.add(new GroupRow(0, getString(R.string.contact_ungrouped), collapsed, onlineCounts.getOrDefault(0, 0), totals.getOrDefault(0, 0),
                        androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
                                .getBoolean("ui_group_counters", true)));
                if (!collapsed) rows.addAll(visible);
            }
        } else {
            rows.addAll(visible);
        }
        if (rows.isEmpty()) {
            if (filtering) rows.add(getString(R.string.contact_no_matches));
            else rows.add(hideOffline && !contacts.isEmpty() ? getString(R.string.contact_no_online) : getString(R.string.contact_none_loaded));
        }
        if (contactListAdapter == null) {
            contactListAdapter = new ContactListAdapter(this);
            contactListAdapter.setBlinkOn(blinkOn);
            list.setAdapter(contactListAdapter);
        }
        contactListAdapter.refreshUnread();
        contactListAdapter.setRows(rows, list);
        String count = getString(R.string.contact_online_count, online, contacts.size());
        var phase = ConnectionState.phase();
        var sync = ConnectionState.contactSync();
        String notice = phase == ConnectionState.Phase.CONNECTED
                ? (sync == ConnectionState.ContactSync.READY ? "" : sync.text(this)) : phase.text(this);
        if (filtering) count += "  ·  " + getString(R.string.contact_matches, found);
        status.setText(notice.isEmpty() ? count : count + "  ·  " + notice);
        updateOwnStatusIcon();
    }

    private void applyContactSorting(AppState state, List<Contact> values) {
        android.content.SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        String mode = prefs.getString("ui_sort", "last_message");
        String direction = prefs.getString("ui_sort_direction", "desc");
        final int sign = "asc".equals(direction) ? 1 : -1;
        Comparator<Contact> comparator;
        if ("name".equals(mode)) {
            comparator = (a, b) -> sign * safe(a.getName()).compareToIgnoreCase(safe(b.getName()));
        } else if ("status".equals(mode)) {
            comparator = (a, b) -> sign * Integer.compare(
                    org.jimm.android.ui.StatusSpriteProvider.indexForStatus(a.getStatus()),
                    org.jimm.android.ui.StatusSpriteProvider.indexForStatus(b.getStatus()));
        } else {
            var timestamps = state.getLastMessageTimestamps();
            comparator = (a, b) -> {
                long ta = timestamps.getOrDefault(a.getUin(), 0L);
                long tb = timestamps.getOrDefault(b.getUin(), 0L);
                boolean aHasHistory = ta > 0L;
                boolean bHasHistory = tb > 0L;
                if (aHasHistory != bHasHistory) {
                    return aHasHistory ? -1 : 1;
                }
                int primary = sign * Long.compare(ta, tb);
                if (primary != 0) {
                    return primary;
                }
                return sign * safe(a.getName()).compareToIgnoreCase(safe(b.getName()));
            };
        }
        Collections.sort(values, comparator);
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private int getHeaderContentColor() {
        android.util.TypedValue typedValue = new android.util.TypedValue();
        getTheme().resolveAttribute(R.attr.headerContentColor, typedValue, true);
        return typedValue.data;
    }

    private void showGroupContextMenu(GroupRow group) {
        List<MenuEntry> entries = java.util.Arrays.asList(
                new MenuEntry(getString(R.string.ui_rename_group), 0, R.drawable.ic_contact_edit),
                new MenuEntry(getString(R.string.label_delete_group), 0, R.drawable.ic_contact_delete));
        new MaterialAlertDialogBuilder(this)
                .setTitle(group.name())
                .setAdapter(new MenuEntryAdapter(this, entries, true), (dialog, which) -> {
                    if (which == 0) {
                        showRenameGroup(group);
                    } else {
                        showDeleteGroup(group);
                    }
                })
                .show();
    }

    private void showRenameGroup(GroupRow group) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(group.name());
        input.selectAll();
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_rename_group)
                .setView(org.jimm.android.ui.FormFields.dialogContent(input))
                .setPositiveButton(R.string.ui_save, (dialog, which) -> {
                    String name = input.getText().toString();
                    runGatewayAction(() -> IcqGateway.get(this).renameContactGroup(group.groupId(), name),
                            getString(R.string.group_renamed), getString(R.string.group_rename_failed));
                })
                .setNegativeButton(R.string.ui_cancel, null)
                .show();
    }

    private void showDeleteGroup(GroupRow group) {
        AppState state = AppState.get(this);
        boolean hasMembers = state.getContacts().stream().anyMatch(
                contact -> contact.getServerItemId() > 0 && contact.getServerGroupId() == group.groupId());
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.contact_delete_confirm, group.name()))
                .setNegativeButton(R.string.ui_cancel, null);
        if (!hasMembers) {
            dialog.setPositiveButton(R.string.ui_delete, (d, which) -> deleteGroup(group.groupId(), 0)).show();
            return;
        }

        List<ContactGroup> destinations = state.getContactGroups();
        destinations.removeIf(candidate -> candidate.id() == group.groupId());
        if (destinations.isEmpty()) {
            dialog.setMessage(R.string.ui_add_another_group_and_move_this_group_s_contacts_there_before_deleting_it)
                    .setPositiveButton(R.string.ui_ok, null)
                    .show();
            return;
        }
        String[] names = destinations.stream().map(ContactGroup::name).toArray(String[]::new);
        AlertDialog picker = dialog.setTitle(getString(R.string.group_move_before_delete, group.name()))
                .setSingleChoiceItems(names, -1, null)
                .setPositiveButton(R.string.ui_move_and_delete, (d, which) -> {
                    int selection = ((AlertDialog) d).getListView().getCheckedItemPosition();
                    if (selection >= 0) deleteGroup(group.groupId(), destinations.get(selection).id());
                })
                .create();
        picker.setOnShowListener(ignored -> {
            View button = picker.getButton(AlertDialog.BUTTON_POSITIVE);
            button.setEnabled(false);
            picker.getListView().setOnItemClickListener((parent, view, position, id) -> button.setEnabled(true));
        });
        picker.show();
    }

    private void deleteGroup(int groupId, int destinationId) {
        runGatewayAction(() -> {
            IcqGateway.get(this).deleteContactGroup(groupId, destinationId);
            preferences().edit().remove(collapseKey(groupId)).apply();
        }, getString(R.string.group_deleted), getString(R.string.group_delete_failed));
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private void runGatewayAction(GatewayAction action, String successText, String failurePrefix) {

        new Thread(() -> {
            try {
                action.run();
                runOnUiThread(() -> {
                    refreshContacts();
                    toast(successText);
                });
            } catch (Exception ex) {
                AppLogger.logError("ROSTER", failurePrefix, ex);
                runOnUiThread(() -> {
                    refreshContacts();
                    toast(failurePrefix + ": " + UiErrors.describe(this, ex));
                });
            }
        }, "contact-action").start();
    }

    private interface GatewayAction {
        void run() throws Exception;
    }
}
