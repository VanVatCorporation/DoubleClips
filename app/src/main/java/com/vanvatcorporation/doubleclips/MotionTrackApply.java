package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.EasingType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Keyframe;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;
import com.vanvatcorporation.doubleclips.constants.Constants;
import com.vanvatcorporation.doubleclips.impl.GizmoMath;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a track ({@link MotionTracking}) into the following clip's position / scale keyframes, and takes them off again.
 * <p>
 * The clip keeps its own movement: at every moment its pivot is put where it would be anyway, plus how far the object has moved
 * since the anchor moment (and, when asked, further from / closer to it and bigger / smaller as the object's size changes). The
 * object is looked up through the target clip as it is drawn: its trims, speed, reverse, crop, mirror, position, scale and rotation.
 * Only the keyframes needed to stay within a pixel are written, with straight lines between them.
 */
public final class MotionTrackApply {

    private MotionTrackApply() {}

    /** The four properties the tracking writes. */
    static final ValueType[] TYPES = {ValueType.PosX, ValueType.PosY, ValueType.ScaleX, ValueType.ScaleY};

    /** The project's canvas, and the size of the following clip before its scale. */
    public static final class Stage {
        public final int canvasW, canvasH, frameRate;
        public final boolean stretch;

        public Stage(int canvasW, int canvasH, boolean stretch, int frameRate) {
            this.canvasW = canvasW; this.canvasH = canvasH; this.stretch = stretch; this.frameRate = Math.max(1, frameRate);
        }
    }

    // ---- which clips ------------------------------------------------------------------------------------------------------------

    public static boolean canFollow(Clip c) {
        return c != null && (c.type == ClipType.TEXT || c.type == ClipType.IMAGE || c.type == ClipType.VIDEO);
    }

    /** The part of the timeline both clips are on, {start, end}, or null when they don't meet. */
    public static float[] overlap(Clip a, Clip b) {
        float from = Math.max(a.startTime, b.startTime), to = Math.min(a.startTime + a.duration, b.startTime + b.duration);
        return to - from < 0.1f ? null : new float[]{from, to};
    }

    /** The video clips {@code clip} can follow: the nearest one below it first, then further down, then those above. */
    public static List<Clip> targets(EditingActivity.Timeline timeline, Clip clip) {
        List<Clip> below = new ArrayList<>(), above = new ArrayList<>();
        if (timeline == null || clip == null) return below;
        int own = -1;
        for (int i = 0; i < timeline.tracks.size(); i++) if (timeline.tracks.get(i).clips.contains(clip)) own = i;
        for (int i = 0; i < timeline.tracks.size(); i++) {
            List<Clip> here = new ArrayList<>();
            for (Clip c : timeline.tracks.get(i).clips) {
                if (c != null && c != clip && c.type == ClipType.VIDEO && overlap(c, clip) != null) here.add(c);
            }
            if (i <= own) below.addAll(0, here); else above.addAll(here);
        }
        below.addAll(above);
        return below;
    }

    /** The clip the track was made in (a piece of the same media that {@code clip} still meets), or null. */
    public static Clip trackedTarget(EditingActivity.Timeline timeline, Clip clip) {
        if (clip == null || clip.motionTracking == null) return null;
        for (Clip c : targets(timeline, clip)) if (c.getClipName() != null && c.getClipName().equals(clip.motionTracking.target)) return c;
        return null;
    }

    // ---- where things are ----------------------------------------------------------------------------------------------------------

    /** Seconds into the target's file shown at a timeline time. */
    public static float sourceTime(Clip target, float globalTime) {
        float offset = (float) target.timeMap().sourceOffset(globalTime - target.startTime);
        if (target.playsBackwards()) return Math.max(0f, target.originalDuration - target.endClipTrim - offset);
        return target.startClipTrim + offset;
    }

    /** The timeline time at which the target shows this second of its file. */
    public static float timelineTime(Clip target, float sourceTime) {
        float offset = target.playsBackwards() ? target.originalDuration - target.endClipTrim - sourceTime : sourceTime - target.startClipTrim;
        return target.startTime + (float) target.timeMap().localTime(offset);
    }

    private static float value(Clip c, float globalTime, ValueType t) { return c.keyframes.getValueAtTime(c, globalTime, t); }

    /** Corners TL, TR, BR, BL of a clip on the canvas; {@code size} is its size before its scale (a text's block), null = the clip's own. */
    public static double[] quad(Clip c, float t, Stage s, int[] size) {
        double w = s.stretch || c.width <= 0 ? s.canvasW : c.width, h = s.stretch || c.height <= 0 ? s.canvasH : c.height, ox = 0, oy = 0;
        if (c.type == ClipType.TEXT) {
            w = size == null ? 1 : size[0];
            h = size == null ? 1 : size[1];
            ox = (s.canvasW - w) / 2;
            oy = (s.canvasH - h) / 2;
        }
        return GizmoMath.quad(w, h, ox, oy, value(c, t, ValueType.PosX), value(c, t, ValueType.PosY), value(c, t, ValueType.PivotX),
                value(c, t, ValueType.PivotY), value(c, t, ValueType.ScaleX), value(c, t, ValueType.ScaleY), value(c, t, ValueType.Rot));
    }

    /**
     * How the target's picture lies on the canvas at a time: {m0 ... m5}, a point (u, v) of the picture (0 ... 1) is drawn at
     * (m0 u + m1 v + m2, m3 u + m4 v + m5). Includes its crop and mirror.
     */
    public static double[] pictureToCanvas(Clip target, float t, Stage s) {
        double[] q = quad(target, t, s, null);
        double zoom = value(target, t, ValueType.CropZoom), slideX = 0, slideY = 0;
        if (zoom > 1.0001) {
            zoom = Math.min(zoom, 20);
            double room = 0.5 * (1 - 1 / zoom);
            slideX = Math.max(-1, Math.min(1, value(target, t, ValueType.CropPanX))) * room;
            slideY = Math.max(-1, Math.min(1, value(target, t, ValueType.CropPanY))) * room;
        } else zoom = 1;
        // picture -> the clip's frame: magnified about the visible window, then mirrored
        double ax = zoom, bx = 0.5 - (0.5 + slideX) * zoom, ay = zoom, by = 0.5 - (0.5 + slideY) * zoom;
        if (target.videoProperties.flipH) { ax = -ax; bx = 1 - bx; }
        if (target.videoProperties.flipV) { ay = -ay; by = 1 - by; }
        double rx = q[2] - q[0], ry = q[3] - q[1], dx = q[6] - q[0], dy = q[7] - q[1];   // along the top, down the left side
        return new double[]{rx * ax, dx * ay, q[0] + rx * bx + dx * by, ry * ax, dy * ay, q[1] + ry * bx + dy * by};
    }

    /** The boxes to draw over the preview at a time: corners on the canvas of every followed object whose clip asks for it. */
    public static List<double[]> shownBoxes(EditingActivity.Timeline timeline, float t, Stage s) {
        List<double[]> out = new ArrayList<>();
        if (timeline == null) return out;
        for (EditingActivity.Track track : timeline.tracks) {
            for (Clip c : track.clips) {
                if (c == null || c.motionTracking == null || !c.motionTracking.showBox || !on(c, t)) continue;
                Clip target = trackedTarget(timeline, c, t);
                double[] q = target == null ? null : objectQuad(target, c.motionTracking, t, s);
                if (q != null) out.add(q);
            }
        }
        return out;
    }

    private static boolean on(Clip c, float t) { return t >= c.startTime && t < c.startTime + c.duration; }

    /** The piece of the tracked media on screen at {@code t}, or null. */
    private static Clip trackedTarget(EditingActivity.Timeline timeline, Clip clip, float t) {
        for (Clip c : targets(timeline, clip)) if (on(c, t) && c.getClipName() != null && c.getClipName().equals(clip.motionTracking.target)) return c;
        return null;
    }

    /** Corners TL, TR, BR, BL of the followed object on the canvas, or null where it was not tracked. */
    static double[] objectQuad(Clip target, MotionTracking m, float t, Stage s) {
        if (!m.isApplied()) return null;
        float source = sourceTime(target, t);
        if (source < m.time(0) - 0.1f || source > m.time(m.count() - 1) + 0.1f) return null;
        double[] b = m.smooth().at(source), p = pictureToCanvas(target, t, s), out = new double[8];
        for (int i = 0; i < 4; i++) {
            double u = b[0] + (i == 0 || i == 3 ? -b[2] : b[2]) / 2, v = b[1] + (i < 2 ? -b[3] : b[3]) / 2;
            out[i * 2] = p[0] * u + p[1] * v + p[2];
            out[i * 2 + 1] = p[3] * u + p[4] * v + p[5];
        }
        return out;
    }

    /** {x, y, size}: the object on the canvas at a timeline time. */
    private static double[] object(Clip target, MotionTracking.Smooth track, float t, Stage s) {
        return object(target, track.at(sourceTime(target, t)), t, s);
    }

    private static double[] object(Clip target, double[] box, float t, Stage s) {
        double[] m = pictureToCanvas(target, t, s);
        double area = Math.abs(m[0] * m[4] - m[1] * m[3]) * Math.max(1e-9, box[2] * box[3]);
        return new double[]{m[0] * box[0] + m[1] * box[1] + m[2], m[3] * box[0] + m[4] * box[1] + m[5], Math.sqrt(area)};
    }

    /** How much bigger the object is than at the anchor moment, on the canvas. */
    private static double growth(double[] now, double[] anchor) {
        return anchor[2] < 1e-6 ? 1 : Math.max(0.02, Math.min(50, now[2] / anchor[2]));
    }

    private static double[] anchor(Clip target, MotionTracking m, MotionTracking.Smooth track, Stage s, float[] meet) {
        float t = Math.max(meet[0], Math.min(meet[1], timelineTime(target, m.anchorTime)));
        return object(target, track.at(m.anchorTime), t, s);
    }

    // ---- the clip's own movement ----------------------------------------------------------------------------------------------------------

    /** Remembers the clip's own position and scale (call before the first {@link #apply}). */
    public static void rememberBase(Clip clip, MotionTracking m) {
        VideoProperties p = clip.videoProperties;
        m.basePosX = p.valuePosX;
        m.basePosY = p.valuePosY;
        m.baseScaleX = p.valueScaleX;
        m.baseScaleY = p.valueScaleY;
        m.baseKeys = new ArrayList<>();
        for (Keyframe k : clip.keyframes.keyframes) {
            MotionTracking.BaseKey b = new MotionTracking.BaseKey();
            for (ValueType t : TYPES) if (k.animates(t)) b.channels.add(t.channelName());
            if (b.channels.isEmpty()) continue;
            b.time = k.getLocalTime();
            b.posX = k.value.valuePosX;
            b.posY = k.value.valuePosY;
            b.scaleX = k.value.valueScaleX;
            b.scaleY = k.value.valueScaleY;
            b.easing = k.easing == null ? null : k.easing.name();
            m.baseKeys.add(b);
        }
    }

    /** Takes the position / scale off every keyframe; one that holds nothing else goes. */
    private static void strip(Clip clip) {
        List<Keyframe> left = new ArrayList<>();
        for (Keyframe original : clip.keyframes.keyframes) {
            Keyframe k = original.copy();   // a copied clip shares its keyframe objects with the original
            for (ValueType t : TYPES) k.animate(t, false);
            if (!KeyframeChannels.holdsNothing(k.channels)) left.add(k);
        }
        clip.keyframes.keyframes.clear();
        clip.keyframes.keyframes.addAll(left);
    }

    private static EasingType easing(String name) {
        try { return EasingType.valueOf(name); } catch (RuntimeException e) { return EasingType.LINEAR; }
    }

    /** Puts the clip back as it was before the tracking moved it (its other keyframes stay). */
    public static void restoreBase(Clip clip, MotionTracking m, int frameRate) {
        strip(clip);
        VideoProperties p = clip.videoProperties;
        p.valuePosX = m.basePosX;
        p.valuePosY = m.basePosY;
        p.valueScaleX = m.baseScaleX;
        p.valueScaleY = m.baseScaleY;
        if (m.baseKeys == null) return;
        for (MotionTracking.BaseKey b : m.baseKeys) {
            write(clip, b.time, new double[]{b.posX, b.posY, b.scaleX, b.scaleY}, b.channels, easing(b.easing), frameRate);
        }
        clip.keyframes.sortKeyframe();
    }

    /** One keyframe of the position / scale; the caller sorts afterwards. */
    private static void write(Clip clip, float time, double[] v, List<String> channels, EasingType easing, int frameRate) {
        Keyframe k = clip.keyframes.keyframeAtLocal(time);
        if (k == null) {
            k = new Keyframe(time, clip.keyframes.resolved(clip, clip.startTime + time), easing);
            k.setLocalFrame(Math.round(time * frameRate));
            k.channels = new ArrayList<>();
            clip.keyframes.keyframes.add(k);
            clip.keyframes.sortKeyframe();
        }
        for (int i = 0; i < 4; i++) {
            if (channels != null && !channels.contains(TYPES[i].channelName())) continue;
            k.animate(TYPES[i], true);
            k.value.setValue((float) v[i], TYPES[i]);
        }
    }

    // ---- following --------------------------------------------------------------------------------------------------------------------------------

    /**
     * Makes the clip's position / scale keyframes again from its {@link Clip#motionTracking}: the track when it is on and
     * {@code target} is there, else the clip's own movement.
     *
     * @param size the size of a text clip's block (null for any other clip)
     */
    public static void apply(Clip clip, Clip target, Stage s, int[] size) {
        MotionTracking m = clip.motionTracking;
        if (m == null) return;
        restoreBase(clip, m, s.frameRate);
        float[] meet = target == null ? null : overlap(clip, target);
        if (!m.isApplied() || meet == null) return;

        MotionTracking.Smooth track = new MotionTracking.Smooth(m);
        double[] first = anchor(target, m, track, s, meet);
        if (m.baseKeys == null) m.baseKeys = new ArrayList<>();
        float from = meet[0] - clip.startTime, to = meet[1] - clip.startTime;

        // The moments looked at: every project frame while both clips are there, or all of the clip when it moves by itself.
        List<Float> times = new ArrayList<>();
        List<Boolean> keep = new ArrayList<>();
        int step = 1;
        while (step / (float) s.frameRate <= Constants.TRACK_CLIPS_MINIMUM_KEYFRAME_SPACE_SECONDS * 1.05f) step++;
        List<Float> curved = new ArrayList<>();   // a keyframe that stays may bend what follows it: end that at the next frame
        for (Keyframe k : clip.keyframes.keyframes) {
            float t = k.getLocalTime();
            if (k.easing != EasingType.LINEAR) curved.add(t);
        }
        if (!m.baseKeys.isEmpty()) { from = 0f; to = Math.max(to, clip.duration); }   // its own movement goes on where they don't meet
        long a = (long) Math.ceil(from * s.frameRate - 1e-3), b = (long) Math.floor(to * s.frameRate + 1e-3);
        for (long f = a; f <= b; f += step) {
            float t = f / (float) s.frameRate;
            boolean must = f == a || f + step > b;
            for (float c : curved) if (Math.abs(t - c) <= (step + 0.5f) / s.frameRate) must = true;
            times.add(t);
            keep.add(must);
        }
        Integer[] order = new Integer[times.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, (x, y) -> Float.compare(times.get(x), times.get(y)));

        int n = order.length;
        if (n == 0) return;
        float[] at = new float[n];
        double[][] v = new double[n][];
        boolean[] must = new boolean[n];
        double[] unit = {1, 1, clipExtent(clip, s, size, 0), clipExtent(clip, s, size, 1)};   // what one unit of each moves, in pixels
        for (int i = 0; i < n; i++) {
            at[i] = times.get(order[i]);
            must[i] = keep.get(order[i]);
            v[i] = followed(clip, target, m, track, first, clip.startTime + at[i], s, size, meet);
        }
        double tolerance = Math.max(0.5, Math.max(s.canvasW, s.canvasH) / 2400.0);
        must[0] = must[n - 1] = true;
        for (int i = 0, last = 0; i < n; i++) {
            if (!must[i]) continue;
            if (i > last) thin(at, v, unit, must, last, i, tolerance);
            last = i;
        }

        boolean scales = m.followSize || clip.keyframes.isAnimated(ValueType.ScaleX) || clip.keyframes.isAnimated(ValueType.ScaleY);
        List<String> channels = new ArrayList<>();
        for (int i = 0; i < (scales ? 4 : 2); i++) channels.add(TYPES[i].channelName());
        strip(clip);
        for (int i = 0; i < n; i++) if (must[i]) write(clip, at[i], v[i], channels, EasingType.LINEAR, s.frameRate);
    }

    private static double clipExtent(Clip clip, Stage s, int[] size, int axis) {
        if (clip.type == ClipType.TEXT) return size == null ? 1 : size[axis] / 2.0;
        if (s.stretch) return (axis == 0 ? s.canvasW : s.canvasH) / 2.0;
        return Math.max(1, axis == 0 ? clip.width : clip.height) / 2.0;
    }

    /** {posX, posY, scaleX, scaleY} of the clip while it follows, at a timeline time (the clip holds its own movement now). */
    private static double[] followed(Clip clip, Clip target, MotionTracking m, MotionTracking.Smooth track, double[] first, float t,
                                     Stage s, int[] size, float[] meet) {
        float seen = Math.max(meet[0], Math.min(meet[1], t));
        double[] now = object(target, track, seen, s);
        double grown = growth(now, first), gap = m.followDistance ? grown : 1, own = m.followSize ? grown : 1;
        double x = value(clip, t, ValueType.PosX), y = value(clip, t, ValueType.PosY);
        double[] pivot = pivotOffset(clip, t, s, size);
        double px = x + pivot[0], py = y + pivot[1];
        return new double[]{x + now[0] + (px - first[0]) * gap - px, y + now[1] + (py - first[1]) * gap - py,
                value(clip, t, ValueType.ScaleX) * own, value(clip, t, ValueType.ScaleY) * own};
    }

    /** From PosX / PosY to the clip's pivot on the canvas. */
    private static double[] pivotOffset(Clip clip, float t, Stage s, int[] size) {
        double w = 2 * clipExtent(clip, s, size, 0), h = 2 * clipExtent(clip, s, size, 1);
        double ox = 0, oy = 0;
        if (clip.type == ClipType.TEXT) { ox = (s.canvasW - w) / 2; oy = (s.canvasH - h) / 2; }
        return new double[]{ox + value(clip, t, ValueType.PivotX) * w, oy + value(clip, t, ValueType.PivotY) * h};
    }

    /** Marks the moments between two kept ones that straight lines would miss by more than the tolerance. */
    private static void thin(float[] at, double[][] v, double[] unit, boolean[] must, int lo, int hi, double tolerance) {
        java.util.ArrayDeque<int[]> open = new java.util.ArrayDeque<>();
        open.push(new int[]{lo, hi});
        while (!open.isEmpty()) {
            int[] r = open.pop();
            int worst = -1;
            double most = tolerance;
            for (int i = r[0] + 1; i < r[1]; i++) {
                double f = (at[i] - at[r[0]]) / (at[r[1]] - at[r[0]]);
                for (int k = 0; k < 4; k++) {
                    double miss = Math.abs(v[r[0]][k] + (v[r[1]][k] - v[r[0]][k]) * f - v[i][k]) * unit[k];
                    if (miss > most) { most = miss; worst = i; }
                }
            }
            if (worst < 0) continue;
            must[worst] = true;
            open.push(new int[]{r[0], worst});
            open.push(new int[]{worst, r[1]});
        }
    }

    // ---- edits on a clip that follows -----------------------------------------------------------------------------------------------------------

    /**
     * The user moved / resized the following clip at one moment: that becomes its place relative to the object for the whole track.
     *
     * @param dx canvas pixels it moved, {@code scaleX} the factor its scale changed by
     */
    public static void adjust(Clip clip, Clip target, Stage s, int[] size, float t, double dx, double dy, double scaleX, double scaleY) {
        MotionTracking m = clip.motionTracking;
        float[] meet = overlap(clip, target);
        if (m == null || meet == null) return;
        double gap = 1;
        if (m.isApplied() && m.followDistance) {
            MotionTracking.Smooth track = new MotionTracking.Smooth(m);
            gap = growth(object(target, track, Math.max(meet[0], Math.min(meet[1], t)), s), anchor(target, m, track, s, meet));
        }
        double mx = dx / gap, my = dy / gap;
        m.basePosX += (float) mx;
        m.basePosY += (float) my;
        m.baseScaleX *= (float) scaleX;
        m.baseScaleY *= (float) scaleY;
        if (m.baseKeys != null) for (MotionTracking.BaseKey k : m.baseKeys) {
            k.posX += (float) mx;
            k.posY += (float) my;
            k.scaleX *= (float) scaleX;
            k.scaleY *= (float) scaleY;
        }
        apply(clip, target, s, size);
    }

    /**
     * The second half of a split clip: its keyframes are the whole clip's, so the ones that follow the object move to the new start
     * (the picture goes on where the cut was).
     */
    public static void shiftForSplit(Clip second, float cut) {
        MotionTracking m = second.motionTracking;
        if (m == null || cut <= 0f) return;
        if (m.baseKeys != null) for (MotionTracking.BaseKey k : m.baseKeys) k.time -= cut;
        if (!m.isApplied()) return;
        double[] atCut = new double[4];
        for (int i = 0; i < 4; i++) atCut[i] = value(second, second.startTime + cut, TYPES[i]);
        List<Keyframe> moved = new ArrayList<>();
        List<String> held = new ArrayList<>();
        for (Keyframe k : second.keyframes.keyframes) {
            for (ValueType t : TYPES) if (k.animates(t) && !held.contains(t.channelName())) held.add(t.channelName());
            if (k.getLocalTime() > cut + Constants.TRACK_CLIPS_MINIMUM_KEYFRAME_SPACE_SECONDS) moved.add(k.copy());
        }
        int rate = 30;
        for (Keyframe k : second.keyframes.keyframes) {
            if (k.getLocalTime() > 0.05f && k.getLocalFrame() > 0) rate = Math.max(1, Math.round(k.getLocalFrame() / k.getLocalTime()));
        }
        strip(second);
        if (held.isEmpty()) return;
        write(second, 0f, atCut, held, EasingType.LINEAR, rate);
        for (Keyframe k : moved) {
            List<String> own = new ArrayList<>();
            for (ValueType t : TYPES) if (k.animates(t)) own.add(t.channelName());
            if (own.isEmpty()) continue;
            write(second, k.getLocalTime() - cut, new double[]{k.value.valuePosX, k.value.valuePosY, k.value.valueScaleX, k.value.valueScaleY},
                    own, k.easing, rate);
        }
    }
}
