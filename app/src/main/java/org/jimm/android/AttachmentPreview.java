package org.jimm.android;

import android.net.Uri;
import android.provider.OpenableColumns;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.jimm.android.model.Contact;
import org.jimm.android.ui.AttachmentImages;

import java.util.ArrayList;
import java.util.List;

final class AttachmentPreview {
    record FileInfo(Uri uri, String name, long bytes, boolean image) {}

    private AttachmentPreview() {}

    static void show(AppCompatActivity activity, String account, Contact contact, List<Uri> files, java.util.function.Consumer<List<FileInfo>> send) {
        show(activity, account, contact, files, send, () -> {});
    }

    static void show(AppCompatActivity activity, String account, Contact contact, List<Uri> files, java.util.function.Consumer<List<FileInfo>> send, Runnable cancel) {
        new Thread(() -> {
            var details = new ArrayList<FileInfo>();
            for (Uri uri : files) details.add(info(activity, uri));
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                var layout = new LinearLayout(activity);
                layout.setOrientation(LinearLayout.VERTICAL);
                int gap = Math.round(16 * activity.getResources().getDisplayMetrics().density);
                layout.setPadding(gap, 0, gap, gap);
                var recipient = new TextView(activity);
                recipient.setText(activity.getString(R.string.attachment_recipient, account,
                        Contact.labelWithUin(contact.getUin(), contact.getName())));
                layout.addView(recipient);
                long total = 0;
                boolean unknown = false;
                for (FileInfo file : details) {
                    var name = new TextView(activity);
                    name.setPadding(0, gap, 0, 0);
                    String size = file.bytes() < 0 ? activity.getString(R.string.attachment_unknown_size)
                            : android.text.format.Formatter.formatFileSize(activity, file.bytes());
                    name.setText(file.name() + " · " + size);
                    layout.addView(name);
                    if (file.image()) {
                        var image = new ImageView(activity);
                        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        layout.addView(image, new LinearLayout.LayoutParams(gap * 9, gap * 6));
                        AttachmentImages.bind(image, file.uri());
                    }
                    if (file.bytes() < 0) unknown = true;
                    else total += file.bytes();
                }
                var scroll = new android.widget.ScrollView(activity);
                scroll.addView(layout);
                long bytes = unknown ? -1 : total;
                new MaterialAlertDialogBuilder(activity).setTitle(R.string.attachment_preview)
                        .setView(scroll).setNegativeButton(android.R.string.cancel, (dialog, which) -> cancel.run())
                        .setOnCancelListener(dialog -> cancel.run())
                        .setPositiveButton(R.string.ui_send, (dialog, which) ->
                                FilePreferences.confirmMetered(activity, bytes, () -> send.accept(details), cancel)).show();
            });
        }, "attachment-preview").start();
    }

    static FileInfo info(android.content.Context context, Uri uri) {
        var resolver = context.getContentResolver();
        String name = context.getString(R.string.attachment_unnamed);
        long bytes = -1;
        String mime = null;
        try (var cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (nameColumn >= 0 && !cursor.isNull(nameColumn)) name = cursor.getString(nameColumn);
                if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) bytes = cursor.getLong(sizeColumn);
            }
            mime = resolver.getType(uri);
        } catch (RuntimeException ignored) {
            // Some document providers omit metadata.
        }
        return new FileInfo(uri, name, bytes, mime != null && mime.startsWith("image/") || AttachmentImages.imageName(name));
    }
}
