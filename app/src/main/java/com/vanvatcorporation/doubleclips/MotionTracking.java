package com.vanvatcorporation.doubleclips;

import com.google.gson.annotations.Expose;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What a clip that follows an object in a video clip remembers (the "Motion tracking" window): the track found in that video, how
 * the clip follows it, and where the clip was before. The following itself is ordinary position / scale keyframes made from this by
 * {@link MotionTrackApply}, so the preview, both export engines and the other platforms play it without knowing about tracking.
 * JSON key "motionTracking" on the clip. Plain Java.
 */
public class MotionTracking implements Serializable {

    /** Numbers per sample in {@link #samples}: time, centre x, centre y, width, height, confidence. */
    public static final int STRIDE = 6;

    /** The clip follows the object; off = the clip is as it was, the track is kept. */
    @Expose public boolean enabled = true;
    /** The media (clip name) the object was tracked in. */
    @Expose public String target;
    /** The gap between the clip and the object grows and shrinks with the object. */
    @Expose public boolean followDistance = true;
    /** The clip itself grows and shrinks with the object. */
    @Expose public boolean followSize = false;
    /** The box round the object is drawn over the preview (never in an export). */
    @Expose public boolean showBox = false;
    /** The moment (seconds of the target's file) at which the clip is exactly where the user put it. */
    @Expose public float anchorTime;
    /** The track, sorted by time: seconds of the target's file, then the box in fractions of its picture. See {@link #STRIDE}. */
    @Expose public float[] samples;

    // The clip's own position and scale, before the tracking moved it.
    @Expose public float basePosX, basePosY, baseScaleX = 1f, baseScaleY = 1f;
    @Expose public List<BaseKey> baseKeys = new ArrayList<>();

    /** One of the clip's own position / scale keyframes. */
    public static class BaseKey implements Serializable {
        @Expose public float time, posX, posY, scaleX, scaleY;
        @Expose public String easing;
        /** Which of the four it holds (channel names). */
        @Expose public List<String> channels = new ArrayList<>();

        public BaseKey() {}

        public BaseKey(BaseKey o) {
            time = o.time; posX = o.posX; posY = o.posY; scaleX = o.scaleX; scaleY = o.scaleY;
            easing = o.easing;
            channels = o.channels == null ? new ArrayList<>() : new ArrayList<>(o.channels);
        }

        boolean sameAs(BaseKey o) {
            return time == o.time && posX == o.posX && posY == o.posY && scaleX == o.scaleX && scaleY == o.scaleY
                    && java.util.Objects.equals(easing, o.easing) && java.util.Objects.equals(channels, o.channels);
        }
    }

    public MotionTracking() {}

    public MotionTracking(MotionTracking o) {
        enabled = o.enabled;
        target = o.target;
        followDistance = o.followDistance;
        followSize = o.followSize;
        showBox = o.showBox;
        anchorTime = o.anchorTime;
        samples = o.samples;   // never changed in place
        basePosX = o.basePosX; basePosY = o.basePosY; baseScaleX = o.baseScaleX; baseScaleY = o.baseScaleY;
        if (o.baseKeys != null) for (BaseKey k : o.baseKeys) baseKeys.add(new BaseKey(k));
    }

    public static MotionTracking copy(MotionTracking o) { return o == null ? null : new MotionTracking(o); }

    public static boolean same(MotionTracking a, MotionTracking b) {
        if (a == null || b == null) return a == b;
        int n = a.baseKeys == null ? 0 : a.baseKeys.size();
        if (n != (b.baseKeys == null ? 0 : b.baseKeys.size())) return false;
        for (int i = 0; i < n; i++) if (!a.baseKeys.get(i).sameAs(b.baseKeys.get(i))) return false;
        return a.enabled == b.enabled && java.util.Objects.equals(a.target, b.target) && a.followDistance == b.followDistance
                && a.followSize == b.followSize && a.showBox == b.showBox && a.anchorTime == b.anchorTime && Arrays.equals(a.samples, b.samples)
                && a.basePosX == b.basePosX && a.basePosY == b.basePosY && a.baseScaleX == b.baseScaleX && a.baseScaleY == b.baseScaleY;
    }

