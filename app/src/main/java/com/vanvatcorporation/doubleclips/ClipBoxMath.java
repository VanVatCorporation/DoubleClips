package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;

/**
 * Where a clip's box sits on the canvas, and what happens to it when the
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

    /**
     * Puts media of this size in the clip's frame. The frame, and with it the place, the keyframes, the masks and the animations,
     * stays exactly the template's; the picture is cut to fill it, centred ({@link FrameFill}). Nothing happens for a media of
     * unknown size. With stretch-to-fit (or a frame of unknown size) the clip simply takes the media's size.
     */
    public static void retarget(EditingActivity.Clip clip, int mediaW, int mediaH, boolean stretchToFull) {
        if (mediaW <= 0 || mediaH <= 0) return;
        boolean framed = !stretchToFull && clip.width > 0 && clip.height > 0;
        if (!framed) {
            clip.width = mediaW;
            clip.height = mediaH;
        }
        clip.mediaWidth = framed ? mediaW : 0;
        clip.mediaHeight = framed ? mediaH : 0;
    }
}
