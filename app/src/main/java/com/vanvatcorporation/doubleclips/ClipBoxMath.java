package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;

/**
 * Where a clip's box sits on the canvas, and the "cover the old box, keep its centre" retarget a template needs when the
 * user's media replaces the template's (iOS: TemplateRenderer.retarget). The centre formula is OpenGLEdit.buildClipMvp's,
 * for a static set of properties, so what is computed here is where the engine draws the clip.
 */
public final class ClipBoxMath {

    private ClipBoxMath() {
    }

    /**
     * The centre of the clip's drawn box in canvas pixels (origin top-left, y down). PosX / PosY is the canvas position of the
     * UNSCALED, unrotated top-left corner; the pivot (0..1 of the box) is only the origin of scale and rotation.
     */
    public static double[] center(EditingActivity.VideoProperties p, int clipW, int clipH, int canvasW, int canvasH, boolean stretchToFull) {
        double baseW = stretchToFull ? canvasW : clipW;
        double baseH = stretchToFull ? canvasH : clipH;
        double scaledW = baseW * p.getValue(EditingActivity.VideoProperties.ValueType.ScaleX);
        double scaledH = baseH * p.getValue(EditingActivity.VideoProperties.ValueType.ScaleY);
        double pivotX = p.getValue(EditingActivity.VideoProperties.ValueType.PivotX);
        double pivotY = p.getValue(EditingActivity.VideoProperties.ValueType.PivotY);
        double rot = p.getValue(EditingActivity.VideoProperties.ValueType.RotInRadians);
        double pivotCanvasX = p.getValue(EditingActivity.VideoProperties.ValueType.PosX) + pivotX * baseW;
        double pivotCanvasY = p.getValue(EditingActivity.VideoProperties.ValueType.PosY) + pivotY * baseH;
        double toCenterX = (0.5 - pivotX) * scaledW;
        double toCenterY = (0.5 - pivotY) * scaledH;
        double cos = Math.cos(rot), sin = Math.sin(rot);
        return new double[]{pivotCanvasX + toCenterX * cos - toCenterY * sin, pivotCanvasY + toCenterX * sin + toCenterY * cos};
    }

    /** The size the media gets: scaled to COVER the old box (at least as big on both sides), rounded, never below 1. */
    public static int[] coverSize(int oldW, int oldH, int mediaW, int mediaH) {
        double cover = Math.max(oldW / (double) mediaW, oldH / (double) mediaH);
        return new int[]{Math.max(1, (int) Math.round(mediaW * cover)), Math.max(1, (int) Math.round(mediaH * cover))};
    }

    /**
     * Gives the clip the new media's shape: scaled to cover the old box, centred on it. Everything else (scale, rotation,
     * pivot, keyframes) is kept; PosX / PosY - in the clip and in each of its keyframes - move by however much the box's
     * centre moved, so the new picture sits where the old one did. With stretch-to-fit every clip is drawn across the whole
     * canvas, so only the size changes.
     */
    public static void retarget(EditingActivity.Clip clip, int mediaW, int mediaH, int canvasW, int canvasH, boolean stretchToFull) {
        if (mediaW <= 0 || mediaH <= 0) return;
        int oldW = clip.width, oldH = clip.height;
        if (stretchToFull || oldW <= 0 || oldH <= 0) {
            clip.width = mediaW;
            clip.height = mediaH;
            return;
        }
        int[] size = coverSize(oldW, oldH, mediaW, mediaH);

        double[] staticBefore = clip.videoProperties == null ? null : center(clip.videoProperties, oldW, oldH, canvasW, canvasH, false);
        java.util.List<EditingActivity.Keyframe> keys = clip.keyframes == null || clip.keyframes.keyframes == null
                ? new java.util.ArrayList<>() : clip.keyframes.keyframes;
        double[][] keysBefore = new double[keys.size()][];
        for (int i = 0; i < keys.size(); i++) {
            EditingActivity.VideoProperties v = keys.get(i).value;
            keysBefore[i] = v == null ? null : center(v, oldW, oldH, canvasW, canvasH, false);
        }

        clip.width = size[0];
        clip.height = size[1];

        if (staticBefore != null) shift(clip.videoProperties, staticBefore, center(clip.videoProperties, size[0], size[1], canvasW, canvasH, false));
        for (int i = 0; i < keys.size(); i++) {
            EditingActivity.VideoProperties v = keys.get(i).value;
            if (v != null && keysBefore[i] != null) shift(v, keysBefore[i], center(v, size[0], size[1], canvasW, canvasH, false));
        }
    }

    private static void shift(EditingActivity.VideoProperties p, double[] before, double[] after) {
        p.valuePosX += (float) (before[0] - after[0]);
        p.valuePosY += (float) (before[1] - after[1]);
    }
}