    /** The timeline is handed to the export screen in an Intent (about 1 MB in all): the keyframes are enough there, the track is left out. */
    private Object writeReplace() {
        if (samples == null) return this;
        MotionTracking light = new MotionTracking(this);
        light.samples = null;
        return light;
    }

    // ---- the track -----------------------------------------------------------------------------------------------------------

    public int count() { return samples == null ? 0 : samples.length / STRIDE; }

    public boolean hasTrack() { return count() > 0; }

    /** The clip's keyframes come from the track right now. */
    public boolean isApplied() { return enabled && hasTrack(); }

    public float time(int i) { return samples[i * STRIDE]; }

    private transient Smooth smooth;
    private transient float[] smoothOf;

    /** The track without its jitter, made once for as long as the samples stay the same. */
    Smooth smooth() {
        if (smooth == null || smoothOf != samples) { smooth = new Smooth(this); smoothOf = samples; }
        return smooth;
    }

    /** Index of the sample at {@code t} within {@code tolerance} seconds, or -1. */
    public int indexAt(float t, float tolerance) {
        int best = -1;
        for (int i = 0; i < count(); i++) {
            if (Math.abs(time(i) - t) <= tolerance && (best < 0 || Math.abs(time(i) - t) < Math.abs(time(best) - t))) best = i;
        }
        return best;
    }

    /** Puts newly tracked samples in, in place of whatever was tracked between {@code from} and {@code to} (seconds of the file). */
    public void replace(float from, float to, List<float[]> fresh) {
        List<float[]> all = new ArrayList<>(fresh);
        for (int i = 0; i < count(); i++) {
            float t = time(i);
            if (t < from - 1e-4f || t > to + 1e-4f) all.add(Arrays.copyOfRange(samples, i * STRIDE, (i + 1) * STRIDE));
        }
        all.sort((a, b) -> Float.compare(a[0], b[0]));
        float[] out = new float[all.size() * STRIDE];
        for (int i = 0; i < all.size(); i++) {
            for (int k = 0; k < STRIDE; k++) out[i * STRIDE + k] = Math.round(all.get(i)[k] * 1e5f) / 1e5f;
        }
        samples = out;
    }

    /** The track without the tracker's jitter: every value is read off a line fitted through its neighbours in time. */
    public static final class Smooth {
        private static final double POSITION_SECONDS = 0.045, SIZE_SECONDS = 0.15;
        private final float[] time;
        private final float[][] value = new float[4][];

        public Smooth(MotionTracking m) {
            int n = m.count();
            time = new float[n];
            for (int i = 0; i < n; i++) time[i] = m.time(i);
            for (int k = 0; k < 4; k++) {
                value[k] = new float[n];
                double sigma = k < 2 ? POSITION_SECONDS : SIZE_SECONDS;
                for (int i = 0; i < n; i++) value[k][i] = fit(m.samples, k + 1, i, n, sigma);
            }
        }

        private float fit(float[] s, int k, int at, int n, double sigma) {
            double sw = 0, st = 0, sv = 0, stt = 0, stv = 0;
            for (int dir = -1; dir <= 1; dir += 2) {
                for (int i = dir < 0 ? at : at + 1; i >= 0 && i < n; i += dir) {
                    double dt = time[i] - time[at];
                    if (Math.abs(dt) > 3 * sigma) break;
                    double w = Math.exp(-dt * dt / (2 * sigma * sigma)), v = s[i * STRIDE + k];
                    sw += w; st += w * dt; sv += w * v; stt += w * dt * dt; stv += w * dt * v;
                }
            }
            double d = sw * stt - st * st;
            return (float) (d < 1e-12 ? sv / sw : (sv * stt - st * stv) / d);
        }

        /** {centre x, centre y, width, height} at {@code t}; before the first / after the last sample, that one's. */
        public double[] at(double t) {
            int n = time.length;
            int i = Arrays.binarySearch(time, (float) t);
            double[] out = new double[4];
            int a, b;
            double f = 0;
            if (i >= 0) { a = b = i; }
            else {
                b = -i - 1;
                a = b - 1;
                if (b >= n) { b = a; } else if (a < 0) { a = b; } else f = (t - time[a]) / (time[b] - time[a]);
            }
            for (int k = 0; k < 4; k++) out[k] = value[k][a] + (value[k][b] - value[k][a]) * f;
            return out;
        }
    }
}
