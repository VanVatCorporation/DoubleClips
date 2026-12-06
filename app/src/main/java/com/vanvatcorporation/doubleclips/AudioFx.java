package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;

import java.util.Locale;

/**
 * A clip's audio effects that are plain per-clip maths: gain (dB), pan, separate left / right volume and fades. One definition for
 * the preview (the clip renderer's PCM blocks) and the export's FFmpeg graph, with the same JSON keys as Desktop and iOS:
 * {@code audioGainDb}, {@code audioPan}, {@code audioVolumeL}, {@code audioVolumeR}, {@code audioFadeIn}, {@code audioFadeOut}.
 * Every field at its default (0 dB, centre, 1, 1, 0, 0) changes nothing.
 *
 * <p>Pan is a balance: centre keeps both channels, towards one side the other channel falls to 0. The clip's own volume (plain or
 * keyed) multiplies with these.
 */
public final class AudioFx {

    public static final float GAIN_MIN_DB = -30f, GAIN_MAX_DB = 30f, CHANNEL_MAX = 2f;

    private AudioFx() {}

    /** Whether the speed also changes the pitch: a project saved before the field existed has none, which reads as true (the old sound). */
    public static boolean adjustPitch(Clip c) { return c.audioAdjustPitch == null || c.audioAdjustPitch; }

    public static float volumeL(Clip c) { return c.audioVolumeL == null ? 1f : c.audioVolumeL; }

    public static float volumeR(Clip c) { return c.audioVolumeR == null ? 1f : c.audioVolumeR; }

    public static boolean isDefault(Clip c) {
        return c.audioGainDb == 0f && c.audioPan == 0f && volumeL(c) == 1f && volumeR(c) == 1f
                && c.audioFadeIn <= 0f && c.audioFadeOut <= 0f;
    }

    public static boolean hasChannelFx(Clip c) {
        return c.audioGainDb != 0f || c.audioPan != 0f || volumeL(c) != 1f || volumeR(c) != 1f;
    }

    public static float gainLinear(Clip c) {
        float db = Math.max(GAIN_MIN_DB, Math.min(GAIN_MAX_DB, c.audioGainDb));
        return (float) Math.pow(10.0, db / 20.0);
    }

    private static float pan(Clip c) { return Math.max(-1f, Math.min(1f, c.audioPan)); }

    public static float left(Clip c) {
        float p = pan(c);
        return gainLinear(c) * (p > 0f ? 1f - p : 1f) * Math.max(0f, Math.min(CHANNEL_MAX, volumeL(c)));
    }

    public static float right(Clip c) {
        float p = pan(c);
        return gainLinear(c) * (p < 0f ? 1f + p : 1f) * Math.max(0f, Math.min(CHANNEL_MAX, volumeR(c)));
    }

    /** Fade-in and fade-out in seconds, each kept inside the clip and the two inside each other. */
    public static float[] fades(Clip c) {
        float dur = Math.max(0f, c.duration);
        float in = Math.max(0f, Math.min(c.audioFadeIn, dur));
        float out = Math.max(0f, Math.min(c.audioFadeOut, dur));
        if (in + out > dur && in + out > 0f) {
            float k = dur / (in + out);
            in *= k;
            out *= k;
        }
        return new float[]{in, out};
    }

    /** The fade's multiplier {@code localTime} seconds into the clip (0 ... 1, linear, like FFmpeg's afade). */
    public static float fadeAt(Clip c, double localTime) {
        if (c.audioFadeIn <= 0f && c.audioFadeOut <= 0f) return 1f;
        float[] f = fades(c);
        double g = 1.0;
        if (f[0] > 0f && localTime < f[0]) g = Math.max(0.0, localTime / f[0]);
        double outStart = c.duration - f[1];
        if (f[1] > 0f && localTime > outStart) g *= Math.max(0.0, (c.duration - localTime) / f[1]);
        return (float) g;
    }

