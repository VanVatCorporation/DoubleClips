package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity.AnimatedProperty;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.EasingType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Keyframe;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;
import com.vanvatcorporation.doubleclips.constants.Constants;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Cutting an animation where a clip is cut. The second half of a split clip must not keep keyframes at negative times: what they still
 * do inside the clip becomes a keyframe at its start, holding the value of that moment, and the picture goes on as before.
 *
 * <ul>
 * <li>A property that is still moving at the cut gets a keyframe there. The rest of an eased movement keeps its shape: with the easing
 *     that has it (the tail of an ease-out is an ease-out), else as a few straight pieces.</li>
 * <li>A property whose keyframes are all before the cut no longer moves: it becomes a plain value, without keyframes.</li>
 * </ul>
 *
 * The same rules on Desktop and iOS.
 */
public final class KeyframeCut {
    /** How far the cut movement may be from the original, as a part of the whole change. The speed decides the clip's length: stricter. */
    private static final float TOLERANCE = 0.01f, SPEED_TOLERANCE = 0.001f;
    private static final float EPS = 1e-3f;

    private KeyframeCut() {}

    /** Can the keyframe be seen in its clip (a trim, or a paste from a longer clip, can leave some outside; they come back with the edge)? */
    public static boolean inside(Keyframe k, Clip clip) {
        return k.getLocalTime() >= -0.01f && k.getLocalTime() <= clip.duration + 0.01f;
    }

    /** The clip's start moved by {@code -delta}: its own, its masks', its grading's and its tracking's keyframes stay where they are on the timeline. */
    public static void shift(Clip clip, float delta, int frameRate) {
        List<Keyframe> moved = new ArrayList<>();
        for (Keyframe original : clip.keyframes.keyframes) {
            Keyframe k = original.copy();   // a copied clip shares its keyframe objects with the original
            k.setLocalTime(k.getLocalTime() + delta);
            k.setLocalFrame(Math.round(k.getLocalTime() * frameRate));
            moved.add(k);
        }
        clip.keyframes.keyframes.clear();
        clip.keyframes.keyframes.addAll(moved);
        if (clip.masks != null) for (ClipMask m : clip.masks) if (m.keys != null) for (ClipMask.Key k : m.keys) k.time += delta;
        if (clip.motionTracking != null && clip.motionTracking.baseKeys != null) for (MotionTracking.BaseKey k : clip.motionTracking.baseKeys) k.time += delta;
        if (clip.colorGrade != null) clip.colorGrade.shiftKeys(delta);
    }

    /** Folds every keyframe before the clip's start into its start. */
    public static void foldStart(Clip clip, int frameRate) {
        fold(clip, 0f, true, frameRate);
    }

    /** Folds every keyframe after {@code end} (local seconds) into that moment. */
    public static void foldEnd(Clip clip, float end, int frameRate) {
        fold(clip, end, false, frameRate);
    }

