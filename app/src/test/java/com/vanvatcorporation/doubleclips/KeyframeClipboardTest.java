package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.*;

import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.EasingType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Keyframe;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties;

import org.junit.Test;

import java.util.List;

public class KeyframeClipboardTest {
    private static Clip clip(float start, float duration) {
        return new Clip("a.mp4", start, duration, 0, ClipType.VIDEO, false, 1280, 720);
    }

    private static Keyframe key(float time, float posX) {
        VideoProperties look = new VideoProperties();
        look.valuePosX = posX;
        return new Keyframe(time, look, EasingType.LINEAR);
    }

    @Test
    public void copiesToSeveralClipsWithoutSharing() {
        Clip from = clip(0, 6), same = clip(10, 6), shorter = clip(20, 2);
        assertFalse(KeyframeClipboard.canCopy(from));
        from.keyframes.keyframes.add(key(0, 0));
        from.keyframes.keyframes.add(key(4, 400));
        same.keyframes.keyframes.add(key(1, 7));

        List<Keyframe> keys = KeyframeClipboard.parse(KeyframeClipboard.toText(from));
        assertNotNull(keys);
        KeyframeClipboard.apply(same, keys, 30);
        KeyframeClipboard.apply(shorter, keys, 30);

        assertEquals(2, same.keyframes.keyframes.size());
        assertEquals(100f, same.keyframes.getValueAtTime(same, 11, VideoProperties.ValueType.PosX), 0.01f);
        assertEquals(100f, shorter.keyframes.getValueAtTime(shorter, 21, VideoProperties.ValueType.PosX), 0.01f);
        same.keyframes.keyframes.get(1).value.valuePosX = 1;
        assertEquals(400f, shorter.keyframes.keyframes.get(1).value.valuePosX, 0f);
        assertEquals(400f, from.keyframes.keyframes.get(1).value.valuePosX, 0f);
    }

    @Test
    public void ignoresAnythingElse() {
        assertNull(KeyframeClipboard.parse(null));
        assertNull(KeyframeClipboard.parse("hello \"time\""));
        assertNull(KeyframeClipboard.parse("{\"keyframes\":[]}"));
        Clip clip = clip(0, 2);
        clip.keyframes.keyframes.add(key(0, 5));
        assertNull(KeyframeClipboard.parse("[" + ProjectGson.forSave().toJson(clip) + "]"));
    }
}
