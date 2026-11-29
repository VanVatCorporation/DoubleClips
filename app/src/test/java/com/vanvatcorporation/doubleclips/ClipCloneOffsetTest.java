package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.assertEquals;

import com.vanvatcorporation.doubleclips.helper.ClipGroupMath;

import org.junit.Test;

/** Finding 4: a cloned group keeps its tracks and lands after the original without covering any clip. */
public class ClipCloneOffsetTest {
    private static final float E = 1e-4f;

    @Test
    public void clipsOnTwoTracksMoveByTheGroupLength() {
        // A on track 0 (0..3), B on track 1 (0..3): copies go to 3..6 on their OWN tracks
        float[][][] existing = {{{0, 3}}, {{0, 3}}};
        float offset = ClipGroupMath.cloneGroupOffset(new float[]{0, 0}, new float[]{3, 3}, new int[]{0, 1}, existing);
        assertEquals(3f, offset, E);
    }

    @Test
    public void adjacentClipsDoNotCoverEachOther() {
        // A1 0..3 and A2 3..6 on one track: the copies go to 6..9 and 9..12 (the bug put A1's copy on top of A2)
        float[][][] existing = {{{0, 3}, {3, 6}}};
        float offset = ClipGroupMath.cloneGroupOffset(new float[]{0, 3}, new float[]{3, 3}, new int[]{0, 0}, existing);
        assertEquals(6f, offset, E);
    }

    @Test
    public void aClipAfterTheSelectionPushesTheGroupFurther() {
        // selection: 0..2 on track 0 and 1..2 on track 1; another clip sits at 3..5 on track 1
        float[][][] existing = {{{0, 2}}, {{1, 2}, {3, 5}}};
        float offset = ClipGroupMath.cloneGroupOffset(new float[]{0, 1}, new float[]{2, 1}, new int[]{0, 1}, existing);
        // offset 2 would put the track-1 copy at 3..4, on the 3..5 clip -> pushed to 5 - 1 = 4
        assertEquals(4f, offset, E);
    }

    @Test
    public void emptySelection() {
        assertEquals(0f, ClipGroupMath.cloneGroupOffset(new float[0], new float[0], new int[0], new float[0][][]), E);
    }
}
