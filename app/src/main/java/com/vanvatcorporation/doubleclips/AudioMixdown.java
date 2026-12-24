package com.vanvatcorporation.doubleclips;

import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.ReturnCode;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Timeline;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Track;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

/**
 * The export's sound, mixed natively - no FFmpeg filter graph (its nested aeval / amix expressions failed on long keyed curves).
 * Same maths as Desktop's AudioEngine.renderMix: each audible clip's source (decoded once to a 44.1 kHz stereo WAV by a plain
 * FFmpeg decode job, see {@link #prepare}) is trimmed, sped / pitched / reversed through its time map, scaled by volume (plain or
 * keyed), ducking, gain / pan / left / right and fades, and summed into a 16-bit stereo WAV that is then muxed (FFmpeg only encodes it).
 */
public final class AudioMixdown {
    public static final int RATE = 44100;
    private static final int CHUNK = RATE / 50;

    private AudioMixdown() {}

    public static final class Prepared {
        public final Map<Clip, String> paths = Collections.synchronizedMap(new IdentityHashMap<>());
        public final List<File> temp = new ArrayList<>();
        public void cleanup() { for (File f : temp) //noinspection ResultOfMethodCallIgnored
            f.delete(); }
    }

    public static boolean audible(Clip clip, Track track) {
        if (clip == null || (track != null && track.muted)) return false;
        if (clip.type == ClipType.AUDIO) return true;
        return clip.type == ClipType.VIDEO && clip.isClipHasAudio() && !clip.isMute();
    }

    /** Decodes every audible clip's source once (a source used twice is decoded once). Blocks: call off the UI thread. */
    public static Prepared prepare(Timeline timeline, String projectPath, BooleanSupplier cancelled, java.util.function.Consumer<String> log) {
        Prepared out = new Prepared();
        if (timeline == null || timeline.tracks == null) return out;
        Map<String, String> byKey = new HashMap<>();
        int n = 0;
        for (Track track : timeline.tracks) {
            if (track == null || track.clips == null) continue;
            for (Clip clip : track.clips) {
                if (!audible(clip, track)) continue;
                if (cancelled != null && cancelled.getAsBoolean()) return out;
                String source = com.vanvatcorporation.doubleclips.utils.MediaCompat.resolveSource(projectPath, clip.getClipName(), clip.getAbsolutePath(projectPath));
                if (source == null || !new File(source).isFile()) {
                    if (log != null) log.accept("Audio: source missing, silent: " + clip.getClipName());
                    continue;
                }
                String denoise = AudioDenoise.ffmpegStage(clip);
                String key = source + "|" + denoise;
                String done = byKey.get(key);
                if (done == null) {
                    File wav = new File(projectPath, "export_audio_" + (n++) + "_tmp.wav");
                    StringBuilder cmd = new StringBuilder("-y -i \"").append(source).append("\" -vn -map 0:a:0? ");
                    if (!denoise.isEmpty()) cmd.append("-af \"").append(denoise.endsWith(",") ? denoise.substring(0, denoise.length() - 1) : denoise).append("\" ");
                    cmd.append("-ac 2 -ar ").append(RATE).append(" -c:a pcm_s16le \"").append(wav.getPath()).append("\"");
                    if (log != null) log.accept("Audio: decoding " + clip.getClipName());
                    out.temp.add(wav);
                    boolean ok = ReturnCode.isSuccess(FFmpegKit.execute(cmd.toString()).getReturnCode()) && wav.length() > 44;
                    if (!ok) {
                        if (log != null) log.accept("Audio: no usable sound in " + clip.getClipName());
                        continue;
                    }
                    done = wav.getPath();
                    byKey.put(key, done);
                }
                out.paths.put(clip, done);
            }
        }
        return out;
    }

    /** A decoded WAV (16-bit PCM, 1 or 2 channels), read on demand. */
    private static final class Src {
        final Clip clip; final Track track; final String path;
        RandomAccessFile raf; boolean failed;
        int channels, rate; long dataStart, frames;
        byte[] raw = new byte[0]; short[] pcm = new short[0];
        short[] block = new short[0]; long blockStart = Long.MIN_VALUE;

