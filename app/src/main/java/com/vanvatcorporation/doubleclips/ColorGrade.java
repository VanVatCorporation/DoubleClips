package com.vanvatcorporation.doubleclips;

import com.google.gson.annotations.Expose;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * The colour grading of one clip (CapCut's Adjust panel): JSON key "colorGrade" on the clip, null = none.
 *
 * <p>Everything that only depends on a pixel's own colour (sliders, HSL, curves, wheels, LUT, automatic corrections, HDR) is baked into
 * ONE small colour table ({@link #bake}), so every renderer only has to look colours up. What needs the picture around a pixel or its
 * place in it (sharpen, clarity, particles, vignette, the mask) is handed over as plain numbers in {@link Look}.
 *
 * <p>Plain Java, the same file on Android and desktop; ColorGrade.swift has the same numbers.
 */
public class ColorGrade implements Serializable {

    // ---- the settings ----------------------------------------------------------------------------

    public static final String TEMP = "temp", TINT = "tint", SATURATION = "saturation", EXPOSURE = "exposure", CONTRAST = "contrast",
            HIGHLIGHT = "highlight", SHADOW = "shadow", WHITES = "whites", BLACKS = "blacks", BRILLIANCE = "brilliance",
            SHARPEN = "sharpen", CLARITY = "clarity", PARTICLES = "particles", FADE = "fade", VIGNETTE = "vignette";
    /** The sliders in panel order; each can be keyframed. */
    public static final String[] SLIDERS = {TEMP, TINT, SATURATION, EXPOSURE, CONTRAST, HIGHLIGHT, SHADOW, WHITES, BLACKS, BRILLIANCE,
            SHARPEN, CLARITY, PARTICLES, FADE, VIGNETTE};

    /** HSL: the eight colours and where each sits on the hue circle, degrees. */
    public static final String[] HUES = {"red", "orange", "yellow", "green", "cyan", "blue", "purple", "magenta"};
    private static final float[] HUE_AT = {0, 30, 60, 120, 180, 240, 280, 320};
    public static final int LUMA = 0, RED = 1, GREEN = 2, BLUE = 3;
    /** Points of the user's own LUT per axis as it is kept in the project, and of the baked table. */
    public static final int STORED = 17, BAKED = 32;

    @Expose public boolean enabled = true;
    /** Slider values that aren't 0, -100 ... 100 (sharpen, clarity, particles and fade 0 ... 100). */
    @Expose public TreeMap<String, Float> basic;
    /** Keyframed sliders: [clip-local seconds, value] in time order. Such a slider ignores {@link #basic}. */
    @Expose public TreeMap<String, List<float[]>> keys;
    /** Auto adjust: amount 0 ... 100, black point, white point, gamma, saturation. */
    @Expose public float[] auto;
    /** Color correction: amount, red, green, blue gain. */
    @Expose public float[] balance;
    /** Color match: amount, then mean Y U V and spread Y U V of this clip's picture, then of the picture to look like. */
    @Expose public float[] match;
    /** 8 colours x hue, saturation, brightness, each -100 ... 100. */
    @Expose public float[] hsl;
    /** Luma, red, green, blue: x, y, x, y ... in 0 ... 1, by x. An empty one is a straight line. */
    @Expose public float[][] curves;
    /** Four wheels x red, green, blue, brightness, each -1 ... 1: shadows, middle, "tint" (the highlights' gain), offset. */
    @Expose public float[] primary;
    /** The same for the Log wheels: shadow, middle tone, highlight, offset. */
    @Expose public float[] log;
    /** How strong the wheels are, 0 ... 100. */
    @Expose public float wheels = 100;
    @Expose public Lut lut;
    @Expose public Hdr hdr;
    @Expose public Mask mask;

    /** A look-up table the user imported; it lives in the project itself, so it goes wherever the project goes. */
    public static class Lut implements Serializable {
        @Expose public String name;
        @Expose public float amount = 100;
        @Expose public boolean protectSkin;
        /** {@link #STORED}³ x RGB bytes (red changes fastest), base64. */
        @Expose public String data;
        private transient byte[] bytes;

        byte[] bytes() {
            if (bytes == null) bytes = fromBase64(data);
            return bytes;
        }

        boolean usable() { return bytes().length == STORED * STORED * STORED * 3; }
    }

    /** HDR footage shown as ordinary colours. */
    public static class Hdr implements Serializable {
        /** "hlg" or "pq": what the footage was filmed in. */
        @Expose public String from = "hlg";
        @Expose public float opacity = 100;
        @Expose public float nits = 1000;
    }

    /** Where in the picture the grade shows. */
    public static class Mask implements Serializable {
        public static final String[] TYPES = {"linear", "mirror", "circle", "rect"};
        @Expose public String type = "circle";
        /** Centre and size in fractions of the picture. */
        @Expose public float x = 0.5f, y = 0.5f, w = 0.5f, h = 0.5f;
        /** Degrees, clockwise. */
        @Expose public float rotation;
        /** 0 ... 100. */
        @Expose public float feather = 20;
        @Expose public boolean invert;

        /** 1 linear, 2 mirror, 3 circle, 4 rectangle: the shaders' numbers. */
        public int kind() { return Math.max(0, Arrays.asList(TYPES).indexOf(type)) + 1; }
    }

    public static float min(String slider) {
        return SHARPEN.equals(slider) || CLARITY.equals(slider) || PARTICLES.equals(slider) || FADE.equals(slider) ? 0 : -100;
    }

    /** The slider's name in the panel (English, translated by the panel). */
    public static String title(String slider) {
        return Character.toUpperCase(slider.charAt(0)) + slider.substring(1);
    }

    // ---- reading and changing it -----------------------------------------------------------------

    /** The slider's own value, whatever its keyframes say. */
    public float get(String slider) {
        Float v = basic == null ? null : basic.get(slider);
        return v == null ? 0 : v;
    }

    public void set(String slider, float value) {
        float v = Float.isNaN(value) ? 0 : Math.max(min(slider), Math.min(100, value));
        if (basic == null) basic = new TreeMap<>();
        if (v == 0) basic.remove(slider); else basic.put(slider, v);
        if (basic.isEmpty()) basic = null;
    }

    public boolean isKeyed(String slider) { return keys != null && keys.get(slider) != null && !keys.get(slider).isEmpty(); }

    public boolean isKeyed() {
        if (keys != null) for (String s : keys.keySet()) if (isKeyed(s)) return true;
        return false;
    }

    /** The slider at a clip-local time. */
    public float at(String slider, double time) {
        if (!isKeyed(slider)) return get(slider);
        List<float[]> k = keys.get(slider);
        float[] before = k.get(0);
        for (float[] next : k) {
            if (time < next[0]) {
                if (next == before) return next[1];
                double u = (time - before[0]) / Math.max(1e-6, next[0] - before[0]);
                return (float) (before[1] + (next[1] - before[1]) * (1 - Math.cos(Math.PI * u)) / 2);
            }
            before = next;
        }
        return before[1];
    }

    /** The index of the slider's keyframe within {@code near} seconds of the time, or -1. */
    public int keyAt(String slider, double time, double near) {
        if (isKeyed(slider)) {
            List<float[]> k = keys.get(slider);
            for (int i = 0; i < k.size(); i++) if (Math.abs(k.get(i)[0] - time) <= near) return i;
        }
        return -1;
    }

    /** Puts a keyframe at the time (or changes the one within {@code near} of it). */
    public void putKey(String slider, double time, float value, double near) {
        int i = keyAt(slider, time, near);
        if (i >= 0) { keys.get(slider).get(i)[1] = value; return; }
        if (keys == null) keys = new TreeMap<>();
        List<float[]> k = keys.get(slider);
        if (k == null) { k = new ArrayList<>(); keys.put(slider, k); }
        int at = 0;
        while (at < k.size() && k.get(at)[0] < time) at++;
        k.add(at, new float[]{(float) time, value});
    }

    /** Takes a keyframe away; the last one leaves its value as the slider's own. */
    public void removeKey(String slider, int index) {
        List<float[]> k = keys.get(slider);
        float[] gone = k.remove(index);
        if (k.isEmpty()) {
            keys.remove(slider);
            if (keys.isEmpty()) keys = null;
            set(slider, gone[1]);
        }
    }

    /** A slider moved at a time: its keyframe there when it is keyframed, else its own value. */
    public void change(String slider, double time, float value, double near) {
        if (isKeyed(slider)) putKey(slider, time, value, near); else set(slider, value);
    }

    public void reset(String slider) {
        set(slider, 0);
        if (keys != null) { keys.remove(slider); if (keys.isEmpty()) keys = null; }
    }

    /** The clip's start moved by {@code delta} against its footage: the keyframes stay on their frames. */
    public void shiftKeys(float delta) {
        if (keys != null) for (List<float[]> k : keys.values()) for (float[] p : k) p[0] += delta;
    }

    /** The same settings with every slider at its value of one moment (no keyframes). */
    public ColorGrade frozenAt(double time) {
        ColorGrade out = copy(this);
        for (String s : SLIDERS) if (isKeyed(s)) { out.reset(s); out.set(s, at(s, time)); }
        return out;
    }

    public static ColorGrade copy(ColorGrade g) {
        if (g == null) return null;
        ColorGrade o = new ColorGrade();
        o.enabled = g.enabled;
        o.basic = g.basic == null ? null : new TreeMap<>(g.basic);
        if (g.keys != null) {
            o.keys = new TreeMap<>();
            for (Map.Entry<String, List<float[]>> e : g.keys.entrySet()) {
                List<float[]> k = new ArrayList<>();
                for (float[] p : e.getValue()) k.add(p.clone());
                o.keys.put(e.getKey(), k);
            }
        }
        o.auto = clone(g.auto);
        o.balance = clone(g.balance);
        o.match = clone(g.match);
        o.hsl = clone(g.hsl);
        if (g.curves != null) {
            o.curves = new float[g.curves.length][];
            for (int i = 0; i < g.curves.length; i++) o.curves[i] = clone(g.curves[i]);
        }
        o.primary = clone(g.primary);
        o.log = clone(g.log);
        o.wheels = g.wheels;
        if (g.lut != null) {
            o.lut = new Lut();
            o.lut.name = g.lut.name;
            o.lut.amount = g.lut.amount;
            o.lut.protectSkin = g.lut.protectSkin;
            o.lut.data = g.lut.data;
            o.lut.bytes = g.lut.bytes;
        }
        if (g.hdr != null) {
            o.hdr = new Hdr();
            o.hdr.from = g.hdr.from;
            o.hdr.opacity = g.hdr.opacity;
            o.hdr.nits = g.hdr.nits;
        }
        if (g.mask != null) {
            Mask m = new Mask();
            m.type = g.mask.type;
            m.x = g.mask.x; m.y = g.mask.y; m.w = g.mask.w; m.h = g.mask.h;
            m.rotation = g.mask.rotation;
            m.feather = g.mask.feather;
            m.invert = g.mask.invert;
            o.mask = m;
        }
        return o;
    }

    private static float[] clone(float[] a) { return a == null ? null : a.clone(); }

    private static boolean flat(float[] a) {
        if (a != null) for (float v : a) if (v != 0) return false;
        return true;
    }

    /** True when the settings change nothing (the clip then keeps no grade at all). */
    public boolean isNeutral() {
        return basic == null && !isKeyed() && auto == null && balance == null && match == null && flat(hsl) && flatCurves()
                && flat(primary) && flat(log) && lut == null && hdr == null && mask == null;
    }

    private boolean flatCurves() {
        if (curves != null) for (float[] c : curves) if (c != null && c.length > 0) return false;
        return true;
    }

    public static boolean same(ColorGrade a, ColorGrade b) {
        if (a == null || b == null) return a == b;
        if (!a.colours(null).equals(b.colours(null)) || a.enabled != b.enabled) return false;
        for (String s : SLIDERS) {
            if (a.get(s) != b.get(s) || a.isKeyed(s) != b.isKeyed(s)) return false;
            if (a.isKeyed(s) && !Arrays.deepEquals(a.keys.get(s).toArray(), b.keys.get(s).toArray())) return false;
        }
        Mask m = a.mask, n = b.mask;
        if (m == null || n == null) return m == n;
        return m.kind() == n.kind() && m.x == n.x && m.y == n.y && m.w == n.w && m.h == n.h && m.rotation == n.rotation
                && m.feather == n.feather && m.invert == n.invert;
    }

    // ---- what a renderer draws -------------------------------------------------------------------

    /** The grade of one frame. */
    public static final class Look {
        /** RGBA bytes of {@link #BAKED} squares side by side (blue), each red across and green down; null = colours stay. */
        public byte[] table;
        /** Sharpen, clarity, particles (0 ... 1), vignette (-1 ... 1). */
        public final float[] fx = new float[4];
        public Mask mask;
        /** Changes with the time, for the particles. */
        public float seed;
        /** Width / height of the clip as drawn (whoever knows it sets it). */
        public float aspect = 16f / 9;

        public boolean isPlain() { return table == null && fx[0] == 0 && fx[1] == 0 && fx[2] == 0 && fx[3] == 0; }

        /** The mask for the shaders: centre x, y, size w, h, then kind (0 = none), turn in radians, feather 0 ... 1, inverted 0 / 1. */
        public float[] maskNumbers() {
            if (mask == null) return new float[8];
            return new float[]{mask.x, mask.y, mask.w, mask.h, mask.kind(), (float) Math.toRadians(mask.rotation), mask.feather / 100, mask.invert ? 1 : 0};
        }
    }

    /** The last tables made; a table is told apart by the object itself, so a renderer can keep its texture for it. */
    private static final Map<String, byte[]> TABLES = new LinkedHashMap<String, byte[]>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, byte[]> e) { return size() > 24; }
    };

    /** What to draw at a clip-local time, or null when that is nothing. */
    public static Look look(ColorGrade g, double time) {
        if (g == null || !g.enabled) return null;
        Look out = new Look();
        out.fx[0] = g.at(SHARPEN, time) / 100;
        out.fx[1] = g.at(CLARITY, time) / 100;
        out.fx[2] = g.at(PARTICLES, time) / 100;
        out.fx[3] = g.at(VIGNETTE, time) / 100;
        out.mask = g.mask;
        out.seed = (float) (Math.floor(Math.max(0, time) * 24) % 997);
        String key = g.colours(time);
        if (!key.equals(PLAIN)) {
            synchronized (TABLES) { out.table = TABLES.get(key); }
            if (out.table == null) {
                out.table = g.bake(time);
                synchronized (TABLES) { TABLES.put(key, out.table); }
            }
        }
        return out.isPlain() ? null : out;
    }

    private static final String PLAIN = new ColorGrade().colours(0.0);

    /** Every setting the table depends on, as text; {@code time} null leaves the sliders out. */
    private String colours(Double time) {
        StringBuilder s = new StringBuilder();
        if (time != null) {
            for (String n : SLIDERS) {
                if (n.equals(SHARPEN) || n.equals(CLARITY) || n.equals(PARTICLES) || n.equals(VIGNETTE)) continue;
                s.append(Math.round(at(n, time) * 10)).append(',');
            }
        }
        s.append(Arrays.toString(auto)).append(Arrays.toString(balance)).append(Arrays.toString(match));
        s.append(flat(hsl) ? "" : Arrays.toString(hsl)).append('|').append(flatCurves() ? "" : Arrays.deepToString(curves));
        if (!flat(primary) || !flat(log)) s.append(Arrays.toString(primary)).append(Arrays.toString(log)).append(wheels);
        s.append('|');
        if (lut != null) s.append(lut.name).append(lut.amount).append(lut.protectSkin).append(lut.data == null ? 0 : lut.data.hashCode());
        s.append('|');
        if (hdr != null) s.append(hdr.from).append(hdr.opacity).append(',').append(hdr.nits);
        return s.toString();
    }

    private byte[] bake(double time) {
        int n = BAKED;
        Maths m = new Maths(this, time);
        byte[] out = new byte[n * n * n * 4];
        float[] c = new float[3];
        for (int b = 0; b < n; b++) for (int g = 0; g < n; g++) for (int r = 0; r < n; r++) {
            c[0] = r / (n - 1f);
            c[1] = g / (n - 1f);
            c[2] = b / (n - 1f);
            m.apply(c);
            int at = (g * n * n + b * n + r) * 4;
            for (int k = 0; k < 3; k++) out[at + k] = (byte) Math.round(clamp(c[k]) * 255);
            out[at + 3] = (byte) 255;
        }
        return out;
    }

    /** The table as the text of a .cube file (for ffmpeg's lut3d). */
    public static String cube(byte[] table) {
        int n = BAKED;
        StringBuilder s = new StringBuilder(n * n * n * 27).append("LUT_3D_SIZE ").append(n).append('\n');
        for (int b = 0; b < n; b++) for (int g = 0; g < n; g++) for (int r = 0; r < n; r++) {
            int at = (g * n * n + b * n + r) * 4;
            for (int k = 0; k < 3; k++) s.append(String.format(Locale.US, "%.5f", (table[at + k] & 255) / 255f)).append(k < 2 ? ' ' : '\n');
        }
        return s.toString();
    }

    /** One colour (0 ... 1, changed in place) through the whole grade, unrounded. */
    public void apply(float[] rgb, double time) { new Maths(this, time).apply(rgb); }

    // ---- the maths -------------------------------------------------------------------------------

    private static float clamp(float v) { return v > 0 ? Math.min(v, 1) : 0; }
    private static float luma(float[] c) { return 0.299f * c[0] + 0.587f * c[1] + 0.114f * c[2]; }
    private static float smooth(float a, float b, float x) { float t = clamp((x - a) / (b - a)); return t * t * (3 - 2 * t); }
    private static float mix(float a, float b, float t) { return a + (b - a) * t; }

    /** The settings of one moment, ready to run on many colours. */
    private static final class Maths {
        final ColorGrade g;
        final float temp, tint, saturation, exposure, contrast, highlight, shadow, whites, blacks, brilliance, fade;
        final float[][] tables = new float[4][];
        final boolean hslOn, primaryOn, logOn, toneOn;
        final float[] was = new float[3];

        Maths(ColorGrade g, double time) {
            this.g = g;
            temp = g.at(TEMP, time) / 100;
            tint = g.at(TINT, time) / 100;
            saturation = g.at(SATURATION, time) / 100;
            exposure = (float) Math.pow(2, g.at(EXPOSURE, time) / 100 * 1.5 / 2.2);   // stops of light on gamma-coded colours
            contrast = g.at(CONTRAST, time) / 100;
            highlight = g.at(HIGHLIGHT, time) / 100;
            shadow = g.at(SHADOW, time) / 100;
            whites = g.at(WHITES, time) / 100;
            blacks = g.at(BLACKS, time) / 100;
            brilliance = g.at(BRILLIANCE, time) / 100;
            fade = g.at(FADE, time) / 100;
            toneOn = highlight != 0 || shadow != 0 || whites != 0 || blacks != 0 || brilliance != 0;
            hslOn = g.hsl != null && g.hsl.length == 24 && !flat(g.hsl);
            primaryOn = g.primary != null && g.primary.length == 16 && !flat(g.primary);
            logOn = g.log != null && g.log.length == 16 && !flat(g.log);
            if (g.curves != null) for (int i = 0; i < 4 && i < g.curves.length; i++) tables[i] = curveTable(g.curves[i], 256);
        }

        void apply(float[] c) {
            if (g.hdr != null) hdr(c, g.hdr);
            if (g.balance != null && g.balance.length == 4) {
                float k = g.balance[0] / 100;
                for (int i = 0; i < 3; i++) c[i] *= mix(1, g.balance[i + 1], k);
            }
            if (g.auto != null && g.auto.length == 5) auto(c, g.auto);
            if (g.match != null && g.match.length == 13) match(c, g.match);
            if (g.lut != null && g.lut.usable()) lut(c, g.lut);

            if (temp != 0) { c[0] *= 1 + 0.25f * temp; c[2] *= 1 - 0.25f * temp; }
            if (tint != 0) { c[0] *= 1 + 0.08f * tint; c[1] *= 1 - 0.16f * tint; c[2] *= 1 + 0.08f * tint; }
            for (int i = 0; i < 3; i++) {
                c[i] = c[i] * exposure;
                if (contrast > 0) { float x = clamp(c[i]); c[i] += contrast * 1.1f * (x * x * (3 - 2 * x) - x); }
                else if (contrast < 0) c[i] += contrast * 0.6f * (c[i] - 0.5f);
            }
            if (toneOn) {
                float y = clamp(luma(c)), n = 1 - y;
                float low = y * n * n * n / 0.105f, high = y * y * y * n / 0.105f;
                float to = y + 0.09f * (shadow + 0.7f * brilliance) * low + 0.09f * (highlight - 0.35f * brilliance) * high
                        + 0.18f * whites * y * y * y * y + 0.12f * blacks * n * n * n * n;
                relight(c, y, to);
                if (brilliance != 0) saturate(c, 1 + 0.12f * brilliance);
            }
            if (saturation != 0) saturate(c, 1 + saturation);
            if (fade != 0) for (int i = 0; i < 3; i++) c[i] = mix(c[i], 0.16f + c[i] * 0.74f, fade);
            if (hslOn) hsl(c, g.hsl);
            for (int i = 0; i < 3; i++) if (tables[i + 1] != null) c[i] = read(tables[i + 1], c[i]);
            if (tables[LUMA] != null) { float y = clamp(luma(c)); relight(c, y, read(tables[LUMA], y)); }
            if ((primaryOn || logOn) && g.wheels > 0) wheels(c);
        }

        private void wheels(float[] c) {
            System.arraycopy(c, 0, was, 0, 3);
            if (primaryOn) {
                float[] p = g.primary;
                for (int i = 0; i < 3; i++) {
                    float lift = 0.25f * (p[i] + p[3]), mid = p[4 + i] + p[7], gain = p[8 + i] + p[11], offset = 0.25f * (p[12 + i] + p[15]);
                    float v = c[i] * (float) Math.pow(2, 0.8 * gain) + lift * (1 - clamp(c[i])) + offset;
                    c[i] = mid == 0 ? v : (float) Math.pow(Math.max(0, v), Math.pow(2, -mid));
                }
            }
            if (logOn) {
                float[] p = g.log;
                float y = clamp(luma(c)), dark = 1 - smooth(0.1f, 0.45f, y), light = smooth(0.55f, 0.9f, y), middle = 1 - dark - light;
                for (int i = 0; i < 3; i++) {
                    c[i] += 0.25f * (dark * (p[i] + p[3]) + middle * (p[4 + i] + p[7]) + light * (p[8 + i] + p[11]) + p[12 + i] + p[15]);
                }
            }
            for (int i = 0; i < 3; i++) c[i] = mix(was[i], c[i], g.wheels / 100);
        }
    }

    /** Takes a colour of brightness {@code y} to brightness {@code to}, keeping it about as colourful as it looks. */
    private static void relight(float[] c, float y, float to) {
        float k = (float) Math.sqrt(Math.max(0, (to + 0.05f) / (y + 0.05f)));
        for (int i = 0; i < 3; i++) c[i] = to + (c[i] - y) * k;
    }

    private static void saturate(float[] c, float k) {
        float y = luma(c);
        for (int i = 0; i < 3; i++) c[i] = y + (c[i] - y) * k;
    }

    private static void auto(float[] c, float[] a) {
        float k = a[0] / 100, y = luma(c), sat = mix(1, a[4], k);
        for (int i = 0; i < 3; i++) {
            float v = (float) Math.pow(clamp((c[i] - a[1]) / Math.max(0.05f, a[2] - a[1])), a[3]);
            c[i] = mix(c[i], v, k);
        }
        if (y > 0) saturate(c, sat);
    }

    private static void match(float[] c, float[] m) {
        float k = m[0] / 100, y = luma(c), u = (c[2] - y) * 0.492f, v = (c[0] - y) * 0.877f;
        float y2 = move(y, m, 0), u2 = move(u, m, 1), v2 = move(v, m, 2);
        y2 = mix(y, y2, k);
        u2 = mix(u, u2, k);
        v2 = mix(v, v2, k);
        c[0] = y2 + v2 / 0.877f;
        c[2] = y2 + u2 / 0.492f;
        c[1] = (y2 - 0.299f * c[0] - 0.114f * c[2]) / 0.587f;
    }

    private static float move(float x, float[] m, int i) {
        return (x - m[1 + i]) * Math.max(0.5f, Math.min(2f, m[10 + i] / Math.max(0.01f, m[4 + i]))) + m[7 + i];
    }

    /** Hue 0 ... 360, and how colourful 0 ... 1 (the spread between the channels). */
    private static float hue(float[] c) {
        float max = Math.max(c[0], Math.max(c[1], c[2])), min = Math.min(c[0], Math.min(c[1], c[2])), d = max - min;
        if (d < 1e-5f) return 0;
        float h = max == c[0] ? (c[1] - c[2]) / d : max == c[1] ? 2 + (c[2] - c[0]) / d : 4 + (c[0] - c[1]) / d;
        return (h * 60 + 360) % 360;
    }

    private static void hsl(float[] c, float[] s) {
        for (int i = 0; i < 3; i++) c[i] = clamp(c[i]);
        float max = Math.max(c[0], Math.max(c[1], c[2])), min = Math.min(c[0], Math.min(c[1], c[2]));
        float strength = smooth(0.02f, 0.2f, max - min);   // greys have no hue to change
        if (strength <= 0) return;
        float h = hue(c);
        int a = 7;
        while (a > 0 && h < HUE_AT[a]) a--;
        int b = (a + 1) % 8;
        float t = (h - HUE_AT[a]) / ((b == 0 ? 360 : HUE_AT[b]) - HUE_AT[a]);
        float dh = mix(s[a * 3], s[b * 3], t) / 100 * 30 * strength, ds = mix(s[a * 3 + 1], s[b * 3 + 1], t) / 100 * strength,
                dl = mix(s[a * 3 + 2], s[b * 3 + 2], t) / 100 * strength;
        if (dh != 0) {
            float x = ((h + dh + 360) % 360) / 60, d = max - min;
            float mid = min + d * (1 - Math.abs(x % 2 - 1));
            int sector = (int) x % 6;
            c[0] = sector == 0 || sector == 5 ? max : sector == 1 || sector == 4 ? mid : min;
            c[1] = sector == 1 || sector == 2 ? max : sector == 0 || sector == 3 ? mid : min;
            c[2] = sector == 3 || sector == 4 ? max : sector == 2 || sector == 5 ? mid : min;
        }
        if (ds != 0) saturate(c, 1 + ds);
        if (dl != 0) for (int i = 0; i < 3; i++) c[i] = dl > 0 ? mix(c[i], 1, dl * 0.5f) : c[i] * (1 + dl * 0.7f);
    }

    private static void lut(float[] c, Lut lut) {
        byte[] d = lut.bytes();
        int n = STORED;
        float r = clamp(c[0]) * (n - 1), g = clamp(c[1]) * (n - 1), b = clamp(c[2]) * (n - 1);
        int r0 = Math.min((int) r, n - 2), g0 = Math.min((int) g, n - 2), b0 = Math.min((int) b, n - 2);
        r -= r0; g -= g0; b -= b0;
        float k = lut.amount / 100;
        if (lut.protectSkin) k *= 1 - 0.75f * skin(c);
        for (int i = 0; i < 3; i++) {
            float v = 0;
            for (int q = 0; q < 8; q++) {
                int x = q & 1, y = q >> 1 & 1, z = q >> 2;
                float w = (x == 1 ? r : 1 - r) * (y == 1 ? g : 1 - g) * (z == 1 ? b : 1 - b);
                if (w > 0) v += w * (d[(((b0 + z) * n + g0 + y) * n + r0 + x) * 3 + i] & 255);
            }
            c[i] = mix(c[i], v / 255, k);
        }
    }

    /** How much a colour looks like skin, 0 ... 1. */
    private static float skin(float[] c) {
        float max = Math.max(c[0], Math.max(c[1], c[2])), min = Math.min(c[0], Math.min(c[1], c[2]));
        if (max < 0.1f) return 0;
        float h = hue(c), s = (max - min) / max;
        if (h > 180) h -= 360;
        return smooth(-10, 8, h) * (1 - smooth(38, 55, h)) * smooth(0.08f, 0.2f, s) * (1 - smooth(0.65f, 0.85f, s));
    }

    private static void hdr(float[] c, Hdr h) {
        float[] l = new float[3];
        float peak = Math.max(200, h.nits);
        for (int i = 0; i < 3; i++) {
            float e = clamp(c[i]);
            if ("pq".equals(h.from)) {
                double p = Math.pow(e, 1 / 78.84375);
                l[i] = (float) (10000 * Math.pow(Math.max(0, p - 0.8359375) / (18.8515625 - 18.6875 * p), 1 / 0.1593017578125));
            } else {
                l[i] = (float) (e <= 0.5 ? e * e / 3 : (Math.exp((e - 0.55991073) / 0.17883277) + 0.28466892) / 12);
            }
        }
        if (!"pq".equals(h.from)) {
            float y = 0.2627f * l[0] + 0.678f * l[1] + 0.0593f * l[2], gain = peak * (float) Math.pow(Math.max(1e-6f, y), 0.2);
            for (int i = 0; i < 3; i++) l[i] *= gain;
        }
        // Rec. 2020 to Rec. 709 colours, then the light above ordinary white is squeezed in
        float r = 1.6605f * l[0] - 0.5876f * l[1] - 0.0728f * l[2], g = -0.1246f * l[0] + 1.1329f * l[1] - 0.0083f * l[2],
                b = -0.0182f * l[0] - 0.1006f * l[1] + 1.1187f * l[2];
        float y = Math.max(1e-4f, (0.2126f * r + 0.7152f * g + 0.0722f * b) / 203), white = peak / 203, k = (1 + y / (white * white)) / (1 + y) * 1.3f / 203;
        float[] o = {r, g, b};
        for (int i = 0; i < 3; i++) c[i] = mix(c[i], (float) Math.pow(clamp(o[i] * k), 1 / 2.2), h.opacity / 100);
    }

    /** The curve through the points (x, y, x, y ...) at {@code n} even places, never overshooting them; null for a straight line. */
    public static float[] curveTable(float[] p, int n) {
        int count = p == null ? 0 : p.length / 2;
        if (count == 0) return null;
        float[] slope = new float[count];
        float[] d = new float[Math.max(1, count)];
        for (int i = 0; i + 1 < count; i++) d[i] = (p[i * 2 + 3] - p[i * 2 + 1]) / Math.max(1e-4f, p[i * 2 + 2] - p[i * 2]);
        for (int i = 0; i < count; i++) {
            if (count == 1) slope[i] = 0;
            else if (i == 0) slope[i] = d[0];
            else if (i == count - 1) slope[i] = d[i - 1];
            else slope[i] = d[i - 1] * d[i] <= 0 ? 0 : 2 * d[i - 1] * d[i] / (d[i - 1] + d[i]);
        }
        float[] out = new float[n];
        int s = 0;
        for (int i = 0; i < n; i++) {
            float x = i / (n - 1f);
            if (x <= p[0]) { out[i] = p[1]; continue; }
            if (x >= p[count * 2 - 2]) { out[i] = p[count * 2 - 1]; continue; }
            while (x > p[s * 2 + 2]) s++;
            float w = Math.max(1e-4f, p[s * 2 + 2] - p[s * 2]), t = (x - p[s * 2]) / w, t2 = t * t, t3 = t2 * t;
            out[i] = clamp((2 * t3 - 3 * t2 + 1) * p[s * 2 + 1] + (t3 - 2 * t2 + t) * w * slope[s] + (3 * t2 - 2 * t3) * p[s * 2 + 3] + (t3 - t2) * w * slope[s + 1]);
        }
        return out;
    }

    private static float read(float[] table, float x) {
        float at = clamp(x) * (table.length - 1);
        int i = Math.min((int) at, table.length - 2);
        return mix(table[i], table[i + 1], at - i);
    }

    // ---- the automatic ones: made from a picture (0xAARRGGBB pixels) -----------------------------

    /**
     * The pixels as the steps ahead of an automatic one leave them, which is what that one has to work from.
     * {@code step}: "balance", "auto" or "match".
     */
    public int[] before(String step, int[] pixels) {
        ColorGrade g = new ColorGrade();
        g.hdr = hdr;
        if (!step.equals("balance")) g.balance = balance;
        if (step.equals("match")) g.auto = auto;
        if (g.isNeutral()) return pixels;
        Maths m = new Maths(g, 0);
        int[] out = new int[pixels.length];
        float[] c = new float[3];
        for (int i = 0; i < out.length; i++) {
            for (int k = 0; k < 3; k++) c[k] = (pixels[i] >> 16 - 8 * k & 255) / 255f;
            m.apply(c);
            out[i] = 0xff000000 | Math.round(clamp(c[0]) * 255) << 16 | Math.round(clamp(c[1]) * 255) << 8 | Math.round(clamp(c[2]) * 255);
        }
        return out;
    }

    /** Auto adjust for this picture: {@link #auto}. */
    public static float[] autoFor(int[] pixels, float amount) {
        int[] count = new int[256];
        double colour = 0;
        for (int p : pixels) {
            int r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255;
            count[Math.min(255, (299 * r + 587 * g + 114 * b) / 1000)]++;
            colour += Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
        }
        int n = Math.max(1, pixels.length);
        // never stretched so far that a dark or flat scene falls apart
        float low = Math.min(0.2f, percentile(count, n * 0.005)), high = Math.max(0.6f, percentile(count, n * 0.995));
        float middle = clamp((percentile(count, n * 0.5) - low) / (high - low));
        float gamma = (float) Math.max(0.7, Math.min(1.3, Math.log(mix(middle, 0.46f, 0.5f)) / Math.log(Math.max(0.02f, Math.min(0.98f, middle)))));
        float vivid = (float) (colour / n / 255);
        return new float[]{amount, low, high, gamma, 1 + 0.25f * (1 - smooth(0.1f, 0.4f, vivid))};
    }

    private static float percentile(int[] count, double upTo) {
        double sum = 0;
        for (int i = 0; i < 256; i++) if ((sum += count[i]) >= upTo) return i / 255f;
        return 1;
    }

    /** Color correction for this picture: gains that take its colour cast away. */
    public static float[] balanceFor(int[] pixels, float amount) {
        double[] sum = new double[3];
        for (int p : pixels) {
            // a high power mean: bright, nearly white things say more about the light than a coloured wall
            for (int i = 0; i < 3; i++) { double v = (p >> 16 - 8 * i & 255) / 255.0; if (v < 0.98) sum[i] += v * v * v * v; }
        }
        double[] m = new double[3];
        for (int i = 0; i < 3; i++) m[i] = Math.max(1e-3, Math.pow(sum[i] / Math.max(1, pixels.length), 0.25));
        double grey = 0.299 * m[0] + 0.587 * m[1] + 0.114 * m[2];
        float[] out = {amount, 0, 0, 0};
        for (int i = 0; i < 3; i++) out[i + 1] = (float) Math.max(0.7, Math.min(1.45, grey / m[i]));
        return out;
    }

    /** Color match: makes {@code own} look like {@code other}. */
    public static float[] matchFor(int[] own, int[] other, float amount) {
        float[] a = spread(own), b = spread(other), out = new float[13];
        out[0] = amount;
        System.arraycopy(a, 0, out, 1, 6);
        System.arraycopy(b, 0, out, 7, 6);
        return out;
    }

    private static float[] spread(int[] pixels) {
        double[] sum = new double[3], square = new double[3];
        for (int p : pixels) {
            double r = (p >> 16 & 255) / 255.0, g = (p >> 8 & 255) / 255.0, b = (p & 255) / 255.0, y = 0.299 * r + 0.587 * g + 0.114 * b;
            double[] v = {y, (b - y) * 0.492, (r - y) * 0.877};
            for (int i = 0; i < 3; i++) { sum[i] += v[i]; square[i] += v[i] * v[i]; }
        }
        float[] out = new float[6];
        int n = Math.max(1, pixels.length);
        for (int i = 0; i < 3; i++) {
            double mean = sum[i] / n;
            out[i] = (float) mean;
            out[3 + i] = (float) Math.sqrt(Math.max(0, square[i] / n - mean * mean));
        }
        return out;
    }

    // ---- .cube files -----------------------------------------------------------------------------

    /** Reads the text of a .cube file (3D or 1D); null when it isn't one. */
    public static Lut readCube(String name, String text) {
        int n = 0;
        boolean line = false;
        float[] low = {0, 0, 0}, high = {1, 1, 1};
        float[] v = null;
        int at = 0;
        try {
            for (String raw : text.split("\\r?\\n|\\r")) {
                String s = raw.trim();
                if (s.isEmpty() || s.startsWith("#") || s.startsWith("TITLE")) continue;
                String[] w = s.split("\\s+");
                if (Character.isLetter(s.charAt(0))) {
                    if (w[0].equals("LUT_3D_SIZE") || w[0].equals("LUT_1D_SIZE")) {
                        line = w[0].equals("LUT_1D_SIZE");
                        n = Integer.parseInt(w[1]);
                        if (n < 2 || n > (line ? 65536 : 129)) return null;
                        v = new float[(line ? n : n * n * n) * 3];
                    } else if (w[0].equals("DOMAIN_MIN") || w[0].equals("DOMAIN_MAX")) {
                        for (int i = 0; i < 3; i++) (w[0].equals("DOMAIN_MIN") ? low : high)[i] = Float.parseFloat(w[i + 1]);
                    }
                    continue;
                }
                if (v == null || at + 3 > v.length) return null;
                for (int i = 0; i < 3; i++) v[at++] = Float.parseFloat(w[i]);
            }
        } catch (RuntimeException e) {
            return null;   // not numbers, or a line that is too short
        }
        if (v == null || at != v.length) return null;
        byte[] out = new byte[STORED * STORED * STORED * 3];
        float[] c = new float[3];
        int to = 0;
        for (int b = 0; b < STORED; b++) for (int g = 0; g < STORED; g++) for (int r = 0; r < STORED; r++) {
            float[] in = {r, g, b};
            for (int i = 0; i < 3; i++) c[i] = clamp((in[i] / (STORED - 1) - low[i]) / Math.max(1e-6f, high[i] - low[i])) * (n - 1);
            for (int i = 0; i < 3; i++) {
                float x;
                if (line) {
                    int k = Math.min((int) c[i], n - 2);
                    x = mix(v[k * 3 + i], v[k * 3 + 3 + i], c[i] - k);
                } else {
                    int r0 = Math.min((int) c[0], n - 2), g0 = Math.min((int) c[1], n - 2), b0 = Math.min((int) c[2], n - 2);
                    x = 0;
                    for (int q = 0; q < 8; q++) {
                        int dr = q & 1, dg = q >> 1 & 1, db = q >> 2;
                        float k = (dr == 1 ? c[0] - r0 : 1 - c[0] + r0) * (dg == 1 ? c[1] - g0 : 1 - c[1] + g0) * (db == 1 ? c[2] - b0 : 1 - c[2] + b0);
                        x += k * v[(((b0 + db) * n + g0 + dg) * n + r0 + dr) * 3 + i];
                    }
                }
                out[to++] = (byte) Math.round(clamp(x) * 255);
            }
        }
        Lut lut = new Lut();
        lut.name = name;
        lut.data = toBase64(out);
        return lut;
    }

    private static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";   // java.util.Base64 needs Android 8

    private static String toBase64(byte[] d) {
        StringBuilder s = new StringBuilder((d.length + 2) / 3 * 4);
        for (int i = 0; i < d.length; i += 3) {
            int v = (d[i] & 255) << 16 | (i + 1 < d.length ? (d[i + 1] & 255) << 8 : 0) | (i + 2 < d.length ? d[i + 2] & 255 : 0);
            for (int k = 0; k < 4; k++) s.append(i + k <= d.length ? LETTERS.charAt(v >> 18 - 6 * k & 63) : '=');
        }
        return s.toString();
    }

    private static byte[] fromBase64(String s) {
        if (s == null) return new byte[0];
        int n = s.length();
        while (n > 0 && s.charAt(n - 1) == '=') n--;
        byte[] out = new byte[n * 3 / 4];
        int v = 0, bits = 0, at = 0;
        for (int i = 0; i < n; i++) {
            int k = LETTERS.indexOf(s.charAt(i));
            if (k < 0) return new byte[0];
            v = v << 6 | k;
            bits += 6;
            if (bits >= 8) { bits -= 8; out[at++] = (byte) (v >> bits); v &= (1 << bits) - 1; }
        }
        return out;
    }
}
