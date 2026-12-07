package org.jimm.android;

import org.jimm.android.ui.UiStatusLabels;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.text.InputType;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.MenuEntry;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.net.PendingFileOffer;
import org.jimm.android.state.AppState;
import org.jimm.android.state.ConnectionState;
import org.jimm.android.ui.MenuEntryAdapter;
import org.jimm.android.ui.MiconSpriteProvider;
import org.jimm.android.ui.OwnStatusMenu;
import org.jimm.android.ui.XStatusSpriteProvider;
import org.jimm.legacy.protocol.SsiPrivacy;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity implements IcqGateway.FileOfferDelegate {
    private static final int REQ_POST_NOTIFICATIONS = 1001;
    private static final int MENU_CONNECT = 0;
    private static final int MENU_STATUS = 1;
    private static final int MENU_XSTATUS = 2;
    private static final int MENU_PRIVATE = 3;
    private static final int MENU_DISCONNECT = 4;
    private static final int MENU_CONTACT_LIST = 5;
    private static final int MENU_UNREAD = 6;
    private static final int MENU_OPTIONS = 7;
    private static final int MENU_TRAFFIC = 8;
    private static final int MENU_LOGS = 9;
    private static final int MENU_ABOUT = 10;
    private static final int MENU_EXIT = 11;
    private static final int MENU_ADD_FIND_USER = 12;
    private static final int MENU_MY_DETAILS = 13;
    private static final int MENU_CHANGE_PASSWORD = 14;
    private static final int MENU_ADD_GROUP = 15;
    private static final int MENU_CONNECTION_STATUS = 17;
    private static final int MENU_FILE_TRANSFERS = 18;
    private static final int MENU_SEARCH_MESSAGES = 19;
    private static final int MENU_AUTH_REQUESTS = 16;

    private ListView mainMenuList;
    private TextView statusText;
    private AppState state;
    private final List<Integer> menuActions = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        mainMenuList = findViewById(R.id.mainMenuList);
        statusText = findViewById(R.id.statusText);
        ImageButton contactsButton = findViewById(R.id.mainContactsButton);
        state = AppState.get(this);

        contactsButton.setOnClickListener(v -> {
            startActivity(new Intent(this, ContactListActivity.class));
            statusText.setText(R.string.ui_open_contact_list);
        });

        rebuildMenu();
        mainMenuList.setOnItemClickListener((parent, view, position, id) -> handleMenuClick(position));
        mainMenuList.setItemsCanFocus(false);
        mainMenuList.setChoiceMode(ListView.CHOICE_MODE_NONE);
        updateStatusLine();

        maybeAutoConnectOnStartup();
        maybeRequestNotificationPermission();
    }

    private final Runnable connectionChanged = () -> {
        rebuildMenu();
        updateStatusLine();
    };

    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener authorizationChanges =
            (prefs, key) -> rebuildMenu();

    @Override
    protected void onResume() {
        super.onResume();
        ConnectionState.observe(connectionChanged);
        rebuildMenu();
        updateStatusLine();
        IcqGateway.authorizationRequests(this).registerOnSharedPreferenceChangeListener(authorizationChanges);
        IcqGateway.registerFileOfferDelegate(this);
        maybeRequestNotificationPermission();
    }

    @Override
    protected void onPause() {
        ConnectionState.remove(connectionChanged);
        super.onPause();
        IcqGateway.authorizationRequests(this).unregisterOnSharedPreferenceChangeListener(authorizationChanges);
        IcqGateway.unregisterFileOfferDelegate(this);
    }

    @Override
    public void onFileOffer(PendingFileOffer offer) {
        runOnUiThread(() -> showFileOfferDialog(offer));
    }

    private void showFileOfferDialog(PendingFileOffer offer) {
        ReceiveFileActivity.showOffer(this, offer);
    }

    private void rebuildMenu() {
        List<MenuEntry> entries = new ArrayList<>();
        menuActions.clear();
        boolean connected = ConnectionState.phase() == ConnectionState.Phase.CONNECTED;

        if (connected) {
            entries.add(new MenuEntry(getString(R.string.ui_disconnect), 1, R.drawable.ic_menu_disconnect));
            menuActions.add(MENU_DISCONNECT);
        } else {
            entries.add(new MenuEntry(getString(R.string.ui_connect), 0, R.drawable.ic_menu_connect));
            menuActions.add(MENU_CONNECT);
        }

        addMenuSeparator(entries);
        entries.add(new MenuEntry(getString(R.string.ui_contact_list), 2, R.drawable.ic_menu_people));
        menuActions.add(MENU_CONTACT_LIST);
        addMenuSeparator(entries);
        entries.add(new MenuEntry(getString(R.string.ui_change_status), MiconSpriteProvider.ICON_CURRENT_STATUS));
        menuActions.add(MENU_STATUS);
        entries.add(new MenuEntry(getString(R.string.ui_extended_status), MiconSpriteProvider.ICON_CURRENT_XSTATUS));
        menuActions.add(MENU_XSTATUS);
        entries.add(new MenuEntry(getString(R.string.ui_private_status), MiconSpriteProvider.ICON_CURRENT_PRIVACY));
        menuActions.add(MENU_PRIVATE);
        addMenuSeparator(entries);
        entries.add(new MenuEntry(getString(R.string.ui_unread_messages), 12, R.drawable.ic_menu_messages));
        menuActions.add(MENU_UNREAD);
        int pending = IcqGateway.pendingAuthorizations(this).size();
        entries.add(new MenuEntry(pending == 0 ? getString(R.string.auth_requests_title) : getString(R.string.auth_requests_title) + " (" + pending + ")",
                14, R.drawable.ic_menu_password));
        menuActions.add(MENU_AUTH_REQUESTS);
        entries.add(new MenuEntry(getString(R.string.transfer_title), 14, R.drawable.ic_menu_traffic));
        menuActions.add(MENU_FILE_TRANSFERS);
        if (connected) {
            addMenuSeparator(entries);
            entries.add(new MenuEntry(getString(R.string.ui_show_edit_my_details), 9, R.drawable.ic_menu_user_profile));
            menuActions.add(MENU_MY_DETAILS);
            entries.add(new MenuEntry(getString(R.string.ui_change_password), 14, R.drawable.ic_menu_password));
            menuActions.add(MENU_CHANGE_PASSWORD);
        }
        if (connected) {
            addMenuSeparator(entries);
            entries.add(new MenuEntry(getString(R.string.ui_add_find_user), 5, R.drawable.ic_menu_search_user));
            menuActions.add(MENU_ADD_FIND_USER);
            entries.add(new MenuEntry(getString(R.string.ui_add_group), 5, R.drawable.ic_contact_groups_enabled));
            menuActions.add(MENU_ADD_GROUP);
        }
        addMenuSeparator(entries);
        entries.add(new MenuEntry(getString(R.string.ui_search_messages), 5, R.drawable.ic_menu_search_user));
        menuActions.add(MENU_SEARCH_MESSAGES);
        addMenuSeparator(entries);
        entries.add(new MenuEntry(getString(R.string.filter_quick_title), 4, R.drawable.ic_private));
        menuActions.add(-2);
        entries.add(new MenuEntry(getString(R.string.ui_settings), 4, R.drawable.ic_menu_settings));
        menuActions.add(MENU_OPTIONS);
        addMenuSeparator(entries);
        entries.add(new MenuEntry(getString(R.string.connection_title), 0, R.drawable.ic_menu_connect));
        menuActions.add(MENU_CONNECTION_STATUS);
        entries.add(new MenuEntry(getString(R.string.ui_traffic), 7, R.drawable.ic_menu_traffic));
        menuActions.add(MENU_TRAFFIC);
        if (AppLogger.isDebugEnabled(this)) {
            entries.add(new MenuEntry(getString(R.string.ui_logs), 26, R.drawable.ic_menu_logs));
            menuActions.add(MENU_LOGS);
        }
        addMenuSeparator(entries);
        entries.add(new MenuEntry(getString(R.string.ui_about), 8, R.drawable.ic_menu_about));
        menuActions.add(MENU_ABOUT);
        entries.add(new MenuEntry(getString(R.string.ui_exit), 10, R.drawable.ic_menu_exit));
        menuActions.add(MENU_EXIT);

        MenuEntryAdapter adapter = new MenuEntryAdapter(this, entries);
        mainMenuList.setAdapter(adapter);
    }

    private void addMenuSeparator(List<MenuEntry> entries) {
        entries.add(MenuEntry.separator());
        menuActions.add(-1);
    }

    private void showFilters() {
        var prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this);
        String[] keys = {org.jimm.android.net.IncomingTextFilter.CONTACTS_ONLY,
                org.jimm.android.net.IncomingTextFilter.LIMIT_FLOOD,
                org.jimm.android.net.IncomingTextFilter.CHALLENGE};
        CharSequence[] labels = {getString(R.string.filter_spam), getString(R.string.filter_flood),
                getString(R.string.filter_challenge)};
        boolean[] enabled = new boolean[keys.length];
        for (int i = 0; i < keys.length; i++) enabled[i] = prefs.getBoolean(keys[i], false);
        var counts = IcqGateway.get(this).filterCounts();
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.filter_count, counts.spam(), counts.flood()))
                .setMultiChoiceItems(labels, enabled, (dialog, index, checked) ->
                        prefs.edit().putBoolean(keys[index], checked).apply())
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private void handleMenuClick(int position) {
        if (position < 0 || position >= menuActions.size()) {
            return;
        }
        int action = menuActions.get(position);
        if (action == -1) return;
        if (action == -2) {
            showFilters();
            return;
        }
        AppLogger.log("MENU", "Main menu click: position=" + position + ", action=" + describeMenuAction(action));
        switch (action) {
            case MENU_CONNECT:
                var retry = IcqConnectionService.retryState();
                if (ConnectionState.phase() == ConnectionState.Phase.AUTHORIZING
                        || ConnectionState.phase() == ConnectionState.Phase.OPENING_SESSION || retry.attempting() || retry.waitingForNetwork() || retry.deadline() > 0) {
                    startActivity(new Intent(this, ConnectionStatusActivity.class));
                } else {
                    doConnect();
                }
                break;
            case MENU_STATUS:
                openStatusScreen(getString(R.string.ui_change_status), OwnStatusMenu.ITEMS, OwnStatusMenu.MODE_COMBINED);
                break;
            case MENU_XSTATUS:
                openStatusScreen(getString(R.string.ui_extended_status), XStatusSpriteProvider.getItems(), StatusSelectActivity.MODE_XSTATUS);
                break;
            case MENU_PRIVATE:
                SsiPrivacy.Mode[] modes = SsiPrivacy.Mode.values();
                String[] labels = new String[modes.length];
                for (int i = 0; i < modes.length; i++) {
                    labels[i] = modes[i].label();
                }
                openStatusScreen(getString(R.string.ui_private_status), labels, StatusSelectActivity.MODE_PRIVATE);
                break;
            case MENU_DISCONNECT:
                IcqConnectionService.stop(this);
                break;
            case MENU_ADD_FIND_USER:
                startActivity(new Intent(this, SearchActivity.class));
                statusText.setText(R.string.ui_open_user_search);
                break;
            case MENU_ADD_GROUP:
                showAddContactGroup();
                break;
            case MENU_MY_DETAILS:
                startActivity(new Intent(this, OwnProfileActivity.class));
                statusText.setText(R.string.ui_open_my_profile);
                break;
            case MENU_CHANGE_PASSWORD:
                startActivity(new Intent(this, ChangePasswordActivity.class));
                statusText.setText(R.string.ui_open_password_change);
                break;
            case MENU_CONTACT_LIST:
                startActivity(new Intent(this, ContactListActivity.class));
                statusText.setText(R.string.ui_open_contact_list);
                break;
            case MENU_CONNECTION_STATUS:
                startActivity(new Intent(this, ConnectionStatusActivity.class));
                break;
            case MENU_SEARCH_MESSAGES:
                startActivity(new Intent(this, MessageSearchActivity.class));
                break;
            case MENU_FILE_TRANSFERS:
                startActivity(new Intent(this, FileTransfersActivity.class));
                break;
            case MENU_AUTH_REQUESTS:
                startActivity(new Intent(this, AuthorizationRequestsActivity.class));
                break;
            case MENU_UNREAD:
                startActivity(new Intent(this, UnreadMessagesActivity.class));
                statusText.setText(R.string.ui_open_unread_messages);
                break;
            case MENU_OPTIONS:
                startActivity(new Intent(this, OptionsActivity.class));
                statusText.setText(R.string.ui_open_options);
                break;
            case MENU_TRAFFIC:
                startActivity(new Intent(this, TrafficActivity.class));
                statusText.setText(R.string.ui_open_traffic);
                break;
            case MENU_LOGS:
                startActivity(new Intent(this, LogsActivity.class));
                statusText.setText(R.string.ui_open_logs);
                break;
            case MENU_ABOUT:
                startActivity(new Intent(this, AboutActivity.class));
                statusText.setText(R.string.ui_open_about);
                break;
            case MENU_EXIT:
                performFullExit();
                break;
            default:
                break;
        }
    }

    private void showAddContactGroup() {
        android.widget.EditText input = new android.widget.EditText(this);
        input.setSingleLine(true);
        input.setHint(R.string.ui_group_name);
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.ui_add_group)
                .setView(input)
                .setPositiveButton(R.string.ui_add, (dialog, which) -> {
                    String name = input.getText().toString();
                    new Thread(() -> {
                        try {
                            IcqGateway.get(this).createContactGroup(name);
                            runOnUiThread(() -> android.widget.Toast.makeText(this, R.string.ui_group_added,
                                    android.widget.Toast.LENGTH_SHORT).show());
                        } catch (java.io.IOException ex) {
                            AppLogger.logError("ROSTER", "Could not add group", ex);
                            runOnUiThread(() -> android.widget.Toast.makeText(this, UiErrors.describe(this, ex),
                                    android.widget.Toast.LENGTH_LONG).show());
                        }
                    }, "add-contact-group").start();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private String describeMenuAction(int action) {
        switch (action) {
            case MENU_CONNECT:
                return "connect";
            case MENU_STATUS:
                return "change-status";
            case MENU_XSTATUS:
                return "change-xstatus";
            case MENU_PRIVATE:
                return "change-private-status";
            case MENU_DISCONNECT:
                return "disconnect";
            case MENU_CONTACT_LIST:
                return "open-contact-list";
            case MENU_CONNECTION_STATUS:
                return "connection-status";
            case MENU_SEARCH_MESSAGES:
                return "search-messages";
            case MENU_FILE_TRANSFERS:
                return "file-transfers";
            case MENU_AUTH_REQUESTS:
                return "authorization-requests";
            case MENU_UNREAD:
                return "open-unread";
            case MENU_OPTIONS:
                return "open-options";
            case MENU_TRAFFIC:
                return "open-traffic";
            case MENU_LOGS:
                return "open-logs";
            case MENU_ABOUT:
                return "open-about";
            case MENU_EXIT:
                return "exit";
            case MENU_ADD_FIND_USER:
                return "add-find-user";
            case MENU_ADD_GROUP:
                return "add-group";
            case MENU_MY_DETAILS:
                return "my-details";
            case MENU_CHANGE_PASSWORD:
                return "change-password";
            default:
                return "unknown(" + action + ")";
        }
    }

    private void performFullExit() {
        try {
            IcqConnectionService.stop(this);
            IcqGateway.get(this).stopMainSession();
        } catch (Throwable ignored) {
            AppLogger.logError("APP", "Failed to stop main session during full exit", ignored);
        }
        state.setConnected(false);
        state.setServer("");
        state.save(this);

        finishAffinity();
        finishAndRemoveTask();
        Process.killProcess(Process.myPid());
        System.exit(0);
    }

    private void openStatusScreen(String title, String[] items, String mode) {
        Intent intent = new Intent(this, StatusSelectActivity.class);
        intent.putExtra(StatusSelectActivity.EXTRA_TITLE, title);
        intent.putExtra(StatusSelectActivity.EXTRA_ITEMS, items);
        intent.putExtra(StatusSelectActivity.EXTRA_MODE, mode);
        startActivity(intent);
        statusText.setText(getString(R.string.open_screen, title));
    }

    private void updateStatusLine() {
        String conn = ConnectionState.phase().text(this);
        String user = state.getCurrentUin().isEmpty() ? "-" : state.getCurrentUin();
        statusText.setText(conn + " | UIN: " + user + " | " + UiStatusLabels.presence(this, state.getStatus()));
        AppLogger.log("STATE", "Status line updated: " + ConnectionState.phase().name() + ", uin=" + user + ", status=" + state.getStatus());
    }

    private void maybeAutoConnectOnStartup() {
        if (!JimmApp.consumeStartupAutoConnectFlag()) {
            return;
        }

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        boolean autoConnect = prefs.getBoolean("net_auto_connect", true);
        if (!autoConnect) {
            return;
        }

        String uin = prefs.getString("acc_uin", "").trim();
        String password;
        try {
            password = CredentialStore.password(prefs);
        } catch (IllegalArgumentException ex) {
            statusText.setText(UiErrors.describe(this, ex));
            startActivity(new Intent(this, AuthorizationActivity.class));
            return;
        }
        if (uin.isEmpty() || password.isEmpty()) {
            AppLogger.log("AUTH", "Auto connect skipped: missing credentials");
            return;
        }

        connectWithSavedSettings(prefs, uin);
    }

    private void maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        if (!prefs.getBoolean("notif_enabled", true)) {
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            return;
        }
        ActivityCompat.requestPermissions(this,
                new String[] {Manifest.permission.POST_NOTIFICATIONS},
                REQ_POST_NOTIFICATIONS);
    }

    private void doConnect() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        String uin = prefs.getString("acc_uin", "").trim();
        String password;
        try {
            password = CredentialStore.password(prefs);
        } catch (IllegalArgumentException ex) {
            statusText.setText(UiErrors.describe(this, ex));
            startActivity(new Intent(this, AuthorizationActivity.class));
            return;
        }
        if (uin.isEmpty() || password.isEmpty()) {
            AppLogger.log("AUTH", "Credentials incomplete, showing authorization screen");
            startActivity(new Intent(this, AuthorizationActivity.class));
            statusText.setText(R.string.ui_open_authorization);
            return;
        }
        connectWithSavedSettings(prefs, uin);
    }

    private void connectWithSavedSettings(SharedPreferences prefs, String uin) {
        ConnectionSettings settings;
        try {
            settings = ConnectionSettings.read(prefs);
        } catch (IllegalArgumentException ex) {
            statusText.setText(UiErrors.describe(this, ex));
            AppLogger.log("AUTH", ex.getMessage());
            return;
        }
        AppLogger.log("AUTH", "Connect: uin=" + uin + ", server=" + settings.server()
                + ", port=" + settings.port());
        Intent intent = LoadingActivity.createIntent(this, uin, settings);
        intent.putExtra(LoadingActivity.EXTRA_MIN_SHOW_MS, 1000);
        startActivity(intent);
        statusText.setText(R.string.ui_connecting);
    }
}
