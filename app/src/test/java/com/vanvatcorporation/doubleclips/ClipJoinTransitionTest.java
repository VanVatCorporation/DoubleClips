package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.TransitionClip;

import org.junit.Test;

/** Two touching clips always carry a transition; only one that is drawn may stop them from being joined. */
public class ClipJoinTransitionTest {

    private static ClipCombiner.Refusal join(ClipType type, String style) {
        Clip left = new Clip("a.mp4", 0, 3, 0, type, true, 640, 360), right = new Clip("a.mp4", 3, 3, 0, type, true, 640, 360);
        left.originalDuration = right.originalDuration = 6;
        left.endClipTrim = 3;
        right.startClipTrim = 3;
        left.endTransition = new TransitionClip(left, right, 0.5f);
        left.endTransition.effect.style = style;
        left.endTransitionEnabled = true;
        if (type == ClipType.AUDIO) assertNull(FXCommandEmitter.windowBetween(left, right));
        return ClipCombiner.check(left, right, 30);
    }

    @Test
    public void onlyADrawnTransitionStopsAJoin() {
        assertEquals(ClipCombiner.Refusal.NONE, join(ClipType.VIDEO, "none"));
        assertEquals(ClipCombiner.Refusal.NONE, join(ClipType.VIDEO, null));
        assertEquals(ClipCombiner.Refusal.TRANSITION, join(ClipType.VIDEO, "fade"));
        assertEquals(ClipCombiner.Refusal.NONE, join(ClipType.AUDIO, "none"));
        assertEquals(ClipCombiner.Refusal.NONE, join(ClipType.AUDIO, "fade"));
    }
}
