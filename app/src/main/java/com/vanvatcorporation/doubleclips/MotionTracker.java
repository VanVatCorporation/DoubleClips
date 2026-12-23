package com.vanvatcorporation.doubleclips;

import java.util.Arrays;

/**
 * Follows one object through a video: give it a frame and a box ({@link #start}), then every following frame ({@link #next}).
 * <p>
 * Two correlation filters (the DSST tracker): one finds where the object moved, on brightness, edge directions and colour of the
 * patch around it; the other how much bigger or smaller it got. Both keep learning the object as it turns, but only from frames
 * where it was found for sure, so something passing in front of it is not learned. The box keeps its shape.
 * <p>
 * Plain Java (no Android types). Frames are packed RGB, 3 bytes a pixel. Not thread-safe.
 */
public final class MotionTracker {

    /** Cells of the search patch per side (a power of two), each {@link #CELL} x CELL samples. */
    private static final int N = 64, CELL = 2, PATCH = N * CELL;
    private static final int ORIENTATIONS = 8, CHANNELS = ORIENTATIONS + 3;
    /** The patch reaches this many object sizes past the box (both sides together). */
    private static final double CONTEXT = 1.5;
    private static final float LAMBDA = 1e-2f, LEARN = 0.03f;
    private static final int SCALES = 17, SCALE_PATCH = 32, SCALE_CELLS = 8;
    private static final double SCALE_STEP = 1.02;
    private static final float SCALE_LEARN = 0.03f;
    /** Peak-to-sidelobe ratio under which the object counts as not found. */
    static final double LOST_PSR = 5.5;
    /** ... or under this share of how surely it is usually found (a look-alike while it is hidden scores far lower), up to {@link #MAX_LOST_PSR}. */
    private static final double LOST_SHARE = 0.35, MAX_LOST_PSR = 10;

    /** Where the object is, in pixels of the frame. */
    public static final class Result {
        public final double cx, cy, w, h;
        /** 0 ... 1; 0 = not found (the box stays where it was). */
        public final float confidence;

        Result(double cx, double cy, double w, double h, float confidence) {
            this.cx = cx; this.cy = cy; this.w = w; this.h = h; this.confidence = confidence;
        }

        public boolean found() { return confidence > 0f; }
    }

    private final int width, height;
    private byte[] frame;
    private double cx, cy, w, h, startW;
    /** The usual peak-to-sidelobe ratio of this object while it is found; 0 = none yet. */
    private double usualPsr;

    // Translation filter: numerator per channel and the shared denominator, in the frequency domain.
    private final float[][] numRe = new float[CHANNELS][N * N], numIm = new float[CHANNELS][N * N];
    private final float[] den = new float[N * N];
    private final float[] goalRe = new float[N * N], goalIm = new float[N * N];
    private final float[][] fRe = new float[CHANNELS][N * N], fIm = new float[CHANNELS][N * N];
    private final float[] respRe = new float[N * N], respIm = new float[N * N];
    private final float[] hann = new float[N];
    private final float[] red = new float[PATCH * PATCH], green = new float[PATCH * PATCH], blue = new float[PATCH * PATCH];

    // Scale filter: one DFT over the scales per feature.
    private static final int SCALE_FEATURES = SCALE_CELLS * SCALE_CELLS * ORIENTATIONS;
    private final float[][] sNumRe = new float[SCALE_FEATURES][SCALES], sNumIm = new float[SCALE_FEATURES][SCALES];
    private final float[] sDen = new float[SCALES];
    private final float[] sGoalRe = new float[SCALES], sGoalIm = new float[SCALES];
    private final float[] dftCos = new float[SCALES], dftSin = new float[SCALES];

    private final float[] fftCos = new float[N / 2], fftSin = new float[N / 2];
    private final int[] bitReverse = new int[N];
    private final float[] lineRe = new float[N], lineIm = new float[N];

