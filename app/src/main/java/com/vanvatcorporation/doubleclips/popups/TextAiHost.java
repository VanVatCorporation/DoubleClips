package com.vanvatcorporation.doubleclips.popups;

import android.app.Activity;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;

import java.util.List;
import java.util.Map;

/** What the Captions and Translate sheets need from the editor. All the methods that change the project run on the main thread. */
public interface TextAiHost {
    Activity activity();
    EditingActivity.Timeline timeline();
    EditingActivity.VideoSettings settings();
    MainAreaScreen.ProjectData project();
    /** The selected clips, whatever their track (one clip when a single clip is selected). */
    List<EditingActivity.Clip> selectedClips();
    /** What the captions sheet was told to use, kept between two openings of it. */
    CaptionPicks captionPicks();
    int frameRate();
    int videoHeight();
    /** Puts the captions on ONE new track (or, replacing the previous captions, on the track they were on) as one undo step. */
    void placeCaptions(List<EditingActivity.Clip> clips, boolean replaceOld);
    /** Sets the text of these clips as one undo step. */
    void replaceTexts(Map<EditingActivity.Clip, String> newText);
    /** Adds each translated twin (same time as its original) on one new track, as one undo step. */
    void addTranslatedCopies(Map<EditingActivity.Clip, EditingActivity.Clip> copies);
}
