package org.jimm.android;

import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.model.ChatMessage;
import org.jimm.android.state.AppState;

import java.util.ArrayList;
import java.util.List;

public class UnreadMessagesActivity extends AppCompatActivity {
    private TextView status;
    private ListView list;
    private List<ChatMessage> unread = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_list_screen);

        TextView title = findViewById(R.id.screenTitle);
        status = findViewById(R.id.screenStatus);
        list = findViewById(R.id.screenList);
        ImageButton backButton = findViewById(R.id.screenBackButton);

        title.setText("Unread messages");
        backButton.setOnClickListener(v -> finish());
        list.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= unread.size()) {
                return;
            }
            ChatMessage msg = unread.get(pos);
            Intent i = new Intent(this, ChatActivity.class);
            i.putExtra(ChatActivity.EXTRA_CONTACT_UIN, msg.getContactUin());
            startActivity(i);
        });
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        AppState state = AppState.get(this);
        unread = state.getUnreadMessages();
        List<String> rows = new ArrayList<>();
        for (ChatMessage m : unread) {
            rows.add(m.getContactUin() + ": " + m.getText());
        }
        if (rows.isEmpty()) {
            rows.add("No unread messages");
        }
        list.setAdapter(new ArrayAdapter<>(this, R.layout.menu_list_item, R.id.menuItemText, rows));
        status.setText("Unread: " + unread.size());
    }
}
