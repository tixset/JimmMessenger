package org.jimm.android;

import android.Manifest;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.text.InputType;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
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
import org.jimm.android.ui.MenuEntryAdapter;
import org.jimm.android.ui.MiconSpriteProvider;
import org.jimm.android.ui.OwnStatusMenu;
import org.jimm.android.ui.XStatusSpriteProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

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
            statusText.setText("Open contact list");
        });

        rebuildMenu();
        mainMenuList.setOnItemClickListener((parent, view, position, id) -> handleMenuClick(position));
        mainMenuList.setItemsCanFocus(false);
        mainMenuList.setChoiceMode(ListView.CHOICE_MODE_NONE);
        updateStatusLine();

        maybeAutoConnectOnStartup();
        maybeRequestNotificationPermission();
    }

    @Override
    protected void onResume() {
        super.onResume();
        state.save(this);
        rebuildMenu();
        updateStatusLine();
        IcqGateway.registerFileOfferDelegate(this);
        maybeRequestNotificationPermission();
    }

    @Override
    protected void onPause() {
        super.onPause();
        IcqGateway.unregisterFileOfferDelegate(this);
    }

    @Override
    public void onFileOffer(PendingFileOffer offer) {
        runOnUiThread(() -> showFileOfferDialog(offer));
    }

    @SuppressWarnings("deprecation")
    private void showFileOfferDialog(PendingFileOffer offer) {
        String sizeStr = offer.getTotalSize() > 0 ? " (" + offer.getTotalSize() + " bytes)" : "";
        new AlertDialog.Builder(this)
                .setTitle("File offer from " + offer.getFromUin())
                .setMessage(offer.getFileName() + sizeStr)
                .setPositiveButton("Accept", (d, w) -> {
                    offer.accept();
                    showTransferProgress(offer);
                })
                .setNegativeButton("Reject", (d, w) -> offer.reject())
                .setCancelable(false)
                .show();
    }

    @SuppressWarnings("deprecation")
    private void showTransferProgress(PendingFileOffer offer) {
        ProgressDialog pd = new ProgressDialog(this);
        pd.setTitle("Receiving file");
        pd.setMessage(offer.getFileName());
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(Math.max(offer.getTotalSize(), 1));
        pd.setCancelable(true);
        pd.setOnCancelListener(d -> offer.cancel());
        offer.setProgressListener((received, total) -> runOnUiThread(() -> {
            if (pd.isShowing()) {
                pd.setProgress(received);
                if (received >= total) {
                    pd.dismiss();
                }
            }
        }));
        pd.show();
    }

    private void rebuildMenu() {
        List<MenuEntry> entries = new ArrayList<>();
        menuActions.clear();

        if (state.isConnected()) {
            entries.add(new MenuEntry("Disconnect", 1, R.drawable.ic_menu_disconnect));
            menuActions.add(MENU_DISCONNECT);
        } else {
            entries.add(new MenuEntry("Connect", 0, R.drawable.ic_menu_connect));
            menuActions.add(MENU_CONNECT);
        }

        entries.add(new MenuEntry("Contact list", 2, R.drawable.ic_menu_people));
        menuActions.add(MENU_CONTACT_LIST);
        entries.add(new MenuEntry("Unread messages", 12, R.drawable.ic_menu_messages));
        menuActions.add(MENU_UNREAD);
        if (state.isConnected()) {
            entries.add(new MenuEntry("Add/find user", 5, R.drawable.ic_menu_search_user));
            menuActions.add(MENU_ADD_FIND_USER);
        }
        entries.add(new MenuEntry("Change status", MiconSpriteProvider.ICON_CURRENT_STATUS));
        menuActions.add(MENU_STATUS);
        entries.add(new MenuEntry("Extended status", MiconSpriteProvider.ICON_CURRENT_XSTATUS));
        menuActions.add(MENU_XSTATUS);
        entries.add(new MenuEntry("Private status", 27));
        menuActions.add(MENU_PRIVATE);
        if (state.isConnected()) {
            entries.add(new MenuEntry("Show/edit my details", 9, R.drawable.ic_menu_user_profile));
            menuActions.add(MENU_MY_DETAILS);
            entries.add(new MenuEntry("Change password", 14, R.drawable.ic_menu_password));
            menuActions.add(MENU_CHANGE_PASSWORD);
        }
        entries.add(new MenuEntry("Settings", 4, R.drawable.ic_menu_settings));
        menuActions.add(MENU_OPTIONS);
        entries.add(new MenuEntry("Traffic", 7, R.drawable.ic_menu_traffic));
        menuActions.add(MENU_TRAFFIC);
        if (AppLogger.isDebugEnabled(this)) {
            entries.add(new MenuEntry("Logs", 26, R.drawable.ic_menu_logs));
            menuActions.add(MENU_LOGS);
        }
        entries.add(new MenuEntry("About", 8, R.drawable.ic_menu_about));
        menuActions.add(MENU_ABOUT);
        entries.add(new MenuEntry("Exit", 10, R.drawable.ic_menu_exit));
        menuActions.add(MENU_EXIT);

        MenuEntryAdapter adapter = new MenuEntryAdapter(this, entries);
        mainMenuList.setAdapter(adapter);
    }

    private void handleMenuClick(int position) {
        if (position < 0 || position >= menuActions.size()) {
            return;
        }
        int action = menuActions.get(position);
        AppLogger.log("MENU", "Main menu click: position=" + position + ", action=" + describeMenuAction(action));
        switch (action) {
            case MENU_CONNECT:
                doConnect();
                break;
            case MENU_STATUS:
                openStatusScreen("Change status", OwnStatusMenu.ITEMS, OwnStatusMenu.MODE_COMBINED);
                break;
            case MENU_XSTATUS:
                openStatusScreen("Extended status", XStatusSpriteProvider.getItems(), StatusSelectActivity.MODE_XSTATUS);
                break;
            case MENU_PRIVATE:
                openStatusScreen("Private status", new String[] {
                        "Visible to all", "Visible to contact list", "Invisible to all"
                }, StatusSelectActivity.MODE_PRIVATE);
                break;
            case MENU_DISCONNECT:
                state.setConnected(false);
                state.setServer("");
                state.setCurrentUin("");
                state.save(this);
                statusText.setText("Disconnected");
                rebuildMenu();
                new Thread(() -> {
                    try {
                        IcqConnectionService.stop(this);
                        IcqGateway.get(this).stopMainSession();
                    } catch (Throwable ex) {
                        AppLogger.logError("AUTH", "Disconnect failed", ex);
                    }
                }, "disconnect-main").start();
                break;
            case MENU_ADD_FIND_USER:
                startActivity(new Intent(this, SearchActivity.class));
                statusText.setText("Open user search");
                break;
            case MENU_MY_DETAILS:
                startActivity(new Intent(this, OwnProfileActivity.class));
                statusText.setText("Open my profile");
                break;
            case MENU_CHANGE_PASSWORD:
                startActivity(new Intent(this, ChangePasswordActivity.class));
                statusText.setText("Open password change");
                break;
            case MENU_CONTACT_LIST:
                startActivity(new Intent(this, ContactListActivity.class));
                statusText.setText("Open contact list");
                break;
            case MENU_UNREAD:
                startActivity(new Intent(this, UnreadMessagesActivity.class));
                statusText.setText("Open unread messages");
                break;
            case MENU_OPTIONS:
                startActivity(new Intent(this, OptionsActivity.class));
                statusText.setText("Open options");
                break;
            case MENU_TRAFFIC:
                startActivity(new Intent(this, TrafficActivity.class));
                statusText.setText("Open traffic");
                break;
            case MENU_LOGS:
                startActivity(new Intent(this, LogsActivity.class));
                statusText.setText("Open logs");
                break;
            case MENU_ABOUT:
                startActivity(new Intent(this, AboutActivity.class));
                statusText.setText("Open about");
                break;
            case MENU_EXIT:
                performFullExit();
                break;
            default:
                break;
        }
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
        statusText.setText("Open " + title.toLowerCase());
    }

    private void updateStatusLine() {
        boolean actualConnected = IcqGateway.get(this).isConnected();
        if (state.isConnected() != actualConnected) {
            state.setConnected(actualConnected);
            state.save(this);
        }
        String conn = actualConnected ? "Connected" : "Offline";
        String user = state.getCurrentUin().isEmpty() ? "-" : state.getCurrentUin();
        statusText.setText(conn + " | UIN: " + user + " | " + state.getStatus());
        AppLogger.log("STATE", "Status line updated: " + conn + ", uin=" + user + ", status=" + state.getStatus());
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
        String password = prefs.getString("acc_password", "");
        String server = prefs.getString("acc_server", "").trim();
        if (server.isEmpty()) {
            server = prefs.getString("net_server", "").trim();
        }
        if (uin.isEmpty() || password.isEmpty() || server.isEmpty()) {
            AppLogger.log("AUTH", "Auto connect skipped: missing uin/password/server");
            return;
        }

        // Always reset volatile connection flag on process start before attempting auto connect.
        state.setConnected(false);
        state.save(this);

        String portStr = prefs.getString("acc_port", "").trim();
        if (portStr.isEmpty()) {
            portStr = prefs.getString("net_port", "5190").trim();
        }
        int port;
        try {
            port = Integer.parseInt(portStr);
        } catch (NumberFormatException ex) {
            AppLogger.logWarn("AUTH", "Invalid auto-connect port '" + portStr + "', fallback to 5190", ex);
            port = 5190;
        }

        int timeoutSec;
        try {
            timeoutSec = Integer.parseInt(prefs.getString("net_ping_timeout", "30"));
        } catch (NumberFormatException ex) {
            AppLogger.logWarn("AUTH", "Invalid auto-connect timeout, fallback to 30 seconds", ex);
            timeoutSec = 30;
        }
        boolean secureLogin = prefs.getBoolean("net_secure_login", false);

        AppLogger.log("AUTH", "Auto connect on startup: uin=" + uin + ", server=" + server + ", port=" + port);
        Intent intent = new Intent(this, LoadingActivity.class);
        intent.putExtra(LoadingActivity.EXTRA_UIN, uin);
        intent.putExtra(LoadingActivity.EXTRA_PASSWORD, password);
        intent.putExtra(LoadingActivity.EXTRA_SERVER, server);
        intent.putExtra(LoadingActivity.EXTRA_PORT, port);
        intent.putExtra(LoadingActivity.EXTRA_TIMEOUT_MS, timeoutSec * 1000);
        intent.putExtra(LoadingActivity.EXTRA_SECURE_LOGIN, secureLogin);
        intent.putExtra(LoadingActivity.EXTRA_MIN_SHOW_MS, 1000);
        startActivity(intent);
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

    private void showOwnDetailsDialog() {
        IcqGateway gateway = IcqGateway.get(this);
        if (!gateway.isConnected()) {
            Toast.makeText(this, "Connect first", Toast.LENGTH_SHORT).show();
            return;
        }

        statusText.setText("Loading profile from server...");
        ProgressDialog pd = new ProgressDialog(this);
        pd.setMessage("Loading profile...");
        pd.setIndeterminate(true);
        pd.setCancelable(false);
        pd.show();

        Handler timeoutHandler = new Handler(Looper.getMainLooper());
        AtomicBoolean done = new AtomicBoolean(false);
        Runnable timeout = () -> {
            if (done.compareAndSet(false, true)) {
                if (pd.isShowing()) {
                    pd.dismiss();
                }
                statusText.setText("Profile load timed out");
                Toast.makeText(this, "Profile load timed out", Toast.LENGTH_SHORT).show();
            }
        };
        timeoutHandler.postDelayed(timeout, 12000);

        new Thread(() -> {
            try {
                gateway.requestOwnProfile((result, error) -> runOnUiThread(() -> {
                    if (!done.compareAndSet(false, true)) {
                        return;
                    }
                    timeoutHandler.removeCallbacks(timeout);
                    if (pd.isShowing()) {
                        pd.dismiss();
                    }
                    if (error != null) {
                        statusText.setText("Profile load failed: " + error);
                        Toast.makeText(this, "Profile load failed", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (result == null) {
                        statusText.setText("Profile is empty");
                        return;
                    }
                    showEditOwnProfileDialog(result);
                }));
            } catch (Exception ex) {
                AppLogger.logError("INFO", "Own profile load failed", ex);
                runOnUiThread(() -> {
                    if (!done.compareAndSet(false, true)) {
                        return;
                    }
                    timeoutHandler.removeCallbacks(timeout);
                    if (pd.isShowing()) {
                        pd.dismiss();
                    }
                    statusText.setText("Profile load failed: " + ex.getMessage());
                });
            }
        }, "own-profile-load").start();
    }

    private void showEditOwnProfileDialog(IcqGateway.UserInfo info) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        EditText nick = createField(root, "Nick", info.getNick(), InputType.TYPE_CLASS_TEXT);
        EditText firstName = createField(root, "First name", info.getFirstName(), InputType.TYPE_CLASS_TEXT);
        EditText lastName = createField(root, "Last name", info.getLastName(), InputType.TYPE_CLASS_TEXT);
        EditText email = createField(root, "Email", info.getEmail(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText city = createField(root, "City", info.getCity(), InputType.TYPE_CLASS_TEXT);
        EditText birthday = createField(root, "Birthday dd.MM.yyyy", info.getBirthday(), InputType.TYPE_CLASS_TEXT);
        EditText cell = createField(root, "Cell phone", info.getCellPhone(), InputType.TYPE_CLASS_PHONE);
        EditText home = createField(root, "Home phone", info.getHomePhone(), InputType.TYPE_CLASS_PHONE);
        EditText work = createField(root, "Work phone", info.getWorkPhone(), InputType.TYPE_CLASS_PHONE);

        Spinner gender = new Spinner(this);
        String[] genders = new String[] {"Unknown", "Female", "Male"};
        gender.setAdapter(new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, genders));
        if ("Female".equalsIgnoreCase(info.getGender())) {
            gender.setSelection(1);
        } else if ("Male".equalsIgnoreCase(info.getGender())) {
            gender.setSelection(2);
        } else {
            gender.setSelection(0);
        }
        root.addView(gender);

        new AlertDialog.Builder(this)
                .setTitle("Edit my profile")
                .setMessage("UIN: " + info.getUin())
                .setView(scroll)
                .setPositiveButton("Save", (d, w) -> {
                    IcqGateway.UserInfo updated = new IcqGateway.UserInfo(info.getUin());
                    updated.setNick(nick.getText().toString().trim());
                    updated.setFirstName(firstName.getText().toString().trim());
                    updated.setLastName(lastName.getText().toString().trim());
                    updated.setEmail(email.getText().toString().trim());
                    updated.setCity(city.getText().toString().trim());
                    updated.setBirthday(birthday.getText().toString().trim());
                    updated.setCellPhone(cell.getText().toString().trim());
                    updated.setHomePhone(home.getText().toString().trim());
                    updated.setWorkPhone(work.getText().toString().trim());
                    updated.setGender(String.valueOf(gender.getSelectedItem()));

                    statusText.setText("Saving profile to server...");
                    new Thread(() -> {
                        try {
                            IcqGateway.get(this).saveOwnProfile(updated, error -> runOnUiThread(() -> {
                                if (error == null) {
                                    statusText.setText("Profile saved");
                                    Toast.makeText(this, "Profile saved", Toast.LENGTH_SHORT).show();
                                } else {
                                    statusText.setText("Profile save failed: " + error);
                                    Toast.makeText(this, "Profile save failed", Toast.LENGTH_SHORT).show();
                                }
                            }));
                        } catch (Exception ex) {
                            AppLogger.logError("INFO", "Own profile save failed", ex);
                            runOnUiThread(() -> statusText.setText("Profile save failed: " + ex.getMessage()));
                        }
                    }, "own-profile-save").start();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private EditText createField(LinearLayout root, String hint, String value, int inputType) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setText(value == null ? "" : value);
        field.setInputType(inputType);
        root.addView(field);
        return field;
    }

    private void showChangePasswordDialog() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        EditText passInput = new EditText(this);
        passInput.setHint("New password");
        passInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this)
                .setTitle("Change password")
                .setView(passInput)
                .setPositiveButton("Save", (d, w) -> {
                    String p = passInput.getText().toString();
                    prefs.edit().putString("acc_password", p).apply();
                    Toast.makeText(this, "Password updated", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void doConnect() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        String uin = prefs.getString("acc_uin", "").trim();
        String password = prefs.getString("acc_password", "");
        String server = prefs.getString("acc_server", "").trim();
        if (server.isEmpty()) {
            server = prefs.getString("net_server", "").trim();
        }

        // If credentials are missing, show authorization screen
        if (uin.isEmpty() || password.isEmpty() || server.isEmpty()) {
            AppLogger.log("AUTH", "Credentials incomplete, showing authorization screen");
            startActivity(new Intent(this, AuthorizationActivity.class));
            statusText.setText("Open authorization");
            return;
        }

        // Credentials available, connect directly
        String portStr = prefs.getString("acc_port", "").trim();
        if (portStr.isEmpty()) {
            portStr = prefs.getString("net_port", "5190").trim();
        }
        int port;
        try {
            port = Integer.parseInt(portStr);
        } catch (NumberFormatException ex) {
            AppLogger.logWarn("AUTH", "Invalid port '" + portStr + "', fallback to 5190", ex);
            port = 5190;
        }

        int timeoutSec;
        try {
            timeoutSec = Integer.parseInt(prefs.getString("net_ping_timeout", "30"));
        } catch (NumberFormatException ex) {
            AppLogger.logWarn("AUTH", "Invalid timeout, fallback to 30 seconds", ex);
            timeoutSec = 30;
        }
        boolean secureLogin = prefs.getBoolean("net_secure_login", false);

        AppLogger.log("AUTH", "Direct connect: uin=" + uin + ", server=" + server + ", port=" + port);
        Intent intent = new Intent(this, LoadingActivity.class);
        intent.putExtra(LoadingActivity.EXTRA_UIN, uin);
        intent.putExtra(LoadingActivity.EXTRA_PASSWORD, password);
        intent.putExtra(LoadingActivity.EXTRA_SERVER, server);
        intent.putExtra(LoadingActivity.EXTRA_PORT, port);
        intent.putExtra(LoadingActivity.EXTRA_TIMEOUT_MS, timeoutSec * 1000);
        intent.putExtra(LoadingActivity.EXTRA_SECURE_LOGIN, secureLogin);
        intent.putExtra(LoadingActivity.EXTRA_MIN_SHOW_MS, 1000);
        startActivity(intent);
        statusText.setText("Connecting...");
    }
}

