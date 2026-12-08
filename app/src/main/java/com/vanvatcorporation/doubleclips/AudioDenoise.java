package com.vanvatcorporation.doubleclips;

import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.ReturnCode;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;

import java.io.File;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Noise reduction: a clip with {@code audioDenoise} on has its sound passed through FFmpeg's {@code afftdn} (an FFT denoiser that
 * follows the noise by itself) by {@code audioDenoiseDb} dB. The export puts the filter in the clip's audio graph; the preview plays a
 * copy of the clip's preview WAV made with the SAME filter, so what you hear is what you export. The copy is named after the strength.
 * Same as Desktop.
 */
public final class AudioDenoise {
    public static final float MIN_DB = 6f, MAX_DB = 30f, DEFAULT_DB = 12f;
    private static final String NOISE_FLOOR = "-35";
    private static final Set<String> making = ConcurrentHashMap.newKeySet();

    private AudioDenoise() {}

    public static boolean active(Clip clip) {
        // a voice clean-up already takes the noise out (and the clip plays its cleaned copy): no second pass
        return clip != null && clip.audioDenoise && !VoiceCleanup.active(clip);
    }

    public static float strength(Clip clip) {
        float v = clip.audioDenoiseDb;
        return Math.max(MIN_DB, Math.min(MAX_DB, v <= 0f ? DEFAULT_DB : v));
    }

    /** The filter, ending with a comma, or "" when off. It goes first in the clip's chain (right after the trim / speed). */
    public static String ffmpegStage(Clip clip) {
        if (!active(clip)) return "";
        return String.format(Locale.US, "afftdn=nr=%.1f:nf=%s:tn=1,", strength(clip), NOISE_FLOOR);
    }

    /** The denoised twin of a preview WAV (it may not exist yet: see {@link #ensure}). */
    public static File copyFileOf(File wav, Clip clip) {
        String name = wav.getName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        return new File(wav.getParentFile(), base + String.format(Locale.US, ".dn%d.wav", Math.round(strength(clip))));
    }

    /** The denoised copy when the clip has it on and it is made, else null (the plain preview WAV plays). */
    public static File readyCopy(File wav, Clip clip) {
        if (!active(clip) || wav == null || !wav.isFile()) return null;
        File f = copyFileOf(wav, clip);
        return f.isFile() && f.length() > 44 && f.lastModified() >= wav.lastModified() ? f : null;
    }

    /** Makes the copy off the calling thread when it is missing; {@code done} runs (on the worker thread) once it exists. */
    public static void ensure(File wav, Clip clip, Runnable done) {
        if (!active(clip) || wav == null || !wav.isFile()) return;
        final File out = copyFileOf(wav, clip);
        if (readyCopy(wav, clip) != null) { if (done != null) done.run(); return; }
        if (!making.add(out.getPath())) return;                       // already being made
        final float nr = strength(clip);
        Thread t = new Thread(() -> {
            File tmp = new File(out.getPath() + ".tmp.wav");
            try {
                String cmd = String.format(Locale.US, "-y -i \"%s\" -af afftdn=nr=%.1f:nf=%s:tn=1 -c:a pcm_s16le \"%s\"",
                        wav.getPath(), nr, NOISE_FLOOR, tmp.getPath());
                if (ReturnCode.isSuccess(FFmpegKit.execute(cmd).getReturnCode()) && tmp.isFile() && tmp.renameTo(out) && done != null) done.run();
            } catch (RuntimeException ignored) {
            } finally {
                if (tmp.isFile()) //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                making.remove(out.getPath());
            }
        }, "denoise-copy");
        t.setDaemon(true);
        t.start();
    }
}
