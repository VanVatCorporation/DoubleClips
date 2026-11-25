package com.vanvatcorporation.doubleclips.commands;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.commands.base.CommandUtils;

/** Turns a track's sound off or on (preview and export), as one undo step. */
public class MuteTrackCommand implements CommandUtils.Command {
    private final EditingActivity activity;
    private final EditingActivity.Track track;
    private final boolean muted;
    private boolean before;

    public MuteTrackCommand(EditingActivity activity, EditingActivity.Track track, boolean muted) {
        this.activity = activity;
        this.track = track;
        this.muted = muted;
    }

    @Override
    public void execute() {
        before = track.muted;
        activity.setTrackMutedUi(track, muted);
    }

    @Override
    public void undo() {
        activity.setTrackMutedUi(track, before);
    }

    @Override
    public String toString() {
        return muted ? "Mute Track" : "Unmute Track";
    }
}