        private VoiceFilter.Chain voice;

        /** The clip's running voice filter, or null without one. */
        VoiceFilter.Chain voice(int rate) { return voice = VoiceFilter.Chain.keep(voice, clip.voiceFilter, clip.voiceFilterAmount(), rate); }

        Src(Clip clip, Track track, String path) { this.clip = clip; this.track = track; this.path = path; }

        boolean open() {
            if (raf != null) return true;
            if (failed) return false;
            try {
                RandomAccessFile f = new RandomAccessFile(path, "r");
                byte[] head = new byte[12];
                f.readFully(head);
                long len = f.length(), pos = 12; boolean fmt = false;
                while (pos + 8 <= len) {
                    f.seek(pos);
                    byte[] ch = new byte[8];
                    f.readFully(ch);
                    String id = new String(ch, 0, 4, java.nio.charset.StandardCharsets.US_ASCII);
                    long size = le32(ch, 4);
                    if (id.equals("fmt ")) {
                        byte[] b = new byte[16];
                        f.readFully(b);
                        channels = (b[2] & 0xFF) | ((b[3] & 0xFF) << 8);
                        rate = (int) le32(b, 4);
                        fmt = channels >= 1 && channels <= 2 && rate > 0 && ((b[14] & 0xFF) | ((b[15] & 0xFF) << 8)) == 16;
                    } else if (id.equals("data")) {
                        if (!fmt) break;
                        dataStart = pos + 8;
                        long avail = len - dataStart;
                        frames = ((size == 0 || size > avail) ? avail : size) / (2L * channels);
                        raf = f;
                        return true;
                    }
                    pos += 8 + size + (size & 1);
                }
                f.close();
            } catch (IOException ignored) { }
            failed = true;
            return false;
        }

        private static long le32(byte[] b, int o) {
            return (b[o] & 0xFFL) | ((b[o + 1] & 0xFFL) << 8) | ((b[o + 2] & 0xFFL) << 16) | ((b[o + 3] & 0xFFL) << 24);
        }

        short[] read(long first, int count) {
            int samples = count * channels;
            if (pcm.length < samples) pcm = new short[samples];
            java.util.Arrays.fill(pcm, 0, samples, (short) 0);
            long from = Math.max(0, first), to = Math.min(frames, first + count);
            if (to <= from) return pcm;
            int fb = 2 * channels, bytes = (int) ((to - from) * fb);
            if (raw.length < bytes) raw = new byte[bytes];
            try {
                raf.seek(dataStart + from * fb);
                raf.readFully(raw, 0, bytes);
            } catch (IOException e) { return pcm; }
            int off = (int) (from - first) * channels;
            for (int i = 0; i < bytes / 2; i++) pcm[off + i] = (short) ((raw[i * 2] & 0xFF) | (raw[i * 2 + 1] << 8));
            return pcm;
        }

        float sampleAt(long frame, int channel) {
            if (frame < 0 || frame >= frames) return 0f;
            if (blockStart == Long.MIN_VALUE || frame < blockStart || frame >= blockStart + 8192) {
                blockStart = Math.max(0, frame - 2048);
                short[] r = read(blockStart, 8192);
                if (block.length < 8192 * channels) block = new short[8192 * channels];
                System.arraycopy(r, 0, block, 0, 8192 * channels);
            }
            return block[(int) (frame - blockStart) * channels + Math.min(channel, channels - 1)];
        }

        void close() { try { if (raf != null) raf.close(); } catch (IOException ignored) { } raf = null; }
    }

    private static float[] pitchOut = new float[CHUNK * 2];

