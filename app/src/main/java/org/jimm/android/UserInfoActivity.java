package org.jimm.android;

import android.os.Bundle;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.model.Contact;
import org.jimm.android.state.AppState;

public class UserInfoActivity extends AppCompatActivity {
    public static final String EXTRA_UIN = "uin";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_text_screen);

        ImageButton backButton = findViewById(R.id.textScreenBackButton);
        TextView title = findViewById(R.id.textScreenTitle);
        TextView body = findViewById(R.id.textScreenBody);
        TextView status = findViewById(R.id.textScreenStatus);

        backButton.setOnClickListener(v -> finish());
        title.setText("User details");

        String uin = getIntent().getStringExtra(EXTRA_UIN);
        Contact c = AppState.get(this).findContact(uin == null ? "" : uin);
        if (c == null) {
            body.setText("User not found");
            status.setText("Ready");
            return;
        }

        StringBuilder b = new StringBuilder();
        b.append("UIN: ").append(c.getUin())
                .append("\nName: ").append(c.getName())
                .append("\nStatus: ").append(c.getStatus())
                .append("\nXStatus: ").append(c.getXStatus())
                .append("\nAuthorized: ").append(c.isAuthorized() ? "Yes" : "No");
        if (c.getXStatusText() != null && !c.getXStatusText().isEmpty()) {
            b.append("\nXStatus text: ").append(c.getXStatusText());
        }
        body.setText(b.toString());
        status.setText("Ready");
    }
}