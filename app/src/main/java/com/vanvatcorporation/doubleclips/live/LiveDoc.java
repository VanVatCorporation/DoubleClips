package com.vanvatcorporation.doubleclips.live;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * A project as a flat map, the form live editing sends around (the same as Desktop's and iOS's LiveDoc): {@code c/<clip>} and
 * {@code t/<track>} say that a clip / track exists, {@code c/<clip>/@track} where it sits, {@code c/<clip>/videoProperties.valuePosX}
 * one field of it, {@code t/<track>/order} and {@code /muted}, {@code s/<field>} a video setting, {@code m/<clip name>} a media file's
 * entry on the host. A change is a set of keys (JSON null = remove). Lists (keyframes, masks) are one value.
 * Plain Java + Gson, no Android types.
 */
public final class LiveDoc {
    private LiveDoc() { }

    /** What belongs to this phone or computer, not to the project: never sent, never taken over. */
    static final Set<String> LOCAL_SETTINGS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "useHardwareAccel", "clipCap", "renderEngine", "renderEngineChosen", "exportFormat", "exportGifSize", "legacyPreview", "proxyPreview", "noProxyPreview", "noSnapGuides")));
    /** trackIndex is where a clip sits (@track says that); reversedCopy names a file that every device makes for itself. */
    private static final Set<String> LOCAL_CLIP = new HashSet<>(Arrays.asList("uid", "trackIndex", "reversedCopy"));

    public static final class TrackDoc {
        public String uid;
        public boolean muted;
        /** The clips' JSON, in time order; each has its "uid". */
        public final List<JsonObject> clips = new ArrayList<>();
    }

    public static final class Project {
        public final JsonObject settings = new JsonObject();
        public final List<TrackDoc> tracks = new ArrayList<>();
    }

    /** {@code timeline} and {@code settings} are what the project files hold; every track and clip must have a "uid". */
    public static TreeMap<String, JsonElement> flatten(JsonObject timeline, JsonObject settings) {
        TreeMap<String, JsonElement> out = new TreeMap<>();
        for (Map.Entry<String, JsonElement> s : settings.entrySet()) if (!LOCAL_SETTINGS.contains(s.getKey())) put(out, "s/" + escape(s.getKey()), s.getValue());
        JsonArray tracks = array(timeline, "tracks");
        int order = 0;
        for (JsonElement te : tracks) {
            JsonObject t = te.getAsJsonObject();
            String uid = t.get("uid").getAsString(), tk = "t/" + uid;
            out.put(tk, new JsonPrimitive(1));
            out.put(tk + "/order", new JsonPrimitive(order++));
            out.put(tk + "/muted", new JsonPrimitive(t.has("muted") && t.get("muted").getAsBoolean()));
            for (JsonElement ce : array(t, "clips")) {
                JsonObject c = ce.getAsJsonObject();
                String ck = "c/" + c.get("uid").getAsString();
                out.put(ck, new JsonPrimitive(1));
                out.put(ck + "/@track", new JsonPrimitive(uid));
                for (Map.Entry<String, JsonElement> f : c.entrySet()) if (!LOCAL_CLIP.contains(f.getKey())) put(out, ck + "/" + escape(f.getKey()), f.getValue());
            }
        }
        return out;
    }

    private static JsonArray array(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
    }

    private static void put(Map<String, JsonElement> out, String key, JsonElement v) {
        if (v == null || v.isJsonNull()) return;
        if (v.isJsonObject() && v.getAsJsonObject().size() > 0) {
            for (Map.Entry<String, JsonElement> e : v.getAsJsonObject().entrySet()) put(out, key + "." + escape(e.getKey()), e.getValue());
        } else out.put(key, v);
    }

    private static String escape(String k) { return k.replace("~", "~0").replace(".", "~1").replace("/", "~2"); }
    private static String unescape(String k) { return k.replace("~2", "/").replace("~1", ".").replace("~0", "~"); }

    /** The project a map stands for. Anything that makes no sense in it (a clip on a track that is gone) is put somewhere safe, the same way everywhere. */
    public static Project build(Map<String, JsonElement> doc) {
        Project p = new Project();
        TreeMap<String, JsonObject> clips = new TreeMap<>();
        TreeMap<String, TrackDoc> tracks = new TreeMap<>();
        Map<String, String> trackOf = new HashMap<>();
        final Map<String, Double> order = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : new TreeMap<>(doc).entrySet()) {   // sorted: an item comes before its fields
            String k = e.getKey();
            JsonElement v = e.getValue();
            if (k.length() < 3 || k.charAt(1) != '/') continue;
            char kind = k.charAt(0);
            String rest = k.substring(2);
            if (kind == 's') { if (!LOCAL_SETTINGS.contains(unescape(rest))) set(p.settings, rest, v); continue; }
            if (kind != 'c' && kind != 't') continue;
            int slash = rest.indexOf('/');
            String id = slash < 0 ? rest : rest.substring(0, slash), field = slash < 0 ? null : rest.substring(slash + 1);
            if (kind == 't') {
                if (field == null) { TrackDoc t = new TrackDoc(); t.uid = id; tracks.put(id, t); }
                else if (!tracks.containsKey(id) || !v.isJsonPrimitive()) continue;
                else if (field.equals("muted")) tracks.get(id).muted = v.getAsBoolean();
                else if (field.equals("order") && v.getAsJsonPrimitive().isNumber()) order.put(id, v.getAsDouble());
            } else {
                if (field == null) { JsonObject c = new JsonObject(); c.addProperty("uid", id); clips.put(id, c); }
                else if (!clips.containsKey(id)) continue;
                else if (field.equals("@track")) { if (v.isJsonPrimitive()) trackOf.put(id, v.getAsString()); }
                else if (!LOCAL_CLIP.contains(field)) set(clips.get(id), field, v);
            }
        }
        List<TrackDoc> ordered = new ArrayList<>(tracks.values());
        Collections.sort(ordered, (a, b) -> {
            int c = Double.compare(order.containsKey(a.uid) ? order.get(a.uid) : 1e9, order.containsKey(b.uid) ? order.get(b.uid) : 1e9);
            return c != 0 ? c : a.uid.compareTo(b.uid);
        });
        if (ordered.isEmpty()) { TrackDoc t = new TrackDoc(); t.uid = "main"; ordered.add(t); tracks.put(t.uid, t); }
        for (Map.Entry<String, JsonObject> c : clips.entrySet()) {
            if (!c.getValue().has("type")) continue;   // half a clip: its other fields are still on their way
            String on = trackOf.get(c.getKey());
            TrackDoc t = on == null ? null : tracks.get(on);
            (t == null ? ordered.get(0) : t).clips.add(c.getValue());
        }
        for (TrackDoc t : ordered) {
            Collections.sort(t.clips, (a, b) -> {
                int c = Double.compare(start(a), start(b));
                return c != 0 ? c : a.get("uid").getAsString().compareTo(b.get("uid").getAsString());
            });
            p.tracks.add(t);
        }
        return p;
    }

    private static double start(JsonObject clip) {
        try { return clip.has("startTime") ? clip.get("startTime").getAsDouble() : 0; } catch (RuntimeException e) { return 0; }
    }

    private static void set(JsonObject into, String path, JsonElement v) {
        String[] parts = path.split("\\.", -1);
        JsonObject at = into;
        for (int i = 0; i < parts.length - 1; i++) {
            String p = unescape(parts[i]);
            if (!at.has(p) || !at.get(p).isJsonObject()) at.add(p, new JsonObject());
            at = at.getAsJsonObject(p);
        }
        at.add(unescape(parts[parts.length - 1]), v.deepCopy());
    }

    /** What turns {@code from} into {@code to}. A removed clip is one key, not one per field. */
    public static TreeMap<String, JsonElement> diff(Map<String, JsonElement> from, Map<String, JsonElement> to) {
        TreeMap<String, JsonElement> out = new TreeMap<>();
        for (Map.Entry<String, JsonElement> e : to.entrySet()) if (!same(e.getValue(), from.get(e.getKey()))) out.put(e.getKey(), e.getValue());
        for (String k : from.keySet()) {
            if (to.containsKey(k)) continue;
            String item = itemOf(k);
            if (item != null && !to.containsKey(item)) continue;
            out.put(k, JsonNull.INSTANCE);
        }
        return out;
    }

    /**
     * The shared map may hold a clip that was made elsewhere without an object this phone always writes (a text clip's "textStyle", say).
     * Changing one field of it here must send the whole object, or the others would see an object with that one field and nothing else.
     */
    static void completeObjects(TreeMap<String, JsonElement> set, TreeMap<String, JsonElement> mine, TreeMap<String, JsonElement> shared) {
        dropOtherSpellings(set, mine);
        TreeMap<String, JsonElement> more = new TreeMap<>();
        for (Map.Entry<String, JsonElement> e : set.entrySet()) {
            String k = e.getKey();
            int field = k.indexOf('/', 2), dot = field < 0 ? -1 : k.indexOf('.', field);
            if (!k.startsWith("c/") || dot < 0 || e.getValue().isJsonNull()) continue;
            String from = k.substring(0, dot) + ".", to = k.substring(0, dot) + "/";   // '/' follows '.'
            if (shared.subMap(from, to).isEmpty()) more.putAll(mine.subMap(from, to));
        }
        for (Map.Entry<String, JsonElement> e : more.entrySet()) if (!set.containsKey(e.getKey())) set.put(e.getKey(), e.getValue());
    }

    /**
     * Desktop writes a text's colours, font and order twice and believes these ones first. A phone that has no use for them leaves them out
     * of its file; live, it has to take them away when it edits the style, or the desktop would keep showing the old colour.
     */
    private static void dropOtherSpellings(TreeMap<String, JsonElement> set, TreeMap<String, JsonElement> mine) {
        Set<String> styles = new HashSet<>();
        for (Map.Entry<String, JsonElement> e : set.entrySet()) {
            int at = e.getKey().indexOf("/textStyle.");
            if (at > 0 && e.getKey().startsWith("c/") && !e.getValue().isJsonNull()) styles.add(e.getKey().substring(0, at) + "/textStyle.");
        }
        for (String style : styles) for (String name : new String[]{"colorArgb", "outlineColorArgb", "fontPath", "order"})
            if (!mine.containsKey(style + name)) set.put(style + name, JsonNull.INSTANCE);
    }

    /** Numbers are compared as written: a float 0.1 and the text 0.1 that came over the network are the same. */
    private static boolean same(JsonElement a, JsonElement b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        if (a.isJsonPrimitive() && b.isJsonPrimitive()) return a.getAsJsonPrimitive().isString() == b.getAsJsonPrimitive().isString() && a.getAsString().equals(b.getAsString());
        if (a.isJsonArray() && b.isJsonArray()) {
            JsonArray x = a.getAsJsonArray(), y = b.getAsJsonArray();
            if (x.size() != y.size()) return false;
            for (int i = 0; i < x.size(); i++) if (!same(x.get(i), y.get(i))) return false;
            return true;
        }
        if (a.isJsonObject() && b.isJsonObject()) {
            JsonObject x = a.getAsJsonObject(), y = b.getAsJsonObject();
            if (x.size() != y.size()) return false;
            for (Map.Entry<String, JsonElement> e : x.entrySet()) if (!same(e.getValue(), y.get(e.getKey()))) return false;
            return true;
        }
        return a.isJsonNull() && b.isJsonNull();
    }

    private static boolean isItem(String k) { return (k.startsWith("c/") || k.startsWith("t/")) && k.indexOf('/', 2) < 0; }

    static String itemOf(String k) {
        if (!k.startsWith("c/") && !k.startsWith("t/")) return null;
        int slash = k.indexOf('/', 2);
        return slash < 0 ? null : k.substring(0, slash);
    }

    /** Carries out a change. The host does exactly the same, so everybody's map stays equal. */
    public static void apply(TreeMap<String, JsonElement> doc, Map<String, JsonElement> set) {
        for (Map.Entry<String, JsonElement> e : set.entrySet()) {
            if (!isItem(e.getKey())) continue;
            if (e.getValue().isJsonNull()) { doc.remove(e.getKey()); doc.subMap(e.getKey() + "/", e.getKey() + "0").clear(); }   // '0' follows '/'
            else doc.put(e.getKey(), e.getValue());
        }
        for (Map.Entry<String, JsonElement> e : set.entrySet()) {
            if (isItem(e.getKey())) continue;
            String item = itemOf(e.getKey());
            if (item != null && !doc.containsKey(item)) continue;
            if (e.getValue().isJsonNull()) doc.remove(e.getKey()); else doc.put(e.getKey(), e.getValue());
        }
    }

    /** The clips a change touches, by id. */
    public static Set<String> clipsOf(Map<String, JsonElement> set) {
        Set<String> out = new HashSet<>();
        for (String k : set.keySet()) if (k.startsWith("c/")) { int s = k.indexOf('/', 2); out.add(s < 0 ? k.substring(2) : k.substring(2, s)); }
        return out;
    }
}
