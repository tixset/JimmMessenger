package org.jimm.android;

import android.os.Bundle;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

public class SettingsDetailActivity extends AppCompatActivity {
    public static final String EXTRA_TITLE = "title";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_text_screen);

        String titleText = getIntent().getStringExtra(EXTRA_TITLE);
        if (titleText == null || titleText.isEmpty()) {
            titleText = "Settings";
        }

        TextView title = findViewById(R.id.textScreenTitle);
        TextView body = findViewById(R.id.textScreenBody);
        TextView status = findViewById(R.id.textScreenStatus);
        ImageButton backButton = findViewById(R.id.textScreenBackButton);

        backButton.setOnClickListener(v -> finish());

        title.setText(titleText);
        if ("Network settings".equals(titleText)) {
            body.setText("Server: login.icq.com:5190\nConnection timeout: 30 sec\nAuto reconnect: On");
        } else if ("Interface settings".equals(titleText)) {
            body.setText("Language: English\nMenu style: Classic\nStatus line: Enabled");
        } else if ("Sound settings".equals(titleText)) {
            body.setText("Message sound: On\nOnline sound: On\nTyping sound: Off");
        } else {
            body.setText("No settings available.");
        }
        status.setText("Ready");
    }
}
