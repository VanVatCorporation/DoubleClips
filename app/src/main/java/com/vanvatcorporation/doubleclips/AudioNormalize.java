package com.vanvatcorporation.doubleclips;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * Peak normalize: finds the loudest sample of the part of a clip's sound that plays and returns the gain (dB) that brings it to
 * {@link #TARGET_DB} dBFS. It reads the clip's preview WAV (16-bit PCM), so the figure is that of the preview sound; the clip keeps it
 * as {@code audioNormalizeDb}, a plain number, so the preview and the export apply the same gain.
 */
public final class AudioNormalize {

    /** The peak the sound is brought to, a little under full scale so the preview's approximation can't clip. */
    public static final float TARGET_DB = -2f;

    private AudioNormalize() {}

    /** The gain in dB for the seconds [from, from + seconds) of {@code wav}, or NaN when the file can't be read or is silent there. */
    public static float measureGainDb(File wav, double from, double seconds) {
        if (wav == null || !wav.isFile()) return Float.NaN;
        try (RandomAccessFile f = new RandomAccessFile(wav, "r")) {
            long length = f.length();
            long pos = 12;
            int channels = 0, rate = 0;
            long dataStart = -1, dataBytes = 0;
            while (pos + 8 <= length) {
                f.seek(pos);
                byte[] chunk = new byte[8];
                f.readFully(chunk);
                String id = new String(chunk, 0, 4, java.nio.charset.StandardCharsets.US_ASCII);
                long size = (chunk[4] & 0xFFL) | (chunk[5] & 0xFFL) << 8 | (chunk[6] & 0xFFL) << 16 | (chunk[7] & 0xFFL) << 24;
                if (id.equals("fmt ")) {
                    byte[] fmt = new byte[16];
                    f.readFully(fmt);
                    channels = (fmt[2] & 0xFF) | (fmt[3] & 0xFF) << 8;
                    rate = (fmt[4] & 0xFF) | (fmt[5] & 0xFF) << 8 | (fmt[6] & 0xFF) << 16 | (fmt[7] & 0xFF) << 24;
                    int bits = (fmt[14] & 0xFF) | (fmt[15] & 0xFF) << 8;
                    if (bits != 16) return Float.NaN;
                } else if (id.equals("data")) {
                    dataStart = pos + 8;
                    long available = length - dataStart;
                    dataBytes = (size == 0 || size > available) ? available : size;
                    break;
                }
                pos += 8 + size + (size & 1);
            }
            if (dataStart < 0 || channels < 1 || rate <= 0) return Float.NaN;
            long frameBytes = 2L * channels;
            long first = Math.max(0, (long) (from * rate));
            long last = Math.min(dataBytes / frameBytes, (long) ((from + seconds) * rate) + 1);
            if (last <= first) return Float.NaN;
            f.seek(dataStart + first * frameBytes);
            byte[] buf = new byte[(int) (frameBytes * 8192)];
            int peak = 0;
            long remaining = (last - first) * frameBytes;
            while (remaining > 0) {
                int n = f.read(buf, 0, (int) Math.min(buf.length, remaining));
                if (n <= 0) break;
                for (int i = 0; i + 1 < n; i += 2) {
                    int v = (short) ((buf[i] & 0xFF) | (buf[i + 1] << 8));
                    int a = v < 0 ? -v : v;
                    if (a > peak) peak = a;
                }
                remaining -= n;
            }
            if (peak < 16) return Float.NaN; // silence
            double peakDb = 20.0 * Math.log10(peak / 32768.0);
            return (float) Math.max(AudioFx.GAIN_MIN_DB, Math.min(AudioFx.GAIN_MAX_DB, TARGET_DB - peakDb));
        } catch (IOException | RuntimeException e) {
            return Float.NaN;
        }
    }
}
