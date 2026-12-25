package com.vanvatcorporation.doubleclips;

import java.io.File;
import java.util.Locale;

/**
 * The file an export ends in. Both engines make an H.264 picture first; the last step (one more ffmpeg task) puts it into the
 * chosen container without encoding it again, or turns it into a GIF. The audio formats never draw a picture: only the sound is
 * mixed. The same file is in the Desktop and the Android app (iOS: ExportFormat.swift). Plain Java.
 *
 * <p>Saved in the project's settings as {@link #ext} ({@code exportFormat}), so a project keeps its format on every platform.
 */
public enum ExportFormat {

    MP4("mp4", "video/mp4", "MP4 \u00B7 H.264 + AAC"),
    MOV("mov", "video/quicktime", "MOV \u00B7 H.264 + AAC"),
    MKV("mkv", "video/x-matroska", "MKV \u00B7 H.264 + AAC"),
    AVI("avi", "video/x-msvideo", "AVI \u00B7 H.264 + MP3"),     // players expect MP3 in an .avi, few read AAC there
    GIF("gif", "image/gif", "GIF"),
    MP3("mp3", "audio/mpeg", "MP3"),
    M4A("m4a", "audio/mp4", "M4A \u00B7 AAC"),
    WAV("wav", "audio/x-wav", "WAV");

    public final String ext;
    public final String mime;
    /** What the format picker shows. */
    public final String label;

    ExportFormat(String ext, String mime, String label) {
        this.ext = ext;
        this.mime = mime;
        this.label = label;
    }

    @Override public String toString() { return label; }

    /** The format saved in a project; MP4 for a project without one, or with one this build doesn't know. */
    public static ExportFormat of(String saved) {
        for (ExportFormat f : values()) if (f.ext.equalsIgnoreCase(saved)) return f;
        return MP4;
    }

    /** Only the sound: nothing is rendered. */
    public boolean isAudioOnly() { return this == MP3 || this == M4A || this == WAV; }
    public boolean isGif() { return this == GIF; }
    /** An H.264 picture in a container. */
    public boolean isVideo() { return !isAudioOnly() && !isGif(); }
    public boolean hasSound() { return !isGif(); }

    /** The finished file in the project's folder, before the user says where it goes. */
    public File fileIn(String projectPath) { return new File(projectPath, "export." + ext); }

    /** A finished export still waiting in the project's folder, or null. */
    public static ExportFormat waitingIn(String projectPath) {
        for (ExportFormat f : values()) if (f.fileIn(projectPath).isFile()) return f;
        return null;
    }

    // ---- the last step ----------------------------------------------------------------------------------------

    private static final String AAC = "-c:a aac -b:a 192k";
    private static final String MP3_AUDIO = "-c:a libmp3lame -b:a 192k";

    private String audioCodec() {
        switch (this) {
            case AVI:
            case MP3: return MP3_AUDIO;
            case WAV: return "-c:a pcm_s16le";
            default:  return AAC;
        }
    }

    /**
     * What the container wants besides the streams: an index at the front; for .avi the H.264 form and name its players know, and
     * the frame rate, which would otherwise be the source's clock (600 fps, nearly all of them empty).
     */
    private String containerOptions(int fps) {
        switch (this) {
            case MP4:
            case MOV:
            case M4A: return " -movflags +faststart";
            case AVI: return " -r " + fps + " -bsf:v h264_mp4toannexb -tag:v H264";
            default:  return "";
        }
    }

    private static String q(String path) { return "\"" + path + "\""; }

    /** The rendered picture (no sound in it) and the mixed sound, or null for a silent project, into this container. */
    public String muxCommand(String videoOnly, String mixedWav, String out, int fps) {
        if (mixedWav == null) return "-y -i " + q(videoOnly) + " -map 0:v:0 -c:v copy" + containerOptions(fps) + " " + q(out);
        // No -shortest: the mix is as long as the timeline, and Android's FFmpeg lost half the sound of an .mkv or .avi with it.
        return "-y -i " + q(videoOnly) + " -i " + q(mixedWav) + " -map 0:v:0 -map 1:a:0 -c:v copy " + audioCodec()
                + containerOptions(fps) + " " + q(out);
    }

