package org.jimm.android.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.webkit.MimeTypeMap;
import android.widget.ImageView;

import org.jimm.android.net.FileTransfers;

public final class AttachmentImages {
    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final java.util.concurrent.Executor WORKER = new java.util.concurrent.ThreadPoolExecutor(
            2, 2, 0, java.util.concurrent.TimeUnit.MILLISECONDS,
            new java.util.concurrent.ArrayBlockingQueue<>(24));
    // Accessed only from the main thread. The queue never owns an Activity or row View.
    private static final java.util.Map<String, java.util.Set<ImageView>> WAITING = new java.util.HashMap<>();
    private record Failure(long time, boolean unavailable) {}
    private static final android.util.LruCache<String, Failure> FAILURES = new android.util.LruCache<>(128);
    private static final android.util.LruCache<String, Bitmap> CACHE = new android.util.LruCache<>(3 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };

    private AttachmentImages() {}

    public static boolean imageName(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0) return false;
        String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT));
        return mime != null && mime.startsWith("image/");
    }

    public static void bind(ImageView view, FileTransfers.Row row) {
        Context app = view.getContext().getApplicationContext();
        String key = row == null ? null : "transfer:" + row.id();
        bind(view, key, () -> FileTransfers.openableUri(app, row), true);
    }

    public static void bind(ImageView view, Uri uri) {
        bind(view, uri == null ? null : uri.toString(), () -> uri, false);
    }

    public static void bindAttachment(ImageView view, Uri uri) {
        Context app = view.getContext().getApplicationContext();
        bind(view, uri.toString(), () -> FileTransfers.attachmentUri(app, uri), true);
    }

    private static void bind(ImageView view, String key, java.util.function.Supplier<Uri> source, boolean showUnavailable) {
        boolean same = java.util.Objects.equals(key, view.getTag());
        if (!same) {
            view.setTag(key);
            showUnavailable(view, false);
        }
        Bitmap cached = key == null ? null : CACHE.get(key);
        if (cached != null) {
            if (!same || view.getVisibility() != android.view.View.VISIBLE) view.setImageBitmap(cached);
            view.setVisibility(android.view.View.VISIBLE);
            return;
        }
        if (!same || key == null) {
            view.setImageDrawable(null);
            view.setVisibility(android.view.View.GONE);
        }
        if (key == null) return;
        Failure failure = FAILURES.get(key);
        if (failure != null && android.os.SystemClock.elapsedRealtime() - failure.time() < 5000) {
            showUnavailable(view, failure.unavailable());
            return;
        }
        var waiting = WAITING.get(key);
        if (waiting != null) {
            waiting.add(view);
            return;
        }
        waiting = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
        waiting.add(view);
        WAITING.put(key, waiting);
        Context context = view.getContext().getApplicationContext();
        try {
            WORKER.execute(() -> {
                Bitmap bitmap = null;
                boolean missing = false;
                try {
                    Uri uri = source.get();
                    if (uri != null) {
                        bitmap = decode(context, uri);
                        if (bitmap == null && android.os.Build.VERSION.SDK_INT >= 29
                                && "content".equals(uri.getScheme())) {
                            String mime = context.getContentResolver().getType(uri);
                            if (mime != null && mime.startsWith("image/")) {
                                try {
                                    bitmap = context.getContentResolver().loadThumbnail(uri,
                                            new android.util.Size(384, 384), null);
                                } catch (java.io.IOException ignored) {
                                    // Some image providers do not supply a preview.
                                }
                            }
                        }
                    } else missing = true;
                } catch (java.io.IOException | RuntimeException ignored) {
                    missing = true;
                }
                Bitmap result = bitmap;
                boolean unavailable = showUnavailable && missing;
                MAIN.post(() -> complete(key, result, unavailable));
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            WAITING.remove(key);
            var target = new java.lang.ref.WeakReference<>(view);
            MAIN.postDelayed(() -> {
                ImageView current = target.get();
                if (current != null && current.isAttachedToWindow() && key.equals(current.getTag())) {
                    bind(current, key, source, showUnavailable);
                }
            }, 200);
        }
    }

    private static void complete(String key, Bitmap bitmap, boolean unavailable) {
        var waiting = WAITING.remove(key);
        if (bitmap == null) {
            FAILURES.put(key, new Failure(android.os.SystemClock.elapsedRealtime(), unavailable));
            if (waiting != null) {
                for (ImageView view : waiting) {
                    if (key.equals(view.getTag())) showUnavailable(view, unavailable);
                }
            }
            return;
        }
        CACHE.put(key, bitmap);
        if (waiting == null) return;
        for (ImageView view : waiting) {
            if (key.equals(view.getTag())) {
                view.setImageBitmap(bitmap);
                view.setVisibility(android.view.View.VISIBLE);
            }
        }
    }

    private static void showUnavailable(ImageView view, boolean unavailable) {
        if (view.getId() != org.jimm.android.R.id.chatAttachmentThumbnail
                || !(view.getParent() instanceof android.view.ViewGroup parent)) return;
        var label = parent.findViewById(org.jimm.android.R.id.chatAttachmentUnavailable);
        if (label != null) label.setVisibility(unavailable ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    private static Bitmap decode(Context context, Uri uri) throws java.io.IOException {
        var resolver = context.getContentResolver();
        var options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (var input = resolver.openInputStream(uri)) {
            if (input == null) throw new java.io.FileNotFoundException();
            BitmapFactory.decodeStream(input, null, options);
        }
        if (options.outWidth < 1 || options.outHeight < 1) return null;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 384) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        try (var input = resolver.openInputStream(uri)) {
            return input == null ? null : BitmapFactory.decodeStream(input, null, options);
        }
    }
}
