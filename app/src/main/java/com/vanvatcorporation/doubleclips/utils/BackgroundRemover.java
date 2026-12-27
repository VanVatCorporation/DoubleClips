package com.vanvatcorporation.doubleclips.utils;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.helper.IOHelper;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Remove Background, in two steps so the Edge sliders and the brush are quick to change:
 * <ol>
 *   <li><b>The model</b> (slow, once): finds the subject with the open source silueta model on ONNX Runtime
 *       ({@link BackgroundSegmenter}, {@link BackgroundModel}), not limited to people like the ML Kit selfie segmentation it
 *       replaced. What it found is kept as the RAW mask (a grey picture for a still, a folder of grey frames for a video).</li>
 *   <li><b>The finish</b> (quick, as often as needed): the raw mask goes through {@link MaskEdge} (the clip's Feather / Edge /
 *       Sharpness and the brush strokes of {@link #strokesFile}) and becomes the cut-out: a PNG with transparency for a still,
 *       a black-and-white mask video for a video ({@link VideoMaskGenerator}).</li>
 * </ol>
 * Work happens on one background thread, one clip at a time; the callbacks come from that thread (use runOnUiThread).
 */
public class BackgroundRemover {

    public interface Callback {
        /** 0 ... 100 of the whole job (the model download counts for the first part on first use). */
        void onProgress(int percent);
        void onSuccess();
        void onFailure(Exception e);
    }

    /** The longest side of the picture the model looks at, for a still. */
    static final int STILL_EDGE = 1024;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    private static File cutoutOf(EditingActivity.Clip clip, MainAreaScreen.ProjectData data) {
        return new File(clip.getCutoutPath(data.getProjectPath()));
    }

    static String stem(File cutout) {
        String name = cutout.getName();
        return name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : name;
    }

    /** The raw mask: a file for a still, a folder for a video. */
    public static File rawOf(EditingActivity.Clip clip, MainAreaScreen.ProjectData data) {
        File out = cutoutOf(clip, data);
        return new File(out.getParentFile(), stem(out) + (clip.type == EditingActivity.ClipType.VIDEO ? "_raw" : "_raw.png"));
    }

    /** The brush strokes: a PNG, red = erase, green = keep, the alpha is the strength; drawn on the clip's own picture. */
    public static File strokesFile(EditingActivity.Clip clip, MainAreaScreen.ProjectData data) {
        File out = cutoutOf(clip, data);
        return new File(out.getParentFile(), stem(out) + "_strokes.png");
    }

    /**
     * True when the cut-out is the clip's own brush work (Manual Remove Background): no model, everything is kept except where the
     * strokes erase. A clip with brush strokes is manual; one without, with the cut-out on, is automatic.
     */
    public static boolean isManual(EditingActivity.Clip clip, MainAreaScreen.ProjectData data) {
        return strokesFile(clip, data).isFile();
    }

    public static boolean rawExists(EditingActivity.Clip clip, MainAreaScreen.ProjectData data) {
        File raw = rawOf(clip, data);
        return clip.type == EditingActivity.ClipType.VIDEO ? new File(raw, "info.txt").isFile() : raw.isFile();
    }

    /** True when the clip's cut-out is already made. */
    public static boolean exists(EditingActivity.Clip clip, MainAreaScreen.ProjectData data) {
        File out = cutoutOf(clip, data);
        if (clip.type == EditingActivity.ClipType.VIDEO) return out.isFile() || new File(out.getPath() + ".mp4").isFile();
        return out.isFile();
    }

    /**
     * Makes the cut-out of a picture or video clip; when its raw mask is already there only the finish step runs (the Edge sliders
     * or the brush strokes changed). Runs on a background thread.
     */
    public static void run(Context context, EditingActivity.Clip clip, MainAreaScreen.ProjectData data, Callback callback) {
        final Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            try {
                IOHelper.createEmptyDirectories(cutoutOf(clip, data).getParent());
                final boolean manual = isManual(clip, data);
                if (!manual && !rawExists(clip, data)) {
                    boolean needsModel = !BackgroundModel.isReady(app);
                    final int modelShare = needsModel ? 12 : 0;
                    final int finishShare = 15;
                    File model = BackgroundModel.ensure(app, fraction -> callback.onProgress((int) (fraction * modelShare)));
                    final int span = 100 - modelShare - finishShare;
                    try (BackgroundSegmenter segmenter = new BackgroundSegmenter(model)) {
                        if (clip.type == EditingActivity.ClipType.VIDEO) {
                            VideoMaskGenerator.makeRaw(app, clip, data, segmenter, f -> callback.onProgress(modelShare + (int) (f * span)));
                        } else {
                            makeRawImage(app, clip, data, segmenter);
                        }
                    }
                    callback.onProgress(100 - finishShare);
                }
                if (clip.type == EditingActivity.ClipType.VIDEO) VideoMaskGenerator.finish(app, clip, data, f -> callback.onProgress(85 + (int) (f * 15)));
                else finishImage(app, clip, data);
                callback.onProgress(100);
                callback.onSuccess();
            } catch (Throwable e) {
                callback.onFailure(e instanceof Exception ? (Exception) e : new Exception(e));
            }
        });
    }

    // ───────────────────────────── a still ─────────────────────────────

    private static void makeRawImage(Context context, EditingActivity.Clip clip, MainAreaScreen.ProjectData data, BackgroundSegmenter segmenter) throws Exception {
        Bitmap source = IOHelper.loadBitmap(clip.getAbsolutePath(data));
        if (source == null) throw new Exception(I18n.t("Could not read the picture"));
        int width = source.getWidth(), height = source.getHeight();
        double scale = Math.min(1.0, STILL_EDGE / (double) Math.max(width, height));
        Bitmap work = scale < 1.0
                ? Bitmap.createScaledBitmap(source, Math.max(1, (int) Math.round(width * scale)), Math.max(1, (int) Math.round(height * scale)), true)
                : source;
        try {
            int w = work.getWidth(), h = work.getHeight();
            int[] pixels = new int[w * h];
            work.getPixels(pixels, 0, w, 0, 0, w, h);
            saveGray(context, segmenter.mask(pixels, w, h), w, h, rawOf(clip, data).getAbsolutePath());
        } finally {
            if (work != source) work.recycle();
            source.recycle();
        }
    }

    private static void finishImage(Context context, EditingActivity.Clip clip, MainAreaScreen.ProjectData data) throws Exception {
        int mw, mh;
        float[] mask;
        if (isManual(clip, data)) {
            // Manual: everything is kept (a white mask as large as the strokes' picture); the brush erases what it marked
            Bitmap strokesBitmap = BitmapFactory.decodeFile(strokesFile(clip, data).getAbsolutePath());
            if (strokesBitmap == null) throw new Exception(I18n.t("The brush strokes are unreadable"));
            mw = strokesBitmap.getWidth();
            mh = strokesBitmap.getHeight();
            strokesBitmap.recycle();
            mask = new float[mw * mh];
            java.util.Arrays.fill(mask, 1f);
        } else {
            Bitmap rawBitmap = BitmapFactory.decodeFile(rawOf(clip, data).getAbsolutePath());
            if (rawBitmap == null) throw new Exception(I18n.t("The raw mask is unreadable"));
            mw = rawBitmap.getWidth();
            mh = rawBitmap.getHeight();
            mask = readGray(rawBitmap);
            rawBitmap.recycle();
        }
        mask = MaskEdge.apply(mask, mw, mh, clip.removeBackgroundFeather, clip.removeBackgroundShift, clip.removeBackgroundSharpness,
                strokesFitted(clip, data, mw, mh));

        Bitmap source = IOHelper.loadBitmap(clip.getAbsolutePath(data));
        if (source == null) throw new Exception(I18n.t("Could not read the picture"));
        int width = source.getWidth(), height = source.getHeight();
        Bitmap result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            source.getPixels(row, 0, width, 0, y, width, 1);
            float fy = Math.max(0f, Math.min(mh - 1f, (y + 0.5f) * mh / height - 0.5f));
            int y0 = (int) fy;
            int y1 = Math.min(mh - 1, y0 + 1);
            float ty = fy - y0;
            for (int x = 0; x < width; x++) {
                float fx = Math.max(0f, Math.min(mw - 1f, (x + 0.5f) * mw / width - 0.5f));
                int x0 = (int) fx;
                int x1 = Math.min(mw - 1, x0 + 1);
                float tx = fx - x0;
                float top = mask[y0 * mw + x0] * (1 - tx) + mask[y0 * mw + x1] * tx;
                float bottom = mask[y1 * mw + x0] * (1 - tx) + mask[y1 * mw + x1] * tx;
                int alpha = Math.round(Math.max(0f, Math.min(1f, top * (1 - ty) + bottom * ty)) * 255f);
                int c = row[x];
                row[x] = Color.argb(alpha, Color.red(c), Color.green(c), Color.blue(c));
            }
            result.setPixels(row, 0, width, 0, y, width, 1);
        }
        source.recycle();
        IOHelper.saveBitmap(context, result, cutoutOf(clip, data).getAbsolutePath());
        result.recycle();
    }

    // ───────────────────────────── shared ─────────────────────────────

    /** The saved brush strokes brought to {@code width * height}, or null when there are none. */
    static int[] strokesFitted(EditingActivity.Clip clip, MainAreaScreen.ProjectData data, int width, int height) {
        File file = strokesFile(clip, data);
        if (!file.isFile()) return null;
        Bitmap strokes = BitmapFactory.decodeFile(file.getAbsolutePath());
        if (strokes == null) return null;
        int sw = strokes.getWidth(), sh = strokes.getHeight();
        int[] pixels = new int[sw * sh];
        strokes.getPixels(pixels, 0, sw, 0, 0, sw, sh);
        strokes.recycle();
        return MaskEdge.fitStrokes(pixels, sw, sh, width, height);
    }

    static void saveGray(Context context, float[] mask, int w, int h, String path) {
        int[] pixels = new int[w * h];
        for (int i = 0; i < pixels.length; i++) {
            int gray = Math.round(Math.max(0f, Math.min(1f, mask[i])) * 255f);
            pixels[i] = Color.rgb(gray, gray, gray);
        }
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h);
        IOHelper.saveBitmap(context, bitmap, path);
        bitmap.recycle();
    }

    static float[] readGray(Bitmap bitmap) {
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        int[] pixels = new int[w * h];
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
        float[] out = new float[pixels.length];
        for (int i = 0; i < out.length; i++) out[i] = (pixels[i] & 0xFF) / 255f;
        return out;
    }
}
