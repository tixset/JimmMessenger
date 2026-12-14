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
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

public class LogsActivity extends AppCompatActivity {
    private static final String PREF_LOGS_AUTO_SCROLL = "logs_auto_scroll";
    private static final int MAX_INLINE_CLIPBOARD_BYTES = 128 * 1024;

    private TextView logEmpty;
    private TextView loadingOlder;
    private android.widget.ListView logList;
    private android.widget.BaseAdapter adapter;
    private final java.util.List<CharSequence> rows = new java.util.ArrayList<>();
    private boolean scrolling;
    private SharedPreferences prefs;
    private boolean autoScroll;
    private static final Pattern ENTRY_HEADER = Pattern.compile(
            "(?m)^\\d{2}:\\d{2}:\\d{2}\\.\\d{3} \\[([^\\]\\n]+)\\] ([^\\n]*)");
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService reader = Executors.newSingleThreadExecutor();
    private final Runnable reload = this::refresh;
    private final java.util.concurrent.atomic.AtomicBoolean refreshSignal = new java.util.concurrent.atomic.AtomicBoolean();
    private final Runnable signalRefresh = () -> {
        refreshSignal.set(false);
        scheduleRefresh();
    };
    private final AppLogger.Listener logListener = entry -> {
        if (refreshSignal.compareAndSet(false, true)) handler.post(signalRefresh);
    };
    private boolean visible;
    private boolean reading;
    private boolean refreshPending;
    private int revision;
    private boolean loaded;
    private boolean hasOlder;
    private boolean forceFollow;
    private long generation;
    private long head;
    private long tail;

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

        logList = findViewById(R.id.logList);
        logList.setSaveEnabled(false);
        logEmpty = findViewById(R.id.logEmpty);
        logEmpty.setText(R.string.ui_logs_loading);
        loadingOlder = findViewById(R.id.logsLoadingOlder);
        loadingOlder.setOnClickListener(v -> readPage(AppLogger.PageDirection.OLDER));
        logList.setEmptyView(logEmpty);
        adapter = new android.widget.BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public CharSequence getItem(int position) { return rows.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public android.view.View getView(int position, android.view.View reusable, android.view.ViewGroup parent) {
                TextView text;
                if (reusable instanceof TextView existing) text = existing;
                else {
                    text = new TextView(LogsActivity.this);
                    text.setTextSize(12);
                    text.setTypeface(android.graphics.Typeface.MONOSPACE);
                    text.setTextIsSelectable(true);
                    var colors = obtainStyledAttributes(new int[]{com.google.android.material.R.attr.colorOnSurface, R.attr.listHighlightColor});
                    text.setTextColor(colors.getColor(0, text.getCurrentTextColor()));
                    text.setHighlightColor(colors.getColor(1, text.getHighlightColor()));
                    colors.recycle();
                }
                if (text.getTag() != getItem(position)) {
                    text.setTag(getItem(position));
                    text.setText(getItem(position), TextView.BufferType.SPANNABLE);
                }
                return text;
            }
        };
        logList.setAdapter(adapter);
        logList.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(android.widget.AbsListView view, int state) {
                scrolling = state != SCROLL_STATE_IDLE;
                if (!scrolling && !logList.canScrollVertically(1)) scheduleRefresh();
            }

