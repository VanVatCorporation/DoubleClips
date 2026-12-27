package com.vanvatcorporation.doubleclips.helper;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;

import androidx.preference.PreferenceManager;

import java.util.function.BooleanSupplier;

/**
 * Settings > "Auto-save": the project is written once nothing was done in the editor for the chosen time. Every touch and every edit
 * starts the wait over; playback doesn't (somebody who watches isn't editing). UI thread only.
 */
public final class AutoSave {
    public static final String KEY = "auto_save", KEY_SECONDS = "auto_save_seconds";
    public static final float DEFAULT_SECONDS = 3f, MIN_SECONDS = 1f, MAX_SECONDS = 600f;

    private final Context context;
    /** Writes the project when it differs from its file. */
    private final Runnable save;
    /** Something is open or under way that must not be cut in half (a voiceover take, a dialog over the editor). */
    private final BooleanSupplier busy;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable waited = this::waited;
    private long lastActivity;
    private boolean waiting, touching;

    public AutoSave(Context context, BooleanSupplier busy, Runnable save) {
        this.context = context;
        this.busy = busy;
        this.save = save;
    }

    public void touch(MotionEvent event) {
        int action = event.getActionMasked();
        touching = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL;
        edited();
    }

    /** Something was done, or may have been. */
    public void edited() {
        lastActivity = SystemClock.uptimeMillis();
        if (waiting) return;            // one wait is enough: at its end it is known how long nothing was done
        waiting = true;
        handler.postDelayed(waited, idleMillis(context));
    }

    /** The project was written, or the editor leaves the screen. */
    public void stop() {
        handler.removeCallbacks(waited);
        waiting = false;
        touching = false;
    }

    private void waited() {
        waiting = false;
        if (!isOn(context)) return;
        if (touching || busy.getAsBoolean()) lastActivity = SystemClock.uptimeMillis();
        long left = left(SystemClock.uptimeMillis(), lastActivity, idleMillis(context));
        if (left > 0) {
            waiting = true;
            handler.postDelayed(waited, left);
        } else save.run();
    }

    /** How much of the wait is left; 0 = save now. */
    static long left(long now, long lastActivity, long idle) { return Math.max(0, idle - (now - lastActivity)); }

    public static boolean isOn(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY, true);
    }

    private static long idleMillis(Context context) { return (long) (seconds(context) * 1000); }

    public static float seconds(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        float v = parse(prefs.getString(KEY_SECONDS, format(DEFAULT_SECONDS)));
        return v < 0 ? DEFAULT_SECONDS : v;
    }

    /** What was typed as seconds, kept between 1 and 600, or -1 when it isn't a number above 0. */
    public static float parse(String typed) {
        try {
            float v = Float.parseFloat(typed.trim().replace(',', '.'));
            return !(v > 0) || Float.isInfinite(v) ? -1 : Math.max(MIN_SECONDS, Math.min(MAX_SECONDS, v));
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** "3" rather than "3.0". */
    public static String format(float seconds) {
        return seconds == Math.rint(seconds) ? String.valueOf((long) seconds) : String.valueOf(seconds);
    }
}
