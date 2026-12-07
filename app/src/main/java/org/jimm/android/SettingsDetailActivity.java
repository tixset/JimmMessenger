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
            titleText = getString(R.string.ui_settings);
        }

        TextView title = findViewById(R.id.textScreenTitle);
        TextView body = findViewById(R.id.textScreenBody);
        TextView status = findViewById(R.id.textScreenStatus);
        ImageButton backButton = findViewById(R.id.textScreenBackButton);

        backButton.setOnClickListener(v -> finish());

        title.setText(titleText);
        if ("Network settings".equals(titleText)) {
            body.setText(R.string.ui_server_login_icq_com_5190_connection_timeout_30_sec_auto_reconnect_on);
        } else if ("Interface settings".equals(titleText)) {
            body.setText(R.string.ui_language_english_menu_style_classic_status_line_enabled);
        } else if ("Sound settings".equals(titleText)) {
            body.setText(R.string.ui_message_sound_on_online_sound_on_typing_sound_off);
        } else {
            body.setText(R.string.ui_no_settings_available);
        }
        status.setText(R.string.ui_ready);
    }
}
