package org.jimm.android.net;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class MessageNotificationReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!MessageNotifications.ACTION_READ.equals(intent.getAction())) return;
        String account = intent.getStringExtra("account");
        String scope = intent.getStringExtra("scope");
        String peer = intent.getStringExtra("peer");
        long through = intent.getLongExtra("through", 0);
        if (account == null || !account.matches("[0-9]{1,10}") || peer == null
                || !peer.matches("[0-9]{1,10}") || scope == null || through <= 0) return;
        var pending = goAsync();
        IcqGateway.get(context).markNotificationRead(account, scope, peer, through, pending::finish);
    }
}
