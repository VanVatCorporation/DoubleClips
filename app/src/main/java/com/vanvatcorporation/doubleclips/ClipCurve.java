package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Keyframe;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;
import com.vanvatcorporation.doubleclips.constants.Constants;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The two curves a clip shows on the timeline itself: OPACITY as a line across the picture of a video / image / text clip, VOLUME as a
 * line across the waveform of a video (with sound) or audio clip. The maths and the edits behind them, so the view only draws and drags.
 *
 * <p>They are the clip's real properties, nothing new is stored: a clip that is not keyframed has one flat line (the plain
 * {@code valueOpacity} / {@code valueVolume}); a keyframed one has a point per keyframe that holds the property, and the line follows
 * the same interpolation the preview and the export use ({@code keyframes.getValueAtTime}). Keyframe times are seconds into the clip.
 * The same model as Desktop's ClipCurve and iOS's ClipCurve.
 */
public final class ClipCurve {

    private ClipCurve() {}

    public enum Channel {
        OPACITY(ValueType.Opacity, 0f, 1f, "Opacity"),
        VOLUME(ValueType.Volume, 0f, 2f, "Volume");

        public final ValueType type;
        /** The lowest and highest value the line can be dragged to (the top of its band is {@code max}). */
        public final float min, max;
        public final String label;

        Channel(ValueType type, float min, float max, String label) {
            this.type = type;
            this.min = min;
            this.max = max;
            this.label = label;
        }

        public float clamp(float v) {
            if (Float.isNaN(v)) return min;
            return Math.max(min, Math.min(max, v));
        }
    }

    /** Which curves the clip shows (opacity first: it is drawn above the volume). */
    public static List<Channel> channelsOf(Clip clip) {
        List<Channel> list = new ArrayList<>(2);
        if (clip == null || clip.type == null) return list;
        switch (clip.type) {
            case VIDEO:
                list.add(Channel.OPACITY);
                if (clip.isClipHasAudio) list.add(Channel.VOLUME);
                break;
            case IMAGE:
            case TEXT:
            case SCENE_3D:
                list.add(Channel.OPACITY);
                break;
            case AUDIO:
                list.add(Channel.VOLUME);
                break;
            default:
                break;
        }
        return list;
    }

    public static float plain(Clip clip, Channel ch) {
        return ch == Channel.VOLUME ? clip.videoProperties.valueVolume : clip.videoProperties.valueOpacity;
    }

    public static void setPlain(Clip clip, Channel ch, float value) {
        if (ch == Channel.VOLUME) clip.videoProperties.valueVolume = value;
        else clip.videoProperties.valueOpacity = value;
    }

    public static boolean animated(Clip clip, Channel ch) {
        return clip.keyframes != null && clip.keyframes.keyframes != null && clip.keyframes.isAnimated(ch.type);
    }

    /** The curve's value {@code local} seconds into the clip. */
    public static float valueAt(Clip clip, Channel ch, float local) {
        float v = animated(clip, ch)
                ? clip.keyframes.getValueAtTime(clip, clip.startTime + local, ch.type)
                : plain(clip, ch);
        return Float.isNaN(v) || Float.isInfinite(v) ? 1f : v;
    }

    /** The keyframes that make the curve's points, in time order (empty for a flat line). */
    public static List<Keyframe> points(Clip clip, Channel ch) {
        List<Keyframe> list = new ArrayList<>();
        if (!animated(clip, ch)) return list;
        for (Keyframe k : clip.keyframes.keyframes) if (k.animates(ch.type)) list.add(k);
        Collections.sort(list, (a, b) -> Float.compare(a.getLocalTime(), b.getLocalTime()));
        return list;
    }

    public static float pointValue(Clip clip, Channel ch, Keyframe k) {
        return k.value == null ? plain(clip, ch) : k.value.getValue(ch.type);
    }

    public static void setPointValue(Clip clip, Channel ch, Keyframe k, float value) {
        if (k.value != null) k.value.setValue(ch.clamp(value), ch.type);
    }

    /**
     * Is this keyframe already shown as a point on one of the clip's curves, and nothing else? Such a keyframe gets no diamond of its
     * own on the clip (it would sit on top of the point).
     */
    public static boolean drawnAsCurvePoint(Clip clip, Keyframe k) {
        if (k == null || k.channels == null || k.channels.isEmpty()) return false;
        List<Channel> shown = channelsOf(clip);
        for (String name : k.channels) {
            boolean ok = false;
            for (Channel c : shown) if (c.type.channelName().equals(name)) { ok = true; break; }
            if (!ok) return false;
        }
        return true;
    }

    /** Adds a point at {@code local} seconds where the line is now (so the picture does not change). A flat curve starts animating. */
    public static Keyframe addPoint(Clip clip, Channel ch, float local, int fps) {
        if (clip.keyframes == null) return null;
        local = Math.max(0f, Math.min(clip.duration, local));
        float value = animated(clip, ch) ? valueAt(clip, ch, local) : plain(clip, ch);
        clip.keyframes.setKey(ch.type, local, value, clip, fps, EditingActivity.KEYFRAME_DEFAULT_EASING);
        for (Keyframe k : clip.keyframes.keyframes) {
            if (k.animates(ch.type) && Math.abs(k.getLocalTime() - local) <= Constants.TRACK_CLIPS_MINIMUM_KEYFRAME_SPACE_SECONDS * 2f) return k;
        }
        return null;
    }

    /** Takes a point off the curve; the last one leaves the line flat at the value it had. */
    public static void removePoint(Clip clip, Channel ch, Keyframe key) {
        if (clip.keyframes == null || key == null || !key.animates(ch.type)) return;
        int holders = 0;
        for (Keyframe k : clip.keyframes.keyframes) if (k.animates(ch.type)) holders++;
        Float held = clip.keyframes.removeKey(ch.type, key.getLocalTime());
        if (holders == 1 && held != null) setPlain(clip, ch, held);
    }

    /** Moves a point in time, never past its neighbours on the same curve nor out of the clip. */
    public static void movePoint(Clip clip, Channel ch, Keyframe key, float local) {
        List<Keyframe> pts = points(clip, ch);
        float gap = Constants.TRACK_CLIPS_MINIMUM_KEYFRAME_SPACE_SECONDS * 2f;
        float lo = 0f, hi = clip.duration;
        int i = pts.indexOf(key);
        if (i > 0) lo = pts.get(i - 1).getLocalTime() + gap;
        if (i >= 0 && i < pts.size() - 1) hi = pts.get(i + 1).getLocalTime() - gap;
        if (hi < lo) hi = lo;
        key.setLocalTime(Math.max(lo, Math.min(hi, local)));
        clip.keyframes.sortKeyframe();
    }
}
