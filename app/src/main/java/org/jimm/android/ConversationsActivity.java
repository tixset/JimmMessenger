package org.jimm.android;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.ListView;
import android.widget.ArrayAdapter;
import org.jimm.android.ui.ContactStatusIcons;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.jimm.android.model.ChatMessage;
import org.jimm.android.model.Contact;
import org.jimm.android.model.MenuEntry;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.jimm.android.ui.MenuEntryAdapter;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

public final class ConversationsActivity extends AppCompatActivity {
    private ListView list;
    private AppState state;
    private SharedPreferences pins;
    private SharedPreferences archive;
    private int filter;
    private TextView title;
    public static final String EXTRA_UNREAD = "show_unread";
    private static final int ALL = 0, UNREAD = 1, ARCHIVE = 2;
    private static final int[] FILTERS = {R.string.conversations_title, R.string.conversations_unread, R.string.conversations_archive};

    private record Row(String peer, ChatMessage latest, String draft, int unread) {
        long time() { return latest == null ? 0 : latest.getTimestamp(); }
    }
    private record DisplayRow(String peer, String title, String preview, ContactStatusIcons.Status status, boolean group, int unread) {}

    private boolean blinkOn;
    private final Runnable blink = new Runnable() {
        @Override public void run() {
            if (!active) return;
            blinkOn = !blinkOn;
            for (int i = 0; i < list.getChildCount(); i++) {
                View row = list.getChildAt(i);
                if (row.getTag() instanceof DisplayRow item) {
                    if (item.status().blinking()) {
                        ContactStatusIcons.bindPresence(row.findViewById(R.id.menuItemIcon), item.status(), blinkOn);
                    }
                    bindMuteIcon(row, item.peer());
                }
            }
            list.postDelayed(this, 600);
        }
    };
    private boolean active;
    private final Runnable refreshAfterEvent = () -> {
        if (active) refresh();
    };
    private void bindMuteIcon(View row, String peer) {
        row.findViewById(R.id.conversationMutedIcon).setVisibility(
                ChatNotifications.isMuted(this, peer) ? View.VISIBLE : View.GONE);
    }

    private void scheduleRefresh() {
        if (!active) return;
        list.removeCallbacks(refreshAfterEvent);
        list.postDelayed(refreshAfterEvent, 32);
    }
    private String scope;
    private String account;

