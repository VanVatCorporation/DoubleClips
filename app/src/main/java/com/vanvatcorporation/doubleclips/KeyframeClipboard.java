package com.vanvatcorporation.doubleclips;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.EasingType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Keyframe;

import java.util.ArrayList;
import java.util.List;

/**
 * "Copy keyframes" / "Paste keyframes": a clip's keyframes as clipboard text, {@code {"keyframes":[...]}}, the same on Android, desktop
 * and iOS. Pasting replaces the target's keyframes, like importing a keyframe file. Clips and tracks on the clipboard are not
 * keyframes: {@link #parse} returns null for them.
 */
public final class KeyframeClipboard {
    private KeyframeClipboard() { }

    public static boolean canCopy(Clip clip) {
        return clip != null && clip.keyframes != null && clip.keyframes.keyframes != null && !clip.keyframes.keyframes.isEmpty();
    }

    public static String toText(Clip clip) {
        return ProjectGson.forSave().toJson(clip.keyframes);
    }

    /** The keyframes in the text, or null when it holds none. Also reads a bare list, what the desktop's Export writes. */
    public static List<Keyframe> parse(String text) {
        if (text == null || !text.contains("\"time\"")) return null;
        try {
            JsonElement root = new JsonParser().parse(text);
            if (root.isJsonObject()) {
                JsonObject o = root.getAsJsonObject();
                if (o.has("clipName") || o.has("type") || o.has("clips")) return null;
                root = o.get("keyframes");
            }
            if (root == null || !root.isJsonArray()) return null;
            Gson gson = ProjectGson.forLoad();
            List<Keyframe> keys = new ArrayList<>();
            for (JsonElement el : (JsonArray) root) {
                if (!el.isJsonObject() || !el.getAsJsonObject().has("time") || !el.getAsJsonObject().has("value")) return null;
                Keyframe k = gson.fromJson(el, Keyframe.class);
                if (k == null || k.value == null) return null;
                if (k.easing == null) k.easing = EasingType.LINEAR;
                keys.add(k);
            }
            return keys.isEmpty() ? null : keys;
        } catch (RuntimeException e) {
            return null;   // some other text
        }
    }

    /**
     * Replaces the clip's keyframes with copies of {@code keys}, on the project's frame grid. Keyframes past the end of a shorter clip
     * stay, as they do after a trim, so the motion up to the end is the same. A changed speed changes the clip's length.
     */
    public static void apply(Clip clip, List<Keyframe> keys, int frameRate) {
        String speed = clip.speedSignature();
        clip.keyframes.keyframes.clear();
        for (Keyframe k : keys) clip.keyframes.keyframes.add(k.copy());
        clip.keyframes.sortKeyframe();
        clip.keyframes.reassignKeyframes(frameRate);
        clip.motionTracking = null;   // the keyframes it made are gone
        if (!clip.speedSignature().equals(speed)) clip.refitDuration();
    }
}
