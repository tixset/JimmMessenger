package org.jimm.android.ui;

import android.graphics.Bitmap;
import android.widget.ImageView;

public final class PixelArt {
    private PixelArt() {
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
        view.setImageBitmap(out);
    }
}
