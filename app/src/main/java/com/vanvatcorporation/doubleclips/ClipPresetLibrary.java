package com.vanvatcorporation.doubleclips;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The clip presets on this device: one file each in a folder of the app's own, so every project has them. The same file on Android and
 * desktop (each gives its folder); iOS: ClipPresetLibrary in ClipPreset.swift.
 */
public final class ClipPresetLibrary {
    public static final class Entry {
        public final File file;
        public final ClipPreset preset;
        Entry(File file, ClipPreset preset) { this.file = file; this.preset = preset; }
    }

    private final File folder;

    public ClipPresetLibrary(File folder) { this.folder = folder; }

    /** Every preset that can be read, the newest first. */
    public synchronized List<Entry> list() {
        List<Entry> out = new ArrayList<>();
        File[] files = folder.listFiles((d, n) -> n.endsWith(ClipPreset.SUFFIX));
        if (files != null) for (File f : files) {
            try { out.add(new Entry(f, read(f))); } catch (ClipPreset.PresetException damaged) { /* not shown, not deleted */ }
        }
        out.sort((a, b) -> a.file.lastModified() != b.file.lastModified() ? Long.compare(b.file.lastModified(), a.file.lastModified())
                : a.preset.name.compareToIgnoreCase(b.preset.name));
        return out;
    }

    public static ClipPreset read(File file) throws ClipPreset.PresetException {
        try {
            if (file.length() > ClipPreset.MAX_CHARS * 4L) throw new ClipPreset.PresetException(I18n.t("This preset file is too big."));
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = new FileInputStream(file)) {
                byte[] buffer = new byte[64 * 1024];
                int n;
                while ((n = in.read(buffer)) > 0) bytes.write(buffer, 0, n);
            }
            return ClipPreset.parse(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new ClipPreset.PresetException(I18n.t("The file could not be read."));
        }
    }

    /** Adds a preset; a taken name gets " (1)". Returns it as stored. */
    public synchronized Entry add(ClipPreset preset) throws ClipPreset.PresetException {
        String name = freeName(preset.name, null);
        ClipPreset stored = name.equals(preset.name) ? preset : preset.renamed(name);
        return new Entry(write(stored, fileFor(name), null), stored);
    }

    public synchronized Entry rename(Entry entry, String newName) throws ClipPreset.PresetException {
        String name = freeName(ClipPreset.cleanName(newName), entry.file);
        ClipPreset stored = entry.preset.renamed(name);
        return new Entry(write(stored, fileFor(name), entry.file), stored);
    }

    public synchronized void delete(Entry entry) {
        //noinspection ResultOfMethodCallIgnored
        entry.file.delete();
    }

    /** {@code wanted}, or "wanted (1)" ... when another preset's file has that name ("look" and "Look" are one name on a Mac). */
    private String freeName(String wanted, File mine) {
        String[] taken = folder.list();
        String name = wanted;
        for (int i = 1; ; i++) {
            boolean free = true;
            if (taken != null) for (String t : taken) {
                if (t.equalsIgnoreCase(fileName(name)) && (mine == null || !t.equals(mine.getName()))) { free = false; break; }
            }
            if (free) return name;
            name = wanted + " (" + i + ")";
        }
    }

    private File fileFor(String name) { return new File(folder, fileName(name)); }

    /** A preset's file name, safe on every system. */
    public static String fileName(String presetName) {
        String s = presetName.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").replaceAll("^[. ]+|[. ]+$", "");
        return (s.isEmpty() ? "Preset" : s) + ClipPreset.SUFFIX;
    }

    /** Written beside the target first, so a full disk never leaves half a preset. {@code old} (may be null) is the file it takes the place of. */
    private File write(ClipPreset preset, File target, File old) throws ClipPreset.PresetException {
        File part = new File(folder, target.getName() + ".part");
        try {
            if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("no folder");
            try (FileOutputStream out = new FileOutputStream(part)) { out.write(preset.text().getBytes(StandardCharsets.UTF_8)); }
            if (old != null && !old.delete()) throw new IOException("old file");
            if (!part.renameTo(target)) throw new IOException("rename");
            return target;
        } catch (IOException e) {
            if (old == null || old.exists()) //noinspection ResultOfMethodCallIgnored
                part.delete();
            throw new ClipPreset.PresetException(I18n.t("The preset could not be saved."));
        }
    }
}
