package com.vanvatcorporation.doubleclips.voiceover;

import com.vanvatcorporation.doubleclips.ClipTimeMap;
import com.vanvatcorporation.doubleclips.PreviewMedia;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * The speaker signal for echo reduction: the timeline's own audio mix for [t0, t0 + seconds) as mono samples at
 * {@code rate} (the desktop AudioEngine.renderReference). It is rendered from what the preview plays: each clip's
 * preview WAV (PreviewClips/&lt;name&gt;.wav), with the clip's trim, speed map and volume. It ignores "Mute project"
 * (the echo canceller must see what WOULD have come out of the speakers) and opens its own file readers.
 * A clip with no preview WAV, a reversed clip and a WAV that is not 16-bit PCM are left out: best effort, like the canceller.
 * Run it on a background thread.
 */
public final class VoiceoverReference {

    private VoiceoverReference() {
    }

    private static final class Wav {
        int rate, channels;
        long dataOffset, dataBytes;
    }

    public static float[] render(EditingActivity.Timeline timeline, String projectPath, double t0, double seconds, int rate) {
        int n = (int) Math.round(seconds * rate);
        float[] out = new float[Math.max(0, n)];
        if (timeline == null || timeline.tracks == null || n <= 0) return out;
        for (EditingActivity.Track track : timeline.tracks) {
            for (EditingActivity.Clip clip : track.clips) {
                try {
                    mix(out, clip, projectPath, t0, rate);
                } catch (IOException | RuntimeException | OutOfMemoryError ignored) {
                    // one unreadable clip must not cost the whole reference
                }
            }
        }
        return out;
    }

    private static void mix(float[] out, EditingActivity.Clip clip, String projectPath, double t0, int rate) throws IOException {
        boolean sound = clip.type == EditingActivity.ClipType.AUDIO || (clip.type == EditingActivity.ClipType.VIDEO && clip.isClipHasAudio() && !clip.isMute());
        if (!sound || clip.isReverse()) return;
        double start = clip.startTime, end = start + clip.duration;
        double t1 = t0 + out.length / (double) rate;
        if (end <= t0 || start >= t1) return;

        File file = PreviewMedia.audioFile(projectPath, clip.getClipName());
        if (!PreviewMedia.isMade(file)) return;
        Wav w = openWav(file);
        if (w == null) return;

        ClipTimeMap map = clip.timeMap();
        boolean identity = map == null || map.isIdentity();
        double base = clip.startClipTrim;

        int i0 = (int) Math.max(0, Math.ceil((start - t0) * rate));
        int i1 = (int) Math.min(out.length, Math.floor((end - t0) * rate));
        if (i1 <= i0) return;

        double l0 = Math.max(0, t0 + i0 / (double) rate - start);
        double l1 = Math.max(l0, t0 + i1 / (double) rate - start);
        double srcFrom = base + (identity ? l0 : map.sourceOffset(l0));
        double srcTo = base + (identity ? l1 : map.sourceOffset(l1));
        double lo = Math.min(srcFrom, srcTo) - 0.02, hi = Math.max(srcFrom, srcTo) + 0.02;
        if (hi - lo > 20 * 60) return;                                     // a region this long would not fit in memory
        double regionStart = Math.max(0, lo);
        float[] region = readRegion(file, w, regionStart, hi);
        if (region.length == 0) return;

        final int step = 256;                                              // gain and source position are refreshed per block
        for (int i = i0; i < i1; i += step) {
            int e = Math.min(i1, i + step);
            double ta = t0 + i / (double) rate, tb = t0 + e / (double) rate;
            double la = ta - start, lb = tb - start;
            double sa = base + (identity ? la : map.sourceOffset(la));
            double sb = base + (identity ? lb : map.sourceOffset(lb));
            float gain = clip.volumeGainAt((float) ta);
            if (gain <= 0f) continue;
            for (int j = i; j < e; j++) {
                double f = e == i ? 0 : (j - i) / (double) (e - i);
                double pos = (sa + (sb - sa) * f - regionStart) * w.rate;
                int k = (int) Math.floor(pos);
                if (k < 0 || k + 1 >= region.length) continue;
                float frac = (float) (pos - k);
                out[j] += (region[k] + (region[k + 1] - region[k]) * frac) * gain;
            }
        }
    }

    // ---- WAV (16-bit PCM, any channel count) -------------------------------------------------------

    private static Wav openWav(File file) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(file, "r")) {
            byte[] head = new byte[12];
            if (f.read(head) < 12 || head[0] != 'R' || head[1] != 'I' || head[2] != 'F' || head[3] != 'F') return null;
            Wav w = new Wav();
            boolean haveFmt = false;
            byte[] ck = new byte[8];
            while (f.read(ck) == 8) {
                long size = (ck[4] & 0xFFL) | (ck[5] & 0xFFL) << 8 | (ck[6] & 0xFFL) << 16 | (ck[7] & 0xFFL) << 24;
                String id = new String(ck, 0, 4, "US-ASCII");
                long bodyStart = f.getFilePointer();
                if (id.equals("fmt ")) {
                    byte[] fmt = new byte[(int) Math.min(size, 40)];
                    f.readFully(fmt);
                    int tag = (fmt[0] & 0xFF) | (fmt[1] & 0xFF) << 8;
                    w.channels = (fmt[2] & 0xFF) | (fmt[3] & 0xFF) << 8;
                    w.rate = (fmt[4] & 0xFF) | (fmt[5] & 0xFF) << 8 | (fmt[6] & 0xFF) << 16 | (fmt[7] & 0xFF) << 24;
                    int bits = (fmt[14] & 0xFF) | (fmt[15] & 0xFF) << 8;
                    if ((tag != 1 && tag != 0xFFFE) || bits != 16 || w.channels < 1 || w.rate <= 0) return null;
                    haveFmt = true;
                } else if (id.equals("data")) {
                    if (!haveFmt) return null;
                    w.dataOffset = bodyStart;
                    // a streamed file can carry 0 / 0xFFFFFFFF as the size: use what is really there
                    long real = f.length() - bodyStart;
                    w.dataBytes = size <= 0 || size > real ? real : size;
                    return w;
                }
                f.seek(bodyStart + size + (size & 1));
            }
            return null;
        }
    }

    /** Mono samples (channels averaged) of [fromSec, toSec) at the file's own rate. */
    private static float[] readRegion(File file, Wav w, double fromSec, double toSec) throws IOException {
        long frameBytes = 2L * w.channels;
        long totalFrames = w.dataBytes / frameBytes;
        long f0 = Math.max(0, (long) Math.floor(fromSec * w.rate));
        long f1 = Math.min(totalFrames, (long) Math.ceil(toSec * w.rate) + 1);
        if (f1 <= f0) return new float[0];
        float[] out = new float[(int) (f1 - f0)];
        try (RandomAccessFile f = new RandomAccessFile(file, "r")) {
            f.seek(w.dataOffset + f0 * frameBytes);
            byte[] buf = new byte[(int) (frameBytes * 8192)];
            int done = 0;
            while (done < out.length) {
                int frames = Math.min(8192, out.length - done);
                int bytes = frames * (int) frameBytes;
                f.readFully(buf, 0, bytes);
                for (int i = 0; i < frames; i++) {
                    int acc = 0;
                    for (int c = 0; c < w.channels; c++) {
                        int p = (int) (i * frameBytes + 2L * c);
                        acc += (short) ((buf[p] & 0xFF) | (buf[p + 1] << 8));
                    }
                    out[done + i] = acc / (32768f * w.channels);
                }
                done += frames;
            }
        }
        return out;
    }
}
