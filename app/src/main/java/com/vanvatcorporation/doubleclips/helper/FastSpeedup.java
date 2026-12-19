package com.vanvatcorporation.doubleclips.helper;

import android.content.Context;

import androidx.preference.PreferenceManager;

/**
 * Settings > "Fast speedup": from this speed on ("30x" unless changed) an export may show the keyframe nearest to the exact
 * frame, when one is within a quarter of an output frame. That is the only frame it has to decode, so it is much faster.
 * Slower clips, and every clip when the setting is 0, always show the exact frame.
 */
public final class FastSpeedup {
    public static final String KEY = "fast_speedup";
    public static final float DEFAULT = 30f;

    private FastSpeedup() {}

    /** What was typed as a speed ("30", "30x", "0"), or -1 when it isn't one. */
    public static float parse(String typed) {
        try {
            float v = Float.parseFloat(typed.trim().replace(',', '.').replaceAll("[xX]$", ""));
            return v < 0 || Float.isNaN(v) || Float.isInfinite(v) ? -1 : v == 0 ? 0 : Math.max(1f, Math.min(10000f, v));
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** "30" rather than "30.0". */
    public static String format(float speed) {
        return speed == Math.rint(speed) ? String.valueOf((long) speed) : String.valueOf(speed);
    }

    /** The speed, 0 = never. */
    public static float speed(Context context) {
        float v = parse(PreferenceManager.getDefaultSharedPreferences(context).getString(KEY, format(DEFAULT)));
        return v < 0 ? DEFAULT : v;
    }

    /** The same as source seconds one output frame moves on: from here on a keyframe may stand in. Infinity = never. */
    public static double minStep(Context context, double exportFps) {
        float speed = speed(context);
        return speed <= 0 || exportFps <= 0 ? Double.POSITIVE_INFINITY : speed / exportFps;
    }
}
