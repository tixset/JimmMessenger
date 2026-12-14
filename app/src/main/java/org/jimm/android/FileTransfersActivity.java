package org.jimm.android;

import org.jimm.android.ui.MenuEntryAdapter;
import org.jimm.android.model.MenuEntry;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.content.Intent;
import android.widget.Toast;
import android.widget.ImageButton;
import android.os.Bundle;
import android.view.View;
import android.widget.BaseAdapter;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import org.jimm.android.model.Contact;
import org.jimm.android.net.FileTransfers;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;

import java.util.ArrayList;
import java.util.List;

public class FileTransfersActivity extends AppCompatActivity {
    static final String EXTRA_PEER = "peer";
    private String peerFilter;
    private ListView list;
    private TextView status;
    private TextView empty;
    private BaseAdapter adapter;
    private List<FileTransfers.Row> rows = new ArrayList<>();
    private enum GalleryTab { FILES, IMAGES, LINKS }
    private GalleryTab tab = GalleryTab.FILES;
    private record Link(String url, String messageId, long timestamp) {}
    private final List<Link> links = new ArrayList<>();
    private static final int LINK_PAGE_SIZE = 40;
    private org.jimm.android.model.ChatMessage linkCursor;
    private org.jimm.android.model.ChatMessage linkHead;
    private String linksScope;
    private boolean linksHaveMore = true;
    private boolean linksStarted;
    private boolean scrollingLinks;
    private boolean linksChanged;
    private int linkRequest;
    private boolean linksLoading;
    private final java.util.Map<String, Boolean> available = new java.util.HashMap<>();
    private final java.util.Map<String, Boolean> imageTypes = new java.util.HashMap<>();
    private final java.util.Set<String> checkingTypes = new java.util.HashSet<>();
    private final java.util.Set<String> checkingAvailability = new java.util.HashSet<>();
    private final java.util.concurrent.ExecutorService fileChecks = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final java.util.regex.Pattern URL = java.util.regex.Pattern.compile("(?i)https?://[^\\s<>\"`]+");
    private final Runnable changed = this::refresh;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_list_screen);
        peerFilter = getIntent().getStringExtra(EXTRA_PEER);
        ((TextView) findViewById(R.id.screenTitle)).setText(
                peerFilter == null ? R.string.transfer_title : R.string.gallery_title);
        empty = findViewById(R.id.screenEmpty);
        empty.setText(peerFilter == null ? R.string.transfer_empty : R.string.dialog_files_empty);
        findViewById(R.id.screenBackButton).setOnClickListener(v -> finish());
        ImageButton menu = findViewById(R.id.screenMenuButton);
        menu.setImageResource(R.drawable.ic_more_vert);
        menu.setContentDescription(getString(R.string.transfer_options));
        menu.setVisibility(View.VISIBLE);
        menu.setOnClickListener(this::showMenu);
        list = findViewById(R.id.screenList);
        status = findViewById(R.id.screenStatus);
        if (peerFilter != null) addGalleryTabs();
        adapter = new BaseAdapter() {
            @Override public int getCount() { return tab == GalleryTab.LINKS ? links.size() : rows.size(); }
            @Override public Object getItem(int position) { return tab == GalleryTab.LINKS ? links.get(position) : rows.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                View view = recycled != null ? recycled
                        : LayoutInflater.from(FileTransfersActivity.this).inflate(R.layout.item_file_transfer, parent, false);
                ImageView thumbnail = view.findViewById(R.id.fileTransferThumbnail);
                TextView rowStatus = view.findViewById(R.id.fileTransferStatus);
                if (tab == GalleryTab.LINKS) {
                    Link link = links.get(position);
                    ((TextView) view.findViewById(R.id.fileTransferName)).setText(link.url());
                    ((TextView) view.findViewById(R.id.fileTransferStatus)).setText(
                            java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(link.timestamp())));
                    ImageView icon = view.findViewById(R.id.fileTransferIcon);
                    icon.setImageResource(R.drawable.ic_menu_messages);
                    icon.setRotation(0);
                    view.findViewById(R.id.fileTransferProgress).setVisibility(View.GONE);
                    org.jimm.android.ui.AttachmentImages.bind(thumbnail, (FileTransfers.Row) null);
                    return view;
                }
                FileTransfers.Row row = rows.get(position);
                org.jimm.android.ui.AttachmentImages.bind(thumbnail, FileTransfers.completedFile(row) ? row : null);
                Contact contact = AppState.get(FileTransfersActivity.this).findContact(row.peer());
                String peer = contact == null ? row.peer() : contact.getName();
                ((TextView) view.findViewById(R.id.fileTransferName)).setText(row.name());
                String description = getString(row.incoming() ? R.string.transfer_from : R.string.transfer_to, peer)
                        + " · " + label(row);
                rowStatus.setText(description);
                if (FileTransfers.completedFile(row)) checkAvailability(row, rowStatus, description);
                ImageView icon = view.findViewById(R.id.fileTransferIcon);
                icon.setImageResource(R.drawable.ic_send_file);
                icon.setRotation(row.incoming() ? 180f : 0f);
                ProgressBar progress = view.findViewById(R.id.fileTransferProgress);
                if (row.phase() == FileTransfers.Phase.RUNNING && row.total() > 0) {
                    progress.setVisibility(View.VISIBLE);
                    progress.setProgress((int) (row.bytes() * 100L / row.total()));
                } else {
                    progress.setVisibility(View.GONE);
                }
                return view;
            }
        };
        list.setAdapter(adapter);
        status.setOnClickListener(v -> {
            if (tab == GalleryTab.LINKS) loadLinks(false);
        });
        list.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(android.widget.AbsListView view, int state) {
                scrollingLinks = state != SCROLL_STATE_IDLE;
            }

            @Override public void onScroll(android.widget.AbsListView view, int first, int visible, int total) {
                if (scrollingLinks && tab == GalleryTab.LINKS && total > 0 && first + visible >= total - 3) {
                    loadLinks(false);
                }
            }
        });
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (tab == GalleryTab.LINKS) showLinkActions(links.get(position));
            else showActions(rows.get(position));
        });
    }

    @Override protected void onStart() {
        super.onStart();
        FileTransfers.observe(changed);
        available.clear();
        refresh();
        if (tab == GalleryTab.LINKS) enterLinks();
    }

    @Override protected void onResume() {
        super.onResume();
        if (peerFilter == null) return;
        if (tab == GalleryTab.LINKS) enterLinks();
        IcqGateway.observeUi(this, peer -> {
            if (!peerFilter.equals(peer)) return;
            linksChanged = true;
            if (tab == GalleryTab.LINKS) enterLinks();
        }, null);
    }

    @Override protected void onPause() {
        IcqGateway.removeUiObserver(this);
        linksChanged = linksStarted;
        super.onPause();
    }

    @Override protected void onStop() {
        FileTransfers.remove(changed);
        super.onStop();
    }

    @Override protected void onDestroy() {
        fileChecks.shutdownNow();
        super.onDestroy();
    }

    private void checkAvailability(FileTransfers.Row row, TextView label, String description) {
        Boolean exists = available.get(row.id());
        if (exists != null) {
            if (!exists) label.setText(description + " · " + getString(R.string.gallery_file_unavailable));
            return;
        }
        if (!checkingAvailability.add(row.id())) return;
        fileChecks.execute(() -> {
            boolean readable = false;
            try {
                var uri = FileTransfers.openableUri(this, row);
                if (uri != null) {
                    try (var source = getContentResolver().openAssetFileDescriptor(uri, "r")) {
                        readable = source != null;
                    }
                }
            } catch (java.io.IOException | RuntimeException ignored) {
                // Missing documents and revoked grants are both unavailable to the gallery.
            }
            boolean result = readable;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                checkingAvailability.remove(row.id());
                available.put(row.id(), result);
                if (!result && tab != GalleryTab.LINKS) adapter.notifyDataSetChanged();
            });
        });
    }

    private String account() {
        return AccountStore.profile(this);
    }

    private void refresh() {
        rows = FileTransfers.rowsFor(account());
        if (peerFilter != null) rows.removeIf(row -> !peerFilter.equals(row.peer()));
        if (tab == GalleryTab.IMAGES) rows.removeIf(row -> !FileTransfers.completedFile(row)
                || !isGalleryImage(row));
        adapter.notifyDataSetChanged();
        int count = tab == GalleryTab.LINKS ? links.size() : rows.size();
        boolean blank = count == 0;
        empty.setText(tab == GalleryTab.LINKS ? linksLoading ? R.string.gallery_loading
                : linksHaveMore ? R.string.gallery_no_links_this_page : R.string.gallery_no_links
                : tab == GalleryTab.IMAGES ? R.string.gallery_no_images
                : peerFilter == null ? R.string.transfer_empty : R.string.dialog_files_empty);
        empty.setVisibility(blank ? View.VISIBLE : View.GONE);
        list.setVisibility(blank ? View.GONE : View.VISIBLE);
        if (tab == GalleryTab.LINKS) {
            status.setVisibility(linksHaveMore || linksLoading ? View.VISIBLE : View.GONE);
            status.setEnabled(!linksLoading);
            status.setText(linksLoading ? R.string.gallery_loading : R.string.gallery_load_older_links);
        } else {
            status.setVisibility(blank ? View.GONE : View.VISIBLE);
            status.setEnabled(true);
            status.setText(getString(R.string.transfer_count, count));
        }
    }

    private boolean isGalleryImage(FileTransfers.Row row) {
        if (org.jimm.android.ui.AttachmentImages.imageName(row.name())) return true;
        Boolean known = imageTypes.get(row.id());
        if (known != null) return known;
        if (checkingTypes.add(row.id())) {
            fileChecks.execute(() -> {
                boolean image = false;
                try {
                    var uri = FileTransfers.openableUri(this, row);
                    String type = uri == null ? null : getContentResolver().getType(uri);
                    image = type != null && type.startsWith("image/");
                } catch (RuntimeException ignored) {
                    // A missing file with no recognized extension cannot be classified.
                }
                boolean result = image;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    checkingTypes.remove(row.id());
                    imageTypes.put(row.id(), result);
                    if (result && tab == GalleryTab.IMAGES) refresh();
                });
            });
        }
        return false;
    }

    private void addGalleryTabs() {
        var tabs = new com.google.android.material.tabs.TabLayout(this);
        tabs.addTab(tabs.newTab().setText(R.string.gallery_files));
        tabs.addTab(tabs.newTab().setText(R.string.gallery_images));
        tabs.addTab(tabs.newTab().setText(R.string.gallery_links));
        var root = (android.widget.LinearLayout) list.getParent();
        root.addView(tabs, root.indexOfChild(list));
        tabs.addOnTabSelectedListener(new com.google.android.material.tabs.TabLayout.OnTabSelectedListener() {
            @Override public void onTabReselected(com.google.android.material.tabs.TabLayout.Tab selected) {}
            @Override public void onTabUnselected(com.google.android.material.tabs.TabLayout.Tab selected) {}
            @Override public void onTabSelected(com.google.android.material.tabs.TabLayout.Tab selected) {
                tab = GalleryTab.values()[selected.getPosition()];
                findViewById(R.id.screenMenuButton).setVisibility(tab == GalleryTab.FILES ? View.VISIBLE : View.GONE);
                if (tab == GalleryTab.LINKS) enterLinks();
                else refresh();
                list.setSelection(0);
            }
        });
    }

    private void enterLinks() {
        String scope = AppState.get(this).historyScope();
        if (!scope.equals(linksScope)) {
            linkRequest++;
            linksScope = scope;
            links.clear();
            linkCursor = null;
            linkHead = null;
            linksHaveMore = true;
            linksStarted = false;
            linksLoading = false;
        }
        if (!linksStarted) loadLinks(false);
        else if (linksChanged) loadLinks(true);
        else refresh();
    }

    private void loadLinks(boolean newest) {
        if (linksLoading || !newest && !linksHaveMore || isDestroyed()) return;
        AppState state = AppState.get(this);
        String scope = linksScope;
        int request = ++linkRequest;
        var cursor = newest ? linkHead : linkCursor;
        boolean forward = newest && cursor != null;
        linksLoading = true;
        if (newest) linksChanged = false;
        refresh();
        fileChecks.execute(() -> {
            var messages = state.linkCandidates(scope, peerFilter, cursor, forward, LINK_PAGE_SIZE + 1);
            int count = Math.min(LINK_PAGE_SIZE, messages.size());
            var page = new ArrayList<Link>();
            for (int i = 0; i < count; i++) {
                var message = messages.get(forward ? count - 1 - i : i);
                var matcher = URL.matcher(message.getText());
                while (matcher.find()) {
                    String link = matcher.group().replaceFirst("[.,;!:]+$", "");
                    while (link.endsWith(")") && link.chars().filter(c -> c == ')').count()
                            > link.chars().filter(c -> c == '(').count()) {
                        link = link.substring(0, link.length() - 1);
                    }
                    if (android.net.Uri.parse(link).getHost() != null) {
                        page.add(new Link(link, message.getId(), message.getTimestamp()));
                    }
                }
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || request != linkRequest || !scope.equals(state.historyScope())) return;
                int firstVisible = list.getFirstVisiblePosition();
                View firstView = list.getChildAt(0);
                int top = firstView == null ? 0 : firstView.getTop() - list.getPaddingTop();
                int inserted = 0;
                if (forward) {
                    if (count > 0) linkHead = messages.get(count - 1);
                    if (messages.size() > LINK_PAGE_SIZE) linksChanged = true;
                    var existing = new java.util.HashSet<>(links);
                    page.removeIf(existing::contains);
                    links.addAll(0, page);
                    inserted = page.size();
                } else {
                    if (linkHead == null && count > 0) linkHead = messages.get(0);
                    links.addAll(page);
                    linksHaveMore = messages.size() > LINK_PAGE_SIZE;
                    if (count > 0) linkCursor = messages.get(count - 1);
                }
                linksLoading = false;
                linksStarted = true;
                if (tab == GalleryTab.LINKS) {
                    refresh();
                    if (firstView != null) list.setSelectionFromTop(firstVisible + inserted, top);
                    if (linksChanged) loadLinks(true);
                }
            });
        });
    }

    private void showLinkActions(Link link) {
        var entries = java.util.Arrays.asList(new MenuEntry(getString(R.string.gallery_open_link), 0, R.drawable.ic_menu_messages),
                new MenuEntry(getString(R.string.transfer_open_chat), 0, R.drawable.ic_chat_files));
        new MaterialAlertDialogBuilder(this).setTitle(link.url())
                .setAdapter(new MenuEntryAdapter(this, entries, true), (dialog, index) -> {
                    if (index == 1) {
                        startActivity(new Intent(this, ChatActivity.class).putExtra(ChatActivity.EXTRA_CONTACT_UIN, peerFilter)
                                .putExtra(ChatActivity.EXTRA_MESSAGE_ID, link.messageId()));
                    } else {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link.url())));
                        } catch (android.content.ActivityNotFoundException ex) {
                            Toast.makeText(this, R.string.gallery_cannot_open_link, Toast.LENGTH_SHORT).show();
                        }
                    }
                }).show();
    }

    private String label(FileTransfers.Row row) {
        if (row.phase() == FileTransfers.Phase.FINISHED) return UiErrors.describe(this, row.result());
        if (row.phase() == FileTransfers.Phase.RUNNING && row.total() > 0) {
            return phaseLabel(row.phase()) + " · " + row.bytes() * 100L / row.total() + "%";
        }
        return phaseLabel(row.phase());
    }

    private String phaseLabel(FileTransfers.Phase phase) {
        int resource = switch (phase) {
            case OFFER -> R.string.transfer_waiting_decision;
            case QUEUED -> R.string.label_queued;
            case STARTING -> R.string.transfer_starting;
            case RUNNING -> R.string.transfer_running;
            case CANCELLING -> R.string.transfer_cancelling;
            case FINISHED -> R.string.transfer_finished;
        };
        return getString(resource);
    }

    private void showMenu(View anchor) {
        var menu = new androidx.appcompat.widget.PopupMenu(this, anchor, android.view.Gravity.END);
        menu.getMenu().add(R.string.transfer_clear_list).setIcon(R.drawable.ic_contact_delete)
                .setEnabled(rows.stream().anyMatch(row -> row.phase() == FileTransfers.Phase.FINISHED))
                .setOnMenuItemClickListener(item -> {
                    String owner = account();
                    new MaterialAlertDialogBuilder(this).setTitle(R.string.transfer_clear_list)
                            .setMessage(R.string.transfer_clear_finished_prompt)
                            .setPositiveButton(R.string.ui_remove, (dialog, which) -> {
                                if (owner.equals(account())) FileTransfers.clearFinished(owner, peerFilter);
                            }).setNegativeButton(android.R.string.cancel, null).show();
                    return true;
                });
        org.jimm.android.ui.PopupMenuIcons.show(menu, anchor);
    }

    private void openFile(FileTransfers.Row row) {
        new Thread(() -> {
            try {
                var uri = FileTransfers.openableUri(this, row);
                if (uri == null) throw new java.io.FileNotFoundException(row.name());
                var resolver = getContentResolver();
                try (var source = resolver.openAssetFileDescriptor(uri, "r")) {
                    if (source == null) throw new java.io.FileNotFoundException(row.name());
                }
                String mime = resolver.getType(uri);
                if (mime == null) mime = "application/octet-stream";
                var intent = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !row.account().equals(account())) return;
                    try {
                        startActivity(intent);
                    } catch (android.content.ActivityNotFoundException | SecurityException ex) {
                        Toast.makeText(this, R.string.transfer_open_failed, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (java.io.IOException | RuntimeException ex) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && row.account().equals(account())) {
                        Toast.makeText(this, R.string.transfer_open_failed, Toast.LENGTH_LONG).show();
                    }
                });
            }
        }, "open-transfer-file").start();
    }

    private void showInChat(FileTransfers.Row row) {
        AppState state = AppState.get(this);
        String scope = state.historyScope();
        String savedAt = savedLocation(row.result());
        boolean incomingOffer = row.incoming() && savedAt == null && row.source() == null;
        String anchor = (incomingOffer ? "file-offer-" : "file-") + row.id();
        if (row.incoming() && state.findMessage(scope, row.peer(), anchor) == null) {
            // Previous versions used random IDs for file notices. Match the filename and notice type.
            String name = savedAt == null ? row.name() : savedAt;
            int resource = incomingOffer ? R.string.chat_notice_incoming_file : R.string.chat_notice_received_file;
            var messages = state.searchMessages(scope, row.peer(), name, row.created() - 1000, Long.MAX_VALUE, true, 100);
            String en = legacyNotice(resource, name, row.total(), java.util.Locale.ENGLISH);
            String ru = legacyNotice(resource, name, row.total(), java.util.Locale.forLanguageTag("ru"));
            for (var message : messages) {
                if (message.isSystem() && (en.equals(message.getText()) || ru.equals(message.getText()))) {
                    anchor = message.getId();
                    break;
                }
            }
        }
        startActivity(new Intent(this, ChatActivity.class)
                .putExtra(ChatActivity.EXTRA_CONTACT_UIN, row.peer())
                .putExtra(ChatActivity.EXTRA_HISTORY_SCOPE, scope)
                .putExtra(ChatActivity.EXTRA_MESSAGE_ID, anchor));
    }

    private String legacyNotice(int resource, String name, int size, java.util.Locale locale) {
        var config = new android.content.res.Configuration(getResources().getConfiguration());
        config.setLocale(locale);
        return createConfigurationContext(config).getString(resource, name, size);
    }

    private static String savedLocation(String result) {
        if (result.startsWith("Saved to ")) return result.substring("Saved to ".length());
        if (result.startsWith("Received: ")) return result.substring("Received: ".length());
        return null;
    }

    private void showActions(FileTransfers.Row row) {
        List<MenuEntry> entries = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        entries.add(new MenuEntry(getString(R.string.transfer_open_chat), 0, R.drawable.ic_menu_messages));
        actions.add(() -> showInChat(row));
        if (row.source() != null || row.incoming() && savedLocation(row.result()) != null) {
            entries.add(new MenuEntry(getString(R.string.transfer_open_file), 0, R.drawable.ic_chat_files));
            actions.add(() -> openFile(row));
        }
        if (row.phase() == FileTransfers.Phase.OFFER) {
            entries.add(new MenuEntry(getString(R.string.transfer_accept), 0, R.drawable.ic_contact_allow));
            actions.add(() -> startActivity(ReceiveFileActivity.intent(this, row.id())));
            entries.add(new MenuEntry(getString(R.string.transfer_reject), 0, R.drawable.ic_chat_cancel));
            actions.add(() -> IcqGateway.rejectFileOffer(row.id()));
        } else if (row.phase() != FileTransfers.Phase.FINISHED && row.phase() != FileTransfers.Phase.CANCELLING) {
            entries.add(new MenuEntry(getString(R.string.transfer_cancel), 0, R.drawable.ic_chat_cancel));
            actions.add(() -> FileTransfers.cancel(row.id()));
        }
        if (FileTransfers.canRetry(row)) {
            entries.add(new MenuEntry(getString(R.string.transfer_retry), 0, R.drawable.ic_send_file));
            actions.add(() -> FilePreferences.confirmMetered(this, row.total(), () -> FileTransfers.retry(this, row, error -> {
                if (!isFinishing() && !isDestroyed()) {
                    android.widget.Toast.makeText(this, error, android.widget.Toast.LENGTH_LONG).show();
                }
            }), () -> {}));
        }
        entries.add(new MenuEntry(getString(R.string.remove_list_entry), 0, R.drawable.ic_contact_delete));
        actions.add(() -> {
            if (row.phase() == FileTransfers.Phase.FINISHED) {
                FileTransfers.remove(row.account(), row.id());
            } else {
                new MaterialAlertDialogBuilder(this).setTitle(R.string.remove_list_entry)
                        .setMessage(R.string.transfer_remove_active_prompt)
                        .setPositiveButton(R.string.ui_remove, (dialog, which) -> {
                            if (row.account().equals(account())) FileTransfers.remove(row.account(), row.id());
                        }).setNegativeButton(android.R.string.cancel, null).show();
            }
        });
        new MaterialAlertDialogBuilder(this).setTitle(row.name()).setAdapter(new MenuEntryAdapter(this, entries, true),
                (dialog, index) -> {
                    if (account().equals(row.account())) actions.get(index).run();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }
}
