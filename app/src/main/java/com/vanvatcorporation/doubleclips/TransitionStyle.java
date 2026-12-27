package com.vanvatcorporation.doubleclips;

import java.util.Collections;
import java.util.Map;
/**
 * One data-driven transition style (a file in {@code animations/transitions/<id>.json}), loaded by
 * {@link TransitionStyleLoader}. Immutable. Plain Java (no Android classes) so the desktop port can use it as-is.
 *
 * Four modes ({@link #getMode()}, the file's "mode"), the same as iOS:
 * <ul>
 * <li>{@code cut} (default): exactly one of the two pictures is drawn at any moment, each through the normal clip
 *     pipeline with its side's channels applied on top of the clip's own properties and its In / Out animation. Over
 *     the whole transition window (progress p = 0..1) clip A is drawn while p &lt; {@link #getCut()} with
 *     {@link #getFrom()}'s look, and clip B from p &gt;= cut with {@link #getTo()}'s look.</li>
 * <li>{@code layers}: BOTH pictures are drawn for the whole window, B over A (A over B with "top": "from"), each with its side's look (slides, cross
 *     fades); the cut point is ignored.</li>
 * <li>{@code mask}: both are drawn and B is revealed through {@link #getMask()} (wipes, circles, slices, dissolve...).
 *     A side the file leaves out is drawn as it is.</li>
 * <li>{@code crop}: ONE picture, A before the cut and B after it, is seen through {@link #getMask()} on black (a shape
 *     that shrinks to nothing, then grows again: circle crop, rect crop). A side the file leaves out is drawn as it is.</li>
 * </ul>
 * A data-only model: nothing here draws; the renderers decide per mode what they can draw.
 */
public final class TransitionStyle {

    private final String id;
    private final String name;
    /** What it is called in other languages (StyleNames); set by the loader. */
    Map<String, String> names = Collections.emptyMap();
    private final String description;
    private final String author;
    private final float defaultDuration;
    private final double cut;
    private final ClipAnimation from;
    private final ClipAnimation to;
    private final Mode mode;
    private final EffectFilterOps.Filter mask;
    private final boolean fromOnTop;

    /** How the two pictures of a transition window are combined. */
    public enum Mode {
        CUT("cut"), LAYERS("layers"), MASK("mask"),
        /** One picture (A before the cut, B after) seen through the mask's shape, the rest black: circle / rect crop. */
        CROP("crop");

        public final String json;

        Mode(String json) { this.json = json; }

        static Mode fromJson(String s) {
            for (Mode m : values()) if (m.json.equals(s)) return m;
            return null;
        }
    }

    TransitionStyle(String id, String name, String description, String author, float defaultDuration,
                    double cut, ClipAnimation from, ClipAnimation to) {
        this(id, name, description, author, defaultDuration, cut, from, to, Mode.CUT, null, false);
    }

    TransitionStyle(String id, String name, String description, String author, float defaultDuration,
                    double cut, ClipAnimation from, ClipAnimation to, Mode mode, EffectFilterOps.Filter mask, boolean fromOnTop) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.author = author;
        this.defaultDuration = defaultDuration;
        this.cut = cut;
        this.from = from;
        this.to = to;
        this.mode = mode;
        this.mask = mask;
        this.fromOnTop = fromOnTop;
    }

    /** The style key a transition stores in its effect (lower case, [a-z0-9_-]). */
    public String getId() { return id; }
    /** In the app's language when its file has it. */
    public String getName() { return StyleNames.pick(names, name); }
    /** May be null. */
    public String getDescription() { return description; }
    /** May be null. */
    public String getAuthor() { return author; }
    /** Suggested duration in seconds. */
    public float getDefaultDuration() { return defaultDuration; }
    /** Window progress at which the picture switches from A to B (0.05 .. 0.95). */
    public double getCut() { return cut; }
    /** The look of A, evaluated over the WHOLE window. */
    public ClipAnimation getFrom() { return from; }
    /** The look of B, evaluated over the WHOLE window. */
    public ClipAnimation getTo() { return to; }

    /** How the two pictures are combined (default {@link Mode#CUT}). */
    public Mode getMode() { return mode; }
    public boolean isLayers() { return mode == Mode.LAYERS; }
    /** mode layers: A lies over B (A leaves and uncovers B) instead of B over A. */
    public boolean isFromOnTop() { return fromOnTop; }
    public boolean isMask() { return mode == Mode.MASK; }
    /** mode crop: ONE picture (A before {@link #getCut()}, B after) is drawn through {@link #getMask()} on black. */
    public boolean isCrop() { return mode == Mode.CROP; }
    /** The modes that carry a {@link #getMask()} (mask and crop); their sides are optional. */
    public boolean usesMask() { return mode == Mode.MASK || mode == Mode.CROP; }
    /** The mask that reveals B over A (mode mask only), else null. */
    public EffectFilterOps.Filter getMask() { return mask; }

    /** Where a picker's still picture is taken: a hard cut just before it (at the cut it is often all black or white), else with both pictures showing. */
    public float stillProgress() {
        return mode == Mode.CUT || mode == Mode.CROP ? (float) cut * 0.72f : mode == Mode.LAYERS ? 0.4f : 0.5f;
    }

    /** True while clip A is the picture drawn at window progress p (cut mode; the other modes draw both). */
    public boolean showsFrom(float p) { return p < cut; }

    /** The channel values of whichever side is drawn at window progress p. */
    public ClipAnimationFrame frameAt(float p) { return (showsFrom(p) ? from : to).evaluate(p); }
}
