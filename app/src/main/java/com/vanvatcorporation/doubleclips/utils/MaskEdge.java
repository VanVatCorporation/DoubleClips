package com.vanvatcorporation.doubleclips.utils;

/**
 * The finishing touches on a cut-out mask (Remove Background's Edge controls and the manual brush). Plain arrays, so a photo and
 * every frame of a video go through the same steps, and the Android copy of this class (same code, other package) behaves
 * identically. A mask is {@code width * height} values 0 ... 1 (1 = keep the picture).
 *
 * <p>Order: Edge (shrink / grow the cut-out), Sharpness (harder edge), Feather (softer edge), then the brush strokes, which
 * always have the last word.
 */
public final class MaskEdge {
    private MaskEdge() {}

    /** Edge: how far the cut-out is shrunk (below 0) or grown (above 0), -100 ... 100; 100 is 1.5% of the picture's long side. */
    public static final float SHIFT_MAX_FRACTION = 0.015f;
    /** Feather: 0 ... 100; 100 blurs the edge over 2% of the picture's long side. */
    public static final float FEATHER_MAX_FRACTION = 0.02f;

    public static boolean isNeutral(float feather, float shift, float sharpness) {
        return feather <= 0f && shift == 0f && sharpness <= 0f;
    }

    /**
     * @param strokes the brush strokes already at {@code width * height} as ARGB ints (red = erase, green = keep, the alpha is
     *                the strength), or null for none
     * @return a new mask; {@code mask} is left as it is
     */
    public static float[] apply(float[] mask, int width, int height, float feather, float shift, float sharpness, int[] strokes) {
        float[] out = mask.clone();
        int longSide = Math.max(width, height);
        if (shift != 0f) {
            int radius = Math.max(1, Math.round(Math.abs(shift) / 100f * SHIFT_MAX_FRACTION * longSide));
            out = shift > 0 ? extreme(out, width, height, radius, true) : extreme(out, width, height, radius, false);
        }
        if (sharpness > 0f) {
            float k = 1f + sharpness / 100f * 9f;
            for (int i = 0; i < out.length; i++) out[i] = clamp((out[i] - 0.5f) * k + 0.5f);
        }
        if (feather > 0f) {
            int radius = Math.max(1, Math.round(feather / 100f * FEATHER_MAX_FRACTION * longSide));
            out = blur(blur(out, width, height, radius), width, height, radius); // two box passes ~ a soft gaussian
        }
        if (strokes != null) {
            for (int i = 0; i < out.length; i++) {
                int p = strokes[i];
                float a = ((p >>> 24) & 0xFF) / 255f;
                if (a <= 0f) continue;
                int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF;
                if (r > g) out[i] = out[i] * (1f - a);            // red: erase
                else if (g > r) out[i] = out[i] + (1f - out[i]) * a; // green: keep
            }
        }
        return out;
    }

    /** Brush strokes of another size brought to {@code width * height} (nearest pixel: the strokes are soft already). */
    public static int[] fitStrokes(int[] strokes, int strokeWidth, int strokeHeight, int width, int height) {
        if (strokeWidth == width && strokeHeight == height) return strokes;
        int[] out = new int[width * height];
        for (int y = 0; y < height; y++) {
            int sy = Math.min(strokeHeight - 1, (int) ((y + 0.5f) * strokeHeight / height));
            for (int x = 0; x < width; x++) {
                int sx = Math.min(strokeWidth - 1, (int) ((x + 0.5f) * strokeWidth / width));
                out[y * width + x] = strokes[sy * strokeWidth + sx];
            }
        }
        return out;
    }

    /** A mask resampled to another size (bilinear). */
    public static float[] resize(float[] src, int sw, int sh, int dw, int dh) {
        if (sw == dw && sh == dh) return src;
        float[] out = new float[dw * dh];
        for (int y = 0; y < dh; y++) {
            float fy = Math.max(0f, Math.min(sh - 1f, (y + 0.5f) * sh / dh - 0.5f));
            int y0 = (int) fy, y1 = Math.min(sh - 1, y0 + 1);
            float ty = fy - y0;
            for (int x = 0; x < dw; x++) {
                float fx = Math.max(0f, Math.min(sw - 1f, (x + 0.5f) * sw / dw - 0.5f));
                int x0 = (int) fx, x1 = Math.min(sw - 1, x0 + 1);
                float tx = fx - x0;
                float top = src[y0 * sw + x0] * (1 - tx) + src[y0 * sw + x1] * tx;
                float bottom = src[y1 * sw + x0] * (1 - tx) + src[y1 * sw + x1] * tx;
                out[y * dw + x] = top * (1 - ty) + bottom * ty;
            }
        }
        return out;
    }

    private static float clamp(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    /** Separable min (shrink) or max (grow) over a square window. */
    private static float[] extreme(float[] src, int w, int h, int radius, boolean max) {
        float[] tmp = new float[src.length];
        float[] dst = new float[src.length];
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                float best = src[row + x];
                int from = Math.max(0, x - radius), to = Math.min(w - 1, x + radius);
                for (int i = from; i <= to; i++) best = max ? Math.max(best, src[row + i]) : Math.min(best, src[row + i]);
                tmp[row + x] = best;
            }
        }
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                float best = tmp[y * w + x];
                int from = Math.max(0, y - radius), to = Math.min(h - 1, y + radius);
                for (int i = from; i <= to; i++) best = max ? Math.max(best, tmp[i * w + x]) : Math.min(best, tmp[i * w + x]);
                dst[y * w + x] = best;
            }
        }
        return dst;
    }

    /** Separable box blur (edges repeat). */
    private static float[] blur(float[] src, int w, int h, int radius) {
        float[] tmp = new float[src.length];
        float[] dst = new float[src.length];
        float scale = 1f / (2 * radius + 1);
        for (int y = 0; y < h; y++) {
            int row = y * w;
            float sum = 0;
            for (int i = -radius; i <= radius; i++) sum += src[row + Math.max(0, Math.min(w - 1, i))];
            for (int x = 0; x < w; x++) {
                tmp[row + x] = sum * scale;
                sum += src[row + Math.min(w - 1, x + radius + 1)] - src[row + Math.max(0, x - radius)];
            }
        }
        for (int x = 0; x < w; x++) {
            float sum = 0;
            for (int i = -radius; i <= radius; i++) sum += tmp[Math.max(0, Math.min(h - 1, i)) * w + x];
            for (int y = 0; y < h; y++) {
                dst[y * w + x] = sum * scale;
                sum += tmp[Math.min(h - 1, y + radius + 1) * w + x] - tmp[Math.max(0, y - radius) * w + x];
            }
        }
        return dst;
    }
}
