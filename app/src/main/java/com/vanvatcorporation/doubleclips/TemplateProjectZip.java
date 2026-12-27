package com.vanvatcorporation.doubleclips;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * "Edit with resources": the author's project as a ZIP that goes up with a template, so a viewer can open the whole thing in the
 * editor (every app's normal project import reads it).
 * <p>
 * Unlike a backup it goes to strangers, so it holds only what the timeline USES: the timeline, the canvas settings, the media, fonts
 * and cut-outs of its clips (media the project only links to is put in as a real file). Left out: media that is in the project but on
 * no clip, the version history, earlier exports, caches, and every path of this device. Plain Java, shared by desktop and Android.
 */
public final class TemplateProjectZip {

    private TemplateProjectZip() { }

    /** The multipart part the ZIP is posted as. */
    public static final String PART_NAME = "projectZip";
    public static final String POSTED_NAME = "project.zip";

    /** Reports 0..1; returns false to stop. */
    public interface Progress {
        boolean onProgress(double fraction);
    }

    public static final class StoppedException extends IOException {
        public StoppedException() { super("Stopped"); }
    }

    /** What goes in. */
    public static final class Contents {
        /** The timeline without anything that only means something on this device. */
        public final String timelineJson;
        /** Path inside the project folder -> the file on this device. */
        public final Map<String, File> files;
        /** Media the timeline uses that isn't on this device any more. */
        public final List<String> missing;
        public final long bytes;
        final long durationMs;

        Contents(String timelineJson, Map<String, File> files, List<String> missing, long bytes, long durationMs) {
            this.timelineJson = timelineJson;
            this.files = files;
            this.missing = missing;
            this.bytes = bytes;
            this.durationMs = durationMs;
        }
    }

    /** @param timelineJson the project's own timeline ({"tracks":[...]}), not the posted one: that one has other file names */
    public static Contents collect(String projectPath, String timelineJson) throws IOException {
        JsonObject timeline;
        try {
            timeline = JsonParser.parseString(timelineJson).getAsJsonObject();
            timeline.getAsJsonArray("tracks").size();
        } catch (RuntimeException e) {
            throw new IOException(I18n.t("The timeline couldn't be read."));
        }
        Map<String, File> files = new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();
        File[] cutouts = new File(projectPath, "Cutouts").listFiles(File::isFile);
        double end = 0;

        for (JsonElement t : timeline.getAsJsonArray("tracks")) {
            JsonElement list = t.isJsonObject() ? t.getAsJsonObject().get("clips") : null;
            if (list == null || !list.isJsonArray()) continue;
            for (JsonElement c : (JsonArray) list) {
                if (!c.isJsonObject()) continue;
                JsonObject clip = c.getAsJsonObject();
                end = Math.max(end, number(clip, "startTime") + number(clip, "duration"));
                clip.remove("reversedCopy");                                    // the editor makes it again
                String type = string(clip, "type");
                String name = string(clip, "clipName");
                boolean media = "VIDEO".equals(type) || "IMAGE".equals(type) || "AUDIO".equals(type);
                if (media && !name.isEmpty()) addMedia(projectPath, name, files, missing);
                String texture = string(clip, "textureClipName");
                if (!texture.isEmpty()) addMedia(projectPath, texture, files, missing);
                keepFont(projectPath, clip, "textFontFile", files);
                JsonElement style = clip.get("textStyle");
                if (style != null && style.isJsonObject()) {
                    keepFont(projectPath, style.getAsJsonObject(), "fontFile", files);
                    keepFont(projectPath, style.getAsJsonObject(), "fontPath", files);
                }
                if (cutouts != null && bool(clip, "removeBackground")) addCutouts(name, cutouts, files);
            }
        }
        addIfThere(files, "project.settings", new File(projectPath, "project.settings"));
        addIfThere(files, "preview.png", new File(projectPath, "preview.png"));
        long bytes = 0;
        for (File f : files.values()) bytes += f.length();
        return new Contents(timeline.toString(), files, missing, bytes, Math.round(end * 1000));
    }

    private static void addMedia(String projectPath, String name, Map<String, File> files, List<String> missing) {
        String entry = "Clips/" + name;
        if (files.containsKey(entry) || missing.contains(name)) return;
        File file = MediaLinks.resolveFile(projectPath, name);
        if (!safe(name) || !file.isFile()) missing.add(name);
        else files.put(entry, file);
    }

    /** A font of the project goes along; one from elsewhere on this device can't, and its path tells who the author is: the family name stays. */
    private static void keepFont(String projectPath, JsonObject holder, String key, Map<String, File> files) {
        String font = string(holder, key);
        if (font.isEmpty()) return;
        boolean absolute = font.startsWith("/") || font.startsWith("\\") || (font.length() > 1 && font.charAt(1) == ':');
        if (absolute || !safe(font)) holder.remove(key);
        else addIfThere(files, font, new File(projectPath, font));
    }

    /** The finished cut-outs and the brush strokes of a clip with Remove background (not the raw masks: they are only needed to redo it). */
    private static void addCutouts(String clipName, File[] cutouts, Map<String, File> files) {
        int dot = clipName.lastIndexOf('.');
        String base = dot > 0 ? clipName.substring(0, dot) : clipName;
        String flat = base.replace('\\', '_').replace('/', '_').replace(':', '_');
        for (File f : cutouts) {
            String n = f.getName();
            for (String b : new String[]{base, flat}) {
                if ((n.startsWith(b + "_cutout") || n.startsWith(b + "_strokes_")) && !n.startsWith(b + "_cutout_raw")) files.put("Cutouts/" + n, f);
            }
        }
    }

    private static void addIfThere(Map<String, File> files, String entry, File file) {
        if (file.isFile()) files.put(entry, file);
    }

    private static boolean safe(String path) {
        return !path.startsWith("/") && !Arrays.asList(path.split("[/\\\\]")).contains("..");
    }

    /** Writes the ZIP: one folder named after the template, as every app's project export does. A failed or stopped one is deleted. */
    public static void write(Contents contents, String title, File out, Progress progress) throws IOException {
        String name = title == null ? "" : title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").trim();
        while (name.startsWith(".")) name = name.substring(1).trim();
        if (name.isEmpty()) name = "Template";
        String root = name + "/";

        JsonObject properties = new JsonObject();
        properties.addProperty("projectPath", "");                              // the app that opens it writes its own
        properties.addProperty("projectTitle", name);
        properties.addProperty("projectTimestamp", System.currentTimeMillis());
        properties.addProperty("projectSize", contents.bytes);
        properties.addProperty("projectDuration", contents.durationMs);

        boolean done = false;
        try (OutputStream file = new BufferedOutputStream(new FileOutputStream(out), 256 * 1024);
             ZipOutputStream zip = new ZipOutputStream(file, StandardCharsets.UTF_8)) {
            text(zip, root + "project.properties", properties.toString());
            text(zip, root + "project.timeline", contents.timelineJson);
            byte[] buffer = new byte[256 * 1024];
            long written = 0;
            for (Map.Entry<String, File> e : contents.files.entrySet()) {
                zip.setLevel(COMPRESSED.contains(extension(e.getKey())) ? Deflater.NO_COMPRESSION : Deflater.DEFAULT_COMPRESSION);
                zip.putNextEntry(new ZipEntry(root + e.getKey().replace('\\', '/')));
                try (InputStream in = new FileInputStream(e.getValue())) {
                    int n;
                    while ((n = in.read(buffer)) > 0) {
                        zip.write(buffer, 0, n);
                        written += n;
                        if (progress != null && !progress.onProgress(contents.bytes <= 0 ? 1 : Math.min(1.0, (double) written / contents.bytes))) {
                            throw new StoppedException();
                        }
                    }
                }
                zip.closeEntry();
            }
            zip.finish();
            done = true;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            if (!done) out.delete();
        }
    }

    private static final Set<String> COMPRESSED = new HashSet<>(Arrays.asList(
            "mp4", "mov", "m4v", "mkv", "webm", "3gp", "m4a", "mp3", "aac", "ogg", "opus", "flac", "jpg", "jpeg", "png", "heic", "gif", "webp"));

    private static String extension(String name) {
        return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    private static void text(ZipOutputStream zip, String entry, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(entry));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static boolean bool(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }

    private static double number(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsDouble() : 0;
    }
}
