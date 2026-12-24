package com.vanvatcorporation.doubleclips.impl;

import android.graphics.Matrix;
import android.view.View;

/**
 * Canvas pixels (the project's resolution) to and from the pixels of an overlay that is a sibling of the canvas pane.
 * The pane is laid out at the size that fits the screen (EditingActivity.fitPreviewCanvas), not at the project's
 * resolution, so the enlargement is its laid-out size over the canvas size, followed by the pane's own view matrix.
 * Read live: the pane is laid out again whenever the preview area changes.
 */
final class CanvasPaneMapping {

    private final View pane;
    private final View overlay;
    private final int canvasW, canvasH;
    private final Matrix matrix = new Matrix();
    private final Matrix inverse = new Matrix();

    CanvasPaneMapping(View pane, View overlay, int canvasW, int canvasH) {
        this.pane = pane;
        this.overlay = overlay;
        this.canvasW = Math.max(1, canvasW);
        this.canvasH = Math.max(1, canvasH);
    }

    private Matrix current() {
        matrix.reset();
        if (pane.getWidth() > 0 && pane.getHeight() > 0) {
            matrix.setScale(pane.getWidth() / (float) canvasW, pane.getHeight() / (float) canvasH);
        }
        matrix.postConcat(pane.getMatrix());
        matrix.postTranslate(pane.getLeft() - overlay.getLeft(), pane.getTop() - overlay.getTop());
        return matrix;
    }

    /** Canvas pixels -> overlay pixels. */
    float[] toOverlay(double x, double y) {
        float[] p = {(float) x, (float) y};
        current().mapPoints(p);
        return p;
    }

    /** Overlay point -> canvas pixels, or null if the pane is scaled to nothing. */
    float[] toCanvas(float x, float y) {
        if (!current().invert(inverse)) return null;
        float[] p = {x, y};
        inverse.mapPoints(p);
        return p;
    }

    /** On-screen pixels per canvas pixel. */
    double scale() {
        float[] v = {1f, 0f};
        current().mapVectors(v);
        double d = Math.hypot(v[0], v[1]);
        return d > 1e-6 ? d : 1;
    }
}
