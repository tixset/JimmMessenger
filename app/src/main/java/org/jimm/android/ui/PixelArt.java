package org.jimm.android.ui;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.widget.ImageView;

public final class PixelArt {
    private PixelArt() {
    }

    public static BitmapDrawable drawable(Resources resources, Bitmap source, int size) {
        if (source == null) return null;
        float scale = (float) size / Math.max(source.getWidth(), source.getHeight());
        Bitmap scaled = Bitmap.createScaledBitmap(source,
                Math.max(1, Math.round(source.getWidth() * scale)),
                Math.max(1, Math.round(source.getHeight() * scale)), false);
        BitmapDrawable drawable = new BitmapDrawable(resources, scaled);
        drawable.setTargetDensity(scaled.getDensity());
        drawable.setFilterBitmap(false);
        return drawable;
    }

    public static void setPixelIcon(ImageView view, Bitmap source, int size) {
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setImageDrawable(drawable(view.getResources(), source, size));
    }

    public static void setPixelIcon(ImageView view, Bitmap src) {
        if (view == null || src == null) {
            return;
        }

        int target = 0;
        if (view.getLayoutParams() != null) {
            target = Math.max(view.getLayoutParams().width, view.getLayoutParams().height);
        }

        Bitmap out = src;
        if (target > 0 && src.getWidth() > 0 && src.getHeight() > 0) {
            int scale = Math.max(1, target / src.getWidth());
            int outW = src.getWidth() * scale;
            int outH = src.getHeight() * scale;
            if (outW != src.getWidth() || outH != src.getHeight()) {
                out = Bitmap.createScaledBitmap(src, outW, outH, false);
            }
        }

        view.setScaleType(ImageView.ScaleType.CENTER);
        BitmapDrawable drawable = new BitmapDrawable(view.getResources(), out);
        drawable.setTargetDensity(out.getDensity());
        drawable.setFilterBitmap(false);
        view.setImageDrawable(drawable);
    }
}