    public static boolean isEnabled(android.content.Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getBoolean("ui_show_conversations", true);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!isEnabled(this)) {
            startActivity(new Intent(this, ContactListActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
            return;
        }
        setContentView(R.layout.activity_list_screen);
        title = findViewById(R.id.screenTitle);
        filter = savedInstanceState == null ? (getIntent().getBooleanExtra(EXTRA_UNREAD, false) ? UNREAD : ALL)
                : savedInstanceState.getInt("filter", ALL);
        var menu = (android.widget.ImageButton) findViewById(R.id.screenMenuButton);
        menu.setImageResource(R.drawable.ic_more_vert);
        menu.setContentDescription(getString(R.string.ui_menu));
        menu.setVisibility(View.VISIBLE);
        menu.setOnClickListener(anchor -> {
            var popup = new androidx.appcompat.widget.PopupMenu(this, anchor);
            popup.getMenu().add(0, R.string.message_history_tools, 0, R.string.message_history_tools).setIcon(R.drawable.ic_menu_search_user)
                    .setOnMenuItemClickListener(item -> {
                        startActivity(new Intent(this, MessageSearchActivity.class));
                        return true;
                    });
            popup.getMenu().add(0, R.string.group_create, 0, R.string.group_create)
                    .setIcon(R.drawable.ic_plus)
                    .setOnMenuItemClickListener(item -> {
                        startActivity(new Intent(this, GroupChatActivity.class)
                                .putExtra(GroupChatActivity.EXTRA_CREATE, true));
                        return true;
                    });
            popup.getMenu().add(0, R.string.group_join, 0, R.string.group_join)
                    .setIcon(R.drawable.ic_contact_groups_enabled)
                    .setOnMenuItemClickListener(item -> {
                        GroupChatActivity.showJoinDialog(this);
                        return true;
                    });
            org.jimm.android.ui.PopupMenuIcons.show(popup, anchor);
        });
        var header = (android.widget.LinearLayout) menu.getParent();
        var filterButton = new androidx.appcompat.widget.AppCompatImageButton(this);
        int size = menu.getLayoutParams().width;
        filterButton.setLayoutParams(new android.widget.LinearLayout.LayoutParams(size, size));
        var background = obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackgroundBorderless});
        filterButton.setBackground(background.getDrawable(0));
        background.recycle();
        filterButton.setImageTintList(menu.getImageTintList());
        filterButton.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        filterButton.setImageResource(R.drawable.ic_conversations_filter);
        filterButton.setContentDescription(getString(R.string.conversations_filter));
        header.addView(filterButton, header.indexOfChild(menu));
        filterButton.setOnClickListener(v -> {
            String[] labels = java.util.Arrays.stream(FILTERS).mapToObj(this::getString).toArray(String[]::new);
            new MaterialAlertDialogBuilder(this).setTitle(R.string.conversations_filter)
                    .setSingleChoiceItems(labels, filter, (dialog, index) -> {
                        filter = index;
                        dialog.dismiss();
                        refresh();
                    }).show();
        });
        findViewById(R.id.screenBackButton).setOnClickListener(v -> finish());
        findViewById(R.id.screenStatus).setVisibility(View.GONE);
        TextView empty = findViewById(R.id.screenEmpty);
        empty.setText(R.string.conversations_empty);
        list = findViewById(R.id.screenList);
        list.setEmptyView(empty);
        state = AppState.get(this);
        pins = getSharedPreferences("conversation_pins", MODE_PRIVATE);
        archive = getSharedPreferences("conversation_archive", MODE_PRIVATE);
    }

    @Override protected void onResume() {
        super.onResume();
        if (isFinishing() || !isEnabled(this)) {
            finish();
            return;
        }
        active = true;
        IcqGateway.observeUi(this, peer -> scheduleRefresh(), peer -> scheduleRefresh());
        org.jimm.android.state.ConnectionState.observe(refreshAfterEvent);
        refresh();
        list.post(blink);
    }

    @Override protected void onPause() {
        super.onPause();
        if (!active) return;
        active = false;
        list.removeCallbacks(refreshAfterEvent);
        list.removeCallbacks(blink);
        org.jimm.android.state.ConnectionState.remove(refreshAfterEvent);
        IcqGateway.removeUiObserver(this);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("filter", filter);
    }

    private void refresh() {
        title.setText(FILTERS[filter]);
        ((TextView) list.getEmptyView()).setText(switch (filter) {
            case UNREAD -> R.string.conversations_unread_empty;
            case ARCHIVE -> R.string.conversations_archive_empty;
            default -> R.string.conversations_empty;
        });
        scope = state.historyScope();
        var prefs = PreferenceManager.getDefaultSharedPreferences(this);
        account = prefs.getString("acc_uin", "").trim();
        var latest = new java.util.HashMap<String, ChatMessage>();
        for (ChatMessage message : state.latestConversations()) latest.put(message.getContactUin(), message);
        var drafts = new java.util.HashMap<String, String>();
        String prefix = AccountStore.draftPrefix(this, prefs);
        if (!account.isEmpty()) {
            for (var entry : getSharedPreferences("chat_drafts", MODE_PRIVATE).getAll().entrySet()) {
                if (entry.getKey().startsWith(prefix) && entry.getValue() instanceof String draft && !draft.chars().allMatch(Character::isWhitespace)) {
                    drafts.put(entry.getKey().substring(prefix.length()), draft);
                }
            }
        }
        var counts = state.unreadCounts();
        var peers = new java.util.HashSet<>(latest.keySet());
        var groups = new org.jimm.android.net.GroupChats(this, scope);
        for (String group : groups.groups()) {
            if (!groups.closed(group)) peers.add(group);
        }
        peers.addAll(drafts.keySet());
        var gateway = IcqGateway.get(this);
        if (filter == ALL) {
            for (Contact contact : state.getContacts()) {
                if (gateway.typingPresenceActive(contact.getUin())) peers.add(contact.getUin());
            }
        }
        var rows = new ArrayList<Row>();
        for (String peer : peers) {
            int unread = counts.getOrDefault(peer, 0);
            if (filter == UNREAD ? unread == 0 : isArchived(peer) != (filter == ARCHIVE)) continue;
            rows.add(new Row(peer, latest.get(peer), drafts.get(peer), unread));
        }
        rows.sort(Comparator.comparing((Row row) -> filter != ARCHIVE && !isPinned(row.peer()))
                .thenComparing(Comparator.comparingLong(Row::time).reversed()).thenComparing(Row::peer));
        List<DisplayRow> labels = new ArrayList<>();
        DateFormat time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        for (Row row : rows) {
            String name = displayName(row.peer());
            if (isPinned(row.peer())) name = getString(R.string.conversation_pinned_name, name);
            boolean group = groups.contains(row.peer());
            String preview = row.draft() != null ? getString(R.string.conversation_draft, row.draft())
                    : row.latest() == null ? getString(group ? R.string.conversation_group_empty : R.string.chat_peer_typing)
                    : groups.displayText(this, row.latest());
            String timestamp = row.latest() == null ? "" : time.format(new Date(row.time())) + " · ";
            Contact contact = state.findContact(row.peer());
            labels.add(new DisplayRow(row.peer(), name, timestamp + preview.replaceAll("\\s+", " "),
                    ContactStatusIcons.Status.from(contact, row.unread() > 0,
                            gateway.typingPresenceActive(row.peer())), group, row.unread()));
        }
        int position = list.getFirstVisiblePosition();
        int offset = list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop() - list.getPaddingTop();
        var adapter = new ArrayAdapter<DisplayRow>(this, R.layout.conversation_row, labels) {
            @Override public View getView(int index, View recycled, android.view.ViewGroup parent) {
                View view = recycled == null ? getLayoutInflater().inflate(R.layout.conversation_row, parent, false) : recycled;
                DisplayRow item = getItem(index);
                view.setTag(item);
                ((TextView) view.findViewById(android.R.id.text1)).setText(item.title());
                ((TextView) view.findViewById(android.R.id.text2)).setText(
                        org.jimm.android.ui.ChatSmiles.get(ConversationsActivity.this).render(
                                ConversationsActivity.this, item.preview()));
                ContactStatusIcons.bind(view, item.status(), blinkOn);
                bindMuteIcon(view, item.peer());
                org.jimm.android.ui.UnreadBadge.bind(view.findViewById(R.id.conversationUnreadBadge), item.unread());
                view.findViewById(R.id.conversationGroupIcon).setVisibility(item.group() ? View.VISIBLE : View.GONE);
                return view;
            }
        };
        list.setAdapter(adapter);
        if (!rows.isEmpty()) list.setSelectionFromTop(Math.min(position, rows.size() - 1), offset);
        list.setOnItemClickListener((parent, view, index, id) -> open(rows.get(index).peer()));
        list.setOnItemLongClickListener((parent, view, index, id) -> {
            showActions(rows.get(index).peer());
            return true;
        });
    }

    private boolean isArchived(String peer) {
        return archive.getBoolean(scope + "/" + peer, false);
    }

    private String displayName(String peer) {
        return new org.jimm.android.net.GroupChats(this, scope).label(this, peer);
    }

    private boolean isPinned(String peer) {
        return pins.getBoolean(scope + "/" + peer, false);
    }

    private void open(String peer) {
        startActivity(new Intent(this, ChatActivity.class).putExtra(ChatActivity.EXTRA_CONTACT_UIN, peer));
    }

    private record ConversationAction(MenuEntry entry, Runnable click) {}

    private void showActions(String peer) {
        String shownScope = scope;
        String shownAccount = AccountStore.profile(this);
        boolean pinned = isPinned(peer);
        boolean archived = isArchived(peer);
        var actions = new ArrayList<ConversationAction>();
        actions.add(new ConversationAction(new MenuEntry(getString(R.string.conversation_open), 0,
                R.drawable.ic_menu_messages), () -> open(peer)));
        if (new org.jimm.android.net.GroupChats(this, shownScope).contains(peer)) {
            actions.add(new ConversationAction(new MenuEntry(getString(R.string.group_manage), 0,
                    R.drawable.ic_menu_settings), () -> startActivity(GroupChatActivity.managementIntent(this, peer))));
        }
        actions.add(new ConversationAction(MenuEntry.separator(), null));
        actions.add(new ConversationAction(new MenuEntry(getString(pinned ? R.string.conversation_unpin
                : R.string.conversation_pin), 0, R.drawable.ic_chat_pin), () -> {
            pins.edit().putBoolean(shownScope + "/" + peer, !pinned).apply();
            refresh();
        }));
        actions.add(new ConversationAction(new MenuEntry(ChatNotifications.menuLabel(this, shownAccount, peer),
                0, R.drawable.ic_notification), () -> ChatNotifications.showMuteOptions(this, shownAccount, peer)));
        actions.add(new ConversationAction(new MenuEntry(getString(archived ? R.string.conversation_unarchive
                : R.string.conversation_archive_action), 0, R.drawable.ic_chat_files), () -> {
            if (archived) archive.edit().remove(shownScope + "/" + peer).apply();
            else archive.edit().putBoolean(shownScope + "/" + peer, true).apply();
            refresh();
        }));
        actions.add(new ConversationAction(MenuEntry.separator(), null));
        actions.add(new ConversationAction(new MenuEntry(getString(R.string.conversation_delete), 0,
                R.drawable.ic_contact_delete), () -> confirmDelete(peer, shownScope)));
        var entries = actions.stream().map(ConversationAction::entry).collect(java.util.stream.Collectors.toList());
        new MaterialAlertDialogBuilder(this).setTitle(displayName(peer))
                .setAdapter(new MenuEntryAdapter(this, entries, true), (dialog, position) -> {
                    Runnable action = actions.get(position).click();
                    if (action != null && shownScope.equals(state.historyScope())) action.run();
                }).show();
    }

    private void confirmDelete(String peer, String expectedScope) {
        new MaterialAlertDialogBuilder(this).setTitle(R.string.conversation_delete)
                .setMessage(R.string.ui_delete_all_messages_with_this_contact)
                .setPositiveButton(R.string.ui_delete, (dialog, which) -> {
                    synchronized (state) {
                        if (!expectedScope.equals(state.historyScope())) return;
                        state.clearMessagesFor(peer);
                        state.save(this);
                    }
                    pins.edit().remove(expectedScope + "/" + peer).apply();
                    var archiveEdit = archive.edit();
                    var groupChats = new org.jimm.android.net.GroupChats(this, expectedScope);
                    if (groupChats.contains(peer) && !groupChats.closed(peer)) {
                        archiveEdit.putBoolean(expectedScope + "/" + peer, true);
                    } else {
                        archiveEdit.remove(expectedScope + "/" + peer);
                    }
                    archiveEdit.apply();
                    var prefs = PreferenceManager.getDefaultSharedPreferences(this);
                    getSharedPreferences("chat_drafts", MODE_PRIVATE).edit()
                            .remove(AccountStore.draftPrefix(this, prefs) + peer).apply();
                    IcqGateway.clearMessageNotification(this, peer);
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }
}
