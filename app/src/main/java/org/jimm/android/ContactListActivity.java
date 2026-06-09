package org.jimm.android;

import android.os.Bundle;
import android.content.Intent;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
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
import org.jimm.android.ui.ContactListAdapter;
import org.jimm.android.ui.OwnStatusMenu;
import org.jimm.android.ui.PixelArt;
import org.jimm.android.ui.StatusTextListAdapter;
import org.jimm.android.ui.StatusSpriteProvider;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class ContactListActivity extends AppCompatActivity {
    private ListView list;
    private TextView status;
    private ImageView ownStatusIcon;
    private List<Contact> contacts;
    private ContactListAdapter contactListAdapter;
    private final Handler blinkHandler = new Handler(Looper.getMainLooper());
    private boolean blinkOn;
    private final Runnable blinkRunnable = new Runnable() {
        @Override
        public void run() {
            if (contactListAdapter != null) {
                blinkOn = !blinkOn;
                contactListAdapter.setBlinkOn(blinkOn);
                contactListAdapter.refreshUnread();
                contactListAdapter.notifyDataSetChanged();
            }
            blinkHandler.postDelayed(this, 600);
        }
    };
        private final IcqGateway.NetworkDisconnectDelegate uiDisconnectDelegate =
            () -> runOnUiThread(this::onNetworkDisconnected);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_list_screen);

        TextView title = findViewById(R.id.screenTitle);
        status = findViewById(R.id.screenStatus);
        list = findViewById(R.id.screenList);

        title.setText("Contact list");

        // Own status icon with popup menu – placed before the title text
        LinearLayout headerRow = (LinearLayout) title.getParent();
        ownStatusIcon = new ImageView(this);
        int iconSize = (int) (32 * getResources().getDisplayMetrics().density);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconParams.setMarginStart((int)(8 * getResources().getDisplayMetrics().density));
        iconParams.setMarginEnd((int)(4 * getResources().getDisplayMetrics().density));
        iconParams.gravity = android.view.Gravity.CENTER_VERTICAL;
        ownStatusIcon.setLayoutParams(iconParams);
        ownStatusIcon.setBackground(obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackgroundBorderless}).getDrawable(0));
        ownStatusIcon.setClickable(true);
        ownStatusIcon.setFocusable(true);
        headerRow.addView(ownStatusIcon, 0);
        ownStatusIcon.setOnClickListener(v -> showStatusMenu(v));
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
        addBtn.setColorFilter(getThemeColorOnPrimary());
        addBtn.setContentDescription("Add contact");
        ViewGroup parent = (ViewGroup) menuBtn.getParent();
        int menuIndex = parent.indexOfChild(menuBtn);
        parent.addView(addBtn, menuIndex);
        addBtn.setOnClickListener(v -> startActivity(new Intent(this, SearchActivity.class)));

        menuBtn.setOnClickListener(v -> {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            startActivity(i);
        });

        refreshContacts();

        list.setOnItemClickListener((p, v, pos, id) -> {
            if (contacts.isEmpty()) {
                return;
            }
            Contact c = contacts.get(pos);
            Intent i = new Intent(this, ChatActivity.class);
            i.putExtra(ChatActivity.EXTRA_CONTACT_UIN, c.getUin());
            startActivity(i);
        });

        list.setOnItemLongClickListener((p, v, pos, id) -> {
            if (contacts.isEmpty()) {
                return true;
            }
            Contact c = contacts.get(pos);
            showContactContextMenu(c);
            return true;
        });
    }

    private void updateOwnStatusIcon() {
        if (ownStatusIcon == null) return;
        AppState state = AppState.get(this);
        int idx = StatusSpriteProvider.indexForStatus(state.getStatus());
        android.graphics.Bitmap bm = StatusSpriteProvider.getIcon(this, idx);
        if (bm != null) {
            PixelArt.setPixelIcon(ownStatusIcon, bm);
        } else {
            ownStatusIcon.setImageResource(android.R.drawable.presence_online);
        }
    }

    private void showStatusMenu(View anchor) {
        List<String> rows = java.util.Arrays.asList(OwnStatusMenu.ITEMS);
        StatusTextListAdapter adapter = new StatusTextListAdapter(this, rows);
        new AlertDialog.Builder(this)
                .setTitle("Select status")
                .setAdapter(adapter, (d, which) -> {
                    String chosen = rows.get(which);
                    if (OwnStatusMenu.isSeparator(chosen)) {
                        return;
                    }
                    boolean shouldSync = OwnStatusMenu.applySelection(this, chosen);
                    updateOwnStatusIcon();
                    if (shouldSync) {
                        new Thread(() -> {
                            try {
                                IcqGateway gw = IcqGateway.get(this);
                                if (gw.isConnected()) {
                                    gw.refreshStatus();
                                }
                            } catch (Exception ex) {
                                AppLogger.logError("STATUS", "Failed to send status change", ex);
                            }
                        }, "status-update").start();
                    }
                })
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        IcqGateway.setContactStatusDelegate(uin -> runOnUiThread(() -> {
            refreshContacts();
            updateOwnStatusIcon();
        }));
        IcqGateway.setIncomingMessageDelegate(uin -> runOnUiThread(this::refreshContacts));
        IcqGateway.registerNetworkDisconnectDelegate(uiDisconnectDelegate);
        refreshContacts();
        updateOwnStatusIcon();
        blinkHandler.removeCallbacks(blinkRunnable);
        blinkHandler.post(blinkRunnable);
    }

    @Override
    protected void onPause() {
        super.onPause();
        IcqGateway.setContactStatusDelegate(null);
        IcqGateway.setIncomingMessageDelegate(null);
        IcqGateway.unregisterNetworkDisconnectDelegate(uiDisconnectDelegate);
        blinkHandler.removeCallbacks(blinkRunnable);
    }

    /**
     * Called on UI thread when the network connection drops.
     * IcqConnectionService handles the actual reconnect in background;
     * here we only update the status label.
     */
    private void onNetworkDisconnected() {
        android.content.SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        if (prefs.getBoolean("net_keep_conn", true)) {
            status.setText("Disconnected. Reconnecting...");
        } else {
            status.setText("Disconnected");
        }
    }

    private void refreshContacts() {
        AppState state = AppState.get(this);
        contacts = state.getContacts();
        applyContactSorting(state, contacts);
        if (contacts.isEmpty()) {
            List<String> rows = new ArrayList<>();
            rows.add("No contacts loaded");
            rows.add("Use Add/find user in main menu");
            contactListAdapter = null;
            list.setAdapter(new android.widget.ArrayAdapter<>(this, R.layout.menu_list_item, R.id.menuItemText, rows));
        } else {
            if (contactListAdapter == null) {
                contactListAdapter = new ContactListAdapter(this, contacts);
                contactListAdapter.setBlinkOn(blinkOn);
                list.setAdapter(contactListAdapter);
            } else {
                contactListAdapter = new ContactListAdapter(this, contacts);
                contactListAdapter.setBlinkOn(blinkOn);
                list.setAdapter(contactListAdapter);
            }
        }
        status.setText("Contacts: " + contacts.size());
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
            comparator = (a, b) -> {
                long ta = state.getLastMessageTimestamp(a.getUin());
                long tb = state.getLastMessageTimestamp(b.getUin());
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

    private int getThemeColorOnPrimary() {
        android.util.TypedValue typedValue = new android.util.TypedValue();
        getTheme().resolveAttribute(com.google.android.material.R.attr.colorOnPrimary, typedValue, true);
        return typedValue.data;
    }

    private void showContactContextMenu(Contact c) {
        final List<String> actions = new ArrayList<>();
        actions.add("Send message");
        if (!c.isAuthorized()) {
            actions.add("Check user status");
        } else {
            actions.add("Read status message");
        }
        actions.add("User details");
        actions.add("Copy UIN to clipboard");
        actions.add("Remove myself from contact list");
        if (!c.isAuthorized()) {
            actions.add("Request authorization");
        }
        actions.add("Allow adding you");
        actions.add("Rename contact");
        actions.add("Delete contact");

        new AlertDialog.Builder(this)
                .setTitle(c.getName())
                .setItems(actions.toArray(new String[0]), (d, which) -> handleContactAction(c, actions.get(which)))
                .show();
    }

    private void handleContactAction(Contact c, String action) {
        switch (action) {
            case "Send message":
                Intent i = new Intent(this, ChatActivity.class);
                i.putExtra(ChatActivity.EXTRA_CONTACT_UIN, c.getUin());
                startActivity(i);
                break;
            case "Check user status":
                lookupUserStatus(c);
                break;
            case "Read status message":
                toast("Status message: " + c.getStatus());
                break;
            case "User details":
                lookupUserDetails(c);
                break;
            case "Copy UIN to clipboard":
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("uin", c.getUin()));
                }
                toast("UIN copied");
                break;
            case "Remove myself from contact list":
                runGatewayAction(() -> IcqGateway.get(this).removeMyselfFromContactList(c.getUin()), "Remove-me request sent", "Failed to send remove-me request");
                break;
            case "Request authorization":
                EditText reasonInput = new EditText(this);
                reasonInput.setHint("Reason");
                new AlertDialog.Builder(this)
                        .setTitle("Request authorization")
                        .setView(reasonInput)
                        .setPositiveButton("Send", (d, w) -> runGatewayAction(
                                () -> IcqGateway.get(this).requestAuthorization(c.getUin(), reasonInput.getText().toString().trim()),
                                "Authorization request sent",
                                "Failed to send authorization request"))
                        .setNegativeButton("Cancel", null)
                        .show();
                break;
            case "Allow adding you":
                runGatewayAction(() -> {
                    IcqGateway.get(this).sendAuthorizationReply(c.getUin(), true, "");
                    c.setAuthorized(true);
                    AppState.get(this).save(this);
                }, "Authorization granted", "Failed to send authorization reply");
                refreshContacts();
                break;
            case "Rename contact":
                EditText input = new EditText(this);
                input.setText(c.getName());
                new AlertDialog.Builder(this)
                        .setTitle("Rename contact")
                        .setView(input)
                        .setPositiveButton("Save", (d, w) -> {
                            String name = input.getText().toString().trim();
                            if (!name.isEmpty()) {
                                runGatewayAction(() -> {
                                    String oldName = c.getName();
                                    c.setName(name);
                                    IcqGateway gateway = IcqGateway.get(this);
                                    if (gateway.isConnected()) {
                                        gateway.renameContactOnServer(c, name);
                                    }
                                    AppState.get(this).save(this);
                                    AppLogger.log("ROSTER", "Rename contact: " + c.getUin() + ", old='" + oldName + "', new='" + name + "'");
                                }, "Contact renamed", "Failed to rename contact");
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
                break;
            case "Delete contact":
                new AlertDialog.Builder(this)
                        .setTitle("Delete contact")
                        .setMessage("Delete " + c.getName() + "?")
                        .setPositiveButton("Delete", (d, w) -> {
                            runGatewayAction(() -> {
                                IcqGateway gateway = IcqGateway.get(this);
                                if (gateway.isConnected()) {
                                    gateway.deleteContactFromServer(c);
                                }
                                AppState st = AppState.get(this);
                                st.removeContact(c.getUin());
                                st.save(this);
                                AppLogger.log("ROSTER", "Delete contact: " + c.getUin());
                            }, "Contact deleted", "Failed to delete contact");
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
                break;
            default:
                break;
        }
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
        status.setText(text);
    }

    private void runGatewayAction(GatewayAction action, String successText, String failurePrefix) {
        status.setText(successText + "...");
        new Thread(() -> {
            try {
                action.run();
                runOnUiThread(() -> {
                    refreshContacts();
                    toast(successText);
                });
            } catch (Exception ex) {
                AppLogger.logError("ROSTER", failurePrefix, ex);
                runOnUiThread(() -> toast(failurePrefix + ": " + ex.getMessage()));
            }
        }, "contact-action").start();
    }

    private void lookupUserStatus(Contact c) {
        status.setText("Checking status...");
        new Thread(() -> {
            try {
                IcqGateway.get(this).searchUsers(c.getUin(), (results, error) -> runOnUiThread(() -> {
                    if (error != null && !error.isEmpty()) {
                        toast("Status lookup failed: " + error);
                        return;
                    }
                    if (results.isEmpty()) {
                        toast("User not found on server");
                        return;
                    }
                    IcqGateway.SearchResult result = results.get(0);
                    c.setStatus(result.getStatus());
                    c.setAuthorized(!result.isRequiresAuthorization());
                    AppState.get(this).save(this);
                    refreshContacts();
                    toast("Server status: " + result.getStatus());
                }));
            } catch (Exception ex) {
                AppLogger.logError("SEARCH", "Failed to lookup user status for " + c.getUin(), ex);
                runOnUiThread(() -> toast("Status lookup failed: " + ex.getMessage()));
            }
        }, "check-user-status").start();
    }

    private void lookupUserDetails(Contact c) {
        status.setText("Loading user details...");
        new Thread(() -> {
            try {
                IcqGateway gateway = IcqGateway.get(this);
                if (!gateway.isConnected()) {
                    runOnUiThread(() -> showUserDetailsDialog(c, null, null));
                    return;
                }
                gateway.requestUserInfo(c.getUin(), (result, error) -> runOnUiThread(() -> {
                    if (error != null && !error.isEmpty()) {
                        new Thread(() -> {
                            try {
                                gateway.searchUsers(c.getUin(), (results, fallbackError) -> runOnUiThread(() -> {
                                    if (fallbackError != null && !fallbackError.isEmpty()) {
                                        showUserDetailsDialog(c, null, null);
                                        return;
                                    }
                                    showUserDetailsDialog(c, null, results.isEmpty() ? null : results.get(0));
                                }));
                            } catch (Exception ex) {
                                AppLogger.logError("INFO", "Fallback user details lookup failed for " + c.getUin(), ex);
                                runOnUiThread(() -> showUserDetailsDialog(c, null, null));
                            }
                        }, "user-details-fallback").start();
                        return;
                    }
                    showUserDetailsDialog(c, result, null);
                }));
            } catch (Exception ex) {
                AppLogger.logError("INFO", "User details lookup failed for " + c.getUin(), ex);
                runOnUiThread(() -> showUserDetailsDialog(c, null, null));
            }
        }, "user-details").start();
    }

    private void showUserDetailsDialog(Contact c, IcqGateway.UserInfo details, IcqGateway.SearchResult fallbackSearch) {
        StringBuilder message = new StringBuilder();
        String statusText = c.getStatus();
        if (fallbackSearch != null) {
            statusText = fallbackSearch.getStatus();
        }
        message.append("Name: ").append(c.getName())
                .append("\nUIN: ").append(c.getUin())
                .append("\nStatus: ").append(statusText)
                .append("\nAuthorized: ").append(fallbackSearch != null ? (!fallbackSearch.isRequiresAuthorization() ? "yes" : "no") : (c.isAuthorized() ? "yes" : "no"));
        if (details != null) {
            if (!details.getNick().isEmpty()) {
                message.append("\nNick: ").append(details.getNick());
            }
            String fullName = (details.getFirstName() + " " + details.getLastName()).trim();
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
        } else if (fallbackSearch != null) {
            if (fallbackSearch.getNick() != null && !fallbackSearch.getNick().isEmpty()) {
                message.append("\nNick: ").append(fallbackSearch.getNick());
            }
            if (fallbackSearch.getName() != null && !fallbackSearch.getName().isEmpty()) {
                message.append("\nReal name: ").append(fallbackSearch.getName());
            }
            if (fallbackSearch.getEmail() != null && !fallbackSearch.getEmail().isEmpty()) {
                message.append("\nEmail: ").append(fallbackSearch.getEmail());
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("User details")
                .setMessage(message.toString())
                .setPositiveButton("OK", null)
                .show();
        status.setText("User details loaded");
    }

    private interface GatewayAction {
        void run() throws Exception;
    }
}
