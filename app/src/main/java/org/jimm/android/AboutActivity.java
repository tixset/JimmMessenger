package org.jimm.android;

import android.os.Bundle;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

public class AboutActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_text_screen);

        TextView title = findViewById(R.id.textScreenTitle);
        TextView body = findViewById(R.id.textScreenBody);
        TextView status = findViewById(R.id.textScreenStatus);
        ImageButton backButton = findViewById(R.id.textScreenBackButton);

        title.setText("About");
        backButton.setOnClickListener(v -> finish());
        body.setText("Jimm - Mobile Messaging\nAndroid port\nOriginal ICQ protocol preserved\n\n(C) Jimm Project");
        status.setText("Ready");
    }
}
