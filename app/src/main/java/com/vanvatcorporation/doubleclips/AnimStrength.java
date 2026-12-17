package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.AnimationClip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;

/** How hard a clip's In / Out animation plays at a moment: its keyframes when it has some, else {@link AnimationClip#strength}. */
public final class AnimStrength {
    public static final float MIN = 0f, MAX = 2f;

    private AnimStrength() { }

    public static ValueType typeOf(boolean in) { return in ? ValueType.AnimInStrength : ValueType.AnimOutStrength; }

    public static AnimationClip slot(Clip clip, boolean in) { return in ? clip.inAnimation : clip.outAnimation; }

    public static boolean isKeyed(Clip clip, boolean in) {
        return clip != null && clip.keyframes != null && clip.keyframes.keyframes != null && clip.keyframes.isAnimated(typeOf(in));
    }

    public static float clamp(float v) {
        return Float.isNaN(v) || Float.isInfinite(v) ? 1f : Math.max(MIN, Math.min(MAX, v));
    }

    public static float plain(Clip clip, boolean in) {
        AnimationClip s = clip == null ? null : slot(clip, in);
        return s == null ? 1f : clamp(s.strength);
    }

    /** The strength at a global time. Safe to call from the render thread. */
    public static float at(Clip clip, boolean in, float globalTime) {
        float plain = plain(clip, in);
        if (!isKeyed(clip, in)) return plain;
        try {
            float v = clip.keyframes.getValueAtTime(clip, globalTime, typeOf(in));
            return Float.isNaN(v) || Float.isInfinite(v) ? plain : clamp(v);
        } catch (RuntimeException keyframesChanged) {
            return plain;
        }
    }
}
