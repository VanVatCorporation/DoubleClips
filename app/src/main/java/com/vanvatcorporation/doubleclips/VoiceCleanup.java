package com.vanvatcorporation.doubleclips;

import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.ReturnCode;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType;
import com.vanvatcorporation.doubleclips.constants.Constants;
import com.vanvatcorporation.doubleclips.voiceover.VoiceEnhancer;
import com.vanvatcorporation.doubleclips.voiceover.WavFiles;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Voice clean-up of an audio clip, or of the sound of a video clip (the Audio tab's "Voice clean-up": Off / Echo reduction / Enhance voice), same as Desktop's
 * data/editing/VoiceCleanup.java and iOS's VoiceCleanup.swift. JSON key {@code voiceCleanup}: "echo", "enhance", or absent.
 * <p>
 * Non-destructive: the clip's file is never touched; a cleaned copy {@code PreviewClips/<base>.vc-<mode>.wav} is made once in
 * the background from the clip's source and played (preview AND export) while the setting is on. A voiceover recorded with
 * the project audible also has {@code PreviewClips/<base>.vc-src.wav}, the take with the project's sound already taken out
 * (only possible while recording): copies are made from it when present. Copies are always made from the source, never from
 * another copy, so changing the mode never stacks passes. Noise reduction is skipped on such a clip (AudioDenoise.active).
 */
public final class VoiceCleanup {
    public static final String ECHO = "echo", ENHANCE = "enhance";
    private static final int RATE = 48000;
    private static final Set<String> making = ConcurrentHashMap.newKeySet();

    private VoiceCleanup() {}

    /** An audio clip, or a video that has sound. */
    public static boolean supports(Clip clip) {
        return clip != null && (clip.type == ClipType.AUDIO || (clip.type == ClipType.VIDEO && clip.isClipHasAudio()));
    }

    /** "echo", "enhance", or null (off, or a clip without sound). */
    public static String mode(Clip clip) {
        if (!supports(clip) || clip.voiceCleanup == null) return null;
        return ECHO.equals(clip.voiceCleanup) || ENHANCE.equals(clip.voiceCleanup) ? clip.voiceCleanup : null;
    }

    public static boolean active(Clip clip) {
        return mode(clip) != null;
    }

    private static String base(String projectPath, Clip clip) {
        String p = PreviewMedia.audioFile(projectPath, clip.getClipName()).getPath();
        int dot = p.lastIndexOf('.');
        return dot > 0 ? p.substring(0, dot) : p;
    }

    public static File sourceTake(String projectPath, Clip clip) {
        return new File(base(projectPath, clip) + ".vc-src.wav");
    }

    public static File copyFile(String projectPath, Clip clip, String mode) {
        return new File(base(projectPath, clip) + ".vc-" + mode + ".wav");
    }

    /** The cleaned copy the clip plays now, or null (off, or not made yet: the original plays). */
    public static File readyCopy(String projectPath, Clip clip) {
        String m = mode(clip);
        if (m == null || projectPath == null) return null;
        File f = copyFile(projectPath, clip, m);
        return f.isFile() && f.length() > 44 ? f : null;
    }

    /** Makes the missing copy off the calling thread; {@code done} runs (on that thread) once it can be played. */
    public static void ensure(String projectPath, Clip clip, Runnable done) {
        final String m = mode(clip);
        if (m == null || projectPath == null) return;
        if (readyCopy(projectPath, clip) != null) { if (done != null) done.run(); return; }
        final File out = copyFile(projectPath, clip, m);
        if (!making.add(out.getPath())) return;
        final File in = input(projectPath, clip);
        Thread t = new Thread(() -> {
            try {
                if (make(in, out, m) && done != null) done.run();
            } finally {
                making.remove(out.getPath());
            }
        }, "voice-cleanup");
        t.setDaemon(true);
        t.start();
    }

    /** The file the export reads for the clip (the copy is made now, on the calling thread, when missing), or null = the original. */
    public static String exportPath(String projectPath, Clip clip) {
        String m = mode(clip);
        if (m == null || projectPath == null) return null;
        File ready = readyCopy(projectPath, clip);
        if (ready != null) return ready.getPath();
        File out = copyFile(projectPath, clip, m);
        return make(input(projectPath, clip), out, m) ? out.getPath() : null;
    }

    private static File input(String projectPath, Clip clip) {
        File src = sourceTake(projectPath, clip);
        return src.isFile() ? src : new File(new File(projectPath, Constants.DEFAULT_CLIP_DIRECTORY), clip.getClipName());
    }

    private static boolean make(File in, File out, String mode) {
        if (!in.isFile()) return false;
        File decoded = new File(out.getPath() + ".in.wav");
        File tmp = new File(out.getPath() + ".tmp");
        try {
            String cmd = String.format(Locale.US, "-y -i \"%s\" -vn -ac 1 -ar %d -map_metadata -1 -bitexact -c:a pcm_s16le \"%s\"",
                    in.getPath(), RATE, decoded.getPath());
            if (!ReturnCode.isSuccess(FFmpegKit.execute(cmd).getReturnCode())) return false;
            float[] x = readMono16(decoded);
            if (x.length == 0) return false;
            VoiceEnhancer.Options options = ENHANCE.equals(mode) ? VoiceEnhancer.Options.enhance() : VoiceEnhancer.Options.echoCleanup();
            float[] y = VoiceEnhancer.process(x, RATE, options, null, null);
            WavFiles.writeMono16(tmp, y, RATE);
            //noinspection ResultOfMethodCallIgnored
            out.delete();
            return tmp.renameTo(out);
        } catch (Exception | OutOfMemoryError e) {
            return false;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            decoded.delete();
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    /** A 16-bit PCM mono WAV as floats (walks the chunks to "data"). */
    static float[] readMono16(File wav) throws Exception {
        try (RandomAccessFile f = new RandomAccessFile(wav, "r")) {
            byte[] head = new byte[12];
            f.readFully(head);
            long pos = 12;
            byte[] ch = new byte[8];
            while (pos + 8 <= f.length()) {
                f.seek(pos);
                f.readFully(ch);
                String id = new String(ch, 0, 4, "US-ASCII");
                long size = ByteBuffer.wrap(ch, 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt() & 0xFFFFFFFFL;
                if (id.equals("data")) {
                    long bytes = Math.min(size, f.length() - pos - 8);
                    byte[] data = new byte[(int) bytes];
                    f.readFully(data);
                    ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
                    float[] out = new float[data.length / 2];
                    for (int i = 0; i < out.length; i++) out[i] = b.getShort() / 32768f;
                    return out;
                }
                pos += 8 + size + (size & 1);
            }
        }
        return new float[0];
    }
}
