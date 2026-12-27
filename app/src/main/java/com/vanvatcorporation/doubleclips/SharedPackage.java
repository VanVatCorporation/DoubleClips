package com.vanvatcorporation.doubleclips;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * The shared package: ONE json file that carries any mix of clip animations, effect styles, transition styles and text
 * animations. The same file installs on Desktop, Android and iOS. It holds data only: numbers, names and three fixed curve
 * kinds, nothing in it can run.
 *
 * <pre>
 * {
 *   "schema": 1,
 *   "format": "openeditz-package",
 *   "id": "neon-pack",                  // [a-z0-9_-]{1,64}; installing the same id again replaces the package
 *   "name": "Neon Pack",                // 1..64 characters
 *   "version": 3,                       // optional, a whole number >= 1
 *   "author": "...", "description": "...",   // optional, 64 / 256 characters
 *   "animations":     [ { clip-animation file, see ClipAnimationLoader }, ... ],     // up to 32
 *   "effects":        [ { effect style file, see EffectStyleLoader }, ... ],         // up to 32
 *   "transitions":    [ { transition style file, see TransitionStyleLoader }, ... ], // up to 32
 *   "textAnimations": [ {
 *       "id": "wave-letters", "name": "Wave Letters",          // id as above
 *       "names": { "vi": "Chữ gợn sóng" },            // optional, the name in other languages (StyleNames)
 *       "look":  { "colorHex": "#FFD60A", "outlineWidth": 3, "outlineColorHex": "#000000" },   // optional
 *       "unit":  "character",           // none (default) | character | word | line
 *       "stagger": 0.6,                 // 0 .. 0.95: how much of the animation window the units are spread over
 *       "order": "forward",             // forward (default) | reverse | centerOut | random
 *       "echoes": 3, "echoGap": 0.1, "echoFade": 0.5,   // optional, not with unit none: ghosts of each unit that follow it (0 .. 5), how far
 *                                       // behind each is (0.01 .. 0.5 of the animation), how much fainter than the one before (0 .. 1)
 *       "in": "pop-in", "out": "fade-out", "loop": "wave-loop"   // optional animation ids: built-in, installed, or inside this package
 *   }, ... ]                            // up to 32
 * }
 * </pre>
 *
 * Every item goes through its own strict parser (unknown keys, duplicate keys, NaN, out-of-range values are all rejected),
 * at most 64 items and 1,000,000 characters in all. An item id may not be the id of a built-in or of anything another package
 * (or an older single-file asset) installed; only the same package may replace its own. Nothing is registered or written
 * unless the WHOLE package is valid, and the file is stored with a rename so a crash never leaves half a package.
 * Removing a package deletes its file; the registrations go at the next start.
 *
 * Plain Java (no Android classes); the platform decides which folder holds the installed packages.
 */
public final class SharedPackage {

    public static final int SUPPORTED_SCHEMA = 1;
    public static final String FORMAT = "openeditz-package";
    public static final int MAX_CHARS = 1_000_000;
    public static final int MAX_PER_SECTION = 32;
    public static final int MAX_ITEMS = 64;

    private static final Pattern ID = Pattern.compile("[a-z0-9_-]{1,64}");
    private static final Pattern HEX = Pattern.compile("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?");
    private static final Set<String> UNITS = new HashSet<>(Arrays.asList("none", "character", "word", "line"));
    private static final Set<String> ORDERS = new HashSet<>(Arrays.asList("forward", "reverse", "centerOut", "random"));

    private SharedPackage() {}

    // ---- text animations (the registry the pickers read) ---------------------------------------------------------

    /** A text look + per-unit animation that came in a package. Same fields on every platform. */
    public static final class TextAnimation {
        public final String id, name, author;
        /** The name in other languages (StyleNames). */
        Map<String, String> names = Collections.emptyMap();

        /** The name in the app's language when its file has it. */
        public String title() { return StyleNames.pick(names, name); }

        /** "#RRGGBB" or "#RRGGBBAA"; null = leave the clip's own. */
        public final String colorHex, outlineColorHex;
        /** Negative = leave the clip's own. */
        public final float outlineWidth;
        /** none | character | word | line */
        public final String unit;
        public final float stagger;
        /** forward | reverse | centerOut | random */
        public final String order;
        /** Ghosts of each unit that follow it, how far behind each is (a share of the animation) and how much of the one before is left. */
        public final int echoes;
        public final float echoGap, echoFade;
        /** The movement of its In, its Out and its Loop, or null when it has none. */
        public final String inId, outId, loopId;

