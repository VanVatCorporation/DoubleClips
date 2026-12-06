package com.vanvatcorporation.doubleclips;

/**
 * The preview's pitch / time-stretch engine: what the export's {@code asetrate + atempo} graph (AudioSpeedGraph) does, as a
 * random-access renderer, so the mixers can ask for any output frame without keeping state.
 *
 * <p>It is a granular overlap-add: Hann-windowed grains of {@link #GRAIN} output frames, one every {@link #HOP} (half a grain,
 * so the windows add up to 1). Each grain plays the source around the point the clip's speed map has reached at the grain's
 * centre, resampled by the pitch factor F (the semitones' ratio, times the speed when the speed may change the pitch). The grains
 * advance with the speed map, so the duration is the clip's; F alone decides the pitch. It is a preview-quality stretch (no
 * waveform alignment), the export's {@code atempo} is the reference.
 */
public final class AudioPitch {

    public static final int GRAIN = 2048, HOP = GRAIN / 2;

    /** Source samples: any frame, channel 0 / 1 (a mono source answers channel 1 with channel 0); silence outside the file. */
    public interface Source {
        float sample(long frame, int channel);
    }

    private AudioPitch() {}

    public static double ratio(double semitones) {
        return Math.pow(2.0, semitones / 12.0);
    }

    /** Whether the clip needs this engine instead of the plain varispeed read (a pitch shift, or a speed that must not change the pitch). */
    public static boolean needed(double semitones, boolean adjustPitch, ClipTimeMap map) {
        if (Math.abs(semitones) > 1e-6) return true;
        return !adjustPitch && map != null && !map.isIdentity();
    }

    /**
     * Renders {@code count} output frames of a clip, starting at clip-local output frame {@code n0} (at {@code outRate}), into
     * {@code out} (interleaved stereo floats, 16-bit range, overwritten).
     *
     * @param srcRate       the source's sample rate
     * @param trimSeconds   source seconds at the clip's start (forward clips)
     * @param reverseStart  source seconds at the clip's start when the clip plays backwards, else NaN
     */
    public static void render(Source src, int srcRate, int outRate, ClipTimeMap map, boolean adjustPitch, double semitones,
                              double trimSeconds, double reverseStart, long n0, int count, float[] out) {
        final double ratio = ratio(semitones);
        final boolean backwards = !Double.isNaN(reverseStart);
        java.util.Arrays.fill(out, 0, count * 2, 0f);
        long cachedK = Long.MIN_VALUE;
        double centreFrame = 0, step = 0;
        for (int i = 0; i < count; i++) {
            long n = n0 + i;
            long kHi = Math.floorDiv(n, (long) HOP);
            for (long k = kHi - 1; k <= kHi; k++) {
                long start = k * HOP;
                double u = n - start;                                  // 0 ... GRAIN
                if (u < 0 || u >= GRAIN) continue;
                if (k != cachedK) {
                    cachedK = k;
                    double centreLocal = Math.max(0.0, (start + GRAIN / 2.0) / outRate);
                    double speed = map == null ? 1.0 : map.speedAt(centreLocal);
                    double consumed = map == null ? centreLocal : map.sourceOffset(centreLocal);
                    double seconds = backwards ? reverseStart - consumed : trimSeconds + consumed;
                    centreFrame = seconds * srcRate;
                    double factor = ratio * (adjustPitch ? speed : 1.0);
                    step = factor * srcRate / outRate * (backwards ? -1.0 : 1.0);   // source frames per output frame
                }
                double w = 0.5 - 0.5 * Math.cos(2.0 * Math.PI * (u + 0.5) / GRAIN);
                double pos = centreFrame + (u - GRAIN / 2.0) * step;
                long a = (long) Math.floor(pos);
                double f = pos - a;
                for (int ch = 0; ch < 2; ch++) {
                    double v = src.sample(a, ch) * (1.0 - f) + src.sample(a + 1, ch) * f;
                    out[i * 2 + ch] += (float) (v * w);
                }
            }
        }
    }
}
