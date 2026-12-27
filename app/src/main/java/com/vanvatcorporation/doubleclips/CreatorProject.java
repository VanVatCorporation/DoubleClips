package com.vanvatcorporation.doubleclips;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * A creator project: the editable draft of a shared package ({@link SharedPackage}). Instead of exporting a video it exports a
 * bundle (.zip: manifest.json, package.json and a preview picture) that the app's Assets / package import takes, or just the
 * package .json for posting as a "package" asset.
 *
 * The draft is ONE package json kept as text in the project folder ({@link #FILE}); nothing is lost to a model round trip
 * (the text is parsed, changed and written back in the same key order). A draft may be half-finished: only {@link #check}
 * (the package's own strict validation) says whether it can be installed or exported.
 *
 * Plain Java (no UI classes), identical on Desktop and Android; iOS has the same code in Swift.
 */
public final class CreatorProject {

    /** The draft inside the project's folder. A folder with this file is a creator project. */
    public static final String FILE = "creator-project.json";
    public static final String BUNDLE_FORMAT = "openeditz-package-bundle";
    public static final String[] SECTIONS = {"animations", "effects", "transitions", "textAnimations"};
    /** The bundle's preview picture is the one the post asset limit allows. */
    public static final int MAX_PREVIEW_BYTES = 200_000;

    private CreatorProject() {}

    /** One item of the draft. */
    public static final class Item {
        public final String section, id, name;
        Item(String section, String id, String name) { this.section = section; this.id = id; this.name = name; }
    }

    // ---- creating ---------------------------------------------------------------------------------------------

    /** A package id made from a title ("My Neon Pack!" -> "my-neon-pack"); never empty. */
    public static String slug(String title) {
        StringBuilder sb = new StringBuilder();
        String t = title == null ? "" : title.toLowerCase(Locale.ROOT);
        boolean dash = false;
        for (int i = 0; i < t.length() && sb.length() < 48; i++) {
            char c = t.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_') { sb.append(c); dash = false; }
            else if (sb.length() > 0 && !dash) { sb.append('-'); dash = true; }
        }
        while (sb.length() > 0 && sb.charAt(sb.length() - 1) == '-') sb.setLength(sb.length() - 1);
        return sb.length() == 0 ? "my-package" : sb.toString();
    }

    /** A new draft that already holds one starter text animation (a package may not be empty). */
    public static String create(String title, String author) {
        String name = title == null || title.trim().isEmpty() ? "My package" : title.trim();
        if (name.length() > 64) name = name.substring(0, 64);
        Map<String, Object> top = new LinkedHashMap<>();
        top.put("schema", 1.0);
        top.put("format", SharedPackage.FORMAT);
        top.put("id", slug(name));
        top.put("name", name);
        top.put("version", 1.0);
        if (author != null && !author.trim().isEmpty()) top.put("author", clip(author.trim(), 64));
        top.put("description", "");
        List<Object> texts = new ArrayList<>();
        texts.add(starterItem("textAnimations", "text-animation"));
        top.put("textAnimations", texts);
        return pretty(SharedPackage.toJson(top));
    }

    /** What a new item of this section starts as (a valid, harmless example the creator changes). */
    public static Map<String, Object> starterItem(String section, String id) {
        try {
            return ClipAnimationLoader.parseObject(starterText(section, id), 100_000);
        } catch (ClipAnimationLoader.FormatException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String starterText(String section, String id) {
        String n = "\"" + id + "\"";
        String name = "\"" + (section.equals("animations") ? "New animation" : section.equals("effects") ? "New effect"
                : section.equals("transitions") ? "New transition" : "New text animation") + "\"";
        switch (section) {
            case "animations":
                return "{\"schema\":1,\"id\":" + n + ",\"name\":" + name + ",\"direction\":\"in\",\"defaultDuration\":0.5,"
                        + "\"channels\":{\"opacity\":{\"kind\":\"knots\",\"points\":[[0,0],[1,1]]},"
                        + "\"scale\":{\"kind\":\"knots\",\"points\":[[0,0.8],[1,1]],\"interp\":\"smooth\"}}}";
            case "effects":
                return "{\"schema\":1,\"id\":" + n + ",\"name\":" + name + ",\"filters\":[{\"op\":\"blur\",\"radius\":0.01}]}";
            case "transitions":
                return "{\"schema\":1,\"id\":" + n + ",\"name\":" + name + ",\"mode\":\"layers\",\"defaultDuration\":0.6,"
                        + "\"from\":{\"channels\":{\"opacity\":{\"kind\":\"knots\",\"points\":[[0,1],[1,0]]}}},"
                        + "\"to\":{\"channels\":{\"scale\":{\"kind\":\"knots\",\"points\":[[0,1.2],[1,1]],\"interp\":\"smooth\"}}}}";
            default:
                return "{\"id\":" + n + ",\"name\":" + name + ",\"unit\":\"character\",\"stagger\":0.5,\"order\":\"forward\"}";
        }
    }

    // ---- reading and changing the draft ---------------------------------------------------------------------

    public static List<Item> items(String draft) throws ClipAnimationLoader.FormatException {
        Map<String, Object> top = ClipAnimationLoader.parseObject(draft, SharedPackage.MAX_CHARS);
        List<Item> out = new ArrayList<>();
        for (String section : SECTIONS) {
            Object list = top.get(section);
            if (!(list instanceof List)) continue;
            for (Object o : (List<?>) list) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) o;
                Object id = m.get("id"), name = m.get("name");
                out.add(new Item(section, id instanceof String ? (String) id : "", name instanceof String ? (String) name : ""));
            }
        }
        return out;
    }

    /** The package's own fields ("id", "name", "version", "author", "description") as text. */
    public static String meta(String draft, String key) throws ClipAnimationLoader.FormatException {
        Object v = ClipAnimationLoader.parseObject(draft, SharedPackage.MAX_CHARS).get(key);
        if (v instanceof Double) return String.valueOf((long) (double) (Double) v);
        return v instanceof String ? (String) v : "";
    }

    /** The "id" an item's text carries (null when it has none that is valid). */
    public static String idOfItem(String itemText) {
        try {
            Object id = ClipAnimationLoader.parseObject(itemText, 400_000).get("id");
            return id instanceof String && SharedPackage.isValidId((String) id) ? (String) id : null;
        } catch (ClipAnimationLoader.FormatException e) {
            return null;
        }
    }

    /** True when this zip is a package bundle (has the manifest) and not an animation pack. */
    public static boolean isBundle(File zip) {
        try (ZipInputStream in = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                if (e.getName().equals("manifest.json")) {
                    Map<String, Object> man = ClipAnimationLoader.parseObject(text(in, 100_000), 100_000);
                    return BUNDLE_FORMAT.equals(man.get("format"));
                }
            }
        } catch (IOException | ClipAnimationLoader.FormatException ignored) {
            // not one
        }
        return false;
    }

    /** One item's json, pretty printed for the editor; null when it is not there. */
    public static String itemJson(String draft, String section, String id) throws ClipAnimationLoader.FormatException {
        Map<String, Object> o = find(ClipAnimationLoader.parseObject(draft, SharedPackage.MAX_CHARS), section, id);
        return o == null ? null : pretty(SharedPackage.toJson(o));
    }

    /**
     * Puts an item into the draft: it replaces the item that has {@code oldId} (null for a new item). The text must be a json object
     * with a valid string "id"; everything else is left to {@link #check}. Throws with a message for the user otherwise.
     */
    public static String putItem(String draft, String section, String oldId, String itemText) throws ClipAnimationLoader.FormatException {
        checkSection(section);
        Map<String, Object> item = ClipAnimationLoader.parseObject(itemText, 400_000);
        Object id = item.get("id");
        if (!(id instanceof String) || !SharedPackage.isValidId((String) id)) {
            throw new ClipAnimationLoader.FormatException("\"id\": use a-z, 0-9, '-' and '_' (1 to 64 characters)");
        }
        Map<String, Object> top = ClipAnimationLoader.parseObject(draft, SharedPackage.MAX_CHARS);
        List<Object> list = listOf(top, section);
        int at = -1;
        for (int i = 0; i < list.size(); i++) {
            Object o = list.get(i);
            if (o instanceof Map && ((Map<?, ?>) o).get("id") instanceof String) {
                String other = (String) ((Map<?, ?>) o).get("id");
                if (other.equals(oldId)) at = i;
                else if (other.equals(id)) throw new ClipAnimationLoader.FormatException(I18n.f("There is already an item with the id '%s'.", id));
            }
        }
        if (at >= 0) list.set(at, item); else list.add(item);
        if (list.size() > SharedPackage.MAX_PER_SECTION) {
            throw new ClipAnimationLoader.FormatException(I18n.f("A section holds at most %s items.", SharedPackage.MAX_PER_SECTION));
        }
        top.put(section, list);
        return pretty(SharedPackage.toJson(top));
    }

    /** Adds a new starter item with an id that nothing in the draft or the app uses yet. Returns the new draft. */
    public static String addStarter(String draft, String section) throws ClipAnimationLoader.FormatException {
        checkSection(section);
        String base = section.equals("animations") ? "animation" : section.equals("effects") ? "effect"
                : section.equals("transitions") ? "transition" : "text-animation";
        Map<String, Object> top = ClipAnimationLoader.parseObject(draft, SharedPackage.MAX_CHARS);
        String pkg = top.get("id") instanceof String ? (String) top.get("id") : "pkg";
        String id = null;
        for (int n = 1; n < 1000 && id == null; n++) {
            String candidate = (pkg + "-" + base + (n == 1 ? "" : "-" + n));
            if (candidate.length() > 64) candidate = candidate.substring(candidate.length() - 64).replaceFirst("^[-_]+", "");
            if (find(top, section, candidate) == null && !takenByApp(section, candidate)) id = candidate;
        }
        if (id == null) throw new ClipAnimationLoader.FormatException(I18n.t("Couldn't find a free id."));
        return putItem(draft, section, null, SharedPackage.toJson(starterItem(section, id)));
    }

    public static String removeItem(String draft, String section, String id) throws ClipAnimationLoader.FormatException {
        checkSection(section);
        Map<String, Object> top = ClipAnimationLoader.parseObject(draft, SharedPackage.MAX_CHARS);
        List<Object> list = listOf(top, section);
        for (int i = 0; i < list.size(); i++) {
            Object o = list.get(i);
            if (o instanceof Map && id.equals(((Map<?, ?>) o).get("id"))) { list.remove(i); break; }
        }
        if (list.isEmpty()) top.remove(section); else top.put(section, list);
        return pretty(SharedPackage.toJson(top));
    }

    /** Changes the package's own fields. An empty author / description is left out; the id follows the title only when {@code newId} is set. */
    public static String setMeta(String draft, String id, String name, String author, String description, int version)
            throws ClipAnimationLoader.FormatException {
        Map<String, Object> top = ClipAnimationLoader.parseObject(draft, SharedPackage.MAX_CHARS);
        if (id != null) {
            if (!SharedPackage.isValidId(id)) throw new ClipAnimationLoader.FormatException(I18n.t("The package id: use a-z, 0-9, '-' and '_' (1 to 64 characters)."));
            top.put("id", id);
        }
        if (name == null || name.trim().isEmpty()) throw new ClipAnimationLoader.FormatException(I18n.t("The package needs a name."));
        top.put("name", clip(name.trim(), 64));
        if (version < 1) throw new ClipAnimationLoader.FormatException(I18n.t("The version is a whole number from 1."));
        top.put("version", (double) version);
        if (author == null || author.trim().isEmpty()) top.remove("author"); else top.put("author", clip(author.trim(), 64));
        top.put("description", description == null ? "" : clip(description.trim(), 256));
        return pretty(SharedPackage.toJson(top));
    }

    // ---- check / test / export ------------------------------------------------------------------------------

    /** The package's own validation, nothing installed. Throws a message for the user. */
    public static SharedPackage.Info check(String draft, File packagesDir) throws ClipAnimationLoader.FormatException {
        return SharedPackage.check(draft, packagesDir);
    }

    /**
     * Writes the bundle: manifest.json, package.json and (when given) preview.jpg. The draft must pass {@link #check}.
     * The manifest is a summary for listings; what the app installs is package.json, validated again on import.
     */
    public static void exportBundle(String draft, byte[] previewJpeg, File out, File packagesDir) throws ClipAnimationLoader.FormatException {
        SharedPackage.Info info = check(draft, packagesDir);
        if (previewJpeg != null && previewJpeg.length > MAX_PREVIEW_BYTES) previewJpeg = null;
        Map<String, Object> man = new LinkedHashMap<>();
        man.put("format", BUNDLE_FORMAT);
        man.put("schema", 1.0);
        man.put("id", info.id);
        man.put("name", info.name);
        man.put("version", (double) info.version);
        man.put("author", info.author == null ? "" : info.author);
        man.put("description", info.description == null ? "" : info.description);
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("animations", (double) info.animations);
        counts.put("effects", (double) info.effects);
        counts.put("transitions", (double) info.transitions);
        counts.put("textAnimations", (double) info.textAnimations);
        man.put("items", counts);
        man.put("package", "package.json");
        if (previewJpeg != null) man.put("preview", "preview.jpg");
        File parent = out.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new ClipAnimationLoader.FormatException(I18n.t("Couldn't create the folder for the file."));
        File part = new File(out.getPath() + ".part");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(part))) {
            put(zip, "manifest.json", pretty(SharedPackage.toJson(man)).getBytes(StandardCharsets.UTF_8));
            put(zip, "package.json", draft.getBytes(StandardCharsets.UTF_8));
            if (previewJpeg != null) put(zip, "preview.jpg", previewJpeg);
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw new ClipAnimationLoader.FormatException(I18n.f("Couldn't write the file: %s", e.getMessage()));
        }
        try {
            Files.move(part.toPath(), out.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw new ClipAnimationLoader.FormatException(I18n.f("Couldn't write the file: %s", e.getMessage()));
        }
    }

    /** The package.json text of a bundle (nothing is extracted to disk; only the named entry is read). */
    public static String readBundlePackage(File zip) throws ClipAnimationLoader.FormatException {
        try (ZipInputStream in = new ZipInputStream(new FileInputStream(zip))) {
            String manifest = null, pkg = null;
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                String n = e.getName();
                if (n.equals("manifest.json")) manifest = text(in, 100_000);
                else if (n.equals("package.json")) pkg = text(in, SharedPackage.MAX_CHARS);
            }
            if (manifest == null || pkg == null) throw new ClipAnimationLoader.FormatException(I18n.t("This is not an OpenEditz package bundle."));
            Map<String, Object> man = ClipAnimationLoader.parseObject(manifest, 100_000);
            if (!BUNDLE_FORMAT.equals(man.get("format"))) throw new ClipAnimationLoader.FormatException(I18n.t("This is not an OpenEditz package bundle."));
            return pkg;
        } catch (IOException e) {
            throw new ClipAnimationLoader.FormatException(I18n.f("Couldn't read the file: %s", e.getMessage()));
        }
    }

    /** Installs a bundle (the same all-or-nothing validation as any package). */
    public static SharedPackage.Info importBundle(File zip, File packagesDir) throws ClipAnimationLoader.FormatException {
        return SharedPackage.install(readBundlePackage(zip), packagesDir);
    }

    /** A bundle's preview picture, or null. */
    public static byte[] readBundlePreview(File zip) {
        try (ZipInputStream in = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                if (e.getName().equals("preview.jpg")) return bytes(in, MAX_PREVIEW_BYTES);
            }
        } catch (IOException | ClipAnimationLoader.FormatException ignored) {
            // no preview
        }
        return null;
    }

    // ---- helpers --------------------------------------------------------------------------------------------

    private static void checkSection(String section) throws ClipAnimationLoader.FormatException {
        for (String s : SECTIONS) if (s.equals(section)) return;
        throw new ClipAnimationLoader.FormatException(I18n.f("Unknown section: %s", section));
    }

    @SuppressWarnings("unchecked")
    private static List<Object> listOf(Map<String, Object> top, String section) {
        Object o = top.get(section);
        return o instanceof List ? new ArrayList<>((List<Object>) o) : new ArrayList<>();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> find(Map<String, Object> top, String section, String id) {
        Object list = top.get(section);
        if (!(list instanceof List)) return null;
        for (Object o : (List<Object>) list) {
            if (o instanceof Map && id.equals(((Map<?, ?>) o).get("id"))) return (Map<String, Object>) o;
        }
        return null;
    }

    /** True when the app already has an item with this id (so a package using it would be refused). */
    private static boolean takenByApp(String section, String id) {
        switch (section) {
            case "animations": return ClipAnimationLoader.get(id) != null;
            case "effects": return EffectStyleLoader.get(id) != null;
            case "transitions": return TransitionStyleLoader.get(id) != null;
            default: return SharedPackage.textAnimation(id) != null;
        }
    }

    private static String clip(String s, int max) { return s.length() <= max ? s : s.substring(0, max); }

    private static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }

    private static String text(InputStream in, int max) throws IOException, ClipAnimationLoader.FormatException {
        return new String(bytes(in, max), StandardCharsets.UTF_8);
    }

    private static byte[] bytes(InputStream in, int max) throws IOException, ClipAnimationLoader.FormatException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > max * 4) throw new ClipAnimationLoader.FormatException(I18n.t("The file is too large."));
        }
        if (out.size() > max * 4) throw new ClipAnimationLoader.FormatException(I18n.t("The file is too large."));
        return out.toByteArray();
    }

    /** Indented json for the editor (the text is re-read, so it must be valid). */
    public static String pretty(String json) {
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        boolean inString = false;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inString) {
                sb.append(c);
                if (c == '\\' && i + 1 < json.length()) sb.append(json.charAt(++i));
                else if (c == '"') inString = false;
                continue;
            }
            switch (c) {
                case '"': inString = true; sb.append(c); break;
                case '{': case '[': {
                    char close = c == '{' ? '}' : ']';
                    int j = i + 1;
                    while (j < json.length() && json.charAt(j) == ' ') j++;
                    if (j < json.length() && json.charAt(j) == close) { sb.append(c).append(close); i = j; break; }
                    sb.append(c).append('\n');
                    depth++;
                    indent(sb, depth);
                    break;
                }
                case '}': case ']': depth--; sb.append('\n'); indent(sb, depth); sb.append(c); break;
                case ',': sb.append(",\n"); indent(sb, depth); break;
                case ':': sb.append(": "); break;
                case ' ': case '\n': case '\r': case '\t': break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    private static void indent(StringBuilder sb, int depth) {
        for (int i = 0; i < depth; i++) sb.append("  ");
    }
}
