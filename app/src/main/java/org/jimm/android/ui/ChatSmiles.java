package org.jimm.android.ui;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Movie;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.ImageDecoder;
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

import androidx.preference.PreferenceManager;

import org.jimm.android.R;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class ChatSmiles {
    private static final int TILE = 28;
    private static ChatSmiles instance;
    private static String instanceSet;

    private record Smile(int id, String english, String russian, String token, int drawableId, String gifName) { }

    private final Bitmap sheet;
    private final List<Smile> entries = new ArrayList<>();
    private final LinkedHashMap<String, Smile> aliases = new LinkedHashMap<>();
    private final Pattern pattern;
    private final Map<String, byte[]> kolobokGifs = new HashMap<>();

    public static synchronized ChatSmiles get(Context context) {
        String selectedSet = PreferenceManager.getDefaultSharedPreferences(context)
                .getString("ui_smile_set", "classic");
        if (instance == null || !selectedSet.equals(instanceSet)) {
            instanceSet = selectedSet;
            instance = new ChatSmiles(context, selectedSet);
        }
        return instance;
    }

    public static synchronized void reload(Context context) {
        instance = null;
        get(context);
    }

    private ChatSmiles(Context context, String selectedSet) {
        var alternateAliases = new LinkedHashMap<String, Smile>();

        if ("kolobok".equals(selectedSet)) {
            sheet = null;
            loadKolobokGifs(context);
            loadKolobok(context, alternateAliases);
        } else {
            sheet = BitmapFactory.decodeResource(context.getResources(), R.drawable.smiles);
            loadClassic(context, alternateAliases);
        }

        entries.sort((a, b) -> Integer.compare(popularRank(a.english(), a.russian(), a.token()),
                popularRank(b.english(), b.russian(), b.token())));
        alternateAliases.forEach(aliases::putIfAbsent);
        pattern = Pattern.compile("(?:[A-Za-z][A-Za-z0-9+.-]*://|www\\.)[^\\s<>]+|" +
                aliases.keySet().stream().sorted(Comparator.comparingInt(String::length).reversed())
                        .map(ChatSmiles::tokenPattern).collect(Collectors.joining("|")));
    }


    private void loadKolobokGifs(Context context) {
        kolobokGifs.clear();
        try (var stream = context.getResources().openRawResource(R.raw.kolobok_hd);
             var zip = new ZipInputStream(stream)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory() || !entry.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".gif")) continue;
                String name = entry.getName();
                int slash = name.lastIndexOf('/');
                if (slash >= 0) name = name.substring(slash + 1);
                name = name.substring(0, name.length() - 4).toLowerCase(java.util.Locale.ROOT);
                var bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = zip.read(buffer)) != -1) {
                    bytes.write(buffer, 0, read);
                }
                kolobokGifs.put(name, bytes.toByteArray());
                zip.closeEntry();
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Could not read the bundled Kolobok archive", ex);
        }
    }

    private void loadClassic(Context context, LinkedHashMap<String, Smile> alternateAliases) {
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
                var entry = new Smile(Integer.parseInt(fields[0]), fields[1], fields[2], token, 0, null);
                entries.add(entry);
                for (int i = 4; i < primaryEnd; i++) aliases.putIfAbsent(fields[i], entry);
                for (int i = primaryEnd; i < fields.length; i++) alternateAliases.putIfAbsent(fields[i], entry);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Could not read the bundled smile catalog", ex);
        }
    }

    private void loadKolobok(Context context, LinkedHashMap<String, Smile> alternateAliases) {
        try (var reader = new BufferedReader(new InputStreamReader(
                context.getResources().openRawResource(R.raw.kolobok_catalog), StandardCharsets.UTF_8))) {
            int position = 0;
            for (String line; (line = reader.readLine()) != null;) {
                String[] fields = line.split("\\t");
                if (fields.length < 4) continue;
                int drawableId = context.getResources().getIdentifier(
                        "kolobok_" + fields[0].toLowerCase(java.util.Locale.ROOT),
                        "drawable", context.getPackageName());
                if (drawableId == 0) continue;

                String token = fields[3];
                var entry = new Smile(position++, fields[1], fields[2], token, drawableId,
                        fields[0].toLowerCase(java.util.Locale.ROOT));
                entries.add(entry);
                aliases.putIfAbsent(fields[3], entry);
                for (int i = 3; i < fields.length; i++) {
                    aliases.putIfAbsent(fields[i], entry);
                }
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Could not read the Kolobok smile catalog", ex);
        }
    }

    private static int popularRank(String english, String russian, String token) {
        String[] popular = {
                "Smile", "Улыбка", "Big Grin", "ШирокаяУлыбка", "Wink", "Подмигиваю",
                "Sad", "Грустный", "Crying", "Плачу", "Kiss", "Поцелуй",
                "Air Kiss", "Воздушный поцелуй", "Lol", "LOL", "Laugh",
                "Blush", "Смущение", "Angry", "Злой", "In Love", "Влюблен",
                "Cool", "Крутой", "Tongue", "Язык", "Surprised", "Удивление",
                "Devil", "Дьявол", "Tired", "Устал", "Thumbs Up", "Класс"
        };
        String key = (english + " " + russian + " " + token).toLowerCase(java.util.Locale.ROOT);
        for (int i = 0; i < popular.length; i++) {
            if (key.contains(popular[i].toLowerCase(java.util.Locale.ROOT))) return i;
        }
        return 1000;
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
                rendered.setSpan(new ImageSpan(icon(context, smile, dp(context, 22))),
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
            @Override public long getItemId(int position) { return getItem(position).drawableId(); }
            @Override public android.view.View getView(int position, android.view.View recycled, ViewGroup parent) {
                ImageView view = recycled instanceof ImageView image ? image : new ImageView(context);
                view.setLayoutParams(new GridView.LayoutParams(-1, dp(context, 48)));
                view.setScaleType(ImageView.ScaleType.CENTER);
                Smile smile = getItem(position);
                view.setImageDrawable(icon(context, smile, dp(context, TILE)));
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

    private Drawable icon(Context context, Smile smile, int size) {
        if (smile.gifName() != null) {
            byte[] gif = kolobokGifs.get(smile.gifName());
            if (gif != null) {
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    try {
                        ImageDecoder.Source source = ImageDecoder.createSource(ByteBuffer.wrap(gif));
                        Drawable animated = ImageDecoder.decodeDrawable(source);
                        if (animated instanceof AnimatedImageDrawable drawable) {
                            drawable.setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
                            int width = drawable.getIntrinsicWidth();
                            int height = drawable.getIntrinsicHeight();
                            if (width > 0 && height > 0) {
                                float scale = Math.min((float) size / width, (float) size / height);
                                int trimmedWidth = Math.max(1, Math.round(width * scale * 0.94f));
                            int trimmedHeight = Math.max(1, Math.round(height * scale * 0.94f));
                            drawable.setBounds((size - trimmedWidth) / 2, (size - trimmedHeight) / 2,
                                    (size + trimmedWidth) / 2, (size + trimmedHeight) / 2);
                            } else {
                                int inset = Math.max(1, Math.round(size * 0.03f));
            drawable.setBounds(inset, inset, size - inset, size - inset);
                            }
                            drawable.start();
                            return drawable;
                        }
                    } catch (IOException ex) {
                        // Fall through to Movie decoder for malformed or unsupported GIF data.
                    }
                }
                Movie movie = Movie.decodeByteArray(gif, 0, gif.length);
                if (movie != null && movie.width() > 0 && movie.height() > 0) {
                    return new GifDrawable(movie, size);
                }
            }
        }
        if (smile.drawableId() != 0) {
            Drawable drawable = context.getDrawable(smile.drawableId());
            if (drawable == null) return new android.graphics.drawable.ColorDrawable(0);
            drawable = drawable.mutate();
            drawable.setBounds(0, 0, size, size);
            return drawable;
        }
        return classicIcon(smile.id(), size);
    }


    private static final class GifDrawable extends Drawable {
        private final Movie movie;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private long startTime;

        GifDrawable(Movie movie, int size) {
            this.movie = movie;
            setBounds(0, 0, size, size);
        }

        @Override public void draw(Canvas canvas) {
            if (startTime == 0) startTime = android.os.SystemClock.uptimeMillis();
            int duration = movie.duration();
            int time = duration > 0
                    ? (int) ((android.os.SystemClock.uptimeMillis() - startTime) % duration)
                    : 0;
            movie.setTime(time);

            Rect bounds = getBounds();
            float scale = Math.min((float) bounds.width() / movie.width(),
                    (float) bounds.height() / movie.height());
            float x = bounds.left + (bounds.width() - movie.width() * scale) / 2f;
            float y = bounds.top + (bounds.height() - movie.height() * scale) / 2f;
            canvas.save();
            canvas.translate(x, y);
            canvas.scale(scale, scale);
            movie.draw(canvas, 0, 0, paint);
            canvas.restore();

            scheduleSelf(this::invalidateSelf, android.os.SystemClock.uptimeMillis() + 33);
        }

        @Override public int getIntrinsicWidth() { return getBounds().width(); }
        @Override public int getIntrinsicHeight() { return getBounds().height(); }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private Drawable classicIcon(int id, int size) {
        int columns = sheet.getWidth() / TILE;
        int left = id % columns * TILE;
        int top = id / columns * TILE;
        var source = new Rect(left + 1, top + 1, left + TILE - 1, top + TILE - 1);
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
