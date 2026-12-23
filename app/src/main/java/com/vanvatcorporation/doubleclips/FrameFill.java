package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType;

/**
 * A picture inside a frame of another shape: a template's clip keeps its own frame (width x height) when somebody puts their
 * media in it, and the picture is cut to fill that frame instead of growing over the rest of the canvas. The clip remembers the
 * media's size ({@link Clip#mediaWidth}, {@link Clip#mediaHeight}); 0 = the frame has the picture's own shape, as always.
 * The clip's crop (zoom and pan) works on top of it: the pan also picks which part of the cut picture shows.
 * Same rules and JSON keys on Desktop and iOS.
 */
public final class FrameFill {
    private FrameFill() {}

    /** {x, y}: how many times larger than the frame the picture is on each side once it fills it (1 = that side fits exactly). */
    public static float[] of(Clip clip) {
        if (clip == null || (clip.type != ClipType.VIDEO && clip.type != ClipType.IMAGE)) return new float[]{1f, 1f};
        return of(clip.mediaWidth, clip.mediaHeight, clip.width, clip.height);
    }

    static float[] of(int mediaW, int mediaH, int frameW, int frameH) {
        if (mediaW <= 0 || mediaH <= 0 || frameW <= 0 || frameH <= 0) return new float[]{1f, 1f};
        double wider = ((double) mediaW / mediaH) / ((double) frameW / frameH);
        if (Math.abs(wider - 1) < 0.002) return new float[]{1f, 1f};   // the same shape, but for rounding
        return wider > 1 ? new float[]{(float) wider, 1f} : new float[]{1f, (float) (1 / wider)};
    }

    /**
     * What of the picture shows: {magnified x, magnified y, shift x, shift y}. A point p of the frame (0 ... 1) shows the
     * picture's (p - 0.5) / magnified + 0.5 + shift.
     */
    public static float[] window(float[] fill, float zoom, float panX, float panY) {
        float z = zoom > 1.0001f ? Math.min(zoom, 20f) : 1f;
        float x = z * fill[0], y = z * fill[1];
        return new float[]{x, y, clamp(panX) * room(x), clamp(panY) * room(y)};
    }

    /** How far the middle of the window can move to either side (a share of the picture). */
    public static float room(float magnified) { return magnified > 1.0001f ? 0.5f * (1f - 1f / magnified) : 0f; }

    private static float clamp(float v) { return Math.max(-1f, Math.min(1f, v)); }
}
