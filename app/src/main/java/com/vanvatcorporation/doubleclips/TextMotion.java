package com.vanvatcorporation.doubleclips;

/**
 * A text clip's own animation (In, Out or Loop: the "Text animations" section, apart from the clip's In / Out animation and from its
 * text style) at one moment: which of the three plays, and how a letter, word or line looks while it does. At most one plays at a time:
 * the In from the clip's first frame, the Out up to its last, the Loop in between, and only while the CLIP's In / Out animation is not
 * moving the text as well. Plain Java, the same on Android and desktop; iOS's TextMotion.swift follows the same rules.
 */
public final class TextMotion {
    /** A loop fades in after an In and out before an Out over this long, so nothing jumps. */
    static final float EASE_SECONDS = 0.25f;

    /** One of the three slots of a clip, already looked up. */
    public static final class Slot {
        final SharedPackage.TextAnimation style;
        final ClipAnimation animation;
        final float seconds, strength;

        private Slot(SharedPackage.TextAnimation style, ClipAnimation animation, float seconds, float strength) {
            this.style = style; this.animation = animation; this.seconds = seconds; this.strength = strength;
        }

        /** Null when the slot is empty, names something that isn't installed, or something without that part. */
        public static Slot of(String id, float seconds, float strength, ClipAnimation.Direction direction) {
            SharedPackage.TextAnimation style = SharedPackage.textAnimation(id);
            ClipAnimation animation = style == null ? null : style.part(direction);
            if (animation == null || !(seconds > 0f)) return null;
            return new Slot(style, animation, seconds, Float.isNaN(strength) ? 1f : Math.max(0f, Math.min(2f, strength)));
        }
    }

    private final Slot slot;
    private final ClipAnimation.Direction part;
    /** The window it plays in; for a loop also whether it has to ease at its ends. */
    private final float t, from, to;
    private final boolean easeIn, easeOut;

    private TextMotion(Slot slot, ClipAnimation.Direction part, float t, float from, float to, boolean easeIn, boolean easeOut) {
        this.slot = slot; this.part = part; this.t = t; this.from = from; this.to = to; this.easeIn = easeIn; this.easeOut = easeOut;
    }

    /**
     * What plays at {@code t}, or null. Any slot may be null.
     *
     * @param clipInEnd   when the clip's own In animation is over (the clip's start when it has none)
     * @param clipOutStart when the clip's own Out animation begins (the clip's end when it has none)
     */
    public static TextMotion at(float t, float start, float duration, Slot in, Slot out, Slot loop, float clipInEnd, float clipOutStart) {
        float end = start + duration;
        float inSeconds = in == null ? 0f : ClipAnimation.fitDuration(in.seconds, out == null ? 0f : out.seconds, duration);
        float outSeconds = out == null ? 0f : ClipAnimation.fitDuration(out.seconds, in == null ? 0f : in.seconds, duration);
        if (inSeconds > 0f && t >= start && t < start + inSeconds) {
            return new TextMotion(in, ClipAnimation.Direction.IN, t, start, start + inSeconds, false, false);
        }
        // Held at its last frame past the clip's end (the outgoing clip of a transition keeps drawing there).
        if (outSeconds > 0f && t >= end - outSeconds) {
            return new TextMotion(out, ClipAnimation.Direction.OUT, t, end - outSeconds, end, false, false);
        }
        if (loop == null) return null;
        float from = Math.max(start + inSeconds, clipInEnd), to = Math.min(end - outSeconds, clipOutStart);
        if (t < from || t >= to) return null;
        return new TextMotion(loop, ClipAnimation.Direction.LOOP, t, from, to, from > start + 1e-4f, to < end - 1e-4f);
    }

    /** "CHARACTER", "WORD" or "LINE"; null when it moves the whole text as one. */
    public String unitMode() {
        String u = slot.style.unit;
        return u == null || u.equals("none") ? null : u.toUpperCase(java.util.Locale.ROOT);
    }

    /** "FORWARD", "REVERSE", "CENTER_OUT" or "RANDOM". */
    public String unitOrder() {
        return "centerOut".equals(slot.style.order) ? "CENTER_OUT" : slot.style.order.toUpperCase(java.util.Locale.ROOT);
    }

    /** The look of the whole text, when it is not (or can't be) split. */
    public ClipAnimationFrame whole() { return frame(0f, 0f, 0, 0); }

    /** The look of one unit; {@code frac} is its rank as 0..1 (0 = first to start). */
    public ClipAnimationFrame unit(float frac) { return echo(frac, 0); }

    /** How many ghosts follow each unit. */
    public int echoes() { return slot.style.echoes; }

    /** The look of a unit's {@code k}th ghost: the unit's own, a little earlier. The same as {@link #unit} while the unit stands still. */
    public ClipAnimationFrame echo(float frac, int k) { return frame(frac, Math.max(0f, Math.min(0.95f, slot.style.stagger)), k, slot.style.echoes); }

    /** How much of the {@code k}th ghost shows (the unit itself, 0: all of it). */
    public float echoOpacity(int k) { return (float) Math.pow(slot.style.echoFade, k); }

    private ClipAnimationFrame frame(float frac, float stagger, int echo, int echoes) {
        float window = to - from, strength = slot.strength;
        ClipAnimationFrame look;
        if (part == ClipAnimation.Direction.LOOP) {
            float phase = (t - from) / slot.seconds - stagger * frac - echo * slot.style.echoGap;
            look = slot.animation.evaluate(phase - (float) Math.floor(phase));
            if (easeIn) strength *= Math.min(1f, (t - from) / EASE_SECONDS);
            if (easeOut) strength *= Math.min(1f, (to - t) / EASE_SECONDS);
        } else {
            // The unit runs ahead a little, so its last ghost arrives as the window ends.
            float length = Math.max(window * (1f - stagger), 1e-3f) / (1f + echoes * slot.style.echoGap);
            float e = t - from - stagger * window * frac - echo * slot.style.echoGap * length;
            boolean in = part == ClipAnimation.Direction.IN;
            if (e < 0f) look = in ? slot.animation.evaluate(0f) : ClipAnimationFrame.NEUTRAL;           // not started yet
            else if (e >= length) look = in ? ClipAnimationFrame.NEUTRAL : slot.animation.evaluate(1f); // finished
            else look = slot.animation.evaluate(e / length);
        }
        return look.scaledDeviation(strength);
    }
}
