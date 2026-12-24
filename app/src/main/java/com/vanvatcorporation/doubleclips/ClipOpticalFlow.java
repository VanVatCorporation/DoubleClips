package com.vanvatcorporation.doubleclips;

import com.google.gson.annotations.Expose;

import java.io.Serializable;
import java.util.Locale;

/**
 * A clip's optical flow (the "Optical flow" switch of the Motion panel, CapCut's frame interpolation): the in-between frames
 * of a slowed-down (or low frame rate) clip are made by estimating how things move between two source frames, instead of
 * repeating the nearer one. {@code fps} is the rate those frames are made at: the clip's time is snapped to a grid of
 * {@code fps} frames per second and each grid frame is interpolated, which is what ffmpeg's {@code minterpolate=fps=N} does
 * too. Same JSON as iOS and Desktop ("opticalFlow" on the clip).
 *
 * <p>Typed by the user, so any positive number is accepted (no upper limit, like the video settings); a value that isn't a
 * positive number falls back to {@link #DEFAULT_FPS}. Plain Java: the panel, the exporters and the preview share it.
 */
public class ClipOpticalFlow implements Serializable {

    public static final float DEFAULT_FPS = 60f;

    @Expose public boolean enabled = true;
    @Expose public float fps = DEFAULT_FPS;
    /**
     * "blend" = the two frames are only mixed (CapCut's "Frame blending": fast, soft); "glitch" = a glitch morph, blocks dragged
     * to whatever looks alike, also over a cut (GlitchMorphGl); null = optical flow.
     */
    @Expose public String mode;
    /** The glitch morph's {@link Search}, by id; null = the usual one. */
    @Expose public String search;
    /**
     * "bilat" = the glitch morph's blocks stay in place and fill with what looks alike on opposite sides of them in the two frames
     * (ffmpeg's {@code me_mode}); null = they are dragged from where they are in one frame to their match in the other.
     */
    @Expose public String matching;
    /** "aobmc" = blocks that stay in place fade less into neighbours that move differently (ffmpeg's {@code mc_mode}); null = evenly. */
    @Expose public String compensation;

    public ClipOpticalFlow() {}

    public ClipOpticalFlow(ClipOpticalFlow other) {
        this.enabled = other.enabled;
        this.fps = other.fps;
        this.mode = other.mode;
        this.search = other.search;
        this.matching = other.matching;
        this.compensation = other.compensation;
    }

    public static boolean same(ClipOpticalFlow a, ClipOpticalFlow b) {
        if (a == null || b == null) return a == b;
        return a.enabled == b.enabled && a.fps == b.fps && a.method() == b.method() && a.searchMethod() == b.searchMethod()
                && a.staysInPlace() == b.staysInPlace() && a.adaptsEdges() == b.adaptsEdges();
    }

    /** Frame blending instead of following how things move? */
    public boolean blends() { return "blend".equals(mode); }

    /** The ways to make the in-between frames, in the order the panels list them. */
    public enum Method { BLEND, FLOW, GLITCH }

    public Method method() {
        return "blend".equals(mode) ? Method.BLEND : "glitch".equals(mode) ? Method.GLITCH : Method.FLOW;
    }

    public void setMethod(Method method) {
        mode = method == Method.BLEND ? "blend" : method == Method.GLITCH ? "glitch" : null;
    }

    /**
     * How a glitch morph looks for each block of one frame in the other: ffmpeg's {@code me} option. A search that skips more
     * places makes more, and other, mistakes. The order is the one the shaders know them by.
     */
    public enum Search {
        ESA("esa", "Full search (slowest)"), TSS("tss", "Three step"), TDLS("tdls", "Logarithmic"), NTSS("ntss", "New three step"),
        FSS("fss", "Four step"), DS("ds", "Diamond"), HEXBS("hexbs", "Hexagon"), EPZS("epzs", "Neighbours"),
        UMH("umh", "Wide rings (slow)");

        public final String id, title;

        Search(String id, String title) {
            this.id = id;
            this.title = title;
        }
    }

    /** {@link #search}; three step when it is missing or from a newer version. */
    public Search searchMethod() {
        for (Search s : Search.values()) if (s.id.equals(search)) return s;
        return Search.TSS;
    }

    /** Do the glitch morph's blocks stay in place? */
    public boolean staysInPlace() { return "bilat".equals(matching); }

    public void setStaysInPlace(boolean stays) { matching = stays ? "bilat" : null; }

    /** Harder block edges where neighbours move differently? ffmpeg only does it for blocks that stay in place. */
    public boolean adaptsEdges() { return staysInPlace() && "aobmc".equals(compensation); }

    public void setAdaptsEdges(boolean adapts) { compensation = adapts ? "aobmc" : null; }

    /** All of the glitch morph's choices in one number, as GlitchMorphGl takes them. */
    public int glitchLook() {
        return searchMethod().ordinal() + (staysInPlace() ? 16 : 0) + (adaptsEdges() ? 32 : 0);
    }

    /** What minterpolate needs besides the frame rate, starting with a colon; "" = its defaults (optical flow). */
    public String ffmpegOptions() {
        switch (method()) {
            case BLEND: return ":mi_mode=blend";
            case GLITCH:
                // The full search looks at every place: with the long reach a few seconds of video take hours.
                int reach = searchMethod() == Search.ESA ? 32 : OpticalFlowMath.GLITCH_REACH;
                return ":mb_size=" + OpticalFlowMath.GLITCH_BLOCK + ":search_param=" + reach
                        + ":vsbmc=0:scd=none:mc_mode=" + (adaptsEdges() ? "aobmc" : "obmc")
                        + ":me_mode=" + (staysInPlace() ? "bilat" : "bidir") + ":me=" + searchMethod().id;
            default: return "";
        }
    }

    /** {@code value} when it is a usable frame rate (finite and above 0), else {@link #DEFAULT_FPS}. */
    public static float sanitize(float value) {
        return Float.isNaN(value) || Float.isInfinite(value) || value <= 0f ? DEFAULT_FPS : value;
    }

    /** The rate to interpolate at (never 0 or NaN, even for a project file with a bad value). */
    public float effectiveFps() {
        return sanitize(fps);
    }

    /** True when this optical flow is on and asks for more frames per second than the project plays. */
    public boolean exceedsProject(int projectFps) {
        return enabled && effectiveFps() > projectFps + 0.001f;
    }

    /** "60" / "29.97": the rate as the text box shows it. */
    public static String format(float fps) {
        String s = String.format(Locale.ROOT, "%.3f", fps);
        if (s.contains(".")) s = s.replaceAll("0+$", "").replaceAll("[.]$", "");
        return s;
    }
}