    private static void fold(Clip clip, float at, boolean start, int frameRate) {
        if (clip.keyframes == null || clip.keyframes.keyframes == null) return;
        List<Keyframe> out = new ArrayList<>(), in = new ArrayList<>();
        for (Keyframe k : clip.keyframes.keyframes) {
            boolean outside = start ? k.getLocalTime() < at - EPS : k.getLocalTime() > at + EPS;
            (outside ? out : in).add(k.copy());
        }
        if (start) for (Keyframe k : in) if (k.getLocalTime() < 0f) k.setLocalTime(0f);
        if (out.isEmpty()) return;
        Set<String> names = new LinkedHashSet<>();
        for (Keyframe k : out) names.addAll(k.channels == null ? KeyframeChannels.ALL : k.channels);
        List<Keyframe> made = new ArrayList<>();
        for (String name : names) {
            ValueType type = ValueType.fromChannelName(name);
            Keyframe prev = null, next = null;
            for (Keyframe k : start ? out : in) if (KeyframeChannels.holds(k.channels, name)) prev = k;
            for (Keyframe k : start ? in : out) if (next == null && KeyframeChannels.holds(k.channels, name)) next = k;
            Keyframe near = start ? next : prev;
            if (near != null && Math.abs(near.getLocalTime() - at) <= Constants.TRACK_CLIPS_MINIMUM_KEYFRAME_SPACE_SECONDS) continue;   // one is there already
            float value = type == null ? 0f : clip.keyframes.getValueAtTime(clip, clip.startTime + at, type);
            if (prev == null || next == null) {
                boolean plain = start && type != null && KeyframeChannels.ALL.contains(name);
                if (!plain) add(made, prev == null ? next : prev, at, EasingType.LINEAR, name, type, value, frameRate);
                else clip.videoProperties.setValue(value, type);
                continue;
            }
            float t0 = prev.getLocalTime(), span = next.getLocalTime() - t0, cut = (at - t0) / span;
            float a = type == null ? 0f : prev.value.getValue(type), b = type == null ? 0f : next.value.getValue(type);
            EasingType easing = prev.easing == null ? EasingType.LINEAR : prev.easing;
            List<Piece> pieces = pieces(easing, start ? cut : 0f, start ? 1f : cut, span, speedMoves(prev, next) ? SPEED_TOLERANCE : TOLERANCE, frameRate);
            for (Piece p : pieces) {
                boolean first = p == pieces.get(0);
                if (first && !start) {
                    if (p.easing == easing) continue;
                    prev.channels = KeyframeChannels.with(prev.channels, name, false);     // its easing belongs to its other properties
                }
                add(made, prev, first ? (start ? 0f : t0) : t0 + p.at * span, p.easing, name, type,
                        first ? (start ? value : a) : a + (b - a) * AnimatedProperty.ease(p.at, easing), frameRate);
            }
            if (!start) add(made, prev, at, EasingType.LINEAR, name, type, value, frameRate);
        }
        for (int i = in.size() - 1; i >= 0; i--) if (KeyframeChannels.holdsNothing(in.get(i).channels)) in.remove(i);
        for (Keyframe k : made) {
            boolean everything = k.channels.size() == KeyframeChannels.ALL.size() && k.channels.containsAll(KeyframeChannels.ALL);
            if (everything) k.channels = null;
            in.add(k);
        }
        clip.keyframes.keyframes.clear();
        clip.keyframes.keyframes.addAll(in);
        clip.keyframes.sortKeyframe();
    }

    /** One tolerance for everything the two keyframes hold, so its pieces share their keyframes. */
    private static boolean speedMoves(Keyframe prev, Keyframe next) {
        return prev.animates(ValueType.Speed) && next.animates(ValueType.Speed) && prev.value.getValue(ValueType.Speed) != next.value.getValue(ValueType.Speed);
    }

    /** The property joins the new keyframe of that time and easing, made on first use. */
    private static void add(List<Keyframe> made, Keyframe from, float time, EasingType easing, String name, ValueType type, float value, int frameRate) {
        Keyframe k = null;
        for (Keyframe m : made) if (Math.abs(m.getLocalTime() - time) < 1e-4f && m.easing == easing) k = m;
        if (k == null) {
            k = from.copy();
            k.setLocalTime(time);
            k.setLocalFrame(Math.round(time * frameRate));
            k.easing = easing;
            k.channels = new ArrayList<>();
            made.add(k);
        }
        if (!k.channels.contains(name)) k.channels.add(name);
        if (type != null) k.value.setValue(value, type);
    }

    /** A stretch of a movement that starts at {@code at} (0..1 of the whole one). */
    private static final class Piece {
        final float at;
        final EasingType easing;
        Piece(float at, EasingType easing) { this.at = at; this.easing = easing; }
    }

