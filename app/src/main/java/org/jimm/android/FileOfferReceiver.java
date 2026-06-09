package org.jimm.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.jimm.android.net.IcqGateway;

/**
 * Receives Accept/Reject actions from the file-offer notification.
 */
public class FileOfferReceiver extends BroadcastReceiver {
    public static final String ACTION_ACCEPT = "org.jimm.android.FILE_OFFER_ACCEPT";
    public static final String ACTION_REJECT = "org.jimm.android.FILE_OFFER_REJECT";
    public static final String EXTRA_OFFER_ID = "offer_id";

    @Override
    public void onReceive(Context context, Intent intent) {
        String offerId = intent.getStringExtra(EXTRA_OFFER_ID);
        if (offerId == null) {
            return;
        }
        if (ACTION_ACCEPT.equals(intent.getAction())) {
            IcqGateway.acceptFileOffer(offerId);
        } else if (ACTION_REJECT.equals(intent.getAction())) {
            IcqGateway.rejectFileOffer(offerId);
        }
    }
}
