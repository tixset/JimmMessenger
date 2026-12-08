package org.jimm.android;

import android.content.Context;

import androidx.preference.PreferenceManager;

import java.util.Calendar;

public final class QuietHours {
    static final String ENABLED = "notif_quiet_hours";
    static final String START = "notif_quiet_start";
    static final String END = "notif_quiet_end";
    static final String DAYS = "notif_quiet_days";
    static final int DEFAULT_START = 22 * 60;
    static final int DEFAULT_END = 7 * 60;
    static final int EVERY_DAY = 127;

    private QuietHours() {}

    public static boolean active(Context context) {
        var prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!prefs.getBoolean(ENABLED, false)) return false;
        int start = prefs.getInt(START, DEFAULT_START);
        int end = prefs.getInt(END, DEFAULT_END);
        int days = prefs.getInt(DAYS, EVERY_DAY);
        var now = Calendar.getInstance();
        int minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        int day = (now.get(Calendar.DAY_OF_WEEK) + 5) % 7;
        if (start == end) return (days & (1 << day)) != 0;
        if (start < end) return minute >= start && minute < end && (days & (1 << day)) != 0;
        if (minute < end) day = (day + 6) % 7;
        else if (minute < start) return false;
        return (days & (1 << day)) != 0;
    }
}
