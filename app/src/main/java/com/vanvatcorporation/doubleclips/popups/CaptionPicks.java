package com.vanvatcorporation.doubleclips.popups;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;

import java.util.ArrayList;
import java.util.List;

/** The clips the captions sheet was told to use. A chosen clip that is deleted is left out until an undo brings it back. */
public final class CaptionPicks {
    /** Whose sound is heard; none = the whole timeline. */
    final List<EditingActivity.Clip> audio = new ArrayList<>();
    /** The text clip the captions copy (look, place, keyframes, animations); none = the plain caption look. */
    final List<EditingActivity.Clip> look = new ArrayList<>();

    static List<EditingActivity.Clip> alive(List<EditingActivity.Clip> picks, EditingActivity.Timeline timeline) {
        List<EditingActivity.Clip> out = new ArrayList<>();
        for (EditingActivity.Clip pick : picks) {
            boolean found = false;
            for (EditingActivity.Track track : timeline.tracks) for (EditingActivity.Clip c : track.clips) if (c == pick) found = true;
            if (found) out.add(pick);
        }
        return out;
    }
}