    /** Scales interleaved 16-bit PCM {@code data[0 .. count)} by the clip's channel gains and fade; {@code localStart}: clip seconds at the first frame. */
    public static void applyPcm16(short[] data, int count, int channels, int rate, Clip c, double localStart) {
        if (isDefault(c) || channels < 1 || rate <= 0) return;
        final float l = left(c), r = right(c), mono = (l + r) / 2f;
        final boolean fade = c.audioFadeIn > 0f || c.audioFadeOut > 0f;
        int frames = count / channels;
        for (int f = 0; f < frames; f++) {
            float fg = fade ? fadeAt(c, localStart + (double) f / rate) : 1f;
            for (int ch = 0; ch < channels; ch++) {
                float g = channels == 1 ? mono : (ch == 0 ? l : ch == 1 ? r : (l + r) / 2f);
                int v = Math.round(data[f * channels + ch] * g * fg);
                data[f * channels + ch] = (short) (v > 32767 ? 32767 : Math.max(v, -32768));
            }
        }
    }

    /** Same on little-endian 16-bit PCM bytes ({@code length} bytes). */
    public static void applyPcm16(byte[] data, int length, int channels, int rate, Clip c, double localStart) {
        if (isDefault(c) || channels < 1 || rate <= 0) return;
        final float l = left(c), r = right(c), mono = (l + r) / 2f;
        final boolean fade = c.audioFadeIn > 0f || c.audioFadeOut > 0f;
        int frames = length / (2 * channels);
        for (int f = 0; f < frames; f++) {
            float fg = fade ? fadeAt(c, localStart + (double) f / rate) : 1f;
            for (int ch = 0; ch < channels; ch++) {
                float g = channels == 1 ? mono : (ch == 0 ? l : ch == 1 ? r : (l + r) / 2f);
                int i = (f * channels + ch) * 2;
                int v = Math.round(((short) ((data[i] & 0xFF) | (data[i + 1] << 8))) * g * fg);
                if (v > 32767) v = 32767; else if (v < -32768) v = -32768;
                data[i] = (byte) v;
                data[i + 1] = (byte) (v >> 8);
            }
        }
    }

    /**
     * The export's stage for the clip's volume (plain or keyed) and these effects, ending with a comma. It goes after the
     * trim / speed and before the delay. The clip's volume used to be missing from this export; a keyed volume is sampled into
     * a piecewise-linear {@code volume} expression of the clip's own time (at most {@link #MAX_VOLUME_PIECES} pieces).
     */
    public static final int MAX_VOLUME_PIECES = 160;

    public static String ffmpegStage(Clip c) {
        StringBuilder sb = new StringBuilder();
        boolean needsPts = false;
        String volume = volumeStage(c);
        if (!isDefault(c) || !volume.isEmpty()) needsPts = true;
        if (needsPts) sb.append("asetpts=PTS-STARTPTS,");
        sb.append(volume);
        if (hasChannelFx(c)) {
            sb.append(String.format(Locale.US, "aformat=channel_layouts=stereo,pan=stereo|c0=%.6f*c0|c1=%.6f*c1,", left(c), right(c)));
        }
        float[] f = fades(c);
        if (f[0] > 0f) sb.append(String.format(Locale.US, "afade=t=in:st=0:d=%.4f,", f[0]));
        if (f[1] > 0f) sb.append(String.format(Locale.US, "afade=t=out:st=%.4f:d=%.4f,", Math.max(0f, c.duration - f[1]), f[1]));
        return sb.toString();
    }

    private static String volumeStage(Clip c) {
        if (!c.changesVolume()) return "";
        boolean animated = c.keyframes != null && c.keyframes.keyframes != null
                && c.keyframes.isAnimated(com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType.Volume);
        if (!animated) return String.format(Locale.US, "volume=%.6f,", c.volumeGainAt(c.startTime));
        double dur = Math.max(0.05, c.duration);
        int pieces = (int) Math.max(1, Math.min(MAX_VOLUME_PIECES, Math.ceil(dur / 0.1)));
        double step = dur / pieces;
        StringBuilder expr = new StringBuilder();
        for (int i = 0; i < pieces; i++) {
            double a = i * step, b = (i + 1) * step;
            float ga = c.volumeGainAt(c.startTime + (float) a), gb = c.volumeGainAt(c.startTime + (float) b);
            if (expr.length() > 0) expr.append('+');
            expr.append(String.format(Locale.US, "between(t,%.4f,%.4f)*(%.5f+(%.5f)*(t-%.4f)/%.4f)", a, b, ga, gb - ga, a, step));
        }
        return "volume='" + expr + "':eval=frame,";
    }
}
