package org.jimm.android;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.MenuEntry;
import org.jimm.android.ui.MenuEntryAdapter;

import java.util.ArrayList;

public final class DiagnosticsActivity extends AppCompatActivity {
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.activity_list_screen);
        ((TextView) findViewById(R.id.screenTitle)).setText(R.string.diagnostics_title);
        findViewById(R.id.screenBackButton).setOnClickListener(v -> finish());
        findViewById(R.id.screenStatus).setVisibility(View.GONE);
        var entries = new ArrayList<MenuEntry>();
        entries.add(new MenuEntry(getString(R.string.connection_title), 0, R.drawable.ic_menu_connect));
        entries.add(new MenuEntry(getString(R.string.ui_traffic), 7, R.drawable.ic_menu_traffic));
        if (AppLogger.isDebugEnabled(this)) {
            entries.add(new MenuEntry(getString(R.string.ui_logs), 26, R.drawable.ic_menu_logs));
        }
        ListView list = findViewById(R.id.screenList);
        list.setAdapter(new MenuEntryAdapter(this, entries));
        list.setOnItemClickListener((parent, view, position, id) -> startActivity(new Intent(this, switch (position) {
            case 0 -> ConnectionStatusActivity.class;
            case 1 -> TrafficActivity.class;
            default -> LogsActivity.class;
        })));
    }
}
