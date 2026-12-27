package com.vanvatcorporation.doubleclips;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import com.vanvatcorporation.doubleclips.helper.MimeHelper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Copies a folder the user chose into the project's Clips: all its video, image and audio files and those of the folders in it, each in a
 * folder of the same name. Hidden files and anything else are left out. The same file imported again (same name and size) is not copied twice.
 */
public final class FolderImport {
    private FolderImport() {}

    /** One file of the folder: its path below the chosen folder's parent ("Holiday/Day 1/a.mp4"). */
    private static final class Found {
        final Uri uri;
        final String folder, name;
        final long size;
        Found(Uri uri, String folder, String name, long size) { this.uri = uri; this.folder = folder; this.name = name; this.size = size; }
    }

    /** {imported, not imported}. Call off the main thread. {@code into}: the folder inside {@code clips}, "" = Clips itself. */
    public static int[] run(Context context, Uri tree, File clips, String into) {
        ContentResolver resolver = context.getContentResolver();
        List<Found> files = new ArrayList<>();
        String root = DocumentsContract.getTreeDocumentId(tree);
        String name = "";
        try (Cursor c = resolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, root), new String[]{Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) {
            // a folder without a name of its own
        }
        walk(resolver, tree, root, join(into, safe(name)), new HashSet<>(), files);
        int copied = 0, failed = 0;
        for (Found f : files) {
            File directory = new File(clips, f.folder), target = new File(directory, f.name), part = new File(directory, "." + f.name + ".part");
            if (target.isFile() && f.size > 0 && target.length() == f.size) { copied++; continue; }
            for (int i = 1, dot = f.name.lastIndexOf('.'); target.exists(); i++) target = new File(directory, f.name.substring(0, dot) + " (" + i + ")" + f.name.substring(dot));
            //noinspection ResultOfMethodCallIgnored
            directory.mkdirs();
            try (InputStream in = resolver.openInputStream(f.uri); OutputStream out = new FileOutputStream(part)) {
                if (in == null) throw new java.io.IOException(I18n.t("no data"));
                byte[] buffer = new byte[64 * 1024];
                int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                failed++;
                continue;
            }
            if (part.renameTo(target)) copied++; else failed++;
        }
        return new int[]{copied, failed};
    }

    private static void walk(ContentResolver resolver, Uri tree, String parent, String folder, Set<String> seen, List<Found> out) {
        if (!seen.add(parent)) return;
        List<String[]> folders = new ArrayList<>();
        String[] columns = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE};
        try (Cursor c = resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent), columns, null, null, null)) {
            while (c != null && c.moveToNext()) {
                String id = c.getString(0), name = c.getString(1);
                if (id == null || name == null || name.startsWith(".")) continue;
                if (Document.MIME_TYPE_DIR.equals(c.getString(2))) { folders.add(new String[]{id, name}); continue; }
                MimeHelper.MimeType kind = MimeHelper.getMimeTypeFromPath(name);
                if (name.lastIndexOf('.') <= 0 || !(kind.isVideo() || kind.isImage() || kind.isAudio())) continue;
                out.add(new Found(DocumentsContract.buildDocumentUriUsingTree(tree, id), folder, safe(name), c.isNull(3) ? -1 : c.getLong(3)));
            }
        } catch (Exception e) {
            return;   // a folder that can't be read
        }
        for (String[] f : folders) walk(resolver, tree, f[0], join(folder, safe(f[1])), seen, out);
    }

    private static String join(String folder, String name) { return folder == null || folder.isEmpty() ? name : folder + "/" + name; }

    /** Without what a path or an FFmpeg command can't hold. */
    private static String safe(String name) {
        String s = name == null ? "" : name.replaceAll("[/\\\\:*?\"<>|\\p{Cntrl}]", "_").trim();
        while (s.startsWith(".")) s = s.substring(1);
        return s.isEmpty() ? "Folder" : s;
    }
}
