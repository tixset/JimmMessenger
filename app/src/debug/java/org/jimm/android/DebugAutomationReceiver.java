package org.jimm.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.jimm.android.logging.AppLogger;

/**
 * Headless automation entrypoint for adb-driven debug scenarios.
 */
public class DebugAutomationReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        PendingResult pendingResult = goAsync();
        AppLogger.log("AUTO", "DebugAutomationReceiver invoked via broadcast");
        DebugAutomationRunner.execute(context, intent, pendingResult::finish);
    }
}