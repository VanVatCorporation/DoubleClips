package com.vanvatcorporation.doubleclips;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

/**
 * A clip's speed curve while it is edited (CapCut's Speed > Curve): points over the clip's FOOTAGE, x = 0 (its first frame) ... 1 (its
 * last), y = the speed there. It is not saved: a curve IS the clip's Speed keyframes, one per point, eased by a half cosine
 * (EASE_IN_OUT_SINE) in time, made by {@link #keys} and read back by {@link #fromKeys}. So trims, splits, undo, both export engines
 * and the other platforms need to know nothing about it. Plain Java, the same file on Android and desktop; iOS has the same numbers.
 */
public final class SpeedCurve {

    public static final float MIN = 0.1f, MAX = 10f;
    /** Two points are never closer than this in x. */
    public static final float GAP = 0.02f;
    public static final int MAX_POINTS = 20;

    /** Id, then x, y, x, y ... */
    private static final Object[][] PRESETS = {
            {"custom", new float[]{0, 1, .25f, 1, .5f, 1, .75f, 1, 1, 1}},
            {"montage", new float[]{0, 1, .2f, 1.2f, .36f, 6.5f, .5f, .5f, .64f, .45f, .8f, 1, 1, 1}},
            {"hero", new float[]{0, 1, .16f, 1, .34f, 5.2f, .45f, .5f, .55f, .5f, .66f, 5.2f, .84f, 1, 1, 1}},
            {"bullet", new float[]{0, 5.2f, .36f, 5.2f, .44f, .5f, .56f, .5f, .64f, 5.2f, 1, 5.2f}},
            {"jumpcut", new float[]{0, .6f, .4f, .6f, .47f, 5.2f, .53f, 5.2f, .6f, .6f, 1, .6f}},
            {"flashin", new float[]{0, 5.2f, .3f, 5.2f, .55f, 1, 1, 1}},
            {"flashout", new float[]{0, 1, .45f, 1, .7f, 5.2f, 1, 5.2f}},
    };

    /** x, y, x, y ... sorted by x; the first x is 0 and the last 1. */
    private float[] points;

    private SpeedCurve(float[] points) { this.points = points; }

    public SpeedCurve copy() { return new SpeedCurve(points.clone()); }

    /** A curve from its points: x, y, x, y ... sorted by x, from 0 to 1. */
    public static SpeedCurve of(float[] points) {
        float[] p = points.clone();
        for (int i = 1; i < p.length; i += 2) p[i] = (float) clamp(p[i]);
        p[0] = 0;
        p[p.length - 2] = 1;
        return new SpeedCurve(p);
    }

    public static String[] presetIds() {
        String[] ids = new String[PRESETS.length];
        for (int i = 0; i < ids.length; i++) ids[i] = (String) PRESETS[i][0];
        return ids;
    }

    /** The English name of a preset (each app translates it). */
    public static String title(String id) {
        switch (id == null ? "" : id) {
            case "montage": return "Montage";
            case "hero": return "Hero";
            case "bullet": return "Bullet";
            case "jumpcut": return "Jump cut";
            case "flashin": return "Flash in";
            case "flashout": return "Flash out";
            default: return "Custom";
        }
    }

    public static SpeedCurve preset(String id) {
        for (Object[] p : PRESETS) if (p[0].equals(id)) return new SpeedCurve(((float[]) p[1]).clone());
        return new SpeedCurve(((float[]) PRESETS[0][1]).clone());
    }

    /** The preset these points are, or "custom". */
    public String presetId() {
        for (Object[] p : PRESETS) {
            float[] q = (float[]) p[1];
            boolean same = q.length == points.length;
            // a keyframe sits on the frame grid, so the points come back a little moved
            for (int i = 0; same && i < q.length; i += 2) same = Math.abs(q[i] - points[i]) < 0.04f && Math.abs(q[i + 1] / points[i + 1] - 1) < 0.03f;
            if (same) return (String) p[0];
        }
        return "custom";
    }

    public int count() { return points.length / 2; }
    public float x(int i) { return points[i * 2]; }
    public float y(int i) { return points[i * 2 + 1]; }

    private static double clamp(double v) { return Double.isNaN(v) ? 1 : Math.max(MIN, Math.min(MAX, v)); }

    /** The speed a share u of the TIME between two points in. */
    private static double eased(double a, double b, double u) { return a + (b - a) * (1 - Math.cos(Math.PI * u)) / 2; }

    /** The share of the footage between two points that is used up by then. */
    private static double used(double a, double b, double u) {
        return (a * u + (b - a) * (u / 2 - Math.sin(Math.PI * u) / (2 * Math.PI))) / ((a + b) / 2);
    }

    /** The speed at a place in the footage (0 ... 1). */
    public double speedAt(double x) {
        int n = count();
        if (x <= 0) return y(0);
        for (int i = 1; i < n; i++) {
            if (x > x(i)) continue;
            double share = (x - x(i - 1)) / Math.max(1e-6, x(i) - x(i - 1)), a = y(i - 1), b = y(i), lo = 0, hi = 1;
            for (int k = 0; k < 24; k++) {
                double mid = (lo + hi) / 2;
                if (used(a, b, mid) < share) lo = mid; else hi = mid;
            }
            return eased(a, b, lo);
        }
        return y(n - 1);
    }

