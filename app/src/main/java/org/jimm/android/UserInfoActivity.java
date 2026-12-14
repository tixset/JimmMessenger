package org.jimm.android;

import org.jimm.android.ui.PopupMenuIcons;
import org.jimm.android.ui.UiStatusLabels;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import org.jimm.android.ui.PixelArt;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.ImageSpan;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ScrollView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;

import com.google.android.material.tabs.TabLayout;
import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.Contact;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.jimm.android.ui.StatusSpriteProvider;
import org.jimm.android.ui.XStatusSpriteProvider;
import org.jimm.legacy.protocol.IcqProfileFields.Field;
import org.jimm.legacy.protocol.OscarClient;
import org.jimm.legacy.protocol.IcqPresence;
import androidx.core.content.ContextCompat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

public class UserInfoActivity extends AppCompatActivity {
    public static final String EXTRA_UIN = "uin";

    private String uin;
    private TextView body;
    private TextView status;
    private ScrollView scroll;
    private TabLayout tabs;
    private int selectedTab;
    private IcqGateway.UserInfo displayedProfile;
    private IcqGateway.SearchResult displayedDirectory;
    private final List<ProfileSection> sections = new ArrayList<>();

    private record ProfileSection(String title, CharSequence content) {}

    public static Intent intentFor(Context context, String uin) {
        return new Intent(context, UserInfoActivity.class).putExtra(EXTRA_UIN, uin);
    }

    static Intent intentForSearch(Context context, String uin, String name, String nick,
                                  String fullName, String email, String status, boolean requiresAuthorization) {
        return intentFor(context, uin).putExtra("name", name).putExtra("nick", nick)
                .putExtra("fullName", fullName).putExtra("email", email).putExtra("status", status)
                .putExtra("authorizationRequired", requiresAuthorization);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_text_screen);

