package org.jimm.android;

import org.jimm.android.ui.MenuEntryAdapter;
import org.jimm.android.model.MenuEntry;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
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
    private ArrayAdapter<String> adapter;
    private List<FileTransfers.Row> rows = new ArrayList<>();
    private final Runnable changed = this::refresh;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_list_screen);
        peerFilter = getIntent().getStringExtra(EXTRA_PEER);
        ((TextView) findViewById(R.id.screenTitle)).setText(
                peerFilter == null ? R.string.transfer_title : R.string.dialog_files);
        empty = findViewById(R.id.screenEmpty);
        empty.setText(peerFilter == null ? R.string.transfer_empty : R.string.dialog_files_empty);
        findViewById(R.id.screenBackButton).setOnClickListener(v -> finish());
        list = findViewById(R.id.screenList);
        status = findViewById(R.id.screenStatus);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
        adapter.setNotifyOnChange(false);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> showActions(rows.get(position)));
    }

    @Override protected void onStart() {
        super.onStart();
        FileTransfers.observe(changed);
        refresh();
    }

    @Override protected void onStop() {
        FileTransfers.remove(changed);
        super.onStop();
    }

    private String account() {
        return PreferenceManager.getDefaultSharedPreferences(this).getString("acc_uin", "").trim();
    }

    private void refresh() {
        rows = FileTransfers.rowsFor(account());
        if (peerFilter != null) rows.removeIf(row -> !peerFilter.equals(row.peer()));
        adapter.clear();
        for (FileTransfers.Row row : rows) {
            Contact contact = AppState.get(this).findContact(row.peer());
            String peer = contact == null ? row.peer() : contact.getName();
            adapter.add(row.name() + "\n" + getString(row.incoming() ? R.string.transfer_from : R.string.transfer_to, peer) + " · " + label(row));
        }
        adapter.notifyDataSetChanged();
        boolean noTransfers = rows.isEmpty();
        empty.setVisibility(noTransfers ? View.VISIBLE : View.GONE);
        list.setVisibility(noTransfers ? View.GONE : View.VISIBLE);
        status.setVisibility(noTransfers ? View.GONE : View.VISIBLE);
        status.setText(getString(R.string.transfer_count, rows.size()));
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

    private void showActions(FileTransfers.Row row) {
        List<MenuEntry> entries = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        entries.add(new MenuEntry(getString(R.string.transfer_open_chat), 0, R.drawable.ic_menu_messages));
        actions.add(() -> startActivity(new Intent(this, ChatActivity.class)
                .putExtra(ChatActivity.EXTRA_CONTACT_UIN, row.peer())));
        if (row.phase() == FileTransfers.Phase.OFFER) {
            entries.add(new MenuEntry(getString(R.string.transfer_accept), 0, R.drawable.ic_contact_allow));
            actions.add(() -> startActivity(ReceiveFileActivity.intent(this, row.id())));
            entries.add(new MenuEntry(getString(R.string.transfer_reject), 0, R.drawable.ic_chat_cancel));
            actions.add(() -> IcqGateway.rejectFileOffer(row.id()));
        } else if (row.phase() != FileTransfers.Phase.FINISHED && row.phase() != FileTransfers.Phase.CANCELLING) {
            entries.add(new MenuEntry(getString(R.string.transfer_cancel), 0, R.drawable.ic_chat_cancel));
            actions.add(() -> FileTransfers.cancel(row.id()));
        }
        if (FileTransfers.canRetry(this, row)) {
            entries.add(new MenuEntry(getString(R.string.transfer_retry), 0, R.drawable.ic_send_file));
            actions.add(() -> FileTransfers.retry(this, row, error -> {
                if (!isFinishing() && !isDestroyed()) {
                    android.widget.Toast.makeText(this, error, android.widget.Toast.LENGTH_LONG).show();
                }
            }));
        }
        new MaterialAlertDialogBuilder(this).setTitle(row.name()).setAdapter(new MenuEntryAdapter(this, entries, true),
                (dialog, index) -> {
                    if (account().equals(row.account())) actions.get(index).run();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }
}
