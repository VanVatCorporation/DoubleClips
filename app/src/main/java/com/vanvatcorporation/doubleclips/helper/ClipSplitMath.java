package com.vanvatcorporation.doubleclips.helper;

import java.util.function.DoubleUnaryOperator;

/**
 * Where a split leaves the two halves of a clip: their trims (source seconds) and their lengths on the timeline.
 * <p>
 * Pure Java (no Android types), so every split path (the toolbar's direct split and {@code SplitClipCommand}) shares the
 * same maths and it runs in JVM tests. The speed is passed in as the clip's time map: {@code localToSource} is how much
 * source the clip has used after a number of timeline seconds, {@code sourceToLocal} the inverse.
 */
public final class ClipSplitMath {
    private ClipSplitMath() {}

    /** One half after the split. */
    public static final class Half {
        public final float startClipTrim, endClipTrim, duration;

        Half(float startClipTrim, float endClipTrim, float duration) {
            this.startClipTrim = startClipTrim;
            this.endClipTrim = endClipTrim;
            this.duration = duration;
        }
    }

    /** The left half (the clip that keeps its place) and the right half (the new clip that starts at the cut). */
    public static final class Result {
        public final Half left, right;

        Result(Half left, Half right) {
            this.left = left;
            this.right = right;
        }
    }

    /**
     * @param originalDuration the source's full length (seconds)
     * @param startClipTrim    the trim at the source's start
     * @param endClipTrim      the trim at the source's end
     * @param duration         the clip's current length on the timeline
     * @param localCut         the cut, in seconds from the clip's start on the timeline
     * @param backwards        a reversed video: its left edge is the source's END
     * @param followsSpeed     video / audio with a known source length: the speed maps timeline to source time
     * @param constantSpeed    the speed is one number (no speed keyframes)
     * @param localToSource    timeline seconds from the clip's start -> source seconds used (the speed integral)
     * @param sourceToLocal    source seconds -> timeline seconds at the clip's speed
     */
    public static Result split(float originalDuration, float startClipTrim, float endClipTrim, float duration,
                               float localCut, boolean backwards, boolean followsSpeed, boolean constantSpeed,
                               DoubleUnaryOperator localToSource, DoubleUnaryOperator sourceToLocal) {
        // The cut point in source seconds: the speed (a number or a curve) decides how much source the first part used.
        float cutInSource = followsSpeed ? (float) localToSource.applyAsDouble(localCut) : localCut;

        // A reversed video plays its used range backwards, so the LEFT part is the source's LATER half: it keeps the end
        // trim and now starts (in source terms) at the cut; the right part plays what lies before the cut.
        float cutSource = backwards ? (originalDuration - endClipTrim) - cutInSource : cutInSource + startClipTrim;

        float leftStart = backwards ? cutSource : startClipTrim;
        float leftEnd = backwards ? endClipTrim : originalDuration - cutSource;
        float rightStart = backwards ? startClipTrim : cutSource;
        float rightEnd = backwards ? originalDuration - cutSource : endClipTrim;

        float leftSource = originalDuration - leftEnd - leftStart;
        float rightSource = originalDuration - rightEnd - rightStart;

        float leftDuration, rightDuration;
        if (!followsSpeed) {
            leftDuration = leftSource;
            rightDuration = rightSource;
        } else if (constantSpeed) {
            leftDuration = (float) sourceToLocal.applyAsDouble(Math.max(0, leftSource));
            rightDuration = (float) sourceToLocal.applyAsDouble(Math.max(0, rightSource));
        } else {
            // A curve starts over at the second half, so the halves are cut by TIMELINE length (iOS): the first is
            // what was played, the second is what was left.
            leftDuration = localCut;
            rightDuration = Math.max(0f, duration - localCut);
        }
        return new Result(new Half(leftStart, leftEnd, leftDuration), new Half(rightStart, rightEnd, rightDuration));
    }
}
