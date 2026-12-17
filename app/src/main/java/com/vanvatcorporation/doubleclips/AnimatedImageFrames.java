package com.vanvatcorporation.doubleclips;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLUtils;

import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.ReturnCode;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Animated images (GIF, animated PNG / WebP) as a clip: the file is turned once into a numbered PNG sequence by FFmpeg (a plain
 * decode job, cached in the app cache folder), then {@link Player} shows the frame for the time, looping. Used by the live preview
 * and the OpenGL export, so both play the same frames. A file that is not an animation is left to the still-image path.
 */
public final class AnimatedImageFrames {
    public static final int FPS = 20;
    private static final int MAX_SECONDS = 60;
    private static final ExecutorService PREPARE = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "animated-image-prepare");
        t.setDaemon(true);
        return t;
    });

    private AnimatedImageFrames() {}

    // ---- detection (on the file's own bytes) ----------------------------------------------------------------

    public static boolean isAnimated(String path) {
        if (path == null) return false;
        File f = new File(path);
        if (!f.isFile()) return false;
        String lower = path.toLowerCase(Locale.ROOT);
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            if (lower.endsWith(".gif")) return gifHasManyFrames(r);
            if (lower.endsWith(".png") || lower.endsWith(".apng")) return pngHasAnimationChunk(r);
            if (lower.endsWith(".webp")) {
                byte[] h = new byte[32];
                int n = r.read(h);
                return n >= 21 && h[0] == 'R' && h[1] == 'I' && h[8] == 'W' && h[12] == 'V' && h[13] == 'P' && h[14] == '8' && h[15] == 'X'
                        && (h[20] & 0x02) != 0;
            }
        } catch (IOException ignored) { }
        return false;
    }

    private static boolean gifHasManyFrames(RandomAccessFile r) throws IOException {
        byte[] head = new byte[13];
        if (r.read(head) < 13 || head[0] != 'G' || head[1] != 'I' || head[2] != 'F') return false;
        int flags = head[10] & 0xFF;
        if ((flags & 0x80) != 0) r.skipBytes(3 * (1 << ((flags & 7) + 1)));
        int images = 0;
        while (r.getFilePointer() < r.length()) {
            int b = r.read();
            if (b == 0x3B || b < 0) break;
            if (b == 0x21) {
                r.read();
                skipSubBlocks(r);
            } else if (b == 0x2C) {
                byte[] d = new byte[9];
                r.readFully(d);
                if ((d[8] & 0x80) != 0) r.skipBytes(3 * (1 << ((d[8] & 7) + 1)));
                r.read();
                skipSubBlocks(r);
                if (++images >= 2) return true;
            } else break;
        }
        return false;
    }

    private static void skipSubBlocks(RandomAccessFile r) throws IOException {
        int size;
        while ((size = r.read()) > 0) r.skipBytes(size);
    }

    private static boolean pngHasAnimationChunk(RandomAccessFile r) throws IOException {
        byte[] sig = new byte[8];
        if (r.read(sig) < 8 || sig[1] != 'P' || sig[2] != 'N' || sig[3] != 'G') return false;
        byte[] c = new byte[8];
        while (r.getFilePointer() + 8 <= r.length()) {
            r.readFully(c);
            long len = ((c[0] & 0xFFL) << 24) | ((c[1] & 0xFF) << 16) | ((c[2] & 0xFF) << 8) | (c[3] & 0xFF);
            String type = new String(c, 4, 4, java.nio.charset.StandardCharsets.US_ASCII);
            if (type.equals("acTL")) return true;
            if (type.equals("IDAT") || type.equals("IEND")) return false;
            r.seek(r.getFilePointer() + len + 4);
        }
        return false;
    }

    // ---- frames on disk ---------------------------------------------------------------------------------------

    private static File cacheDirFor(String path) {
        File f = new File(path);
        String key = Integer.toHexString((f.getPath() + "|" + f.lastModified() + "|" + f.length()).hashCode());
        return new File(new File(System.getProperty("java.io.tmpdir", "/data/local/tmp"), "animated_images"), key);
    }

    /** Makes (or finds) the frame sequence; returns the frame count, 0 when it could not be made. Blocking. */
    static int ensureFrames(String path, File dir) {
        File info = new File(dir, "info.txt");
        try {
            if (info.isFile()) {
                String text = new String(java.nio.file.Files.readAllBytes(info.toPath())).trim();
                int n = Integer.parseInt(text);
                if (n > 1) return n;
            }
        } catch (IOException | RuntimeException ignored) { }
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        String cmd = "-y -i \"" + path + "\" -t " + MAX_SECONDS + " -vf \"fps=" + FPS + ",scale='min(960,iw)':-2\" -start_number 0 \""
                + new File(dir, "f%05d.png").getPath() + "\"";
        if (!ReturnCode.isSuccess(FFmpegKit.execute(cmd).getReturnCode())) return 0;
        int n = 0;
        while (new File(dir, String.format(Locale.US, "f%05d.png", n)).isFile()) n++;
        if (n < 2) return 0;
        try {
            java.nio.file.Files.write(info.toPath(), String.valueOf(n).getBytes());
        } catch (IOException ignored) { }
        return n;
    }

    /** One animated clip's playback: prepare off the GL thread (or blocking), then {@link #textureAt} on the GL thread. */
    public static final class Player {
        private final String path;
        private final File dir;
        private volatile int count;          // 0 = not ready yet
        private volatile boolean failed;
        private int texture = 0, lastIndex = -1;

        private Player(String path) {
            this.path = path;
            this.dir = cacheDirFor(path);
        }

        /** Starts preparing in the background (the live preview must never wait). */
        public static Player startAsync(String path) {
            Player p = new Player(path);
            PREPARE.execute(p::prepare);
            return p;
        }

        /** Prepares now (the export runs on its own thread). */
        public static Player startBlocking(String path) {
            Player p = new Player(path);
            p.prepare();
            return p;
        }

        private void prepare() {
            int n = ensureFrames(path, dir);
            if (n < 2) failed = true; else count = n;
        }

        public boolean isFailed() { return failed; }

        public double loopSeconds() { return count / (double) FPS; }

        /** GL thread. The texture of the frame to show {@code seconds} into the clip, or 0 when the animation isn't ready. */
        public int textureAt(double seconds) {
            int n = count;
            if (n < 2) return 0;
            int index = (int) (Math.floor(Math.max(0, seconds) * FPS + 1e-6) % n);
            if (texture != 0 && index == lastIndex) return texture;
            Bitmap bitmap = BitmapFactory.decodeFile(new File(dir, String.format(Locale.US, "f%05d.png", index)).getPath());
            if (bitmap == null) return texture;      // keep showing the last frame
            try {
                if (texture == 0) {
                    int[] tex = new int[1];
                    GLES20.glGenTextures(1, tex, 0);
                    texture = tex[0];
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
                    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
                    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
                    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
                    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
                } else {
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
                }
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
                lastIndex = index;
            } finally {
                bitmap.recycle();
            }
            return texture;
        }

        /** GL thread. */
        public void release() {
            if (texture != 0) {
                GLES20.glDeleteTextures(1, new int[]{texture}, 0);
                texture = 0;
            }
            lastIndex = -1;
        }
    }
}
