package org.jimm.android;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.jimm.android.model.Contact;
import org.jimm.android.net.FileTransfers;
import org.jimm.android.net.GroupChats;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class ShareToChatActivity extends AppCompatActivity {
    private enum TextResult { NONE, PENDING, QUEUED, SENT, UNCONFIRMED }
    private record FileResult(AttachmentPreview.FileInfo file, boolean queued) {}
    private record Report(TextResult text, List<FileResult> files, boolean running) {
        boolean canRetry() {
            return text == TextResult.PENDING || files.stream().anyMatch(file -> !file.queued());
        }
    }

    public static final class ShareJob extends androidx.lifecycle.ViewModel {
        private record Target(String account, String profile, String scope, Contact contact, String text) {}
        private final androidx.lifecycle.MutableLiveData<Report> report = new androidx.lifecycle.MutableLiveData<>();
        private Target target;
        private Report current;

        void start(android.content.Context context, String account, String profile, String scope, Contact contact,
                   List<AttachmentPreview.FileInfo> files, String text) {
            if (target != null) return;
            target = new Target(account, profile, scope, contact, text);
            var results = new ArrayList<FileResult>();
            for (var file : files) results.add(new FileResult(file, false));
            current = new Report(text.isEmpty() ? TextResult.NONE : TextResult.PENDING, results, false);
            retry(context);
        }

        void retry(android.content.Context context) {
            if (current == null || current.running() || !current.canRetry()) return;
            var app = context.getApplicationContext();
            var previous = current;
            update(new Report(previous.text(), previous.files(), true));
            new Thread(() -> {
                TextResult text = previous.text();
                if (text == TextResult.PENDING && targetAvailable(app)) text = sendText(app);
                var files = new ArrayList<FileResult>();
                for (FileResult result : previous.files()) {
                    if (result.queued() || !targetAvailable(app)) files.add(result);
                    else files.add(new FileResult(result.file(), queueFile(app, result.file())));
                }
                Report finished = new Report(text, files, false);
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> update(finished));
            }, "share-to-chat").start();
        }

        private boolean targetAvailable(android.content.Context context) {
            AppState state = AppState.get(context);
            return target.profile().equals(AccountStore.profile(context))
                    && target.scope().equals(state.historyScope()) && state.isConnected();
        }

        private TextResult sendText(android.content.Context context) {
            boolean direct = false;
            try {
                var gateway = IcqGateway.get(context);
                var recipient = target.contact().getUin();
                if (new GroupChats(context, target.scope()).contains(recipient)) {
                    if (GroupDialogPassword.configured(context, target.profile(), recipient)) {
                        byte[] secret = GroupDialogPassword.read(context, target.profile(), recipient);
                        try {
                            String payload = org.jimm.android.net.GroupProtectedText.encrypt(recipient, target.account(),
                                    secret, target.text());
                            direct = true;
                            gateway.sendProtectedGroup(target.account(), target.scope(), recipient, payload);
                        } finally {
                            java.util.Arrays.fill(secret, (byte) 0);
                        }
                    } else {
                        direct = true;
                        gateway.sendGroupCommand(target.account(), target.scope(), recipient, "%MESSAGE:" + target.text());
                    }
                } else {
                    String protectedText = org.jimm.android.net.ChatProtection.encrypt(context, recipient, target.text());
                    if (protectedText == null) {
                        gateway.sendSharedText(target.account(), target.profile(), target.scope(), recipient, target.text());
                        return TextResult.QUEUED;
                    }
                    direct = true;
                    gateway.sendQipProtected(target.account(), target.scope(), recipient, protectedText);
                }
                return TextResult.SENT;
            } catch (IOException | java.security.GeneralSecurityException | RuntimeException error) {
                org.jimm.android.logging.AppLogger.logWarn("FILE", "Could not submit shared text", error);
                return direct ? TextResult.UNCONFIRMED : TextResult.PENDING;
            }
        }

        private boolean queueFile(android.content.Context context, AttachmentPreview.FileInfo file) {
            Uri staged = null;
            boolean queued = false;
            try {
                staged = SharedAttachmentStorage.stage(context, file.uri(), file.name(), () -> false);
                if (targetAvailable(context)) {
                    queued = FileTransfers.enqueue(context, target.profile(), target.contact(), staged, file.name());
                }
            } catch (IOException | RuntimeException error) {
                org.jimm.android.logging.AppLogger.logWarn("FILE", "Could not queue a shared file", error);
            } finally {
                if (staged != null && !queued) SharedAttachmentStorage.delete(context, staged);
            }
            return queued;
        }

        private void update(Report value) {
            current = value;
            report.setValue(value);
        }
    }

    private ShareJob job;
    private androidx.appcompat.app.AlertDialog resultDialog;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        job = new androidx.lifecycle.ViewModelProvider(this).get(ShareJob.class);
        job.report.observe(this, this::showReport);
        if (job.target != null) return;
        var intent = getIntent();
        String action = intent.getAction();
        if (!Intent.ACTION_SEND.equals(action) && !Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            finish();
            return;
        }
        var files = new java.util.LinkedHashSet<Uri>();
        if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            List<Uri> streams = androidx.core.content.IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri.class);
            if (streams != null) files.addAll(streams);
        } else {
            var stream = androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri.class);
            if (stream != null) files.add(stream);
        }
        var clip = intent.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri uri = clip.getItemAt(i).getUri();
                if (uri != null) files.add(uri);
            }
        }
        files.removeIf(uri -> uri == null || !"content".equals(uri.getScheme())
                || (getPackageName() + ".downloads").equals(uri.getAuthority()));
        CharSequence suppliedText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        String text = suppliedText == null ? "" : suppliedText.toString().trim();
        if (files.isEmpty() && text.isEmpty()) {
            finish();
            return;
        }
        AppState app = AppState.get(this);
        String account = account();
        String scope = app.historyScope();
        String profile = AccountStore.profile(this);
        if (account.isEmpty() || !app.isConnected()) {
            fail(R.string.ui_connect_first);
            return;
        }
        var groups = GroupChats.active(this);
        var recipients = new ArrayList<Contact>();
        for (Contact contact : app.getContacts()) {
            String uin = contact.getUin();
            if (uin.equals(account)) continue;
            if (groups.contains(uin) ? files.isEmpty() && !groups.closed(uin) : contact.getServerItemId() > 0) {
                recipients.add(contact);
            }
        }
        recipients.sort(java.util.Comparator.comparing(Contact::getName, String.CASE_INSENSITIVE_ORDER));
        if (recipients.isEmpty()) {
            fail(R.string.share_no_contacts);
            return;
        }
        String[] labels = recipients.stream().map(contact -> Contact.labelWithUin(contact.getUin(), contact.getName()))
                .toArray(String[]::new);
        var dialog = new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.share_recipient, account))
                .setItems(labels, (ignored, which) -> {
                    Contact contact = recipients.get(which);

                    if (files.isEmpty()) {
                        new MaterialAlertDialogBuilder(this).setTitle(getString(R.string.attachment_recipient, account, labels[which]))
                                .setMessage(text).setPositiveButton(R.string.ui_send, (d, w) -> send(account, profile, scope, contact, java.util.Collections.emptyList(), text))
                                .setNegativeButton(android.R.string.cancel, (d, w) -> finish())
                                .setOnCancelListener(d -> finish()).show();
                    } else {
                        AttachmentPreview.show(this, account, contact, new ArrayList<>(files), details -> send(account, profile, scope, contact, details, text), this::finish);
                    }
                }).setNegativeButton(android.R.string.cancel, (d, w) -> finish())
                .setOnCancelListener(d -> finish()).create();
        dialog.show();
    }

    private String account() {
        return PreferenceManager.getDefaultSharedPreferences(this).getString("acc_uin", "").trim();
    }

    private void send(String account, String profile, String scope, Contact contact,
                      List<AttachmentPreview.FileInfo> files, String text) {
        job.start(this, account, profile, scope, contact, files, text);
    }

    private void showReport(Report report) {
        if (isFinishing() || isDestroyed()) return;
        if (resultDialog != null) resultDialog.dismiss();
        var dialog = new MaterialAlertDialogBuilder(this);
        if (report.running()) {
            resultDialog = dialog.setMessage(R.string.share_preparing).setCancelable(false).show();
            return;
        }

        var lines = new ArrayList<String>();
        int textLabel = switch (report.text()) {
            case NONE -> 0;
            case PENDING -> R.string.share_text_pending;
            case QUEUED -> R.string.share_text_queued;
            case SENT -> R.string.share_text_sent;
            case UNCONFIRMED -> R.string.share_text_unconfirmed;
        };
        if (textLabel != 0) lines.add(getString(textLabel));
        for (FileResult file : report.files()) {
            lines.add(getString(file.queued() ? R.string.share_file_queued : R.string.share_file_pending,
                    file.file().name()));
        }
        dialog.setTitle(R.string.share_result).setMessage(android.text.TextUtils.join("\n", lines))
                .setNegativeButton(android.R.string.cancel, (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .setNeutralButton(R.string.share_open_chat, (d, w) -> openChat());
        if (report.canRetry()) dialog.setPositiveButton(R.string.share_retry_pending, (d, w) -> job.retry(this));
        resultDialog = dialog.show();
    }

    private void openChat() {
        if (job.target.profile().equals(AccountStore.profile(this))
                && job.target.scope().equals(AppState.get(this).historyScope())) {
            startActivity(new Intent(this, ChatActivity.class)
                    .putExtra(ChatActivity.EXTRA_CONTACT_UIN, job.target.contact().getUin()));
        }
        finish();
    }

    @Override protected void onDestroy() {
        if (resultDialog != null) resultDialog.dismiss();
        super.onDestroy();
    }

    private void fail(int message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        finish();
    }
}
