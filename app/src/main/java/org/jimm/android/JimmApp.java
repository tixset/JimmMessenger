package org.jimm.android;

import android.app.Application;
import android.app.LocaleManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.LocaleList;
import android.util.TypedValue;
import android.view.View;
import android.view.Window;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.preference.PreferenceManager;

import org.jimm.android.logging.AppLogger;
import org.jimm.legacy.LegacyTrace;

public class JimmApp extends Application {
    private static boolean pendingStartupAutoConnect = true;

    @Override
    public void onCreate() {
        super.onCreate();
        applyLanguage(this, PreferenceManager.getDefaultSharedPreferences(this)
                .getString("ui_language", "auto"));
        AppLogger.init(this);
        AppLogger.log("APP", "Application started");
        org.jimm.android.net.FileTransfers.initialize(this);
        try {
            CredentialStore.migrate(PreferenceManager.getDefaultSharedPreferences(this));
        } catch (IllegalArgumentException ex) {
            AppLogger.log("APP", ex.getMessage());
        }
        LegacyTrace.setListener((tag, message) -> AppLogger.log("LEGACY-" + tag, message));

        AutoStatus autoStatus = new AutoStatus(this);
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(android.app.Activity activity, Bundle savedInstanceState) {
                applySystemBars(activity);
                AppLogger.log("LIFECYCLE", activity.getClass().getSimpleName() + " created");
            }

            @Override
            public void onActivityStarted(android.app.Activity activity) {
                autoStatus.started();
                AppLogger.log("LIFECYCLE", activity.getClass().getSimpleName() + " started");
            }

            @Override
            public void onActivityResumed(android.app.Activity activity) {
                QuickNavigation.update(activity);
                applySystemBars(activity);
                AppLogger.log("LIFECYCLE", activity.getClass().getSimpleName() + " resumed");
            }

            @Override
            public void onActivityPaused(android.app.Activity activity) {
            }

            @Override
            public void onActivityStopped(android.app.Activity activity) {
                autoStatus.stopped();
            }

            @Override
            public void onActivitySaveInstanceState(android.app.Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(android.app.Activity activity) {
                AppLogger.log("LIFECYCLE", activity.getClass().getSimpleName() + " destroyed");
            }
        });

        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            AppLogger.logError("CRASH", "Uncaught exception in thread " + thread.getName(), throwable);
            if (previous != null) {
                previous.uncaughtException(thread, throwable);
            }
        });

        applyNightMode(this);
    }

    public static void applyLanguage(android.content.Context context, String preference) {
        String tag = "en".equals(preference) || "ru".equals(preference) ? preference : "";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LocaleManager localeManager = context.getSystemService(LocaleManager.class);
            LocaleList selection = LocaleList.forLanguageTags(tag);
            if (localeManager != null && !selection.equals(localeManager.getApplicationLocales())) {
                localeManager.setApplicationLocales(selection);
            }
        } else {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag));
        }
    }

    public static android.content.Context localizedContext(android.content.Context context) {
        return androidx.core.content.ContextCompat.getContextForLanguage(context);
    }

    private static void applySystemBars(android.app.Activity activity) {
        TypedValue tv = new TypedValue();
        int headerColor = Color.BLACK;
        if (activity.getTheme().resolveAttribute(R.attr.headerColor, tv, true)) {
            headerColor = tv.data;
        }

        Window window = activity.getWindow();
        window.setStatusBarColor(headerColor);
        window.setNavigationBarColor(headerColor);

        View decor = window.getDecorView();
        int flags = decor.getSystemUiVisibility();
        boolean lightBars = androidx.core.graphics.ColorUtils.calculateLuminance(headerColor) > 0.5;
        int lightFlags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            lightFlags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        decor.setSystemUiVisibility(lightBars ? flags | lightFlags : flags & ~lightFlags);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
    }

    /** Called from settings screen immediately when user picks a new value. */
    public static void applyNightMode(android.content.Context context) {
        String scheme = PreferenceManager
                .getDefaultSharedPreferences(context)
                .getString("ui_color_scheme", "auto");
        switch (scheme) {
            case "dark":
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
                break;
            case "light":
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
                break;
            default: // "auto"
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
                break;
        }
    }

    public static synchronized boolean consumeStartupAutoConnectFlag() {
        boolean out = pendingStartupAutoConnect;
        pendingStartupAutoConnect = false;
        return out;
    }
}
