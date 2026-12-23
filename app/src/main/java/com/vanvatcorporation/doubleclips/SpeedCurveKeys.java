package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.EasingType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Keyframe;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;

import java.util.ArrayList;
import java.util.List;

/** A {@link SpeedCurve} on a clip: written as its Speed keyframes and read back from them. */
public final class SpeedCurveKeys {

    private SpeedCurveKeys() {}

    /** The seconds of footage the clip plays. */
    public static double footage(Clip clip) { return Math.max(0, clip.originalDuration - clip.startClipTrim - clip.endClipTrim); }

    /** The clip's curve, or null when its speed doesn't change over time. */
    public static SpeedCurve read(Clip clip) {
        if (!clip.keyframes.isAnimated(ValueType.Speed)) return null;
        List<Float> times = new ArrayList<>();
        for (Keyframe k : clip.keyframes.keyframes) if (k.animates(ValueType.Speed)) times.add(k.getLocalTime());
        ClipTimeMap map = clip.timeMap();
        return SpeedCurve.fromKeys(times, map::speedAt, map::sourceOffset, clip.duration, footage(clip));
    }

    /** Gives the clip this curve (null = plain 1x) in place of any speed it had. The caller refits the clip's length. */
    public static void write(Clip clip, SpeedCurve curve, int frameRate) {
        List<Keyframe> left = new ArrayList<>();
        for (Keyframe original : clip.keyframes.keyframes) {
            Keyframe k = original.copy();   // a copied clip shares its keyframe objects with the original
            k.animate(ValueType.Speed, false);
            if (!KeyframeChannels.holdsNothing(k.channels)) left.add(k);
        }
        clip.keyframes.keyframes.clear();
        clip.keyframes.keyframes.addAll(left);
        clip.videoProperties.setValue(1f, ValueType.Speed);
        if (curve == null) return;
        for (float[] key : curve.keys(footage(clip))) {
            float time = frameRate > 0 ? Math.round(key[0] * frameRate) / (float) frameRate : key[0];   // keyframes live on the frame grid
            Keyframe k = clip.keyframes.keyframeAtLocal(time);
            if (k == null) {
                k = new Keyframe(time, clip.keyframes.resolved(clip, clip.startTime + time), EasingType.EASE_IN_OUT_SINE);
                k.setLocalFrame(Math.round(time * frameRate));
                k.channels = new ArrayList<>();
                clip.keyframes.keyframes.add(k);
                clip.keyframes.sortKeyframe();
            }
            k.animate(ValueType.Speed, true);
            k.value.setValue(key[1], ValueType.Speed);
        }
    }
}
