package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.*;

import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.EasingType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Keyframe;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties;

import org.junit.Test;

public class KeyframeCutTest {
    /** Starts at 2 s and lasts 6 s; {@code keys} = time, Pos X, time, Pos X... */
    private static Clip clip(EasingType easing, float... keys) {
        Clip c = new Clip("a.jpg", 2, 6, 0, ClipType.IMAGE, false, 200, 100);
        c.originalDuration = 6;
        for (int i = 0; i < keys.length; i += 2) {
            VideoProperties look = new VideoProperties();
            look.valuePosX = keys[i + 1];
            c.keyframes.keyframes.add(new Keyframe(keys[i], look, easing));
        }
        return c;
    }

    private static float x(Clip c, float time) {
        return c.keyframes.getValueAtTime(c, time, VideoProperties.ValueType.PosX);
    }

    private static String keys(Clip c) {
        StringBuilder s = new StringBuilder();
        for (Keyframe k : c.keyframes.keyframes) s.append(k.getLocalTime()).append(k.easing).append(k.channels).append(k.value.valuePosX).append(' ');
        return s.toString();
    }

    @Test
    public void splitKeepsTheMotionWithoutNegativeTimes() {
        for (EasingType easing : EasingType.values()) {
            for (float cut : new float[]{2.5f, 3.3f, 4.7f, 6.1f}) {
                String what = easing + " at " + cut;
                Clip left = clip(easing, .2f, 0, 2f, 100, 5f, 300), whole = clip(easing, .2f, 0, 2f, 100, 5f, 300);
                Clip right = left.splitOff(cut, 30);
                assertEquals(what, 6f, left.duration + right.duration, 1e-3f);
                for (Keyframe k : right.keyframes.keyframes) assertTrue(what, k.getLocalTime() >= 0f);
                for (int f = 60; f < 240; f++) {
                    float t = f / 30f;
                    assertEquals(what + ", " + t, x(whole, t), x(t < cut ? left : right, t), 2.1f);
                }
                assertEquals(what, keys(whole), keys(ClipCombiner.combine(left, right, ClipCombiner.Policy.SAME, 30)));
            }
        }
    }

    @Test
    public void finishedMotionBecomesAPlainValue() {
        Clip right = clip(EasingType.LINEAR, .5f, 0, 1f, 80).splitOff(5, 30);
        assertTrue(right.keyframes.keyframes.isEmpty());
        assertEquals(80f, right.videoProperties.valuePosX, 0f);
    }

    @Test
    public void laterMotionOnlyMoves() {
        Clip left = clip(EasingType.LINEAR, 3, 0, 4, 80), right = left.splitOff(3, 30);
        assertEquals(2, right.keyframes.keyframes.size());
        assertEquals(2f, right.keyframes.keyframes.get(0).getLocalTime(), 1e-4f);
        assertEquals(3f, left.keyframes.keyframes.get(0).getLocalTime(), 0f);
    }
}
