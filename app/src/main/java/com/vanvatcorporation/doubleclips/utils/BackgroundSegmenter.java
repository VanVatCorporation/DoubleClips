package com.vanvatcorporation.doubleclips.utils;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.File;
import java.nio.FloatBuffer;
import java.util.Collections;

/**
 * Finds the foreground of a picture with the silueta model ({@link BackgroundModel}) on ONNX Runtime.
 *
 * <p>Input and output are plain arrays so the same steps are used for a photo and for every frame of a video, and so the
 * Desktop copy of this class (same name, same code, other package) behaves identically: the picture is squeezed to 320x320,
 * normalised the way the model was trained, run once, and the first output (a 320x320 foreground map) is stretched to 0...1
 * and enlarged back to the picture's own size. It is NOT thread safe: use one per thread.
 */
public final class BackgroundSegmenter implements AutoCloseable {
    static final int SIZE = 320;
    private static final float[] MEAN = {0.485f, 0.456f, 0.406f};
    private static final float[] STD = {0.229f, 0.224f, 0.225f};

    private final OrtEnvironment environment;
    private final OrtSession session;
    private final String inputName;

    public BackgroundSegmenter(File model) throws OrtException {
        environment = OrtEnvironment.getEnvironment();
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors())));
            session = environment.createSession(model.getPath(), options);
        }
        inputName = session.getInputNames().iterator().next();
    }

    /**
     * @param argb the picture, row after row, as Bitmap.getPixels gives it (ARGB ints)
     * @return how much of each pixel is foreground, 0 ... 1, {@code width * height} values in the same order
     */
    public float[] mask(int[] argb, int width, int height) throws OrtException {
        float[] input = prepare(argb, width, height);
        // A direct buffer in the machine's byte order: what the native side reads without a copy (and the one form every ORT version takes)
        FloatBuffer direct = java.nio.ByteBuffer.allocateDirect(input.length * 4).order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer();
        direct.put(input).rewind();
        OnnxTensor tensor = OnnxTensor.createTensor(environment, direct, new long[]{1, 3, SIZE, SIZE});
        try (OrtSession.Result result = session.run(Collections.singletonMap(inputName, tensor))) {
            FloatBuffer out = ((OnnxTensor) result.get(0)).getFloatBuffer();
            float[] small = new float[SIZE * SIZE];
            out.get(small);
            return enlarge(stretch(small), width, height);
        } finally {
            tensor.close();
        }
    }

    /** The picture as the model's input: 3 x 320 x 320, each pixel the average of the block it covers. */
    static float[] prepare(int[] argb, int width, int height) {
        float[] rgb = new float[3 * SIZE * SIZE];
        float max = 1e-6f;
        for (int y = 0; y < SIZE; y++) {
            int y0 = (int) ((long) y * height / SIZE);
            int y1 = Math.max(y0 + 1, (int) ((long) (y + 1) * height / SIZE));
            for (int x = 0; x < SIZE; x++) {
                int x0 = (int) ((long) x * width / SIZE);
                int x1 = Math.max(x0 + 1, (int) ((long) (x + 1) * width / SIZE));
                long r = 0, g = 0, b = 0;
                int count = 0;
                for (int sy = y0; sy < Math.min(y1, height); sy++) {
                    int row = sy * width;
                    for (int sx = x0; sx < Math.min(x1, width); sx++) {
                        int p = argb[row + sx];
                        r += (p >> 16) & 0xFF;
                        g += (p >> 8) & 0xFF;
                        b += p & 0xFF;
                        count++;
                    }
                }
                if (count == 0) count = 1;
                int at = y * SIZE + x;
                rgb[at] = r / (float) count;
                rgb[SIZE * SIZE + at] = g / (float) count;
                rgb[2 * SIZE * SIZE + at] = b / (float) count;
                max = Math.max(max, Math.max(rgb[at], Math.max(rgb[SIZE * SIZE + at], rgb[2 * SIZE * SIZE + at])));
            }
        }
        for (int c = 0; c < 3; c++) {
            for (int i = 0; i < SIZE * SIZE; i++) {
                int at = c * SIZE * SIZE + i;
                rgb[at] = (rgb[at] / max - MEAN[c]) / STD[c];
            }
        }
        return rgb;
    }

    /** The model's map spread over exactly 0 ... 1 (its own range changes from picture to picture). */
    static float[] stretch(float[] map) {
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (float v : map) {
            if (v < lo) lo = v;
            if (v > hi) hi = v;
        }
        float range = hi - lo;
        float[] out = new float[map.length];
        if (range < 1e-6f) return out; // a flat map: nothing stands out from the rest
        for (int i = 0; i < map.length; i++) out[i] = (map[i] - lo) / range;
        return out;
    }

    /** The 320x320 map enlarged to the picture's size (bilinear). */
    static float[] enlarge(float[] map, int width, int height) {
        float[] out = new float[width * height];
        for (int y = 0; y < height; y++) {
            float fy = Math.max(0f, Math.min(SIZE - 1f, (y + 0.5f) * SIZE / height - 0.5f));
            int y0 = (int) fy;
            int y1 = Math.min(SIZE - 1, y0 + 1);
            float ty = fy - y0;
            for (int x = 0; x < width; x++) {
                float fx = Math.max(0f, Math.min(SIZE - 1f, (x + 0.5f) * SIZE / width - 0.5f));
                int x0 = (int) fx;
                int x1 = Math.min(SIZE - 1, x0 + 1);
                float tx = fx - x0;
                float top = map[y0 * SIZE + x0] * (1 - tx) + map[y0 * SIZE + x1] * tx;
                float bottom = map[y1 * SIZE + x0] * (1 - tx) + map[y1 * SIZE + x1] * tx;
                out[y * width + x] = top * (1 - ty) + bottom * ty;
            }
        }
        return out;
    }

    @Override
    public void close() {
        try {
            session.close();
        } catch (OrtException ignored) {
            // nothing to release that matters
        }
    }
}
