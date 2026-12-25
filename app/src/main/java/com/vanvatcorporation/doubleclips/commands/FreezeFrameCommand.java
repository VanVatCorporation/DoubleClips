package com.vanvatcorporation.doubleclips.commands;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;
import com.vanvatcorporation.doubleclips.commands.base.CommandUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Freeze frame, one undo step: the picture of the clip at the playhead is held for {@code hold} seconds, inserted at the playhead.
 * The clip is cut there (when the playhead is inside it), the hold goes between the two halves, and everything on that track from the
 * playhead on moves later by the hold (a ripple, like CapCut). The hold is a copy of the clip that plays its source at a speed so low
 * that it stays on one frame, with no sound, no animation and no keyframes, wearing the clip's look at that moment.
 */
public class FreezeFrameCommand implements CommandUtils.Command {
    /** Source seconds per second of the hold: effectively one frame. */
    public static final float HOLD_SPEED = 0.001f;
    public static final float DEFAULT_HOLD = 3f;

    private final EditingActivity activity;
    private final EditingActivity.Clip source;
    private final float time;
    private final float hold;
    private EditingActivity.Clip freeze;
    private SplitClipCommand split;
    private MoveClipsCommand move;

    /** A (forward) video clip with the playhead on it, not on its very end. */
    public static boolean canFreeze(EditingActivity.Clip clip, float time) {
        return clip != null && clip.type == EditingActivity.ClipType.VIDEO && !clip.playsBackwards()
                && time >= clip.startTime && time < clip.startTime + clip.duration;
    }

    public FreezeFrameCommand(EditingActivity activity, EditingActivity.Clip clip, float time, float hold) {
        this.activity = activity;
        this.source = clip;
        this.time = time;
        this.hold = hold;
    }

    private EditingActivity.Track track() { return activity.timeline.tracks.get(source.trackIndex); }

    @Override
    public void execute() {
        if (freeze == null) freeze = makeFreeze();
        split = null;
        float local = source.getLocalClipTime(time);
        if (local > 0.001f && local < source.getDuration() - 0.001f) {
            split = new SplitClipCommand(activity, source, time);
            split.execute();
        }
        EditingActivity.Track track = track();
        List<MoveClipsCommand.Entry> entries = new ArrayList<>();
        for (EditingActivity.Clip c : track.clips) {
            if (c != freeze && c.startTime >= time - 1e-4f) {
                entries.add(new MoveClipsCommand.Entry(c, c.startTime, c.startTime + hold, c.trackIndex, c.trackIndex));
            }
        }
        move = entries.isEmpty() ? null : new MoveClipsCommand(activity, entries);
        if (move != null) move.execute();
        track.addClip(freeze);
        track.sortClips();
        activity.attachClipUi(track, freeze);
        activity.afterGroupEdit();
    }

    @Override
    public void undo() {
        EditingActivity.Track track = track();
        track.removeClip(freeze);
        activity.detachClipUi(freeze);
        if (move != null) move.undo();
        if (split != null) split.undo();
        activity.afterGroupEdit();
    }

    private EditingActivity.Clip makeFreeze() {
        double sourceSecond = source.startClipTrim + source.timeMap().sourceOffset(source.getLocalClipTime(time));
        EditingActivity.Clip f = new EditingActivity.Clip(source);
        // The look at that moment, now plain values (keyframes are gone from the hold).
        EditingActivity.VideoProperties look = source.keyframes.resolved(source, time);
        for (ValueType t : new ValueType[]{ValueType.CropZoom, ValueType.CropRatio, ValueType.CropRot, ValueType.CropPanX, ValueType.CropPanY}) {
            look.setValue(source.keyframes.getValueAtTime(source, time, t), t);
        }
        for (ValueType t : ValueType.PERSPECTIVE) look.setValue(source.keyframes.getValueAtTime(source, time, t), t);
        look.valueSpeed = HOLD_SPEED;
        look.valueVolume = 0f;
        f.videoProperties = look;
        f.keyframes = new EditingActivity.AnimatedProperty();
        f.inAnimation = new EditingActivity.AnimationClip("none", 0f);
        f.outAnimation = new EditingActivity.AnimationClip("none", 0f);
        f.comboAnimation = new EditingActivity.AnimationClip("none", 0f);
        f.endTransition = null;
        f.audioFadeIn = 0f;
        f.audioFadeOut = 0f;
        f.isMute = true;
        f.opticalFlow = null;
        f.velocityEffect = null;
        if (f.colorGrade != null) f.colorGrade = f.colorGrade.frozenAt(time - source.startTime);
        f.motionTracking = null;
        f.groupId = null;
        f.startTime = time;
        f.duration = hold;
        f.startClipTrim = (float) sourceSecond;
        f.endClipTrim = Math.max(0f, source.originalDuration - (float) sourceSecond - hold * HOLD_SPEED);
        return f;
    }
}
