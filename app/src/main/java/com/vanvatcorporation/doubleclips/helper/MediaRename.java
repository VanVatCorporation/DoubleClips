package com.vanvatcorporation.doubleclips.helper;

import com.vanvatcorporation.doubleclips.MediaLinks;
import com.vanvatcorporation.doubleclips.PreviewMedia;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.ReverseMap;

import java.io.File;
import java.nio.charset.Charset;
import java.util.Locale;

/**
 * Renames a media file of a project. A clip finds its file by its name, so renaming the clip means renaming the file, with everything
 * named after it (preview files, reversed copy, cut-outs and their brush strokes). Same rules as Desktop's ProjectLibrary. A name that
 * can't be used is refused with the reason, never changed behind the user's back; nothing has happened then.
 */
public final class MediaRename {
    private static final String FORBIDDEN = "/\\:*?\"<>|";

    private MediaRename() { }

    /** Why the name stays as it is: a text of the app, and what goes into it. */
    public static final class Problem extends Exception {
        public final int text;
        public final String detail;
        Problem(int text, String detail) { super(detail); this.text = text; this.detail = detail; }
    }

    /**
     * The new name (its path inside Clips) for {@code oldName}, from what the user typed. The folder and the extension never change, and
     * may be typed or left out.
     */
    public static String typedName(String oldName, String typed) throws Problem {
        int slash = oldName.lastIndexOf('/');
        String folder = slash < 0 ? "" : oldName.substring(0, slash + 1), oldLeaf = oldName.substring(slash + 1);
        int dot = oldLeaf.lastIndexOf('.');
        String ext = dot > 0 ? oldLeaf.substring(dot) : "";
        String stem = typed == null ? "" : typed.trim();
        if (!folder.isEmpty() && stem.startsWith(folder)) stem = stem.substring(folder.length());
        if (!ext.isEmpty() && stem.toLowerCase(Locale.ROOT).endsWith(ext.toLowerCase(Locale.ROOT))) stem = stem.substring(0, stem.length() - ext.length());
        if (stem.trim().isEmpty()) throw new Problem(R.string.rename_empty, "");
        for (char c : stem.toCharArray()) {
            if (FORBIDDEN.indexOf(c) >= 0 || Character.isISOControl(c)) throw new Problem(R.string.rename_characters, "");
        }
        if (stem.startsWith(".")) throw new Problem(R.string.rename_dot, "");
        if ((stem + ext).getBytes(Charset.forName("UTF-8")).length > 200) throw new Problem(R.string.rename_too_long, "");
        return folder + stem + ext;
    }

    /** Renames the file (or the pointer) and what is named after it. The clips are the caller's. */
    public static void rename(String projectPath, String oldName, String newName) throws Problem {
        File clips = new File(projectPath, "Clips");
        File from = new File(clips, oldName), to = new File(clips, newName);
        MediaLinks links = MediaLinks.of(projectPath);
        if (!from.exists() && links.isLink(oldName)) {                 // a pointer: the user's original file is never renamed
            if (links.nameTaken(newName)) throw new Problem(R.string.rename_taken, newName);
            links.rename(oldName, newName);
        } else {
            if (!from.isFile()) throw new Problem(R.string.rename_missing, oldName);
            boolean caseOnly = oldName.equalsIgnoreCase(newName);      // on a disk that ignores case the new name "exists" already
            if (!caseOnly && (to.exists() || links.isLink(newName))) throw new Problem(R.string.rename_taken, newName);
            if (!move(from, to)) throw new Problem(R.string.rename_failed, "");
        }
        PreviewMedia.moveFilesOf(projectPath, oldName, newName);
        move(new File(clips, ReverseMap.cacheName(oldName)), new File(clips, ReverseMap.cacheName(newName)));
        File oldBase = new File(new File(projectPath, "Cutouts"), stemOf(oldName)), newBase = new File(new File(projectPath, "Cutouts"), stemOf(newName));
        File[] cutouts = oldBase.getParentFile() == null ? null : oldBase.getParentFile().listFiles();
        if (cutouts != null) for (File f : cutouts) {
            String n = f.getName();
            if (n.startsWith(oldBase.getName() + "_cutout") || n.startsWith(oldBase.getName() + "_strokes_")) {
                move(f, new File(newBase.getParentFile(), newBase.getName() + n.substring(oldBase.getName().length())));
            }
        }
    }

    private static String stemOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot > name.lastIndexOf('/') + 1 ? name.substring(0, dot) : name;
    }

    private static boolean move(File from, File to) {
        if (!from.exists()) return false;
        if (from.equals(to)) return true;
        File step = new File(from.getParentFile(), ".rename-" + System.nanoTime());   // by way of another name: only upper / lower case may change
        if (!from.renameTo(step)) return false;
        if (step.renameTo(to)) return true;
        //noinspection ResultOfMethodCallIgnored
        step.renameTo(from);
        return false;
    }
}
