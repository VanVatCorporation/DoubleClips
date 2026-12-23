package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.ClipAnimation.Channel;

import java.util.function.DoubleUnaryOperator;

/**
 * CapCut's velocity effects: a look that comes and goes with a clip's speed curve (its fast parts and the moments it speeds up or slows
 * down). Made as an ordinary {@link ClipAnimationFrame} that is merged with the clip's other animations, so everything that draws those
 * draws this. JSON key "velocityEffect" on the clip (the id). At a steady normal speed nothing shows.
 * Plain Java, the same file on Android and desktop; iOS has the same numbers.
 */
public final class VelocityEffect {

    public static final String[] IDS = {"flash", "blurshake", "fadeblur", "retrozoom", "rainbow"};

    private VelocityEffect() {}

    /** The English name (each app translates it). */
    public static String title(String id) {
        switch (id == null ? "" : id) {
            case "flash": return "Flash";
            case "blurshake": return "Blur shake";
            case "fadeblur": return "Fade blur";
            case "retrozoom": return "Retro zoom";
            case "rainbow": return "Rainbow";
            default: return "None";
        }
    }

    public static boolean known(String id) {
        for (String s : IDS) if (s.equals(id)) return true;
        return false;
    }

    private static double unit(double v) { return Math.max(0, Math.min(1, v)); }

    /** 0 at normal speed or slower ... 1 at 5x. */
    static double fast(double speed) { return unit(Math.log(Math.max(speed, 1e-3)) / Math.log(5)); }

    /** How quickly the speed is changing at t, 0 ... 1 (1 = doubling or halving in a tenth of a second). */
    static double turn(DoubleUnaryOperator speed, double t) {
        double h = 0.04, a = Math.max(1e-3, speed.applyAsDouble(Math.max(0, t - h))), b = Math.max(1e-3, speed.applyAsDouble(t + h));
        return unit(Math.abs(Math.log(b / a) / Math.log(2)) / (2 * h) / 10);
    }

    /** @param speed the clip's speed at a clip-local time; {@code t} is the clip-local time of the frame */
    public static ClipAnimationFrame frame(String id, DoubleUnaryOperator speed, double t) {
        if (!known(id)) return ClipAnimationFrame.NEUTRAL;
        double e = fast(speed.applyAsDouble(Math.max(0, t))), r = turn(speed, t);
        if (e < 0.01 && r < 0.01) return ClipAnimationFrame.NEUTRAL;
        double k = Math.max(e, r);
        float[] v = ClipAnimationFrame.neutralValues();
        switch (id) {
            case "flash":
                set(v, Channel.WHITE_MIX, 0.75 * r * r);
                set(v, Channel.EXPOSURE, 1 + 0.6 * r);
                break;
            case "blurshake":
                set(v, Channel.MOTION_BLUR, 0.05 * k);
                set(v, Channel.BLUR_ANGLE, 35 * Math.sin(t * 23));
                set(v, Channel.PAN_X, 0.022 * k * Math.sin(t * 71));
                set(v, Channel.PAN_Y, 0.018 * k * Math.sin(t * 59 + 1.3));
                set(v, Channel.PAN_SCALE, 1 + 0.07 * k);
                break;
            case "fadeblur":
                set(v, Channel.BLUR, 0.014 * k);
                set(v, Channel.WHITE_MIX, 0.22 * k);
                set(v, Channel.SATURATION, 1 - 0.25 * k);
                break;
            case "retrozoom":
                set(v, Channel.PAN_SCALE, 1 + 0.35 * k);
                set(v, Channel.ZOOM_BLUR, 0.22 * k);
                set(v, Channel.EXPOSURE, 1 - 0.3 * k);
                set(v, Channel.CONTRAST, 1 + 0.15 * k);
                set(v, Channel.TEMPERATURE, 900 * k);
                break;
            default:   // rainbow
                set(v, Channel.HUE, 70 * k * Math.sin(t * 9));
                set(v, Channel.SATURATION, 1 + 0.5 * k);
                set(v, Channel.RGB_SHIFT, 0.007 * k);
                break;
        }
        return new ClipAnimationFrame(v);
    }

    private static void set(float[] v, Channel c, double value) { v[c.ordinal()] = (float) Math.max(c.min, Math.min(c.max, value)); }
}
