package com.vanvatcorporation.doubleclips;

/**
 * The crop box of a clip: a rectangle, possibly turned, on the clip's own picture. It is what the crop window drags and what the
 * renderers show. A clip stores it as five numbers: zoom, ratio, rotation and the pan on each axis. With ratio 1 the box has the
 * shape of the clip's frame; any other shape is shown whole and undistorted in the middle of the frame, with nothing beside it.
 * The box never leaves the picture: one that is too large once turned is shrunk until it fits.
 * Plain Java, the same file on Desktop and Android ({@code CropBox.swift} on iOS). All lengths are in the units of {@code pw, ph}.
 */
public final class CropBox {
    public static final double MAX_ZOOM = 8;
    /** Turning stops at every quarter turn, this close to it (the preview's handles do the same). */
    private static final double TURN_STEP = 90, TURN_REACH = 3;

    /** The picture's size, and how many times larger than the frame it is on each side ({@link FrameFill}). */
    public final double pw, ph, fillX, fillY;
    /** The box: middle, size, and degrees clockwise. */
    public double cx, cy, w, h, rot;
    /** The line of the picture the last drag snapped to (NaN = none). */
    public double guideX = Double.NaN, guideY = Double.NaN;

    private CropBox(double pw, double ph, double fillX, double fillY) {
        this.pw = pw;
        this.ph = ph;
        this.fillX = fillX;
        this.fillY = fillY;
    }

    public CropBox copy() {
        CropBox b = new CropBox(pw, ph, fillX, fillY);
        b.cx = cx; b.cy = cy; b.w = w; b.h = h; b.rot = rot;
        return b;
    }

    // ---- the clip's numbers <-> the box ------------------------------------------------------------------------------------

    public static CropBox of(double pw, double ph, float[] fill, double zoom, double ratio, double rot, double panX, double panY) {
        CropBox b = new CropBox(Math.max(1e-6, pw), Math.max(1e-6, ph), fill[0], fill[1]);
        double r = ratio > 0 ? ratio : 1, z = zoom > 0 ? Math.max(0.02, Math.min(zoom, 20)) : 1;
        if (r == 1 && rot == 0 && z < 1.0001) z = 1;
        b.w = b.pw / (z * b.fillX);                // too large (a turned box may be longer than the picture is wide): fit() sees to it
        b.h = b.ph / (z * r * b.fillY);
        b.rot = rot;
        b.fit();
        b.cx = b.pw * (0.5 + clamp(panX, -1, 1) * b.roomX());
        b.cy = b.ph * (0.5 + clamp(panY, -1, 1) * b.roomY());
        return b;
    }

    public double zoom() { return pw / (w * fillX); }

    public double ratio() {
        double r = ph / (h * fillY) / zoom();
        return Math.abs(r - 1) < 0.0005 ? 1 : r;
    }

    public double panX() { return roomX() < 1e-5 ? 0 : clamp((cx / pw - 0.5) / roomX(), -1, 1); }

    public double panY() { return roomY() < 1e-5 ? 0 : clamp((cy / ph - 0.5) / roomY(), -1, 1); }

    /** How far the box can move to either side of the middle (a share of the picture). */
    public double roomX() { return Math.max(0, 0.5 - reachX() / pw); }

    public double roomY() { return Math.max(0, 0.5 - reachY() / ph); }

    /**
     * What of the picture shows: {m0, m1, m2, m3, shift x, shift y, fit x, fit y}. A point p of the frame (0 ... 1, y down) shows the
     * picture's 0.5 + shift + (m0 x + m1 y, m2 x + m3 y) with (x, y) = p - 0.5, and nothing where |x| > fit x / 2 or |y| > fit y / 2.
     */
    public float[] window() {
        double frame = pw / ph * fillY / fillX, shape = w / h, fx = 1, fy = 1;
        if (shape > frame * 1.0005) fy = frame / shape;
        else if (shape < frame / 1.0005) fx = shape / frame;
        double a = Math.toRadians(rot), c = Math.cos(a), s = Math.sin(a);
        return new float[]{(float) (c * w / (fx * pw)), (float) (-s * h / (fy * pw)), (float) (s * w / (fx * ph)), (float) (c * h / (fy * ph)),
                (float) (cx / pw - 0.5), (float) (cy / ph - 0.5), (float) fx, (float) fy};
    }

    // ---- geometry ----------------------------------------------------------------------------------------------------------

