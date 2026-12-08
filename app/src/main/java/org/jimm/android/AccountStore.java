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

final class AccountStore {
    private static final String ACCOUNTS = "saved_account_uins";
    private static final List<String> FIELDS = Arrays.asList("server", "port",
            "proxy_type", "proxy_host", "proxy_port", "proxy_username");

    private AccountStore() {}

    static List<String> accounts(SharedPreferences prefs) {
        Set<String> uins = new HashSet<>(prefs.getStringSet(ACCOUNTS, Collections.emptySet()));
        String current = prefs.getString("acc_uin", "").trim();
        if (!current.isEmpty()) uins.add(current);
        List<String> sorted = new ArrayList<>(uins);
        sorted.sort(String::compareTo);
        return sorted;
    }

    static void activate(Context context, SharedPreferences prefs, String uin, String password) {
        if (!uin.matches("[0-9]{1,10}")) {
            throw new IllegalArgumentException("Enter a valid UIN");
        }
        CredentialStore.migrate(prefs);
        IcqGateway gateway = IcqGateway.get(context);
        synchronized (gateway) {
            String previous = prefs.getString("acc_uin", "").trim();
            if (!previous.equals(uin)) {
                IcqGateway.clearMessageNotifications(context, previous);
                IcqConnectionService.stop(context);
                gateway.stopMainSession();
                AppState state = AppState.get(context);
                select(prefs, uin, password);
                state.selectAccount(context, uin);
            } else {
                select(prefs, uin, password);
            }
        }
    }

    static void saveRegistered(Context context, SharedPreferences prefs, String uin, String password,
                               ConnectionSettings.Endpoint endpoint) {
        synchronized (IcqGateway.get(context)) {
            var accounts = new HashSet<>(accounts(prefs));
            if (!accounts.add(uin)) throw new IllegalArgumentException("Registration returned an existing local UIN");
            var editor = prefs.edit().putStringSet(ACCOUNTS, accounts)
                    .putString(key(uin, "server"), endpoint.host())
                    .putString(key(uin, "port"), Integer.toString(endpoint.port()));
            CredentialStore.write(editor, CredentialStore.accountKey(uin, false), password);
            if (!editor.commit()) throw new IllegalArgumentException("Could not save the account");
        }
    }

    static void deleteActive(Context context, SharedPreferences prefs, String expectedUin) {
        CredentialStore.migrate(prefs);
        IcqGateway gateway = IcqGateway.get(context);
        synchronized (gateway) {
            if (expectedUin.isEmpty() || !expectedUin.equals(prefs.getString("acc_uin", "").trim())) {
                throw new IllegalArgumentException("The selected account has changed");
            }
            IcqConnectionService.stop(context);
            gateway.stopMainSession();
            AppState state = AppState.get(context);
            clearConversationArchive(context, state.historyScope());
            String next = removeAccountPreferences(prefs, expectedUin);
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
            int drafts = 0;
            for (String key : context.getSharedPreferences("chat_drafts", Context.MODE_PRIVATE).getAll().keySet()) {
                if (key.startsWith(account + "/")) drafts++;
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
                if (group > 0 && key.substring(0, group).endsWith("|" + account)) groups.remove(key);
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

    static long localDataRevision(Context context, String account) {
        return context.getSharedPreferences("local_account_data", Context.MODE_PRIVATE).getLong(account, 0);
    }

    private static void requireActive(SharedPreferences prefs, String account) {
        if (account.isEmpty() || !account.equals(prefs.getString("acc_uin", "").trim())) {
            throw new IllegalArgumentException("The selected account has changed");
        }
    }

    private static String removeAccountPreferences(SharedPreferences prefs, String uin) {
        List<String> remaining = accounts(prefs);
        remaining.remove(uin);
        String next = remaining.isEmpty() ? "" : remaining.get(0);
        SharedPreferences.Editor edit = prefs.edit()
                .putStringSet(ACCOUNTS, new HashSet<>(remaining))
                .putString("acc_uin", next);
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

    private static void select(SharedPreferences prefs, String uin, String password) {
        if (!uin.matches("[0-9]{1,10}")) {
            throw new IllegalArgumentException("Enter a valid UIN");
        }
        String previous = prefs.getString("acc_uin", "").trim();
        SharedPreferences.Editor edit = prefs.edit();
        Set<String> uins = new HashSet<>(accounts(prefs));
        uins.add(uin);
        edit.putStringSet(ACCOUNTS, uins);
        if (!uin.equals(previous)) {
            for (String field : FIELDS) {
                String active = "acc_" + field;
                if (!previous.isEmpty()) {
                    edit.putString(key(previous, field), prefs.getString(active, ""));
                }
                // On first use, retain settings entered before the first UIN.
                String fallback = previous.isEmpty() && !prefs.contains(key(uin, field))
                        ? prefs.getString(active, "") : "";
                edit.putString(active, prefs.getString(key(uin, field), fallback));
            }
        }
        if (previous.isEmpty()) CredentialStore.copyUnassigned(prefs, edit, uin);
        edit.putString("acc_uin", uin);
        if (password != null) {
            CredentialStore.write(edit, CredentialStore.accountKey(uin, false), password);
        }
        if (!edit.commit()) throw new IllegalArgumentException("Could not save the account");
    }

    private static String key(String uin, String field) {
        return "saved_account." + uin + "." + field;
    }
}
