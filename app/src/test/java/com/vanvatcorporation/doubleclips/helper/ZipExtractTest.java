package com.vanvatcorporation.doubleclips.helper;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Finding 8: CompressionHelper's extraction never writes outside the destination folder (Zip Slip). */
public class ZipExtractTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static ZipInputStream zipOf(String... namesAndContents) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bytes)) {
            for (int i = 0; i < namesAndContents.length; i += 2) {
                zos.putNextEntry(new ZipEntry(namesAndContents[i]));
                zos.write(namesAndContents[i + 1].getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()));
    }

    @Test
    public void normalEntriesAreExtracted() throws IOException {
        File dest = new File(tmp.getRoot(), "out");
        try (ZipInputStream zis = zipOf("project.properties", "a", "Clips/clip 1.mp4", "bb")) {
            CompressionHelper.extractAll(zis, dest.getPath());
        }
        assertArrayEquals("a".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(new File(dest, "project.properties").toPath()));
        assertArrayEquals("bb".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(new File(dest, "Clips/clip 1.mp4").toPath()));
    }

    @Test
    public void parentPathEntryIsRefused() throws IOException {
        File dest = new File(tmp.getRoot(), "out");
        File outside = new File(tmp.getRoot(), "evil.txt");
        try (ZipInputStream zis = zipOf("../evil.txt", "x")) {
            CompressionHelper.extractAll(zis, dest.getPath());
            fail("a ../ entry must be refused");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("outside"));
        }
        assertFalse(outside.exists());
    }

    @Test
    public void absoluteAndDriveEntriesAreRefused() {
        File dest = tmp.getRoot();
        for (String name : new String[]{"/etc/x", "C:/x", "c:\\x", "a/../../x", "a\\..\\..\\x"}) {
            try {
                ZipPaths.safeTarget(dest, name);
                fail("must refuse " + name);
            } catch (IOException expected) {
                // refused
            }
        }
    }

    @Test
    public void innerDotDotThatStaysInsideIsAllowed() throws IOException {
        File dest = tmp.getRoot();
        assertEquals(new File(dest, "b/c.txt").getCanonicalPath(), ZipPaths.safeTarget(dest, "a/../b/c.txt").getCanonicalPath());
    }
}
