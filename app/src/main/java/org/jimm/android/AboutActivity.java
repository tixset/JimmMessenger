package org.jimm.android;

import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;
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

        title.setText(R.string.ui_about);
        backButton.setOnClickListener(v -> finish());
        body.setTextIsSelectable(true);
        body.setText(getString(R.string.app_about_body, versionName()));
        status.setVisibility(View.GONE);
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ex) {
            return "";
        }
    }
}
