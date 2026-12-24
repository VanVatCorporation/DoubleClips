package com.vanvatcorporation.doubleclips;

import java.util.List;
import java.util.Locale;

/**
 * A clip's perspective: where the four corners of its picture are pulled to. {@code c} is always 8 numbers, x and y of the corners
 * TL, TR, BR, BL, as fractions of the clip's box and counted from where the corner is without perspective (all 0 = none). The box is
 * then scaled, turned and placed as always. The picture is drawn with a real perspective (a homography), not a stretched one.
 * Plain Java, the same file on Android and desktop; iOS has Perspective.swift.
 */
public final class Perspective {

    private static final double[] U = {0, 1, 1, 0}, V = {0, 0, 1, 1};

    private Perspective() {}

    public static boolean isFlat(float[] c) {
        if (c == null) return true;
        for (float v : c) if (Math.abs(v) > 1e-5f) return false;
        return true;
    }

    /** A box's corners on the canvas (TL, TR, BR, BL as x0, y0, x1 ...) with this perspective. */
    public static double[] bend(double[] box, float[] c) {
        if (box == null || isFlat(c)) return box;
        double[] out = new double[8];
        double ex = box[2] - box[0], ey = box[3] - box[1], fx = box[6] - box[0], fy = box[7] - box[1];
        for (int i = 0; i < 4; i++) {
            out[i * 2] = box[i * 2] + c[i * 2] * ex + c[i * 2 + 1] * fx;
            out[i * 2 + 1] = box[i * 2 + 1] + c[i * 2] * ey + c[i * 2 + 1] * fy;
        }
        return out;
    }

    /** A step of (dx, dy) canvas pixels as fractions of the box {@code box} (its corners WITHOUT perspective), or null for a box without area. */
    public static double[] boxStep(double[] box, double dx, double dy) {
        double ex = box[2] - box[0], ey = box[3] - box[1], fx = box[6] - box[0], fy = box[7] - box[1];
        double det = ex * fy - ey * fx;
        if (Math.abs(det) < 1e-6) return null;
        return new double[]{(dx * fy - dy * fx) / det, (ex * dy - ey * dx) / det};
    }

