package com.vanvatcorporation.doubleclips.utils;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.FFmpegSession;
import com.arthenica.ffmpegkit.FFprobeKit;
import com.arthenica.ffmpegkit.MediaInformation;
import com.arthenica.ffmpegkit.MediaInformationSession;
import com.arthenica.ffmpegkit.ReturnCode;
import com.arthenica.ffmpegkit.StreamInformation;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.helper.IOHelper;
import com.vanvatcorporation.doubleclips.manager.LoggingManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * The video half of Remove Background ({@link BackgroundRemover} drives it): the alpha mask video of a clip, black and white,
 * white = keep, which the export joins to the picture with ffmpeg's alphamerge.
 *
 * <p>The model needs a good fraction of a second a frame on a phone, so a video is masked at {@link #MASK_FPS} frames a second at
 * most and on frames no larger than {@link #WORK_EDGE} (step 1, {@link #makeRaw}, kept as the raw mask); the finish
 * ({@link #finish}) applies the Edge settings and brush strokes to those frames and encodes the mask at the video's own size and
 * frame rate (alphamerge needs both to match), so mask and picture line up for the whole clip.
 */
public class VideoMaskGenerator {

    public interface Progress {
        void update(float fraction);
    }

    static final int MASK_FPS = 12;
    static final int WORK_EDGE = 512;

    /** The mask video of the clip: its cut-out path with a .mp4 extension. */
    public static String maskPath(EditingActivity.Clip clip, MainAreaScreen.ProjectData data) {
        return clip.getCutoutPath(data.getProjectPath()) + ".mp4";
    }

    /** Step 1: the model finds the subject in every work frame; the grey frames are kept in the raw folder. Blocking. */
    static void makeRaw(Context context, EditingActivity.Clip clip, MainAreaScreen.ProjectData data, BackgroundSegmenter segmenter, Progress progress) throws Exception {
        String videoPath = clip.getAbsolutePath(data);
        File rawDir = BackgroundRemover.rawOf(clip, data);
        File work = new File(rawDir.getParentFile(), rawDir.getName() + "_work");
        IOHelper.deleteDir(work);
        IOHelper.deleteDir(rawDir);
        IOHelper.createEmptyDirectories(work.getAbsolutePath());
        try {
            // The size the finished mask must have: what ffmpeg decodes the video to (turned upright, like the editor sees it)
            String firstFrame = new File(work, "first.png").getAbsolutePath();
            run("-y -i \"" + videoPath + "\" -frames:v 1 \"" + firstFrame + "\"");
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(firstFrame, bounds);
            int width = bounds.outWidth, height = bounds.outHeight;
            if (width <= 0 || height <= 0) throw new Exception(I18n.t("Could not read the video"));
            new File(firstFrame).delete();
            double sourceFps = readFps(videoPath);
            double maskFps = Math.min(sourceFps, MASK_FPS);

            // The frames the model looks at
            double scale = Math.min(1.0, WORK_EDGE / (double) Math.max(width, height));
            int workW = Math.max(2, (int) Math.round(width * scale) / 2 * 2);
            int workH = Math.max(2, (int) Math.round(height * scale) / 2 * 2);
            run("-y -i \"" + videoPath + "\" -vf \"fps=" + maskFps + ",scale=" + workW + ":" + workH + ":flags=area\" \""
                    + new File(work, "frame_%05d.png").getAbsolutePath() + "\"");
            File[] frames = work.listFiles((d, name) -> name.startsWith("frame_") && name.endsWith(".png"));
            if (frames == null || frames.length == 0) throw new Exception(I18n.t("No frames extracted"));
            Arrays.sort(frames, Comparator.comparing(File::getName));

            File tmp = new File(rawDir.getPath() + "_tmp");
            IOHelper.deleteDir(tmp);
            IOHelper.createEmptyDirectories(tmp.getAbsolutePath());
            for (int i = 0; i < frames.length; i++) {
                Bitmap frame = BitmapFactory.decodeFile(frames[i].getAbsolutePath());
                if (frame == null) throw new Exception("Could not read " + frames[i].getName());
                int w = frame.getWidth(), h = frame.getHeight();
                int[] pixels = new int[w * h];
                frame.getPixels(pixels, 0, w, 0, 0, w, h);
                frame.recycle();
                BackgroundRemover.saveGray(context, segmenter.mask(pixels, w, h), w, h, new File(tmp, frames[i].getName()).getAbsolutePath());
                progress.update((i + 1) / (float) frames.length);
            }
            try (FileOutputStream out = new FileOutputStream(new File(tmp, "info.txt"))) {
                out.write((width + " " + height + " " + sourceFps + " " + maskFps + " " + workW + " " + workH + "\n").getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(rawDir)) throw new IOException("Could not save the raw mask");
        } finally {
            IOHelper.deleteDir(work);
        }
    }

    /** Step 2: the raw frames with the clip's Edge settings and brush strokes, encoded as the mask video. Blocking. */
    static void finish(Context context, EditingActivity.Clip clip, MainAreaScreen.ProjectData data, Progress progress) throws Exception {
        if (BackgroundRemover.isManual(clip, data)) {
            finishManual(context, clip, data);
            progress.update(1f);
            return;
        }
        File rawDir = BackgroundRemover.rawOf(clip, data);
        String[] info = readText(new File(rawDir, "info.txt")).trim().split("\\s+");
        int width = Integer.parseInt(info[0]), height = Integer.parseInt(info[1]);
        double sourceFps = Double.parseDouble(info[2]), maskFps = Double.parseDouble(info[3]);
        File[] frames = rawDir.listFiles((d, name) -> name.startsWith("frame_") && name.endsWith(".png"));
        if (frames == null || frames.length == 0) throw new Exception(I18n.t("The raw mask has no frames"));
        Arrays.sort(frames, Comparator.comparing(File::getName));
        File work = new File(rawDir.getParentFile(), rawDir.getName() + "_finish");
        IOHelper.deleteDir(work);
        IOHelper.createEmptyDirectories(work.getAbsolutePath());
        try {
            int[] fitted = null;
            for (int i = 0; i < frames.length; i++) {
                Bitmap raw = BitmapFactory.decodeFile(frames[i].getAbsolutePath());
                if (raw == null) throw new Exception("Could not read " + frames[i].getName());
                int w = raw.getWidth(), h = raw.getHeight();
                float[] mask = BackgroundRemover.readGray(raw);
                raw.recycle();
                if (fitted == null) fitted = BackgroundRemover.strokesFitted(clip, data, w, h);
                mask = MaskEdge.apply(mask, w, h, clip.removeBackgroundFeather, clip.removeBackgroundShift, clip.removeBackgroundSharpness, fitted);
                BackgroundRemover.saveGray(context, mask, w, h, new File(work, frames[i].getName()).getAbsolutePath());
                progress.update(0.8f * (i + 1) / frames.length);
            }
            // The mask video: the video's own size and frame rate; the grey is stored as it is (full range, not squeezed to 16...235)
            String maskPath = maskPath(clip, data);
            LoggingManager.LogToPersistentDataPath(context, "Encoding mask video for " + clip.getAbsolutePath(data));
            run("-y -framerate " + maskFps + " -i \"" + new File(work, "frame_%05d.png").getAbsolutePath() + "\" -vf \"format=gray,scale=" + width + ":" + height
                    + ":flags=bicubic:in_range=full:out_range=full,format=yuv420p,fps=" + sourceFps + "\" -c:v libopenh264 -b:v 6M -color_range pc \"" + maskPath + "\"");
            progress.update(1f);
        } finally {
            IOHelper.deleteDir(work);
        }
    }

    /** Manual Remove Background of a video: one still mask (everything kept except the strokes), held for the whole length of the video. */
    private static void finishManual(Context context, EditingActivity.Clip clip, MainAreaScreen.ProjectData data) throws Exception {
        String videoPath = clip.getAbsolutePath(data);
        File folder = new File(clip.getCutoutPath(data.getProjectPath())).getParentFile();
        File work = new File(folder, "manual_mask_work");
        IOHelper.deleteDir(work);
        IOHelper.createEmptyDirectories(work.getAbsolutePath());
        try {
            // the video's own (upright) size, from one of its frames
            File frame = new File(work, "frame.png");
            frameAt(videoPath, 0, frame.getAbsolutePath());
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(frame.getAbsolutePath(), bounds);
            int width = bounds.outWidth, height = bounds.outHeight;
            if (width <= 0 || height <= 0) throw new Exception(I18n.t("Could not read the video"));
            double fps = readFps(videoPath);
            double duration = clip.originalDuration > 0 ? clip.originalDuration : readDuration(videoPath);
            if (duration <= 0) duration = 3600;

            Bitmap strokesBitmap = BitmapFactory.decodeFile(BackgroundRemover.strokesFile(clip, data).getAbsolutePath());
            if (strokesBitmap == null) throw new Exception(I18n.t("The brush strokes are unreadable"));
            int sw = strokesBitmap.getWidth(), sh = strokesBitmap.getHeight();
            strokesBitmap.recycle();
            float[] mask = new float[sw * sh];
            Arrays.fill(mask, 1f);
            mask = MaskEdge.apply(mask, sw, sh, clip.removeBackgroundFeather, clip.removeBackgroundShift, clip.removeBackgroundSharpness,
                    BackgroundRemover.strokesFitted(clip, data, sw, sh));
            File still = new File(work, "mask.png");
            BackgroundRemover.saveGray(context, mask, sw, sh, still.getAbsolutePath());
            run("-y -loop 1 -framerate " + fps + " -t " + String.format(java.util.Locale.US, "%.3f", duration + 1.0) + " -i \"" + still.getAbsolutePath()
                    + "\" -vf \"format=gray,scale=" + width + ":" + height + ":flags=bicubic:in_range=full:out_range=full,format=yuv420p,fps=" + fps
                    + "\" -c:v libopenh264 -b:v 6M -color_range pc \"" + maskPath(clip, data) + "\"");
        } finally {
            IOHelper.deleteDir(work);
        }
    }

    /** The video's length in seconds (0 when it can't be told). */
    static double readDuration(String videoPath) {
        try {
            MediaInformation information = FFprobeKit.getMediaInformation(videoPath).getMediaInformation();
            if (information != null && information.getDuration() != null) return Double.parseDouble(information.getDuration());
        } catch (RuntimeException ignored) {
            // unknown
        }
        return 0.0;
    }

    /** A small text file (java.nio.file.Files needs API 26, the app supports 24). */
    private static String readText(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** One upright frame of the clip's video at {@code seconds} (for the brush editor), written to {@code to}. Blocking. */
    public static void frameAt(String videoPath, double seconds, String to) throws Exception {
        run("-y -ss " + Math.max(0.0, seconds) + " -i \"" + videoPath + "\" -frames:v 1 \"" + to + "\"");
    }

    /** The video's average frame rate (ffprobe says "30000/1001"); 30 when it can't be told. */
    static double readFps(String videoPath) {
        try {
            MediaInformationSession session = FFprobeKit.getMediaInformation(videoPath);
            MediaInformation information = session.getMediaInformation();
            if (information != null) {
                List<StreamInformation> streams = information.getStreams();
                if (streams != null) for (StreamInformation stream : streams) {
                    if (!"video".equals(stream.getType())) continue;
                    String rate = stream.getAverageFrameRate();
                    if (rate == null) rate = stream.getRealFrameRate();
                    if (rate == null) continue;
                    String[] parts = rate.split("/");
                    double fps = parts.length == 2 ? Double.parseDouble(parts[0]) / Double.parseDouble(parts[1]) : Double.parseDouble(parts[0]);
                    if (fps >= 1 && fps <= 240) return fps;
                }
            }
        } catch (RuntimeException ignored) {
            // fall through to the default
        }
        return 30.0;
    }

    private static void run(String command) throws Exception {
        FFmpegSession session = FFmpegKit.execute(command);
        if (!ReturnCode.isSuccess(session.getReturnCode())) {
            String output = session.getOutput();
            throw new Exception("ffmpeg failed: " + (output == null ? "" : output.substring(Math.max(0, output.length() - 600))));
        }
    }
}
