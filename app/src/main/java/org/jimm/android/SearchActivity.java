package org.jimm.android;

import android.os.Bundle;
import android.app.AlertDialog;
import android.widget.Button;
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

        title.setText("Search users");
        backButton.setOnClickListener(v -> finish());

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        EditText input = new EditText(this);
        input.setHint("UIN or nickname");
        Button search = new Button(this);
        search.setText("Search");
        Button addByUin = new Button(this);
        addByUin.setText("Add by entered UIN");
        header.addView(input);
        header.addView(search);
        header.addView(addByUin);
        list.addHeaderView(header, null, false);

        currentResults.add(buildMessageRow("No results"));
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
            if (q.isEmpty()) {
                currentResults = new ArrayList<>();
                currentResults.add(buildMessageRow("No results"));
                applyResults(list);
                status.setText("Enter UIN or nickname");
                return;
            }

            IcqGateway gateway = IcqGateway.get(this);
            if (!gateway.isConnected()) {
                currentResults = new ArrayList<>();
                currentResults.add(buildMessageRow("Search unavailable: not connected"));
                applyResults(list);
                status.setText("Connect first");
                return;
            }

            status.setText("Searching server...");
            new Thread(() -> {
                try {
                    gateway.searchUsers(q, (results, error) -> runOnUiThread(() -> {
                        List<SearchResult> mapped = new ArrayList<>();
                        if (error != null && !error.isEmpty()) {
                            String friendly = normalizeSearchError(error);
                            mapped.add(buildMessageRow("Search failed: " + friendly));
                            status.setText(friendly);
                        } else if (results.isEmpty()) {
                            mapped.add(buildMessageRow("No users found on server"));
                            status.setText("No results");
                        } else {
                            AppState state = AppState.get(this);
                            for (IcqGateway.SearchResult result : results) {
                                Contact existing = state.findContact(result.getUin());
                                String preferredName = pickDisplayName(result);
                                String titleText = preferredName + " (" + result.getUin() + ")";
                                mapped.add(new SearchResult(
                                        titleText,
                                        result.getUin(),
                                        preferredName,
                                        normalizeSearchStatus(result.getStatus()),
                                        safe(result.getNick()),
                                        safe(result.getName()),
                                        safe(result.getEmail()),
                                        result.isRequiresAuthorization(),
                                        existing == null));
                            }
                            status.setText("Found: " + results.size());
                        }
                        currentResults = mapped;
                        applyResults(list);
                    }));
                } catch (Exception ex) {
                    AppLogger.logError("SEARCH", "Server search failed for '" + q + "'", ex);
                    runOnUiThread(() -> {
                        String friendly = normalizeSearchError(ex.getMessage());
                        currentResults = new ArrayList<>();
                        currentResults.add(buildMessageRow("Search failed: " + friendly));
                        applyResults(list);
                        status.setText(friendly);
                    });
                }
            }, "search-users").start();
        });

        addByUin.setOnClickListener(v -> {
            String uin = input.getText().toString().trim();
            if (!uin.matches("\\d{3,15}")) {
                status.setText("Enter numeric UIN (3-15 digits)");
                return;
            }
            showAddContactDialog(uin, null, "Offline", true);
        });
    }

    private void applyResults(ListView list) {
        list.setAdapter(new SearchResultAdapter());
    }

    private void onSearchResultClick(SearchResult selected) {
        if (!selected.canAdd) {
            statusView.setText("User already in contact list");
            return;
        }
        showAddContactDialog(selected.uin, selected.displayName, selected.status, selected.requiresAuthorization);
    }

    private void showResultContextMenu(SearchResult selected) {
        List<String> actions = new ArrayList<>();
        if (selected.canAdd) {
            actions.add("Add");
        }
        actions.add("User info");
        new AlertDialog.Builder(this)
                .setTitle(selected.title)
                .setItems(actions.toArray(new String[0]), (dialog, which) -> {
                    String action = actions.get(which);
                    if ("Add".equals(action)) {
                        showAddContactDialog(selected.uin, selected.displayName, selected.status, selected.requiresAuthorization);
                    } else if ("User info".equals(action)) {
                        lookupUserDetails(selected);
                    }
                })
                .show();
    }

    private void showAddContactDialog(String uin, String suggestedName, String statusText, boolean requiresAuthorization) {
        EditText nameInput = new EditText(this);
        nameInput.setHint("Display name");
        String defaultName = (suggestedName != null && !suggestedName.trim().isEmpty()) ? suggestedName.trim() : ("User " + uin);
        nameInput.setText(defaultName);

        new AlertDialog.Builder(this)
                .setTitle("Add contact")
                .setView(nameInput)
                .setPositiveButton("Add", (d, w) -> {
                    String name = nameInput.getText().toString().trim();
                    if (name.isEmpty()) {
                        name = defaultName;
                    }
                    final String finalName = name;
                    Contact contact = new Contact(uin, name, statusText, !requiresAuthorization);
                    AppState state = AppState.get(this);
                    state.addContact(contact);
                    state.save(this);
                    statusView.setText("Adding to roster...");

                    new Thread(() -> {
                        try {
                            IcqGateway gateway = IcqGateway.get(this);
                            if (gateway.isConnected()) {
                                gateway.addContactToServer(contact, requiresAuthorization);
                            }
                            state.save(this);
                            runOnUiThread(() -> statusView.setText("Added: " + finalName));
                        } catch (Exception ex) {
                            AppLogger.logError("ROSTER", "Failed to add contact to server: " + uin, ex);
                            runOnUiThread(() -> statusView.setText("Added locally, server add failed: " + ex.getMessage()));
                        }
                    }, "add-contact").start();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void lookupUserDetails(SearchResult selected) {
        statusView.setText("Loading user details...");
        new Thread(() -> {
            try {
                IcqGateway gateway = IcqGateway.get(this);
                if (!gateway.isConnected()) {
                    runOnUiThread(() -> showUserDetailsDialog(selected, null));
                    return;
                }
                gateway.requestUserInfo(selected.uin, (result, error) -> runOnUiThread(() -> {
                    if (error != null && !error.isEmpty()) {
                        showUserDetailsDialog(selected, null);
                        return;
                    }
                    showUserDetailsDialog(selected, result);
                }));
            } catch (Exception ex) {
                AppLogger.logError("INFO", "User details lookup failed for " + selected.uin, ex);
                runOnUiThread(() -> showUserDetailsDialog(selected, null));
            }
        }, "search-user-details").start();
    }

    private void showUserDetailsDialog(SearchResult selected, IcqGateway.UserInfo details) {
        StringBuilder message = new StringBuilder();
        message.append("Name: ").append(selected.displayName)
                .append("\nUIN: ").append(selected.uin)
                .append("\nStatus: ").append(selected.status)
                .append("\nAuthorized: ").append(selected.requiresAuthorization ? "no" : "yes");
        if (!selected.nick.isEmpty()) {
            message.append("\nNick: ").append(selected.nick);
        }
        if (!selected.realName.isEmpty()) {
            message.append("\nReal name: ").append(selected.realName);
        }
        if (!selected.email.isEmpty()) {
            message.append("\nEmail: ").append(selected.email);
        }
        if (details != null) {
            String fullName = (details.getFirstName() + " " + details.getLastName()).trim();
            if (!details.getNick().isEmpty()) {
                message.append("\nNick: ").append(details.getNick());
            }
            if (!fullName.isEmpty()) {
                message.append("\nReal name: ").append(fullName);
            }
            if (!details.getEmail().isEmpty()) {
                message.append("\nEmail: ").append(details.getEmail());
            }
            if (!details.getCity().isEmpty()) {
                message.append("\nCity: ").append(details.getCity());
            }
            if (!details.getHomePage().isEmpty()) {
                message.append("\nHomepage: ").append(details.getHomePage());
            }
            if (!details.getAge().isEmpty()) {
                message.append("\nAge: ").append(details.getAge());
            }
            if (!details.getGender().isEmpty()) {
                message.append("\nGender: ").append(details.getGender());
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("User details")
                .setMessage(message.toString())
                .setPositiveButton("OK", null)
                .show();
        statusView.setText("User details loaded");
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
        if (lower.contains("offline") || lower.contains("не в сети") || lower.contains("офф")) return "Offline";
        if (lower.contains("invisible") || lower.contains("невид")) return "Invisible";
        if (lower.contains("disturb") || lower.contains("dnd") || lower.contains("не беспокоить")) return "Do not disturb";
        if (lower.contains("occupied") || lower.contains("занят")) return "Occupied";
        if (lower.contains("not available") || lower.contains("недоступ")) return "Not available";
        if (lower.contains("free for chat") || lower.contains("chat") || lower.contains("готов")) return "Free for chat";
        if (lower.contains("away") || lower.contains("отош")) return "Away";
        if (lower.contains("angry") || lower.contains("злой")) return "Angry";
        if (lower.contains("depression") || lower.contains("депресс")) return "Depression";
        if (lower.contains("home") || lower.contains("дома")) return "At home";
        if (lower.contains("work") || lower.contains("работ")) return "At work";
        if (lower.contains("eat") || lower.contains("куша") || lower.contains("lunch")) return "Eating";
        if (lower.contains("online") || lower.contains("в сети") || lower.contains("онлайн")) return "Online";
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
        return "User";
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
            if (item.uin.isEmpty()) {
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