        /** The length a clip gets when this is picked (a loop's is one period): letters one after another need longer than one block. */
        public float defaultSeconds(ClipAnimation.Direction d) {
            ClipAnimation a = part(d);
            float own = a == null ? 1f : Math.max(0.1f, a.getDefaultDuration());
            return d == ClipAnimation.Direction.LOOP || unit.equals("none") ? own : Math.max(1f, own);
        }

        /** The animation it plays in a direction, or null. */
        public ClipAnimation part(ClipAnimation.Direction d) {
            return ClipAnimationLoader.get(d == ClipAnimation.Direction.IN ? inId : d == ClipAnimation.Direction.OUT ? outId : loopId, d);
        }

        /** It says nothing about colours: picking it changes how the text moves and leaves the clip's own look. */
        public boolean motionOnly() { return colorHex == null && outlineColorHex == null && outlineWidth < 0; }

        TextAnimation(String id, String name, String author, String colorHex, float outlineWidth, String outlineColorHex,
                      String unit, float stagger, String order, int echoes, float echoGap, float echoFade, String inId, String outId, String loopId) {
            this.id = id; this.name = name; this.author = author; this.colorHex = colorHex; this.outlineWidth = outlineWidth;
            this.outlineColorHex = outlineColorHex; this.unit = unit; this.stagger = stagger; this.order = order;
            this.echoes = echoes; this.echoGap = echoGap; this.echoFade = echoFade;
            this.inId = inId; this.outId = outId; this.loopId = loopId;
        }
    }

    private static final Map<String, TextAnimation> TEXT = new ConcurrentHashMap<>();

    /** The folder of the bundled text animations, next to in/, out/, effects/ and transitions/. */
    public static final String TEXT_FOLDER = "text";

    /**
     * Registers one bundled text animation ({@code animations/text/*.json}): an item of a package's "textAnimations" as a file
     * of its own, with "schema". The animations it names must be registered already.
     */
    public static TextAnimation registerBuiltInText(String json, String source) throws ClipAnimationLoader.FormatException {
        try {
            Map<String, Object> top = new LinkedHashMap<>(ClipAnimationLoader.parseObject(json, MAX_CHARS));
            Object schema = top.remove("schema");
            if (!(schema instanceof Double) || (Double) schema != SUPPORTED_SCHEMA) {
                throw new ClipAnimationLoader.FormatException("$.schema: this app reads schema " + SUPPORTED_SCHEMA);
            }
            TextAnimation t = parseText(top, "$", new LinkedHashMap<String, ClipAnimation>());
            TEXT.put(t.id, t);
            return t;
        } catch (ClipAnimationLoader.FormatException e) {
            throw new ClipAnimationLoader.FormatException(source + ": " + e.getMessage());
        }
    }

    /** The bundled and installed text animations, by name. */
    public static List<TextAnimation> textAnimations() {
        List<TextAnimation> out = new ArrayList<>();
        for (TextAnimation t : TEXT.values()) if (!t.id.startsWith("~")) out.add(t);
        Collections.sort(out, new Comparator<TextAnimation>() {
            @Override public int compare(TextAnimation a, TextAnimation b) { return a.title().compareToIgnoreCase(b.title()); }
        });
        return out;
    }

    /** The text animation the package editor is previewing: no file can have this id, and {@link #textAnimations} leaves it out. */
    public static final String DRAFT_TEXT = "~draft-text";

    /** Registers {@code t} as the previewed one, its parts being the (draft) animations with these ids. */
    static TextAnimation putDraft(TextAnimation t, String inId, String outId, String loopId) {
        TextAnimation draft = new TextAnimation(DRAFT_TEXT, t.name, t.author, t.colorHex, t.outlineWidth, t.outlineColorHex, t.unit, t.stagger, t.order,
                t.echoes, t.echoGap, t.echoFade, inId, outId, loopId);
        draft.names = t.names;
        TEXT.put(DRAFT_TEXT, draft);
        return draft;
    }

    /** The ones that have an In, an Out or a Loop: what that picker of a text clip offers. */
    public static List<TextAnimation> textAnimations(ClipAnimation.Direction direction) {
        List<TextAnimation> out = new ArrayList<>();
        for (TextAnimation t : textAnimations()) if (t.part(direction) != null) out.add(t);
        return out;
    }

