package org.jimm.android.ui;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.LocaleList;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ImageSpan;
import android.view.ViewGroup;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.Toast;


import org.jimm.android.R;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class ChatSmiles {
    private static final int TILE = 28;
    private static ChatSmiles instance;

    private record Smile(int id, String english, String russian, String token) { }

    private final Bitmap sheet;
    private final List<Smile> entries = new ArrayList<>();
    private final LinkedHashMap<String, Smile> aliases = new LinkedHashMap<>();
    private final Pattern pattern;

    public static synchronized ChatSmiles get(Context context) {
        if (instance == null) instance = new ChatSmiles(context);
        return instance;
    }

    private ChatSmiles(Context context) {
        sheet = BitmapFactory.decodeResource(context.getResources(), R.drawable.smiles);
        var alternateAliases = new LinkedHashMap<String, Smile>();
        try (var reader = new BufferedReader(new InputStreamReader(
                context.getResources().openRawResource(R.raw.smile_catalog), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                String[] fields = line.split("\\t");
                if (fields.length < 5) continue;
                int primaryEnd = 4 + Integer.parseInt(fields[3]);
                String token = fields[4];
                for (int i = 4; i < primaryEnd; i++) {
                    if (!aliases.containsKey(fields[i])) {
                        token = fields[i];
                        break;
                    }
                }
                var entry = new Smile(Integer.parseInt(fields[0]), fields[1], fields[2], token);
                entries.add(entry);
                for (int i = 4; i < primaryEnd; i++) aliases.putIfAbsent(fields[i], entry);
                for (int i = primaryEnd; i < fields.length; i++) alternateAliases.putIfAbsent(fields[i], entry);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Could not read the bundled smile catalog", ex);
        }
        alternateAliases.forEach(aliases::putIfAbsent);
        pattern = Pattern.compile("(?:[A-Za-z][A-Za-z0-9+.-]*://|www\\.)[^\\s<>]+|" +
                aliases.keySet().stream().sorted(Comparator.comparingInt(String::length).reversed())
                        .map(ChatSmiles::tokenPattern).collect(Collectors.joining("|")));
    }

    private static String tokenPattern(String token) {
        String prefix = Character.isLetterOrDigit(token.codePointAt(0)) ? "(?<![\\p{L}\\p{N}])" : "";
        String suffix = Character.isLetterOrDigit(token.codePointBefore(token.length())) ? "(?![\\p{L}\\p{N}])" : "";
        return prefix + Pattern.quote(token) + suffix;
    }

    public CharSequence render(Context context, String text) {
        var matcher = pattern.matcher(text);
        if (!matcher.find()) return text;
        var rendered = new SpannableString(text);
        do {
            Smile smile = aliases.get(matcher.group());
            if (smile != null) {
                rendered.setSpan(new ImageSpan(icon(smile.id(), dp(context, 22))),
                        matcher.start(), matcher.end(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        } while (matcher.find());
        return rendered;
    }

    public void showPicker(Context context, Consumer<String> insert) {
        LocaleList locales = context.getResources().getConfiguration().getLocales();
        boolean russian = "ru".equals(locales.get(0).getLanguage());
        GridView grid = new GridView(context);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(context, 48));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setAdapter(new android.widget.BaseAdapter() {
            @Override public int getCount() { return entries.size(); }
            @Override public Smile getItem(int position) { return entries.get(position); }
            @Override public long getItemId(int position) { return getItem(position).id(); }
            @Override public android.view.View getView(int position, android.view.View recycled, ViewGroup parent) {
                ImageView view = recycled instanceof ImageView image ? image : new ImageView(context);
                view.setLayoutParams(new GridView.LayoutParams(-1, dp(context, 48)));
                view.setScaleType(ImageView.ScaleType.CENTER);
                Smile smile = getItem(position);
                view.setImageDrawable(icon(smile.id(), dp(context, TILE)));
                view.setContentDescription(russian ? smile.russian() : smile.english());
                return view;
            }
        });
        var dialog = new MaterialAlertDialogBuilder(context).setTitle(R.string.ui_smiles)
                .setView(grid).setNegativeButton(android.R.string.cancel, null).create();
        grid.setOnItemClickListener((parent, view, position, id) -> {
            insert.accept(entries.get(position).token());
            dialog.dismiss();
        });
        grid.setOnItemLongClickListener((parent, view, position, id) -> {
            Smile smile = entries.get(position);
            Toast.makeText(context, russian ? smile.russian() : smile.english(), Toast.LENGTH_SHORT).show();
            return true;
        });
        dialog.show();
    }

    private Drawable icon(int id, int size) {
        int columns = sheet.getWidth() / TILE;
        int left = id % columns * TILE;
        int top = id / columns * TILE;
        var source = new Rect(left, top, left + TILE, top + TILE);
        Drawable drawable = new Drawable() {
            private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            @Override public int getIntrinsicWidth() { return size; }
            @Override public int getIntrinsicHeight() { return size; }
            @Override public void draw(Canvas canvas) { canvas.drawBitmap(sheet, source, getBounds(), paint); }
            @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
        drawable.setBounds(0, 0, size, size);
        return drawable;
    }

    private static int dp(Context context, int size) {
        return Math.round(context.getResources().getDisplayMetrics().density * size);
    }
}