            @Override public void onScroll(android.widget.AbsListView view, int first, int count, int total) {
                if (scrolling && loaded && hasOlder && first <= 2 && logList.canScrollVertically(1)) {
                    readPage(AppLogger.PageDirection.OLDER);
                }
            }
        });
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
                    forceFollow = true;
                    scrollToBottom();
                    refresh();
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
        visible = true;
        AppLogger.addListener(logListener);
        if (loaded) scheduleRefresh();
        else reloadLatest();
    }

    @Override
    protected void onPause() {
        visible = false;
        refreshPending = false;
        AppLogger.removeListener(logListener);
        handler.removeCallbacks(reload);
        handler.removeCallbacks(signalRefresh);
        refreshSignal.set(false);
        super.onPause();
    }

    @Override protected void onDestroy() {
        reader.shutdownNow();
        super.onDestroy();
    }

    private void scheduleRefresh() {
        if (!visible || refreshPending) return;
        refreshPending = true;
        handler.postDelayed(reload, 350);
    }

    private void reloadLatest() {
        revision++;
        loaded = false;
        hasOlder = false;
        rows.clear();
        adapter.notifyDataSetChanged();
        updateOlderControl();
        logEmpty.setText(R.string.ui_logs_loading);
        refresh();
    }

    private void refresh() {
        handler.removeCallbacks(reload);
        refreshPending = false;
        if (!visible || loaded && !forceFollow && selectedText() != null) return;
        if (reading) {
            refreshPending = true;
            return;
        }
        readPage(loaded ? AppLogger.PageDirection.NEWER : AppLogger.PageDirection.LATEST);
    }

    private void readPage(AppLogger.PageDirection direction) {
        if (!visible || reading || direction == AppLogger.PageDirection.OLDER && !hasOlder) return;
        reading = true;
        boolean older = direction == AppLogger.PageDirection.OLDER;
        if (older) loadingOlder.setText(R.string.ui_logs_loading_older);
        long currentGeneration = generation;
        long position = older ? head : tail;
        int request = revision;
        reader.execute(() -> {
            try {
                AppLogger.LogPage page = AppLogger.readPage(getApplicationContext(), direction, currentGeneration, position);
                var entries = splitEntries(page.text());
                runOnUiThread(() -> applyPage(request, page, entries, older));
            } catch (java.io.IOException ex) {
                android.util.Log.w("Jimm", "Could not read log page", ex);
                runOnUiThread(() -> applyPage(request, null, java.util.Collections.emptyList(), older));
            }
        });
    }

    private static java.util.List<CharSequence> splitEntries(String text) {
        var entries = new java.util.ArrayList<CharSequence>();
        var headers = ENTRY_HEADER.matcher(text);
        int start = 0;
        var level = (AppLogger.Level) null;
        int headerEnd = 0;
        while (headers.find()) {
            if (headers.start() > start) entries.add(styleEntry(text, start, headers.start(), level, headerEnd));
            start = headers.start();
            headerEnd = headers.end();
            level = AppLogger.storedLevel(headers.group(1), headers.group(2));
        }
        if (start < text.length()) entries.add(styleEntry(text, start, text.length(), level, headerEnd));
        return entries;
    }

    private static CharSequence styleEntry(String text, int start, int end, AppLogger.Level level, int headerEnd) {
        if (end > start && text.charAt(end - 1) == '\n') end--;
        if (level == null) return text.substring(start, end);
        var styled = new SpannableStringBuilder(text.substring(start, end));
        styled.setSpan(new ForegroundColorSpan(level.color), 0, Math.min(end, headerEnd) - start,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return new android.text.SpannedString(styled);
    }

    private void applyPage(int request, AppLogger.LogPage page, java.util.List<CharSequence> entries, boolean older) {
        reading = false;
        if (isDestroyed()) return;
        if (request == revision) {
            if (page == null) {
                if (!loaded) logEmpty.setText(R.string.ui_logs_load_failed);
            } else {
                boolean atEnd = !logList.canScrollVertically(1);
                boolean follow = !loaded || rows.isEmpty() || forceFollow || !older && autoScroll && atEnd;
                int first = logList.getFirstVisiblePosition();
                android.view.View child = logList.getChildAt(0);
                int top = child == null ? 0 : child.getTop() - logList.getPaddingTop();
                loaded = true;
                generation = page.generation();
                if (page.replace() || older) {
                    head = page.start();
                    hasOlder = page.hasOlder();
                }
                if (page.replace() || !older) tail = page.end();
                if (page.replace()) {
                    rows.clear();
                    rows.addAll(entries);
                } else if (older) rows.addAll(0, entries);
                else rows.addAll(entries);
                if (page.replace() || !entries.isEmpty()) {
                    adapter.notifyDataSetChanged();
                    if (follow) scrollToBottom();
                    else if (child != null) {
                        int desired = older && !page.replace() ? first + entries.size() : first;
                        logList.setSelectionFromTop(Math.min(desired, Math.max(0, rows.size() - 1)), top);
                    }
                }
                if (rows.isEmpty()) logEmpty.setText(R.string.ui_no_logs_yet);
                if (!older && page.hasNewer()) refreshPending = true;
                else if (!older) forceFollow = false;
            }
        }
        updateOlderControl();
        if (visible && refreshPending) refresh();
    }

    private void updateOlderControl() {
        loadingOlder.setVisibility(hasOlder ? android.view.View.VISIBLE : android.view.View.GONE);
        loadingOlder.setText(R.string.ui_logs_load_older);
    }

    private void scrollToBottom() {
        logList.setSelection(rows.size() - 1);
    }

    private void copyAllLogs() {
        reader.execute(() -> {
            try {
                String inline = AppLogger.inlineLogs(getApplicationContext(), MAX_INLINE_CLIPBOARD_BYTES);
                ClipData clip = inline == null ? fullLogClip() : ClipData.newPlainText("jimm-logs", inline);
                runOnUiThread(() -> copyToClipboard(clip, R.string.ui_logs_copied, R.string.ui_logs_copy_failed));
            } catch (java.io.IOException | RuntimeException ex) {
                android.util.Log.w("Jimm", "Could not prepare log for clipboard", ex);
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        Toast.makeText(this, R.string.ui_logs_copy_failed, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private ClipData fullLogClip() throws java.io.IOException {
        File directory = new File(getCacheDir(), "log-clipboard");
        if (!directory.mkdirs() && !directory.isDirectory()) {
            throw new java.io.IOException("Could not create log clipboard directory");
        }
        // Keep the clipboard payload outside Binder and replace it atomically on the next large copy.
        File file = new File(directory, "jimm-logs.txt");
        var snapshot = new android.util.AtomicFile(file);
        var out = snapshot.startWrite();
        try {
            AppLogger.writeSnapshot(getApplicationContext(), out);
            snapshot.finishWrite(out);
        } catch (java.io.IOException | RuntimeException ex) {
            snapshot.failWrite(out);
            throw ex;
        }
        var uri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".downloads", file);
        return new ClipData("jimm-logs", new String[]{"text/plain"}, new ClipData.Item(uri));
    }

    private void copyToClipboard(ClipData clip, int success, int failure) {
        if (isFinishing() || isDestroyed()) return;
        try {
            ClipboardManager manager = getSystemService(ClipboardManager.class);
            if (manager == null) throw new IllegalStateException("Clipboard unavailable");
            manager.setPrimaryClip(clip);
            Toast.makeText(this, success, Toast.LENGTH_SHORT).show();
        } catch (RuntimeException ex) {
            android.util.Log.w("Jimm", "Could not write to clipboard", ex);
            Toast.makeText(this, failure, Toast.LENGTH_LONG).show();
        }
    }

    private CharSequence selectedText() {
        for (int i = 0; i < logList.getChildCount(); i++) {
            if (!(logList.getChildAt(i) instanceof TextView text)) continue;
            int start = text.getSelectionStart();
            int end = text.getSelectionEnd();
            if (start >= 0 && end >= 0 && start != end) {
                return text.getText().subSequence(Math.min(start, end), Math.max(start, end));
            }
        }
        return null;
    }

    private void copySelectedText() {
        CharSequence selected = selectedText();
        if (selected == null) {
            Toast.makeText(this, R.string.ui_no_selected_text, Toast.LENGTH_SHORT).show();
        } else {
            copyToClipboard(ClipData.newPlainText("jimm-logs-selection", selected),
                    R.string.ui_selection_copied, R.string.ui_logs_copy_failed);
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
        reader.execute(() -> {
            try {
                File file = AppLogger.saveSnapshot(getApplicationContext());
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) showSavedPath(file.getAbsolutePath());
                });
            } catch (Exception ex) {
                AppLogger.logError("LOG", "Failed to save log snapshot", ex);
                runOnUiThread(() -> {
                    if (!isDestroyed()) Toast.makeText(this, getString(R.string.chat_export_error,
                            UiErrors.describe(this, ex)), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void showSavedPath(String path) {
        var dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_logs_file_saved)
                .setMessage(path)
                .setPositiveButton(R.string.ui_copy, null)
                .setNegativeButton(android.R.string.ok, null)
                .show();
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) message.setTextIsSelectable(true);
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v ->
                copyToClipboard(ClipData.newPlainText("jimm-log-path", path),
                        R.string.ui_logs_path_copied, R.string.ui_logs_path_copy_failed));
    }

    private void clearLogs() {
        reader.execute(() -> {
            AppLogger.clear(getApplicationContext());
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                reloadLatest();
                Toast.makeText(this, R.string.ui_logs_cleared, Toast.LENGTH_SHORT).show();
            });
        });
    }
}
