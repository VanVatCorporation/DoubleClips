package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Platform-agnostic half of the OpenGL export pipeline — mirrors FFmpegEdit's
 * role: walks Timeline/Track/Clip and produces platform-neutral output
 * (transform matrices + per-clip draw info) that OpenGLEditNative (Android
 * today, a JavaFX/LWJGL equivalent later) executes with its own GL bindings.
 *
 * No android.* imports on purpose — same discipline FFmpegEdit already follows
 * despite referencing EditingActivity.Clip/Track/Timeline (see PLAN.md notes
 * on FFmpegEdit/FFmpegEditNative split).
 *
 * SCOPE (matches PLAN.md step 4): position/scale/rotation/opacity compositing
 * across multiple tracks/clips, matched pixel-for-pixel against FFmpegEdit's
 * scale->rotate->overlay filter chain (see FFmpegEdit.java:412-426). Color
 * grading (hue/saturation/brightness/temperature), effects (FXCommandEmitter),
 * and transitions are NOT here yet — steps 5 and 7. Only ClipType.VIDEO is
 * composited for now; other clip types are skipped (logged by the
 * caller, not here, since this class has no logging dependency either).
 */
public class OpenGLEdit {

    // ---- Capability flags -------------------------------------------------------
    // The single source of truth for what this renderer can't do yet. The export
    // screen asks getUnsupportedFeatures() and warns from that list, so when a
    // feature is implemented, flip its flag to true and the warning (and the
    // "use OpenGL anyway" choice) stops applying to it automatically - no UI
    // change needed. Anything unsupported is currently skipped/ignored by the
    // compositor rather than approximated.
    // Transitions supported so far - a real per-pixel crossfade/wipe/slide,
    // matching FFmpeg's xfade of the same name, via a two-pass FBO pipeline
    // (each clip rendered to its own full-canvas offscreen texture first, then
    // blended - see OpenGLEditNative.exportTimeline). Only EFFECT_TEMPLATE
    // styles in this set are honored; anything else (radial, circleopen,
    // pixelize, slices, fadeblack/white, distance, diag*, reveal*, custom_*)
    // is flagged as unsupported by getUnsupportedFeatures below rather than
    // silently approximated or ignored. Keys must match FXCommandEmitter.FXRegistry.
    public static final Set<String> SUPPORTED_TRANSITION_STYLES = new java.util.HashSet<>(java.util.Arrays.asList(
            "fade", "dissolve", "wipeleft", "wiperight", "slideleft", "slideright", "slideup", "slidedown"
    ));
    /**
     * The transition ids the OpenGL export draws: the built-in shader styles plus every data-driven style (the
     * bundled iOS files re-create the xfade names fade, wipeleft, circleopen... as {@code layers} / {@code mask}
     * styles, and for those ids OpenGL uses the file, see {@link #computeFrameForTimestamp}). For the picker's badges.
     */
    public static Set<String> glTransitionStyles() {
        Set<String> all = new java.util.HashSet<>(SUPPORTED_TRANSITION_STYLES);
        if (SUPPORTS_DATA_DRIVEN_TRANSITIONS) for (TransitionStyle s : TransitionStyleLoader.list()) all.add(s.getId());
        return all;
    }
    public static final boolean SUPPORTS_TRANSITIONS = true;
    /**
     * Data-driven transition styles ({@link TransitionStyleLoader}): mode cut draws ONE picture (A before the style's
     * cut, B after), mode layers draws both (B over A) and mode mask reveals B through the style's mask shape
     * ({@link TransitionMaskRenderer}); each side's channels are merged into that clip's own animation frame, in all
     * three timing modes (see {@link TransitionTiming}). False would make the export screen warn about them.
     */
    public static final boolean SUPPORTS_DATA_DRIVEN_TRANSITIONS = true;
    /**
     * Effect clips (adjustment layers, {@link EffectLayerRenderer}): the filter ops of an effect style's
     * {@code filters} list that the GPU draws. A style whose list names an op outside this set still runs its channels
     * and the ops it does know, but the export screen warns about it (see getUnsupportedFeatures). Channel-only styles
     * (shakes, pulses, fades, spin, push...) are always fully drawn. Every op the loader knows is drawn since E2b.
     */
    public static final Set<String> SUPPORTED_EFFECT_OPS = new java.util.HashSet<>(java.util.Arrays.asList(
            "blur", "colorControls", "photoEffect", "sepia", "vignette", "bloom", "pixellate", "dotScreen",
            "kaleidoscope", "twirl", "bump", "rgbShift", "tearSlices", "crossProcess", "vhs", "tile_grid"
    ));
    public static final boolean SUPPORTS_REVERSE = true;
    public static final boolean SUPPORTS_KEYFRAMES = true;
    public static final boolean SUPPORTS_IMAGES = true;

    /**
     * Human-readable list of timeline features this renderer will NOT reproduce
     * yet (empty = the OpenGL export will match the FFmpeg one for this project,
     * as far as this class covers). AUDIO clips are fine: audio is always mixed
     * by FFmpeg, see PLAN.md.
     */
    public static List<String> getUnsupportedFeatures(EditingActivity.Timeline timeline) {
        java.util.LinkedHashSet<String> found = new java.util.LinkedHashSet<>();
        if (timeline == null || timeline.tracks == null) return new ArrayList<>(found);

        for (EditingActivity.Track track : timeline.tracks) {
            if (track == null || track.clips == null) continue;
            for (EditingActivity.Clip clip : track.clips) {
                if (clip == null) continue;
                switch (clip.type) {
                    case IMAGE:
                        if (!SUPPORTS_IMAGES) found.add("Image clips");
                        break;
                    case EFFECT: {
                        String problem = effectProblem(clip);
                        if (problem != null) found.add(problem);
                        break;
                    }
                    case SCENE_3D:
                        found.add("3D scene clips");
                        break;
                    case TRANSITION:
                        found.add("Transition clips");
                        break;
                    default: // VIDEO, AUDIO
                        break;
                }
                if (clip.isEndTransitionEnabled() && clip.endTransition != null
                        && clip.endTransition.effect != null && !"none".equals(clip.endTransition.effect.style)) {
                    if (TransitionStyleLoader.isDataDriven(clip.endTransition.effect.style)) {
                        // Data-driven styles are drawn in every timing mode.
                        if (!SUPPORTS_DATA_DRIVEN_TRANSITIONS) {
                            found.add("The '" + TransitionStyleLoader.get(clip.endTransition.effect.style).getName() + "' transition style (not drawn by the OpenGL export yet)");
                        }
                    } else if (!SUPPORTED_TRANSITION_STYLES.contains(clip.endTransition.effect.style)) {
                        found.add("Transitions using the '" + clip.endTransition.effect.style + "' effect");
                    }
                }
                if (!SUPPORTS_REVERSE && clip.isReverse()) found.add("Reversed clips");
                if (!SUPPORTS_KEYFRAMES && clip.hasAnimatedProperties()) found.add("Keyframe animations");
                if (clip.clipEffect != null && clip.clipEffect.style != null) {
                    if (clip.type == EditingActivity.ClipType.AUDIO || clip.type == EditingActivity.ClipType.EFFECT) {
                        found.add("Clip effects on " + clip.type.name().toLowerCase() + " clips (not drawn)");
                    } else {
                        String problem = effectProblem(clip.clipEffect);
                        if (problem != null) found.add(problem);
                    }
                }
            }
        }
        return new ArrayList<>(found);
    }

    /** Why the OpenGL engine can't draw this effect clip completely, or null when it can (unknown style: nothing is drawn anywhere). */
    private static String effectProblem(EditingActivity.Clip clip) {
        return effectProblem(clip.effect);
    }

    private static String effectProblem(EditingActivity.EffectTemplate effect) {
        if (effect == null || effect.style == null) return null;
        EffectStyle style = EffectStyleLoader.get(EffectStyleLoader.canonical(effect.style));
        if (style == null) return "The '" + effect.style + "' effect (not known to this version, it is left out)";
        for (EffectFilterOps.Filter filter : style.getFilters()) {
            if (!SUPPORTED_EFFECT_OPS.contains(filter.getOp())) {
                return "The '" + style.getName() + "' effect (its " + filter.getOp() + " filter is not drawn by the OpenGL export yet)";
            }
        }
        return null;
    }

    /**
     * Sizes a TEXT clip's rasterised text in canvas pixels ({width, height}, or null = nothing to
     * draw). Injected by the platform (Android: TextRasterizer::measure) so this class stays free of
     * android.graphics; with none set, text clips simply aren't drawn.
     */
    public interface TextMeasurer {
        int[] measure(EditingActivity.Clip clip);
    }

    public static volatile TextMeasurer textMeasurer;

    /** One animatable piece of a text block (a character, word or line), in block pixels. */
    public static final class TextUnit {
        /** The text this unit draws (also the key of its texture). */
        public final String text;
        /** Top-left and size of the unit's own (padded) bitmap inside the text block. */
        public final float x, y, w, h;

