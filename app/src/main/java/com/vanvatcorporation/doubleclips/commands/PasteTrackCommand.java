package com.vanvatcorporation.doubleclips.commands;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.commands.base.CommandUtils;

/**
 * Paste a copied track as ONE undo step: the track goes right below {@code after} (the selected track), or at the end when
 * there is none. Same as Desktop's Paste Track. Undo takes the SAME track object out again and redo puts it back, so later
 * commands that hold its clips still point at the right objects.
 */
public class PasteTrackCommand implements CommandUtils.Command {
    private final EditingActivity activity;
    private final EditingActivity.Track pasted;
    private final EditingActivity.Track after;   // may be null

    public PasteTrackCommand(EditingActivity activity, EditingActivity.Track pasted, EditingActivity.Track after) {
        this.activity = activity;
        this.pasted = pasted;
        this.after = after;
    }

    @Override
    public void execute() {
        int at = after == null ? activity.timeline.tracks.size() : activity.timeline.tracks.indexOf(after) + 1;
        if (at <= 0) at = activity.timeline.tracks.size();   // `after` is no longer in the timeline
        activity.insertTrackUi(pasted, at);
    }

    @Override
    public void undo() {
        activity.removeTrackUi(pasted);
    }

    @Override
    public String toString() {
        return "Paste Track";
    }
}