        findViewById(R.id.textScreenBackButton).setOnClickListener(v -> finish());
        TextView title = findViewById(R.id.textScreenTitle);
        title.setText(R.string.ui_user_details);
        body = findViewById(R.id.textScreenBody);
        body.setTextIsSelectable(true);
        scroll = findViewById(R.id.profileScroll);
        tabs = findViewById(R.id.profileTabs);
        selectedTab = savedInstanceState == null ? 0 : savedInstanceState.getInt("profile_tab");
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                selectedTab = tab.getPosition();
                showSelectedSection();
                scroll.scrollTo(0, 0);
            }

            @Override public void onTabUnselected(TabLayout.Tab tab) {}
            @Override public void onTabReselected(TabLayout.Tab tab) {}
        });
        status = findViewById(R.id.textScreenStatus);
        View menu = findViewById(R.id.textScreenMenuButton);
        menu.setVisibility(View.VISIBLE);
        menu.setOnClickListener(this::showMenu);

        uin = getIntent().getStringExtra(EXTRA_UIN);
        if (uin == null || !uin.matches("[0-9]{1,10}")) {
            status.setText(R.string.ui_invalid_icq_number);
            return;
        }
        if (isGroup()) title.setText(R.string.group_info);
        showProfile(null, null);
        status.setText(R.string.ui_loading_user_details);
        new Thread(this::loadProfile, "user-details").start();
    }

    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener authorizationChanged =
            (prefs, key) -> {
                if (key == null || key.startsWith("outgoing:")) {
                    if (uin != null && !sections.isEmpty()) showProfile(displayedProfile, displayedDirectory);
                }
            };

    @Override protected void onStart() {
        super.onStart();
        IcqGateway.authorizationRequests(this).registerOnSharedPreferenceChangeListener(authorizationChanged);
        if (uin != null && !sections.isEmpty()) showProfile(displayedProfile, displayedDirectory);
    }

    @Override protected void onStop() {
        IcqGateway.authorizationRequests(this).unregisterOnSharedPreferenceChangeListener(authorizationChanged);
        super.onStop();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("profile_tab", selectedTab);
    }

    private void showSelectedSection() {
        CharSequence content = sections.get(selectedTab).content();
        body.setText(content.length() == 0 ? getString(R.string.profile_no_details) : content);
    }

    private String allProfileText() {
        List<String> text = new ArrayList<>();
        for (ProfileSection section : sections) {
            if (section.content().length() > 0) {
                text.add(section.title() + "\n" + section.content().toString().trim());
            }
        }
        return text.stream().collect(java.util.stream.Collectors.joining("\n\n"));
    }

    private void showMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, R.string.profile_copy_all, 0, R.string.profile_copy_all).setIcon(R.drawable.ic_contact_copy).setOnMenuItemClickListener(item -> {
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
            String text = allProfileText();
            if (clipboard != null && !text.isEmpty()) {
                clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.ui_user_details), text));
                Toast.makeText(this, R.string.ui_user_details_copied, Toast.LENGTH_SHORT).show();
            }
            return true;
        });
        PopupMenuIcons.show(menu, anchor);
    }

    private boolean isGroup() {
        return uin != null && org.jimm.android.net.GroupChats.active(this).contains(uin);
    }

    private long registrationMillis;

    private void loadProfile() {
        IcqGateway gateway = IcqGateway.get(this);
        if (!gateway.isConnected()) {
            showResult(null, "Offline · saved details");
            return;
        }
        try {
            if (!isGroup()) gateway.requestExtendedStatusText(uin, () -> runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) showProfile(displayedProfile, displayedDirectory);
            }));
        } catch (IOException ex) {
            AppLogger.logWarn("INFO", "Could not request extended status text", ex);
        }
        try {
            gateway.requestRegistrationTime(uin, time -> runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                registrationMillis = time;
                showProfile(displayedProfile, displayedDirectory);
            }));
        } catch (IOException ex) {
            AppLogger.logWarn("INFO", "Could not request the registration date", ex);
        }
        try {
            gateway.requestUserInfo(uin, this::showResult);
        } catch (IOException ex) {
            AppLogger.logError("INFO", "Could not load user details for " + uin, ex);
            showResult(null, "Could not load user details");
        }
    }

    private void showResult(IcqGateway.UserInfo info, String error) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            showProfile(info, null);
            status.setText(error == null ? getString(R.string.ui_ready) : UiErrors.describe(this, error));
            if (info == null && !getIntent().hasExtra("nick")) {
                new Thread(this::loadDirectoryFallback, "user-details-directory").start();
            }
        });
    }

    private void loadDirectoryFallback() {
        IcqGateway gateway = IcqGateway.get(this);
        if (!gateway.isConnected()) {
            return;
        }
        try {
            gateway.searchUsers(uin, (results, error) -> runOnUiThread(() -> {
                if (error == null && !isFinishing() && !isDestroyed()) {
                    for (IcqGateway.SearchResult result : results) {
                        if (uin.equals(result.getUin())) {
                            showProfile(null, result);
                            status.setText(R.string.ui_showing_search_directory_details);
                            break;
                        }
                    }
                }
            }));
        } catch (IOException ex) {
            AppLogger.logError("INFO", "Could not load directory details for " + uin, ex);
        }
    }

    private void showProfile(IcqGateway.UserInfo profile, IcqGateway.SearchResult directory) {
        displayedProfile = profile;
        displayedDirectory = directory;
        IcqGateway.UserInfo info = profile == null ? new IcqGateway.UserInfo(uin) : profile;
        AppState state = AppState.get(this);
        Contact contact = state.findContact(uin);
        Intent args = getIntent();
        SpannableStringBuilder text = new SpannableStringBuilder();
        sections.clear();
        append(text, getString(R.string.ui_uin), uin);
        long registered = registrationMillis > 0 ? registrationMillis : contact == null ? 0 : contact.getRegistrationMillis();
        if (registered > 0) {
            var date = new java.util.Date(registered);
            append(text, getString(R.string.profile_registered),
                    android.text.format.DateFormat.getDateFormat(this).format(date) + " "
                            + android.text.format.DateFormat.getTimeFormat(this).format(date));
        } else {
            append(text, getString(R.string.profile_registered), getString(R.string.profile_registration_unavailable));
        }
        append(text, getString(R.string.ui_display_name), contact == null ? args.getStringExtra("name") : contact.getName());
        String nickname = prefer(info.getNick(), directory == null ? args.getStringExtra("nick") : directory.getNick());
        if (isGroup()) nickname = prefer(nickname, org.jimm.android.net.GroupChats.active(this).name(uin));
        append(text, getString(isGroup() ? R.string.group_name : R.string.label_nickname), nickname);
        append(text, getString(R.string.label_name), prefer((info.getFirstName() + " " + info.getLastName()).trim(),
                directory == null ? args.getStringExtra("fullName") : directory.getName()));
        append(text, getString(R.string.label_email), prefer(info.getEmail(),
                directory == null ? args.getStringExtra("email") : directory.getEmail()));
        append(text, getString(R.string.label_additional_emails), info.get(Field.EXTRA_EMAILS));
        String presence = directory == null ? args.getStringExtra("status") : directory.getStatus();
        String currentStatus = prefer(presence, contact == null ? null : contact.getStatus());
        if (currentStatus != null && !currentStatus.trim().isEmpty()) {
            int index = StatusSpriteProvider.indexForStatus(
                    "Unknown".equalsIgnoreCase(currentStatus) ? "Offline" : currentStatus);
            appendWithIcon(text, getString(R.string.label_status), UiStatusLabels.presence(this, currentStatus), StatusSpriteProvider.getIcon(this, index));
        }
        if (contact != null) {
            long signon = contact.getSignonMillis();
            if (signon > 0 && !"Offline".equalsIgnoreCase(contact.getStatus())) {
                String date = android.text.format.DateFormat.getDateFormat(this).format(new java.util.Date(signon));
                String time = android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(signon));
                append(text, getString(R.string.label_online_since), date + " " + time);
            }
            appendWithIcon(text, getString(R.string.ui_extended_status), UiStatusLabels.extended(this, contact.getXStatus()),
                    XStatusSpriteProvider.getIconForName(this, contact.getXStatus()));
            if (!isGroup()) append(text, getString(R.string.label_status_message), contact.getXStatusText());
            append(text, getString(R.string.label_authorized), getString(contact.isAuthorized() ? R.string.label_yes : R.string.label_no));
        }
        boolean birthday = (contact != null && contact.hasBirthdayBalloon())
                || IcqPresence.isBirthdayToday(info.getBirthday(), Calendar.getInstance())
                || (uin.equals(state.getCurrentUin()) && state.isBirthdayBalloonEnabled());
        if (birthday) {
            appendWithDrawable(text, getString(R.string.ui_birthday_balloon), getString(R.string.label_active),
                    ContextCompat.getDrawable(this, R.drawable.ic_birthday_balloon));
        } else {
            append(text, getString(R.string.ui_birthday_balloon), getString(R.string.label_not_active));
        }
        OscarClient client = contact == null ? OscarClient.UNKNOWN : contact.getClient();
        append(text, getString(R.string.label_client_last_advertised), client == OscarClient.UNKNOWN ? getString(R.string.label_unknown) : client.label());
        append(text, getString(R.string.label_device_type), getString(switch (client) {
            case UNKNOWN -> R.string.label_unknown;
            case JIMM_ANDROID -> R.string.profile_device_android;
            case QIP_2005 -> R.string.profile_device_desktop;
            case JIMM -> R.string.profile_device_mobile;
        }));
        String requiresAuth = info.get(Field.AUTH_REQUIRED);
        if (directory != null) {
            requiresAuth = prefer(requiresAuth, directory.isRequiresAuthorization() ? "Yes" : "No");
        } else if (args.hasExtra("authorizationRequired")) {
            requiresAuth = prefer(requiresAuth, args.getBooleanExtra("authorizationRequired", false) ? "Yes" : "No");
        }
        append(text, getString(R.string.label_authorization_required), profileValue(requiresAuth));
        if (IcqGateway.hasPendingOutgoingAuthorization(this, uin)) {
            append(text, getString(R.string.auth_outgoing_pending), getString(R.string.auth_outgoing_pending_summary));
        }

        sections.add(new ProfileSection(getString(R.string.label_general), text));
        section(getString(R.string.label_personal), info,
                new Row(getString(R.string.label_age), Field.AGE), new Row(getString(R.string.label_gender), Field.GENDER), new Row(getString(R.string.label_birthday), Field.BIRTHDAY),
                new Row(getString(R.string.label_languages), Field.LANGUAGES), new Row(getString(R.string.label_homepage), Field.HOME_PAGE),
                new Row(getString(R.string.label_originally_from), Field.ORIGIN_CITY), new Row(getString(R.string.label_region_of_origin), Field.ORIGIN_STATE),
                new Row(getString(R.string.label_country_of_origin_code), Field.ORIGIN_COUNTRY));
        section(getString(R.string.label_home), info,
                new Row(getString(R.string.label_city), Field.HOME_CITY), new Row(getString(R.string.label_state_region), Field.HOME_STATE),
                new Row(getString(R.string.label_address), Field.HOME_ADDRESS), new Row(getString(R.string.label_postal_code), Field.HOME_ZIP),
                new Row(getString(R.string.label_country_code), Field.HOME_COUNTRY), new Row(getString(R.string.label_time_zone), Field.TIME_ZONE),
                new Row(getString(R.string.label_phone), Field.HOME_PHONE), new Row(getString(R.string.label_mobile), Field.MOBILE), new Row(getString(R.string.label_fax), Field.HOME_FAX));
        section(getString(R.string.label_work), info,
                new Row(getString(R.string.label_company), Field.COMPANY), new Row(getString(R.string.label_department), Field.DEPARTMENT),
                new Row(getString(R.string.label_position), Field.POSITION), new Row(getString(R.string.label_occupation), Field.OCCUPATION),
                new Row(getString(R.string.label_city), Field.WORK_CITY), new Row(getString(R.string.label_state_region), Field.WORK_STATE),
                new Row(getString(R.string.label_address), Field.WORK_ADDRESS), new Row(getString(R.string.label_postal_code), Field.WORK_ZIP),
                new Row(getString(R.string.label_country_code), Field.WORK_COUNTRY), new Row(getString(R.string.label_phone), Field.WORK_PHONE),
                new Row(getString(R.string.label_fax), Field.WORK_FAX), new Row(getString(R.string.label_website), Field.WORK_WEB));
        section(getString(R.string.label_interests_and_background), info,
                new Row(getString(R.string.label_interests), Field.INTERESTS), new Row(getString(R.string.label_past_background), Field.PAST),
                new Row(getString(R.string.label_organizations), Field.ORGANIZATIONS));
        section(getString(R.string.profile_about_user_tab), info, new Row(getString(R.string.label_about_me), Field.ABOUT), new Row(getString(R.string.label_web_center), Field.WEB_CENTER));
        if (tabs.getTabCount() == 0) {
            int restored = Math.min(selectedTab, sections.size() - 1);
            for (ProfileSection section : sections) {
                tabs.addTab(tabs.newTab().setText(section.title()), false);
            }
            tabs.setVisibility(View.VISIBLE);
            tabs.selectTab(tabs.getTabAt(restored));
        }
        showSelectedSection();
    }

    private String profileValue(String value) {
        if (value == null) return "";
        return switch (value) {
            case "Yes" -> getString(R.string.label_yes);
            case "No" -> getString(R.string.label_no);
            case "Female" -> getString(R.string.label_female);
            case "Male" -> getString(R.string.label_male);
            case "Computer" -> getString(R.string.profile_device_desktop);
            case "Mobile device" -> getString(R.string.profile_device_mobile);
            case "Unknown" -> getString(R.string.label_unknown);
            default -> value;
        };
    }

    private record Row(String label, Field field) {}

    private void section(String title, IcqGateway.UserInfo info, Row... rows) {
        SpannableStringBuilder values = new SpannableStringBuilder();
        for (Row row : rows) {
            String value = info.get(row.field());
            if (row.field() == Field.TIME_ZONE && isZeroTimeZone(value)) continue;
            append(values, row.label(), row.field() == Field.OCCUPATION ? occupationLabel(value)
                    : row.field() == Field.GENDER ? profileValue(value) : value);
        }
        sections.add(new ProfileSection(title, values));
    }

    private static boolean isZeroTimeZone(String value) {
        return value.trim().matches("(?:UTC|GMT)?[+\\-−]?0+(?::0+)?");
    }

    private String occupationLabel(String value) {
        if (value == null || value.isEmpty()) return "";
        try {
            int code = Integer.parseInt(value);
            String[] labels = getResources().getStringArray(R.array.icq_occupations);
            if (code == 0) return "";
            if (code == 99) return labels[labels.length - 1];
            if (code >= 1 && code <= labels.length) return labels[code - 1];
            return getString(R.string.label_unknown_occupation);
        } catch (NumberFormatException ex) {
            return value;
        }
    }

    private void appendWithIcon(SpannableStringBuilder text, String label, String value, Bitmap icon) {
        appendWithDrawable(text, label, value, PixelArt.drawable(getResources(), icon,
                Math.round(16 * getResources().getDisplayMetrics().density)));
    }

    private void appendWithDrawable(SpannableStringBuilder text, String label, String value, Drawable drawable) {
        if (drawable == null || value == null || value.trim().isEmpty()) {
            append(text, label, value);
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        int size = Math.round(16 * density);
        int gap = Math.round(4 * density);
        drawable.setBounds(0, 0, size, size);
        text.append(label).append(": ");
        int marker = text.length();
        text.append(" ").append(value).append("\n");
        text.setSpan(new ImageSpan(drawable) {
            @Override
            public int getSize(Paint paint, CharSequence content, int start, int end, Paint.FontMetricsInt fm) {
                return size + gap;
            }

            @Override
            public void draw(Canvas canvas, CharSequence content, int start, int end,
                             float x, int top, int baseline, int bottom, Paint paint) {
                Paint.FontMetricsInt metrics = paint.getFontMetricsInt();
                float middle = baseline + (metrics.ascent + metrics.descent) / 2f;
                canvas.save();
                canvas.translate(x, middle - (size / 2f) + density);
                drawable.draw(canvas);
                canvas.restore();
            }
        }, marker, marker + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static void append(SpannableStringBuilder text, String label, String value) {
        if (value != null && !value.trim().isEmpty()) {
            text.append(label).append(": ").append(value).append("\n");
        }
    }

    private static String prefer(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value;
    }
}
