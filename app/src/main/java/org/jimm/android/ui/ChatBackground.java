package org.jimm.android.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;

import androidx.appcompat.content.res.AppCompatResources;
import androidx.preference.PreferenceManager;

import org.jimm.android.R;

import java.util.Random;

public final class ChatBackground {
    public static final String PREFERENCE_KEY = "ui_chat_texture";
    public static final String OVERRIDES_PREFERENCES = "chat_texture_overrides";

    private ChatBackground() { }

    public static void apply(View view, String chatKey) {
        var context = view.getContext();
        String texture = PreferenceManager.getDefaultSharedPreferences(context)
                .getString(PREFERENCE_KEY, "none");
        if (chatKey != null) {
            texture = context.getSharedPreferences(OVERRIDES_PREFERENCES, android.content.Context.MODE_PRIVATE)
                    .getString(chatKey, texture);
        }
        if ("none".equals(texture)) {
            view.setBackgroundResource(R.drawable.bg_chat_screen);
            return;
        }
        float density = context.getResources().getDisplayMetrics().density;
        int tileSize = Math.max(12, Math.round(48 * density));
        boolean illustrated = switch (texture) {
            case "hearts", "bears", "cats", "rabbits", "space" -> true;
            default -> false;
        };
        if (illustrated) tileSize *= 2;
        Bitmap tile = Bitmap.createBitmap(tileSize, tileSize, Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(tile);
        canvas.scale(tileSize / 48f, tileSize / 48f);
        var paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        switch (texture) {
            case "paper" -> {
                var grain = new Random(7);
                for (int i = 0; i < 260; i++) {
                    paint.setColor(Color.argb(12 + grain.nextInt(16), 122, 128, 132));
                    canvas.drawCircle(grain.nextFloat() * 48, grain.nextFloat() * 48,
                            0.3f + grain.nextFloat() * 0.45f, paint);
                }
            }
            case "dots" -> {
                paint.setColor(Color.argb(55, 74, 129, 169));
                for (int y = 6; y < 48; y += 12) {
                    for (int x = 6; x < 48; x += 12) canvas.drawCircle(x, y, 0.9f, paint);
                }
            }
            case "linen" -> {
                paint.setColor(Color.argb(38, 110, 125, 135));
                paint.setStrokeWidth(1f);
                for (int n = 1; n < 48; n += 3) {
                    canvas.drawLine(n, 0, n, 48, paint);
                    canvas.drawLine(0, n + 1, 48, n + 1, paint);
                }
            }
            case "grid" -> {
                paint.setColor(Color.argb(44, 99, 145, 177));
                paint.setStrokeWidth(0.7f);
                for (int n = 0; n < 48; n += 12) {
                    canvas.drawLine(n, 0, n, 48, paint);
                    canvas.drawLine(0, n, 48, n, paint);
                }
            }
            case "diagonal" -> {
                paint.setColor(Color.argb(28, 93, 134, 168));
                paint.setStrokeWidth(1.7f);
                for (int n = -48; n <= 48; n += 12) canvas.drawLine(n, 48, n + 48, 0, paint);
            }
            case "waves" -> {
                paint.setColor(Color.argb(52, 94, 140, 180));
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(0.8f);
                for (int y = 6; y < 48; y += 12) {
                    Path wave = new Path();
                    wave.moveTo(0, y);
                    for (int x = 0; x < 48; x += 16) {
                        wave.cubicTo(x + 4, y - 4, x + 12, y + 4, x + 16, y);
                    }
                    canvas.drawPath(wave, paint);
                }
            }
            case "diamonds" -> {
                paint.setColor(Color.argb(46, 113, 132, 170));
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(0.8f);
                for (int y = 0; y <= 48; y += 24) {
                    for (int x = 0; x <= 48; x += 24) {
                        Path diamond = new Path();
                        diamond.moveTo(x, y - 8);
                        diamond.lineTo(x + 8, y);
                        diamond.lineTo(x, y + 8);
                        diamond.lineTo(x - 8, y);
                        diamond.close();
                        canvas.drawPath(diamond, paint);
                    }
                }
            }
            case "terrazzo" -> {
                var pieces = new Random(11);
                int[] tones = {0x3B738BAD, 0x335B8792, 0x31AA8670};
                for (int i = 0; i < 21; i++) {
                    paint.setColor(tones[i % tones.length]);
                    float x = 2 + pieces.nextFloat() * 43;
                    float y = 2 + pieces.nextFloat() * 43;
                    Path chip = new Path();
                    chip.moveTo(x - 1.5f, y);
                    chip.lineTo(x + 0.4f, y - 1.4f);
                    chip.lineTo(x + 1.8f, y + 0.3f);
                    chip.lineTo(x + 0.5f, y + 1.4f);
                    chip.close();
                    canvas.drawPath(chip, paint);
                }
            }
            case "stars" -> {
                paint.setColor(Color.argb(57, 110, 142, 175));
                var positions = new Random(21);
                for (int i = 0; i < 18; i++) {
                    float x = 2 + positions.nextFloat() * 44;
                    float y = 2 + positions.nextFloat() * 44;
                    canvas.drawCircle(x, y, i % 6 == 0 ? 1f : 0.45f, paint);
                    if (i % 6 == 0) {
                        canvas.drawLine(x - 1.8f, y, x + 1.8f, y, paint);
                        canvas.drawLine(x, y - 1.8f, x, y + 1.8f, paint);
                    }
                }
            }
            case "hearts", "bears", "cats", "rabbits", "space" -> drawMotifs(canvas, paint, texture);
            default -> {
                view.setBackgroundResource(R.drawable.bg_chat_screen);
                return;
            }
        }
        var pattern = new BitmapDrawable(context.getResources(), tile);
        pattern.setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        view.setBackground(new LayerDrawable(new android.graphics.drawable.Drawable[]{
                AppCompatResources.getDrawable(context, R.drawable.bg_chat_screen), pattern
        }));
    }

    private static void drawMotifs(Canvas canvas, Paint paint, String texture) {
        paint.setColor(Color.argb(120, 105, 135, 174));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(0.65f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        canvas.save();
        canvas.translate(13, 14);
        canvas.rotate(-16);
        drawMotif(canvas, paint, texture);
        canvas.restore();
        canvas.save();
        canvas.translate(35, 34);
        canvas.rotate(18);
        drawMotif(canvas, paint, texture);
        canvas.restore();
        canvas.drawCircle(35, 10, 0.9f, paint);
        canvas.drawCircle(12, 38, 0.9f, paint);
        canvas.drawLine(23, 24, 27, 24, paint);
        canvas.drawLine(25, 22, 25, 26, paint);
    }

    private static void drawMotif(Canvas canvas, Paint paint, String texture) {
        switch (texture) {
            case "hearts" -> {
                Path heart = new Path();
                heart.moveTo(0, 6);
                heart.cubicTo(-17, -5, -4, -11, 0, -4);
                heart.cubicTo(4, -11, 17, -5, 0, 6);
                heart.close();
                canvas.drawPath(heart, paint);
            }
            case "space" -> {
                canvas.drawCircle(0, 0, 5, paint);
                canvas.drawOval(-9, -2, 9, 2, paint);
            }
            default -> {
                switch (texture) {
                    case "bears" -> {
                        canvas.drawArc(-8, -8, -2, -2, 144, 216, false, paint);
                        canvas.drawArc(2, -8, 8, -2, 180, 216, false, paint);
                    }
                    case "rabbits" -> {
                        canvas.drawOval(-5, -12, -1, -3, paint);
                        canvas.drawOval(1, -12, 5, -3, paint);
                    }
                    case "cats" -> {
                        Path ears = new Path();
                        ears.moveTo(-6, -2);
                        ears.lineTo(-6, -8);
                        ears.lineTo(-2, -4);
                        ears.moveTo(2, -4);
                        ears.lineTo(6, -8);
                        ears.lineTo(6, -2);
                        canvas.drawPath(ears, paint);
                        canvas.drawLine(-9, 1, -5, 2, paint);
                        canvas.drawLine(5, 2, 9, 1, paint);
                    }
                }
                canvas.drawOval(-7, -4, 7, 6, paint);
                canvas.drawCircle(-2.5f, 0, 0.4f, paint);
                canvas.drawCircle(2.5f, 0, 0.4f, paint);
                canvas.drawArc(-2, 0.5f, 2, 3.5f, 25, 130, false, paint);
            }
        }
    }
}
