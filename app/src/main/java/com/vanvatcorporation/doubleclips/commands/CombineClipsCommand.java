package com.vanvatcorporation.doubleclips.commands;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.commands.base.CommandUtils;

/**
 * Joins two clips (see {@link com.vanvatcorporation.doubleclips.ClipCombiner}) as one undo step.
 * <p>
 * The joined clip is a new object and the two clips it replaces are never edited, so Undo puts back exactly what was there. Redo puts
 * back the SAME joined clip, so commands recorded after the join stay valid. Mirrors {@link SplitClipCommand}.
 */
public class CombineClipsCommand implements CommandUtils.Command {
    private final EditingActivity activity;
    private final EditingActivity.Clip left, right, merged;
    private boolean joined = false;

    public CombineClipsCommand(EditingActivity activity, EditingActivity.Clip left, EditingActivity.Clip right, EditingActivity.Clip merged) {
        this.activity = activity;
        this.left = left;
        this.right = right;
        this.merged = merged;
    }

    public EditingActivity.Clip merged() { return merged; }

    private EditingActivity.Track track() {
        return activity.timeline.tracks.get(left.trackIndex);
    }

    @Override
    public void execute() {
        if (joined) return;
        // Nothing may stay selected that is about to leave the track.
        if (EditingActivity.selectedClip == left || EditingActivity.selectedClip == right) activity.deselectingClip();

        EditingActivity.Track track = track();
        track.removeClip(left);
        track.removeClip(right);
        activity.detachClipUi(left);
        activity.detachClipUi(right);

        track.addClip(merged);
        track.sortClips();
        activity.attachClipUi(track, merged);
        activity.afterGroupEdit();
        joined = true;
    }

    @Override
    public void undo() {
        if (!joined) return;
        if (EditingActivity.selectedClip == merged) activity.deselectingClip();

        EditingActivity.Track track = track();
        track.removeClip(merged);
        activity.detachClipUi(merged);

        track.addClip(left);
        track.addClip(right);
        track.sortClips();
        activity.attachClipUi(track, left);
        activity.attachClipUi(track, right);
        activity.afterGroupEdit();
        joined = false;
    }

    @Override
    public String toString() {
        return "Join Clips: " + left.getClipName();
    }
}
