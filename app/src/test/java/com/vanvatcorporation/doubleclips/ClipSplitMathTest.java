package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.assertEquals;

import com.vanvatcorporation.doubleclips.helper.ClipSplitMath;

import org.junit.Test;

/** Finding 1: every split path cuts through the clip's speed, so the halves play exactly what was there before. */
public class ClipSplitMathTest {
    private static final float E = 1e-4f;

    private static ClipSplitMath.Result constant(float speed, float originalDuration, float startTrim, float endTrim,
                                                 float duration, float cut, boolean backwards) {
        ClipTimeMap map = ClipTimeMap.constant(speed);
        return ClipSplitMath.split(originalDuration, startTrim, endTrim, duration, cut, backwards, true, true,
                map::sourceOffset, map::localTime);
    }

    @Test
    public void normalSpeedCutsAtThePlayhead() {
        ClipSplitMath.Result r = constant(1f, 10f, 0f, 0f, 10f, 4f, false);
        assertEquals(0f, r.left.startClipTrim, E);
        assertEquals(6f, r.left.endClipTrim, E);
        assertEquals(4f, r.left.duration, E);
        assertEquals(4f, r.right.startClipTrim, E);
        assertEquals(0f, r.right.endClipTrim, E);
        assertEquals(6f, r.right.duration, E);
    }

    @Test
    public void doubleSpeedCutsInSourceTime() {
        // 10 s source at 2x = 5 s on the timeline; the cut at 2 s timeline is 4 s of source (the bug cut at 2 s source)
        ClipSplitMath.Result r = constant(2f, 10f, 0f, 0f, 5f, 2f, false);
        assertEquals(0f, r.left.startClipTrim, E);
        assertEquals(6f, r.left.endClipTrim, E);
        assertEquals(2f, r.left.duration, E);
        assertEquals(4f, r.right.startClipTrim, E);
        assertEquals(0f, r.right.endClipTrim, E);
        assertEquals(3f, r.right.duration, E);
        // nothing is lost or played twice: the halves add up to the clip
        assertEquals(5f, r.left.duration + r.right.duration, E);
    }

    @Test
    public void halfSpeedWithTrimsKeepsTheTrims() {
        // source 0..20, trims 2 and 3 -> 15 s of source at 0.5x = 30 s; cut at 10 s timeline = 5 s of source after the start trim
        ClipSplitMath.Result r = constant(0.5f, 20f, 2f, 3f, 30f, 10f, false);
        assertEquals(2f, r.left.startClipTrim, E);
        assertEquals(20f - 7f, r.left.endClipTrim, E);
        assertEquals(10f, r.left.duration, E);
        assertEquals(7f, r.right.startClipTrim, E);
        assertEquals(3f, r.right.endClipTrim, E);
        assertEquals(20f, r.right.duration, E);
    }

    @Test
    public void reversedVideoLeftHalfIsTheSourceEnd() {
        // reversed, 2x: the left half plays source 10 -> 6, the right half 6 -> 0
        ClipSplitMath.Result r = constant(2f, 10f, 0f, 0f, 5f, 2f, true);
        assertEquals(6f, r.left.startClipTrim, E);
        assertEquals(0f, r.left.endClipTrim, E);
        assertEquals(2f, r.left.duration, E);
        assertEquals(0f, r.right.startClipTrim, E);
        assertEquals(4f, r.right.endClipTrim, E);
        assertEquals(3f, r.right.duration, E);
    }

    @Test
    public void speedCurveCutsByTimelineLength() {
        ClipTimeMap map = ClipTimeMap.curve(t -> 1.0 + t); // speeds up over the clip
        float cut = 2f;
        ClipSplitMath.Result r = ClipSplitMath.split(30f, 0f, 0f, 6f, cut, false, true, false,
                map::sourceOffset, map::localTime);
        float used = (float) map.sourceOffset(cut); // integral of 1+t over 0..2 = 4
        assertEquals(4f, used, 0.01f);
        assertEquals(30f - used, r.left.endClipTrim, 0.01f);
        assertEquals(used, r.right.startClipTrim, 0.01f);
        assertEquals(2f, r.left.duration, E);
        assertEquals(4f, r.right.duration, E);
    }

    @Test
    public void imageOrTextIgnoresSpeed() {
        ClipTimeMap map = ClipTimeMap.constant(3f);
        ClipSplitMath.Result r = ClipSplitMath.split(8f, 0f, 0f, 8f, 3f, false, false, true,
                map::sourceOffset, map::localTime);
        assertEquals(3f, r.left.duration, E);
        assertEquals(5f, r.right.duration, E);
        assertEquals(3f, r.right.startClipTrim, E);
    }
}
