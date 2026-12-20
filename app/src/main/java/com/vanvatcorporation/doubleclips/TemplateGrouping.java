package com.vanvatcorporation.doubleclips;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The groups of a template (CapCut's "same media" dots; iOS: TemplateGrouping). Clips in one group take the same media when
 * somebody uses the template; the posted timeline carries them as {@code templateGroup} ids ("g1", "g2"... by first appearance).
 * <p>
 * THE AUTOMATIC RULE, the same on every platform:
 * <ul>
 *   <li>an image: the same file = the same group (a photo looks the same wherever it is used);</li>
 *   <li>a video: every piece is a slot of its own (the pieces of one cut video show different moments), except copies: the same
 *       file that starts at the same place ({@link #SAME_START_SECONDS}) is one group;</li>
 *   <li>a group needs two clips; locked clips are never in one.</li>
 * </ul>
 * Plain Java on the timeline's JSON, the SAME FILE in the Android and the desktop app.
 */
public final class TemplateGrouping {
    private TemplateGrouping() {}

    /** Two pieces of a video that start this close to each other in the file (about a frame) start at the same place. */
    public static final double SAME_START_SECONDS = 0.04;

    /** One replaceable clip, in slot order. */
    public static final class Item {
        /** 1-based, the number the clip has as a slot. */
        public final int number;
        public final String clipName;
        public final boolean isImage;
        public final double start, duration;
        /** Where the template's clip starts inside its media (seconds). */
        public final double mediaTime;

        public Item(int number, String clipName, boolean isImage, double start, double duration, double mediaTime) {
            this.number = number;
            this.clipName = clipName == null ? "" : clipName;
            this.isImage = isImage;
            this.start = start;
            this.duration = duration;
            this.mediaTime = mediaTime;
        }
    }

    /** What a grouping comes to. */
    public static final class Result {
        /** What is posted. */
        public final String timelineJson;
        public final int groupCount;
        /** How many slots a person fills first: a group counts once, a clip that stands alone counts once. */
        public final int slotCount;

        Result(String timelineJson, int groupCount, int slotCount) {
            this.timelineJson = timelineJson;
            this.groupCount = groupCount;
            this.slotCount = slotCount;
        }
    }

    // ---- the rule ------------------------------------------------------------------------------------

    /** The automatic grouping: a label per clip (the same label = one group), null for a clip that stands alone. */
    public static String[] automatic(List<Item> items) {
        Map<String, List<Double>> starts = new HashMap<>();     // a video file -> the different places its pieces start at
        String[] labels = new String[items.size()];
        for (int i = 0; i < labels.length; i++) {
            Item item = items.get(i);
            if (item.isImage) {                                 // a video and a photo with the same name are different files
                labels[i] = "image|" + item.clipName;
                continue;
            }
            List<Double> known = starts.computeIfAbsent(item.clipName, k -> new ArrayList<>());
            int at = 0;
            while (at < known.size() && Math.abs(known.get(at) - item.mediaTime) > SAME_START_SECONDS) at++;
            if (at == known.size()) known.add(item.mediaTime);
            labels[i] = "video|" + at + "|" + item.clipName;
        }
        return dropSingles(labels);
    }

    /** A label only one clip has is no group. */
    public static String[] dropSingles(String[] labels) {
        Map<String, Integer> counts = new HashMap<>();
        for (String l : labels) if (l != null) counts.merge(l, 1, Integer::sum);
        String[] out = new String[labels.length];
        for (int i = 0; i < labels.length; i++) out[i] = labels[i] != null && counts.get(labels[i]) > 1 ? labels[i] : null;
        return out;
    }

    /** The ids that are posted for these labels: "g1", "g2"... in order of first appearance; null = alone. */
    public static String[] ids(String[] labels) {
        String[] out = dropSingles(labels);
        Map<String, String> ids = new HashMap<>();
        for (int i = 0; i < out.length; i++) {
            if (out[i] == null) continue;
            String id = ids.get(out[i]);
            if (id == null) ids.put(out[i], id = "g" + (ids.size() + 1));
            out[i] = id;
        }
        return out;
    }

    // ---- the timeline --------------------------------------------------------------------------------

    /** The replaceable clips of a template document ({@link TemplateTimelineJson#wrap}) or of a bare timeline, in slot order. */
    public static List<Item> items(String documentJson) {
        List<Item> items = new ArrayList<>();
        for (JsonObject c : ordered(timelineOf(JsonParser.parseString(documentJson).getAsJsonObject()))) {
            items.add(new Item(items.size() + 1, string(c, "clipName"), "IMAGE".equals(string(c, "type")),
                    number(c, "startTime"), number(c, "duration"), number(c, "startClipTrim")));
        }
        return items;
    }

    /** The document with the groups of {@code labels} (one per {@link #items} entry) in place of whatever it had. */
    public static Result apply(String documentJson, String[] labels) {
        JsonObject document = JsonParser.parseString(documentJson).getAsJsonObject();
        List<JsonObject> clips = ordered(timelineOf(document));
        if (clips.size() != labels.length) throw new IllegalArgumentException(clips.size() + " clips, " + labels.length + " labels");
        String[] ids = ids(labels);
        int grouped = 0;
        java.util.Set<String> groups = new java.util.HashSet<>();
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] == null) {
                clips.get(i).remove("templateGroup");
            } else {
                clips.get(i).addProperty("templateGroup", ids[i]);
                groups.add(ids[i]);
                grouped++;
            }
        }
        return new Result(document.toString(), groups.size(), ids.length - grouped + groups.size());
    }

    private static JsonObject timelineOf(JsonObject document) {
        JsonElement t = document.get("timeline");
        return t != null && t.isJsonObject() ? t.getAsJsonObject() : document;
    }

    /** Slot order, as TemplateTimelineInfo numbers them: time first, then the top row first; only the tracks that have clips are rows. */
    private static List<JsonObject> ordered(JsonObject timeline) {
        List<JsonObject> tracks = new ArrayList<>();
        if (timeline.has("tracks") && timeline.get("tracks").isJsonArray()) {
            for (JsonElement t : timeline.getAsJsonArray("tracks")) {
                if (t.isJsonObject() && clipsOf(t.getAsJsonObject()).size() > 0) tracks.add(t.getAsJsonObject());
            }
        }
        Collections.sort(tracks, (a, b) -> Double.compare(number(a, "timelineIndex"), number(b, "timelineIndex")));
        List<JsonObject> clips = new ArrayList<>();
        for (JsonObject track : tracks) {
            for (JsonElement c : clipsOf(track)) if (c.isJsonObject() && isReplaceable(c.getAsJsonObject())) clips.add(c.getAsJsonObject());
        }
        // Stable, and the clips were added row by row: a tie keeps the top row first.
        Collections.sort(clips, (a, b) -> Float.compare((float) number(a, "startTime"), (float) number(b, "startTime")));
        return clips;
    }

    private static JsonArray clipsOf(JsonObject track) {
        JsonElement clips = track.get("clips");
        return clips != null && clips.isJsonArray() ? clips.getAsJsonArray() : new JsonArray();
    }

    private static boolean isReplaceable(JsonObject clip) {
        String type = string(clip, "type");
        JsonElement locked = clip.get("isLockedForTemplate");
        return ("VIDEO".equals(type) || "IMAGE".equals(type))
                && !(locked != null && locked.isJsonPrimitive() && locked.getAsJsonPrimitive().isBoolean() && locked.getAsBoolean());
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static double number(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsDouble() : 0;
    }
}
