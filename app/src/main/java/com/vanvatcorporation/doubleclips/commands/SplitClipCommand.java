package com.vanvatcorporation.doubleclips.commands;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.commands.base.CommandUtils;

/**
 * Splits a clip at a timeline time as one undo step.
 * <p>
 * The cut itself is {@link EditingActivity.Clip#splitOff(float, int)}, the same maths as every other split path, so a clip
 * with a speed (a number or a curve) or a reversed video is cut where the playhead shows it. Redo puts back the SAME
 * right-hand clip object, so commands recorded after the split that point at it stay valid.
 */
public class SplitClipCommand implements CommandUtils.Command {
    private final EditingActivity activity;
    private final EditingActivity.Clip originalClip;
    private final float splitTime;
    private EditingActivity.Clip secondaryClip;

    // The clip before the split
    private float beforeStartClipTrim, beforeEndClipTrim, beforeDuration, beforeFadeOut;
    // The left half after the split (redo)
    private float afterStartClipTrim, afterEndClipTrim, afterDuration;

    private boolean wasSplit = false;

    public SplitClipCommand(EditingActivity activity, EditingActivity.Clip clip, float globalSplitTime) {
        this.activity = activity;
        this.originalClip = clip;
        this.splitTime = globalSplitTime;
    }

    private EditingActivity.Track track() {
        return activity.timeline.tracks.get(originalClip.trackIndex);
    }

    @Override
    public void execute() {
        if (wasSplit) return;
        if (secondaryClip == null) {
            beforeStartClipTrim = originalClip.startClipTrim;
            beforeEndClipTrim = originalClip.endClipTrim;
            beforeDuration = originalClip.getDuration();
            beforeFadeOut = originalClip.audioFadeOut;

            secondaryClip = originalClip.splitOff(splitTime, activity.projectFrameRate());

            afterStartClipTrim = originalClip.startClipTrim;
            afterEndClipTrim = originalClip.endClipTrim;
            afterDuration = originalClip.getDuration();
        } else {
            originalClip.startClipTrim = afterStartClipTrim;
            originalClip.endClipTrim = afterEndClipTrim;
            originalClip.setDuration(afterDuration);
            originalClip.audioFadeOut = 0f;
        }

        EditingActivity.Track track = track();
        track.addClip(secondaryClip);
        track.sortClips();
        activity.attachClipUi(track, secondaryClip);
        activity.revalidationClipView(originalClip);
        activity.afterGroupEdit();
        wasSplit = true;
    }

    @Override
    public void undo() {
        if (!wasSplit) return;
        EditingActivity.Track track = activity.timeline.getTrackFromClip(secondaryClip);
        if (track != null) track.removeClip(secondaryClip);
        if (EditingActivity.selectedClip == secondaryClip) activity.deselectingClip();
        activity.detachClipUi(secondaryClip);

        originalClip.startClipTrim = beforeStartClipTrim;
        originalClip.endClipTrim = beforeEndClipTrim;
        originalClip.setDuration(beforeDuration);
        originalClip.audioFadeOut = beforeFadeOut;
        activity.revalidationClipView(originalClip);
        activity.afterGroupEdit();
        wasSplit = false;
    }

    @Override
    public String toString() {
        return "Split Clip: " + originalClip.getClipName();
    }
}
