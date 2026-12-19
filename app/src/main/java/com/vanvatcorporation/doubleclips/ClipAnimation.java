package com.vanvatcorporation.doubleclips;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * One loaded clip animation (an "in", an "out" or a "loop"): a set of channels, each a curve over
 * progress p in [0, 1]. Immutable and thread-safe. Built by {@link ClipAnimationLoader}
 * from a JSON file; nothing in here executes anything from the file - a curve is just
 * numbers plus one of three fixed formulas (constant / piecewise-linear knots / gaussian).
 *
 * Progress p is the animation's OWN time: for an "in" animation p = 0 at the clip's first
 * frame, for an "out" animation p = 0 at the start of the out window and p = 1 at the
 * clip's end (see {@link #progress} / {@link #progressOut}). An out animation may be
 * authored directly, or be the time-reverse of an in animation ("mirrorOf" in the file).
 *
 * Plain Java (no Android classes) so the desktop port can use it as-is.
 */
public final class ClipAnimation {

    public enum Direction {
        IN("in"), OUT("out"),
        /** One period of a movement that repeats for as long as it is on, ending as it starts. Only text animations use these. */
        LOOP("loop");
        public final String json;
        Direction(String json) { this.json = json; }
        static Direction fromJson(String s) {
            for (Direction d : values()) if (d.json.equals(s)) return d;
            return null;
        }
    }

