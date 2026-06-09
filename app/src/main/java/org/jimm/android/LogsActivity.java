package org.jimm.android;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.widget.ImageButton;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.MenuCompat;
import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;

import java.io.File;
import java.util.List;

public class LogsActivity extends AppCompatActivity {
    private static final String PREF_LOGS_AUTO_SCROLL = "logs_auto_scroll";

    private TextView logText;
    private ScrollView logScroll;
    private SharedPreferences prefs;
    private boolean autoScroll;
    private final SpannableStringBuilder logBuffer = new SpannableStringBuilder();
    private final AppLogger.Listener logListener = entry -> runOnUiThread(() -> appendEntry(entry, true));

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_logs);

        prefs = PreferenceManager.getDefaultSharedPreferences(this);
        autoScroll = prefs.getBoolean(PREF_LOGS_AUTO_SCROLL, true);

        TextView title = findViewById(R.id.logsTitle);
        ImageButton backButton = findViewById(R.id.logsBackButton);
        ImageButton menuButton = findViewById(R.id.logsMenuButton);
        title.setText("Logs");
        backButton.setOnClickListener(v -> finish());
        menuButton.setOnClickListener(this::showLogsMenu);

        logScroll = findViewById(R.id.logScroll);
        logText = findViewById(R.id.logText);
        refresh();
    }

    private void showLogsMenu(android.view.View anchor) {
        androidx.appcompat.widget.PopupMenu popup = new androidx.appcompat.widget.PopupMenu(this, anchor);
        popup.setGravity(Gravity.END);
        popup.inflate(R.menu.logs_menu);
        popup.getMenu().findItem(R.id.action_auto_scroll).setChecked(autoScroll);
        MenuCompat.setGroupDividerEnabled(popup.getMenu(), true);
        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_clear_logs) {
                clearLogs();
                return true;
            }
            if (item.getItemId() == R.id.action_copy_logs) {
                copyAllLogs();
                return true;
            }
            if (item.getItemId() == R.id.action_copy_selection) {
                copySelectedText();
                return true;
            }
            if (item.getItemId() == R.id.action_save_logs) {
                saveLogs();
                return true;
            }
            if (item.getItemId() == R.id.action_auto_scroll) {
                autoScroll = !item.isChecked();
                item.setChecked(autoScroll);
                prefs.edit().putBoolean(PREF_LOGS_AUTO_SCROLL, autoScroll).apply();
                if (autoScroll) {
                    scrollToBottom();
                }
                return true;
            }
            return false;
        });
        popup.show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppLogger.addListener(logListener);
        refresh();
    }

    @Override
    protected void onPause() {
        super.onPause();
        AppLogger.removeListener(logListener);
    }

    private void refresh() {
        List<AppLogger.Entry> entries = AppLogger.getEntries();
        logBuffer.clear();
        if (entries.isEmpty()) {
            logText.setText("No logs yet");
            return;
        }
        for (AppLogger.Entry entry : entries) {
            appendEntry(entry, false);
        }
        logText.setText(logBuffer);
        if (autoScroll) {
            scrollToBottom();
        }
    }

    private void appendEntry(AppLogger.Entry entry, boolean updateView) {
        if (entry == null) {
            return;
        }
        if (logBuffer.length() > 0) {
            logBuffer.append('\n');
        }
        int start = logBuffer.length();
        logBuffer.append(entry.line);
        logBuffer.setSpan(new ForegroundColorSpan(entry.level.color), start, logBuffer.length(), 0);
        if (updateView) {
            logText.setText(logBuffer);
            if (autoScroll) {
                scrollToBottom();
            }
        }
    }

    private void scrollToBottom() {
        if (logScroll == null) {
            return;
        }
        logScroll.post(() -> logScroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private void copyAllLogs() {
        String all = AppLogger.getAllLogs(this);
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("jimm-logs", all));
            Toast.makeText(this, "Logs copied", Toast.LENGTH_SHORT).show();
        }
    }

    private void copySelectedText() {
        int start = logText.getSelectionStart();
        int end = logText.getSelectionEnd();
        if (start < 0 || end < 0 || start == end) {
            Toast.makeText(this, "No selected text", Toast.LENGTH_SHORT).show();
            return;
        }
        if (start > end) {
            int t = start;
            start = end;
            end = t;
        }
        CharSequence selected = logText.getText().subSequence(start, end);
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("jimm-logs-selection", selected));
            Toast.makeText(this, "Selection copied", Toast.LENGTH_SHORT).show();
        }
    }

    private void saveLogs() {
        try {
            File file = AppLogger.saveSnapshot(this);
            Toast.makeText(this, "Saved: " + file.getAbsolutePath(), Toast.LENGTH_LONG).show();
        } catch (Exception ex) {
            AppLogger.logError("LOG", "Failed to save log snapshot", ex);
            Toast.makeText(this, "Save failed: " + ex.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void clearLogs() {
        AppLogger.clear(this);
        refresh();
        Toast.makeText(this, "Logs cleared", Toast.LENGTH_SHORT).show();
    }
}
