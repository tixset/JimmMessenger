package org.jimm.android;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.ui.PopupMenuIcons;
import org.jimm.android.model.Contact;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.net.IcqGateway.PendingAuthorization;
import org.jimm.android.state.AppState;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class AuthorizationRequestsActivity extends AppCompatActivity {
    private ListView list;
    private TextView status;
    private boolean sending;
    private boolean showingHistory;
    private int historyFilter;
    private final int[] historyFilters = {R.string.auth_filter_all, R.string.auth_decision_accepted, R.string.auth_decision_declined};
    private TextView title;
    private final SharedPreferences.OnSharedPreferenceChangeListener changes =
            (prefs, key) -> refresh();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_list_screen);
        title = findViewById(R.id.screenTitle);
        if (savedInstanceState != null) {
            showingHistory = savedInstanceState.getBoolean("history");
            historyFilter = savedInstanceState.getInt("historyFilter");
        }
        android.widget.ImageButton menu = findViewById(R.id.screenMenuButton);
        menu.setImageResource(R.drawable.ic_more_vert);
        menu.setVisibility(android.view.View.VISIBLE);
        menu.setContentDescription(getString(R.string.ui_authorization_requests_menu));
        menu.setOnClickListener(anchor -> {
            androidx.appcompat.widget.PopupMenu popup = new androidx.appcompat.widget.PopupMenu(this, anchor);
            int switchTitle = showingHistory ? R.string.auth_pending_requests : R.string.auth_decision_history;
            popup.getMenu().add(0, switchTitle, 0, switchTitle)
                    .setIcon(showingHistory ? R.drawable.ic_contact_allow : R.drawable.ic_chat_clock)
                    .setOnMenuItemClickListener(item -> {
                        showingHistory = !showingHistory;
                        refresh();
                        return true;
                    });
            if (showingHistory) {
                popup.getMenu().add(0, R.string.auth_filter_decisions, 0, R.string.auth_filter_decisions).setIcon(R.drawable.ic_menu_search_user)
                        .setOnMenuItemClickListener(item -> {
                            String[] labels = java.util.Arrays.stream(historyFilters).mapToObj(this::getString).toArray(String[]::new);
                            new MaterialAlertDialogBuilder(this).setTitle(R.string.auth_filter_decisions)
                                    .setSingleChoiceItems(labels, historyFilter, (d, index) -> {
                                        historyFilter = index;
                                        d.dismiss();
                                        refresh();
                                    }).show();
                            return true;
                        });
            }
            PopupMenuIcons.show(popup, anchor);
        });
        list = findViewById(R.id.screenList);
        list.setEmptyView(findViewById(R.id.screenEmpty));
        status = findViewById(R.id.screenStatus);
        findViewById(R.id.screenBackButton).setOnClickListener(v -> finish());
    }

    @Override
    protected void onStart() {
        super.onStart();
        IcqGateway.authorizationRequests(this).registerOnSharedPreferenceChangeListener(changes);
        refresh();
    }

    @Override
    protected void onStop() {
        IcqGateway.authorizationRequests(this).unregisterOnSharedPreferenceChangeListener(changes);
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("history", showingHistory);
        state.putInt("historyFilter", historyFilter);
    }

    private void refresh() {
        title.setText(showingHistory ? getString(R.string.auth_decision_history) : getString(R.string.auth_requests_title));
        if (showingHistory) {
            refreshHistory();
            return;
        }
        List<PendingAuthorization> requests = IcqGateway.pendingAuthorizations(this);
        var rows = new ArrayList<AuthorizationRow>();
        for (PendingAuthorization request : requests) {
            rows.add(new AuthorizationRow(displayName(request.uin()), request.reason(), R.drawable.ic_menu_password,
                    com.google.android.material.R.attr.colorOnSurface));
        }
        bindRows(rows);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (!sending) review(requests.get(position));
        });
        showListStatus(requests.size(), R.string.auth_empty_requests, R.string.auth_pending_total);
    }

    private void refreshHistory() {
        var decisions = new ArrayList<>(IcqGateway.authorizationDecisions(this));
        if (historyFilter != 0) decisions.removeIf(decision -> decision.granted() != (historyFilter == 1));
        var rows = new ArrayList<AuthorizationRow>();
        var time = java.text.DateFormat.getDateTimeInstance();
        for (var decision : decisions) {
            String result = getString(decision.granted() ? R.string.auth_decision_accepted : R.string.auth_decision_declined);
            rows.add(new AuthorizationRow(displayName(decision.uin()),
                    result + " · " + time.format(new java.util.Date(decision.timestamp())),
                    decision.granted() ? R.drawable.ic_contact_allow : R.drawable.ic_chat_cancel,
                    decision.granted() ? com.google.android.material.R.attr.colorPrimary
                            : com.google.android.material.R.attr.colorError));
        }
        bindRows(rows);
        list.setOnItemClickListener((parent, view, position, id) -> {
            var decision = decisions.get(position);
            StringBuilder details = new StringBuilder(getString(R.string.auth_response_sent_at,
                    time.format(new java.util.Date(decision.timestamp()))));
            if (!decision.requestReason().isEmpty()) {
                details.append("\n\n").append(getString(R.string.auth_request_reason_label)).append("\n").append(decision.requestReason());
            }
            if (!decision.responseReason().isEmpty()) {
                details.append("\n\n").append(getString(R.string.auth_reply_reason_label)).append("\n").append(decision.responseReason());
            }
            var dialog = new MaterialAlertDialogBuilder(this)
                    .setTitle(displayName(decision.uin()) + " · " + (decision.granted() ? getString(R.string.auth_decision_accepted) : getString(R.string.auth_decision_declined)))
                    .setMessage(details)
                    .setPositiveButton(android.R.string.ok, null);
            if (decision.granted() && IcqGateway.hasGrantedAuthorization(this, decision.uin())) {
                dialog.setNeutralButton(R.string.auth_revoke, (d, which) -> confirmRevoke(decision.uin()));
            }
            dialog.show();
        });
        showListStatus(decisions.size(), historyFilter == 0 ? R.string.auth_empty_decisions : R.string.auth_filter_empty,
                R.string.auth_decision_total);
    }

    private record AuthorizationRow(String title, String subtitle, int icon, int tint) {}

    private String displayName(String uin) {
        Contact contact = AppState.get(this).findContact(uin);
        return Contact.labelWithUin(uin, contact == null ? null : contact.getName());
    }

    private void bindRows(List<AuthorizationRow> rows) {
        list.setAdapter(new ArrayAdapter<AuthorizationRow>(this, R.layout.authorization_list_item, rows) {
            @Override public android.view.View getView(int position, android.view.View recycled, android.view.ViewGroup parent) {
                var view = recycled == null ? getLayoutInflater().inflate(R.layout.authorization_list_item, parent, false) : recycled;
                var row = getItem(position);
                TextView heading = view.findViewById(android.R.id.text1);
                TextView subtitle = view.findViewById(android.R.id.text2);
                android.widget.ImageView icon = view.findViewById(R.id.authorizationRowIcon);
                heading.setText(row.title());
                subtitle.setText(row.subtitle());
                subtitle.setVisibility(row.subtitle().chars().allMatch(Character::isWhitespace) ? android.view.View.GONE : android.view.View.VISIBLE);
                icon.setImageResource(row.icon());
                icon.setColorFilter(com.google.android.material.color.MaterialColors.getColor(view, row.tint()));
                return view;
            }
        });
    }

    private void confirmRevoke(String uin) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.auth_revoke)
                .setMessage(getString(R.string.auth_revoke_confirm, uin))
                .setPositiveButton(R.string.ui_remove, (dialog, which) -> new Thread(() -> {
                    try {
                        IcqGateway.get(this).removeMyselfFromContactList(uin,
                                result -> showRevokeResult(result.text(this)));
                    } catch (IOException ex) {
                        showRevokeResult(getString(R.string.contact_remove_self_error, UiErrors.describe(this, ex)));
                    }
                }, "authorization-remove-self").start())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showRevokeResult(String message) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        });
    }

    private void showListStatus(int count, int emptyMessage, int countMessage) {
        ((TextView) list.getEmptyView()).setText(emptyMessage);
        status.setVisibility(count == 0 ? android.view.View.GONE : android.view.View.VISIBLE);
        status.setText(getString(countMessage, count));
    }

    private void review(PendingAuthorization request) {
        String body = getString(R.string.auth_requested_by, request.uin());
        if (!request.reason().isEmpty()) body += "\n\n" + request.reason();
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.auth_incoming_request)
                .setMessage(body)
                .setPositiveButton(R.string.auth_accept, (d, w) -> respond(request, true, ""))
                .setNeutralButton(R.string.auth_decline, (d, w) -> showDecline(request))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showDecline(PendingAuthorization request) {
        EditText reason = new EditText(this);
        reason.setHint(R.string.auth_reason);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.auth_decline)
                .setView(org.jimm.android.ui.FormFields.dialogContent(reason))
                .setPositiveButton(R.string.auth_send, (dialog, which) ->
                        respond(request, false, reason.getText().toString().trim()))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void respond(PendingAuthorization request, boolean accepted, String reason) {
        sending = true;
        String account = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
                .getString("acc_uin", "").trim();
        status.setText(R.string.auth_sending_response);
        new Thread(() -> {
            String error = null;
            boolean offerToAdd = false;
            try {
                var result = IcqGateway.get(this)
                        .respondToAuthorization(account, request.uin(), request.token(), accepted, reason);
                offerToAdd = accepted && !result.autoAdd();
                if (result.addError() != null) {
                    error = getString(R.string.auth_accepted_add_failed, UiErrors.describe(this, result.addError()));
                }
            } catch (IOException ex) {
                error = getString(R.string.auth_send_error, UiErrors.describe(this, ex));
            }
            String feedback = error;
            boolean showAddPrompt = offerToAdd;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                sending = false;
                refresh();
                if (feedback != null) Toast.makeText(this, feedback, Toast.LENGTH_LONG).show();
                else if (showAddPrompt) {
                    AddRosterContact.offer(this, account, request.uin(), this::refresh);
                }
            });
        }, "authorization-list-reply").start();
    }
}