    /** Mixes the timeline into {@code out} (16-bit stereo {@link #RATE} WAV). False when cancelled (the file is removed). */
    public static boolean render(Timeline timeline, Map<Clip, String> paths, double seconds, File out, DoubleConsumer progress, BooleanSupplier cancelled) throws IOException {
        List<Src> list = new ArrayList<>();
        if (timeline != null && timeline.tracks != null) {
            for (Track track : timeline.tracks) {
                if (track == null || track.clips == null) continue;
                for (Clip clip : track.clips) {
                    String p = clip == null ? null : paths.get(clip);
                    if (p != null) list.add(new Src(clip, track, p));
                }
            }
        }
        final long total = (long) Math.ceil(seconds * RATE);
        float[] acc = new float[CHUNK * 2];
        byte[] bytes = new byte[CHUNK * 4];
        boolean finished = false;
        try (RandomAccessFile wav = new RandomAccessFile(out, "rw")) {
            wav.setLength(0);
            wav.write(new byte[44]);
            for (long done = 0; done < total; done += CHUNK) {
                if (cancelled != null && cancelled.getAsBoolean()) return false;
                int frames = (int) Math.min(CHUNK, total - done);
                mix(list, done / (double) RATE, frames, acc);
                for (int i = 0; i < frames * 2; i++) {
                    int v = Math.round(acc[i]);
                    v = v > 32767 ? 32767 : Math.max(v, -32768);
                    bytes[i * 2] = (byte) v;
                    bytes[i * 2 + 1] = (byte) (v >> 8);
                }
                wav.write(bytes, 0, frames * 4);
                if (progress != null) progress.accept(Math.min(1.0, (done + frames) / (double) Math.max(1, total)));
            }
            long data = total * 4;
            byte[] h = new byte[44];
            System.arraycopy("RIFF".getBytes(), 0, h, 0, 4);
            le32(h, 4, 36 + data);
            System.arraycopy("WAVEfmt ".getBytes(), 0, h, 8, 8);
            le32(h, 16, 16);
            h[20] = 1; h[22] = 2;
            le32(h, 24, RATE);
            le32(h, 28, RATE * 4L);
            h[32] = 4; h[34] = 16;
            System.arraycopy("data".getBytes(), 0, h, 36, 4);
            le32(h, 40, data);
            wav.seek(0);
            wav.write(h);
            finished = true;
        } finally {
            for (Src s : list) s.close();
            if (!finished) //noinspection ResultOfMethodCallIgnored
                out.delete();
        }
        return true;
    }