    /**
     * Every channel an animation may drive - exactly what the OpenGL export can apply.
     * min/max are enforced on load (every knot / gaussian endpoint of a file must lie inside).
     * BLUR is capped at 5% of the canvas width because the blur shader is a fixed 17-tap
     * kernel (taps sigma/3 apart): beyond roughly that it starts to band.
     */
    public enum Channel {
        OPACITY("opacity", 1, 0, 1),
        SCALE("scale", 1, 0.01, 10),
        OFFSET_X("offsetX", 0, -2, 2),
        OFFSET_Y("offsetY", 0, -2, 2),
        ROTATION("rotation", 0, -3600, 3600),
        HUE("hue", 0, -360, 360),
        SATURATION("saturation", 1, 0, 10),
        BRIGHTNESS("brightness", 0, -10, 10),
        CONTRAST("contrast", 1, 0, 10),
        TEMPERATURE("temperature", 0, -6000, 6000),
        BLUR("blur", 0, 0, 0.05),
        WARP_TOP_WIDTH("warp.topWidth", 1, 0.1, 2),
        WARP_BOTTOM_WIDTH("warp.bottomWidth", 1, 0.1, 2),
        WARP_HEIGHT("warp.height", 1, 0.1, 2),
        // Added to match iOS (transition styles such as Glitch Blur use them). Same json names and ranges as iOS.
        // The OpenGL renderer has to implement them; FFmpeg never does (see ClipAnimationFFmpeg.SUPPORTED).
        /** Streak length as a fraction of the canvas WIDTH. */
        MOTION_BLUR("motionBlur", 0, 0, 1),
        /** Picture slides inside its own box horizontally (fraction of canvas width, + = right); edge pixels fill the gap. */
        EDGE_SLIDE("edgeSlide", 0, -2, 2),
        /** Brightness MULTIPLIER (1 = unchanged). */
        EXPOSURE("exposure", 1, 0, 4),
        /** Direction of the motion-blur streak in degrees (0 = horizontal). */
        BLUR_ANGLE("blurAngle", 0, -180, 180),
        /** Horizontal squeeze toward SQUEEZE_ANCHOR, 1 = unchanged. */
        SQUEEZE_X("squeezeX", 1, 0.02, 2),
        /** Where SQUEEZE_X pulls toward: 0 = left edge, 1 = right edge. */
        SQUEEZE_ANCHOR("squeezeAnchor", 0.5, 0, 1),
        /** > 0.5: the picture's edge pixels cover the whole canvas, so shrinking it or shifting its slices leaves no margin. */
        EDGE_FILL("edgeFill", 0, 0, 1),
        /** Like EDGE_SLIDE, vertical (fraction of canvas height, + = down). */
        EDGE_SLIDE_Y("edgeSlideY", 0, -2, 2),
        /** Red colour cast, 0 = none .. 1 = strong (same json name and range as iOS; used by effect styles). */
        RED_TINT("redTint", 0, 0, 1),
        /** Wash-out toward white, 0 = none .. 1 = all white (colours lerp toward white, alpha untouched): Fade White. */
        WHITE_MIX("whiteMix", 0, 0, 1),
        /** Square blocks of this width, as a fraction of the canvas WIDTH, lined up with the picture's corner (0 = none): Pixelize. */
        PIXELATE("pixelate", 0, 0, 0.2),
        // The "shape" stage (ShapeFx): needs the OpenGL renderer (iOS: Core Image), FFmpeg leaves these out.
        /** Vertical squeeze toward SQUEEZE_ANCHOR_Y, the edge pixels smear into the gap; 1 = unchanged. */
        SQUEEZE_Y("squeezeY", 1, 0.02, 2),
        /** Where SQUEEZE_Y pulls toward: 0 = top edge, 1 = bottom edge. */
        SQUEEZE_ANCHOR_Y("squeezeAnchorY", 0.5, 0, 1, true),
        /** Width / height multiplier about the picture's centre (nothing fills the gap); 1 = unchanged. */
        STRETCH_X("stretchX", 1, 0.01, 4),
        STRETCH_Y("stretchY", 1, 0.01, 4),
        /** 3D turn in degrees with perspective: X tips top / bottom, Y turns left / right. */
        TURN_X("turnX", 0, -1440, 1440),
        TURN_Y("turnY", 0, -1440, 1440),
        /** The hinge of the 3D turn in the picture: 0, 0 = top left, 0.5, 0.5 = centre. */
        TURN_ANCHOR_X("turnAnchorX", 0.5, 0, 1, true),
        TURN_ANCHOR_Y("turnAnchorY", 0.5, 0, 1, true),
        /** Swirl about the centre, degrees at the middle. */
        TWIRL("twirl", 0, -1440, 1440),
        /** Sideways wave: size as a fraction of the canvas WIDTH, waves over the height, phase in turns. */
        WAVE("wave", 0, -0.5, 0.5),
        WAVE_COUNT("wave.count", 3, 0.1, 40, true),
        WAVE_PHASE("wave.phase", 0, -100, 100, true),
        /** Radial blur toward the centre, 0 = none. */
        ZOOM_BLUR("zoomBlur", 0, 0, 1),
        /** Red and blue pulled apart by this fraction of the canvas WIDTH. */
        RGB_SHIFT("rgbShift", 0, -0.2, 0.2),
        /** Negative, 0 = none .. 1 = full. */
        INVERT("invert", 0, 0, 1),
        /** TV static over the picture, 0 = none .. 1 = only static; the seed picks the pattern (whole numbers). */
        GRAIN("grain", 0, 0, 1),
        GRAIN_SEED("grain.seed", 0, 0, 1000, true),
        /** A see-through second copy: its opacity, size and sideways offset (fraction of the canvas WIDTH). */
        GHOST("ghost", 0, 0, 1),
        GHOST_SCALE("ghost.scale", 1.2, 0.2, 4, true),
        GHOST_X("ghost.x", 0, -1, 1, true),
        /** Glowing outlines on black, 0 = none .. 1 = only the outlines. */
        EDGES("edges", 0, 0, 1),
        /** > 0.5: the left half is mirrored onto the right (X) / the top half onto the bottom (Y). */
        MIRROR_X("mirror.x", 0, 0, 1, true),
        MIRROR_Y("mirror.y", 0, 0, 1, true),
        /** Bands across the picture slide in turns one way and the other (fraction of the picture), along the angle in degrees. */
        SLICE_SHIFT("slice.shift", 0, -2, 2),
        SLICE_COUNT("slice.count", 6, 1, 60, true),
        SLICE_ANGLE("slice.angle", 0, -360, 360, true),
        /** The two halves move apart along the angle in degrees, 1 = out of the picture's box. */
        SPLIT("split", 0, 0, 2),
        SPLIT_ANGLE("split.angle", 0, -360, 360, true),
        /** A band of light: strength, place across the picture (0 .. 1), direction in degrees, width. */
        BEAM("beam", 0, 0, 3),
        BEAM_POS("beam.pos", 0.5, -2, 3, true),
        BEAM_ANGLE("beam.angle", 0, -360, 360, true),
        BEAM_WIDTH("beam.width", 0.15, 0.01, 2, true),
        /** How much of the picture is uncovered, 0 = none .. 1 = all, by shape. Several at once multiply. */
        REVEAL_WIPE("reveal.wipe", 1, 0, 1),
        REVEAL_OPEN("reveal.open", 1, 0, 1),
        REVEAL_CIRCLE("reveal.circle", 1, 0, 1),
        REVEAL_RECT("reveal.rect", 1, 0, 1),
        REVEAL_DIAMOND("reveal.diamond", 1, 0, 1),
        REVEAL_BLINDS("reveal.blinds", 1, 0, 1),
        REVEAL_CLOCK("reveal.clock", 1, 0, 1),
        REVEAL_NOISE("reveal.noise", 1, 0, 1),
        REVEAL_TILES("reveal.tiles", 1, 0, 1),
        /** For the reveals: direction in degrees (0 = to the right, 90 = up), edge softness, number of blinds / tiles / noise cells. */
        REVEAL_ANGLE("reveal.angle", 0, -360, 360, true),
        REVEAL_SOFTNESS("reveal.softness", 0.02, 0.002, 1, true),
        REVEAL_COUNT("reveal.count", 8, 1, 80, true),
        /**
         * A camera inside the picture's own box, which repeats MIRRORED past its edges, so no gap ever opens: slide (fractions of the
         * box, + = the picture moves right / down), zoom (1 = unchanged) and turn in degrees.
         */
        PAN_X("pan.x", 0, -8, 8),
        PAN_Y("pan.y", 0, -8, 8),
        PAN_SCALE("pan.scale", 1, 0.1, 10),
        PAN_TURN("pan.turn", 0, -1440, 1440),
        /** Blur along a circle about the centre, in degrees. */
        SPIN_BLUR("spinBlur", 0, 0, 180),
        /** Lens: above 0 the middle swells, below 0 it shrinks; the corners stay. */
        BULGE("bulge", 0, -1, 1),
        /** Round waves from the centre: size as a fraction of the canvas WIDTH; number and phase are wave.count and wave.phase. */
        RIPPLE("ripple", 0, -0.2, 0.2),
        /** 0 = slice.shift moves the bands in turns to both sides; else all go one way, each starting later (below 0: last band first). */
        SLICE_STAGGER("slice.stagger", 0, -4, 4, true),
        /** More reveals: a five-pointed star, a heart, dots that grow along reveal.angle. */
        REVEAL_STAR("reveal.star", 1, 0, 1),
        REVEAL_HEART("reveal.heart", 1, 0, 1),
        REVEAL_DOTS("reveal.dots", 1, 0, 1);

