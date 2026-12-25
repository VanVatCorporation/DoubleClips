package com.vanvatcorporation.doubleclips.helper;

import android.content.Context;

import androidx.preference.PreferenceManager;

/** Settings > "Edge scroll speed": how fast the timeline scrolls while something is held at its edge, in percent of the normal speed. */
public final class EdgeScrollSpeed {
    public static final String KEY = "edge_scroll_speed";
    public static final int DEFAULT = 100, MIN = 25, MAX = 300, STEP = 25;

    private EdgeScrollSpeed() {}

    /** To the nearest step the slider offers. */
    public static int round(int percent) {
        return Math.max(MIN, Math.min(MAX, Math.round(percent / (float) STEP) * STEP));
    }

    public static float factor(Context context) {
        return round(PreferenceManager.getDefaultSharedPreferences(context).getInt(KEY, DEFAULT)) / 100f;
    }

    /** A scroll of {@code pixels} per tick at the chosen speed; never rounded down to standing still. */
    public static int scale(Context context, float pixels) {
        if (pixels == 0) return 0;
        int scaled = (int) (pixels * factor(context));
        return scaled != 0 ? scaled : pixels < 0 ? -1 : 1;
    }
}
