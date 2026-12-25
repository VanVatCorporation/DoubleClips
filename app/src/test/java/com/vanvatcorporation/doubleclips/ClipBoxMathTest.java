package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;

import org.junit.Test;

/** Somebody's media in a template's clip: the frame stays the template's, the picture is cut to it ({@link FrameFill}). */
public class ClipBoxMathTest {

    private static EditingActivity.Clip clip(int w, int h) {
        return new EditingActivity.Clip("a.mp4", 0f, 2f, 0, EditingActivity.ClipType.VIDEO, true, w, h);
    }

    @Test public void theFrameItsPlaceAndItsKeyframesStay() {
        EditingActivity.Clip c = clip(3500, 2333);
        c.videoProperties.valuePosX = 40;
        EditingActivity.VideoProperties k = new EditingActivity.VideoProperties();
        k.valuePosX = 200;
        c.keyframes.keyframes.add(new EditingActivity.Keyframe(1f, k, EditingActivity.EasingType.LINEAR));
        ClipBoxMath.retarget(c, 1080, 2336, false);
        assertEquals(3500, c.width);
        assertEquals(2333, c.height);
        assertEquals(40, c.videoProperties.valuePosX, 1e-6);
        assertEquals(200, c.keyframes.keyframes.get(0).value.valuePosX, 1e-6);
        float[] w = CropBox.of(FrameFill.pictureAspect(c), 1, FrameFill.of(c), 1, 1, 0, 0, 0).window();
        assertEquals(1f, w[0], 1e-6);
        assertEquals((2336 / 1080.0) * (3500 / 2333.0), 1 / w[3], 1e-4);   // a tall picture is cut above and below
    }

    @Test public void theCropWorksOnTopAndStopsAtTheEdges() {
        EditingActivity.Clip c = clip(1080, 1920);
        ClipBoxMath.retarget(c, 1920, 1080, false);
        float[] w = CropBox.of(FrameFill.pictureAspect(c), 1, FrameFill.of(c), 2, 1, 0, 1, -1).window();
        assertEquals(1, 0.5 + w[4] + 0.5 * w[0], 1e-5);
        assertEquals(0, 0.5 + w[5] - 0.5 * w[3], 1e-5);
    }

    @Test public void aCopyKeepsTheCut() {
        EditingActivity.Clip c = clip(1080, 1920);
        ClipBoxMath.retarget(c, 1920, 1080, false);
        EditingActivity.Clip copy = new EditingActivity.Clip(c);
        assertEquals(1920, copy.mediaWidth);
        assertEquals(1080, copy.mediaHeight);
    }

    @Test public void theSameShapeIsNotCut() {
        EditingActivity.Clip c = clip(1920, 1080);
        ClipBoxMath.retarget(c, 3840, 2160, false);
        assertArrayEquals(new float[]{1f, 1f}, FrameFill.of(c), 0f);
    }

    @Test public void stretchToFitTakesTheMediasSize() {
        EditingActivity.Clip c = clip(1080, 1920);
        c.videoProperties.valuePosX = 10;
        ClipBoxMath.retarget(c, 640, 360, true);
        assertEquals(640, c.width);
        assertEquals(360, c.height);
        assertEquals(0, c.mediaWidth);
        assertEquals(10, c.videoProperties.valuePosX, 1e-6);
    }
}
