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
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.US);

    public ChatMessageAdapter(Context context, List<ChatMessage> messages) {
        this(context, messages, null);
    }

    public ChatMessageAdapter(Context context, List<ChatMessage> messages, String highlightedId) {
        this(context, messages, highlightedId, null);
    }

    public ChatMessageAdapter(Context context, List<ChatMessage> messages, String highlightedId, String unreadId) {
        super(context, 0, messages);
        this.unreadId = unreadId;
        this.highlightedId = highlightedId;
        this.inflater = LayoutInflater.from(context);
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

        holder.unread.setVisibility(message.getId().equals(unreadId) ? View.VISIBLE : View.GONE);
        boolean incoming = message.isIncoming();
        LinearLayout.LayoutParams rowParams = (LinearLayout.LayoutParams) holder.bubbleContainer.getLayoutParams();
        rowParams.gravity = incoming ? Gravity.START : Gravity.END;
        holder.bubbleContainer.setLayoutParams(rowParams);

        holder.bubble.setBackgroundResource(incoming ? R.drawable.bg_chat_incoming : R.drawable.bg_chat_outgoing);
        String text = message.getText();
        int quoteEnd = text.indexOf('\n');
        boolean hasQuote = text.startsWith("> ") && quoteEnd > 2
                && text.startsWith("\n\n", quoteEnd) && quoteEnd + 2 < text.length();
        var smiles = ChatSmiles.get(getContext());
        holder.quote.setVisibility(hasQuote ? View.VISIBLE : View.GONE);
        if (hasQuote) {
            holder.quote.setText(smiles.render(getContext(), text.substring(2, quoteEnd)));
            text = text.substring(quoteEnd + 2);
        }
        holder.body.setText(smiles.render(getContext(), text));
        holder.body.setTypeface(null, message.getId().equals(highlightedId)
                ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        String time = timeFormat.format(message.getTimestamp());
        String delivery = message.getDelivery().text(getContext());
        holder.time.setText(delivery.isEmpty() ? time : time + " · " + delivery);
        holder.time.setGravity(incoming ? Gravity.START : Gravity.END);
        holder.body.setTextAlignment(incoming ? View.TEXT_ALIGNMENT_VIEW_START : View.TEXT_ALIGNMENT_VIEW_END);

        return convertView;
    }

    private static final class ViewHolder {
        final LinearLayout bubbleContainer;
        final View bubble;
        final TextView quote;
        final TextView body;
        final TextView time;
        final View unread;

        ViewHolder(View root) {
            bubbleContainer = root.findViewById(R.id.chatBubbleContainer);
            bubble = root.findViewById(R.id.chatBubble);
            quote = root.findViewById(R.id.chatMessageQuote);
            body = root.findViewById(R.id.chatMessageBody);
            time = root.findViewById(R.id.chatMessageTime);
            unread = root.findViewById(R.id.chatUnreadDivider);
        }
    }
}