        public final String json;
        public final double neutral;
        public final double min;
        public final double max;
        /** Says HOW a shape looks (an angle, a count), not how much: strength leaves it alone. */
        public final boolean modifier;

        /** The shape stage's "how much" channels: all neutral = the stage has nothing to do. */
        static final Channel[] SHAPE_AMOUNTS;
        static {
            java.util.List<Channel> amounts = new java.util.ArrayList<>();
            for (Channel c : values()) {
                if (c.ordinal() > PIXELATE.ordinal() && (!c.modifier || c == MIRROR_X || c == MIRROR_Y)) amounts.add(c);
            }
            SHAPE_AMOUNTS = amounts.toArray(new Channel[0]);
        }

        Channel(String json, double neutral, double min, double max) { this(json, neutral, min, max, false); }

        Channel(String json, double neutral, double min, double max, boolean modifier) {
            this.json = json;
            this.neutral = neutral;
            this.min = min;
            this.max = max;
            this.modifier = modifier;
        }

        static Channel fromJson(String s) {
            for (Channel c : values()) if (c.json.equals(s)) return c;
            return null;
        }
    }

    // ---- curves ------------------------------------------------------------------------

    /** A channel's value as a function of progress. Three fixed kinds only. */
    public static abstract class Curve {
        /** Value at progress p (p is clamped to [0, 1] by the caller). */
        public abstract double at(double p);
        /** The "kind" string used in the file. */
        public abstract String kind();
    }

