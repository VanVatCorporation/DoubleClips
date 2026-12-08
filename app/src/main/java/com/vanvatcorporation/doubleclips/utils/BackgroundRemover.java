package com.vanvatcorporation.doubleclips.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Remove Background for pictures: finds the foreground with the open source silueta model on ONNX Runtime
 * ({@link BackgroundSegmenter}, {@link BackgroundModel}) and makes everything else transparent. Unlike the ML Kit selfie
 * segmentation it replaced it is not limited to people (animals, products, objects), and nothing in it is proprietary.
 *
 * <p>Work happens on one background thread, one picture at a time; the callbacks come from that thread (use runOnUiThread).
 */
public class BackgroundRemover {

    public interface Callback {
        /** 0 ... 100 while the model is downloaded (first use only). */
        default void onProgress(int percent) {}
        void onSuccess(Bitmap result);
        void onFailure(Exception e);
    }

    /** The model is run on a copy no larger than this; the result is enlarged to the full picture (the model sees 320x320 anyway). */
    private static final int WORK_EDGE = 1024;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    /** The picture with its background transparent. */
    public static void removeBackground(Context context, Bitmap source, Callback callback) {
        final Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            try {
                File model = BackgroundModel.ensure(app, fraction -> callback.onProgress((int) (fraction * 100)));
                try (BackgroundSegmenter segmenter = new BackgroundSegmenter(model)) {
                    callback.onSuccess(cutOut(segmenter, source));
                }
            } catch (Throwable e) {
                callback.onFailure(e instanceof Exception ? (Exception) e : new Exception(e));
            }
        });
    }

    /** Blocking: the picture with its background transparent. */
    static Bitmap cutOut(BackgroundSegmenter segmenter, Bitmap source) throws Exception {
        int width = source.getWidth(), height = source.getHeight();
        float[] small = smallMask(segmenter, source);
        int mw = smallWidth, mh = smallHeight;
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
                float top = small[y0 * mw + x0] * (1 - tx) + small[y0 * mw + x1] * tx;
                float bottom = small[y1 * mw + x0] * (1 - tx) + small[y1 * mw + x1] * tx;
                int alpha = Math.round(Math.max(0f, Math.min(1f, top * (1 - ty) + bottom * ty)) * 255f);
                int c = row[x];
                row[x] = Color.argb(alpha, Color.red(c), Color.green(c), Color.blue(c));
            }
            result.setPixels(row, 0, width, 0, y, width, 1);
        }
        return result;
    }

    // the size of the mask smallMask() last returned (the worker thread is single, so one pair is enough)
    private static int smallWidth, smallHeight;

    private static float[] smallMask(BackgroundSegmenter segmenter, Bitmap source) throws Exception {
        int width = source.getWidth(), height = source.getHeight();
        double scale = Math.min(1.0, WORK_EDGE / (double) Math.max(width, height));
        Bitmap work = scale < 1.0
                ? Bitmap.createScaledBitmap(source, Math.max(1, (int) Math.round(width * scale)), Math.max(1, (int) Math.round(height * scale)), true)
                : source;
        try {
            int w = work.getWidth(), h = work.getHeight();
            int[] pixels = new int[w * h];
            work.getPixels(pixels, 0, w, 0, 0, w, h);
            float[] mask = segmenter.mask(pixels, w, h);
            smallWidth = w;
            smallHeight = h;
            return mask;
        } finally {
            if (work != source) work.recycle();
        }
    }

    /** Blocking: a grayscale mask of the picture, white = subject, black = background, at the picture's own size. */
    static Bitmap grayMask(BackgroundSegmenter segmenter, Bitmap source) throws Exception {
        int w = source.getWidth(), h = source.getHeight();
        int[] pixels = new int[w * h];
        source.getPixels(pixels, 0, w, 0, 0, w, h);
        float[] alpha = segmenter.mask(pixels, w, h);
        for (int i = 0; i < pixels.length; i++) {
            int gray = Math.round(Math.max(0f, Math.min(1f, alpha[i])) * 255f);
            pixels[i] = Color.rgb(gray, gray, gray);
        }
        Bitmap mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        mask.setPixels(pixels, 0, w, 0, 0, w, h);
        return mask;
    }
}
