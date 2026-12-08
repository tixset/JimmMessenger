package org.jimm.android;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.preference.PreferenceManager;

import com.google.android.material.bottomnavigation.BottomNavigationView;

final class QuickNavigation {
    private QuickNavigation() {}

    static void update(Activity activity) {
        Class<?> current = activity.getClass();
        int selected;
        if (current == ConversationsActivity.class) selected = R.id.navDialogs;
        else if (current == ContactListActivity.class) selected = R.id.navContacts;
        else if (current == OptionsActivity.class) selected = R.id.navSettings;
        else if (current == OwnProfileActivity.class) selected = R.id.navProfile;
        else return;

        ViewGroup content = activity.findViewById(android.R.id.content);
        if (!(content.getChildAt(0) instanceof LinearLayout root)) return;
        BottomNavigationView bar = root.findViewById(R.id.quickNavigation);
        boolean enabled = PreferenceManager.getDefaultSharedPreferences(activity)
                .getBoolean("ui_quick_navigation", true);
        if (!enabled) {
            if (bar != null) bar.setVisibility(View.GONE);
            return;
        }
        boolean showConversations = ConversationsActivity.isEnabled(activity);
        if (bar != null) {
            bar.getMenu().findItem(R.id.navDialogs).setVisible(showConversations);
            bar.setVisibility(View.VISIBLE);
            return;
        }

        bar = new BottomNavigationView(activity);
        bar.setId(R.id.quickNavigation);
        bar.inflateMenu(R.menu.quick_navigation);
        bar.getMenu().findItem(R.id.navDialogs).setVisible(showConversations);
        bar.setLabelVisibilityMode(BottomNavigationView.LABEL_VISIBILITY_LABELED);
        bar.setSelectedItemId(selected);
        bar.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == selected) return true;
            Class<?> destination;
            if (id == R.id.navDialogs) {
                if (!ConversationsActivity.isEnabled(activity)) return false;
                destination = ConversationsActivity.class;
            }
            else if (id == R.id.navContacts) destination = ContactListActivity.class;
            else if (id == R.id.navSettings) destination = OptionsActivity.class;
            else if (id == R.id.navProfile) destination = OwnProfileActivity.class;
            else return false;
            activity.startActivity(new Intent(activity, destination)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            activity.finish();
            return false;
        });
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }
}