    /** Half the width / height of the upright rectangle around the turned box. */
    private double reachX() { double a = Math.toRadians(rot); return (Math.abs(Math.cos(a)) * w + Math.abs(Math.sin(a)) * h) / 2; }

    private double reachY() { double a = Math.toRadians(rot); return (Math.abs(Math.sin(a)) * w + Math.abs(Math.cos(a)) * h) / 2; }

    /** A point of the box on the picture: (-1, -1) its top left corner, (0, -1) the middle of its top side, (1, 1) bottom right... */
    public double[] point(double hx, double hy) {
        double a = Math.toRadians(rot), c = Math.cos(a), s = Math.sin(a), x = hx * w / 2, y = hy * h / 2;
        return new double[]{cx + x * c - y * s, cy + x * s + y * c};
    }

    public boolean contains(double x, double y) {
        double a = Math.toRadians(rot), c = Math.cos(a), s = Math.sin(a), dx = x - cx, dy = y - cy;
        return Math.abs(dx * c + dy * s) <= w / 2 && Math.abs(dy * c - dx * s) <= h / 2;
    }

    private boolean inside() {
        double e = 1e-7 * (pw + ph), x = reachX(), y = reachY();
        return cx - x >= -e && cx + x <= pw + e && cy - y >= -e && cy + y <= ph + e;
    }

    private void fit() {
        double k = Math.max(1, Math.max(2 * reachX() / pw, 2 * reachY() / ph));
        w /= k;
        h /= k;
    }

    private void bringInside() {
        double x = Math.min(reachX(), pw / 2), y = Math.min(reachY(), ph / 2);
        cx = clamp(cx, x, pw - x);
        cy = clamp(cy, y, ph - y);
    }

    private double minW() { return pw / fillX / MAX_ZOOM; }

    private double minH() { return ph / fillY / MAX_ZOOM; }

    // ---- drags: each gives a new box from the one at the press. snap = how near a line catches, 0 = no snapping ------------------

    /** The box moved by (dx, dy): its sides and middle catch the picture's sides and middle. */
    public CropBox moved(double dx, double dy, double snap) {
        CropBox b = copy();
        b.cx += dx;
        b.cy += dy;
        b.bringInside();
        if (snap > 0) {
            double[] x = nearest(b.cx, b.reachX(), pw, snap), y = nearest(b.cy, b.reachY(), ph, snap);
            if (x != null) { b.cx += x[0]; b.guideX = x[1]; }
            if (y != null) { b.cy += y[0]; b.guideY = y[1]; }
            b.bringInside();
        }
        return b;
    }

    /** {shift, line} that puts one side or the middle on one of the lines 0, size / 2, size; null when none is near. */
    private static double[] nearest(double middle, double reach, double size, double snap) {
        double[] best = null;
        for (double line : new double[]{size / 2, 0, size}) for (double at : new double[]{middle, middle - reach, middle + reach}) {
            double shift = line - at;
            if (Math.abs(shift) <= snap && (best == null || Math.abs(shift) < Math.abs(best[0]) - 1e-9)) best = new double[]{shift, line};
        }
        return best;
    }