        public TextUnit(String text, float x, float y, float w, float h) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }
    }

    /** Splits a TEXT clip into units for {@code mode} (CHARACTER / WORD / LINE). Injected by the platform, like {@link TextMeasurer}. */
    public interface TextUnitProvider {
        List<TextUnit> units(EditingActivity.Clip clip, String mode);
    }

    public static volatile TextUnitProvider textUnitProvider;

    /**
     * Whole-picture effects of one frame (the transition-style channels that are not per-pixel colour). Everything is in
     * canvas texture space: u to the right, v UP (the offscreen layers are rendered with the canvas top at v = 1).
     */
    public static final class PostFx {
        /** Brightness multiplier (1 = none). */
        public final float exposure;
        /** Red colour cast 0..1 (lifts red, cuts green / blue) and wash-out toward white 0..1 (iOS ClipCompositor.colorAdjusted). */
        public final float redTint, whiteMix;
        /** Half-length of the motion-blur streak as (du, dv); (0,0) = none. Already includes the canvas aspect ratio. */
        public final float streakU, streakV;
        /** Streak LENGTH as a fraction of the canvas width (to pick the tap count). */
        public final float streakLengthFraction;
        /** Where the picture moves to: +u right, +v up, in canvas fractions. */
        public final float slideU, slideV;
        /** Horizontal squeeze (1 = none) toward the anchor (0 = left edge of the picture's box, 1 = right edge). */
        public final float squeezeX, squeezeAnchor;
        /** The picture's edge pixels cover the whole canvas. */
        public final boolean edgeFill;
        /** The picture's own bounding box on the canvas (minU, minV, maxU, maxV): what edge fill extends from. */
        public final float boxMinU, boxMinV, boxMaxU, boxMaxV;
        /** Pixelate: the square block's size in canvas u / v (0 = none); the grid starts at the picture's box corner (boxMinU, boxMinV). */
        public final float pixelU, pixelV;
        /** The shape stage's numbers ({@link ShapeFx#pack}: reveals, 3D turn, twirl, split...), or null when it has nothing to do. */
        public final float[] shape;

        PostFx(float exposure, float redTint, float whiteMix, float streakU, float streakV, float streakLengthFraction,
               float slideU, float slideV, float squeezeX, float squeezeAnchor, boolean edgeFill,
               float boxMinU, float boxMinV, float boxMaxU, float boxMaxV, float pixelU, float pixelV, float[] shape) {
            this.shape = shape;
            this.pixelU = pixelU;
            this.pixelV = pixelV;
            this.exposure = exposure;
            this.redTint = redTint;
            this.whiteMix = whiteMix;
            this.streakU = streakU;
            this.streakV = streakV;
            this.streakLengthFraction = streakLengthFraction;
            this.slideU = slideU;
            this.slideV = slideV;
            this.squeezeX = squeezeX;
            this.squeezeAnchor = squeezeAnchor;
            this.edgeFill = edgeFill;
            this.boxMinU = boxMinU;
            this.boxMinV = boxMinV;
            this.boxMaxU = boxMaxU;
            this.boxMaxV = boxMaxV;
        }

        /** The post effects of this frame's animation values, or null when there is nothing to do. */
        static PostFx from(ClipAnimationFrame anim, float[] mvp, int canvasWidth, int canvasHeight) {
            return from(anim, mvp, canvasWidth, canvasHeight, false);
        }

        /** @param opaque a whole frame (an effect's look): what a shape uncovers is black, not transparent */
        static PostFx from(ClipAnimationFrame anim, float[] mvp, int canvasWidth, int canvasHeight, boolean opaque) {
            float exposure = anim.exposure();
            float motion = anim.motionBlurWidthFraction();
            float slideU = anim.edgeSlideFraction();
            float slideV = -anim.edgeSlideYFraction(); // +Y is down on the canvas, v points up
            float squeeze = anim.squeezeX();
            boolean fill = anim.edgeFill();
            boolean hasExposure = Math.abs(exposure - 1f) > 0.001f;
            boolean hasStreak = motion > 0.0005f;
            boolean hasSlide = Math.abs(slideU) > 1e-5f || Math.abs(slideV) > 1e-5f;
            boolean hasSqueeze = Math.abs(squeeze - 1f) > 0.002f;
            float redTint = anim.redTint(), whiteMix = anim.whiteMix();
            boolean hasTint = redTint > 0.001f || whiteMix > 0.001f;
            // Pixelate (iOS only until now): blocks a fraction of the canvas WIDTH wide; iOS skips anything under 1.5 px.
            float pixelFraction = anim.pixelateWidthFraction();
            boolean hasPixel = pixelFraction * canvasWidth > 1.5f;
            if (!hasExposure && !hasStreak && !hasSlide && !hasSqueeze && !fill && !hasTint && !hasPixel && !ShapeFx.isActive(anim)) return null;

            // The picture's bounding box: where the quad's corners land (mvp maps the unit quad to NDC; NDC +1 = canvas top = v 1).
            float minU = Float.MAX_VALUE, minV = Float.MAX_VALUE, maxU = -Float.MAX_VALUE, maxV = -Float.MAX_VALUE;
            for (int i = 0; i < 4; i++) {
                float qx = (i & 1) == 0 ? -1f : 1f;
                float qy = (i & 2) == 0 ? -1f : 1f;
                float w = Math.max(1e-3f, mvp[3] * qx + mvp[7] * qy + mvp[15]);   // 1 without a perspective
                float nx = (mvp[0] * qx + mvp[4] * qy + mvp[12]) / w;
                float ny = (mvp[1] * qx + mvp[5] * qy + mvp[13]) / w;
                float u = (nx + 1f) * 0.5f, v = (ny + 1f) * 0.5f;
                minU = Math.min(minU, u);
                maxU = Math.max(maxU, u);
                minV = Math.min(minV, v);
                maxV = Math.max(maxV, v);
            }

            // Streak: half-length is half of motionBlur (iOS MOTION_BLUR_RADIUS_FACTOR), as a fraction of the canvas WIDTH,
            // along blurAngle (0 = horizontal, counter-clockwise); a y step of the same pixel length is aspect times bigger in v.
            double angle = Math.toRadians(anim.blurAngleDegrees());
            float half = motion * 0.5f;
            float aspect = canvasHeight > 0 ? canvasWidth / (float) canvasHeight : 1f;
            float streakU = hasStreak ? (float) Math.cos(angle) * half : 0f;
            float streakV = hasStreak ? (float) Math.sin(angle) * half * aspect : 0f;
            // The shape stage works in the picture's own box; with edge fill the picture IS the whole canvas.
            float[] shape = fill ? ShapeFx.pack(anim, 0f, 0f, 1f, 1f, canvasWidth, canvasHeight, opaque)
                    : ShapeFx.pack(anim, minU, minV, maxU, maxV, canvasWidth, canvasHeight, opaque);
            return new PostFx(exposure, redTint, whiteMix, streakU, streakV, hasStreak ? motion : 0f, slideU, slideV,
                    squeeze, anim.squeezeAnchor(), fill, minU, minV, maxU, maxV,
                    hasPixel ? pixelFraction : 0f, hasPixel ? pixelFraction * aspect : 0f, shape);
        }
    }

    /** One clip's contribution to a single output frame. */
    public static class DrawCommand {
        public final EditingActivity.Clip clip;
        /** The clip's blend mode as the shader's id ({@link ClipBlendMode#glId}); 0 = normal "over" (Desktop's DrawCommand.blendMode). */
        public int blendMode;
        /** Internal crop at this frame (keyframes read): zoom >= 1, pans -1 ... 1; see OpenGLEditNative.setCrop. */
        public float cropZoom = 1f, cropRatio = 1f, cropRot, cropPanX, cropPanY;
        /** The picture is cut to the frame of a template's clip ({@link FrameFill}); 1, 1 = it has the frame's shape. */
        public float[] frameFill = {1f, 1f};
        /** What of the clip's picture shows in its frame ({@link CropBox#window()}). */
        public float[] cropWindow() {
            return CropBox.of(FrameFill.pictureAspect(clip), 1, frameFill, cropZoom, cropRatio, cropRot, cropPanX, cropPanY).window();
        }
        /** The clip's colour grading at this frame, null = none. */
        public ColorGrade.Look grade;
        /** Where to seek/advance this clip's decoder to, in the clip's OWN source time. */
        public final float localSourceTimeSeconds;
        /** Column-major 4x4, ready for glUniformMatrix4fv(..., false, mvpMatrix, ...). */
        public final float[] mvpMatrix;
        public final float opacity;
        // Color grading, matching FFmpegEdit's hue=h=..:s=..:b=.. and
        // colortemperature=temperature=.. filters (FFmpegEdit.java:421-424).
        // Units match FFmpeg's own: hueDegrees is degrees, saturation/brightness
        // are the same multiplier/offset the hue filter takes, temperatureKelvin
        // is Kelvin (6500 = neutral/no change).
        public final float hueDegrees;
        public final float saturation;
        public final float brightness;
        public final float temperatureKelvin;
        /**
         * Gaussian blur SIGMA in output pixels for this frame, from an active
         * in-animation (see ClipAnimation / buildDrawCommand).
         * 0 means no blur — the caller should skip the extra blur passes
         * entirely rather than run a Gaussian blur shader with sigma 0.
         */
        public final float blurSigmaPixels;
        /**
         * "unfold" in-animation frame warp, relative to the clip's own box: top
         * edge width, bottom edge width, and overall height (anchored at the top
         * edge, widths about the vertical center line = top-center). All three 1 =
         * no warp (every frame outside an active unfold). Applied in the fragment shader.
         */
        public final float unfoldTopWidth;
        public final float unfoldBottomWidth;
        public final float unfoldHeight;
        /** Contrast multiplier about mid-grey from "unfold" (1 = none). Applied in the colour stage of the shader. */
        public final float contrast;
        /** TEXT only: when set, this command draws just this unit of the text (see TextUnit) instead of the whole block. */
        public final String textUnit;
        /**
         * Effects that need the finished picture as a canvas-sized layer (exposure, edge fill / slide, squeeze, motion
         * blur: the data-driven transition channels), or null for the overwhelming majority of frames. The caller draws
         * the command into an offscreen layer first, runs OpenGLEditNative.PostFxShader over it, then (when
         * blurSigmaPixels &gt; 0) the Gaussian blur, exactly like the in-animation blur path.
         */
        public PostFx post;
        /** The clip's mask for this frame (see ClipMaskFrame), or null. Not set on per-unit text commands: animated per-letter text ignores masks. */
        public ClipMaskFrame mask;
        /**
         * The clip's chroma keys (colours made transparent) at this frame, packed for the fragment shader, or null for the
         * overwhelming majority of clips. VIDEO and IMAGE clips only. Acts on the clip's own picture, before the grade and the mask.
         */
        public ChromaKey.Packed chromaKeys;
        /**
         * The clip's Motion settings (optical flow, motion blur) at this frame, the keyframed sliders already read, or null for
         * the overwhelming majority of clips. VIDEO clips only; the export's motion pass (OpticalFlowGl) acts on the decoded frames.
         */
        public ClipMotionFrame motion;

        public DrawCommand(EditingActivity.Clip clip, float localSourceTimeSeconds, float[] mvpMatrix, float opacity,
                            float hueDegrees, float saturation, float brightness, float temperatureKelvin, float blurSigmaPixels,
                            float unfoldTopWidth, float unfoldBottomWidth, float unfoldHeight, float contrast) {
            this(clip, localSourceTimeSeconds, mvpMatrix, opacity, hueDegrees, saturation, brightness, temperatureKelvin,
                    blurSigmaPixels, unfoldTopWidth, unfoldBottomWidth, unfoldHeight, contrast, null);
        }

        public DrawCommand(EditingActivity.Clip clip, float localSourceTimeSeconds, float[] mvpMatrix, float opacity,
                            float hueDegrees, float saturation, float brightness, float temperatureKelvin, float blurSigmaPixels,
                            float unfoldTopWidth, float unfoldBottomWidth, float unfoldHeight, float contrast, String textUnit) {
            this.textUnit = textUnit;
            this.clip = clip;
            this.localSourceTimeSeconds = localSourceTimeSeconds;
            this.mvpMatrix = mvpMatrix;
            this.opacity = opacity;
            this.hueDegrees = hueDegrees;
            this.saturation = saturation;
            this.brightness = brightness;
            this.temperatureKelvin = temperatureKelvin;
            this.blurSigmaPixels = blurSigmaPixels;
            this.unfoldTopWidth = unfoldTopWidth;
            this.unfoldBottomWidth = unfoldBottomWidth;
            this.unfoldHeight = unfoldHeight;
            this.contrast = contrast;
        }
    }

    /**
     * A transition window between two clips on the same track: clipA (ending)
     * and clipB (starting) each get their OWN complete DrawCommand — own
     * transform, own color grading, own local source time — because FFmpeg's
     * xfade blends two INDEPENDENTLY fully-rendered full-canvas layers, not two
     * raw textures at a shared position (see PLAN.md decisions log). style is
     * guaranteed to be a key in SUPPORTED_TRANSITION_STYLES (callers filter
     * unsupported ones out before this is created).
     */
    public static class TransitionCommand {
        /** Null only for a mask transition whose side could not be drawn (then that side is empty). */
        public final DrawCommand clipACommand;
        public final DrawCommand clipBCommand;
        public final String style;
        /** 0 at the start of the transition window, 1 at the end. */
        public final float progress;
        /** Set for a data-driven {@code mask} transition: B is revealed through this shape instead of a built-in blend style. */
        public final MaskSpec mask;
        /** The own effect (Clip.clipEffect) of each side, applied to that side's layer before the two are blended; null = none. */
        public EffectCommand clipAEffect, clipBEffect;

        /**
         * The blend mode the transition's result is drawn with: that of the clip which is more on screen (the outgoing one
         * before the middle of the window, the incoming one after), as on iOS and Desktop. 0 = normal.
         */
        public int blendMode() {
            DrawCommand c = progress < 0.5f ? clipACommand : clipBCommand;
            if (c == null) c = clipACommand != null ? clipACommand : clipBCommand;
            return c == null ? 0 : c.blendMode;
        }

        /** A data-driven mask transition (either command may be null). */
        public TransitionCommand(DrawCommand clipACommand, DrawCommand clipBCommand, MaskSpec mask, float progress) {
            this.clipACommand = clipACommand;
            this.clipBCommand = clipBCommand;
            this.style = "mask";
            this.progress = progress;
            this.mask = mask;
        }

        public TransitionCommand(DrawCommand clipACommand, DrawCommand clipBCommand, String style, float progress) {
            this.clipACommand = clipACommand;
            this.clipBCommand = clipBCommand;
            this.style = style;
            this.progress = progress;
            this.mask = null;
        }
    }

    /**
     * A transition mask at one moment (iOS ClipCompositor.transitionMask): white = B, black = A. {@code reveal} is how
     * much of B shows; the other values depend on the shape (see TransitionMaskRenderer for the geometry):
     * wipe angle / softness / normalized, circle cx / cy / softness / invert, noise softness / grain, slices angle /
     * count, clock start.
     */
    public static final class MaskSpec {
        public final String shape;
        public final float reveal, angleDegrees, softness, cx, cy, grain, count, startDegrees;
        public final boolean normalized, invert;
        /** Mode crop: one picture (A before {@link #cut}, B after) is seen through the shape on black, instead of B over A. */
        public final boolean crop;
        /** Window progress at which crop switches from A to B. */
        public final float cut;
        /** Window progress now (0..1): what {@link #cut} is compared with. */
        public final float progress;

        MaskSpec(EffectFilterOps.Filter mask, float p) {
            this(mask, p, false, 0.5f);
        }

        MaskSpec(EffectFilterOps.Filter mask, float p, boolean crop, float cut) {
            this.crop = crop;
            this.cut = cut;
            this.progress = p;
            shape = mask.getOp();
            reveal = (float) Math.min(Math.max(mask.raw("reveal", p), 0.0), 1.0);
            angleDegrees = (float) mask.raw("angle", p);
            softness = (float) mask.raw("softness", p);
            cx = (float) mask.raw("cx", p);
            cy = (float) mask.raw("cy", p);
            grain = (float) mask.raw("grain", p);
            count = (float) mask.raw("count", p);
            startDegrees = (float) mask.raw("start", p);
            normalized = mask.hasFlag("normalized");
            invert = mask.hasFlag("invert");
        }
    }

    /** One evaluated {@code filters} entry of an effect style at one moment: the op, its parameters already moved by the strength, and its options. */
    public static final class FilterStep {
        public final String op;
        /** {@code photoEffect}'s name ("noir", "chrome"...), else null. */
        public final String name;
        /** The op's {@code randomSign} flag (rgbShift). */
        public final boolean randomSign;
        /** Which 1/15 s slot of output time this is: the seed of the random patterns (see {@link #random}). */
        public final int step;
        private final java.util.Map<String, Double> values;

        FilterStep(String op, String name, boolean randomSign, int step, java.util.Map<String, Double> values) {
            this.step = step;
            this.op = op;
            this.name = name;
            this.randomSign = randomSign;
            this.values = values;
        }

        /** Deterministic pseudo-random 0..1 for this step (iOS EffectRenderer.random): the same frame always looks the same in preview, scrubbing and export. */
        public float random(double salt) { return OpenGLEdit.random(step, salt); }

        /** A parameter at this moment (0 for a name the op doesn't have). Distances are fractions of the canvas, see EffectLayerRenderer. */
        public float v(String param) {
            Double d = values.get(param);
            return d == null ? 0f : d.floatValue();
        }
    }

    /**
     * An effect clip (adjustment layer) for one frame: process the picture drawn so far (the layers before this one in
     * the list), then the layers after it are drawn on top of the result. Everything is already evaluated for this
     * moment, so the GL side only draws: {@link #look} (the style's channels: whole-picture transform and colour, then
     * the post pass and blur) and {@link #steps} (the style's filters, in order). Mirrors iOS EffectRenderer.apply.
     */
    public static final class EffectCommand {
        public final EditingActivity.Clip clip;
        public final EffectStyle style;
        /** The strength this frame (effect.params["intensity"]; 1 = the file's own look). */
        public final float strength;
        /** Seconds into the effect clip and the clip's length. */
        public final float elapsed, duration;
        /** Output time, the seed of the random patterns (they jump 15 times a second, like iOS). */
        public final float time;
        /** The style's channels at this moment, or null when it has none. */
        public final ClipAnimationFrame look;
        /** Whether the look needs the transform / colour pass (false when only exposure / blur / slide... are asked for). */
        public final boolean lookPass;
        /** Column-major, maps the canvas-sized quad to where the picture ends up (rotation / scale / offset about the canvas centre). */
        public final float[] lookMvp;
        /** Colour of the look pass (clip-shader units, see ImageTransformShader): hue degrees, saturation x, brightness, contrast x, kelvin, opacity. */
        public final float hue, saturation, brightness, contrast, temperatureKelvin, opacity;
        /** Exposure / tint / white / edge fill / slide / squeeze / motion blur of the look, or null. */
        public final PostFx post;
        /** Gaussian blur of the look as a fraction of the canvas WIDTH (0 = none). */
        public final float blurWidthFraction;
        public final List<FilterStep> steps;
        /** How much of the filter chain's result is blended over the picture before it (1 = all of it). */
        public final float mix;
        /** The effect clip's mask for this frame (box = the whole canvas): the effect shows only where the mask is, or null. */
        public ClipMaskFrame mask;

        EffectCommand(EditingActivity.Clip clip, EffectStyle style, float strength, float elapsed, float duration, float time,
                      ClipAnimationFrame look, boolean lookPass, float[] lookMvp, PostFx post, List<FilterStep> steps, float mix) {
            this.clip = clip;
            this.style = style;
            this.strength = strength;
            this.elapsed = elapsed;
            this.duration = duration;
            this.time = time;
            this.look = look;
            this.lookPass = lookPass;
            this.lookMvp = lookMvp;
            this.hue = look == null ? 0f : look.hueDegrees();
            this.saturation = look == null ? 1f : look.saturation();
            this.brightness = look == null ? 0f : look.brightness();
            this.contrast = look == null ? 1f : look.contrast();
            this.temperatureKelvin = 6500f + (look == null ? 0f : look.temperatureKelvin());
            this.opacity = look == null ? 1f : look.opacity();
            this.post = post;
            this.blurWidthFraction = look == null ? 0f : look.blurWidthFraction();
            this.steps = steps;
            this.mix = mix;
        }

        /** True when drawing it would change nothing (an effect whose look is neutral right now and that has no filters). */
        public boolean isNoOp() {
            return !lookPass && post == null && blurWidthFraction < 0.0005f && steps.isEmpty();
        }
    }

    /** One track's single frame layer: exactly one of simpleDraw / transition / effect is non-null. Order in the list returned by computeFrameForTimestamp is the actual draw order. */
    public static class FrameLayer {
        public final DrawCommand simpleDraw;
        public final TransitionCommand transition;
        /** An adjustment layer: filters everything drawn before it. */
        public final EffectCommand effect;
        /**
         * A clip's OWN effect (Clip.clipEffect), as a pair of markers around the layers that make up that clip (one layer, or
         * a text clip's units): from here until the matching {@link #endClipEffect} everything is drawn into a transparent layer
         * of its own, the effect then filters that layer alone, and the result goes onto the frame - the layers below stay untouched.
         */
        public final EffectCommand beginClipEffect;
        public final boolean endClipEffect;
        /** On a begin marker: the blend mode of the clip, applied when the finished layer goes onto the frame (0 = normal). */
        public final int groupBlendMode;
        private FrameLayer(DrawCommand simpleDraw, TransitionCommand transition, EffectCommand effect,
                           EffectCommand beginClipEffect, boolean endClipEffect, int groupBlendMode) {
            this.simpleDraw = simpleDraw;
            this.transition = transition;
            this.effect = effect;
            this.beginClipEffect = beginClipEffect;
            this.endClipEffect = endClipEffect;
            this.groupBlendMode = groupBlendMode;
        }
        static FrameLayer of(DrawCommand d) { return new FrameLayer(d, null, null, null, false, 0); }
        static FrameLayer of(TransitionCommand t) { return new FrameLayer(null, t, null, null, false, 0); }
        static FrameLayer of(EffectCommand e) { return new FrameLayer(null, null, e, null, false, 0); }
        static FrameLayer beginClipEffect(EffectCommand e, int blendMode) { return new FrameLayer(null, null, null, e, false, blendMode); }
        static FrameLayer endClipEffect() { return new FrameLayer(null, null, null, null, true, 0); }
    }

    /**
     * Computes what to draw for one output timestamp, one FrameLayer per track
     * that has anything active, in the EXACT order tracks were walked. This
     * matches FFmpegEdit's overlay chain (FFmpegEdit.java:107: tracks iterated
     * in list order, each overlaid on top of the accumulated base) — so the
     * caller (OpenGLEditNative) MUST draw this list front-to-back in order,
     * not group simple draws and transitions into separate batches, or track
     * stacking order breaks whenever a project mixes plain and transitioning
     * tracks.
     */
    public List<FrameLayer> computeFrameForTimestamp(EditingActivity.Timeline timeline, float outputTimeSeconds,
                                                        int canvasWidth, int canvasHeight, boolean stretchToFull) {
        List<FrameLayer> layers = new ArrayList<>();
        if (timeline == null || timeline.tracks == null) return layers;

        float[] projection = new float[16];
        // left=0,right=W,bottom=H,top=0: deliberately flips Y so pixel-space
        // Y-down (top-left origin, matching FFmpeg's overlay=X:Y convention)
        // lands correctly in NDC — top of canvas -> NDC +1, not -1.
        orthoM(projection, 0, canvasWidth, canvasHeight, 0, -1, 1);

        for (EditingActivity.Track track : timeline.tracks) {
            if (track == null || track.clips == null) continue;

            // Data-driven style in mode layers / mask (animations/transitions/*.json): BOTH pictures for the whole window.
            DataWindow both = findBothSidedWindow(track, outputTimeSeconds);
            if (both != null) {
                float p = both.window.progressAt(outputTimeSeconds);
                TransitionStyle style = both.style;
                // A mask style may leave a side out (that clip is then drawn as it is); a layers style always has both looks.
                ClipAnimationFrame fromLook = style.usesMask() && style.getFrom().channels().isEmpty() ? null : style.getFrom().evaluate(p);
                ClipAnimationFrame toLook = style.usesMask() && style.getTo().channels().isEmpty() ? null : style.getTo().evaluate(p);
                DrawCommand a = buildDrawCommand(both.clipA, outputTimeSeconds, canvasWidth, canvasHeight, stretchToFull, projection,
                        fromLook, both.window);
                DrawCommand b = buildDrawCommand(both.clipB, outputTimeSeconds, canvasWidth, canvasHeight, stretchToFull, projection,
                        toLook, null);
                if (a != null || b != null) {
                    if (style.usesMask()) {
                        TransitionCommand tc = new TransitionCommand(a, b, new MaskSpec(style.getMask(), p, style.isCrop(), (float) style.getCut()), p);
                        tc.clipAEffect = a == null ? null : ownEffectOf(both.clipA, outputTimeSeconds, canvasWidth, canvasHeight, projection);
                        tc.clipBEffect = b == null ? null : ownEffectOf(both.clipB, outputTimeSeconds, canvasWidth, canvasHeight, projection);
                        layers.add(FrameLayer.of(tc));
                    } else {
                        // B over A (or A over B, when the style says so), the style's looks (slides, cross fades) do the rest.
                        if (b != null && style.isFromOnTop()) addClipLayers(layers, both.clipB, java.util.Collections.singletonList(b), outputTimeSeconds, canvasWidth, canvasHeight, projection);
                        if (a != null) addClipLayers(layers, both.clipA, java.util.Collections.singletonList(a), outputTimeSeconds, canvasWidth, canvasHeight, projection);
                        if (b != null && !style.isFromOnTop()) addClipLayers(layers, both.clipB, java.util.Collections.singletonList(b), outputTimeSeconds, canvasWidth, canvasHeight, projection);
                    }
                    continue;
                }
                // Neither side is drawable: fall through to the normal handling.
            }

            // Data-driven style (animations/transitions/*.json): one picture, A or B, with the style's channels merged in.
            DataDrivenHit dataHit = findDataDrivenHit(track, outputTimeSeconds);
            if (dataHit != null) {
                DrawCommand cmd = buildDrawCommand(dataHit.clip, outputTimeSeconds, canvasWidth, canvasHeight, stretchToFull, projection,
                        dataHit.extra, dataHit.outWindow);
                if (cmd != null) {
                    addClipLayers(layers, dataHit.clip, java.util.Collections.singletonList(cmd), outputTimeSeconds, canvasWidth, canvasHeight, projection);
                    continue;
                }
                // Unsupported clip type on that side: fall through to the normal handling.
            }

            TransitionWindow window = findActiveTransition(track, outputTimeSeconds);
            if (window != null) {
                DrawCommand cmdA = buildDrawCommand(window.clipA, outputTimeSeconds, canvasWidth, canvasHeight, stretchToFull, projection);
                DrawCommand cmdB = buildDrawCommand(window.clipB, outputTimeSeconds, canvasWidth, canvasHeight, stretchToFull, projection);
                if (cmdA != null && cmdB != null) {
                    TransitionCommand tc = new TransitionCommand(cmdA, cmdB, window.style, window.progress);
                    tc.clipAEffect = ownEffectOf(window.clipA, outputTimeSeconds, canvasWidth, canvasHeight, projection);
                    tc.clipBEffect = ownEffectOf(window.clipB, outputTimeSeconds, canvasWidth, canvasHeight, projection);
                    layers.add(FrameLayer.of(tc));
                    continue;
                }
                // One side has an unsupported clip type (e.g. text/3D) - fall
                // through to normal single-clip handling below rather than
                // dropping the track entirely.
            }

            EditingActivity.Clip activeClip = findActiveClip(track, outputTimeSeconds);
            if (activeClip == null) continue;
            // An effect clip is an adjustment layer: it processes everything drawn on the tracks before it.
            if (activeClip.type == EditingActivity.ClipType.EFFECT) {
                EffectCommand effect = buildEffectCommand(activeClip, outputTimeSeconds, canvasWidth, canvasHeight, projection);
                if (effect != null && !effect.isNoOp()) layers.add(FrameLayer.of(effect));
                continue;
            }
            // Per-character / word / line text animation: one layer per unit, in reading order.
            List<DrawCommand> unitCommands = buildTextUnitCommands(activeClip, outputTimeSeconds, canvasWidth, canvasHeight, projection);
            if (unitCommands != null) {
                addClipLayers(layers, activeClip, unitCommands, outputTimeSeconds, canvasWidth, canvasHeight, projection);
                continue;
            }
            // A clip that ends in a data-driven transition runs its out animation over the transition's window.
            DrawCommand cmd = buildDrawCommand(activeClip, outputTimeSeconds, canvasWidth, canvasHeight, stretchToFull, projection,
                    null, outgoingWindowOf(track, activeClip));
            if (cmd != null) {
                addClipLayers(layers, activeClip, java.util.Collections.singletonList(cmd), outputTimeSeconds, canvasWidth, canvasHeight, projection);
            }
        }

        return layers;
    }

    /** The clip's own effect (Clip.clipEffect) as a command for this frame, or null when it has none, it is outside its window, or it changes nothing. */
    private EffectCommand ownEffectOf(EditingActivity.Clip clip, float outputTimeSeconds, int canvasWidth, int canvasHeight, float[] projection) {
        if (clip == null || clip.clipEffect == null) return null;
        EffectCommand own = buildEffectCommand(clip, clip.clipEffect, false, outputTimeSeconds, canvasWidth, canvasHeight, projection);
        return own != null && !own.isNoOp() ? own : null;
    }

    /**
     * Adds one clip's draw commands (one, or a text clip's units) as layers; when the clip has an effect of its own that shows
     * now, they sit between begin / end markers so the engine draws them into a layer the effect then filters alone.
     */
    private void addClipLayers(List<FrameLayer> layers, EditingActivity.Clip clip, List<DrawCommand> commands, float outputTimeSeconds,
                               int canvasWidth, int canvasHeight, float[] projection) {
        EffectCommand own = ownEffectOf(clip, outputTimeSeconds, canvasWidth, canvasHeight, projection);
        if (own != null) layers.add(FrameLayer.beginClipEffect(own, ClipBlendMode.glId(clip.blendMode)));
        for (DrawCommand command : commands) layers.add(FrameLayer.of(command));
        if (own != null) layers.add(FrameLayer.endClipEffect());
    }

    /** An active built-in-style transition on this track at t, if any. */
    private static class TransitionWindow {
        final EditingActivity.Clip clipA, clipB;
        final String style;
        final float progress;
        TransitionWindow(EditingActivity.Clip clipA, EditingActivity.Clip clipB, String style, float progress) {
            this.clipA = clipA; this.clipB = clipB; this.style = style; this.progress = progress;
        }
    }

    /**
     * The built-in-style transition whose window is open at t, in any timing mode (TransitionTiming; TransitionClip.startTime is
     * only the knot's position), or null.
     */
    private TransitionWindow findActiveTransition(EditingActivity.Track track, float t) {
        for (int i = 0; i < track.clips.size() - 1; i++) {
            EditingActivity.Clip clipA = track.clips.get(i);
            TransitionTiming.Window window = builtInWindow(track, i);
            if (window != null && window.contains(t)) {
                return new TransitionWindow(clipA, track.clips.get(i + 1), clipA.endTransition.effect.style, window.progressAt(t));
            }
        }
        return null;
    }

    /** The window of the built-in-style transition after track.clips[i], or null (none, a data-driven style, or clips that don't touch). */
    private static TransitionTiming.Window builtInWindow(EditingActivity.Track track, int i) {
        if (i < 0 || i >= track.clips.size() - 1) return null;
        EditingActivity.Clip a = track.clips.get(i), b = track.clips.get(i + 1);
        if (a == null || b == null || !a.isEndTransitionEnabled() || a.endTransition == null) return null;
        EditingActivity.TransitionClip transition = a.endTransition;
        if (transition.effect == null || !SUPPORTED_TRANSITION_STYLES.contains(transition.effect.style)
                || "none".equals(transition.effect.style) || TransitionStyleLoader.get(transition.effect.style) != null) return null;
        if (!isPicture(a) || !isPicture(b)) return null;
        if (Math.abs(b.startTime - (a.startTime + a.duration)) > TransitionTiming.ADJACENT_TOLERANCE_SECONDS) return null;
        return transition.window(a.startTime, a.duration, b.duration);
    }

    // ---- clip in / out animations ---------------------------------------------------
    // Animations are data, not code: clip.inAnimation / clip.outAnimation .type is an id looked
    // up in ClipAnimationLoader (bundled assets/animations/*.json, see ClipAnimationAssets),
    // which gives back a ClipAnimation whose evaluate(p) returns every channel for this
    // frame. Plain Java, shared with the desktop port. This class only decides WHICH
    // progress p applies and how each channel combines with the clip's own properties
    // (see ClipAnimationFrame for the add / multiply / standalone rules).
    // The top-centre squish is applied in the fragment shader (OpenGLEditNative.UNFOLD_WARP_*)
    // as an inverse mapping with edge clamping, so the area the shrunken picture no
    // longer covers is filled with edge pixels rather than showing a gap.
    // An unknown type, or one of the wrong direction, animates nothing (the export reports
    // those up front - see OpenGLEditNative.prepareClipAnimations).

    /** The installed animation for one of a clip's two animation slots, or null (none / unknown / wrong direction). */
    private static ClipAnimation animationFor(EditingActivity.AnimationClip slot, ClipAnimation.Direction direction) {
        if (slot == null) return null;
        ClipAnimation def = ClipAnimationLoader.get(slot.type);
        return (def != null && def.getDirection() == direction) ? def : null;
    }

    /**
     * The clip's animation channel values at this output time (NEUTRAL when none is active).
     * The in window starts at the clip's first frame, the out window ends at its last; if the two
     * don't fit in the clip together both shrink proportionally, so they never overlap and at
     * most one is active at any time. The out animation is held at its end state past the clip's
     * nominal end (the outgoing clip of a transition keeps drawing there).
     */
    private ClipAnimationFrame animationFrame(EditingActivity.Clip clip, float outputTimeSeconds) {
        return animationFrame(clip, outputTimeSeconds, null);
    }

    /**
     * @param outWindow set while the clip is the outgoing side of a data-driven transition: its out animation then
     *                  runs over the transition's window (progress 0 at the window's start, 1 at its end) instead of
     *                  over its own last frames, like iOS. Without a transition (null) the rules above apply.
     */
    private ClipAnimationFrame animationFrame(EditingActivity.Clip clip, float outputTimeSeconds, TransitionTiming.Window outWindow) {
        ClipAnimationFrame own = inOutFrame(clip, outputTimeSeconds, outWindow);
        if (clip.velocityEffect == null || clip.type != EditingActivity.ClipType.VIDEO) return own;
        ClipTimeMap map = clip.timeMap();
        if (map.isIdentity()) return own;
        return own.merged(VelocityEffect.frame(clip.velocityEffect, map::speedAt, Math.max(0f, Math.min(clip.duration, outputTimeSeconds - clip.startTime))));
    }

    /** The clip's In / Out animation alone. */
    private ClipAnimationFrame inOutFrame(EditingActivity.Clip clip, float outputTimeSeconds, TransitionTiming.Window outWindow) {
        ClipAnimation inDef = animationFor(clip.inAnimation, ClipAnimation.Direction.IN);
        ClipAnimation outDef = ClipAnimation.outBeside(inDef, animationFor(clip.outAnimation, ClipAnimation.Direction.OUT));
        if (inDef == null && outDef == null) return ClipAnimationFrame.NEUTRAL;

        float inRaw = inDef != null ? ClipAnimation.inSeconds(inDef, clip.inAnimation.duration, clip.duration) : 0f;
        float outRaw = outDef != null ? clip.outAnimation.duration : 0f;
        if (inDef != null) {
            float inDur = ClipAnimation.fitDuration(inRaw, outRaw, clip.duration);
            // 0 at clip start -> 1 at animation end, -1 outside the window
            float p = ClipAnimation.progress(outputTimeSeconds - clip.startTime, inDur);
            if (inDef.spansClip() && outputTimeSeconds >= clip.startTime + clip.duration) p = 1f; // held through a transition, like an Out
            if (p >= 0f) return inDef.evaluate(p).scaledDeviation(AnimStrength.at(clip, true, outputTimeSeconds));
        }
        if (outDef != null) {
            float outDur, clipEnd;
            if (outWindow != null) {
                outDur = outWindow.duration();
                clipEnd = outWindow.end;
            } else {
                outDur = ClipAnimation.fitDuration(outRaw, inRaw, clip.duration);
                clipEnd = clip.startTime + clip.duration;
            }
            float p = ClipAnimation.progressOut(clipEnd, outputTimeSeconds, outDur);
            if (p >= 0f) return outDef.evaluate(p).scaledDeviation(AnimStrength.at(clip, false, outputTimeSeconds));
        }
        return ClipAnimationFrame.NEUTRAL;
    }

    private static TextMotion.Slot textSlot(EditingActivity.AnimationClip slot, ClipAnimation.Direction direction) {
        return slot == null ? null : TextMotion.Slot.of(slot.type, slot.duration, slot.strength, direction);
    }

    /** The text clip's own animation that plays at {@code t} (see {@link TextMotion}), or null. */
    private static TextMotion textMotionAt(EditingActivity.Clip clip, float t) {
        if (clip.type != EditingActivity.ClipType.TEXT
                || clip.textInAnimation == null && clip.textOutAnimation == null && clip.textLoopAnimation == null) return null;
        ClipAnimation inDef = animationFor(clip.inAnimation, ClipAnimation.Direction.IN);
        ClipAnimation outDef = ClipAnimation.outBeside(inDef, animationFor(clip.outAnimation, ClipAnimation.Direction.OUT));
        float inRaw = inDef != null && !inDef.spansClip() ? clip.inAnimation.duration : 0f, outRaw = outDef != null ? clip.outAnimation.duration : 0f;
        return TextMotion.at(t, clip.startTime, clip.duration, textSlot(clip.textInAnimation, ClipAnimation.Direction.IN),
                textSlot(clip.textOutAnimation, ClipAnimation.Direction.OUT), textSlot(clip.textLoopAnimation, ClipAnimation.Direction.LOOP),
                clip.startTime + ClipAnimation.fitDuration(inRaw, outRaw, clip.duration),
                clip.startTime + clip.duration - ClipAnimation.fitDuration(outRaw, inRaw, clip.duration));
    }

    /**
     * Per-unit text animation. When a TEXT clip's style animates per unit ("CHARACTER" / "WORD" / "LINE") and
     * its in or out animation window is open at t, returns one command per unit: the clip's own in / out
     * animation evaluated per unit, each starting a little after the previous one (stagger), the transform
     * applied about the unit's own centre on top of the clip's (keyframed) position, scale, rotation and pivot.
     * Returns null when the whole-block path should be used (not a text clip, no unit mode, outside the
     * animation windows - where every unit is neutral anyway - or no way to split the text).
     * The clip's own text animation (textMotionAt) comes first: split its way, while the clip's In / Out animation, if one plays too,
     * moves the whole block.
     * Same maths as buildClipMvp, so units sit exactly where the whole block would put them.
     */
    private List<DrawCommand> buildTextUnitCommands(EditingActivity.Clip clip, float t, int canvasWidth, int canvasHeight,
                                                    float[] projection) {
        if (clip.type != EditingActivity.ClipType.TEXT) return null;
        TextMotion motion = textMotionAt(clip, t);
        if (motion != null ? motion.unitMode() == null : clip.textStyle == null || !clip.textStyle.animatesPerUnit()) return null;
        TextUnitProvider provider = textUnitProvider;
        TextMeasurer measurer = textMeasurer;
        if (provider == null || measurer == null) return null;

        ClipAnimation inDef = animationFor(clip.inAnimation, ClipAnimation.Direction.IN);
        ClipAnimation outDef = ClipAnimation.outBeside(inDef, animationFor(clip.outAnimation, ClipAnimation.Direction.OUT));
        if (motion == null && inDef == null && outDef == null) return null;
        float inRaw = inDef != null ? ClipAnimation.inSeconds(inDef, clip.inAnimation.duration, clip.duration) : 0f;
        float outRaw = outDef != null ? clip.outAnimation.duration : 0f;
        float inDur = inDef != null ? ClipAnimation.fitDuration(inRaw, outRaw, clip.duration) : 0f;
        float outDur = outDef != null ? ClipAnimation.fitDuration(outRaw, inRaw, clip.duration) : 0f;
        float clipEnd = clip.startTime + clip.duration;
        boolean inOpen = inDef != null && inDur > 0f && t - clip.startTime >= 0f && t - clip.startTime < inDur;
        boolean outOpen = outDef != null && outDur > 0f && t >= clipEnd - outDur;
        if (motion == null && !inOpen && !outOpen) return null;

        int[] size = measurer.measure(clip);
        if (size == null) return null;
        List<TextUnit> units = provider.units(clip, motion != null ? motion.unitMode() : clip.textStyle.unitMode);
        if (units == null || units.isEmpty()) return null;
        int n = units.size();

        // Block transform: the same quantities buildClipMvp reads, with the clip-level animation left out (it is on the units,
        // or, under a text animation, on the block).
        ClipAnimationFrame block = motion != null ? animationFrame(clip, t) : ClipAnimationFrame.NEUTRAL;
        float textW = size[0], textH = size[1];
        float scaleX = readAtTime(clip, t, EditingActivity.VideoProperties.ValueType.ScaleX) * block.scale();
        float scaleY = readAtTime(clip, t, EditingActivity.VideoProperties.ValueType.ScaleY) * block.scale();
        float posX = readAtTime(clip, t, EditingActivity.VideoProperties.ValueType.PosX) + block.offsetX() * canvasWidth + (canvasWidth - textW) / 2f;
        float posY = readAtTime(clip, t, EditingActivity.VideoProperties.ValueType.PosY) + block.offsetY() * canvasHeight + (canvasHeight - textH) / 2f;
        float pivotX = readAtTime(clip, t, EditingActivity.VideoProperties.ValueType.PivotX);
        float pivotY = readAtTime(clip, t, EditingActivity.VideoProperties.ValueType.PivotY);
        float blockRot = readAtTime(clip, t, EditingActivity.VideoProperties.ValueType.RotInRadians) + (float) Math.toRadians(block.rotationDegrees());
        float cos = (float) Math.cos(blockRot), sin = (float) Math.sin(blockRot);
        float pivotCanvasX = posX + pivotX * textW;
        float pivotCanvasY = posY + pivotY * textH;

        // The perspective is the whole block's: each unit is placed as without it, then its canvas position goes through it.
        float[] unitProjection = projection, corners = perspectiveAt(clip, t);
        if (corners != null) {
            double[] flat = new double[8];
            for (int k = 0; k < 4; k++) {
                double bx = ((k == 1 || k == 2 ? 1 : 0) - pivotX) * textW * scaleX, by = ((k >= 2 ? 1 : 0) - pivotY) * textH * scaleY;
                flat[k * 2] = pivotCanvasX + bx * cos - by * sin;
                flat[k * 2 + 1] = pivotCanvasY + bx * sin + by * cos;
            }
            unitProjection = new float[16];
            multiplyMM(unitProjection, projection, Perspective.canvasMatrix(flat, corners));
        }

        float opacityBase = readAtTime(clip, t, EditingActivity.VideoProperties.ValueType.Opacity);
        float hueBase = readAtTime(clip, t, EditingActivity.VideoProperties.ValueType.Hue);
        float satBase = readAtTime(clip, t, EditingActivity.VideoProperties.ValueType.Saturation);
        float brightBase = readAtTime(clip, t, EditingActivity.VideoProperties.ValueType.Brightness);
        float tempBase = readAtTime(clip, t, EditingActivity.VideoProperties.ValueType.Temperature);

        float stagger = motion != null ? 0f : Math.max(0f, Math.min(0.95f, clip.textStyle.stagger)); // (a TextMotion has its own)
        int[] rank = unitRanks(n, motion != null ? motion.unitOrder() : clip.textStyle.order, clip);

        // A background box behind the text stays still while the units animate: it is drawn first, as one more "unit"
        // the size of the whole block with no animation, so it follows the clip's own position, scale and rotation.
        boolean hasBox = clip.textStyle != null && clip.textStyle.hasBackgroundBox();
        List<DrawCommand> out = new ArrayList<>(n + 1);
        for (int i = hasBox ? -1 : 0; i < n; i++) {
            boolean box = i < 0;
            TextUnit u = box ? new TextUnit(TextStyle.BOX_UNIT, 0f, 0f, textW, textH) : units.get(i);
            float frac = !box && n > 1 ? rank[i] / (float) (n - 1) : 0f;

            ClipAnimationFrame anim = ClipAnimationFrame.NEUTRAL;
            if (box) {
                // the box doesn't animate
            } else if (motion != null) {
                anim = motion.unit(frac);
            } else if (inOpen) {
                float window = inDur;
                float delay = stagger * window * frac;
                float length = Math.max(window * (1f - stagger), 1e-3f);
                float e = (t - clip.startTime) - delay;
                if (e < 0f) anim = inDef.evaluate(0f);                 // not started yet: held at the first frame
                else if (e < length) anim = inDef.evaluate(e / length);
                // else: finished, neutral
            } else {
                float window = outDur;
                float delay = stagger * window * frac;
                float length = Math.max(window * (1f - stagger), 1e-3f);
                float e = t - (clipEnd - window) - delay;
                if (e >= length) anim = outDef.evaluate(1f);           // finished: held at the last frame
                else if (e >= 0f) anim = outDef.evaluate(e / length);
                // else: not started, neutral
            }

            if (!box && motion == null) anim = anim.scaledDeviation(AnimStrength.at(clip, inOpen, t));
            // Its ghosts first (the same letter, a little earlier and fainter), then the letter itself on top.
            ClipAnimationFrame own = anim;
            for (int k = !box && motion != null ? motion.echoes() : 0; k >= 0; k--) {
                if (k > 0) {
                    anim = motion.echo(frac, k);
                    if (anim == own || anim.isNeutral() && own.isNeutral()) continue;
                } else anim = own;
                ClipAnimationFrame look = block.merged(anim); // colours and light of both; the moves are applied apart
                float ux = u.x + u.w / 2f, uy = u.y + u.h / 2f;
                float dx = (ux - pivotX * textW) * scaleX;
                float dy = (uy - pivotY * textH) * scaleY;
                float centerX = pivotCanvasX + dx * cos - dy * sin + anim.offsetX() * canvasWidth;
                float centerY = pivotCanvasY + dx * sin + dy * cos + anim.offsetY() * canvasHeight;
                float rot = blockRot + (float) Math.toRadians(anim.rotationDegrees());
                float c = (float) Math.cos(rot), s = (float) Math.sin(rot);
                // 3D turns: a unit is too small for the shape pass, so it is narrowed the way a turning card is seen.
                float halfW = u.w * scaleX * anim.scale() * unitNarrowing(anim.get(ClipAnimation.Channel.TURN_Y), anim.get(ClipAnimation.Channel.STRETCH_X)) / 2f;
                float halfH = u.h * scaleY * anim.scale() * unitNarrowing(anim.get(ClipAnimation.Channel.TURN_X), anim.get(ClipAnimation.Channel.STRETCH_Y)) / 2f;

                float[] model = new float[16];
                model[0] = halfW * c;   model[1] = halfW * s;   model[2] = 0; model[3] = 0;
                model[4] = -halfH * s;  model[5] = halfH * c;   model[6] = 0; model[7] = 0;
                model[8] = 0;           model[9] = 0;           model[10] = 1; model[11] = 0;
                model[12] = centerX;    model[13] = centerY;    model[14] = 0; model[15] = 1;
                float[] mvp = new float[16];
                multiplyMM(mvp, unitProjection, model);

                DrawCommand unitCommand = new DrawCommand(clip, 0f, mvp,
                        opacityBase * look.opacity() * (k > 0 ? motion.echoOpacity(k) : 1f),
                        hueBase + look.hueDegrees(),
                        satBase * look.saturation(),
                        brightBase + look.brightness(),
                        tempBase + look.temperatureKelvin(),
                        0f, // blur is not applied per unit
                        anim.warpTopWidth(), anim.warpBottomWidth(), anim.warpHeight(), look.contrast(),
                        u.text);
                unitCommand.blendMode = ClipBlendMode.glId(clip.blendMode);   // units never overlap: each blends on its own
                out.add(unitCommand);
            }
        }
        return out;
    }

    /** Width (or height) factor of one text unit for a 3D turn about its middle and a stretch. Same on every platform. */
    static float unitNarrowing(float turnDegrees, float stretch) {
        float f = (float) Math.cos(Math.toRadians(turnDegrees)) * stretch;
        return Math.abs(f) < 0.001f ? 0.001f : f;
    }

    /** rank[i] = when unit i starts, 0 = first. Deterministic: the same clip always shuffles the same way. */
    private static int[] unitRanks(int n, String order, EditingActivity.Clip clip) {
        int[] rank = new int[n];
        String o = order == null ? "FORWARD" : order;
        if (o.equals("REVERSE")) {
            for (int i = 0; i < n; i++) rank[i] = n - 1 - i;
        } else if (o.equals("CENTER_OUT")) {
            Integer[] idx = new Integer[n];
            for (int i = 0; i < n; i++) idx[i] = i;
            final float mid = (n - 1) / 2f;
            java.util.Arrays.sort(idx, (a, b) -> {
                int byDistance = Float.compare(Math.abs(a - mid), Math.abs(b - mid));
                return byDistance != 0 ? byDistance : Integer.compare(a, b);
            });
            for (int r = 0; r < n; r++) rank[idx[r]] = r;
        } else if (o.equals("RANDOM")) {
            // iOS's shuffle, bit for bit, so a project shuffles its letters the same way on every platform: FNV-1a of the
            // text's UTF-8 bytes -> SplitMix64 -> Fisher-Yates (iOS: TextUnitRenderer.ranks). Java's Random gave another order.
            String text = clip.textContent == null ? "" : clip.textContent;
            long hash = 0xcbf29ce484222325L;
            for (byte b : text.getBytes(java.nio.charset.StandardCharsets.UTF_8)) hash = (hash ^ (b & 0xFFL)) * 0x100000001b3L;
            long[] state = {hash * 31L + n};
            int[] shuffled = new int[n];
            for (int i = 0; i < n; i++) shuffled[i] = i;
            for (int i = n - 1; i > 0; i--) {
                state[0] += 0x9E3779B97F4A7C15L;
                long z = state[0];
                z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
                z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
                z = z ^ (z >>> 31);
                int j = (int) Long.remainderUnsigned(z, i + 1);
                int t = shuffled[i]; shuffled[i] = shuffled[j]; shuffled[j] = t;
            }
            for (int r = 0; r < n; r++) rank[shuffled[r]] = r;
        } else {
            for (int i = 0; i < n; i++) rank[i] = i;
        }
        return rank;
    }

    /**
     * Evaluates an effect clip at outputTimeSeconds (null: no effect object, or a style this build doesn't know, which
     * every platform leaves alone). Strength is the static {@code params["intensity"]}, or the keyframed value (K2).
     */
    private EffectCommand buildEffectCommand(EditingActivity.Clip clip, float outputTimeSeconds, int canvasWidth, int canvasHeight,
                                             float[] projection) {
        return buildEffectCommand(clip, clip.effect, true, outputTimeSeconds, canvasWidth, canvasHeight, projection);
    }

    /**
     * @param adjustmentLayer true for an EFFECT clip (its keyframed strength and its mask count); false for a clip's own
     *                        effect (Clip.clipEffect): the clip's mask is already applied when the clip itself is drawn, and
     *                        the Strength keyframes belong to effect clips.
     */
    private EffectCommand buildEffectCommand(EditingActivity.Clip clip, EditingActivity.EffectTemplate template, boolean adjustmentLayer,
                                             float outputTimeSeconds, int canvasWidth, int canvasHeight, float[] projection) {
        if (template == null || template.style == null) return null;
        EffectStyle style = EffectStyleLoader.get(EffectStyleLoader.canonical(template.style));
        if (style == null) return null;

        float strength = 1f;
        if (template.params != null && template.params.get("intensity") instanceof Number) {
            strength = ((Number) template.params.get("intensity")).floatValue();
        }
        // Keyframed strength (K2): when some keyframe holds it, it is read per frame like any other animated property.
        // (An effect clip's strength, or the strength of a clip's own effect: the same keyframe channel, a clip never has both.)
        if (clip.keyframes != null && clip.keyframes.isAnimated(EditingActivity.VideoProperties.ValueType.Strength)) {
            strength = clip.keyframes.getValueAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.Strength);
        }
        strength = Math.max(strength, 0f);
        float elapsed, duration;
        if (adjustmentLayer) {
            elapsed = Math.max(outputTimeSeconds - clip.startTime, 0f);
            duration = clip.duration;
        } else {
            // A clip's own effect has a window inside the clip: template.offset seconds after the clip's start, template.duration
            // long (<= 0 = until the clip's end, whatever its length becomes). Time-based looks run from the window's start.
            float offset = (float) Math.max(template.offset, 0.0);
            float room = Math.max(clip.duration - offset, 0f);
            float length = template.duration > 0.0 ? (float) Math.min(template.duration, room) : room;
            float local = outputTimeSeconds - clip.startTime - offset;
            if (length <= 0f || local < 0f || local >= length) return null; // not showing right now
            elapsed = local;
            duration = length;
        }

        ClipAnimationFrame look = style.hasChannels() ? style.frameAt(elapsed, duration, strength) : null;
        float[] mvp = null;
        PostFx post = null;
        boolean lookPass = false;
        if (look != null) {
            mvp = effectLookMvp(look, projection, canvasWidth, canvasHeight);
            post = PostFx.from(look, mvp, canvasWidth, canvasHeight, true);
            lookPass = Math.abs(look.scale() - 1f) > 1e-4f || Math.abs(look.rotationDegrees()) > 1e-3f
                    || Math.abs(look.offsetX()) > 1e-5f || Math.abs(look.offsetY()) > 1e-5f
                    || Math.abs(look.hueDegrees()) > 1e-3f || Math.abs(look.saturation() - 1f) > 1e-4f
                    || Math.abs(look.brightness()) > 1e-4f || Math.abs(look.contrast() - 1f) > 1e-4f
                    || Math.abs(look.temperatureKelvin()) > 0.5f || look.opacity() < 0.9999f;
            // (The clip-only "warp" channels have no meaning for a whole picture and no bundled effect uses them.)
        }

        List<FilterStep> steps = new ArrayList<>();
        int randomStep = (int) Math.floor(Math.max(outputTimeSeconds, 0f) * 15.0); // random patterns jump 15 times a second
        for (EffectFilterOps.Filter filter : style.getFilters()) {
            if (!SUPPORTED_EFFECT_OPS.contains(filter.getOp())) continue;
            java.util.Map<String, Double> values = new java.util.HashMap<>();
            for (EffectFilterOps.Param param : filter.getSpec().params) {
                values.put(param.name, style.filterValue(filter, param.name, elapsed, duration, strength));
            }
            steps.add(new FilterStep(filter.getOp(), filter.getString("name"), filter.hasFlag("randomSign"), randomStep, values));
        }
        EffectCommand command = new EffectCommand(clip, style, strength, elapsed, duration, outputTimeSeconds, look, lookPass, mvp, post,
                steps, style.filterMix(strength));
        if (adjustmentLayer) command.mask = maskFrameOf(clip, outputTimeSeconds, canvasWidth, canvasHeight);
        return command;
    }

    /** iOS EffectRenderer.random: a hash of (step, salt) in 0..1. */
    public static float random(int step, double salt) {
        double x = Math.sin(step * 12.9898 + salt * 78.233) * 43758.5453;
        return (float) (x - Math.floor(x));
    }

    /**
     * Where the canvas-sized picture goes under an effect's look: scale and rotation about the CANVAS CENTRE, then the
     * offset (fractions of the canvas, + = right / down). Same conventions as buildClipMvp, so a look moves a picture
     * exactly like the same channels move a clip.
     */
    private static float[] effectLookMvp(ClipAnimationFrame look, float[] projection, int canvasWidth, int canvasHeight) {
        float scale = look.scale();
        float rot = (float) Math.toRadians(look.rotationDegrees());
        float cos = (float) Math.cos(rot), sin = (float) Math.sin(rot);
        float halfW = canvasWidth * scale / 2f, halfH = canvasHeight * scale / 2f;
        float[] model = new float[16];
        model[0] = halfW * cos;   model[1] = halfW * sin;
        model[4] = -halfH * sin;  model[5] = halfH * cos;
        model[10] = 1;
        model[12] = canvasWidth / 2f + look.offsetX() * canvasWidth;
        model[13] = canvasHeight / 2f + look.offsetY() * canvasHeight;
        model[15] = 1;
        float[] mvp = new float[16];
        multiplyMM(mvp, projection, model);
        return mvp;
    }

    /** Builds one clip's complete draw info at outputTimeSeconds, or null if its type isn't drawable (audio/text/effect/3D — see getUnsupportedFeatures). */
    private DrawCommand buildDrawCommand(EditingActivity.Clip clip, float outputTimeSeconds,
                                          int canvasWidth, int canvasHeight, boolean stretchToFull, float[] projection) {
        return buildDrawCommand(clip, outputTimeSeconds, canvasWidth, canvasHeight, stretchToFull, projection, null, null);
    }

    /**
     * @param extraAnim  a data-driven transition style's channels for this frame, merged into the clip's own animation
     *                   frame (see ClipAnimationFrame.merged), or null
     * @param outWindow  the window of the data-driven transition this clip is the outgoing side of, or null (see animationFrame)
     */
    private DrawCommand buildDrawCommand(EditingActivity.Clip clip, float outputTimeSeconds,
                                          int canvasWidth, int canvasHeight, boolean stretchToFull, float[] projection,
                                          ClipAnimationFrame extraAnim, TransitionTiming.Window outWindow) {
        boolean isText = clip.type == EditingActivity.ClipType.TEXT;
        if (!isText && clip.type != EditingActivity.ClipType.VIDEO && clip.type != EditingActivity.ClipType.IMAGE) {
            return null; // audio has no picture; effects/3D: see getUnsupportedFeatures
        }
        // Text is a quad the size of its rasterised text block (not the clip's own width/height,
        // which is 0 for text, and never stretched to the canvas).
        float textW = 0f, textH = 0f;
        if (isText) {
            TextMeasurer measurer = textMeasurer;
            int[] size = measurer == null ? null : measurer.measure(clip);
            if (size == null) return null; // empty text (or no measurer): nothing to draw
            textW = size[0];
            textH = size[1];
        }

        // Speed: the clip plays the source at its speed, which can change over the clip (speed keyframes). The source time
        // is the INTEGRAL of the speed over the elapsed output time (Clip.timeMap, iOS's ClipTimeMap), not the speed at this
        // instant times the elapsed time: that is only right for a constant speed. For a ramp it drifts, and when the speed
        // falls the product goes BACKWARD (the preview played in reverse, the export held one frame).
        float elapsedOutput = outputTimeSeconds - clip.startTime;
        // Optical flow makes its frames on a grid of its own frame rate (ffmpeg's minterpolate=fps=N does the same): the clip's time
        // is the start of the grid frame this moment falls in, and the picture for that time is drawn between two source frames.
        if (clip.type == EditingActivity.ClipType.VIDEO && clip.hasOpticalFlow()) {
            elapsedOutput = (float) OpticalFlowMath.snapToGrid(elapsedOutput, clip.opticalFlow.effectiveFps());
        }
        // Reversed clips are decoded from the project's reversed copy of their
        // whole source file (ReverseMap / ReverseProcessor), and the time put
        // in the command is the source time ELAPSED since the clip's in-point
        // (it plays its trimmed range from the end backwards), so no
        // startClipTrim offset applies here, unlike the normal (forward,
        // original-file) case. OpenGLEditNative turns that elapsed time into a
        // position in the copy (ReverseMap.copyTime). Note: elapsedOutput
        // is intentionally allowed to be negative (clipB pre-rolling into a
        // transition, before its own nominal start) or exceed the clip's own
        // duration (clipA continuing past its nominal end, during a
        // transition) - both are correct here, matching what FFmpeg's own
        // xfade does with the same underlying clip stream.
        float sourceElapsed = (float) clip.timeMap().sourceOffset(elapsedOutput);
        float localSourceTime = clip.isReverse()
                ? sourceElapsed
                : clip.startClipTrim + sourceElapsed;

        // Every channel is neutral outside the animation window (the shared NEUTRAL frame, no
        // allocation), so the overwhelming majority of frames pay nothing for this.
        ClipAnimationFrame anim = animationFrame(clip, outputTimeSeconds, outWindow);
        TextMotion motion = textMotionAt(clip, outputTimeSeconds);
        if (motion != null) anim = anim.merged(motion.whole());
        if (extraAnim != null) anim = anim.merged(extraAnim);

        float[] box = new float[2]; // the clip as drawn (scaled, not yet rotated), in canvas pixels: the mask works in it
        float[] mvp = buildClipMvp(clip, outputTimeSeconds, projection, canvasWidth, canvasHeight, stretchToFull, anim, textW, textH, box);
        if (!isText && clip.videoProperties != null && (clip.videoProperties.flipH || clip.videoProperties.flipV)) {   // mirror: negate the quad's own x / y axis (about its centre)
            if (clip.videoProperties.flipH) for (int k = 0; k < 4; k++) mvp[k] = -mvp[k];
            if (clip.videoProperties.flipV) for (int k = 4; k < 8; k++) mvp[k] = -mvp[k];
        }
        float opacity = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.Opacity)
                * anim.opacity();
        float hue = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.Hue)
                + anim.hueDegrees();
        float saturation = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.Saturation)
                * anim.saturation();
        float brightness = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.Brightness)
                + anim.brightness();
        float temperature = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.Temperature)
                + anim.temperatureKelvin();
        float blurSigmaPixels = anim.blurWidthFraction() * canvasWidth;

        DrawCommand command = new DrawCommand(clip, localSourceTime, mvp, opacity, hue, saturation, brightness, temperature, blurSigmaPixels,
                anim.warpTopWidth(), anim.warpBottomWidth(), anim.warpHeight(), anim.contrast());
        command.post = PostFx.from(anim, mvp, canvasWidth, canvasHeight);
        command.blendMode = ClipBlendMode.glId(clip.blendMode);
        if (!isText) {
            command.cropZoom = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.CropZoom);
            command.cropRatio = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.CropRatio);
            command.cropRot = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.CropRot);
            command.cropPanX = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.CropPanX);
            command.cropPanY = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.CropPanY);
            if (!stretchToFull) command.frameFill = FrameFill.of(clip);
        }
        command.mask = maskFrameOf(clip, outputTimeSeconds, box[0], box[1]);
        if (!isText) command.grade = ColorGrade.look(clip.colorGrade, outputTimeSeconds - clip.startTime);
        if (command.grade != null && box[1] != 0) command.grade.aspect = Math.abs(box[0] / box[1]);
        if (clip.hasChromaKeys() && (clip.type == EditingActivity.ClipType.VIDEO || clip.type == EditingActivity.ClipType.IMAGE)) {
            command.chromaKeys = ChromaKeyframes.pack(clip, outputTimeSeconds, box[0], box[1]);
        }
        if (clip.type == EditingActivity.ClipType.VIDEO && (clip.hasOpticalFlow() || clip.hasMotionBlur())) {
            command.motion = ClipMotionFrame.of(clip,
                    motionSliderAt(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.MotionBlur),
                    motionSliderAt(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.MotionBlend));
        }
        return command;
    }

    /** Clip masks use the clip keyframes' easing curves (by name). */
    public static final ClipMaskResolver.Easing MASK_EASING = (name, t) -> {
        try {
            return EditingActivity.AnimatedProperty.ease(t, EditingActivity.EasingType.valueOf(name));
        } catch (IllegalArgumentException e) {
            return t;
        }
    };

    /**
     * The clip's masks at outputTimeSeconds, working in a box of boxW x boxH canvas pixels (the clip as drawn; the whole
     * canvas for an effect clip), or null when the clip has no mask. Each mask's keyframe times are seconds from the clip start.
     */
    private ClipMaskFrame maskFrameOf(EditingActivity.Clip clip, float outputTimeSeconds, float boxW, float boxH) {
        if (!clip.hasMasks() || boxW <= 0f || boxH <= 0f) return null;
        float local = outputTimeSeconds - clip.startTime;
        java.util.List<ClipMaskResolver.State> states = new ArrayList<>(clip.masks.size());
        java.util.List<String> modes = new ArrayList<>(clip.masks.size());
        for (ClipMask mask : clip.masks) {
            if (mask == null) continue;
            states.add(ClipMaskResolver.resolve(mask, mask.keys, local, MASK_EASING));
            modes.add(ClipMask.normalizeMode(mask.mode));
        }
        return states.isEmpty() ? null : new ClipMaskFrame(states, modes, boxW, boxH);
    }

    /**
     * Reads a property at outputTimeSeconds (the ABSOLUTE output-timeline time -
     * AnimatedProperty.getValueAtTime subtracts clip.startTime itself). Works
     * for both keyframed and static clips: getValueAtTime already falls back to
     * clip.videoProperties.getValue(valueType) when there are no keyframes, so
     * no branching is needed here - this always matches whichever the clip has.
     */
    /** The Motion panel's Blur / Blend at a time: keyframed only when some keyframe holds the slider, else the clip's own value. */
    private float motionSliderAt(EditingActivity.Clip clip, float outputTimeSeconds, EditingActivity.VideoProperties.ValueType type) {
        if (clip.keyframes != null && clip.keyframes.isAnimated(type)) return clip.keyframes.getValueAtTime(clip, outputTimeSeconds, type);
        return clip.videoProperties != null ? clip.videoProperties.getValue(type) : 0f;
    }

    private float readAtTime(EditingActivity.Clip clip, float outputTimeSeconds, EditingActivity.VideoProperties.ValueType valueType) {
        if (clip.keyframes != null) return clip.keyframes.getValueAtTime(clip, outputTimeSeconds, valueType);
        return clip.videoProperties != null ? clip.videoProperties.getValue(valueType) : 0f;
    }

    /** The clip's perspective corners at a time (see {@link Perspective}), or null when it has none. */
    private float[] perspectiveAt(EditingActivity.Clip clip, float outputTimeSeconds) {
        float[] c = new float[8];
        int i = 0;
        for (EditingActivity.VideoProperties.ValueType type : EditingActivity.VideoProperties.ValueType.PERSPECTIVE) c[i++] = readAtTime(clip, outputTimeSeconds, type);
        return Perspective.isFlat(c) ? null : c;
    }

    /**
     * The clip drawn on this track at t when no transition window is open. A clip is visible from its own start to its
     * own end, EXCEPT next to a transition: the outgoing clip A is visible only until the window's end
     * (BEGIN_SECOND: it plays on past the cut) and the incoming clip B from the
     * window's start (before its own start: the pre-roll). First match in list order.
     */
    private EditingActivity.Clip findActiveClip(EditingActivity.Track track, float t) {
        for (int i = 0; i < track.clips.size(); i++) {
            EditingActivity.Clip clip = track.clips.get(i);
            if (clip == null) continue;
            float visibleStart = clip.startTime;
            float visibleEnd = clip.startTime + clip.duration;
            if (i > 0) {
                DataWindow incoming = dataWindowAt(track, i - 1);
                if (incoming != null) visibleStart = incoming.window.start;
            }
            DataWindow outgoing = dataWindowAt(track, i);
            if (outgoing != null) visibleEnd = outgoing.window.end;
            TransitionTiming.Window before = builtInWindow(track, i - 1), after = builtInWindow(track, i);
            if (before != null) visibleStart = before.start;
            if (after != null) visibleEnd = after.end;
            if (t >= visibleStart && t < visibleEnd) {
                return clip;
            }
        }
        return null;
    }

    // ---- data-driven transitions (TransitionStyleLoader / TransitionTiming) --------------

    /** A data-driven transition between track.clips[i] (A) and track.clips[i + 1] (B), already placed on the timeline. */
    private static final class DataWindow {
        final EditingActivity.Clip clipA, clipB;
        final TransitionStyle style;
        final TransitionTiming.Window window;
        DataWindow(EditingActivity.Clip clipA, EditingActivity.Clip clipB, TransitionStyle style, TransitionTiming.Window window) {
            this.clipA = clipA; this.clipB = clipB; this.style = style; this.window = window;
        }
    }

    /** What to draw inside a data-driven window: ONE of the two clips, with the style's channels for this frame. */
    private static final class DataDrivenHit {
        final EditingActivity.Clip clip;
        final ClipAnimationFrame extra;
        /** The window, when {@code clip} is the outgoing side (A); null for B. */
        final TransitionTiming.Window outWindow;
        DataDrivenHit(EditingActivity.Clip clip, ClipAnimationFrame extra, TransitionTiming.Window outWindow) {
            this.clip = clip; this.extra = extra; this.outWindow = outWindow;
        }
    }

    /** The window of the data-driven transition that ends this clip, or null (no such transition). */
    private static TransitionTiming.Window outgoingWindowOf(EditingActivity.Track track, EditingActivity.Clip clip) {
        for (int i = 0; i < track.clips.size() - 1; i++) {
            if (track.clips.get(i) != clip) continue;
            DataWindow w = dataWindowAt(track, i);
            return w == null ? null : w.window;
        }
        return null;
    }

    private static boolean isPicture(EditingActivity.Clip clip) {
        return clip != null && (clip.type == EditingActivity.ClipType.VIDEO || clip.type == EditingActivity.ClipType.IMAGE);
    }

    /**
     * The data-driven transition at the end of track.clips[i], or null: there is none, its style is not data-driven,
     * one side is not a picture (video / image), B does not start where A ends (within
     * {@link TransitionTiming#ADJACENT_TOLERANCE_SECONDS}), or it is too short to draw once limited to what fits.
     */
    private static DataWindow dataWindowAt(EditingActivity.Track track, int i) {
        if (i < 0 || i >= track.clips.size() - 1) return null;
        EditingActivity.Clip a = track.clips.get(i);
        EditingActivity.Clip b = track.clips.get(i + 1);
        if (a == null || b == null || !a.isEndTransitionEnabled() || a.endTransition == null) return null;
        EditingActivity.TransitionClip transition = a.endTransition;
        if (transition.effect == null) return null;
        TransitionStyle style = TransitionStyleLoader.get(transition.effect.style);
        if (style == null || !isPicture(a) || !isPicture(b)) return null;
        if (a.duration <= 0f || b.duration <= 0f) return null;
        if (Math.abs(b.startTime - (a.startTime + a.duration)) > TransitionTiming.ADJACENT_TOLERANCE_SECONDS) return null;
        TransitionTiming.Window window = transition.window(a.startTime, a.duration, b.duration);
        return window == null ? null : new DataWindow(a, b, style, window);
    }

    /** The layers / mask transition whose window contains t on this track (both clips are drawn for all of it), or null. */
    private static DataWindow findBothSidedWindow(EditingActivity.Track track, float t) {
        for (int i = 0; i < track.clips.size() - 1; i++) {
            DataWindow w = dataWindowAt(track, i);
            if (w != null && w.window.contains(t) && (w.style.isLayers() || w.style.usesMask())) return w;
        }
        return null;
    }

    /** The picture to draw at t if t is inside a data-driven transition window of this track, else null. */
    private static DataDrivenHit findDataDrivenHit(EditingActivity.Track track, float t) {
        for (int i = 0; i < track.clips.size() - 1; i++) {
            DataWindow w = dataWindowAt(track, i);
            if (w == null || !w.window.contains(t)) continue;
            if (w.style.isLayers() || w.style.usesMask()) continue; // drawn by findBothSidedWindow
            float progress = w.window.progressAt(t);
            boolean showA = w.style.showsFrom(progress);
            return new DataDrivenHit(showA ? w.clipA : w.clipB, w.style.frameAt(progress), showA ? w.window : null);
        }
        return null;
    }

    /**
     * Builds the MVP matrix for one clip, matching FFmpegEdit's
     * scale(iw*ScaleX, ih*ScaleY) -> rotate(auto-expand bbox) -> overlay(PosX,PosY)
     * chain (FFmpegEdit.java:412-426, 557) exactly, so OpenGL and FFmpeg output
     * land the clip in the same place:
     *
     * - scaledW/H: the clip's own intrinsic size times ScaleX/ScaleY (matches
     *   FFmpeg's "iw*ScaleX"/"ih*ScaleY" — NOT the timeline canvas size).
     * - rotation is around the clip's own center, by valueRot degrees.
     * - FFmpeg's rotate filter auto-expands its output canvas to the rotated
     *   bounding box (rotw/roth) BEFORE overlay positions it — so PosX/PosY is
     *   the top-left corner of that EXPANDED box, not the unrotated one. We
     *   don't need to actually expand a canvas in GL (alpha blending handles
     *   the transparent margins for free), but the CENTER position must still
     *   be computed from the expanded bbox to land in the same place FFmpeg would.
     */
    private float[] buildClipMvp(EditingActivity.Clip clip, float outputTimeSeconds, float[] projection,
                                  int canvasWidth, int canvasHeight, boolean stretchToFull, ClipAnimationFrame anim,
                                  float textW, float textH, float[] boxOut) {
        // The in-animation's scale multiplies the clip's own (about its pivot), its offset is a
        // fraction of the canvas size added to PosX/PosY, its rotation is added to RotInRadians.
        float scaleX = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.ScaleX) * anim.scale();
        float scaleY = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.ScaleY) * anim.scale();
        float posX = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.PosX) + anim.offsetX() * canvasWidth;
        float posY = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.PosY) + anim.offsetY() * canvasHeight;
        float pivotX = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.PivotX);
        float pivotY = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.PivotY);
        float rotRadians = readAtTime(clip, outputTimeSeconds, EditingActivity.VideoProperties.ValueType.RotInRadians)
                + (float) Math.toRadians(anim.rotationDegrees());

        // Stretch-to-fit: matches FFmpegEdit's scale=w=(stretchToFull ? renderWidth
        // : iw)*ScaleX:h=(stretchToFull ? renderHeight : ih)*ScaleY (FFmpegEdit.java,
        // scaleXStretchExpr/scaleYStretchExpr) - the OUTPUT canvas size replaces the
        // clip's own intrinsic size as the base ScaleX/ScaleY multiplies against.
        float baseW = stretchToFull ? canvasWidth : clip.width;
        float baseH = stretchToFull ? canvasHeight : clip.height;
        if (textW > 0f) {
            // TEXT: the text block is centred on the canvas at PosX/PosY = 0 and PosX/PosY offset it,
            // exactly like the FFmpeg export's drawtext x=(w-text_w)/2+PosX, y=(h-text_h)/2+PosY.
            baseW = textW;
            baseH = textH;
            posX += (canvasWidth - textW) / 2f;
            posY += (canvasHeight - textH) / 2f;
        }
        float scaledW = baseW * scaleX;
        float scaledH = baseH * scaleY;
        if (boxOut != null) {
            boxOut[0] = Math.abs(scaledW); // the clip's box as drawn (a negative scale only mirrors it)
            boxOut[1] = Math.abs(scaledH);
        }

        float cos = (float) Math.cos(rotRadians);
        float sin = (float) Math.sin(rotRadians);

        // Pivot is ONLY the transform origin for scale and rotation (like CSS
        // transform-origin / Android View.setPivotX). It must NOT move the clip:
        // PosX/PosY is always the canvas position of the clip's UNSCALED, unrotated
        // top-left corner, regardless of pivot. Normalized pivot: [0, 1],
        // 0 = left/top, 1 = right/bottom.
        float halfW = scaledW / 2f;
        float halfH = scaledH / 2f;

        // Pivot point in canvas pixel space. It is located on the UNSCALED clip, so it
        // stays fixed while scale and rotation are applied around it.
        float pivotCanvasX = posX + pivotX * baseW;
        float pivotCanvasY = posY + pivotY * baseH;

        // Vector from pivot to quad center after scaling about the pivot, then rotated
        // about the pivot by rotRadians to get the final center.
        float toCenterX = (0.5f - pivotX) * scaledW;
        float toCenterY = (0.5f - pivotY) * scaledH;
        float rotatedOffsetX = toCenterX * cos - toCenterY * sin;
        float rotatedOffsetY = toCenterX * sin + toCenterY * cos;
        float centerX = pivotCanvasX + rotatedOffsetX;
        float centerY = pivotCanvasY + rotatedOffsetY;

        // Model matrix for a unit quad spanning (-1,-1)..(1,1): rotate + scale
        // by the clip's own half-extents, then translate to its center.
        // Column-major (index = column*4 + row), same layout glUniformMatrix4fv expects.
        float[] model = new float[16];
        model[0] = halfW * cos;   model[1] = halfW * sin;   model[2] = 0; model[3] = 0;
        model[4] = -halfH * sin;  model[5] = halfH * cos;   model[6] = 0; model[7] = 0;
        model[8] = 0;             model[9] = 0;             model[10] = 1; model[11] = 0;
        model[12] = centerX;      model[13] = centerY;      model[14] = 0; model[15] = 1;

        float[] mvp = new float[16];
        float[] corners = perspectiveAt(clip, outputTimeSeconds);
        if (corners != null) multiplyMM(model, model, Perspective.quadMatrix(corners));
        multiplyMM(mvp, projection, model);
        return mvp;
    }


    // ---- Minimal platform-neutral 4x4 matrix math (column-major, OpenGL layout) -
    // Deliberately not android.opengl.Matrix: that class doesn't exist on desktop,
    // and this class needs to stay usable from a future desktop OpenGLEditNative.

    public static void orthoM(float[] m, float left, float right, float bottom, float top, float near, float far) {
        float rWidth = 1.0f / (right - left);
        float rHeight = 1.0f / (top - bottom);
        float rDepth = 1.0f / (far - near);
        java.util.Arrays.fill(m, 0f);
        m[0] = 2.0f * rWidth;
        m[5] = 2.0f * rHeight;
        m[10] = -2.0f * rDepth;
        m[12] = -(right + left) * rWidth;
        m[13] = -(top + bottom) * rHeight;
        m[14] = -(far + near) * rDepth;
        m[15] = 1.0f;
    }

    /** result = lhs * rhs. result must not alias lhs or rhs. */
    public static void multiplyMM(float[] result, float[] lhs, float[] rhs) {
        float[] tmp = new float[16];
        for (int col = 0; col < 4; col++) {
            for (int row = 0; row < 4; row++) {
                float sum = 0f;
                for (int k = 0; k < 4; k++) {
                    sum += lhs[k * 4 + row] * rhs[col * 4 + k];
                }
                tmp[col * 4 + row] = sum;
            }
        }
        System.arraycopy(tmp, 0, result, 0, 16);
    }
}