    /** The curve as a line to draw: x, height, x, height ... (heights as {@link #toGraph}). */
    public float[] line(int perStretch) {
        int n = count();
        float[] out = new float[((n - 1) * perStretch + 1) * 2];
        int at = 0;
        out[at++] = 0;
        out[at++] = toGraph(y(0));
        for (int i = 1; i < n; i++) {
            for (int k = 1; k <= perStretch; k++) {
                double u = k / (double) perStretch;
                out[at++] = (float) (x(i - 1) + (x(i) - x(i - 1)) * used(y(i - 1), y(i), u));
                out[at++] = toGraph((float) eased(y(i - 1), y(i), u));
            }
        }
        return out;
    }

    /** How long {@code footage} seconds take on the timeline with this curve. */
    public double playedSeconds(double footage) {
        double sum = 0;
        for (int i = 1; i < count(); i++) sum += stretchSeconds(i, footage);
        return sum;
    }

    /** Between two points the average speed is the middle of both (a half cosine), so this is exact. */
    private double stretchSeconds(int i, double footage) { return (x(i) - x(i - 1)) * footage * 2 / (y(i - 1) + y(i)); }

    /** Where a clip-local time is in the footage (0 ... 1), for the playhead line. */
    public double footageAt(double localTime, double footage) {
        double t = 0;
        for (int i = 1; i < count(); i++) {
            double dt = stretchSeconds(i, footage);
            if (localTime <= t + dt) return x(i - 1) + (x(i) - x(i - 1)) * used(y(i - 1), y(i), Math.max(0, localTime - t) / Math.max(1e-9, dt));
            t += dt;
        }
        return 1;
    }

    /** The other way round: the clip-local time a place in the footage is shown at. */
    public double localTimeAt(double x, double footage) {
        double lo = 0, hi = playedSeconds(footage);
        for (int k = 0; k < 40; k++) {
            double mid = (lo + hi) / 2;
            if (footageAt(mid, footage) < x) lo = mid; else hi = mid;
        }
        return lo;
    }

    /** The Speed keyframes that play {@code footage} seconds this way: {clip-local time, speed}. */
    public List<float[]> keys(double footage) {
        List<float[]> out = new ArrayList<>();
        double time = 0;
        for (int i = 0; i < count(); i++) {
            if (i > 0) time += stretchSeconds(i, footage);
            out.add(new float[]{(float) time, y(i)});
        }
        return out;
    }

    /**
     * The curve a clip's Speed keyframes make.
     *
     * @param times    their clip-local times, in order
     * @param speedAt  the clip's speed at a clip-local time
     * @param sourceAt the seconds of footage used up by a clip-local time
     */
    public static SpeedCurve fromKeys(List<Float> times, DoubleUnaryOperator speedAt, DoubleUnaryOperator sourceAt, double duration, double footage) {
        List<Float> p = new ArrayList<>();
        p.add(0f);
        p.add((float) clamp(speedAt.applyAsDouble(0)));
        for (float t : times) {
            float x = (float) (sourceAt.applyAsDouble(t) / Math.max(1e-6, footage));
            if (t <= 0 || t >= duration || x < p.get(p.size() - 2) + GAP / 2 || x > 1 - GAP / 2 || p.size() >= (MAX_POINTS - 1) * 2) continue;
            p.add(x);
            p.add((float) clamp(speedAt.applyAsDouble(t)));
        }
        p.add(1f);
        p.add((float) clamp(speedAt.applyAsDouble(duration)));
        float[] a = new float[p.size()];
        for (int i = 0; i < a.length; i++) a[i] = p.get(i);
        return new SpeedCurve(a);
    }

    // ---- editing ---------------------------------------------------------------------------------------------------------------------

    /** Moves a point; the ends stay at x 0 and 1 and no point passes its neighbours. */
    public void move(int i, float x, float y) {
        int n = count();
        if (i < 0 || i >= n) return;
        if (i > 0 && i < n - 1) points[i * 2] = Math.max(x(i - 1) + GAP, Math.min(x(i + 1) - GAP, x));
        points[i * 2 + 1] = (float) clamp(y);
    }

    /** Puts a point on the curve at x; returns its index, or -1 when there is no room. */
    public int add(float x) {
        int n = count();
        if (n >= MAX_POINTS) return -1;
        for (int i = 1; i < n; i++) {
            if (x >= x(i)) continue;
            if (x - x(i - 1) < GAP || x(i) - x < GAP) return -1;
            float[] p = new float[points.length + 2];
            System.arraycopy(points, 0, p, 0, i * 2);
            p[i * 2] = x;
            p[i * 2 + 1] = (float) speedAt(x);
            System.arraycopy(points, i * 2, p, i * 2 + 2, points.length - i * 2);
            points = p;
            return i;
        }
        return -1;
    }

    /** Takes a point away (never the ends). */
    public boolean remove(int i) {
        if (i <= 0 || i >= count() - 1) return false;
        float[] p = new float[points.length - 2];
        System.arraycopy(points, 0, p, 0, i * 2);
        System.arraycopy(points, i * 2 + 2, p, i * 2, points.length - i * 2 - 2);
        points = p;
        return true;
    }

    /** The point nearest to x within {@code reach}, or -1. */
    public int near(float x, float reach) {
        int best = -1;
        for (int i = 0; i < count(); i++) if (Math.abs(x(i) - x) <= reach && (best < 0 || Math.abs(x(i) - x) < Math.abs(x(best) - x))) best = i;
        return best;
    }

    // ---- the graph's scale: 0.1x at the bottom, 1x in the middle, 10x at the top ----

    public static float toGraph(float speed) { return (float) ((Math.log10(clamp(speed)) + 1) / 2); }

    public static float fromGraph(float h) { return (float) Math.pow(10, Math.max(0, Math.min(1, h)) * 2 - 1); }
}
