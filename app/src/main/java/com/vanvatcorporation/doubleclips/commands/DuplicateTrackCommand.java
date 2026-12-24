package com.vanvatcorporation.doubleclips.commands;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.commands.base.CommandUtils;

/**
 * Duplicates a track as ONE undo step: the copy goes right below the original (a later track is drawn on top, so the copy
 * covers the original), with a real copy of every clip - not the same clip objects - and of each clip's end transition.
 * The copy is made on the first execute and kept, so redo puts the very same track back. Same as Desktop.
 */
public class DuplicateTrackCommand implements CommandUtils.Command {
    private final EditingActivity activity;
    private final EditingActivity.Track source;
    private EditingActivity.Track copy;

    public DuplicateTrackCommand(EditingActivity activity, EditingActivity.Track source) {
        this.activity = activity;
        this.source = source;
    }

    /** The new track (after the first execute), so the editor can select it. */
    public EditingActivity.Track getCopy() {
        return copy;
    }

    @Override
    public void execute() {
        if (copy == null) copy = deepCopy(source);
        int at = activity.timeline.tracks.indexOf(source) + 1;
        if (at <= 0) at = activity.timeline.tracks.size();
        activity.insertTrackUi(copy, at);
    }

    @Override
    public void undo() {
        if (copy != null) activity.removeTrackUi(copy);
    }

    static EditingActivity.Track deepCopy(EditingActivity.Track other) {
        EditingActivity.Track t = new EditingActivity.Track();
        t.copyUnknownKeysFrom(other);
        t.muted = other.muted;
        for (EditingActivity.Clip original : other.clips) {
            EditingActivity.Clip c = new EditingActivity.Clip(original);
            c.viewRef = null;                                   // the copy gets its own view
            c.endTransition = original.endTransition == null ? null : copyTransition(original.endTransition, c);
            t.clips.add(c);
        }
        // A duplicate must not join the groups of the original track's clips.
        com.vanvatcorporation.doubleclips.ClipGrouping.remapForCopy(t.clips, x -> x.groupId, (x, id) -> x.groupId = id);
        return t;                                               // timelineIndex / clip.trackIndex: set when it is inserted
    }

    private static EditingActivity.TransitionClip copyTransition(EditingActivity.TransitionClip o, EditingActivity.Clip owner) {
        EditingActivity.TransitionClip t = new EditingActivity.TransitionClip(owner);
        t.copyUnknownKeysFrom(o);
        t.trackIndex = o.trackIndex;
        t.startTime = o.startTime;
        t.duration = o.duration;
        t.copyTimingFrom(o);
        if (o.effect != null) {
            EditingActivity.EffectTemplate e = new EditingActivity.EffectTemplate(o.effect.style, o.effect.duration, o.effect.offset);
            e.type = o.effect.type;
            e.params = o.effect.params == null ? null : new java.util.HashMap<>(o.effect.params);
            t.effect = e;
        }
        return t;
    }

    @Override
    public String toString() {
        return "Duplicate Track " + (source.timelineIndex + 1);
    }
}
