package org.jimm.android;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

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

import org.jimm.android.ui.PopupMenuIcons;
import org.jimm.android.logging.AppLogger;
import org.jimm.android.logging.DiagnosticReport;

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

    private String pendingReport;
    private final androidx.activity.result.ActivityResultLauncher<String> reportDestination =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain"),
                    uri -> {
                        String report = pendingReport;
                        pendingReport = null;
                        if (uri == null || report == null) return;
                        new Thread(() -> {
                            try (var out = getContentResolver().openOutputStream(uri, "wt")) {
                                if (out == null) throw new java.io.IOException("No document stream");
                                out.write(report.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                                runOnUiThread(() -> Toast.makeText(this, R.string.ui_diagnostic_report_saved, Toast.LENGTH_SHORT).show());
                            } catch (java.io.IOException | SecurityException ex) {
                                runOnUiThread(() -> Toast.makeText(this, R.string.ui_could_not_save_diagnostic_report, Toast.LENGTH_LONG).show());
                            }
                        }, "export-diagnostics").start();
                    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_logs);
        if (savedInstanceState != null) pendingReport = savedInstanceState.getString("diagnostic_report");

        prefs = PreferenceManager.getDefaultSharedPreferences(this);
        autoScroll = prefs.getBoolean(PREF_LOGS_AUTO_SCROLL, true);

        TextView title = findViewById(R.id.logsTitle);
        ImageButton backButton = findViewById(R.id.logsBackButton);
        ImageButton menuButton = findViewById(R.id.logsMenuButton);
        title.setText(R.string.ui_logs);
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
        popup.getMenu().add(0, R.id.action_export_diagnostics, 0, R.string.logs_export_diagnostics)
                .setIcon(R.drawable.ic_debug);
        popup.getMenu().findItem(R.id.action_auto_scroll).setChecked(autoScroll);
        MenuCompat.setGroupDividerEnabled(popup.getMenu(), true);
        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_export_diagnostics) {
                chooseReportPeriod();
                return true;
            }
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
        PopupMenuIcons.show(popup, anchor);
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
            logText.setText(R.string.ui_no_logs_yet);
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
            Toast.makeText(this, R.string.ui_logs_copied, Toast.LENGTH_SHORT).show();
        }
    }

    private void copySelectedText() {
        int start = logText.getSelectionStart();
        int end = logText.getSelectionEnd();
        if (start < 0 || end < 0 || start == end) {
            Toast.makeText(this, R.string.ui_no_selected_text, Toast.LENGTH_SHORT).show();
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
            Toast.makeText(this, R.string.ui_selection_copied, Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("diagnostic_report", pendingReport);
    }

    private void chooseReportPeriod() {
        String[] periods = {getString(R.string.logs_last_15_minutes), getString(R.string.logs_last_hour), getString(R.string.logs_current_session)};
        long[] durations = {900_000L, 3_600_000L};
        new MaterialAlertDialogBuilder(this).setTitle(R.string.ui_diagnostic_report_period)
                .setItems(periods, (dialog, index) -> previewReport(DiagnosticReport.create(
                        index < durations.length ? System.currentTimeMillis() - durations[index] : 0)))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void previewReport(String report) {
        ScrollView scroll = new ScrollView(this);
        TextView text = new TextView(this);
        text.setPadding(24, 16, 24, 16);
        text.setText(report);
        text.setTextIsSelectable(true);
        scroll.addView(text);
        new MaterialAlertDialogBuilder(this).setTitle(R.string.ui_diagnostic_report_preview).setView(scroll)
                .setPositiveButton(R.string.ui_save_2, (d, w) -> {
                    pendingReport = report;
                    reportDestination.launch("jimm-diagnostics.txt");
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void saveLogs() {
        try {
            File file = AppLogger.saveSnapshot(this);
            Toast.makeText(this, getString(R.string.chat_export_saved, file.getAbsolutePath()), Toast.LENGTH_LONG).show();
        } catch (Exception ex) {
            AppLogger.logError("LOG", "Failed to save log snapshot", ex);
            Toast.makeText(this, getString(R.string.chat_export_error, UiErrors.describe(this, ex)), Toast.LENGTH_LONG).show();
        }
    }

    private void clearLogs() {
        AppLogger.clear(this);
        refresh();
        Toast.makeText(this, R.string.ui_logs_cleared, Toast.LENGTH_SHORT).show();
    }
}