    public static final class ConstantCurve extends Curve {
        private final double value;
        ConstantCurve(double value) { this.value = value; }
        public double getValue() { return value; }
        @Override public double at(double p) { return value; }
        @Override public String kind() { return "constant"; }
    }

    /**
     * Piecewise-linear (or smoothstep-eased) through (p, value) knots, p strictly
     * increasing. Holds the first value before the first knot and the last value after
     * the last knot.
     */
    public static final class KnotsCurve extends Curve {
        private final double[] ps;
        private final double[] vs;
        private final boolean smooth;

        KnotsCurve(double[] ps, double[] vs, boolean smooth) {
            this.ps = ps;
            this.vs = vs;
            this.smooth = smooth;
        }

        public int size() { return ps.length; }
        public double getP(int i) { return ps[i]; }
        public double getValue(int i) { return vs[i]; }
        public boolean isSmooth() { return smooth; }

        @Override public double at(double p) {
            int last = ps.length - 1;
            if (p <= ps[0]) return vs[0];
            if (p >= ps[last]) return vs[last];
            int i = 1;
            while (ps[i] < p) i++;            // first knot at or after p; i >= 1 here
            double t = (p - ps[i - 1]) / (ps[i] - ps[i - 1]);
            if (smooth) t = t * t * (3.0 - 2.0 * t);
            return vs[i - 1] + (vs[i] - vs[i - 1]) * t;
        }

        @Override public String kind() { return "knots"; }
    }

    /**
     * base + peak * envelope(p), envelope(p) = (exp(-(p/tau)^2) - tail) / (1 - tail) with
     * tail = exp(-(1/tau)^2): exactly 1 at p = 0 and exactly 0 at p = 1, falling smoothly.
     */
    public static final class GaussianCurve extends Curve {
        private final double base;
        private final double peak;
        private final double tau;
        private final double tail;

        GaussianCurve(double base, double peak, double tau) {
            this.base = base;
            this.peak = peak;
            this.tau = tau;
            this.tail = Math.exp(-(1.0 / tau) * (1.0 / tau));
        }

        public double getBase() { return base; }
        public double getPeak() { return peak; }
        public double getTau() { return tau; }

        @Override public double at(double p) {
            double env = (Math.exp(-(p / tau) * (p / tau)) - tail) / (1.0 - tail);
            return base + peak * env;
        }

        @Override public String kind() { return "gaussian"; }
    }

    // ---- the animation -----------------------------------------------------------------

    private final String id;
    private final String name;
    private final Direction direction;
    private final float defaultDuration;
    private final boolean reversed;
    private final int referenceFrames;
    private final Channel[] activeChannels;
    private final Curve[] activeCurves;
    private final Map<Channel, Curve> curves;

    ClipAnimation(String id, String name, Direction direction, float defaultDuration,
                  Map<Channel, Curve> curves, boolean reversed, int referenceFrames) {
        this.id = id;
        this.name = name;
        this.direction = direction;
        this.defaultDuration = defaultDuration;
        this.reversed = reversed;
        this.referenceFrames = referenceFrames;
        EnumMap<Channel, Curve> copy = new EnumMap<>(Channel.class);
        copy.putAll(curves);
        this.curves = Collections.unmodifiableMap(copy);
        this.activeChannels = copy.keySet().toArray(new Channel[0]);
        this.activeCurves = new Curve[activeChannels.length];
        for (int i = 0; i < activeChannels.length; i++) activeCurves[i] = copy.get(activeChannels[i]);
    }

