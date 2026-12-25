package com.vanvatcorporation.doubleclips;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.AnimatedProperty;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.AnimationClip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.EasingType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.EffectTemplate;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Keyframe;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Timeline;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Track;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.TransitionClip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Join: the opposite of Split. Two clips that are the two halves of one source, side by side on one track, become one clip.
 * The same rules as Desktop's {@code ClipCombiner} and iOS's {@code ClipCombiner}.
 *
 * <p>{@link #plan} says whether two clips can be joined and what differs between them; the editor asks the person when something
 * differs; {@link #combine} builds the joined clip as a NEW object, so the two originals are never touched and undo is exactly
 * putting them back.
 *
 * <p>The hard rules ({@link Refusal}) have no popup: they protect the footage. A joined clip never brings back source the person
 * cut out, and never swallows a transition.
 */
public final class ClipCombiner {
    private ClipCombiner() {}

    /** Why two clips cannot be joined; {@link #NONE} = they can. */
    public enum Refusal { NONE, UNSUPPORTED, TRACK, TYPE, SOURCE, REVERSE, SOURCE_GAP, TIME_GAP, TRANSITION }

    /** What the person decides when the two clips look different at the seam. */
    public enum Policy {
        /** Nothing differs: both clips' keyframes carry on, de-duplicated. */
        SAME,
        /** The first (left) clip's look for the whole clip. */
        FIRST,
        /** The second (right) clip's look for the whole clip. */
        SECOND,
        /** The first clip's values run to the cut and the second's start exactly there (keyframes at the seam). */
        HOLD
    }

    /**
     * One thing that differs at the seam. {@code id} names it for the UI ("posX", "opacity"... for a property, else "mute", "masks",
     * "blend", "background", "clipEffect", "motion", "ffmpeg", "combo"); {@code channel} is null for what keyframes cannot animate.
     */
    public static final class Difference {
        public final String id;
        public final ValueType channel;

        Difference(String id, ValueType channel) {
            this.id = id;
            this.channel = channel;
        }

        public boolean keyframable() { return channel != null; }
    }

    public static final class Plan {
        public final Refusal refusal;
        public final List<Difference> differences;
        /** "Hold at the cut" is possible: there are differences and every one of them can be keyframed. */
        public final boolean canHold;

        Plan(Refusal refusal, List<Difference> differences) {
            this.refusal = refusal;
            this.differences = differences;
            boolean hold = !differences.isEmpty();
            for (Difference d : differences) if (!d.keyframable()) hold = false;
            this.canHold = hold;
        }

        public boolean ok() { return refusal == Refusal.NONE; }
    }

    /** The properties compared at the seam and held by "Hold at the cut" (the same list as {@link KeyframeChannels#ALL}). */
    private static final ValueType[] SEAM_CHANNELS = ValueType.CHANNELS;

    // ---- rules ----------------------------------------------------------------------------------

    /** Half a frame, in seconds: how far two edges may be apart and still count as meeting. */
    public static float tolerance(int frameRate) {
        return frameRate > 0 ? 0.5f / frameRate : 0.005f;
    }

    /** {earlier, later} on the timeline. */
    public static Clip[] inTimelineOrder(Clip a, Clip b) {
        return a.startTime <= b.startTime ? new Clip[]{a, b} : new Clip[]{b, a};
    }

    private static boolean joinable(ClipType t) {
        return t == ClipType.VIDEO || t == ClipType.AUDIO || t == ClipType.IMAGE;
    }

    /** Hard rules only. {@code left} must be the one on the left on the timeline. */
    public static Refusal check(Clip left, Clip right, int frameRate) {
        if (left == null || right == null || left == right) return Refusal.UNSUPPORTED;
        if (!joinable(left.type) || !joinable(right.type)) return Refusal.UNSUPPORTED;
        if (left.trackIndex != right.trackIndex) return Refusal.TRACK;
        if (left.type != right.type) return Refusal.TYPE;
        float tol = tolerance(frameRate);
        if (!Objects.equals(left.getClipName(), right.getClipName()) || Math.abs(left.originalDuration - right.originalDuration) > tol) {
            return Refusal.SOURCE;
        }
        if (left.isReverse != right.isReverse) return Refusal.REVERSE;
        // The source ranges must continue each other. Forward: where the left one stops using the file is where the right one
        // starts. Reversed: the left one plays the LATER half, so its start is where the right one's end is.
        boolean continues = left.playsBackwards()
                ? Math.abs(left.startClipTrim - (right.originalDuration - right.endClipTrim)) <= tol
                : Math.abs((left.originalDuration - left.endClipTrim) - right.startClipTrim) <= tol;
        if (!continues) return Refusal.SOURCE_GAP;
        if (Math.abs((left.startTime + left.duration) - right.startTime) > tol) return Refusal.TIME_GAP;
        if (transitionOnSeam(left)) return Refusal.TRANSITION;
        return Refusal.NONE;
    }

    /** A transition that does something sits at the end of the left clip (a placeholder with style "none" does not count). */
    private static boolean transitionOnSeam(Clip left) {
        // Touching clips always have a placeholder with a duration: only its style says whether anything is drawn.
        if (!left.canTransition() || !left.isClipTransitionAvailable()) return false;
        EffectTemplate e = left.endTransition.effect;
        return e != null && e.style != null && !e.style.trim().isEmpty() && !"none".equalsIgnoreCase(e.style.trim());
    }

    /** The rules, plus what differs at the seam. */
    public static Plan plan(Clip left, Clip right, int frameRate) {
        Refusal refusal = check(left, right, frameRate);
        if (refusal != Refusal.NONE) return new Plan(refusal, Collections.<Difference>emptyList());
        return new Plan(Refusal.NONE, differences(left, right));
    }

    /**
     * The two clips of a seam at {@code time} for the selected clip: the one on its left or on its right, whichever touches the
     * playhead, when the pair can be joined. null when the playhead is not on a seam or the pair is refused.
     */
    public static Clip[] pairAtSeam(Timeline timeline, Clip selected, float time, int frameRate) {
        if (timeline == null || selected == null || selected.trackIndex < 0 || selected.trackIndex >= timeline.tracks.size()) return null;
        float tol = tolerance(frameRate);
        Track track = timeline.tracks.get(selected.trackIndex);
        float start = selected.startTime, end = selected.startTime + selected.duration;
        for (Clip other : track.clips) {
            if (other == selected) continue;
            Clip[] pair = null;
            if (Math.abs(time - start) <= tol && Math.abs((other.startTime + other.duration) - start) <= tol) pair = new Clip[]{other, selected};
            else if (Math.abs(time - end) <= tol && Math.abs(other.startTime - end) <= tol) pair = new Clip[]{selected, other};
            if (pair != null && check(pair[0], pair[1], frameRate) == Refusal.NONE) return pair;
        }
        return null;
    }

    /** No other clip of the track sits where the joined clip now reaches (it can be longer when the speeds differ). */
    public static boolean fits(Timeline timeline, Clip left, Clip right, Clip merged, int frameRate) {
        float tol = tolerance(frameRate);
        float end = merged.startTime + merged.duration;
        if (end <= right.startTime + right.duration + tol) return true;   // not longer than the two were
        Track track = timeline.tracks.get(left.trackIndex);
        for (Clip c : track.clips) {
            if (c == left || c == right) continue;
            if (c.startTime < end - tol && c.startTime + c.duration > merged.startTime + tol) return false;
        }
        return true;
    }

    // ---- differences ---------------------------------------------------------------------------

    static float valueAtLocal(Clip c, ValueType t, float local) {
        return c.keyframes.getValueAtTime(c, c.startTime + local, t);
    }

    private static final Gson PLAIN = new Gson();

    public static List<Difference> differences(Clip left, Clip right) {
        List<Difference> out = new ArrayList<>();
        for (ValueType t : SEAM_CHANNELS) {
            float a = valueAtLocal(left, t, left.duration);
            float b = valueAtLocal(right, t, 0f);
            float tol = Math.max(KeyframeChannels.SAME_VALUE_TOLERANCE, 1e-5f * Math.abs(a));
            if (Math.abs(a - b) > tol) out.add(new Difference(t.channelName(), t));
        }
        if (left.isMute != right.isMute) out.add(new Difference("mute", null));
        if (!Objects.equals(blend(left), blend(right))) out.add(new Difference("blend", null));
        if (!sameMasks(left.masks, right.masks)) out.add(new Difference("masks", null));
        if (left.removeBackground != right.removeBackground || left.removeBackgroundFeather != right.removeBackgroundFeather
                || left.removeBackgroundShift != right.removeBackgroundShift || left.removeBackgroundSharpness != right.removeBackgroundSharpness
                || !Objects.equals(json(left.chromaKeys), json(right.chromaKeys))) {
            out.add(new Difference("background", null));
        }
        if (!Objects.equals(json(left.clipEffect), json(right.clipEffect))) out.add(new Difference("clipEffect", null));
        if (!Objects.equals(json(left.opticalFlow), json(right.opticalFlow)) || !Objects.equals(json(left.motionBlur), json(right.motionBlur))
                || !Objects.equals(left.velocityEffect, right.velocityEffect)) {
            out.add(new Difference("motion", null));
        }
        if (!sameGrade(left, right)) out.add(new Difference("Color grading", null));
        if (!Objects.equals(emptyToNull(left.additionalFFmpegCommand), emptyToNull(right.additionalFFmpegCommand))) {
            out.add(new Difference("ffmpeg", null));
        }
        if (!sameAnimation(left.comboAnimation, right.comboAnimation)) out.add(new Difference("combo", null));
        return out;
    }

    /** The clip's blend mode; normal = none. */
    private static ClipBlendMode blend(Clip c) {
        return c.blendMode == ClipBlendMode.NORMAL ? null : c.blendMode;
    }

    private static String emptyToNull(String s) {
        return s == null || s.trim().isEmpty() ? null : s;
    }

    private static String json(Object o) {
        return o == null ? null : ProjectGson.forSave().toJson(o);
    }

    private static boolean sameAnimation(AnimationClip a, AnimationClip b) {
        String ta = a == null || a.type == null ? "none" : a.type, tb = b == null || b.type == null ? "none" : b.type;
        if (!ta.equals(tb)) return false;
        return "none".equals(ta) || Math.abs(a.duration - b.duration) < 0.001f;
    }

    /** The masks agree when each has the same shape and settings; their keyframes are not compared (they are joined). */
    private static boolean sameMasks(List<ClipMask> a, List<ClipMask> b) {
        int na = a == null ? 0 : a.size(), nb = b == null ? 0 : b.size();
        if (na != nb) return false;
        for (int i = 0; i < na; i++) {
            if (!Objects.equals(maskLook(a.get(i)), maskLook(b.get(i)))) return false;
        }
        return true;
    }

    private static String maskLook(ClipMask m) {
        ClipMask copy = new ClipMask(m);
        copy.keys = null;
        return PLAIN.toJson(copy);
    }

    // ---- the joined clip -----------------------------------------------------------------------

    /**
     * Builds the joined clip. The first clip is the base (its copy), the second one is folded in. The two originals are left exactly
     * as they were.
     *
     * <ul>
     * <li>Trims are the source union: forward, start from the first and end from the second; reversed, start from the second
     *     and end from the first.</li>
     * <li>The second clip's keyframes shift by the first one's length; a keyframe that lands on the seam twice is kept once.</li>
     * <li>The first clip's in-animation and the second's out-animation stay at the clip's two edges; the transition at the end is
     *     the second clip's.</li>
     * </ul>
     *
     * @param policy {@link Policy#SAME} when {@link Plan#differences} is empty, otherwise what the person chose
     */
    public static Clip combine(Clip left, Clip right, Policy policy, int frameRate) {
        final float dL = left.duration;
        final float tol = tolerance(frameRate);
        final boolean fromRight = policy == Policy.SECOND;

        AudioFx.migrate(left);
        AudioFx.migrate(right);
        Clip m = new Clip(left);
        m.motionTracking = null;   // the keyframes stay; they are no longer one clip's track
        m.startTime = left.startTime;
        // the joined clip fades in like the first piece and out like the second
        m.audioFadeOut = right.audioFadeOut;
        m.trackIndex = left.trackIndex;

        // Everything that is "how the clip looks" comes from the clip the person picked (the first one unless told otherwise).
        if (fromRight) {
            m.videoProperties = new VideoProperties(right.videoProperties);
            m.isMute = right.isMute;
            m.audioGainDb = right.audioGainDb;
            m.audioPan = right.audioPan;
            m.audioVolumeL = right.audioVolumeL;
            m.audioVolumeR = right.audioVolumeR;
            m.chromaKeys = ChromaKey.copyAll(right.chromaKeys);
            m.removeBackground = right.removeBackground;
            m.removeBackgroundFeather = right.removeBackgroundFeather;
            m.removeBackgroundShift = right.removeBackgroundShift;
            m.removeBackgroundSharpness = right.removeBackgroundSharpness;
            m.clipEffect = copyEffect(right.clipEffect);
            m.velocityEffect = right.velocityEffect;
            m.colorGrade = ColorGrade.copy(right.colorGrade);
            if (m.colorGrade != null) m.colorGrade.shiftKeys(right.startTime - left.startTime);
            m.opticalFlow = right.opticalFlow == null ? null : new ClipOpticalFlow(right.opticalFlow);
            m.motionBlur = right.motionBlur == null ? null : new ClipMotionBlur(right.motionBlur);
            m.additionalFFmpegCommand = right.additionalFFmpegCommand;
            m.comboAnimation = new AnimationClip(right.comboAnimation);
            m.blendMode = right.blendMode;
        }
        m.isLockedForTemplate = left.isLockedForTemplate || right.isLockedForTemplate;
        m.reversedCopy = left.reversedCopy != null ? left.reversedCopy : right.reversedCopy;   // one copy of the source, shared

        // Animations and transition stay at the edges they belong to.
        m.inAnimation = new AnimationClip(left.inAnimation);
        m.outAnimation = new AnimationClip(right.outAnimation);
        m.textInAnimation = left.textInAnimation == null ? null : new AnimationClip(left.textInAnimation);
        m.textOutAnimation = right.textOutAnimation == null ? null : new AnimationClip(right.textOutAnimation);
        m.endTransition = copyTransition(right.endTransition, left);
        m.endTransitionEnabled = right.endTransitionEnabled;

        // Keyframes and masks.
        List<Keyframe> fromLeft = new ArrayList<>(), fromRightKeys = new ArrayList<>();
        // The halves of a split clip as it left them: the first one's keyframes are the whole animation. Otherwise what the first clip
        // keeps past its end must not run into the second.
        boolean halves = policy == Policy.SAME && KeyframeCut.untouchedHalf(left, right, tol, frameRate);
        Clip first = new Clip(left);
        if (!halves && policy != Policy.FIRST) KeyframeCut.foldEnd(first, dL, frameRate);
        if (policy != Policy.SECOND) for (Keyframe k : first.keyframes.keyframes) fromLeft.add(k.copy());
        if (policy != Policy.FIRST && !halves) {
            for (Keyframe k : right.keyframes.keyframes) {
                Keyframe c = k.copy();
                setTime(c, c.getLocalTime() + dL, frameRate);
                fromRightKeys.add(c);
            }
        }
        if (policy == Policy.HOLD) {
            for (Difference d : differences(left, right)) {
                if (d.channel != null) holdAtSeam(d.channel, left, right, fromLeft, fromRightKeys, dL, tol, frameRate);
            }
        }
        List<Keyframe> keys = new ArrayList<>(fromLeft);
        keys.addAll(fromRightKeys);
        m.keyframes = new AnimatedProperty();
        m.keyframes.keyframes = sortedWithoutRepeats(keys, tol);

        m.masks = joinMasks(left, right, policy, dL, tol);

        // The source range and the length.
        float newStart, newEnd;
        if (left.playsBackwards()) {
            newStart = right.startClipTrim;
            newEnd = left.endClipTrim;
        } else {
            newStart = left.startClipTrim;
            newEnd = right.endClipTrim;
        }
        // The trim setters fit the length to the source and the speed (the keyframes are already in place).
        m.setStartClipTrim(newStart);
        m.setEndClipTrim(newEnd);
        // Dropping a clip's keyframes (First / Second) can change how long the source takes; otherwise the two lengths simply add up.
        if (policy != Policy.FIRST && policy != Policy.SECOND) m.setDuration(dL + right.duration);
        return m;
    }

    private static EffectTemplate copyEffect(EffectTemplate e) {
        if (e == null) return null;
        EffectTemplate c = new EffectTemplate(e.style, e.duration, e.offset);
        c.type = e.type;
        c.params = e.params == null ? null : new java.util.HashMap<>(e.params);
        return c;
    }

    private static TransitionClip copyTransition(TransitionClip t, Clip owner) {
        if (t == null) return null;
        TransitionClip c = new TransitionClip(owner);   // only reads the track from it; everything is set below
        c.trackIndex = t.trackIndex;
        c.startTime = t.startTime;
        c.duration = t.duration;
        c.effect = copyEffect(t.effect);
        c.copyTimingFrom(t);
        c.copyUnknownKeysFrom(t);
        return c;
    }

    private static void setTime(Keyframe k, float time, int frameRate) {
        k.setLocalTime(time);
        if (frameRate > 0) k.setLocalFrame(Math.round(time * frameRate));
    }

    /**
     * "Hold at the cut" for one property: the first clip's value runs to the cut (a keyframe there, set to Hold) and the second
     * clip's value starts exactly at the cut (a keyframe there). Keys of the first clip past the cut and keys of the second before
     * it are folded into those two, so nothing leaks across.
     */
    private static void holdAtSeam(ValueType t, Clip left, Clip right, List<Keyframe> fromLeft, List<Keyframe> fromRight,
                                   float dL, float tol, int frameRate) {
        float vL = valueAtLocal(left, t, left.duration);
        float vR = valueAtLocal(right, t, 0f);

        // First clip: keys past the cut go; the property is then held at the cut.
        Keyframe atCut = null;
        List<Keyframe> past = new ArrayList<>();
        for (Keyframe k : fromLeft) {
            if (!k.animates(t)) continue;
            if (k.getLocalTime() > dL + tol) past.add(k);
            else if (Math.abs(k.getLocalTime() - dL) <= tol) atCut = k;
        }
        for (Keyframe k : past) letGo(k, t, fromLeft);
        // A key on the seam may hold other properties too (every keyframe from Android / Desktop holds all of them): it keeps those,
        // and Hold gets a key of its own, so setting Hold does not freeze what the first clip animates across the cut.
        if (atCut != null) letGo(atCut, t, fromLeft);
        fromLeft.add(seamKey(left.keyframes.resolved(left, left.startTime + left.duration), t, vL, dL, EasingType.NONE, frameRate));

        // Second clip: keys before the cut go (the part of its curve that ran before it started), unless one is at the cut.
        Keyframe firstAtCut = null;
        EasingType lastBefore = EasingType.LINEAR;
        List<Keyframe> before = new ArrayList<>();
        for (Keyframe k : fromRight) {
            if (!k.animates(t)) continue;
            if (k.getLocalTime() < dL - tol) { before.add(k); if (k.easing != null) lastBefore = k.easing; }
            else if (firstAtCut == null && Math.abs(k.getLocalTime() - dL) <= tol) firstAtCut = k;
        }
        for (Keyframe k : before) letGo(k, t, fromRight);
        if (firstAtCut == null) {
            fromRight.add(seamKey(right.keyframes.resolved(right, right.startTime), t, vR, dL,
                    lastBefore == EasingType.NONE ? EasingType.LINEAR : lastBefore, frameRate));
        } else {
            firstAtCut.value.setValue(vR, t);
        }
    }

    /** The key stops holding the property; a key that held nothing else goes. */
    private static void letGo(Keyframe k, ValueType t, List<Keyframe> from) {
        k.animate(t, false);
        if (KeyframeChannels.holdsNothing(k.channels)) from.remove(k);
    }

    private static Keyframe seamKey(VideoProperties look, ValueType t, float value, float time, EasingType easing, int frameRate) {
        VideoProperties v = new VideoProperties(look);
        v.setValue(value, t);
        Keyframe k = new Keyframe(time, v, easing);
        k.channels = KeyframeChannels.with(new ArrayList<String>(), t.channelName(), true);
        if (frameRate > 0) k.setLocalFrame(Math.round(time * frameRate));
        return k;
    }

    // ---- keyframe clean-up ---------------------------------------------------------------------

    private static String channelsKey(Keyframe k) {
        if (k.channels == null) return "*";
        List<String> c = new ArrayList<>(k.channels);
        Collections.sort(c);
        StringBuilder sb = new StringBuilder();
        for (String s : c) sb.append(s).append(',');
        return sb.toString();
    }

    private static boolean sameKey(Keyframe a, Keyframe b, float tol) {
        return Math.abs(a.getLocalTime() - b.getLocalTime()) <= tol
                && a.easing == b.easing
                && channelsKey(a).equals(channelsKey(b))
                && Objects.equals(json(a.value), json(b.value));
    }

    /** Time order (a stable sort: the first clip's key stays before the second's at the same time), with identical keys kept once. */
    private static List<Keyframe> sortedWithoutRepeats(List<Keyframe> keys, float tol) {
        List<Keyframe> sorted = new ArrayList<>(keys);
        Collections.sort(sorted, (x, y) -> Float.compare(x.getLocalTime(), y.getLocalTime()));
        List<Keyframe> out = new ArrayList<>();
        for (Keyframe k : sorted) {
            boolean repeat = false;
            for (int i = out.size() - 1; i >= 0 && k.getLocalTime() - out.get(i).getLocalTime() <= tol; i--) {
                if (sameKey(out.get(i), k, tol)) { repeat = true; break; }
            }
            if (!repeat) out.add(k);
        }
        return out;
    }

    // ---- masks ---------------------------------------------------------------------------------

    private static List<ClipMask> joinMasks(Clip left, Clip right, Policy policy, float dL, float tol) {
        if (policy == Policy.FIRST) return ClipMask.copyMasks(left.masks);
        List<ClipMask> rightCopy = ClipMask.copyMasks(right.masks);
        if (rightCopy != null) {
            for (ClipMask m : rightCopy) if (m.keys != null) for (ClipMask.Key k : m.keys) k.time += dL;
        }
        if (policy == Policy.SECOND) return rightCopy;
        // The masks agree (or the person would have had to pick): keep the first's and add the second's keys, kept once.
        List<ClipMask> out = ClipMask.copyMasks(left.masks);
        if (out == null || rightCopy == null) return out;
        for (int i = 0; i < out.size() && i < rightCopy.size(); i++) {
            ClipMask target = out.get(i);
            List<ClipMask.Key> all = new ArrayList<>();
            if (target.keys != null) all.addAll(target.keys);
            if (rightCopy.get(i).keys != null) all.addAll(rightCopy.get(i).keys);
            if (all.isEmpty()) continue;
            Collections.sort(all, (x, y) -> Float.compare(x.time, y.time));
            List<ClipMask.Key> unique = new ArrayList<>();
            for (ClipMask.Key k : all) {
                boolean repeat = false;
                for (int j = unique.size() - 1; j >= 0 && k.time - unique.get(j).time <= tol; j--) {
                    ClipMask.Key u = unique.get(j);
                    if (Objects.equals(u.easing, k.easing) && Objects.equals(u.values, k.values)) { repeat = true; break; }
                }
                if (!repeat) unique.add(k);
            }
            target.keys = unique;
        }
        return out;
    }

    /** The two halves of a split clip hold the same keyframes, each counted from its own start. */
    private static boolean sameGrade(Clip left, Clip right) {
        ColorGrade r = ColorGrade.copy(right.colorGrade);
        if (r == null || left.colorGrade == null) return r == left.colorGrade;
        if (!r.isKeyed() || !left.colorGrade.isKeyed()) return ColorGrade.same(left.colorGrade, r);
        r.shiftKeys(right.startTime - left.startTime);
        for (String s : ColorGrade.SLIDERS) {
            for (float t = 0; t <= left.duration + right.duration; t += 0.25f) if (Math.abs(r.at(s, t) - left.colorGrade.at(s, t)) > 0.5f) return false;
        }
        return ColorGrade.same(left.colorGrade.frozenAt(0), r.frozenAt(0));
    }
}
