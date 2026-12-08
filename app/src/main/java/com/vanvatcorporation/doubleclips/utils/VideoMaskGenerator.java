package com.vanvatcorporation.doubleclips.utils;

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
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Makes the alpha mask video of a clip (Remove Background) with the open source silueta model ({@link BackgroundSegmenter}):
 * a black-and-white video, white = keep, that the export joins to the picture with ffmpeg's alphamerge.
 *
 * <p>The model needs a good fraction of a second a frame on a phone, so a video is masked at {@link #MASK_FPS} frames a second at
 * most and on frames no larger than {@link #WORK_EDGE}; the mask is then enlarged and held to the video's own size and frame
 * rate when it is encoded (alphamerge needs both to match), so mask and picture line up for the whole clip.
 */
public class VideoMaskGenerator {

    public interface Callback {
        /** Whole job, {@code current} out of {@code total} (the model download counts for the first part on first use). */
        void onProgress(int current, int total);
        void onSuccess(String maskPath);
        void onFailure(Exception e);
    }

    static final int MASK_FPS = 12;
    static final int WORK_EDGE = 512;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    /**
     * Generates the mask video (grayscale) of the given clip, at the clip's cut-out path with a .mp4 extension. Runs on a
     * background thread; the callbacks come from it.
     */
    public static void generateMask(Context context, EditingActivity.Clip clip, MainAreaScreen.ProjectData data, Callback callback) {
        final Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            String tempDir = IOHelper.CombinePath(data.getProjectPath(), "temp_masks", clip.getClipName().replace(".", "_"));
            try {
                String maskPath = clip.getCutoutPath(data.getProjectPath()) + ".mp4";
                makeMask(app, clip.getAbsolutePath(data), maskPath, tempDir, callback);
                callback.onSuccess(maskPath);
            } catch (Throwable e) {
                callback.onFailure(e instanceof Exception ? (Exception) e : new Exception(e));
            } finally {
                IOHelper.deleteDir(tempDir);
            }
        });
    }

    private static void makeMask(Context context, String videoPath, String maskPath, String tempDir, Callback callback) throws Exception {
        final int total = 100;
        boolean needsModel = !BackgroundModel.isReady(context);
        final int modelShare = needsModel ? 15 : 0;
        File model = BackgroundModel.ensure(context, fraction -> callback.onProgress((int) (fraction * modelShare), total));

        IOHelper.createEmptyDirectories(tempDir);
        IOHelper.deleteFilesInDir(tempDir); // clean up if a previous run failed
        IOHelper.createEmptyDirectories(new File(maskPath).getParent());

        // The size the finished mask must have: what ffmpeg decodes the video to (turned upright, like the editor sees it)
        String firstFrame = tempDir + "/first.png";
        run("-y -i \"" + videoPath + "\" -frames:v 1 \"" + firstFrame + "\"");
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(firstFrame, bounds);
        int width = bounds.outWidth, height = bounds.outHeight;
        if (width <= 0 || height <= 0) throw new Exception("Could not read the video");
        new File(firstFrame).delete();
        double sourceFps = readFps(videoPath);
        double maskFps = Math.min(sourceFps, MASK_FPS);

        // The frames the model looks at
        double scale = Math.min(1.0, WORK_EDGE / (double) Math.max(width, height));
        int workW = Math.max(2, (int) Math.round(width * scale) / 2 * 2);
        int workH = Math.max(2, (int) Math.round(height * scale) / 2 * 2);
        String pattern = tempDir + "/frame_%05d.png";
        run("-y -i \"" + videoPath + "\" -vf \"fps=" + maskFps + ",scale=" + workW + ":" + workH + ":flags=area\" \"" + pattern + "\"");
        File[] frames = new File(tempDir).listFiles((d, name) -> name.startsWith("frame_") && name.endsWith(".png"));
        if (frames == null || frames.length == 0) throw new Exception("No frames extracted");
        Arrays.sort(frames, Comparator.comparing(File::getName));

        try (BackgroundSegmenter segmenter = new BackgroundSegmenter(model)) {
            for (int i = 0; i < frames.length; i++) {
                Bitmap frame = IOHelper.loadBitmap(frames[i].getAbsolutePath());
                if (frame == null) throw new Exception("Could not read " + frames[i].getName());
                Bitmap mask = BackgroundRemover.grayMask(segmenter, frame);
                frame.recycle();
                IOHelper.saveBitmap(context, mask, frames[i].getAbsolutePath());
                mask.recycle();
                callback.onProgress(modelShare + (int) ((total - modelShare - 10) * (i + 1) / (double) frames.length), total);
            }
        }

        // The mask video: the video's own size and frame rate; the grey is stored as it is (full range, not squeezed to 16...235)
        LoggingManager.LogToPersistentDataPath(context, "Encoding mask video for " + videoPath);
        run("-y -framerate " + maskFps + " -i \"" + pattern + "\" -vf \"format=gray,scale=" + width + ":" + height
                + ":flags=bicubic:in_range=full:out_range=full,format=yuv420p,fps=" + sourceFps + "\" -c:v libopenh264 -b:v 6M -color_range pc -y \"" + maskPath + "\"");
        callback.onProgress(total, total);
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
