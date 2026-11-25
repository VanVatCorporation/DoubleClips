package com.vanvatcorporation.doubleclips.commands;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.commands.base.CommandUtils;

/**
 * Deletes a whole track with all its clips as ONE undo step (before, the track toolbar's Delete could not be undone).
 * Undo puts the same track back at the same place, with its clips.
 */
public class DeleteTrackCommand implements CommandUtils.Command {
    private final EditingActivity activity;
    private final EditingActivity.Track track;
    private int index = -1;

    public DeleteTrackCommand(EditingActivity activity, EditingActivity.Track track) {
        this.activity = activity;
        this.track = track;
    }

    @Override
    public void execute() {
        index = activity.timeline.tracks.indexOf(track);
        if (index < 0) return;
        activity.removeTrackUi(track);
    }

    @Override
    public void undo() {
        if (index < 0) return;
        activity.insertTrackUi(track, index);
    }

    @Override
    public String toString() {
        return "Delete Track " + (index + 1);
    }
}
