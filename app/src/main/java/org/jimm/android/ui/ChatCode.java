package org.jimm.android.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.TypefaceSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.color.MaterialColors;
import org.jimm.android.R;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

final class ChatCode {
    private static final Pattern CODE = Pattern.compile("(?<!`)```(?!`)([\\s\\S]+?)(?<!`)```(?!`)"
            + "|(?<!`)`([^`\\r\\n]+)`(?!`)");

    private static final Pattern MENTION = Pattern.compile("(?<![\\p{L}\\p{N}_@])@([0-9]{1,10})(?![\\p{L}\\p{N}_])");

    private record Part(String text, int delimiter) {}

    private ChatCode() {}

    static void render(TextView body, LinearLayout blocks, String text, int alignment, boolean group) {
        blocks.removeAllViews();
        if (text.indexOf('`') < 0) {
            blocks.setVisibility(View.GONE);
            body.setVisibility(View.VISIBLE);
            setLinks(body, false);
            body.setText(renderText(body.getContext(), text, group));
            return;
        }

        List<Part> parts = parse(text);
        boolean hasBlock = parts.stream().anyMatch(part -> part.delimiter() == 3);
        blocks.setVisibility(hasBlock ? View.VISIBLE : View.GONE);
        body.setVisibility(hasBlock ? View.GONE : View.VISIBLE);
        if (!hasBlock) {
            renderInline(body, parts, group);
            return;
        }

        var inline = new ArrayList<Part>();
        for (Part part : parts) {
            if (part.delimiter() == 3) {
                addInline(blocks, body, inline, alignment, group);
                addBlock(blocks, part.text(), body.getTextSize());
            } else {
                inline.add(part);
            }
        }
        addInline(blocks, body, inline, alignment, group);
    }

    private static List<Part> parse(String text) {
        var parts = new ArrayList<Part>();
        var match = CODE.matcher(text);
        int start = 0;
        while (match.find()) {
            if (start < match.start()) parts.add(new Part(text.substring(start, match.start()), 0));
            String block = match.group(1);
            if (block == null) {
                parts.add(new Part(match.group(2), 1));
            } else {
                if (block.startsWith("\r\n")) block = block.substring(2);
                else if (block.startsWith("\n")) block = block.substring(1);
                if (block.endsWith("\r\n")) block = block.substring(0, block.length() - 2);
                else if (block.endsWith("\n")) block = block.substring(0, block.length() - 1);
                parts.add(new Part(block, 3));
            }
            start = match.end();
        }
        if (start < text.length()) parts.add(new Part(text.substring(start), 0));
        return parts;
    }

    private static void addInline(LinearLayout blocks, TextView template, List<Part> inline, int alignment, boolean group) {
        if (inline.stream().anyMatch(part -> !part.text().chars().allMatch(Character::isWhitespace))) {
            var text = new TextView(blocks.getContext());
            text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, template.getTextSize());
            text.setTextColor(template.getCurrentTextColor());
            text.setTypeface(template.getTypeface());
            text.setTextAlignment(alignment);
            blocks.addView(text, new LinearLayout.LayoutParams(-1, -2));
            renderInline(text, inline, group);
        }
        inline.clear();
    }

    private static void renderInline(TextView view, List<Part> parts, boolean group) {
        Context context = view.getContext();
        var result = new SpannableStringBuilder();
        boolean links = false;
        int background = MaterialColors.getColor(view, com.google.android.material.R.attr.colorSurfaceVariant);
        for (Part part : parts) {
            if (part.delimiter() == 0) {
                result.append(renderText(context, part.text(), group));
                continue;
            }

            links = true;
            int start = result.length();
            result.append(part.text());
            result.setSpan(new TypefaceSpan("monospace"), start, result.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            result.setSpan(new BackgroundColorSpan(background), start, result.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            result.setSpan(new ClickableSpan() {
                @Override public void onClick(View clicked) { copy(clicked.getContext(), part.text()); }
                @Override public void updateDrawState(TextPaint paint) { paint.setUnderlineText(false); }
            }, start, result.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        setLinks(view, links);
        view.setText(result);
    }

    private static CharSequence renderText(Context context, String text, boolean group) {
        var rendered = ChatSmiles.get(context).render(context, text);
        if (!group || text.indexOf('@') < 0) return rendered;
        var styled = new SpannableStringBuilder(rendered);
        var mentions = MENTION.matcher(rendered.toString());
        var chats = org.jimm.android.net.GroupChats.active(context);
        int delta = 0;
        while (mentions.find()) {
            String uin = mentions.group(1);
            String label = "@" + chats.label(context, uin);
            int start = mentions.start() + delta;
            styled.replace(start, mentions.end() + delta, label);
            styled.setSpan(new StyleSpan(Typeface.BOLD), start, start + label.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            delta += label.length() - mentions.group().length();
        }
        return styled;
    }

    private static void setLinks(TextView view, boolean enabled) {
        view.setMovementMethod(enabled ? LinkMovementMethod.getInstance() : null);
        view.setFocusable(false);
        view.setClickable(false);
        view.setLongClickable(false);
    }

    private static void addBlock(LinearLayout blocks, String code, float textSize) {
        Context context = blocks.getContext();
        int gap = Math.round(8 * blocks.getResources().getDisplayMetrics().density);
        var panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(gap, 0, gap, gap);
        panel.setBackgroundResource(R.drawable.bg_chat_quote);
        var layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = gap;
        layout.bottomMargin = gap;
        blocks.addView(panel, layout);

        var copyButton = new com.google.android.material.button.MaterialButton(context, null,
                android.R.attr.borderlessButtonStyle);
        copyButton.setText(R.string.ui_copy);
        copyButton.setTextSize(11);
        copyButton.setFocusable(false);
        copyButton.setMinHeight(Math.round(28 * context.getResources().getDisplayMetrics().density));
        copyButton.setPadding(Math.round(8 * context.getResources().getDisplayMetrics().density), 0,
                Math.round(8 * context.getResources().getDisplayMetrics().density), 0);
        var buttonParams = new LinearLayout.LayoutParams(-2, Math.round(28 * context.getResources().getDisplayMetrics().density));
        buttonParams.gravity = Gravity.END;
        panel.addView(copyButton, buttonParams);
        copyButton.setOnClickListener(v -> copy(context, code));

        var text = new TextView(context);
        text.setTypeface(Typeface.MONOSPACE);
        text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, textSize);
        text.setTextColor(MaterialColors.getColor(text, com.google.android.material.R.attr.colorOnSurface));
        text.setTextDirection(View.TEXT_DIRECTION_LTR);
        text.setText(code);
        text.setHorizontallyScrolling(true);
        var scroller = new android.widget.HorizontalScrollView(context);
        scroller.setFocusable(false);
        scroller.addView(text);
        panel.addView(scroller, new LinearLayout.LayoutParams(-1, -2));
    }

    private static void copy(Context context, String code) {
        var clipboard = context.getSystemService(ClipboardManager.class);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("code", code));
        Toast.makeText(context, R.string.ui_message_copied, Toast.LENGTH_SHORT).show();
    }
}
