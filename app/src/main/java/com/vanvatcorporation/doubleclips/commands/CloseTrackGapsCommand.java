package com.vanvatcorporation.doubleclips.commands;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.commands.base.CommandUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * "Close gaps" (the track toolbar's Auto snap): lines the clips of one track up back to back in start-time order. The first
 * clip stays where it is; every later clip starts where the one before it ends, so gaps (and overlaps) in that track
 * disappear. ONE undo step; a clip's end transition moves with it. Same as Desktop's CloseTrackGapsCommand.
 */
public class CloseTrackGapsCommand implements CommandUtils.Command {
    private final EditingActivity activity;
    private final List<EditingActivity.Clip> clips = new ArrayList<>();
    private final List<Float> oldStarts = new ArrayList<>();
    private final List<Float> newStarts = new ArrayList<>();

    public CloseTrackGapsCommand(EditingActivity activity, EditingActivity.Track track) {
        this.activity = activity;
        List<EditingActivity.Clip> sorted = new ArrayList<>(track.clips);
        sorted.sort((a, b) -> Float.compare(a.startTime, b.startTime));
        float cursor = 0;
        for (int i = 0; i < sorted.size(); i++) {
            EditingActivity.Clip c = sorted.get(i);
            float start = i == 0 ? c.startTime : cursor;
            clips.add(c);
            oldStarts.add(c.startTime);
            newStarts.add(start);
            cursor = start + c.duration;
        }
    }

    /** True when at least one clip would move: otherwise there is nothing to undo, so no step is recorded. */
    public boolean hasChanges() {
        for (int i = 0; i < clips.size(); i++) {
            if (Math.abs(oldStarts.get(i) - newStarts.get(i)) > 0.0005f) return true;
        }
        return false;
    }

    @Override
    public void execute() {
        activity.applyClipStarts(clips, newStarts);
    }

    @Override
    public void undo() {
        activity.applyClipStarts(clips, oldStarts);
    }

    @Override
    public String toString() {
        return "Close Gaps";
    }
}
