package org.jimm.android;

import org.jimm.android.ui.MenuEntryAdapter;
import org.jimm.android.model.MenuEntry;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.os.Bundle;
import android.widget.Button;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.Contact;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.jimm.android.ui.PixelArt;
import org.jimm.android.ui.StatusSpriteProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class SearchActivity extends AppCompatActivity {
    private static final class SearchResult {
        final String title;
        final String uin;
        final String displayName;
        final String status;
        final String nick;
        final String realName;
        final String email;
        final boolean requiresAuthorization;
        final boolean canAdd;

        SearchResult(String title, String uin, String displayName, String status,
                     String nick, String realName, String email,
                     boolean requiresAuthorization, boolean canAdd) {
            this.title = title;
            this.uin = uin;
            this.displayName = displayName;
            this.status = status;
            this.nick = nick;
            this.realName = realName;
            this.email = email;
            this.requiresAuthorization = requiresAuthorization;
            this.canAdd = canAdd;
        }
    }

    private List<SearchResult> currentResults = new ArrayList<>();
    private TextView statusView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_list_screen);

        TextView title = findViewById(R.id.screenTitle);
        TextView status = findViewById(R.id.screenStatus);
        ListView list = findViewById(R.id.screenList);
        ImageButton backButton = findViewById(R.id.screenBackButton);
        statusView = status;

        title.setText(R.string.ui_search_users);
        backButton.setOnClickListener(v -> finish());

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        EditText input = new EditText(this);
        input.setHint(R.string.search_query_hint);
        input.setSingleLine(true);
        header.addView(input);
        Spinner gender = addFilter(header, R.string.label_gender,
                R.string.search_any, R.string.label_female, R.string.label_male);
        LinearLayout ages = new LinearLayout(this);
        EditText minimumAge = ageField(ages, R.string.search_age_from);
        EditText maximumAge = ageField(ages, R.string.search_age_to);
        header.addView(ages);
        int[] maritalCodes = {0, 10, 11, 12, 20, 30, 31, 40};
        Spinner marital = addFilter(header, R.string.search_marital,
                R.string.search_any, R.string.label_single, R.string.label_in_a_long_term_relationship,
                R.string.label_engaged, R.string.label_married, R.string.label_divorced,
                R.string.label_separated, R.string.label_widowed);
        Button search = new Button(this);
        search.setText(R.string.ui_search);
        header.addView(search);
        list.addHeaderView(header, null, false);

        currentResults.add(buildMessageRow(getString(R.string.ui_no_results)));
        applyResults(list);

        list.setOnItemClickListener((p, v, pos, id) -> {
            int index = pos - list.getHeaderViewsCount();
            if (index < 0 || index >= currentResults.size()) {
                return;
            }
            SearchResult selected = currentResults.get(index);
            if (selected.uin.isEmpty()) {
                return;
            }
            onSearchResultClick(selected);
        });
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            int index = pos - list.getHeaderViewsCount();
            if (index < 0 || index >= currentResults.size()) {
                return false;
            }
            SearchResult selected = currentResults.get(index);
            if (selected.uin.isEmpty()) {
                return false;
            }
            showResultContextMenu(selected);
            return true;
        });

        search.setOnClickListener(v -> {
            String q = input.getText().toString().trim();
            int from = readAge(minimumAge);
            int to = readAge(maximumAge);
            if (from < 0 || to < 0 || (to > 0 && from > to)) {
                status.setText(R.string.search_age_invalid);
                return;
            }
            var filters = new IcqGateway.SearchFilters(gender.getSelectedItemPosition(), from, to,
                    maritalCodes[marital.getSelectedItemPosition()]);
            if (q.isEmpty() && filters.isEmpty()) {
                currentResults = new ArrayList<>();
                currentResults.add(buildMessageRow(getString(R.string.ui_no_results)));
                applyResults(list);
                status.setText(R.string.search_enter_query_or_filter);
                return;
            }

            IcqGateway gateway = IcqGateway.get(this);
            if (!gateway.isConnected()) {
                currentResults = new ArrayList<>();
                currentResults.add(buildMessageRow(getString(R.string.search_not_connected)));
                applyResults(list);
                status.setText(R.string.ui_connect_first);
                return;
            }

            search.setEnabled(false);
            status.setText(R.string.ui_searching_server);
            new Thread(() -> {
                try {
                    gateway.searchUsers(q, filters, (results, error) -> runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        search.setEnabled(true);
                        List<SearchResult> mapped = new ArrayList<>();
                        if (error != null && !error.isEmpty()) {
                            String friendly = normalizeSearchError(error);
                            mapped.add(buildMessageRow(getString(R.string.search_failed, UiErrors.describe(this, friendly))));
                            status.setText(UiErrors.describe(this, friendly));
                        } else if (results.isEmpty()) {
                            mapped.add(buildMessageRow(getString(R.string.search_no_users)));
                            status.setText(R.string.ui_no_results);
                        } else {
                            AppState state = AppState.get(this);
                            for (IcqGateway.SearchResult result : results) {
                                Contact existing = state.findContact(result.getUin());
                                String preferredName = pickDisplayName(result);
                                String titleText = Contact.labelWithUin(result.getUin(), preferredName);
                                mapped.add(new SearchResult(
                                        titleText,
                                        result.getUin(),
                                        preferredName,
                                        normalizeSearchStatus(result.getStatus()),
                                        safe(result.getNick()),
                                        safe(result.getName()),
                                        safe(result.getEmail()),
                                        result.isRequiresAuthorization(),
                                        existing == null || existing.getServerItemId() == 0));
                            }
                            status.setText(getString(R.string.search_found_total, results.size()));
                        }
                        currentResults = mapped;
                        applyResults(list);
                    }));
                } catch (Exception ex) {
                    AppLogger.logError("SEARCH", "Server search failed", ex);
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        search.setEnabled(true);
                        String friendly = normalizeSearchError(ex.getMessage());
                        currentResults = new ArrayList<>();
                        currentResults.add(buildMessageRow(getString(R.string.search_failed, UiErrors.describe(this, friendly))));
                        applyResults(list);
                        status.setText(UiErrors.describe(this, friendly));
                    });
                }
            }, "search-users").start();
        });

    }

    private Spinner addFilter(LinearLayout parent, int label, int... options) {
        TextView title = new TextView(this);
        title.setText(label);
        Spinner spinner = new Spinner(this);
        spinner.setId(View.generateViewId());
        title.setLabelFor(spinner.getId());
        String[] names = java.util.Arrays.stream(options).mapToObj(this::getString).toArray(String[]::new);
        var adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setMinimumHeight(Math.round(48 * getResources().getDisplayMetrics().density));
        parent.addView(title);
        parent.addView(spinner);
        return spinner;
    }

    private EditText ageField(LinearLayout parent, int hint) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(3)});
        parent.addView(field, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        return field;
    }

    private static int readAge(EditText field) {
        String value = field.getText().toString().trim();
        if (value.isEmpty()) return 0;
        try {
            int age = Integer.parseInt(value);
            return age >= 1 && age <= 150 ? age : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private void applyResults(ListView list) {
        list.setAdapter(new SearchResultAdapter());
    }

    private void onSearchResultClick(SearchResult selected) {
        if (!selected.canAdd) {
            statusView.setText(R.string.ui_user_already_in_contact_list);
            return;
        }
        showAddContactDialog(selected.uin, selected.displayName, selected.status, selected.requiresAuthorization);
    }

    private void showResultContextMenu(SearchResult selected) {
        List<MenuEntry> actions = new ArrayList<>();
        if (selected.canAdd) {
            actions.add(new MenuEntry(getString(R.string.ui_add), 0, R.drawable.ic_plus));
        }
        actions.add(new MenuEntry(getString(R.string.ui_user_details), 0, R.drawable.ic_menu_user_profile));
        new MaterialAlertDialogBuilder(this)
                .setTitle(selected.title)
                .setAdapter(new MenuEntryAdapter(this, actions, true), (dialog, which) -> {
                    if (selected.canAdd && which == 0) {
                        showAddContactDialog(selected.uin, selected.displayName, selected.status, selected.requiresAuthorization);
                    } else {
                        lookupUserDetails(selected);
                    }
                })
                .show();
    }

    private void showAddContactDialog(String uin, String suggestedName, String statusText, boolean requiresAuthorization) {
        EditText nameInput = new EditText(this);
        nameInput.setHint(R.string.ui_display_name);
        String defaultName = (suggestedName != null && !suggestedName.trim().isEmpty()) ? suggestedName.trim() : uin;
        nameInput.setText(defaultName);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_add_contact)
                .setView(org.jimm.android.ui.FormFields.dialogContent(nameInput))
                .setPositiveButton(R.string.ui_add, (d, w) -> {
                    String name = nameInput.getText().toString().trim();
                    if (name.isEmpty()) {
                        name = defaultName;
                    }
                    final String finalName = name;
                    Contact contact = new Contact(uin, name, statusText, !requiresAuthorization);
                    statusView.setText(R.string.ui_adding_to_roster);

                    new Thread(() -> {
                        try {
                            IcqGateway gateway = IcqGateway.get(this);
                            gateway.addContactToServer(contact, requiresAuthorization);
                            runOnUiThread(() -> statusView.setText(getString(R.string.search_added_contact, finalName)));
                        } catch (Exception ex) {
                            AppLogger.logError("ROSTER", "Failed to add contact to server: " + uin, ex);
                            runOnUiThread(() -> statusView.setText(getString(R.string.search_add_error, UiErrors.describe(this, ex))));
                        }
                    }, "add-contact").start();
                })
                .setNegativeButton(R.string.ui_cancel, null)
                .show();
    }

    private void lookupUserDetails(SearchResult selected) {
        startActivity(UserInfoActivity.intentForSearch(this, selected.uin, selected.displayName,
                selected.nick, selected.realName, selected.email, selected.status,
                selected.requiresAuthorization));
    }

    private static SearchResult buildMessageRow(String message) {
        return new SearchResult(message, "", "", "Offline", "", "", "", false, false);
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static String normalizeSearchStatus(String raw) {
        if (raw == null) {
            return "Offline";
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return "Offline";
        }
        String lower = s.toLowerCase(Locale.US);
        if (lower.contains("offline") || lower.contains("\u043d\u0435 \u0432 \u0441\u0435\u0442\u0438") || lower.contains("\u043e\u0444\u0444")) return "Offline";
        if (lower.contains("invisible") || lower.contains("\u043d\u0435\u0432\u0438\u0434")) return "Invisible";
        if (lower.contains("disturb") || lower.contains("dnd") || lower.contains("\u043d\u0435 \u0431\u0435\u0441\u043f\u043e\u043a\u043e\u0438\u0442\u044c")) return "Do not disturb";
        if (lower.contains("occupied") || lower.contains("\u0437\u0430\u043d\u044f\u0442")) return "Occupied";
        if (lower.contains("not available") || lower.contains("\u043d\u0435\u0434\u043e\u0441\u0442\u0443\u043f")) return "Not available";
        if (lower.contains("free for chat") || lower.contains("chat") || lower.contains("\u0433\u043e\u0442\u043e\u0432")) return "Free for chat";
        if (lower.contains("away") || lower.contains("\u043e\u0442\u043e\u0448")) return "Away";
        if (lower.contains("angry") || lower.contains("\u0437\u043b\u043e\u0439")) return "Angry";
        if (lower.contains("depression") || lower.contains("\u0434\u0435\u043f\u0440\u0435\u0441\u0441")) return "Depression";
        if (lower.contains("home") || lower.contains("\u0434\u043e\u043c\u0430")) return "At home";
        if (lower.contains("work") || lower.contains("\u0440\u0430\u0431\u043e\u0442")) return "At work";
        if (lower.contains("eat") || lower.contains("\u043a\u0443\u0448\u0430") || lower.contains("lunch")) return "Eating";
        if (lower.equals("unknown")) return "Unknown";
        if (lower.contains("online") || lower.contains("\u0432 \u0441\u0435\u0442\u0438") || lower.contains("\u043e\u043d\u043b\u0430\u0439\u043d")) return "Online";
        return "Offline";
    }

    private static String pickDisplayName(IcqGateway.SearchResult result) {
        String nick = result.getNick() == null ? "" : result.getNick().trim();
        if (!nick.isEmpty()) {
            return nick;
        }
        String name = result.getName() == null ? "" : result.getName().trim();
        if (!name.isEmpty()) {
            return name;
        }
        return result.getUin();
    }

    private final class SearchResultAdapter extends BaseAdapter {
        private final LayoutInflater inflater = LayoutInflater.from(SearchActivity.this);

        @Override
        public int getCount() {
            return currentResults.size();
        }

        @Override
        public Object getItem(int position) {
            return currentResults.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView;
            if (view == null) {
                view = inflater.inflate(R.layout.menu_list_item, parent, false);
            }
            SearchResult item = currentResults.get(position);
            TextView text = view.findViewById(R.id.menuItemText);
            ImageView icon = view.findViewById(R.id.menuItemIcon);
            text.setText(item.title);
            if (item.uin.isEmpty() || "Unknown".equals(item.status)) {
                icon.setImageResource(android.R.color.transparent);
            } else {
                android.graphics.Bitmap bm = StatusSpriteProvider.getIcon(
                        SearchActivity.this,
                        StatusSpriteProvider.indexForStatus(normalizeSearchStatus(item.status)));
                if (bm != null) {
                    PixelArt.setPixelIcon(icon, bm);
                } else {
                    icon.setImageResource(android.R.color.transparent);
                }
            }
            return view;
        }
    }

    private static String normalizeSearchError(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "Network error";
        }
        String s = raw.trim();
        String lower = s.toLowerCase();
        if (lower.contains("broken pipe") || lower.contains("socket") || lower.contains("connection")) {
            return "Connection lost. Reconnect and try again.";
        }
        return s;
    }
}
