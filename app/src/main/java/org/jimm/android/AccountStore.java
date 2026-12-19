package org.jimm.android;

import android.content.Context;
import android.content.SharedPreferences;

import org.jimm.android.net.IcqGateway;
import org.jimm.android.state.AppState;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class AccountStore {
    private static final String ACCOUNTS = "saved_profile_ids";
    private static final List<String> FIELDS = Arrays.asList("server", "port", "file_relay", "file_relay_port",
            "proxy_type", "proxy_host", "proxy_port", "proxy_username");

    private AccountStore() {}

    public static String profile(Context context) {
        return profile(androidx.preference.PreferenceManager.getDefaultSharedPreferences(context));
    }

    public static String profile(SharedPreferences prefs) {
        return prefs.getString("acc_profile", prefs.getString("acc_uin", "").trim());
    }

    static String uin(SharedPreferences prefs, String profile) {
        return prefs.getString(key(profile, "uin"), profile.matches("[0-9]{1,10}") ? profile : "");
    }

    static List<String> accounts(SharedPreferences prefs) {
        Set<String> profiles = new HashSet<>(prefs.getStringSet(ACCOUNTS,
                prefs.getStringSet("saved_account_uins", Collections.emptySet())));
        String current = profile(prefs);
        if (!current.isEmpty()) profiles.add(current);
        List<String> sorted = new ArrayList<>(profiles);
        sorted.sort(java.util.Comparator.comparing((String id) -> uin(prefs, id)).thenComparing(id -> id));
        return sorted;
    }

    static void signIn(Context context, SharedPreferences prefs, String uin, String password) {
        String active = profile(prefs);
        if (uin.equals(uin(prefs, active))) {
            activate(context, prefs, active, password);
            return;
        }
        String match = null;
        for (String id : accounts(prefs)) {
            if (!uin.equals(uin(prefs, id))) continue;
            if (match != null) throw new IllegalArgumentException("Select an account first");
            match = id;
        }
        if (match == null) create(context, prefs, uin, password);
        else activate(context, prefs, match, password);
    }

    static void create(Context context, SharedPreferences prefs, String uin, String password) {
        validateUin(uin);
        String id = "p-" + java.util.UUID.randomUUID();
        switchProfile(context, prefs, id, uin, password);
    }

    static void activate(Context context, SharedPreferences prefs, String id, String password) {
        if (!accounts(prefs).contains(id)) throw new IllegalArgumentException("The selected account has changed");
        switchProfile(context, prefs, id, uin(prefs, id), password);
    }

    private static void switchProfile(Context context, SharedPreferences prefs, String id, String uin, String password) {
        validateUin(uin);
        CredentialStore.migrate(prefs);
        IcqGateway gateway = IcqGateway.get(context);
        synchronized (gateway) {
            String previous = profile(prefs);
            boolean changed = !previous.equals(id);
            if (changed) {
                IcqGateway.clearMessageNotifications(context, previous);
                IcqConnectionService.stop(context);
                gateway.stopMainSession();
            }
            AppState state = AppState.get(context);
            synchronized (state) {
                select(prefs, id, uin, password);
                if (changed) state.selectAccount(context, id);
            }
        }
    }

    static void saveRegistered(Context context, SharedPreferences prefs, String uin, String password,
                               ConnectionSettings.Endpoint endpoint) {
        validateUin(uin);
        synchronized (IcqGateway.get(context)) {
            var accounts = new HashSet<>(accounts(prefs));
            String id = "p-" + java.util.UUID.randomUUID();
            accounts.add(id);
            var editor = prefs.edit().putStringSet(ACCOUNTS, accounts)
                    .putString(key(id, "uin"), uin)
                    .putString(key(id, "server"), endpoint.host())
                    .putString(key(id, "port"), Integer.toString(endpoint.port()));
            CredentialStore.write(editor, CredentialStore.accountKey(id, false), password);
            if (!editor.commit()) throw new IllegalArgumentException("Could not save the account");
        }
    }

    private static void validateUin(String uin) {
        if (!uin.matches("[0-9]{1,10}")) throw new IllegalArgumentException("Enter a valid UIN");
    }

    static void deleteActive(Context context, SharedPreferences prefs, String expectedUin) {
        CredentialStore.migrate(prefs);
        IcqGateway gateway = IcqGateway.get(context);
        synchronized (gateway) {
            if (expectedUin.isEmpty() || !expectedUin.equals(profile(prefs))) {
                throw new IllegalArgumentException("The selected account has changed");
            }
            IcqConnectionService.stop(context);
            gateway.stopMainSession();
            AppState state = AppState.get(context);
            gateway.clearLocalAccountData(expectedUin);
            clearConversationArchive(context, state.historyScope());
            GroupAttachments.removeProfile(context, expectedUin);
            String next = removeAccountPreferences(prefs, expectedUin);
            GroupDialogPassword.clearAccount(context, expectedUin);
            ChatNotifications.clearAccount(context, expectedUin);
            IcqGateway.clearMessageNotifications(context, expectedUin);
            org.jimm.android.net.FileTransfers.clearAccount(context, expectedUin);
            clearTextureOverrides(context, expectedUin);
            state.selectAccount(context, next);
            SharedPreferences drafts = context.getSharedPreferences("chat_drafts", Context.MODE_PRIVATE);
            SharedPreferences.Editor cleanup = drafts.edit();
            for (String key : drafts.getAll().keySet()) {
                if (key.startsWith(expectedUin + "/")) cleanup.remove(key);
            }
            cleanup.apply();
        }
    }

    record LocalData(AppState.LocalDataSummary history, int drafts, int authorization) {}

    static LocalData localData(Context context, SharedPreferences prefs, String account) {
        synchronized (IcqGateway.get(context)) {
            requireActive(prefs, account);
            String prefix = draftPrefix(context, prefs);
            int drafts = 0;
            for (String key : context.getSharedPreferences("chat_drafts", Context.MODE_PRIVATE).getAll().keySet()) {
                if (key.startsWith(prefix)) drafts++;
            }
            return new LocalData(AppState.get(context).localDataSummary(), drafts,
                    IcqGateway.localAuthorizationCount(context, account));
        }
    }

    static void clearLocalData(Context context, SharedPreferences prefs, String account) {
        IcqGateway gateway = IcqGateway.get(context);
        synchronized (gateway) {
            requireActive(prefs, account);
            IcqConnectionService.stop(context);
            gateway.stopMainSession();
            SharedPreferences markers = context.getSharedPreferences("local_account_data", Context.MODE_PRIVATE);
            if (!markers.edit().putLong(account, markers.getLong(account, 0) + 1).commit()) {
                throw new IllegalStateException("Could not invalidate cached account data");
            }
            gateway.clearLocalAccountData(account);
            GroupDialogPassword.clearAccount(context, account);
            ChatNotifications.clearAccount(context, account);
            IcqGateway.clearMessageNotifications(context, account);
            org.jimm.android.net.FileTransfers.clearAccount(context, account);
            boolean texturesCleared = clearTextureOverrides(context, account);
            SharedPreferences drafts = context.getSharedPreferences("chat_drafts", Context.MODE_PRIVATE);
            SharedPreferences.Editor cleanup = drafts.edit();
            for (String key : drafts.getAll().keySet()) {
                if (key.startsWith(account + "/")) cleanup.remove(key);
            }
            SharedPreferences.Editor groups = prefs.edit();
            for (String key : prefs.getAll().keySet()) {
                if (!key.startsWith("contact_group_collapsed/")) continue;
                int group = key.lastIndexOf('/');
                if (group > 0 && (key.substring(0, group).endsWith("|" + account)
                        || key.substring(0, group).equals("contact_group_collapsed/" + account))) groups.remove(key);
            }
            boolean archiveCleared = clearConversationArchive(context, AppState.get(context).historyScope());
            boolean draftsCleared = cleanup.commit();
            boolean groupsCleared = groups.commit();
            if (!draftsCleared || !groupsCleared || !archiveCleared || !texturesCleared) {
                throw new IllegalStateException("Some local account preferences could not be cleared");
            }
        }
    }

    private static boolean clearTextureOverrides(Context context, String account) {
        var overrides = context.getSharedPreferences(
                org.jimm.android.ui.ChatBackground.OVERRIDES_PREFERENCES, Context.MODE_PRIVATE);
        var edit = overrides.edit();
        for (String key : overrides.getAll().keySet()) {
            if (key.startsWith(account + "/")) edit.remove(key);
        }
        return edit.commit();
    }

    private static boolean clearConversationArchive(Context context, String scope) {
        SharedPreferences archive = context.getSharedPreferences("conversation_archive", Context.MODE_PRIVATE);
        var edit = archive.edit();
        String prefix = scope + "/";
        for (String key : archive.getAll().keySet()) {
            if (key.startsWith(prefix)) edit.remove(key);
        }
        return edit.commit();
    }

    static String draftPrefix(Context context, SharedPreferences prefs) {
        String id = profile(prefs);
        if (id.isEmpty()) return "signed_out/";
        String prefix = id + "/chat/";
        if (!id.matches("[0-9]{1,10}")) return prefix;
        migratePeerKeys(context.getSharedPreferences("chat_drafts", Context.MODE_PRIVATE), prefs, id, prefix);
        migratePeerKeys(context.getSharedPreferences(org.jimm.android.ui.ChatBackground.OVERRIDES_PREFERENCES,
                Context.MODE_PRIVATE), prefs, id, prefix);
        return prefix;
    }

    private static void migratePeerKeys(SharedPreferences drafts, SharedPreferences prefs, String id, String prefix) {
        String marker = "migrated/" + id;
        synchronized (AccountStore.class) {
            if (drafts.getBoolean(marker, false)) return;
            String preferred = "";
            try {
                var endpoint = ConnectionSettings.endpoint(prefs, true);
                preferred = id + "/" + endpoint.host() + ":" + endpoint.port() + "/";
            } catch (IllegalArgumentException ignored) {}
            final String priority = preferred;
            var keys = new ArrayList<>(drafts.getAll().keySet());
            keys.sort(java.util.Comparator.comparing((String key) -> !key.startsWith(priority)).thenComparing(key -> key));
            var edit = drafts.edit().putBoolean(marker, true);
            Set<String> copied = new HashSet<>();
            for (String key : keys) {
                if (!key.startsWith(id + "/") || key.startsWith(prefix)) continue;
                String peer = key.substring(key.lastIndexOf('/') + 1);
                if (peer.matches("[0-9]{1,10}") && copied.add(peer) && !drafts.contains(prefix + peer)) {
                    edit.putString(prefix + peer, drafts.getString(key, ""));
                }
            }
            edit.apply();
        }
    }

    static long localDataRevision(Context context, String account) {
        return context.getSharedPreferences("local_account_data", Context.MODE_PRIVATE).getLong(account, 0);
    }

    private static void requireActive(SharedPreferences prefs, String account) {
        if (account.isEmpty() || !account.equals(profile(prefs))) {
            throw new IllegalArgumentException("The selected account has changed");
        }
    }

    private static String removeAccountPreferences(SharedPreferences prefs, String uin) {
        List<String> remaining = accounts(prefs);
        remaining.remove(uin);
        String next = remaining.isEmpty() ? "" : remaining.get(0);
        SharedPreferences.Editor edit = prefs.edit()
                .putStringSet(ACCOUNTS, new HashSet<>(remaining))
                .putString("acc_profile", next)
                .putString("acc_uin", uin(prefs, next))
                .remove(key(uin, "uin"));
        for (String field : FIELDS) {
            edit.remove(key(uin, field));
            if (next.isEmpty()) {
                edit.remove("acc_" + field);
            } else {
                edit.putString("acc_" + field, prefs.getString(key(next, field), ""));
            }
        }
        CredentialStore.write(edit, CredentialStore.accountKey(uin, false), "");
        CredentialStore.write(edit, CredentialStore.accountKey(uin, true), "");
        if (!edit.commit()) throw new IllegalArgumentException("Could not remove the account");
        return next;
    }

    private static void select(SharedPreferences prefs, String id, String uin, String password) {
        String previous = profile(prefs);
        SharedPreferences.Editor edit = prefs.edit();
        Set<String> ids = new HashSet<>(accounts(prefs));
        ids.add(id);
        edit.putStringSet(ACCOUNTS, ids);
        if (!id.equals(previous)) {
            for (String field : FIELDS) {
                String active = "acc_" + field;
                if (!previous.isEmpty()) edit.putString(key(previous, field), prefs.getString(active, ""));
                edit.putString(active, prefs.getString(key(id, field), ""));
            }
        }
        edit.putString("acc_profile", id).putString("acc_uin", uin).putString(key(id, "uin"), uin);
        if (password != null) CredentialStore.write(edit, CredentialStore.accountKey(id, false), password);
        if (!edit.commit()) throw new IllegalArgumentException("Could not save the account");
    }

    private static String key(String uin, String field) {
        return "saved_account." + uin + "." + field;
    }
}
