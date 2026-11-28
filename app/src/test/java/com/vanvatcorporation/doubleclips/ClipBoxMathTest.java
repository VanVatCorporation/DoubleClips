package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;

import org.junit.Test;

public class ClipBoxMathTest {

    private static EditingActivity.Clip clip(int w, int h) {
        return new EditingActivity.Clip("a.mp4", 0f, 2f, 0, EditingActivity.ClipType.VIDEO, true, w, h);
    }

    private static double[] centre(EditingActivity.Clip c, EditingActivity.VideoProperties p) {
        return ClipBoxMath.center(p, c.width, c.height, 1080, 1920, false);
    }

    private static void assertKeepsCentre(EditingActivity.Clip c, int mediaW, int mediaH) {
        double[] before = centre(c, c.videoProperties);
        ClipBoxMath.retarget(c, mediaW, mediaH, 1080, 1920, false);
        double[] after = centre(c, c.videoProperties);
        assertEquals(before[0], after[0], 0.01);
        assertEquals(before[1], after[1], 0.01);
    }

    @Test public void coverCoversTheOldBox() {
        int[] size = ClipBoxMath.coverSize(1080, 1920, 1920, 1080);    // a landscape video into a portrait box
        assertTrue(size[0] >= 1080 && size[1] >= 1920);
        assertEquals(1920, size[1]);
        assertEquals(3413, size[0]);
    }

    @Test public void plainClipKeepsItsCentre() {
        EditingActivity.Clip c = clip(1080, 1920);
        c.videoProperties.valuePosX = 40;
        c.videoProperties.valuePosY = -25;
        assertKeepsCentre(c, 1920, 1080);
    }

    @Test public void scaledRotatedClipWithAPivotKeepsItsCentre() {
        EditingActivity.Clip c = clip(800, 600);
        c.videoProperties.valueScaleX = 0.6f;
        c.videoProperties.valueScaleY = 0.45f;
        c.videoProperties.valueRot = 30f;
        c.videoProperties.valuePivotX = 0.2f;
        c.videoProperties.valuePivotY = 0.7f;
        c.videoProperties.valuePosX = 120;
        c.videoProperties.valuePosY = 340;
        assertKeepsCentre(c, 3000, 4000);
    }

    @Test public void everyKeyframeKeepsItsCentreToo() {
        EditingActivity.Clip c = clip(1080, 1920);
        EditingActivity.VideoProperties k = new EditingActivity.VideoProperties();
        k.valuePosX = 200;
        k.valuePosY = 80;
        k.valueScaleX = 1.4f;
        k.valueScaleY = 1.4f;
        k.valueRot = 12f;
        c.keyframes.keyframes.add(new EditingActivity.Keyframe(1f, k, EditingActivity.EasingType.LINEAR));
        double[] before = centre(c, k);
        ClipBoxMath.retarget(c, 1920, 1080, 1080, 1920, false);
        double[] after = centre(c, k);
        assertEquals(before[0], after[0], 0.01);
        assertEquals(before[1], after[1], 0.01);
    }

    @Test public void stretchToFitOnlyChangesTheSize() {
        EditingActivity.Clip c = clip(1080, 1920);
        c.videoProperties.valuePosX = 10;
        ClipBoxMath.retarget(c, 640, 360, 1080, 1920, true);
        assertEquals(640, c.width);
        assertEquals(360, c.height);
        assertEquals(10, c.videoProperties.valuePosX, 1e-6);
    }
}
