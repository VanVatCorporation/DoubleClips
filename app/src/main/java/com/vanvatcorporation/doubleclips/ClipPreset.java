package com.vanvatcorporation.doubleclips;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A clip preset: one or more clips saved to be used again in any project, and shared as a community asset (kind "preset"). It is a
 * JSON file with everything the clips' own JSON holds (look, keyframes, animations, effects, a text's words and style ...) except
 * what belongs to the project it came from: a video, image or audio clip keeps its settings but not its file.
 *
 * <pre>
 * { "format": "openeditz-clip-preset", "version": 1, "name": "...", "savedAt": ms,
 *   "canvas": { "width": 1080, "height": 1920, "frameRate": 30 },
 *   "clips": [ ... ] }      the first clip starts at 0, the top track is 0
 * </pre>
 *
 * Clips that played the same file have the same {@code clipName} ("media-1"). Adding a preset puts a grey stand-in file into the
 * project for each of them, and "Replace file" then puts the user's own in its place.
 * <p>
 * A file from someone else is not trusted: {@link #parse} removes FFmpeg commands, file names and text that has no business in a
 * setting. Plain Java, the same file on Android and desktop; iOS has ClipPreset.swift.
 */
public final class ClipPreset {
    public static final String FORMAT = "openeditz-clip-preset";
    public static final int VERSION = 1;
    /** What a preset file's name ends with: this is how it is told from the other .json assets. */
    public static final String SUFFIX = ".preset.json";
    public static final int MAX_CHARS = 4 * 1024 * 1024;
    static final int MAX_CLIPS = 300, MAX_TRACK = 100;
    static final double MIN_LENGTH = 0.05, MAX_LENGTH = 6 * 3600;
    /** Length of the stand-in video and sound. */
    public static final double STAND_IN_SECONDS = 300;
    static final int STAND_IN_WIDTH = 640, STAND_IN_HEIGHT = 360;

    /** The file is not a preset this app can use; the message is English, for I18n / the user. */
    public static final class PresetException extends Exception {
        private static final long serialVersionUID = 1L;
        public PresetException(String message) { super(message); }
    }

    public final String name;
    public final JsonObject json;

    private ClipPreset(JsonObject json) {
        this.json = json;
        this.name = str(json, "name");
    }

    public JsonArray clips() { return json.getAsJsonArray("clips"); }

    public String text() { return PRETTY.toJson(json); }

    // ---- making one --------------------------------------------------------------------------------------

    /** A clip to save: its project-file JSON and the seconds of footage it plays at its speed. */
    public static final class Source {
        final JsonObject clip;
        final double sourceSeconds;
        public Source(JsonObject clip, double sourceSeconds) { this.clip = clip; this.sourceSeconds = sourceSeconds; }
    }

    public static ClipPreset make(String name, List<Source> sources, int width, int height, int frameRate, long now) throws PresetException {
        if (sources.isEmpty()) throw new PresetException(I18n.t("Select a clip first."));
        double start = Double.MAX_VALUE;
        int top = Integer.MAX_VALUE;
        for (Source s : sources) {
            start = Math.min(start, num(s.clip, "startTime", 0));
            top = Math.min(top, (int) num(s.clip, "trackIndex", 0));
        }
        Map<String, String> media = new LinkedHashMap<>();
        for (Source s : sources) {
            if (isMedia(s.clip)) media.computeIfAbsent(str(s.clip, "type") + "|" + str(s.clip, "clipName"), k -> "media-" + (media.size() + 1));
        }
        JsonArray clips = new JsonArray();
        for (Source s : sources) {
            JsonObject c = s.clip.deepCopy();
            double at = num(c, "startTime", 0);
            c.addProperty("startTime", at - start);
            c.addProperty("trackIndex", (int) num(c, "trackIndex", 0) - top);
            JsonObject transition = object(c, "endTransition");
            if (transition != null) {
                transition.addProperty("startTime", num(transition, "startTime", at) - start);
                JsonObject effect = object(transition, "effect");     // repeats it: "startTime" on desktop, "offset" on Android
                if (effect != null) for (String key : new String[] { "startTime", "offset" }) {
                    double mirrored = num(effect, key, Double.NaN);
                    if (mirrored >= start && start > 0) effect.addProperty(key, mirrored - start);
                }
            }
            if (isMedia(c)) {
                c.addProperty("clipName", media.get(str(c, "type") + "|" + str(c, "clipName")));
                c.addProperty("startClipTrim", 0);
                c.addProperty("endClipTrim", 0);
                c.addProperty("originalDuration", Math.max(MIN_LENGTH, s.sourceSeconds));
            }
            JsonObject tracking = object(c, "motionTracking");
            if (tracking != null) {      // it names the file it was tracked in
                String target = media.get("VIDEO|" + str(tracking, "target"));
                if (target != null) tracking.addProperty("target", target);
                else c.remove("motionTracking");      // the movement itself is in the clip's keyframes
            }
            clips.add(c);
        }
        JsonObject canvas = new JsonObject();
        canvas.addProperty("width", width);
        canvas.addProperty("height", height);
        canvas.addProperty("frameRate", frameRate);
        JsonObject o = new JsonObject();
        o.addProperty("format", FORMAT);
        o.addProperty("version", VERSION);
        o.addProperty("name", cleanName(name));
        o.addProperty("savedAt", now);
        o.add("canvas", canvas);
        o.add("clips", clips);
        return parse(PRETTY.toJson(o));      // the same cleaning a shared file gets
    }

    public ClipPreset renamed(String newName) {
        JsonObject o = json.deepCopy();
        o.addProperty("name", cleanName(newName));
        return new ClipPreset(o);
    }

    // ---- reading one -------------------------------------------------------------------------------------

    public static ClipPreset parse(String text) throws PresetException {
        if (text == null || text.length() > MAX_CHARS) throw new PresetException(I18n.t("This preset file is too big."));
        JsonObject o;
        try {
            o = new JsonParser().parse(text).getAsJsonObject();
        } catch (RuntimeException | StackOverflowError e) {
            throw new PresetException(I18n.t("This file is not a clip preset."));
        }
        try {
            if (!FORMAT.equals(str(o, "format")) || !o.has("clips") || !o.get("clips").isJsonArray()) throw new PresetException(I18n.t("This file is not a clip preset."));
            if (num(o, "version", 1) > VERSION) throw new PresetException(I18n.t("This preset was made with a newer version of the app. Update the app to use it."));
            JsonArray in = o.getAsJsonArray("clips"), out = new JsonArray();
            if (in.size() == 0) throw new PresetException(I18n.t("This preset has no clips."));
            if (in.size() > MAX_CLIPS) throw new PresetException(I18n.t("This preset file is too big."));
            for (JsonElement e : in) {
                if (!e.isJsonObject()) throw new PresetException(I18n.t("This file is not a clip preset."));
                out.add(cleanClip(e.getAsJsonObject()));
            }
            o = o.deepCopy();
            o.add("clips", out);
            o.addProperty("name", cleanName(str(o, "name")));
            return new ClipPreset(o);
        } catch (RuntimeException | StackOverflowError e) {
            throw new PresetException(I18n.t("This file is not a clip preset."));
        }
    }

    /** What stays with the project (or could harm one): ids, files, commands, what was measured on the old file. */
    private static final Set<String> DROPPED = new HashSet<>(Arrays.asList(
            "uid", "id", "templateGroup", "additionalFFmpegCommand", "reversedCopy", "removeBackgroundStrokes", "textureClipName"));
    /** Free text and data: kept as it is. */
    private static final Set<String> FREE_TEXT = new HashSet<>(Arrays.asList("textContent", "sceneConfig", "data", "name", "author"));

    private static JsonObject cleanClip(JsonObject source) throws PresetException {
        JsonObject c = cleanInPlace(source);
        startAtOrigin(c, "valuePosX", "posX");
        startAtOrigin(c, "valuePosY", "posY");
        return c;
    }

    /** {@link #parse}'s cleaning of one clip, which stays where it sits on the canvas (an edit style is a whole edit, see EditStyle). */
    static JsonObject cleanInPlace(JsonObject source) throws PresetException {
        JsonObject c = cleanObject(source, 0);
        for (String key : DROPPED) c.remove(key);
        String type = str(c, "type");
        if (type.isEmpty()) throw new PresetException(I18n.t("This file is not a clip preset."));
        double start = num(c, "startTime", 0), length = num(c, "duration", 0);
        if (!(start >= 0 && start <= MAX_LENGTH) || !(length > 0 && length <= MAX_LENGTH)) throw new PresetException(I18n.t("This file is not a clip preset."));
        c.addProperty("trackIndex", Math.max(0, Math.min(MAX_TRACK, (int) num(c, "trackIndex", 0))));
        if (isMedia(c)) {
            String media = str(c, "clipName");
            c.addProperty("clipName", media.matches("media-\\d{1,4}") ? media : "media-1");
            c.addProperty("startClipTrim", 0);
            c.addProperty("endClipTrim", 0);
            double footage = num(c, "originalDuration", length);
            c.addProperty("originalDuration", footage > 0 && footage <= MAX_LENGTH * 100 ? footage : length);
            c.addProperty("audioNormalizeDb", 0);
        } else if (!c.has("clipName")) {
            c.addProperty("clipName", type);
        }
        return c;
    }

    /**
     * Where a clip sat belongs to the canvas it was made on: from a preset it starts at 0, 0 like any new clip. A position that is
     * animated keeps its movement: the whole path is shifted so that its first keyframe is at 0.
     */
    private static void startAtOrigin(JsonObject c, String key, String channel) {
        putZero(c.get("videoProperties"), key);
        if (c.has("motionTracking")) putZero(c.get("motionTracking"), "base" + key.substring("value".length()));
        JsonElement animated = c.get("keyframes");
        JsonElement list = animated != null && animated.isJsonObject() ? animated.getAsJsonObject().get("keyframes") : null;
        if (list == null || !list.isJsonArray()) return;
        double first = 0, at = Double.MAX_VALUE;
        for (JsonElement k : list.getAsJsonArray()) {
            if (holds(k, channel) && num(k.getAsJsonObject(), "time", 0) < at) {
                at = num(k.getAsJsonObject(), "time", 0);
                first = num(k.getAsJsonObject().getAsJsonObject("value"), key, 0);
            }
        }
        for (JsonElement k : list.getAsJsonArray()) {
            JsonElement value = k.isJsonObject() ? k.getAsJsonObject().get("value") : null;
            if (!holds(k, channel)) putZero(value, key);        // only a copy of the clip's own position
            else if (first != 0) value.getAsJsonObject().addProperty(key, num(value.getAsJsonObject(), key, 0) - first);
        }
    }

    /** Does this keyframe animate the property? No list of channels = it animates all of them. */
    private static boolean holds(JsonElement keyframe, String channel) {
        if (!keyframe.isJsonObject()) return false;
        JsonElement value = keyframe.getAsJsonObject().get("value"), channels = keyframe.getAsJsonObject().get("channels");
        if (value == null || !value.isJsonObject()) return false;
        return channels == null || !channels.isJsonArray() || channels.getAsJsonArray().contains(new JsonPrimitive(channel));
    }

    private static void putZero(JsonElement o, String key) {
        if (o != null && o.isJsonObject() && num(o.getAsJsonObject(), key, 0) != 0) o.getAsJsonObject().addProperty(key, 0);
    }

    private static JsonObject cleanObject(JsonObject o, int depth) throws PresetException {
        if (depth > 24) throw new PresetException(I18n.t("This file is not a clip preset."));
        JsonObject out = new JsonObject();
        for (Map.Entry<String, JsonElement> e : o.entrySet()) {
            JsonElement v = cleanValue(e.getKey(), e.getValue(), depth);
            if (v != null) out.add(e.getKey(), v);
        }
        return out;
    }

    private static JsonElement cleanValue(String key, JsonElement v, int depth) throws PresetException {
        if (v.isJsonObject()) return cleanObject(v.getAsJsonObject(), depth + 1);
        if (v.isJsonArray()) {
            JsonArray out = new JsonArray();
            for (JsonElement x : v.getAsJsonArray()) {
                JsonElement y = cleanValue(key, x, depth + 1);
                if (y != null) out.add(y);
            }
            return out;
        }
        if (v.isJsonPrimitive() && ((JsonPrimitive) v).isString() && !FREE_TEXT.contains(key) && !isPlain(v.getAsString())) return null;
        return v;
    }

    /** A setting's text (an id, a colour, a font's file name): nothing that could end a quoted argument or name a path outside the project. */
    public static boolean isPlain(String s) {
        if (s.length() > 300 || s.contains("..") || s.startsWith("/") || s.startsWith("~")) return false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < 0x20 || "\"'`\\;[]{}|<>$".indexOf(ch) >= 0) return false;
        }
        return true;
    }

    // ---- using one ---------------------------------------------------------------------------------------

    /** A file the preset's clips played: what the user is asked to replace. */
    public static final class Media {
        public final String id;
        /** VIDEO, IMAGE or AUDIO. */
        public final String type;
        /** 1, 2 ... among the media of its type. */
        public final int number;
        Media(String id, String type, int number) { this.id = id; this.type = type; this.number = number; }

        /** The file of the app's own resources that stands in for it. */
        public String standIn() {
            return "VIDEO".equals(type) ? "preset_placeholder_video.mp4" : "IMAGE".equals(type) ? "preset_placeholder_image.png" : "preset_placeholder_audio.m4a";
        }
        /** The stand-in's name in the project: "My look - video 1.mp4". */
        public String fileName(String presetName) {
            String s = standIn();
            return presetName.replaceAll("[\\\\/:*?\"'<>|%;$`#]", "_").replaceAll("^[. ]+", "") + " - " + type.toLowerCase(Locale.ROOT) + " " + number + s.substring(s.lastIndexOf('.'));
        }
    }

    public List<Media> media() {
        Map<String, Media> found = new LinkedHashMap<>();
        Map<String, Integer> numbers = new LinkedHashMap<>();
        for (JsonElement e : clips()) {
            JsonObject c = e.getAsJsonObject();
            if (!isMedia(c)) continue;
            String type = str(c, "type"), key = type + "|" + str(c, "clipName");
            if (found.containsKey(key)) continue;
            int n = numbers.getOrDefault(type, 0) + 1;
            numbers.put(type, n);
            found.put(key, new Media(str(c, "clipName"), type, n));
        }
        return new ArrayList<>(found.values());
    }

    /** The clips' JSON, ready to paste. {@code files}: the project file made for each {@link Media}. */
    public List<JsonObject> place(Map<Media, String> files) {
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement e : clips()) {
            JsonObject c = e.getAsJsonObject().deepCopy();
            if (isMedia(c)) {
                for (Map.Entry<Media, String> f : files.entrySet()) {
                    if (f.getKey().type.equals(str(c, "type")) && f.getKey().id.equals(str(c, "clipName"))) { c.addProperty("clipName", f.getValue()); break; }
                }
                if (!"IMAGE".equals(str(c, "type"))) {
                    double footage = num(c, "originalDuration", 0), length = num(c, "duration", 0);
                    if (footage > STAND_IN_SECONDS) {      // more than the stand-in has: it plays all of it, at the clip's speed
                        c.addProperty("duration", length * STAND_IN_SECONDS / footage);
                        footage = STAND_IN_SECONDS;
                    }
                    c.addProperty("originalDuration", STAND_IN_SECONDS);
                    // a reversed clip plays its trim from the end, so what is left over is cut on the same side either way
                    c.addProperty("endClipTrim", STAND_IN_SECONDS - footage);
                }
                if ("VIDEO".equals(str(c, "type"))) c.addProperty("isClipHasAudio", false);   // the stand-in is silent; Replace file sets it
                if (num(c, "mediaWidth", 0) > 0 && num(c, "mediaHeight", 0) > 0) {            // a template's frame: the file's own size
                    c.addProperty("mediaWidth", STAND_IN_WIDTH);
                    c.addProperty("mediaHeight", STAND_IN_HEIGHT);
                }
            }
            JsonObject tracking = object(c, "motionTracking");
            if (tracking != null) for (Map.Entry<Media, String> f : files.entrySet()) {
                if (f.getKey().type.equals("VIDEO") && f.getKey().id.equals(str(tracking, "target"))) { tracking.addProperty("target", f.getValue()); break; }
            }
            out.add(c);
        }
        return out;
    }

    /** The project font files the texts want (names inside Fonts). */
    public Set<String> fontFiles() {
        Set<String> out = new java.util.LinkedHashSet<>();
        for (JsonElement e : clips()) {
            JsonObject c = e.getAsJsonObject(), style = object(c, "textStyle");
            for (String f : new String[] { str(c, "textFontFile"), str(style, "fontFile"), str(style, "fontPath") }) if (!f.isEmpty()) out.add(f.substring(f.lastIndexOf('/') + 1));
        }
        return out;
    }

    // ---- for the lists -----------------------------------------------------------------------------------

    /** The type of the clip that says most about the preset: a text, else a picture, else whatever comes first. */
    public String mainType() {
        for (String wanted : new String[] { "TEXT", "VIDEO", "IMAGE" }) for (JsonElement e : clips()) if (wanted.equals(str(e.getAsJsonObject(), "type"))) return wanted;
        return str(clips().get(0).getAsJsonObject(), "type");
    }

    /** The words of its first text, or "". */
    public String words() {
        for (JsonElement e : clips()) if ("TEXT".equals(str(e.getAsJsonObject(), "type"))) return str(e.getAsJsonObject(), "textContent").trim();
        return "";
    }

    /** "#RRGGBB" of its first text, or "". */
    public String wordsColor() {
        for (JsonElement e : clips()) {
            JsonObject c = e.getAsJsonObject();
            if (!"TEXT".equals(str(c, "type"))) continue;
            JsonObject style = object(c, "textStyle");
            String hex = str(style, "colorHex").isEmpty() ? str(c, "textColor") : str(style, "colorHex");
            return hex.matches("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?") ? hex : "";
        }
        return "";
    }

    /** Its words are dark: they need a light picture behind them. */
    public boolean hasDarkWords() {
        String hex = words().isEmpty() ? "" : wordsColor();
        if (hex.isEmpty()) return false;
        int rgb = Integer.parseInt(hex.substring(1, 7), 16);
        return 0.299 * (rgb >> 16 & 0xFF) + 0.587 * (rgb >> 8 & 0xFF) + 0.114 * (rgb & 0xFF) < 96;
    }

    public double seconds() {
        double end = 0;
        for (JsonElement e : clips()) end = Math.max(end, num(e.getAsJsonObject(), "startTime", 0) + num(e.getAsJsonObject(), "duration", 0));
        return end;
    }

    // ---- helpers -----------------------------------------------------------------------------------------

    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    static boolean isMedia(JsonObject clip) {
        String t = str(clip, "type");
        return t.equals("VIDEO") || t.equals("IMAGE") || t.equals("AUDIO");
    }

    public static String cleanName(String name) {
        String s = name == null ? "" : name.replaceAll("\\p{Cntrl}", " ").trim();
        if (s.length() > 80) s = s.substring(0, 80).trim();
        return s.isEmpty() ? "Preset" : s;
    }

    static String str(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    static double num(JsonObject o, String key, double fallback) {
        try {
            JsonElement e = o.get(key);
            if (e == null || !e.isJsonPrimitive()) return fallback;
            double d = e.getAsDouble();
            return Double.isNaN(d) || Double.isInfinite(d) ? fallback : d;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static JsonObject object(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }
}
