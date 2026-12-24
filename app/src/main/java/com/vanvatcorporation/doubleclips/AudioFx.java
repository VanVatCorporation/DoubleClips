package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;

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

    // ---- plain values and keys -----------------------------------------------------------------------

    /**
     * The gain / pan / left / right / pitch of a project saved by the first audio builds live in the clip's own fields
     * ({@code audioGainDb}...); they are values of the clip's properties now, so they can be keyframed. Moves any such value
     * over, once: every reader calls it, it is cheap when there is nothing to move.
     */
    public static void migrate(Clip c) {
        if (c == null || c.videoProperties == null) return;
        if (c.audioGainDb != 0f) { c.videoProperties.valueAudioGain = c.audioGainDb; c.audioGainDb = 0f; }
        if (c.audioPan != 0f) { c.videoProperties.valueAudioPan = c.audioPan; c.audioPan = 0f; }
        if (c.audioVolumeL != null) { c.videoProperties.valueAudioLeft = c.audioVolumeL; c.audioVolumeL = null; }
        if (c.audioVolumeR != null) { c.videoProperties.valueAudioRight = c.audioVolumeR; c.audioVolumeR = null; }
        if (c.audioPitchSemitones != 0f) { c.videoProperties.valueAudioPitch = c.audioPitchSemitones; c.audioPitchSemitones = 0f; }
    }

    public static boolean isKeyed(Clip c, ValueType type) {
        return c != null && c.keyframes != null && c.keyframes.keyframes != null && c.keyframes.isAnimated(type);
    }

    private static int holders(Clip c, ValueType type) {
        int n = 0;
        if (c != null && c.keyframes != null && c.keyframes.keyframes != null) {
            for (EditingActivity.Keyframe k : c.keyframes.keyframes) if (k.animates(type)) n++;
        }
        return n;
    }

    /** The pitch only follows a curve with two or more keys (one key is just the value; the keyed pitch is experimental). */
    public static boolean pitchKeyed(Clip c) { return holders(c, ValueType.AudioPitch) >= 2; }

    public static boolean channelsKeyed(Clip c) {
        return isKeyed(c, ValueType.AudioGain) || isKeyed(c, ValueType.AudioPan)
                || isKeyed(c, ValueType.AudioLeft) || isKeyed(c, ValueType.AudioRight);
    }

    /** The property at a global time: through its keys when keyed, else the plain value. */
    public static float valueAt(Clip c, ValueType type, float globalTime) {
        migrate(c);
        float plain = c.videoProperties.getValue(type);
        if (!isKeyed(c, type)) return plain;
        try {
            float v = c.keyframes.getValueAtTime(c, globalTime, type);
            return Float.isNaN(v) || Float.isInfinite(v) ? plain : v;
        } catch (RuntimeException keyframesChanged) {
            return plain;
        }
    }

    /** The pitch in semitones at a global time, with what the voice filter adds. */
    public static float pitchAt(Clip c, float globalTime) {
        float filter = com.vanvatcorporation.doubleclips.VoiceFilter.pitch(c.voiceFilter, c.voiceFilterAmount());
        return Math.max(-12f, Math.min(12f, ownPitchAt(c, globalTime) + filter));
    }

    /** The pitch (semitones) at a global time: the curve with two or more keys, else the single value (the one key's, or the plain one). */
    private static float ownPitchAt(Clip c, float globalTime) {
        migrate(c);
        float v;
        if (pitchKeyed(c)) {
            v = valueAt(c, ValueType.AudioPitch, globalTime);
        } else if (isKeyed(c, ValueType.AudioPitch)) {
            v = c.videoProperties.valueAudioPitch;
            for (EditingActivity.Keyframe k : c.keyframes.keyframes) {
                if (k.animates(ValueType.AudioPitch) && k.value != null) { v = k.value.getValue(ValueType.AudioPitch); break; }
            }
        } else {
            v = c.videoProperties.valueAudioPitch;
        }
        return Math.max(-12f, Math.min(12f, v));
    }

    /** The clip's pitch as one number (its single value). */
    public static float pitch(Clip c) { return pitchAt(c, c.startTime); }

    /** Whether the speed also changes the pitch: a project saved before the field existed has none, which reads as true (the old sound). */
    public static boolean adjustPitch(Clip c) { return c.audioAdjustPitch == null || c.audioAdjustPitch; }

    public static boolean isDefault(Clip c) {
        migrate(c);
        VideoProperties v = c.videoProperties;
        return v.valueAudioGain == 0f && v.valueAudioPan == 0f && v.valueAudioLeft == 1f && v.valueAudioRight == 1f
                && normalizeLinear(c) == 1f && !channelsKeyed(c) && c.audioFadeIn <= 0f && c.audioFadeOut <= 0f
                && !AudioDenoise.active(c) && !com.vanvatcorporation.doubleclips.VoiceFilter.active(c.voiceFilter, c.voiceFilterAmount());
    }

    public static boolean hasChannelFx(Clip c) {
        migrate(c);
        VideoProperties v = c.videoProperties;
        return v.valueAudioGain != 0f || v.valueAudioPan != 0f || v.valueAudioLeft != 1f || v.valueAudioRight != 1f || normalizeLinear(c) != 1f || channelsKeyed(c);
    }

    /** The multiplier of the clip's normalize (1 when it is off or measured nothing to change). */
    public static float normalizeLinear(Clip c) {
        if (c == null || !c.audioNormalize || c.audioNormalizeDb == 0f) return 1f;
        return (float) Math.pow(10.0, Math.max(GAIN_MIN_DB, Math.min(GAIN_MAX_DB, c.audioNormalizeDb)) / 20.0);
    }

    private static float linearGain(float db) {
        db = Math.max(GAIN_MIN_DB, Math.min(GAIN_MAX_DB, db));
        return (float) Math.pow(10.0, db / 20.0);
    }

    public static float left(Clip c, float globalTime) {
        float p = Math.max(-1f, Math.min(1f, valueAt(c, ValueType.AudioPan, globalTime)));
        return normalizeLinear(c) * linearGain(valueAt(c, ValueType.AudioGain, globalTime)) * (p > 0f ? 1f - p : 1f)
                * Math.max(0f, Math.min(CHANNEL_MAX, valueAt(c, ValueType.AudioLeft, globalTime)));
    }

    public static float right(Clip c, float globalTime) {
        float p = Math.max(-1f, Math.min(1f, valueAt(c, ValueType.AudioPan, globalTime)));
        return normalizeLinear(c) * linearGain(valueAt(c, ValueType.AudioGain, globalTime)) * (p < 0f ? 1f + p : 1f)
                * Math.max(0f, Math.min(CHANNEL_MAX, valueAt(c, ValueType.AudioRight, globalTime)));
    }

    public static float left(Clip c) { return left(c, c.startTime); }
    public static float right(Clip c) { return right(c, c.startTime); }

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
        final boolean fade = c.audioFadeIn > 0f || c.audioFadeOut > 0f;
        int frames = count / channels;
        // Keyed channels are read at both ends of the block and ramped between them; plain ones are the same at both.
        final float l0 = left(c, c.startTime + (float) localStart), r0 = right(c, c.startTime + (float) localStart);
        final boolean keyed = channelsKeyed(c);
        final float l1 = keyed ? left(c, c.startTime + (float) (localStart + (double) frames / rate)) : l0;
        final float r1 = keyed ? right(c, c.startTime + (float) (localStart + (double) frames / rate)) : r0;
        for (int f = 0; f < frames; f++) {
            float k = frames > 0 ? (float) f / frames : 0f;
            final float l = l0 + (l1 - l0) * k, r = r0 + (r1 - r0) * k, mono = (l + r) / 2f;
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
        final boolean fade = c.audioFadeIn > 0f || c.audioFadeOut > 0f;
        int frames = length / (2 * channels);
        final float l0 = left(c, c.startTime + (float) localStart), r0 = right(c, c.startTime + (float) localStart);
        final boolean keyed = channelsKeyed(c);
        final float l1 = keyed ? left(c, c.startTime + (float) (localStart + (double) frames / rate)) : l0;
        final float r1 = keyed ? right(c, c.startTime + (float) (localStart + (double) frames / rate)) : r0;
        for (int f = 0; f < frames; f++) {
            float k = frames > 0 ? (float) f / frames : 0f;
            final float l = l0 + (l1 - l0) * k, r = r0 + (r1 - r0) * k, mono = (l + r) / 2f;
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
     * The voice filter as an FFmpeg stage ending with a comma, "" without one. It goes FIRST in the clip's chain, before the volume and
     * ducking (its saturation depends on how loud the sound is), and takes the noise reduction with it, which comes before it.
     */
    public static String voiceStage(Clip c) {
        if (!com.vanvatcorporation.doubleclips.VoiceFilter.active(c.voiceFilter, c.voiceFilterAmount())) return "";
        return "asetpts=PTS-STARTPTS," + AudioDenoise.ffmpegStage(c) + com.vanvatcorporation.doubleclips.VoiceFilter.ffmpeg(c.voiceFilter, c.voiceFilterAmount(), c.duration);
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
        if (!com.vanvatcorporation.doubleclips.VoiceFilter.active(c.voiceFilter, c.voiceFilterAmount())) sb.append(AudioDenoise.ffmpegStage(c));   // else in voiceStage
        sb.append(volume);
        if (channelsKeyed(c)) {
            sb.append("aformat=channel_layouts=stereo,aeval=exprs='val(0)*(").append(curve(c, true)).append(")|val(1)*(")
                    .append(curve(c, false)).append(")':channel_layout=stereo,");
        } else if (hasChannelFx(c)) {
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

    /**
     * One channel's multiplier over the clip as a piecewise-linear FFmpeg expression of {@code t} (seconds into the clip after the
     * trim / speed stage). Gain (dB), pan and the two volumes combine non-linearly, so the curve is sampled here at every key and at an
     * even step in between, then written as straight pieces (at most about {@link #MAX_VOLUME_PIECES}).
     */
    static String curve(Clip c, boolean leftChannel) {
        final float dur = Math.max(0.001f, c.duration);
        java.util.List<Float> times = new java.util.ArrayList<>();
        times.add(0f);
        float step = Math.max(0.05f, dur / (MAX_VOLUME_PIECES - 2));
        for (float t = step; t < dur; t += step) times.add(t);
        times.add(dur);
        for (ValueType type : new ValueType[]{ValueType.AudioGain, ValueType.AudioPan, ValueType.AudioLeft, ValueType.AudioRight}) {
            if (!isKeyed(c, type)) continue;
            for (EditingActivity.Keyframe k : c.keyframes.keyframes) {
                float lt = k.getLocalTime();
                if (k.animates(type) && lt > 0f && lt < dur) times.add(lt);
            }
        }
        java.util.Collections.sort(times);
        java.util.List<Float> ts = new java.util.ArrayList<>();
        for (float t : times) if (ts.isEmpty() || t - ts.get(ts.size() - 1) > 1e-4f) ts.add(t);
        float[] vals = new float[ts.size()];
        for (int i = 0; i < vals.length; i++) {
            float g = c.startTime + ts.get(i);
            vals[i] = leftChannel ? left(c, g) : right(c, g);
        }
        final boolean reverse = false; // the export turns a reversed clip round FIRST (FFmpegEdit), so the curve runs in clip time
        final String time = reverse ? "(" + num(dur) + "-t)" : "t";
        // A flat sum of pieces, not nested if(): FFmpeg's parser rejects a deep nest once a keyed curve has ~100 pieces.
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i + 1 < ts.size(); i++) {
            double t0 = ts.get(i), t1 = ts.get(i + 1);
            if (sb.length() > 0) sb.append('+');
            sb.append("gte(").append(time).append(',').append(num(t0)).append(")*lt(").append(time).append(',').append(num(t1))
                    .append(")*(").append(num(vals[i])).append('+').append(num((vals[i + 1] - vals[i]) / (t1 - t0)))
                    .append("*(").append(time).append('-').append(num(t0)).append("))");
        }
        if (sb.length() > 0) sb.append('+');
        sb.append("gte(").append(time).append(',').append(num(ts.get(ts.size() - 1))).append(")*").append(num(vals[vals.length - 1]));
        return sb.toString();
    }

    private static String num(double v) {
        String s = String.format(Locale.US, "%.6f", v);
        if (s.indexOf('.') >= 0) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s.equals("-0") || s.isEmpty() ? "0" : s;
    }
}
