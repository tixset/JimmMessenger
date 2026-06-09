package org.jimm.android;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.state.AppState;

import java.util.Locale;

public class TrafficActivity extends AppCompatActivity {
    private TextView body;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_text_screen);

        TextView title = findViewById(R.id.textScreenTitle);
        body = findViewById(R.id.textScreenBody);
        status = findViewById(R.id.textScreenStatus);
        ImageButton backButton = findViewById(R.id.textScreenBackButton);
        ImageButton menuButton = findViewById(R.id.textScreenMenuButton);

        title.setText("Traffic");
        backButton.setOnClickListener(v -> finish());
        menuButton.setVisibility(View.VISIBLE);
        menuButton.setOnClickListener(this::showTrafficMenu);
        status.setOnClickListener(v -> showResetDialog());
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        AppState state = AppState.get(this);
        long sent = state.getTrafficSent();
        long received = state.getTrafficReceived();
        double kb = (sent + received) / 1024.0;
        double cost = kb * 0.02;
        body.setText("Sent: " + sent + " bytes\n"
                + "Received: " + received + " bytes\n"
                + "Total: " + String.format(Locale.US, "%.2f", kb) + " KB\n"
                + "Estimated cost: " + String.format(Locale.US, "%.2f", cost));
        status.setText("Tap here to reset traffic");
    }

    private void showTrafficMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.setGravity(Gravity.END);
        popup.getMenu().add(0, R.id.action_reset_traffic, 0, "Reset counters");
        popup.setOnMenuItemClickListener(this::onTrafficMenuClick);
        popup.show();
    }

    private boolean onTrafficMenuClick(MenuItem item) {
        if (item.getItemId() == R.id.action_reset_traffic) {
            showResetDialog();
            return true;
        }
        return false;
    }

    private void showResetDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Reset traffic")
                .setMessage("Reset sent/received counters?")
                .setPositiveButton("Reset", (d, w) -> {
                    AppState state = AppState.get(this);
                    state.resetTraffic();
                    state.save(this);
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
