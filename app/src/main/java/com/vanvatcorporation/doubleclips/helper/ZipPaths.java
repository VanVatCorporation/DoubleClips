package com.vanvatcorporation.doubleclips.helper;

import java.io.File;
import java.io.IOException;

/** Where a ZIP entry may be written. Pure java.io, tested on the JVM. */
public final class ZipPaths {
    private ZipPaths() {}

    /**
     * The file for {@code entryName} inside {@code destDir}, or an {@link IOException} when the entry would land outside
     * it ("Zip Slip": {@code ../} parts, an absolute path, a drive letter).
     */
    public static File safeTarget(File destDir, String entryName) throws IOException {
        if (entryName == null || entryName.isEmpty()) throw new IOException("ZIP entry without a name");
        String name = entryName.replace('\\', '/');
        if (name.startsWith("/") || name.matches("^[A-Za-z]:.*")) throw new IOException("Absolute path in ZIP: " + entryName);
        File target = new File(destDir, name);
        String root = destDir.getCanonicalPath();
        String path = target.getCanonicalPath();
        if (!path.equals(root) && !path.startsWith(root + File.separator))
            throw new IOException("ZIP entry outside the destination: " + entryName);
        return target;
    }
}
