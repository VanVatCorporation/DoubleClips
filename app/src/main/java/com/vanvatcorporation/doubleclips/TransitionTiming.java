package com.vanvatcorporation.doubleclips;

/**
 * When a transition happens, for its four modes: the same maths as iOS's TransitionPlan. Plain Java (no Android classes) and the
 * same file on Android and desktop. The OpenGL renderers, the FFmpeg export and the panels all ask here.
 *
 * Let {@code cut} be where clip A ends (= where clip B starts) and {@code d} the transition's length:
 * <pre>
 *   END_FIRST     [cut - d, cut)              the first clip ends inside the blend: at the cut B is there alone (B pre-rolls by d)
 *   OVERLAP       [cut - d/2, cut + d/2)      half on each side (B pre-rolls and A post-rolls by d/2)
 *   BEGIN_SECOND  [cut, cut + d)              the second clip has begun: A plays on past its end by d
 *   CUSTOM        [cut + o - d/2, cut + o + d/2)   the middle of the blend sits {@code o} seconds from the cut (o below 0 = earlier)
 * </pre>
 * The clips never move and the timeline keeps its length: a clip that has to show outside its own range plays the footage its
 * trim cut off there, or holds its first / last picture when there is none. Clip A is visible only until the window's end and
 * clip B from the window's start.
 *
 * <p>Files made before the offset was stored have their OVERLAP where END_FIRST is now (it ran up to the cut);
 * {@code TransitionClip.timing()} reads them that way, so an older project keeps its look.
 */
public final class TransitionTiming {

    /** Shortest transition that is drawn at all (iOS: Constants.TRANSITION_MIN_SECONDS). */
    public static final float MIN_SECONDS = 0.1f;
    /** How far B may start from where A ends and still count as the next clip (iOS: TRACK_CLIPS_SNAP_THRESHOLD_SECONDS). */
    public static final float ADJACENT_TOLERANCE_SECONDS = 0.1f;

    public enum Mode { END_FIRST, OVERLAP, BEGIN_SECOND, CUSTOM }

    /** The window in output-timeline seconds. */
    public static final class Window {
        public final float start;
        public final float end;

        Window(float start, float end) {
            this.start = start;
            this.end = end;
        }

        public float duration() { return end - start; }

        /** Window progress 0..1 at output time t (clamped). */
        public float progressAt(float t) {
            float d = end - start;
            if (d <= 0f) return 1f;
            return Math.min(1f, Math.max(0f, (t - start) / d));
        }

        public boolean contains(float t) { return t >= start && t < end; }

        /** How long B shows before its own start. */
        public float preRoll(float cut) { return Math.max(0f, cut - start); }

        /** How long A shows after its own end. */
        public float postRoll(float cut) { return Math.max(0f, end - cut); }
    }

    private TransitionTiming() {}

    /** Seconds from the cut to the middle of the blend. {@code offset} counts for CUSTOM only. */
    public static float centre(Mode mode, float duration, float offset) {
        switch (mode) {
            case END_FIRST: return -duration / 2f;
            case BEGIN_SECOND: return duration / 2f;
            case CUSTOM: return offset;
            case OVERLAP:
            default: return 0f;
        }
    }

    /** A custom offset kept where the shortest blend still fits: from the start of A to the end of B. */
    public static float clampOffset(float offset, float aDuration, float bDuration) {
        float least = MIN_SECONDS / 2f;
        float low = Math.min(0f, least - aDuration), high = Math.max(0f, bDuration - least);
        if (Float.isNaN(offset)) return 0f;
        return Math.max(low, Math.min(high, offset));
    }

    /**
     * The longest blend that fits. END_FIRST lies in A and BEGIN_SECOND in B. OVERLAP takes half of its length from each side and may be
     * as long as the shorter clip, so that a clip with an overlap at both ends has room for both. CUSTOM must start after A
     * does and finish before B does, so it gets shorter the further it is moved from the cut.
     */
    public static float maxDuration(Mode mode, float aDuration, float bDuration, float offset) {
        switch (mode) {
            case END_FIRST: return aDuration;
            case BEGIN_SECOND: return bDuration;
            case CUSTOM: {
                float o = clampOffset(offset, aDuration, bDuration);
                return Math.max(0f, 2f * Math.min(aDuration + o, bDuration - o));
            }
            case OVERLAP:
            default: return Math.min(aDuration, bDuration);
        }
    }

    /** The window of a transition of {@code duration} at the cut. */
    public static Window windowRange(Mode mode, float cut, float duration, float offset) {
        switch (mode) {     // the ends that lie on the cut are the cut exactly
            case END_FIRST: return new Window(cut - duration, cut);
            case BEGIN_SECOND: return new Window(cut, cut + duration);
            default:
                float middle = cut + centre(mode, duration, offset);
                return new Window(middle - duration / 2f, middle + duration / 2f);
        }
    }

    /**
     * The window for clip A (starting at {@code aStart}, lasting {@code aDuration}) followed by clip B, or null
     * when the transition is too short to draw once it is limited to what fits.
     */
    public static Window window(Mode mode, float aStart, float aDuration, float bDuration, float requestedDuration, float offset) {
        float o = mode == Mode.CUSTOM ? clampOffset(offset, aDuration, bDuration) : 0f;
        float duration = Math.min(Math.max(requestedDuration, 0f), maxDuration(mode, aDuration, bDuration, o));
        // A hair of slack: 2 * min(a + o, b - o) loses the last digits of a limit that is exactly the minimum.
        if (!(duration >= MIN_SECONDS - 1e-4f)) return null;
        return windowRange(mode, aStart + aDuration, duration, o);
    }
}