    /** A finished .mp4 (H.264 + AAC, the FFmpeg engine's result) into this container: nothing is encoded again, except the sound of an .avi. */
    public String remuxCommand(String mp4, String out, int fps) {
        return "-y -i " + q(mp4) + " -map 0:v:0 -map 0:a:0? -c:v copy " + (this == AVI ? MP3_AUDIO : "-c:a copy") + containerOptions(fps) + " " + q(out);
    }

    /** The mixed sound into this audio file. */
    public String audioCommand(String mixedWav, String out) {
        return "-y -i " + q(mixedWav) + " -vn " + audioCodec() + containerOptions(0) + " " + q(out);
    }

    // ---- GIF ---------------------------------------------------------------------------------------------------

    /** How big a GIF gets. The number is the picture's short side; a smaller project keeps its own size. */
    public enum GifSize {
        SMALL("small", 240, 10), MEDIUM("medium", 360, 15), LARGE("large", 540, 20), FULL("full", 0, 25);

        public final String id;
        private final int shortSide;
        private final int maxFps;

        GifSize(String id, int shortSide, int maxFps) {
            this.id = id;
            this.shortSide = shortSide;
            this.maxFps = maxFps;
        }

        public static GifSize of(String saved) {
            for (GifSize s : values()) if (s.id.equals(saved)) return s;
            return MEDIUM;
        }

        private double scale(int width, int height) {
            int side = Math.max(1, Math.min(width, height));
            return shortSide == 0 || side <= shortSide ? 1 : (double) shortSide / side;
        }

        public int width(int width, int height) { return Math.max(1, (int) Math.round(width * scale(width, height))); }
        public int height(int width, int height) { return Math.max(1, (int) Math.round(height * scale(width, height))); }
        public int fps(int projectFps) { return Math.max(1, Math.min(projectFps, maxFps)); }
        public String describe(int width, int height, int projectFps) {
            return width(width, height) + " \u00D7 " + height(width, height) + ", " + fps(projectFps) + " fps";
        }

        private String filter(int width, int height, int projectFps) {
            return String.format(Locale.US, "fps=%d,scale=%d:%d:flags=lanczos", fps(projectFps), width(width, height), height(width, height));
        }
    }

    /**
     * A GIF has 256 colors, so they are picked from the whole video first. Two commands instead of one with a split: that one
     * would keep every frame in memory until the colors are known.
     */
    public static String gifPaletteCommand(String video, String palettePng, GifSize size, int width, int height, int fps) {
        return "-y -i " + q(video) + " -an -vf \"" + size.filter(width, height, fps) + ",palettegen=stats_mode=diff\" -frames:v 1 -update 1 " + q(palettePng);
    }

    public static String gifCommand(String video, String palettePng, String out, GifSize size, int width, int height, int fps) {
        return "-y -i " + q(video) + " -i " + q(palettePng) + " -an -filter_complex \"[0:v]" + size.filter(width, height, fps)
                + "[v];[v][1:v]paletteuse=dither=bayer:bayer_scale=4:diff_mode=rectangle\" -loop 0 " + q(out);
    }

    // ---- size -------------------------------------------------------------------------------------------------

    /**
     * The estimated size of the file. {@code videoFileBytes} is the estimate for the project as a video ({@link ExportEstimate});
     * the containers add next to nothing to it.
     */
    public long estimateBytes(long videoFileBytes, double seconds, GifSize size, int width, int height, int fps) {
        double s = Math.max(0, seconds);
        switch (this) {
            case MP3:
            case M4A: return (long) (192_000 / 8.0 * s);
            case WAV: return (long) (44_100 * 4 * s) + 44;
            case GIF: return (long) (GIF_BYTES_PER_PIXEL * size.width(width, height) * size.height(width, height) * size.fps(fps) * s);
            default:  return videoFileBytes;
        }
    }

    /** Ordinary footage; a still picture or a flat drawing needs far less. */
    private static final double GIF_BYTES_PER_PIXEL = 0.45;
}
