package org.jimm.android;


import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.jimm.android.model.Contact;
import org.jimm.android.model.MenuEntry;
import org.jimm.android.net.GroupChats;
import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;
import org.jimm.android.ui.MenuEntryAdapter;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

final class ListedPeers {
    private final AppCompatActivity activity;
    private final Runnable changed;
    private final HashMap<String, String> nicknames = new HashMap<>();
    private final HashSet<String> requested = new HashSet<>();

    ListedPeers(AppCompatActivity activity, Runnable changed) {
        this.activity = activity;
        this.changed = changed;
    }

    String label(String uin) {
        String known = GroupChats.active(activity).label(activity, uin);
        String scope = AppState.get(activity).historyScope();
        String key = scope + "/" + uin;
        String nickname = nicknames.get(key);
        return known.equals(uin) && nickname != null ? Contact.labelWithUin(uin, nickname) : known;
    }

    void resolve(List<String> users) {
        AppState state = AppState.get(activity);
        if (!state.isConnected()) return;
        String scope = state.historyScope();
        var missing = users.stream().distinct().filter(uin -> label(uin).equals(uin)
                && requested.add(scope + "/" + uin)).collect(java.util.stream.Collectors.toList());
        if (missing.isEmpty()) return;
        new Thread(() -> {
            for (String uin : missing) {
                if (!scope.equals(state.historyScope())) return;
                try {
                    IcqGateway.get(activity).requestUserInfo(uin, (profile, error) -> activity.runOnUiThread(() -> {
                        if (activity.isDestroyed() || !scope.equals(state.historyScope())) return;
                        if (profile == null) {
                            requested.remove(scope + "/" + uin);
                        } else {
                            String nickname = profile.getNick().trim();
                            if (!nickname.isEmpty() && !nickname.equals(uin)) {
                                nicknames.put(scope + "/" + uin, nickname);
                                changed.run();
                            }
                        }
                    }));
                } catch (java.io.IOException ex) {
                    activity.runOnUiThread(() -> requested.remove(scope + "/" + uin));
                }
            }
        }, "resolve-listed-nicknames").start();
    }

    void showMenu(String uin, Runnable remove) {
        int details = GroupChats.active(activity).contains(uin) ? R.string.group_info : R.string.ui_user_details;
        var entries = java.util.Arrays.asList(new MenuEntry(activity.getString(details), 0, R.drawable.ic_menu_user_profile),
                new MenuEntry(activity.getString(R.string.remove_list_entry), 0, R.drawable.ic_contact_delete));
        new MaterialAlertDialogBuilder(activity).setTitle(label(uin))
                .setAdapter(new MenuEntryAdapter(activity, entries, true), (dialog, index) -> {
                    if (index == 0) activity.startActivity(UserInfoActivity.intentFor(activity, uin));
                    else remove.run();
                }).show();
    }
}