    /** The time-reverse of {@code base}, sharing its curves, as a new animation. */
    static ClipAnimation mirror(ClipAnimation base, String id, String name, Direction direction, float defaultDuration) {
        return new ClipAnimation(id, name, direction, defaultDuration, base.curves, !base.reversed, base.referenceFrames);
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public Direction getDirection() { return direction; }
    /** Suggested duration in seconds (the editor's duration field default for this animation). */
    public float getDefaultDuration() { return defaultDuration; }
    /**
     * The file's "referenceFrames" (how many frames of the capture the animation was measured from,
     * 0 if the file didn't say). A hint for exporters that have to step through time in slices.
     */
    public int getReferenceFrames() { return referenceFrames; }
    /** True if p is flipped (1 - p) before sampling the curves (a "mirrorOf" animation). */
    public boolean isReversed() { return reversed; }
    /** The channels this animation drives (the rest stay neutral). */
    public Set<Channel> channels() { return curves.keySet(); }
    /** Raw curve of one channel (for exporters such as the FFmpeg generator), or null. */
    public Curve curveFor(Channel channel) { return curves.get(channel); }

    /**
     * Channel values at progress p. p < 0 means "not inside the animation window" and
     * returns {@link ClipAnimationFrame#NEUTRAL} without allocating; p > 1 is held at 1.
     */
    public ClipAnimationFrame evaluate(float p) {
        if (p < 0f || Float.isNaN(p)) return ClipAnimationFrame.NEUTRAL;
        double q = p > 1f ? 1.0 : p;
        if (reversed) q = 1.0 - q;
        float[] v = ClipAnimationFrame.neutralValues();
        for (int i = 0; i < activeChannels.length; i++) {
            v[activeChannels[i].ordinal()] = (float) activeCurves[i].at(q);
        }
        return new ClipAnimationFrame(v);
    }

    // ---- progress helpers --------------------------------------------------------------

    /**
     * Progress of an IN animation: elapsed seconds since the clip's first frame over the
     * animation's duration, or -1 outside [0, duration).
     */
    public static float progress(float elapsedSeconds, float durationSeconds) {
        if (durationSeconds <= 0f || elapsedSeconds < 0f || elapsedSeconds >= durationSeconds) return -1f;
        return elapsedSeconds / durationSeconds;
    }

    /**
     * Progress of an OUT animation: -1 before the window opens at (clipEnd - duration), then
     * rising from 0 to 1 at the clip's last frame, and HELD at 1 from the clip's end on.
     * The hold matters for transitions: the outgoing clip keeps being drawn past its nominal
     * end while the transition blends it away, and snapping back to neutral there would
     * make e.g. a faded-out clip pop back to full opacity.
     */
    public static float progressOut(float clipEndSeconds, float tSeconds, float durationSeconds) {
        if (durationSeconds <= 0f) return -1f;
        float elapsed = tSeconds - (clipEndSeconds - durationSeconds);
        if (elapsed < 0f) return -1f;
        return elapsed >= durationSeconds ? 1f : elapsed / durationSeconds;
    }

    /**
     * Shrinks {@code duration} so that it and the clip's other animation fit inside the clip
     * together: when duration + otherDuration exceeds clipDuration both are scaled by the same
     * factor (so an in and an out never overlap and a short clip still plays each one whole,
     * just faster). Returns duration unchanged when it already fits, 0 for no animation.
     * Pass otherDuration = 0 when the clip has no (usable) other animation.
     */
    public static float fitDuration(float duration, float otherDuration, float clipDuration) {
        if (!(duration > 0f)) return 0f;
        float other = otherDuration > 0f ? otherDuration : 0f;
        float total = duration + other;
        if (!(clipDuration > 0f) || total <= clipDuration) return duration;
        return duration * clipDuration / total;
    }
}