    public static TextAnimation textAnimation(String id) { return id == null ? null : TEXT.get(id); }

    // ---- what is installed ------------------------------------------------------------------------------------

    /** An installed package, for listing. */
    public static final class Info {
        public final String id, name, author, description;
        public final int version, animations, effects, transitions, textAnimations;

        Info(String id, String name, String author, String description, int version, int animations, int effects, int transitions, int textAnimations) {
            this.id = id; this.name = name; this.author = author; this.description = description; this.version = version;
            this.animations = animations; this.effects = effects; this.transitions = transitions; this.textAnimations = textAnimations;
        }

        public int itemCount() { return animations + effects + transitions + textAnimations; }
    }

    private static final class Parsed {
        Info info;
        final List<ClipAnimation> animations = new ArrayList<>();
        final List<String> effects = new ArrayList<>();
        final List<String> transitions = new ArrayList<>();
        final List<TextAnimation> texts = new ArrayList<>();
        final Set<String> ids = new HashSet<>();     // "kind:id" of everything in the package
    }

    /**
     * Validates a package and installs it into {@code dir} ({@code <id>.json}), then registers everything.
     * Throws {@link ClipAnimationLoader.FormatException} (message written for the user) and changes nothing when it is not valid.
     */
    public static Info install(String json, File dir) throws ClipAnimationLoader.FormatException {
        String packageId = peekId(json);
        Parsed p = parse(json, ownedBy(packageId, dir));
        if (!dir.isDirectory() && !dir.mkdirs()) throw new ClipAnimationLoader.FormatException(I18n.t("Couldn't create the packages folder."));
        File target = new File(dir, packageId + ".json");
        File part = new File(dir, packageId + ".json.part");
        try {
            Files.write(part.toPath(), json.getBytes(StandardCharsets.UTF_8));
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw new ClipAnimationLoader.FormatException(I18n.f("Couldn't install the package: %s", e.getMessage()));
        }
        register(p, json);
        return p.info;
    }