    /** The part {@code from}..{@code to} of an eased movement: in one piece when an easing has its shape, else in straight ones. */
    private static List<Piece> pieces(EasingType easing, float from, float to, float seconds, float tolerance, int frameRate) {
        List<Piece> out = new ArrayList<>();
        if (easing == EasingType.LINEAR || easing == EasingType.NONE) {
            out.add(new Piece(from, easing));
            return out;
        }
        float a = AnimatedProperty.ease(from, easing), b = AnimatedProperty.ease(to, easing);
        EasingType best = null;
        float least = tolerance;
        for (int i = -1; i < EasingType.values().length; i++) {
            EasingType e = i < 0 ? easing : EasingType.values()[i];
            if (e == EasingType.NONE) continue;
            float worst = 0f;
            for (int s = 1; s < 64 && worst < least; s++) {
                float u = s / 64f;
                worst = Math.max(worst, Math.abs(a + (b - a) * AnimatedProperty.ease(u, e) - AnimatedProperty.ease(from + (to - from) * u, easing)));
            }
            if (worst < least) { least = worst; best = e; }
        }
        if (best != null) {
            out.add(new Piece(from, best));
            return out;
        }
        int frames = Math.max(1, (int) Math.floor((to - from) * seconds * Math.max(1, frameRate) + 0.25f));
        int step = Math.max(1, frames / 300);
        while (step < frames && step / (float) Math.max(1, frameRate) <= Constants.TRACK_CLIPS_MINIMUM_KEYFRAME_SPACE_SECONDS * 1.05f) step++;
        List<Float> grid = new ArrayList<>();
        for (int f = 0; f < frames; f += step) grid.add(from + (to - from) * f / frames);
        grid.add(to);
        for (int i = 0; i < grid.size() - 1; ) {
            out.add(new Piece(grid.get(i), EasingType.LINEAR));
            int j = i + 1;
            while (j + 1 < grid.size() && straight(easing, grid, i, j + 1, tolerance)) j++;
            i = j;
        }
        return out;
    }

    private static boolean straight(EasingType easing, List<Float> grid, int i, int j, float tolerance) {
        float a = AnimatedProperty.ease(grid.get(i), easing), b = AnimatedProperty.ease(grid.get(j), easing);
        for (int m = i + 1; m < j; m++) {
            float u = (grid.get(m) - grid.get(i)) / (grid.get(j) - grid.get(i));
            if (Math.abs(a + (b - a) * u - AnimatedProperty.ease(grid.get(m), easing)) > tolerance) return false;
        }
        return true;
    }

    /**
     * Is {@code right} still what a split of {@code left} makes? The left half keeps its keyframes past the cut, so joining the two then
     * needs only those: the animation is back exactly as it was.
     */
    static boolean untouchedHalf(Clip left, Clip right, float tolerance, int frameRate) {
        boolean past = false;
        for (Keyframe k : left.keyframes.keyframes) if (k.getLocalTime() > left.duration + EPS) past = true;
        if (!past && right.keyframes.keyframes.isEmpty()) return true;
        Clip again = new Clip(left);
        shift(again, -left.duration, frameRate);
        foldStart(again, frameRate);
        List<Keyframe> a = again.keyframes.keyframes, b = right.keyframes.keyframes;
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            Keyframe x = a.get(i), y = b.get(i);
            if (Math.abs(x.getLocalTime() - y.getLocalTime()) > tolerance || x.easing != y.easing) return false;
            for (ValueType t : ValueType.CHANNELS) {
                if (x.animates(t) != y.animates(t) || (x.animates(t) && !close(x.value.getValue(t), y.value.getValue(t)))) return false;
            }
        }
        for (String name : KeyframeChannels.ALL) {
            ValueType t = ValueType.fromChannelName(name);
            if (!close(again.videoProperties.getValue(t), right.videoProperties.getValue(t))) return false;
        }
        return true;
    }

    private static boolean close(float a, float b) {
        return Math.abs(a - b) <= 2e-3f * Math.max(1f, Math.abs(a));
    }
}