    private static void le32(byte[] b, int o, long v) {
        b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); b[o + 2] = (byte) (v >> 16); b[o + 3] = (byte) (v >> 24);
    }

    private static void mix(List<Src> list, double t0, int frames, float[] acc) {
        java.util.Arrays.fill(acc, 0, frames * 2, 0f);
        double t1 = t0 + frames / (double) RATE;

        List<AudioDuck.Zone> duckZones = new ArrayList<>();
        for (Src d : list) {
            Clip dc = d.clip;
            if (!dc.audioDuck) continue;
            duckZones.add(AudioDuck.zoneOf(dc));
        }

        for (Src src : list) {
            Clip clip = src.clip;
            double c0 = clip.startTime, c1 = clip.startTime + clip.duration;
            if (t1 <= c0 || t0 >= c1) continue;
            int i0 = Math.max(0, (int) Math.ceil((c0 - t0) * RATE));
            int i1 = Math.min(frames, (int) Math.floor((c1 - t0) * RATE));
            if (i1 <= i0) continue;
            if (!src.open()) continue;

            final float ta = (float) (t0 + i0 / (double) RATE), tb = (float) (t0 + i1 / (double) RATE);
            float g0 = clip.volumeGainAt(ta), g1 = clip.volumeGainAt(tb);
            if (g0 <= 0f && g1 <= 0f) continue;
            if (!duckZones.isEmpty() && !clip.audioDuck) {
                g0 *= AudioDuck.factor(duckZones, ta);
                g1 *= AudioDuck.factor(duckZones, tb);
            }
            final float gStep = (g1 - g0) / (i1 - i0);
            final float fxL0 = AudioFx.left(clip, ta), fxR0 = AudioFx.right(clip, ta);
            final float fxLStep = (AudioFx.left(clip, tb) - fxL0) / (i1 - i0), fxRStep = (AudioFx.right(clip, tb) - fxR0) / (i1 - i0);
            final boolean fades = clip.audioFadeIn > 0f || clip.audioFadeOut > 0f;
            final float semis = AudioFx.pitchAt(clip, (float) (t0 + (i0 + i1) / 2.0 / RATE));
            final boolean adjust = AudioFx.adjustPitch(clip);
            ClipTimeMap map = clip.timeMap();
            final boolean reverse = clip.playsBackwards();

            if (AudioPitch.needed(semis, adjust, map) || AudioFx.pitchKeyed(clip)) {
                int count = i1 - i0;
                if (pitchOut.length < count * 2) pitchOut = new float[count * 2];
                final double reverseStart = reverse ? (clip.originalDuration - clip.endClipTrim) : Double.NaN;
                final long n0 = Math.round((t0 + i0 / (double) RATE - c0) * RATE);
                final int ch = src.channels;
                AudioPitch.render((frame, channel) -> src.sampleAt(frame, ch > 1 ? channel : 0), src.rate, RATE, map, adjust,
                        semis, clip.startClipTrim, reverseStart, n0, count, pitchOut);
                final VoiceFilter.Chain voice = src.voice(RATE);
                if (voice != null) voice.process(pitchOut, count, n0, 32768f);
                for (int i = i0; i < i1; i++) {
                    float g = g0 + gStep * (i - i0);
                    if (fades) g *= AudioFx.fadeAt(clip, (t0 + i / (double) RATE) - c0);
                    acc[i * 2] += pitchOut[(i - i0) * 2] * g * (fxL0 + fxLStep * (i - i0));
                    acc[i * 2 + 1] += pitchOut[(i - i0) * 2 + 1] * g * (fxR0 + fxRStep * (i - i0));
                }
                continue;
            }

            double l0 = (t0 + i0 / (double) RATE) - c0, l1 = (t0 + i1 / (double) RATE) - c0;
            double s0 = map.sourceOffset(l0), s1 = map.sourceOffset(l1);
            double srcSeconds = reverse ? (clip.originalDuration - clip.endClipTrim) - s0 : s0 + clip.startClipTrim;
            double step = (reverse ? -(s1 - s0) : (s1 - s0)) / (i1 - i0) * src.rate;
            double pos0 = srcSeconds * src.rate, posLast = pos0 + (i1 - i0) * step;
            long first = (long) Math.floor(Math.min(pos0, posLast));
            int count = (int) Math.ceil(Math.abs(posLast - pos0)) + 3;
            short[] s = src.read(first, count);
            int ch = src.channels;
            final VoiceFilter.Chain voice = src.voice(RATE);
            if (voice != null) {
                // the voice filter comes before the volume and the effects: resample first, then filter, then mix
                final int n = i1 - i0;
                if (pitchOut.length < n * 2) pitchOut = new float[n * 2];
                for (int i = 0; i < n; i++) {
                    double p = pos0 + i * step - first;
                    int k = (int) p;
                    float f = (float) (p - k);
                    int a = k * ch, b = (k + 1) * ch;
                    pitchOut[i * 2] = s[a] * (1f - f) + s[b] * f;
                    pitchOut[i * 2 + 1] = ch >= 2 ? s[a + 1] * (1f - f) + s[b + 1] * f : pitchOut[i * 2];
                }
                voice.process(pitchOut, n, Math.round((t0 + i0 / (double) RATE - c0) * RATE), 32768f);
            }
            for (int i = i0; i < i1; i++) {
                double p = pos0 + (i - i0) * step - first;
                int k = (int) p;
                float f = (float) (p - k);
                int a = k * ch, b = (k + 1) * ch;
                float left = voice != null ? pitchOut[(i - i0) * 2] : s[a] * (1f - f) + s[b] * f;
                float right = voice != null ? pitchOut[(i - i0) * 2 + 1] : ch >= 2 ? s[a + 1] * (1f - f) + s[b + 1] * f : left;
                float g = g0 + gStep * (i - i0);
                if (fades) g *= AudioFx.fadeAt(clip, (t0 + i / (double) RATE) - c0);
                acc[i * 2] += left * g * (fxL0 + fxLStep * (i - i0));
                acc[i * 2 + 1] += right * g * (fxR0 + fxRStep * (i - i0));
            }
        }
    }
}
