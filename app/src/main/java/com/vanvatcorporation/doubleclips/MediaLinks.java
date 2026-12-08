package com.vanvatcorporation.doubleclips;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Imported media that stays where it is: a project can keep a POINTER to the original file instead of a copy in {@code Clips/}
 * (same model as the Desktop's and iOS's MediaLinks).
 * <p>
 * The pointers live in {@code <project>/MediaLinks.json} next to the project's setting "copy imported media into the project"
 * (default: yes, which is how every project has always worked). A pointer has the NAME the clips use ({@code clip.clipName}, a path
 * inside Clips), so the timeline, the project files panel and PreviewClips don't know the difference: only the place the bytes are
 * read from changes ({@link #resolveFile}). A file that really exists in Clips always wins over a pointer of the same name.
 * <p>
 * A pointer is a plain file path: the media a picker returns is resolved to its path ({@link #pathFromUri}); one that has none (a cloud
 * provider, the photo picker's private URIs) can't be pointed at and is copied as before. Android has no way to stop another app from
 * deleting a file, so (unlike the desktop, which holds the files open) the check happens when the project loads: a pointer is "lost"
 * when its file is gone or its size is no longer the one recorded, and the Link media dialog offers to point it at the new file.
 */
public final class MediaLinks {

    public static final String FILE_NAME = "MediaLinks.json";

    /** One pointer. */
    public static final class Link {
        /** The name clips use (a path inside Clips). */
        public String name;
        /** Where the original file was last seen. */
        public String path;
        public long size;
        public long modified;
        /** Seconds (video and audio), for the Link media dialog; 0 for a picture. */
        public double duration;

        public Link() {}

        Link(String name, String path, long size, long modified, double duration) {
            this.name = name;
            this.path = path;
            this.size = size;
            this.modified = modified;
            this.duration = duration;
        }
    }

    private static final class Data {
        int version = 1;
        boolean copyImports = true;
        List<Link> links = new ArrayList<>();
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<String, MediaLinks> OPEN = new ConcurrentHashMap<>();
    private static final long CHECK_MILLIS = 1500;

    private final File project;
    private Data data = new Data();
    private final Map<String, long[]> checked = new HashMap<>();   // name -> {checkedAt, lost (1/0)}

    private MediaLinks(File project) {
        this.project = project;
    }

    /** The links of a project (loaded once, then kept until {@link #close}). */
    public static MediaLinks of(String projectPath) {
        if (projectPath == null) return new MediaLinks(new File("."));
        return OPEN.computeIfAbsent(new File(projectPath).getAbsolutePath(), p -> {
            MediaLinks links = new MediaLinks(new File(p));
            links.load();
            return links;
        });
    }

    public static void close(String projectPath) {
        if (projectPath != null) OPEN.remove(new File(projectPath).getAbsolutePath());
    }

    /** The app-wide default for NEW projects (Settings > "Copy imported media into the project"); true until the user changes it. */
    public static boolean globalCopyImports(Context context) {
        return androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).getBoolean(GLOBAL_KEY, true);
    }

    public static final String GLOBAL_KEY = "import_copies_media";

    /** A new project: its setting starts as the app's. Nothing is written for the default (copy), like every project before this. */
    public static void initNewProject(String projectPath, boolean copyImports) {
        if (copyImports) return;
        of(projectPath).setCopyImportsOnly(false);
    }

    private File file() {
        return new File(project, FILE_NAME);
    }

    private synchronized void load() {
        File f = file();
        if (!f.isFile()) return;
        try {
            Data read = GSON.fromJson(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), Data.class);
            if (read != null) {
                if (read.links == null) read.links = new ArrayList<>();
                for (int i = read.links.size() - 1; i >= 0; i--) {
                    Link l = read.links.get(i);
                    if (l == null || l.name == null || l.path == null) read.links.remove(i);
                }
                data = read;
            }
        } catch (IOException | RuntimeException e) {
            android.util.Log.w("MediaLinks", "couldn't read " + f + ": " + e);
        }
    }

    private synchronized void save() {
        File f = file();
        try {
            if (data.copyImports && data.links.isEmpty()) {            // the default: no file, as for a project that never had one
                Files.deleteIfExists(f.toPath());
                return;
            }
            Files.write(f.toPath(), GSON.toJson(data).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            android.util.Log.w("MediaLinks", "couldn't write " + f + ": " + e);
        }
    }

    // ---- the setting ----------------------------------------------------------------------------------

    public synchronized boolean copyImports() {
        return data.copyImports;
    }

    private synchronized void setCopyImportsOnly(boolean copy) {
        data.copyImports = copy;
        save();
    }

    /**
     * Sets "copy imported media into the project". Off: what is copied stays copied, new imports become pointers. On: every VALID
     * pointer is copied into Clips now and stops being one (a lost or changed pointer stays: there is nothing valid to copy). Returns
     * {copied, left as pointers}; run it off the UI thread for big files.
     */
    public synchronized int[] setCopyImports(boolean copy) {
        data.copyImports = copy;
        int copied = 0, left = 0;
        if (copy) {
            for (Link link : new ArrayList<>(data.links)) {
                File source = new File(link.path);
                File target = new File(new File(project, "Clips"), link.name);
                try {
                    if (target.exists()) { remove(link.name); continue; }   // a real file of that name wins already
                    if (!source.isFile() || source.length() != link.size) { left++; continue; }
                    File parent = target.getParentFile();
                    if (parent != null) parent.mkdirs();
                    Files.copy(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    data.links.remove(link);
                    checked.remove(link.name);
                    copied++;
                } catch (IOException e) {
                    android.util.Log.w("MediaLinks", "couldn't copy " + source + ": " + e);
                    left++;
                }
            }
        }
        save();
        return new int[]{copied, left};
    }

    // ---- pointers -------------------------------------------------------------------------------------

    public synchronized List<Link> links() {
        return new ArrayList<>(data.links);
    }

    public synchronized Link get(String name) {
        for (Link l : data.links) if (l.name.equals(name)) return l;
        return null;
    }

    public synchronized boolean isLink(String name) {
        return get(name) != null;
    }

    /** Where the pointer named {@code name} reads from, or null when there is no such pointer. */
    public synchronized String linkPath(String name) {
        Link l = get(name);
        return l == null ? null : l.path;
    }

    /** Is the name already used (by a file in Clips or by a pointer)? */
    public synchronized boolean nameTaken(String name) {
        return get(name) != null || new File(new File(project, "Clips"), name).exists();
    }

    /** Adds (or replaces) the pointer called {@code name} to {@code source}. */
    public synchronized Link add(String name, File source, double duration) {
        remove(name);
        Link link = new Link(name, source.getAbsolutePath(), source.length(), source.lastModified(), duration);
        data.links.add(link);
        save();
        return link;
    }

    /** The pointer to this very file, if there is one (importing the same file twice reuses it). */
    public synchronized Link find(File source) {
        String path = source.getAbsolutePath();
        for (Link l : data.links) if (l.path.equals(path)) return l;
        return null;
    }

    /**
     * Imports {@code source} as a pointer under the file's own name (made unique among the files and pointers) inside {@code folder}
     * ("" for the top of Clips) and returns the name.
     */
    public synchronized String linkIn(File source, String folder, double duration) {
        Link existing = find(source);
        String leaf = safeLeaf(source.getName());
        String prefix = folder == null || folder.isEmpty() ? "" : folder + "/";
        if (existing != null && existing.name.equals(prefix + existing.name.substring(existing.name.lastIndexOf('/') + 1))) return existing.name;
        String name = prefix + leaf;
        int dot = leaf.lastIndexOf('.');
        String stem = dot > 0 ? leaf.substring(0, dot) : leaf, ext = dot > 0 ? leaf.substring(dot) : "";
        for (int i = 1; nameTaken(name); i++) name = prefix + stem + " (" + i + ")" + ext;
        add(name, source, duration);
        return name;
    }

    private static String safeLeaf(String name) {
        String n = name == null ? "" : name.replaceAll("[/\\\\:*?\"<>|]", "_").trim();
        return n.isEmpty() ? "media" : n;
    }

    public synchronized void setDuration(String name, double duration) {
        Link l = get(name);
        if (l == null || duration <= 0 || l.duration == duration) return;
        l.duration = duration;
        save();
    }

    public synchronized void remove(String name) {
        Link l = get(name);
        if (l == null) return;
        data.links.remove(l);
        checked.remove(name);
        save();
    }

    public synchronized void rename(String oldName, String newName) {
        Link l = get(oldName);
        if (l == null) return;
        l.name = newName;
        checked.remove(oldName);
        save();
    }

    /** Points the pointer at another file (the Link media dialog), refreshing what is recorded about it. */
    public synchronized void relink(String name, File newFile, double duration) {
        Link l = get(name);
        if (l == null) return;
        l.path = newFile.getAbsolutePath();
        l.size = newFile.length();
        l.modified = newFile.lastModified();
        if (duration > 0) l.duration = duration;
        checked.remove(name);
        save();
    }

    // ---- is it still there? ---------------------------------------------------------------------------

    /** The file is gone, or isn't the one that was linked (its size changed). */
    public synchronized boolean isLost(String name) {
        Link l = get(name);
        if (l == null) return false;
        long now = System.currentTimeMillis();
        long[] c = checked.get(name);
        if (c != null && now - c[0] < CHECK_MILLIS) return c[1] == 1;
        File f = new File(l.path);
        boolean lost = !f.isFile() || f.length() != l.size;
        checked.put(name, new long[]{now, lost ? 1 : 0});
        return lost;
    }

    /** True when the clip's media is a pointer whose file is lost (a name that is not a pointer is never lost here). */
    public static boolean isLost(String projectPath, String name) {
        if (projectPath == null || name == null) return false;
        if (new File(new File(projectPath, "Clips"), name).exists()) return false;
        return of(projectPath).isLost(name);
    }

    public synchronized List<Link> lostLinks() {
        List<Link> lost = new ArrayList<>();
        for (Link l : data.links) {
            if (new File(new File(project, "Clips"), l.name).exists()) continue;
            checked.remove(l.name);
            if (isLost(l.name)) lost.add(l);
        }
        return lost;
    }

    // ---- reading the bytes ------------------------------------------------------------------------------

    /** The file clip media {@code name} is read from: the copy in Clips if there is one, else its pointer's file, else (missing) Clips/name. */
    public static File resolveFile(String projectPath, String name) {
        File real = new File(new File(projectPath, "Clips"), name);
        if (real.exists()) return real;
        String path = of(projectPath).linkPath(name);
        return path != null ? new File(path) : real;
    }

    // ---- a picked document -> its path ------------------------------------------------------------------

    /** The file path a picked document lives at, or null when it has none we can read (then the import copies it). */
    public static String pathFromUri(Context context, Uri uri) {
        if (uri == null) return null;
        String path = null;
        try {
            if ("file".equals(uri.getScheme())) {
                path = uri.getPath();
            } else if (DocumentsContract.isDocumentUri(context, uri)) {
                String authority = uri.getAuthority();
                String docId = DocumentsContract.getDocumentId(uri);
                if ("com.android.externalstorage.documents".equals(authority)) {
                    path = externalStoragePath(docId);
                } else if ("com.android.providers.downloads.documents".equals(authority)) {
                    if (docId != null && docId.startsWith("raw:")) path = docId.substring(4);
                    else if (docId != null && docId.matches("\\d+")) {
                        path = dataColumn(context, android.content.ContentUris.withAppendedId(Uri.parse("content://downloads/public_downloads"), Long.parseLong(docId)));
                    }
                } else if ("com.android.providers.media.documents".equals(authority) && docId != null && docId.contains(":")) {
                    String[] parts = docId.split(":", 2);
                    Uri base = "video".equals(parts[0]) ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                            : "audio".equals(parts[0]) ? MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                            : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                    path = dataColumn(context, android.content.ContentUris.withAppendedId(base, Long.parseLong(parts[1])));
                }
            } else if ("content".equals(uri.getScheme())) {
                path = dataColumn(context, uri);
            }
        } catch (RuntimeException ignored) {
            path = null;
        }
        if (path == null) return null;
        File f = new File(path);
        return f.isFile() && f.canRead() ? f.getAbsolutePath() : null;
    }

    /** A folder picked with the document tree picker, as a path (null when it has none). */
    public static String directoryFromTreeUri(Uri tree) {
        try {
            String docId = DocumentsContract.getTreeDocumentId(tree);
            String path = externalStoragePath(docId);
            if (path == null) return null;
            File f = new File(path);
            return f.isDirectory() && f.canRead() ? f.getAbsolutePath() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String externalStoragePath(String docId) {
        if (docId == null) return null;
        String[] parts = docId.split(":", 2);
        String relative = parts.length > 1 ? parts[1] : "";
        if ("primary".equalsIgnoreCase(parts[0])) return new File(Environment.getExternalStorageDirectory(), relative).getPath();
        return new File("/storage/" + parts[0], relative).getPath();
    }

    private static String dataColumn(Context context, Uri uri) {
        try (Cursor cursor = context.getContentResolver().query(uri, new String[]{MediaStore.MediaColumns.DATA}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(MediaStore.MediaColumns.DATA);
                if (index >= 0) return cursor.getString(index);
            }
        } catch (RuntimeException ignored) {
            // the provider has no path column
        }
        return null;
    }
}