    /**
     * Registers every installed package (at each start; the OpenGL export's own JVM does it too). Returns one line per package that
     * could not be loaded; a bad package never stops the others.
     */
    public static List<String> loadInstalled(File dir) {
        List<String> problems = new ArrayList<>();
        File[] files = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".json"));
        if (files == null) return problems;
        Arrays.sort(files);
        for (File f : files) {
            try {
                String json = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                Parsed p = parse(json, idsOf(json));
                register(p, json);
            } catch (ClipAnimationLoader.FormatException | IOException | RuntimeException e) {
                problems.add("installed package " + f.getName() + ": " + e.getMessage());
            }
        }
        return problems;
    }

    /** The installed packages, by name. A file that can't be read is left out. */
    public static List<Info> list(File dir) {
        List<Info> out = new ArrayList<>();
        File[] files = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".json"));
        if (files == null) return out;
        for (File f : files) {
            try {
                String json = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                out.add(header(ClipAnimationLoader.parseObject(json, MAX_CHARS)));
            } catch (ClipAnimationLoader.FormatException | IOException | RuntimeException ignored) {
                // not a package we can read
            }
        }
        Collections.sort(out, new Comparator<Info>() {
            @Override public int compare(Info a, Info b) { return a.name.compareToIgnoreCase(b.name); }
        });
        return out;
    }

    /** Validates a package exactly as {@link #install} would, but changes nothing (the creator's "Check"). */
    public static Info check(String json, File dir) throws ClipAnimationLoader.FormatException {
        return parse(json, ownedBy(peekId(json), dir)).info;
    }

    /** True when this id is a valid package / item id. */
    public static boolean isValidId(String id) { return id != null && ID.matcher(id).matches(); }

    /** Compact JSON text of a parsed value (maps keep their order). */
    static String toJson(Object o) { return write(o); }

    /** Deletes an installed package's file. What it registered goes at the next start. */
    public static boolean remove(String packageId, File dir) {
        if (packageId == null || !ID.matcher(packageId).matches()) return false;
        return new File(dir, packageId + ".json").delete();
    }

    // ---- parsing ---------------------------------------------------------------------------------------------

    private static String peekId(String json) throws ClipAnimationLoader.FormatException {
        Map<String, Object> top = ClipAnimationLoader.parseObject(json, MAX_CHARS);
        String id = ClipAnimationLoader.reqString(top, "id", "$", 64);
        if (!ID.matcher(id).matches()) throw new ClipAnimationLoader.FormatException("$.id: use a-z, 0-9, '-' and '_' (1 to 64 characters)");
        return id;
    }

    /** The "kind:id" of the items an installed package of this id holds now (what it may replace). */
    private static Set<String> ownedBy(String packageId, File dir) {
        File f = new File(dir, packageId + ".json");
        if (!f.isFile()) return new HashSet<>();
        try {
            return idsOf(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return new HashSet<>();
        }
    }

    private static Set<String> idsOf(String json) {
        Set<String> ids = new HashSet<>();
        try {
            Map<String, Object> top = ClipAnimationLoader.parseObject(json, MAX_CHARS);
            for (String section : new String[]{"animations", "effects", "transitions", "textAnimations"}) {
                Object list = top.get(section);
                if (!(list instanceof List)) continue;
                for (Object o : (List<?>) list) {
                    if (o instanceof Map && ((Map<?, ?>) o).get("id") instanceof String) ids.add(section + ":" + ((Map<?, ?>) o).get("id"));
                }
            }
        } catch (ClipAnimationLoader.FormatException | RuntimeException ignored) {
            // nothing owned
        }
        return ids;
    }

    private static Info header(Map<String, Object> top) throws ClipAnimationLoader.FormatException {
        return new Info(ClipAnimationLoader.reqString(top, "id", "$", 64), ClipAnimationLoader.reqString(top, "name", "$", 64),
                ClipAnimationLoader.optString(top, "author", "$", 64), ClipAnimationLoader.optString(top, "description", "$", 256),
                top.get("version") instanceof Double ? (int) (double) (Double) top.get("version") : 1,
                count(top, "animations"), count(top, "effects"), count(top, "transitions"), count(top, "textAnimations"));
    }

    private static int count(Map<String, Object> top, String key) {
        return top.get(key) instanceof List ? ((List<?>) top.get(key)).size() : 0;
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> section(Map<String, Object> top, String key) throws ClipAnimationLoader.FormatException {
        Object o = top.get(key);
        if (o == null) return new ArrayList<>();
        if (!(o instanceof List)) throw new ClipAnimationLoader.FormatException("$." + key + ": must be an array");
        List<Object> list = (List<Object>) o;
        if (list.size() > MAX_PER_SECTION) throw new ClipAnimationLoader.FormatException("$." + key + ": more than " + MAX_PER_SECTION + " items");
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) out.add(ClipAnimationLoader.asObject(list.get(i), "$." + key + "[" + i + "]"));
        return out;
    }

    private static Parsed parse(String json, Set<String> owned) throws ClipAnimationLoader.FormatException {
        Map<String, Object> top = ClipAnimationLoader.parseObject(json, MAX_CHARS);
        ClipAnimationLoader.allowKeys(top, "$", "schema", "format", "id", "name", "version", "author", "description",
                "animations", "effects", "transitions", "textAnimations");
        if (!(top.get("schema") instanceof Double) || (Double) top.get("schema") != SUPPORTED_SCHEMA) {
            throw new ClipAnimationLoader.FormatException("$.schema: this app reads schema " + SUPPORTED_SCHEMA);
        }
        if (!FORMAT.equals(top.get("format"))) throw new ClipAnimationLoader.FormatException("$.format: this is not an OpenEditz package");
        String packageId = peekId(json);
        Object v = top.get("version");
        if (v != null && (!(v instanceof Double) || (Double) v < 1 || (Double) v > 1_000_000 || (Double) v != Math.floor((Double) v))) {
            throw new ClipAnimationLoader.FormatException("$.version: a whole number from 1");
        }
        Parsed p = new Parsed();
        p.info = header(top);
        if (p.info.itemCount() == 0) throw new ClipAnimationLoader.FormatException(I18n.t("The package holds nothing."));
        if (p.info.itemCount() > MAX_ITEMS) throw new ClipAnimationLoader.FormatException(I18n.f("The package holds more than %s items.", MAX_ITEMS));

        Map<String, ClipAnimation> mine = new LinkedHashMap<>();
        List<Map<String, Object>> animations = section(top, "animations");
        for (int i = 0; i < animations.size(); i++) {
            String path = "animations[" + i + "]";
            ClipAnimation a = ClipAnimationLoader.parse(write(animations.get(i)), path, mine, null);
            claim(p, owned, "animations", a.getId(), ClipAnimationLoader.get(a.getId()) != null, path);
            mine.put(a.getId(), a);
            p.animations.add(a);
        }
        List<Map<String, Object>> effects = section(top, "effects");
        for (int i = 0; i < effects.size(); i++) {
            String path = "effects[" + i + "]", text = write(effects.get(i));
            EffectStyle s = EffectStyleLoader.parse(text, path);
            claim(p, owned, "effects", s.getId(), EffectStyleLoader.get(s.getId()) != null, path);
            p.effects.add(text);
        }
        List<Map<String, Object>> transitions = section(top, "transitions");
        for (int i = 0; i < transitions.size(); i++) {
            String path = "transitions[" + i + "]", text = write(transitions.get(i));
            TransitionStyle s = TransitionStyleLoader.parse(text, path);
            claim(p, owned, "transitions", s.getId(), TransitionStyleLoader.get(s.getId()) != null, path);
            p.transitions.add(text);
        }
        List<Map<String, Object>> texts = section(top, "textAnimations");
        for (int i = 0; i < texts.size(); i++) {
            String path = "textAnimations[" + i + "]";
            TextAnimation t = parseText(texts.get(i), path, mine);
            claim(p, owned, "textAnimations", t.id, TEXT.containsKey(t.id), path);
            p.texts.add(t);
        }
        return p;
    }

    /** An id is free when nothing has it, or when this same package owns it (an update). */
    private static void claim(Parsed p, Set<String> owned, String section, String id, boolean taken, String path) throws ClipAnimationLoader.FormatException {
        String key = section + ":" + id;
        if (!p.ids.add(key)) throw new ClipAnimationLoader.FormatException(path + ": the id '" + id + "' is used twice in this package");
        if (taken && !owned.contains(key)) {
            throw new ClipAnimationLoader.FormatException(path + ": the id '" + id + "' is already used by the app or by another package");
        }
    }

    static TextAnimation parseText(Map<String, Object> m, String path, Map<String, ClipAnimation> mine) throws ClipAnimationLoader.FormatException {
        ClipAnimationLoader.allowKeys(m, path, "id", "name", "names", "author", "look", "unit", "stagger", "order", "echoes", "echoGap", "echoFade", "in", "out", "loop");
        String id = ClipAnimationLoader.reqString(m, "id", path, 64);
        if (!ID.matcher(id).matches()) throw new ClipAnimationLoader.FormatException(path + ".id: use a-z, 0-9, '-' and '_' (1 to 64 characters)");
        String name = ClipAnimationLoader.reqString(m, "name", path, 64);
        if (name.trim().isEmpty()) throw new ClipAnimationLoader.FormatException(path + ".name: required");
        String author = ClipAnimationLoader.optString(m, "author", path, 64);
        String color = null, outlineColor = null;
        float outlineWidth = -1f;
        if (m.containsKey("look")) {
            Map<String, Object> look = ClipAnimationLoader.asObject(m.get("look"), path + ".look");
            ClipAnimationLoader.allowKeys(look, path + ".look", "colorHex", "outlineWidth", "outlineColorHex");
            color = hex(look, "colorHex", path + ".look");
            outlineColor = hex(look, "outlineColorHex", path + ".look");
            if (look.containsKey("outlineWidth")) {
                double w = ClipAnimationLoader.reqNumber(look, "outlineWidth", path + ".look");
                if (w < 0 || w > 50) throw new ClipAnimationLoader.FormatException(path + ".look.outlineWidth: 0 to 50");
                outlineWidth = (float) w;
            }
        }
        String unit = m.containsKey("unit") ? ClipAnimationLoader.reqString(m, "unit", path, 16) : "none";
        if (!UNITS.contains(unit)) throw new ClipAnimationLoader.FormatException(path + ".unit: none, character, word or line");
        double stagger = 0.6;
        if (m.containsKey("stagger")) {
            stagger = ClipAnimationLoader.reqNumber(m, "stagger", path);
            if (stagger < 0 || stagger > 0.95) throw new ClipAnimationLoader.FormatException(path + ".stagger: 0 to 0.95");
        }
        String order = m.containsKey("order") ? ClipAnimationLoader.reqString(m, "order", path, 16) : "forward";
        if (!ORDERS.contains(order)) throw new ClipAnimationLoader.FormatException(path + ".order: forward, reverse, centerOut or random");
        double echoes = ranged(m, "echoes", path, 0, 0, 5), echoGap = ranged(m, "echoGap", path, 0.1, 0.01, 0.5), echoFade = ranged(m, "echoFade", path, 0.5, 0, 1);
        if (echoes != Math.rint(echoes)) throw new ClipAnimationLoader.FormatException(path + ".echoes: a whole number");
        if (echoes > 0 && unit.equals("none")) throw new ClipAnimationLoader.FormatException(path + ".echoes: needs a unit (character, word or line)");
        String in = animationRef(m, "in", ClipAnimation.Direction.IN, path, mine);
        String out = animationRef(m, "out", ClipAnimation.Direction.OUT, path, mine);
        String loop = animationRef(m, "loop", ClipAnimation.Direction.LOOP, path, mine);
        TextAnimation made = new TextAnimation(id, name.trim(), author, color, outlineWidth, outlineColor, unit, (float) stagger, order,
                (int) echoes, (float) echoGap, (float) echoFade, in, out, loop);
        made.names = StyleNames.read(m, "names", path, 64);
        return made;
    }

    private static double ranged(Map<String, Object> m, String key, String path, double otherwise, double min, double max) throws ClipAnimationLoader.FormatException {
        if (!m.containsKey(key)) return otherwise;
        double v = ClipAnimationLoader.reqNumber(m, key, path);
        if (!(v >= min && v <= max)) throw new ClipAnimationLoader.FormatException(path + "." + key + ": " + min + " to " + max);
        return v;
    }

    private static String hex(Map<String, Object> m, String key, String path) throws ClipAnimationLoader.FormatException {
        if (!m.containsKey(key)) return null;
        String s = ClipAnimationLoader.reqString(m, key, path, 9);
        if (!HEX.matcher(s).matches()) throw new ClipAnimationLoader.FormatException(path + "." + key + ": a colour like #FFD60A");
        return s;
    }

    private static String animationRef(Map<String, Object> m, String key, ClipAnimation.Direction dir, String path,
                                       Map<String, ClipAnimation> mine) throws ClipAnimationLoader.FormatException {
        if (!m.containsKey(key) || m.get(key) == null) return null;
        String id = ClipAnimationLoader.reqString(m, key, path, 64);
        ClipAnimation own = mine.get(id);
        boolean ok = own != null ? own.getDirection() == dir : ClipAnimationLoader.get(id, dir) != null;
        if (!ok) throw new ClipAnimationLoader.FormatException(path + "." + key + ": there is no '" + dir.json + "' animation '" + id + "'");
        return id;
    }

    // ---- registering -----------------------------------------------------------------------------------------

    private static void register(Parsed p, String json) throws ClipAnimationLoader.FormatException {
        for (ClipAnimation a : p.animations) ClipAnimationLoader.registerParsed(a, false, "package " + p.info.id);
        for (String e : p.effects) EffectStyleLoader.register(e, "package " + p.info.id);
        for (String t : p.transitions) TransitionStyleLoader.register(t, "package " + p.info.id);
        for (TextAnimation t : p.texts) TEXT.put(t.id, t);
    }

    // ---- a tiny JSON writer (the items are validated again from text by their own parsers) --------------------

    private static String write(Object o) {
        StringBuilder sb = new StringBuilder();
        write(o, sb);
        return sb.toString();
    }

    private static void write(Object o, StringBuilder sb) {
        if (o == null) sb.append("null");
        else if (o instanceof Boolean) sb.append(o);
        else if (o instanceof Double) {
            double d = (Double) o;
            if (d == Math.rint(d) && Math.abs(d) < 1e15) sb.append((long) d); else sb.append(d);
        } else if (o instanceof String) {
            sb.append('"');
            String s = (String) o;
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"': sb.append("\\\""); break;
                    case '\\': sb.append("\\\\"); break;
                    case '\n': sb.append("\\n"); break;
                    case '\r': sb.append("\\r"); break;
                    case '\t': sb.append("\\t"); break;
                    default:
                        if (c < 0x20) sb.append(String.format("\\u%04x", (int) c)); else sb.append(c);
                }
            }
            sb.append('"');
        } else if (o instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) {
                if (!first) sb.append(',');
                first = false;
                write(String.valueOf(e.getKey()), sb);
                sb.append(':');
                write(e.getValue(), sb);
            }
            sb.append('}');
        } else if (o instanceof List) {
            sb.append('[');
            boolean first = true;
            for (Object x : (List<?>) o) {
                if (!first) sb.append(',');
                first = false;
                write(x, sb);
            }
            sb.append(']');
        } else {
            sb.append("null");
        }
    }
}
