package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The same checks as the desktop app's CropBoxSelfTest. */
public class CropBoxTest {
    private static void check(boolean ok, String what) { assertTrue(what, ok); }

    private static boolean near(double a, double b) { return Math.abs(a - b) < 0.02; }

    private static final float[] SAME = {1f, 1f};

    private static CropBox full() { return CropBox.of(1600, 900, SAME, 1, 1, 0, 0, 0); }

    private static void inside(CropBox b, String what) {
        for (int[] c : new int[][]{{-1, -1}, {1, -1}, {1, 1}, {-1, 1}}) {
            double[] p = b.point(c[0], c[1]);
            check(p[0] >= -0.01 && p[0] <= b.pw + 0.01 && p[1] >= -0.01 && p[1] <= b.ph + 0.01, what + ": a corner left the picture " + p[0] + ", " + p[1]);
        }
    }

    /** The numbers a clip stores give the same box back. */
    private static void same(CropBox b, String what) {
        CropBox c = CropBox.of(b.pw, b.ph, new float[]{(float) b.fillX, (float) b.fillY}, (float) b.zoom(), (float) b.ratio(), (float) b.rot, (float) b.panX(), (float) b.panY());
        check(near(b.w, c.w) && near(b.h, c.h) && near(b.cx, c.cx) && near(b.cy, c.cy), what + ": stored and read again");
    }

    @Test public void oldCrops() {
        float[] w = full().window();
        check(w[0] == 1 && w[1] == 0 && w[2] == 0 && w[3] == 1 && w[4] == 0 && w[5] == 0 && w[6] == 1 && w[7] == 1, "no crop = the whole picture");
        w = CropBox.of(1600, 900, SAME, 2, 1, 0, 1, -0.5).window();
        check(near(w[0], 0.5) && near(w[3], 0.5) && near(w[4], 0.25) && near(w[5], -0.125) && w[6] == 1 && w[7] == 1, "zoom and pan as before");
    }

    @Test public void freeShape() {
        CropBox b = full().resized(1, 0, 800, 450, false, 0);
        check(near(b.w, 800) && near(b.h, 900) && near(b.cx, 400), "a side changes one direction only");
        check(b.ratio() < 1, "and the shape is another one");
        float[] w = b.window();
        check(near(w[6], 0.5) && w[7] == 1, "shown undistorted: half as wide as the frame");
        same(b, "half the width");
        b = full().resized(1, 1, 400, 800, false, 0);
        check(near(b.w, 400) && near(b.h, 800) && near(b.cx, 200) && near(b.cy, 400), "a corner goes where the pointer goes");
        b = full().resized(-1, -1, -500, 300, false, 0);
        check(near(b.w, 1600) && near(b.h, 600), "past the edge on one axis, the other still follows");
        b = full().resized(1, 1, -300, -300, false, 0);
        check(near(b.w, 200) && near(b.h, 112.5), "never smaller than the smallest box");
    }

    @Test public void keptShape() {
        CropBox free = full().resized(1, 0, 800, 450, false, 0);
        for (int[] h : new int[][]{{1, 1}, {-1, 1}, {1, 0}, {0, -1}}) {
            CropBox b = free.resized(h[0], h[1], 500, 400, true, 0);
            check(near(b.w / b.h, free.w / free.h), "the shape stays");
            inside(b, "kept shape");
        }
        check(near(full().resized(1, 1, 800, 450, true, 0).ratio(), 1), "the frame's shape stays the frame's shape");
        CropBox b = free.scaled(0.5);
        check(near(b.w, 400) && near(b.h, 450), "zoom keeps the shape");
    }

    @Test public void snapping() {
        CropBox b = CropBox.of(1600, 900, SAME, 2, 1, 0, 0, 0);
        CropBox m = b.moved(5, 40, 7);
        check(near(m.cx, 800) && near(m.guideX, 800) && near(m.cy, 490) && Double.isNaN(m.guideY), "the middle catches the middle");
        m = CropBox.of(1600, 900, SAME, 4, 1, 0, 0, 0).moved(595, 0, 7);
        check(near(m.cx, 1400) && near(m.guideX, 1600), "a side catches the picture's side");
        check(near(b.moved(5, 40, 0).cx, 805), "no snapping: exactly where it is dragged");
        m = full().resized(1, 0, 804, 0, false, 7);
        check(near(m.w, 800) && near(m.guideX, 800), "a side stops at the middle");
        m = full().resized(1, 1, 796, 453, false, 7);
        check(near(m.w, 800) && near(m.h, 450) && near(m.guideX, 800) && near(m.guideY, 450), "a corner stops at both middles");
        check(b.turned(2, true).rot == 0 && b.turned(88, true).rot == 90 && b.turned(-178, true).rot == 180, "turning stops at quarter turns");
        check(near(b.turned(2, false).rot, 2) && near(b.turned(12, true).rot, 12) && near(b.turned(370, true).rot, 10), "and nowhere else");
    }

    @Test public void turned() {
        for (double d = -180; d <= 180; d += 7.5) {
            CropBox b = full().turned(d, false);
            inside(b, "turned " + d);
            same(b, "turned " + d);
            check(near(b.w / b.h, 1600 / 900.0), "turning keeps the shape");
            inside(b.moved(5000, -5000, 0), "turned and moved " + d);
            for (int[] h : new int[][]{{1, 1}, {-1, -1}, {1, 0}, {0, 1}}) for (boolean keep : new boolean[]{true, false}) {
                CropBox r = b.scaled(0.4).resized(h[0], h[1], 1500, 20, keep, 7);
                inside(r, "turned and resized " + d);
                same(r, "turned and resized " + d);
                double[] before = b.scaled(0.4).point(-h[0], -h[1]), after = r.point(-h[0], -h[1]);
                check(near(before[0], after[0]) && near(before[1], after[1]), "the opposite handle stays " + d);
            }
        }
        // a quarter turn clockwise: the top left of the frame shows the box's own top left, which is the picture's top right
        float[] w = CropBox.of(900, 900, SAME, 1, 1, 90, 0, 0).window();
        double u = 0.5 + w[4] + w[0] * -0.5 + w[1] * -0.5, v = 0.5 + w[5] + w[2] * -0.5 + w[3] * -0.5;
        check(near(u, 1) && near(v, 0), "a quarter turn " + u + ", " + v);
    }

    /** One pixel of the box is as wide as it is high on the canvas, whatever its shape, turn and the frame's cut. */
    @Test public void undistorted() {
        for (float[] fill : new float[][]{{1f, 1f}, {3.1605f, 1f}, {1f, 2f}}) for (double ratio : new double[]{0.4, 1, 2.5}) for (double rot : new double[]{0, 33, 90}) {
            CropBox b = CropBox.of(1600, 900, fill, 2, ratio, rot, 0.3, -0.8);
            inside(b, "any");
            float[] w = b.window();
            double frameW = 1600 / fill[0], frameH = 900 / fill[1];          // the frame's shape, in some unit
            double ux = w[0] / frameW * 1600, uy = w[2] / frameW * 900, vx = w[1] / frameH * 1600, vy = w[3] / frameH * 900;
            check(near(Math.hypot(ux, uy), Math.hypot(vx, vy)) && near(ux * vx + uy * vy, 0), "distorted at " + ratio + " / " + rot);
        }
    }
}