    public MotionTracker(int width, int height) {
        this.width = width;
        this.height = height;
        for (int i = 0; i < N; i++) hann[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * (i + 0.5) / N));
        for (int i = 0; i < N / 2; i++) {
            fftCos[i] = (float) Math.cos(2 * Math.PI * i / N);
            fftSin[i] = (float) -Math.sin(2 * Math.PI * i / N);
        }
        int bits = Integer.numberOfTrailingZeros(N);
        for (int i = 0; i < N; i++) bitReverse[i] = Integer.reverse(i) >>> (32 - bits);
        for (int i = 0; i < SCALES; i++) {
            dftCos[i] = (float) Math.cos(2 * Math.PI * i / SCALES);
            dftSin[i] = (float) -Math.sin(2 * Math.PI * i / SCALES);
        }
        // What the filters should answer: a small bump on the object (at cell 0, wrapping around) and on "same size".
        double sigma = 2.0;
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                int dx = x <= N / 2 ? x : x - N, dy = y <= N / 2 ? y : y - N;
                goalRe[y * N + x] = (float) Math.exp(-(dx * dx + dy * dy) / (2 * sigma * sigma));
            }
        }
        fft2(goalRe, goalIm, false);
        float[] bump = new float[SCALES];
        for (int i = 0; i < SCALES; i++) {
            double d = i - SCALES / 2;
            bump[i] = (float) Math.exp(-d * d / (2 * 1.2 * 1.2));
        }
        dft(bump, sGoalRe, sGoalIm);
    }

    /** The first frame and the box around the object in it (centre and size, pixels). */
    public void start(byte[] rgb, double cx, double cy, double w, double h) {
        frame = rgb;
        this.cx = cx;
        this.cy = cy;
        this.w = Math.max(4, w);
        this.h = Math.max(4, h);
        startW = this.w;
        usualPsr = 0;
        learn(1f);
        learnScale(1f);
    }

    /** The next frame: finds the object in it. */
    public Result next(byte[] rgb) {
        frame = rgb;
        double[] hit = find(cx, cy);
        double lostBelow = Math.max(LOST_PSR, Math.min(MAX_LOST_PSR, LOST_SHARE * usualPsr));
        if (hit[2] < lostBelow) {   // not where it was: it may have jumped past the patch
            double sx = regionW() * 0.4, sy = regionH() * 0.4;
            for (int j = -1; j <= 1; j++) {
                for (int i = -1; i <= 1; i++) {
                    if (i == 0 && j == 0) continue;
                    double[] other = find(clamp(cx + i * sx, 0, width), clamp(cy + j * sy, 0, height));
                    if (other[2] > hit[2] && other[2] >= lostBelow * 1.3) hit = other;   // a jump needs a surer match
                }
            }
        }
        if (hit[2] < lostBelow) return new Result(cx, cy, w, h, 0f);
        // Once more, centred on the find: the window is then on the object and the peak is at its sharpest.
        double[] again = find(hit[0], hit[1]);
        if (again[2] >= hit[2] * 0.8) hit = again;
        cx = hit[0];
        cy = hit[1];
        usualPsr = usualPsr == 0 ? hit[2] : 0.95 * usualPsr + 0.05 * hit[2];
        double scale = findScale();
        double nw = w * scale;
        if (nw >= 4 && h * scale >= 4 && nw <= width * 2.0 && h * scale <= height * 2.0 && nw > startW * 0.05) {
            w = nw;
            h *= scale;
        }
        learn(LEARN);
        learnScale(SCALE_LEARN);
        return new Result(cx, cy, w, h, (float) clamp(hit[2] / 15.0, 0.05, 1.0));
    }

    // ---- where -------------------------------------------------------------------------------------------------------------

    private double regionW() { return w + CONTEXT * Math.sqrt(w * h); }

    private double regionH() { return h + CONTEXT * Math.sqrt(w * h); }

    /** {x, y, peak-to-sidelobe ratio} of the best match in the patch around (atX, atY). */
    private double[] find(double atX, double atY) {
        features(atX, atY);
        Arrays.fill(respRe, 0f);
        Arrays.fill(respIm, 0f);
        for (int c = 0; c < CHANNELS; c++) {
            float[] ar = numRe[c], ai = numIm[c], zr = fRe[c], zi = fIm[c];
            for (int i = 0; i < N * N; i++) {   // conj(filter) * patch
                respRe[i] += ar[i] * zr[i] + ai[i] * zi[i];
                respIm[i] += ar[i] * zi[i] - ai[i] * zr[i];
            }
        }
        for (int i = 0; i < N * N; i++) {
            float d = 1f / (den[i] + LAMBDA);
            respRe[i] *= d;
            respIm[i] *= d;
        }
        fft2(respRe, respIm, true);

        int best = 0;
        for (int i = 1; i < N * N; i++) if (respRe[i] > respRe[best]) best = i;
        int bx = best % N, by = best / N;
        double sum = 0, sq = 0;
        int count = 0;
        for (int y = 0; y < N; y++) {
            int dy = Math.abs(y - by);
            dy = Math.min(dy, N - dy);
            for (int x = 0; x < N; x++) {
                int dx = Math.abs(x - bx);
                dx = Math.min(dx, N - dx);
                if (dx <= 5 && dy <= 5) continue;
                double v = respRe[y * N + x];
                sum += v;
                sq += v * v;
                count++;
            }
        }
        double mean = sum / count, sd = Math.sqrt(Math.max(1e-12, sq / count - mean * mean));
        double peak = respRe[best];
        double ox = bx + vertex(at(bx - 1, by), peak, at(bx + 1, by));
        double oy = by + vertex(at(bx, by - 1), peak, at(bx, by + 1));
        if (ox > N / 2.0) ox -= N;
        if (oy > N / 2.0) oy -= N;
        return new double[]{atX + ox * regionW() / N, atY + oy * regionH() / N, (peak - mean) / sd};
    }

    private double at(int x, int y) { return respRe[((y + N) % N) * N + (x + N) % N]; }

    /** Where between the cells the top is: the vertex of the parabola through three neighbours, -0.5 ... 0.5. */
    private static double vertex(double left, double mid, double right) {
        double d = left - 2 * mid + right;
        return d >= -1e-9 ? 0 : clamp(0.5 * (left - right) / d, -0.5, 0.5);
    }

    private void learn(float rate) {
        features(cx, cy);
        float keep = 1f - rate;
        for (int i = 0; i < N * N; i++) den[i] *= keep;
        for (int c = 0; c < CHANNELS; c++) {
            float[] zr = fRe[c], zi = fIm[c], ar = numRe[c], ai = numIm[c];
            for (int i = 0; i < N * N; i++) {
                // A = conj(goal) * patch, so that conj(A) * patch / B gives the goal back
                ar[i] = keep * ar[i] + rate * (goalRe[i] * zr[i] + goalIm[i] * zi[i]);
                ai[i] = keep * ai[i] + rate * (goalRe[i] * zi[i] - goalIm[i] * zr[i]);
                den[i] += rate * (zr[i] * zr[i] + zi[i] * zi[i]);
            }
        }
    }

    /** The windowed features of the patch around a point, transformed, into {@link #fRe} / {@link #fIm}. */
    private void features(double atX, double atY) {
        samplePatch(atX, atY, regionW(), regionH(), PATCH);
        for (int c = 0; c < CHANNELS; c++) {
            Arrays.fill(fRe[c], 0f);
            Arrays.fill(fIm[c], 0f);
        }
        edgeCells(PATCH, CELL, N, fRe);
        float[] grey = fRe[ORIENTATIONS], rg = fRe[ORIENTATIONS + 1], by = fRe[ORIENTATIONS + 2];
        float scale = 1f / (CELL * CELL);
        for (int y = 0; y < PATCH; y++) {
            for (int x = 0; x < PATCH; x++) {
                int p = y * PATCH + x, q = (y / CELL) * N + x / CELL;
                float r = red[p], g = green[p], b = blue[p];
                grey[q] += scale * (0.299f * r + 0.587f * g + 0.114f * b);
                rg[q] += scale * (r - g);
                by[q] += scale * (0.5f * (r + g) - b);
            }
        }
        for (int c = 0; c < CHANNELS; c++) {
            float[] f = fRe[c];
            float mean = 0f;
            for (float v : f) mean += v;
            mean /= N * N;
            for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) f[y * N + x] = (f[y * N + x] - mean) * hann[x] * hann[y];
            fft2(f, fIm[c], false);
        }
    }

    // ---- how big -----------------------------------------------------------------------------------------------------------

    private float[][] scaleFeatures() {
        float[][] perScale = new float[SCALES][];
        for (int s = 0; s < SCALES; s++) {
            double k = Math.pow(SCALE_STEP, s - SCALES / 2);
            samplePatch(cx, cy, w * k, h * k, SCALE_PATCH);
            float[][] cells = new float[ORIENTATIONS][SCALE_CELLS * SCALE_CELLS];
            edgeCells(SCALE_PATCH, SCALE_PATCH / SCALE_CELLS, SCALE_CELLS, cells);
            float window = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * (s + 1) / (SCALES + 1)));
            float[] all = new float[SCALE_FEATURES];
            for (int o = 0; o < ORIENTATIONS; o++) {
                for (int i = 0; i < cells[o].length; i++) all[o * cells[o].length + i] = cells[o][i] * window;
            }
            perScale[s] = all;
        }
        float[][] byFeature = new float[SCALE_FEATURES][SCALES];
        for (int f = 0; f < SCALE_FEATURES; f++) for (int s = 0; s < SCALES; s++) byFeature[f][s] = perScale[s][f];
        return byFeature;
    }

    private double findScale() {
        float[][] z = scaleFeatures();
        float[] re = new float[SCALES], im = new float[SCALES], zr = new float[SCALES], zi = new float[SCALES];
        for (int f = 0; f < SCALE_FEATURES; f++) {
            dft(z[f], zr, zi);
            for (int i = 0; i < SCALES; i++) {
                re[i] += sNumRe[f][i] * zr[i] + sNumIm[f][i] * zi[i];
                im[i] += sNumRe[f][i] * zi[i] - sNumIm[f][i] * zr[i];
            }
        }
        double[] resp = new double[SCALES];
        int best = 0;
        for (int s = 0; s < SCALES; s++) {
            double v = 0;
            for (int i = 0; i < SCALES; i++) {   // inverse DFT, real part
                int t = (i * s) % SCALES;
                v += (re[i] * dftCos[t] + im[i] * dftSin[t]) / (sDen[i] + LAMBDA);
            }
            resp[s] = v;
            if (v > resp[best]) best = s;
        }
        double at = best;
        if (best > 0 && best < SCALES - 1) at += vertex(resp[best - 1], resp[best], resp[best + 1]);
        return Math.pow(SCALE_STEP, clamp(at - SCALES / 2, -4, 4));   // at most 8 % a frame
    }

    private void learnScale(float rate) {
        float[][] z = scaleFeatures();
        float[] zr = new float[SCALES], zi = new float[SCALES];
        float keep = 1f - rate;
        for (int i = 0; i < SCALES; i++) sDen[i] *= keep;
        for (int f = 0; f < SCALE_FEATURES; f++) {
            dft(z[f], zr, zi);
            for (int i = 0; i < SCALES; i++) {
                sNumRe[f][i] = keep * sNumRe[f][i] + rate * (sGoalRe[i] * zr[i] + sGoalIm[i] * zi[i]);
                sNumIm[f][i] = keep * sNumIm[f][i] + rate * (sGoalRe[i] * zi[i] - sGoalIm[i] * zr[i]);
                sDen[i] += rate * (zr[i] * zr[i] + zi[i] * zi[i]);
            }
        }
    }

    // ---- pixels -----------------------------------------------------------------------------------------------------------------

    /** Resamples a rectangle of the frame to n x n (0 ... 1 per colour); outside the frame its edge pixels repeat. */
    private void samplePatch(double atX, double atY, double rw, double rh, int n) {
        double stepX = rw / n, stepY = rh / n;
        int subX = (int) clamp(Math.ceil(stepX), 1, 4), subY = (int) clamp(Math.ceil(stepY), 1, 4);   // average when shrinking
        float norm = 1f / (255f * subX * subY);
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                float r = 0, g = 0, b = 0;
                for (int j = 0; j < subY; j++) {
                    double py = clamp(atY - rh / 2 + (y + (j + 0.5) / subY) * stepY - 0.5, 0, height - 1);
                    int y0 = (int) py, y1 = Math.min(height - 1, y0 + 1);
                    float fy = (float) (py - y0);
                    for (int i = 0; i < subX; i++) {
                        double px = clamp(atX - rw / 2 + (x + (i + 0.5) / subX) * stepX - 0.5, 0, width - 1);
                        int x0 = (int) px, x1 = Math.min(width - 1, x0 + 1);
                        float fx = (float) (px - x0);
                        float a = (1 - fx) * (1 - fy), c = fx * (1 - fy), d = (1 - fx) * fy, e = fx * fy;
                        int p00 = 3 * (y0 * width + x0), p10 = 3 * (y0 * width + x1), p01 = 3 * (y1 * width + x0), p11 = 3 * (y1 * width + x1);
                        r += a * (frame[p00] & 255) + c * (frame[p10] & 255) + d * (frame[p01] & 255) + e * (frame[p11] & 255);
                        g += a * (frame[p00 + 1] & 255) + c * (frame[p10 + 1] & 255) + d * (frame[p01 + 1] & 255) + e * (frame[p11 + 1] & 255);
                        b += a * (frame[p00 + 2] & 255) + c * (frame[p10 + 2] & 255) + d * (frame[p01 + 2] & 255) + e * (frame[p11 + 2] & 255);
                    }
                }
                int q = y * n + x;
                red[q] = r * norm;
                green[q] = g * norm;
                blue[q] = b * norm;
            }
        }
    }

    private float grey(int p) { return 0.299f * red[p] + 0.587f * green[p] + 0.114f * blue[p]; }

    /** Edge strength per direction in each cell of the sampled n x n patch, evened out by the edges in the cell itself. */
    private void edgeCells(int n, int cell, int cells, float[][] out) {
        for (int y = 0; y < n; y++) {
            int up = Math.max(0, y - 1) * n, down = Math.min(n - 1, y + 1) * n;
            for (int x = 0; x < n; x++) {
                float gx = grey(y * n + Math.min(n - 1, x + 1)) - grey(y * n + Math.max(0, x - 1));
                float gy = grey(down + x) - grey(up + x);
                float mag = (float) Math.sqrt(gx * gx + gy * gy);
                if (mag < 1e-4f) continue;
                double angle = Math.atan2(gy, gx);
                if (angle < 0) angle += Math.PI;
                double pos = angle / Math.PI * ORIENTATIONS;
                int o = (int) pos;
                float f = (float) (pos - o);
                int q = (y / cell) * cells + x / cell;
                out[o % ORIENTATIONS][q] += mag * (1 - f);
                out[(o + 1) % ORIENTATIONS][q] += mag * f;
            }
        }
        for (int q = 0; q < cells * cells; q++) {
            float e = 0;
            for (int o = 0; o < ORIENTATIONS; o++) e += out[o][q] * out[o][q];
            float k = 0.5f / ((float) Math.sqrt(e) + 0.08f * cell * cell);
            for (int o = 0; o < ORIENTATIONS; o++) out[o][q] *= k;
        }
    }

    // ---- transforms ------------------------------------------------------------------------------------------------------------------

    private void dft(float[] in, float[] re, float[] im) {
        for (int k = 0; k < SCALES; k++) {
            float r = 0, i = 0;
            for (int t = 0; t < SCALES; t++) {
                int a = (k * t) % SCALES;
                r += in[t] * dftCos[a];
                i += in[t] * dftSin[a];
            }
            re[k] = r;
            im[k] = i;
        }
    }

    private void fft2(float[] re, float[] im, boolean inverse) {
        for (int y = 0; y < N; y++) line(re, im, y * N, 1, inverse);
        for (int x = 0; x < N; x++) line(re, im, x, N, inverse);
    }

    private void line(float[] re, float[] im, int from, int step, boolean inverse) {
        for (int i = 0; i < N; i++) {
            int p = from + bitReverse[i] * step;
            lineRe[i] = re[p];
            lineIm[i] = im[p];
        }
        for (int size = 2; size <= N; size <<= 1) {
            int half = size / 2, stride = N / size;
            for (int s = 0; s < N; s += size) {
                for (int k = 0; k < half; k++) {
                    float c = fftCos[k * stride], sn = inverse ? -fftSin[k * stride] : fftSin[k * stride];
                    int a = s + k, b = a + half;
                    float tr = lineRe[b] * c - lineIm[b] * sn, ti = lineRe[b] * sn + lineIm[b] * c;
                    lineRe[b] = lineRe[a] - tr;
                    lineIm[b] = lineIm[a] - ti;
                    lineRe[a] += tr;
                    lineIm[a] += ti;
                }
            }
        }
        float k = inverse ? 1f / N : 1f;
        for (int i = 0; i < N; i++) {
            re[from + i * step] = lineRe[i] * k;
            im[from + i * step] = lineIm[i] * k;
        }
    }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
}
