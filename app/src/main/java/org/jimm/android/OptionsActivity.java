package org.jimm.android;

import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.appcompat.app.AppCompatActivity;

public class OptionsActivity extends AppCompatActivity {
    private static final String[] ITEMS = {
            "Accounts",
            "Network settings",
            "Interface settings",
            "Notification settings",
            "Sound settings",
            "Debug settings",
            "Private lists",
            "Templates"
    };

    private static final int[] ICONS = {
            R.drawable.ic_accounts,
            R.drawable.ic_network,
            R.drawable.ic_interface,
            R.drawable.ic_notification,
            R.drawable.ic_sound,
            R.drawable.ic_debug,
            R.drawable.ic_private,
            R.drawable.ic_templates
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_list_screen);

        TextView title = findViewById(R.id.screenTitle);
        TextView status = findViewById(R.id.screenStatus);
        ListView list = findViewById(R.id.screenList);
        ImageButton backButton = findViewById(R.id.screenBackButton);

        title.setText("Settings");
        backButton.setOnClickListener(v -> finish());
        
        OptionsAdapter adapter = new OptionsAdapter(this, ITEMS, ICONS);
        list.setAdapter(adapter);

        list.setOnItemClickListener((p, v, pos, id) -> {
            switch (pos) {
                case 0: startActivity(new Intent(this, AccountsActivity.class)); break;
                case 1: startActivity(new Intent(this, NetworkSettingsActivity.class)); break;
                case 2: startActivity(new Intent(this, InterfaceSettingsActivity.class)); break;
                case 3: startActivity(new Intent(this, NotificationSettingsActivity.class)); break;
                case 4: startActivity(new Intent(this, SoundSettingsActivity.class)); break;
                case 5: startActivity(new Intent(this, DebugSettingsActivity.class)); break;
                case 6: startActivity(new Intent(this, PrivateListsActivity.class)); break;
                case 7: startActivity(new Intent(this, TemplatesActivity.class)); break;
                default: status.setText("Opened: " + ITEMS[pos]); break;
            }
        });
    }

    private class OptionsAdapter extends ArrayAdapter<String> {
        private final int[] icons;
        private final LayoutInflater inflater;

        public OptionsAdapter(OptionsActivity context, String[] items, int[] icons) {
            super(context, R.layout.menu_list_item, items);
            this.icons = icons;
            this.inflater = LayoutInflater.from(context);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            if (convertView == null) {
                convertView = inflater.inflate(R.layout.menu_list_item, parent, false);
            }
            
            TextView text = convertView.findViewById(R.id.menuItemText);
            ImageView icon = convertView.findViewById(R.id.menuItemIcon);
            
            text.setText(ITEMS[position]);
            icon.setImageResource(icons[position]);
            
            return convertView;
        }
    }
}