    /** True while the four corners still make a picture that can be drawn: convex, not turned over, no corner folded onto a side. */
    public static boolean drawable(float[] c) {
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4, k = (i + 2) % 4;
            double ax = U[j] + c[j * 2] - U[i] - c[i * 2], ay = V[j] + c[j * 2 + 1] - V[i] - c[i * 2 + 1];
            double bx = U[k] + c[k * 2] - U[j] - c[j * 2], by = V[k] + c[k * 2 + 1] - V[j] - c[j * 2 + 1];
            if (ax * by - ay * bx < 0.02) return false;
        }
        return true;
    }

    /** The corners {@code to}, or when those can't be drawn the last ones on the way there from {@code from} that can (for typed and slid values). */
    public static float[] limit(float[] from, float[] to) {
        if (drawable(to) || !drawable(from)) return to;
        float[] best = from;
        float low = 0, high = 1;
        for (int step = 0; step < 16; step++) {
            float mid = (low + high) / 2;
            float[] c = new float[8];
            for (int i = 0; i < 8; i++) c[i] = from[i] + (to[i] - from[i]) * mid;
            if (drawable(c)) { best = c; low = mid; } else high = mid;
        }
        return best;
    }

    /** The homography that takes the box (0..1, 0..1) to its pulled corners: 9 numbers, row by row. */
    static double[] homography(float[] c) {
        double[] x = new double[4], y = new double[4];
        for (int i = 0; i < 4; i++) { x[i] = U[i] + c[i * 2]; y[i] = V[i] + c[i * 2 + 1]; }
        double dx1 = x[1] - x[2], dx2 = x[3] - x[2], sx = x[0] - x[1] + x[2] - x[3];
        double dy1 = y[1] - y[2], dy2 = y[3] - y[2], sy = y[0] - y[1] + y[2] - y[3];
        double den = dx1 * dy2 - dy1 * dx2;
        if (Math.abs(den) < 1e-9) return new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
        double g = (sx * dy2 - sy * dx2) / den, h = (dx1 * sy - dy1 * sx) / den;
        return new double[]{x[1] - x[0] + g * x[1], x[3] - x[0] + h * x[3], x[0],
                y[1] - y[0] + g * y[1], y[3] - y[0] + h * y[3], y[0], g, h, 1};
    }

    private static double[] times(double[] a, double[] b) {
        double[] m = new double[9];
        for (int r = 0; r < 3; r++) for (int k = 0; k < 3; k++) for (int i = 0; i < 3; i++) m[r * 3 + k] += a[r * 3 + i] * b[i * 3 + k];
        return m;
    }

    private static float[] matrix4(double[] m) {
        return new float[]{(float) m[0], (float) m[3], 0, (float) m[6], (float) m[1], (float) m[4], 0, (float) m[7], 0, 0, 1, 0,
                (float) m[2], (float) m[5], 0, (float) m[8]};
    }

    /** The same as a 4x4 matrix (column-major) for the unit quad (-1, -1) .. (1, 1): goes between the clip's model matrix and the quad. */
    public static float[] quadMatrix(float[] c) {
        double[] toBox = {0.5, 0, 0.5, 0, 0.5, 0.5, 0, 0, 1}, back = {2, 0, -1, 0, 2, -1, 0, 0, 1};
        return matrix4(times(back, times(homography(c), toBox)));
    }

    /** For parts of a picture (the letters of a text): takes canvas points to where the perspective of the whole box {@code box} puts them. */
    public static float[] canvasMatrix(double[] box, float[] c) {
        double ex = box[2] - box[0], ey = box[3] - box[1], fx = box[6] - box[0], fy = box[7] - box[1], det = ex * fy - ey * fx;
        if (Math.abs(det) < 1e-6) return matrix4(new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1});
        double[] place = {ex, fx, box[0], ey, fy, box[1], 0, 0, 1};
        double[] back = {fy / det, -fx / det, (fx * box[1] - fy * box[0]) / det, -ey / det, ex / det, (ey * box[0] - ex * box[1]) / det, 0, 0, 1};
        return matrix4(times(place, times(homography(c), back)));
    }

    // ---- FFmpeg ----

    /**
     * The FFmpeg filters that draw the perspective on a clip's own picture of {@code w} x {@code h}, ending with a comma ("" = none). The
     * frame grows by the same see-through margin on both sides, so its middle stays the clip's middle; a scale after it has to multiply the
     * frame's own size (iw / ih). {@code frames} holds the corners frame by frame at the stream's rate, one entry for a still perspective.
     */
    public static String ffmpegStage(List<float[]> frames, int w, int h) {
        double over = 0, overY = 0;
        boolean flat = true;
        for (float[] c : frames) {
            if (isFlat(c)) continue;
            flat = false;
            for (int i = 0; i < 4; i++) {
                double x = U[i] + c[i * 2], y = V[i] + c[i * 2 + 1];
                over = Math.max(over, Math.max(-x, x - 1));
                overY = Math.max(overY, Math.max(-y, y - 1));
            }
        }
        if (flat || w <= 0 || h <= 0) return "";
        int mx = 2 * (int) Math.ceil(over * w / 2) + 4, my = 2 * (int) Math.ceil(overY * h / 2) + 4;
        double[][] at = new double[8][frames.size()];
        for (int f = 0; f < frames.size(); f++) {
            float[] c = frames.get(f);
            double[] m = homography(c == null ? new float[8] : c);
            for (int i = 0; i < 4; i++) {
                double u = U[i] == 0 ? -mx / (double) w : 1 + mx / (double) w, v = V[i] == 0 ? -my / (double) h : 1 + my / (double) h;
                double d = m[6] * u + m[7] * v + m[8];
                if (Math.abs(d) < 1e-3) d = d < 0 ? -1e-3 : 1e-3;
                at[i * 2][f] = (m[0] * u + m[1] * v + m[2]) / d * w + mx;
                at[i * 2 + 1][f] = (m[3] * u + m[4] * v + m[5]) / d * h + my;
            }
        }
        // FFmpeg names the corners TL, TR, BL, BR.
        int[] order = {0, 1, 3, 2};
        StringBuilder s = new StringBuilder(String.format(Locale.ROOT,
                "scale=%d:%d,setsar=1,format=yuva444p,pad=%d:%d:%d:%d:color=black@0,perspective=sense=destination:eval=%s",
                w, h, w + 2 * mx, h + 2 * my, mx, my, frames.size() > 1 ? "frame" : "init"));
        for (int i = 0; i < 4; i++) {
            s.append(":x").append(i).append("='").append(curve(at[order[i] * 2])).append("'")
                    .append(":y").append(i).append("='").append(curve(at[order[i] * 2 + 1])).append("'");
        }
        return s.append(",").toString();
    }

    /** A value per frame as an FFmpeg expression of the frame number: straight pieces, never more than 0.15 px off. */
    private static String curve(double[] v) {
        StringBuilder s = new StringBuilder(number(v[0]));
        int from = 0;
        while (from < v.length - 1) {
            int to = from + 1;
            while (to + 1 < v.length && straight(v, from, to + 1)) to++;
            double slope = (v[to] - v[from]) / (to - from);
            // "on" is 1 for the first frame
            if (Math.abs(slope) > 1e-9) s.append(String.format(Locale.ROOT, "+(%.6f)*(clip(on-1,%d,%d)-%d)", slope, from, to, from));
            from = to;
        }
        return s.toString();
    }

    private static boolean straight(double[] v, int from, int to) {
        for (int i = from + 1; i < to; i++) {
            if (Math.abs(v[from] + (v[to] - v[from]) * (i - from) / (to - from) - v[i]) > 0.15) return false;
        }
        return true;
    }

    private static String number(double v) { return String.format(Locale.ROOT, "%.4f", v); }
}
