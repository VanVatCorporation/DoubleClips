package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Formulas on clip properties (Advanced editing, experimental). A clip may carry a formula for a property (clip.formulas, keyed by the
 * property name: "PosX", "ScaleX", "Opacity"...; "text" for the text content). While Advanced editing is ON, the formula's result
 * replaces the property's value (plain or keyframed) everywhere the editor reads it: the preview and the export go through the same
 * place, so they match. While it is OFF, or when a formula fails, the property keeps its plain value.
 *
 * Variables a formula can use: time (seconds into the clip), frame (time x fps), duration (the clip's length), progress (time / duration,
 * 0..1), fps, value (what the property would be without the formula). Nothing else exists. See Expression.
 */
public final class Formulas {
    private Formulas() {}

    /** Advanced editing switch; AppSettings keeps it in step. Off = no formula is ever run. */
    public static volatile boolean enabled = false;
    /** The project's frame rate, set by the editor when a project opens (only used for the "frame" and "fps" variables). */
    public static volatile int fps = 30;

    public static final String TEXT = "text";

    /** Reads the Advanced editing switch (Settings) into {@link #enabled}. Call when an editor opens and when the switch changes. */
    public static void refresh(android.content.Context context) {
        enabled = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context.getApplicationContext())
                .getBoolean("advanced_editing", false);
        com.vanvatcorporation.drivekit.AssetKind.scriptsVisible = enabled;
    }

    private static final ThreadLocal<Float> TEXT_TIME = new ThreadLocal<>();

    /** The (global) time of the frame the calling render thread is drawing: a text clip's formula text is evaluated at it. */
    public static void setTextTime(float globalTime) { TEXT_TIME.set(globalTime); }

    /** The time set by {@link #setTextTime} on this thread, else 0. */
    public static float textTime() { Float t = TEXT_TIME.get(); return t == null ? 0f : t; }

    private static final Map<String, Object> CACHE = new ConcurrentHashMap<>();   // source -> Expression | ExprException
    private static final int CACHE_MAX = 512;

    private static Object compiled(String source) {
        Object c = CACHE.get(source);
        if (c != null) return c;
        if (CACHE.size() >= CACHE_MAX) CACHE.clear();
        try { c = Expression.compile(source); } catch (Expression.ExprException e) { c = e; }
        CACHE.put(source, c);
        return c;
    }

    /** The formula the clip has for this property, null when there is none. */
    public static String get(Clip clip, String key) {
        if (clip == null || clip.formulas == null) return null;
        String f = clip.formulas.get(key);
        return f == null || f.trim().isEmpty() ? null : f;
    }

    /** Does the clip carry any formula at all (so the UI can show the "script disabled" mark while the setting is off)? */
    public static boolean hasAny(Clip clip) {
        return clip != null && clip.formulas != null && !clip.formulas.isEmpty();
    }

    /** Sets (or, with null / blank, removes) the clip's formula for a property. */
    public static void set(Clip clip, String key, String source) {
        if (source == null || source.trim().isEmpty()) {
            if (clip.formulas != null) { clip.formulas.remove(key); if (clip.formulas.isEmpty()) clip.formulas = null; }
            return;
        }
        if (clip.formulas == null) clip.formulas = new java.util.LinkedHashMap<>();
        clip.formulas.put(key, source.trim());
    }

    private static Map<String, Object> vars(Clip clip, float globalTime, double value) {
        double time = Math.max(0, globalTime - clip.startTime);
        double dur = clip.duration;
        int f = Math.max(1, fps);
        Map<String, Object> v = new HashMap<>(8);
        v.put("time", time);
        v.put("frame", (double) Math.round(time * f));
        v.put("duration", dur);
        v.put("progress", dur > 0 ? Math.max(0, Math.min(1, time / dur)) : 0.0);
        v.put("fps", (double) f);
        v.put("value", value);
        return v;
    }

    /** The property's value at this (global) time: the formula's result, or `plain` when there is no formula, the setting is off or it fails. */
    public static float number(Clip clip, String key, float globalTime, float plain) {
        if (!enabled) return plain;
        String src = get(clip, key);
        if (src == null) return plain;
        Object c = compiled(src);
        if (!(c instanceof Expression)) return plain;
        try {
            double d = ((Expression) c).evalNumber(vars(clip, globalTime, plain));
            return (float) d;
        } catch (Expression.ExprException e) {
            return plain;
        }
    }

    /** The text at this (global) time: the formula's text, or `plain`. */
    public static String text(Clip clip, float globalTime, String plain) {
        if (!enabled) return plain;
        String src = get(clip, TEXT);
        if (src == null) return plain;
        Object c = compiled(src);
        if (!(c instanceof Expression)) return plain;
        try {
            return ((Expression) c).evalString(vars(clip, globalTime, 0));
        } catch (Expression.ExprException e) {
            return plain;
        }
    }

    /** The properties a formula can drive in version 1 (a script may only carry these). */
    public static final String[] KEYS = {"PosX", "PosY", "ScaleX", "ScaleY", "Rot", "Opacity", TEXT};

    public static boolean isKey(String key) {
        for (String k : KEYS) if (k.equals(key)) return true;
        return false;
    }

    /** Checks a formula the way the editor will run it (a trial run at the clip's start). Returns null when fine, else a message for the user. */
    public static String check(Clip clip, String key, String source) {
        return checkSource(key, source, clip.startTime, clip.duration);
    }

    /** Same, without a clip (a script file is checked before it is applied to any clip). */
    public static String checkSource(String key, String source, float startTime, float duration) {
        if (source == null || source.trim().isEmpty()) return null;
        try {
            Expression e = Expression.compile(source);
            for (String n : e.names()) {
                if (!n.equals("time") && !n.equals("frame") && !n.equals("duration") && !n.equals("progress") && !n.equals("fps") && !n.equals("value")) {
                    return "Unknown name '" + n + "'. Use time, frame, duration, progress, fps or value.";
                }
            }
            Map<String, Object> v = new HashMap<>(8);
            v.put("time", 0.0); v.put("frame", 0.0); v.put("duration", (double) duration); v.put("progress", 0.0);
            v.put("fps", (double) Math.max(1, fps)); v.put("value", 0.0);
            if (key.equals(TEXT)) e.evalString(v); else e.evalNumber(v);
            return null;
        } catch (Expression.ExprException ex) {
            return ex.getMessage();
        }
    }
}