    /**
     * A corner ({@code hx, hy} both -1 or 1) or a side (one of them 0) dragged to (x, y); the opposite one stays where it is.
     * @param keep the box keeps its shape
     */
    public CropBox resized(int hx, int hy, double x, double y, boolean keep, double snap) {
        CropBox b = copy();
        double a = Math.toRadians(rot), c = Math.cos(a), s = Math.sin(a);
        double[] anchor = point(-hx, -hy), grabbed = point(hx, hy);
        double vx = grabbed[0] - anchor[0], vy = grabbed[1] - anchor[1];
        if (keep || hx == 0 || hy == 0) {
            // Along the line from the opposite handle through this one: f = 1 is where it was.
            double length = Math.hypot(vx, vy), f = ((x - anchor[0]) * vx + (y - anchor[1]) * vy) / (length * length);
            double least = keep ? Math.max(minW() / w, minH() / h) : hx != 0 ? minW() / w : minH() / h;
            least = Math.min(1, least);
            f = Math.max(least, f);
            double lineX = Double.NaN, lineY = Double.NaN;
            if (snap > 0) {
                double best = snap;
                for (int i = 0; i < 6; i++) {
                    boolean across = i < 3;
                    double line = (across ? pw : ph) * (i % 3) / 2, from = across ? anchor[0] : anchor[1], v = across ? vx : vy;
                    if (Math.abs(v) < 0.2 * length) continue;
                    double g = (line - from) / v, off = Math.abs(g - ((x - anchor[0]) * vx + (y - anchor[1]) * vy) / (length * length)) * length;
                    if (g < least || off > best) continue;
                    best = off;
                    f = g;
                    lineX = across ? line : Double.NaN;
                    lineY = across ? Double.NaN : line;
                }
            }
            double lo = least, hi = f;
            b.stretch(this, anchor, hx, hy, f, keep, c, s);
            if (b.inside()) {
                b.guideX = lineX;
                b.guideY = lineY;
                return b;
            }
            for (int i = 0; i < 40; i++) {
                double mid = (lo + hi) / 2;
                b.stretch(this, anchor, hx, hy, mid, keep, c, s);
                if (b.inside()) lo = mid; else hi = mid;
            }
            b.stretch(this, anchor, hx, hy, lo, keep, c, s);
            return b;
        }
        if (snap > 0 && Math.abs(rot / 90 - Math.rint(rot / 90)) < 1e-4) {   // the corner itself on a line, each way on its own
            for (int i = 0; i < 3; i++) {
                double lineX = pw * i / 2, lineY = ph * i / 2;
                if (Double.isNaN(b.guideX) && Math.abs(x - lineX) <= snap) { x = lineX; b.guideX = lineX; }
                if (Double.isNaN(b.guideY) && Math.abs(y - lineY) <= snap) { y = lineY; b.guideY = lineY; }
            }
        }
        double dx = x - anchor[0], dy = y - anchor[1];
        double wantW = Math.max(Math.min(w, minW()), hx * (dx * c + dy * s)), wantH = Math.max(Math.min(h, minH()), hy * (dy * c - dx * s));
        double okW = Math.min(w, wantW), okH = Math.min(h, wantH);     // inside for certain: a part of the box at the press
        okW = b.grow(anchor, hx, hy, okW, okH, wantW, true, c, s);
        okH = b.grow(anchor, hx, hy, okW, okH, wantH, false, c, s);
        b.place(anchor, hx, hy, okW, okH, c, s);
        return b;
    }

    private void stretch(CropBox from, double[] anchor, int hx, int hy, double f, boolean keep, double c, double s) {
        place(anchor, hx, hy, keep || hx != 0 ? from.w * f : from.w, keep || hy != 0 ? from.h * f : from.h, c, s);
    }

    private void place(double[] anchor, int hx, int hy, double width, double height, double c, double s) {
        w = width;
        h = height;
        double x = hx * w / 2, y = hy * h / 2;
        cx = anchor[0] + x * c - y * s;
        cy = anchor[1] + x * s + y * c;
    }

    /** The largest width (or height) up to {@code want} with which the box is still inside the picture. */
    private double grow(double[] anchor, int hx, int hy, double okW, double okH, double want, boolean width, double c, double s) {
        double lo = width ? okW : okH, hi = want;
        for (int i = 0; i < 41; i++) {
            double at = i == 0 ? hi : (lo + hi) / 2;
            place(anchor, hx, hy, width ? at : okW, width ? okH : at, c, s);
            if (inside()) { lo = at; if (i == 0) return lo; } else hi = at;
        }
        return lo;
    }

    /** The box turned to {@code degrees}; it gets smaller where it would not fit. */
    public CropBox turned(double degrees, boolean snap) {
        CropBox b = copy();
        double d = degrees - 360 * Math.rint(degrees / 360), near = Math.rint(d / TURN_STEP) * TURN_STEP;
        if (snap && Math.abs(d - near) <= TURN_REACH) d = near;
        b.rot = d == -180 ? 180 : d;
        b.fit();
        b.bringInside();
        return b;
    }

    /** The box {@code f} times as large around its middle. */
    public CropBox scaled(double f) {
        CropBox b = copy();
        double k = Math.max(f, Math.min(1, Math.max(minW() / w, minH() / h)));
        b.w = w * k;
        b.h = h * k;
        b.fit();
        b.bringInside();
        return b;
    }

    /** The box with its middle at a pan (-1 ... 1 on each axis). */
    public CropBox panned(double panX, double panY) {
        CropBox b = copy();
        b.cx = pw * (0.5 + clamp(panX, -1, 1) * roomX());
        b.cy = ph * (0.5 + clamp(panY, -1, 1) * roomY());
        return b;
    }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
}
