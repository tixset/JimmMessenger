package org.jimm.android;

import android.app.Activity;
import android.os.Bundle;
import org.jimm.android.logging.AppLogger;

/**
 * ADB-driven automation entrypoint for unattended debug loops.
 *
 * Examples:
 * adb shell am start -n org.jimm.android/.DebugAutomationActivity --es scenario auth
 * adb shell am start -n org.jimm.android/.DebugAutomationActivity --es scenario connect-search --es query 100003 --es output_name autodebug.txt
 */
public class DebugAutomationActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppLogger.log("AUTO", "DebugAutomationActivity started via am start; broadcast receiver is preferred to avoid showing a blank screen");
        DebugAutomationRunner.execute(this, getIntent(), this::finish);
    }
}