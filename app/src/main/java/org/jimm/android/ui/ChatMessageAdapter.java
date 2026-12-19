package org.jimm.android.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.jimm.android.R;
import org.jimm.android.model.ChatMessage;

import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;

public final class ChatMessageAdapter extends ArrayAdapter<ChatMessage> {
    private final LayoutInflater inflater;
    private final String highlightedId;
    private final String unreadId;
    private final int textSize;
    private final int rowPadding;
    private final String account;
    private final java.util.function.Function<String, String> groupPreview;
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.US);

    public ChatMessageAdapter(Context context, List<ChatMessage> messages) {
        this(context, messages, null);
    }

    public ChatMessageAdapter(Context context, List<ChatMessage> messages, String highlightedId) {
        this(context, messages, highlightedId, null);
    }

    public ChatMessageAdapter(Context context, List<ChatMessage> messages, String highlightedId, String unreadId) {
        this(context, messages, highlightedId, unreadId, id -> null);
    }

    public ChatMessageAdapter(Context context, List<ChatMessage> messages, String highlightedId, String unreadId,
                              java.util.function.Function<String, String> groupPreview) {
        super(context, 0, messages);
        this.groupPreview = groupPreview;
        this.unreadId = unreadId;
        this.highlightedId = highlightedId;
        this.inflater = LayoutInflater.from(context);
        var prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context);
        account = org.jimm.android.AccountStore.profile(prefs);
        textSize = switch (prefs.getString("chat_text_size", "15")) {
            case "13" -> 13;
            case "18" -> 18;
            case "22" -> 22;
            default -> 15;
        };
        rowPadding = switch (prefs.getString("chat_density", "normal")) {
            case "compact" -> 2;
            case "relaxed" -> 8;
            default -> 4;
        };
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_chat_message, parent, false);
            holder = new ViewHolder(convertView);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        ChatMessage message = getItem(position);
        if (message == null) {
            return convertView;
        }

        ChatMessage previous = position > 0 ? getItem(position - 1) : null;
        var day = java.util.Calendar.getInstance();
        day.setTimeInMillis(message.getTimestamp());
        var previousDay = java.util.Calendar.getInstance();
        if (previous != null) previousDay.setTimeInMillis(previous.getTimestamp());
        boolean newDay = previous == null || day.get(java.util.Calendar.ERA) != previousDay.get(java.util.Calendar.ERA)
                || day.get(java.util.Calendar.YEAR) != previousDay.get(java.util.Calendar.YEAR)
                || day.get(java.util.Calendar.DAY_OF_YEAR) != previousDay.get(java.util.Calendar.DAY_OF_YEAR);
        holder.date.setVisibility(newDay ? View.VISIBLE : View.GONE);
        if (newDay) {
            var locale = getContext().getResources().getConfiguration().getLocales().get(0);
            holder.date.setText(java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, locale)
                    .format(day.getTime()));
        }
        holder.unread.setVisibility(message.getId().equals(unreadId) ? View.VISIBLE : View.GONE);
        boolean system = message.isSystem();
        boolean incoming = message.isIncoming();
        String author = message.getAuthor();
        boolean grouped = !newDay && !system && !previous.isSystem() && !message.getId().equals(unreadId)
                && incoming == previous.isIncoming() && author.equals(previous.getAuthor())
                && message.getTimestamp() - previous.getTimestamp() <= 300_000L;
        float density = getContext().getResources().getDisplayMetrics().density;
        convertView.setPaddingRelative(convertView.getPaddingStart(), Math.round((grouped ? 1 : rowPadding) * density),
                convertView.getPaddingEnd(), Math.round(rowPadding * density));
        holder.body.setTextSize(textSize);
        holder.quote.setTextSize(Math.max(11, textSize - 2));
        String id = message.getId();
        var transfer = id.startsWith("file-") && !id.startsWith("file-offer-")
                ? org.jimm.android.net.FileTransfers.find(account, id.substring(5)) : null;
        if (!message.getAttachment().isEmpty()) {
            AttachmentImages.bindAttachment(holder.thumbnail, android.net.Uri.parse(message.getAttachment()));
        } else {
            AttachmentImages.bind(holder.thumbnail, org.jimm.android.net.FileTransfers.completedFile(transfer) ? transfer : null);
        }
        holder.systemLabel.setVisibility(system || !grouped && !author.isEmpty() ? View.VISIBLE : View.GONE);
        if (system) holder.systemLabel.setText(R.string.chat_system_notice);
        else if (!author.isEmpty()) {
            holder.systemLabel.setText(org.jimm.android.net.GroupChats.active(getContext()).label(getContext(), author));
        }
        LinearLayout.LayoutParams rowParams = (LinearLayout.LayoutParams) holder.bubbleContainer.getLayoutParams();
        rowParams.gravity = system ? Gravity.CENTER_HORIZONTAL : incoming ? Gravity.START : Gravity.END;
        holder.bubbleContainer.setLayoutParams(rowParams);

        holder.bubble.setBackgroundResource(system ? R.drawable.bg_chat_system
                : incoming ? R.drawable.bg_chat_incoming : R.drawable.bg_chat_outgoing);
        String text = message.getGroupEvent().isEmpty() ? message.preview(getContext())
                : org.jimm.android.net.GroupChats.active(getContext()).displayText(getContext(), message);
        int quoteEnd = text.indexOf('\n');
        boolean hasQuote = !system && text.startsWith("> ") && quoteEnd > 2
                && text.startsWith("\n\n", quoteEnd) && quoteEnd + 2 < text.length();
        var smiles = ChatSmiles.get(getContext());
        holder.quote.setVisibility(hasQuote ? View.VISIBLE : View.GONE);
        if (hasQuote) {
            holder.quote.setText(smiles.render(getContext(), text.substring(2, quoteEnd)));
            text = text.substring(quoteEnd + 2);
        }
        holder.body.setTypeface(null, message.getId().equals(highlightedId)
                ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        int alignment = system ? View.TEXT_ALIGNMENT_CENTER
                : incoming ? View.TEXT_ALIGNMENT_VIEW_START : View.TEXT_ALIGNMENT_VIEW_END;
        if (system || message.isProtectedText()) {
            holder.codeBlocks.removeAllViews();
            holder.codeBlocks.setVisibility(View.GONE);
            holder.body.setVisibility(View.VISIBLE);
            holder.body.setMovementMethod(null);
            String decrypted = null;
            if (message.isProtectedText()) {
                decrypted = message.getAuthor().isEmpty()
                        ? org.jimm.android.net.ChatProtection.decrypt(getContext(), message.getContactUin(), message.getText())
                        : groupPreview.apply(message.getId());
            }
            holder.body.setText(system ? systemText(message, text)
                    : decrypted != null && !decrypted.isEmpty() ? decrypted
                    : getContext().getString(R.string.chat_protected_tap));
        } else {
            ChatCode.render(holder.body, holder.codeBlocks, text, alignment,
                    org.jimm.android.net.GroupChats.active(getContext()).contains(message.getContactUin()));
        }
        String time = timeFormat.format(message.getTimestamp());
        String delivery = message.getDelivery().text(getContext());
        holder.time.setText(delivery.isEmpty() ? time : time + " · " + delivery);
        holder.time.setGravity(system ? Gravity.CENTER_HORIZONTAL : incoming ? Gravity.START : Gravity.END);
        holder.body.setTextAlignment(alignment);

        return convertView;
    }

    private CharSequence systemText(ChatMessage message, String text) {
        var change = org.jimm.android.net.GroupChats.statusChange(message);
        if (change == null) return text;
        Context context = getContext();
        int size = Math.round(16 * context.getResources().getDisplayMetrics().density);
        var bitmap = change.extended() ? XStatusSpriteProvider.getIconForName(context, change.status())
                : StatusSpriteProvider.getIcon(context, StatusSpriteProvider.indexForStatus(change.status()));
        var icon = bitmap == null && change.extended() ? context.getDrawable(R.drawable.ic_xstatus_none)
                : PixelArt.drawable(context.getResources(), bitmap, size);
        if (icon == null) return text;
        icon.setBounds(0, 0, size, size);
        var content = new android.text.SpannableString("\uFFFC " + text);
        content.setSpan(new android.text.style.ImageSpan(icon, android.text.style.DynamicDrawableSpan.ALIGN_BASELINE),
                0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return content;
    }

    private static final class ViewHolder {
        final LinearLayout bubbleContainer;
        final View bubble;
        final TextView systemLabel;
        final TextView quote;
        final TextView body;
        final LinearLayout codeBlocks;
        final TextView time;
        final View unread;
        final TextView date;
        final android.widget.ImageView thumbnail;

        ViewHolder(View root) {
            bubbleContainer = root.findViewById(R.id.chatBubbleContainer);
            bubble = root.findViewById(R.id.chatBubble);
            systemLabel = root.findViewById(R.id.chatSystemLabel);
            quote = root.findViewById(R.id.chatMessageQuote);
            body = root.findViewById(R.id.chatMessageBody);
            codeBlocks = root.findViewById(R.id.chatMessageCodeBlocks);
            time = root.findViewById(R.id.chatMessageTime);
            unread = root.findViewById(R.id.chatUnreadDivider);
            date = root.findViewById(R.id.chatDateDivider);
            thumbnail = root.findViewById(R.id.chatAttachmentThumbnail);
        }
    }
}