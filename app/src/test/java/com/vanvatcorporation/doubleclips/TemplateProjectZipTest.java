package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;

/** The project a template shares goes to strangers: only what the timeline uses, and nothing about this device. */
public class TemplateProjectZipTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private static final String TIMELINE = "{\"tracks\":[{\"clips\":["
            + "{\"type\":\"VIDEO\",\"clipName\":\"a.mp4\",\"startTime\":0,\"duration\":3,\"removeBackground\":true,\"reversedCopy\":\"a.mp4.reversed.mp4\"},"
            + "{\"type\":\"IMAGE\",\"clipName\":\"gone.jpg\",\"startTime\":3,\"duration\":2},"
            + "{\"type\":\"IMAGE\",\"clipName\":\"../secret.txt\",\"startTime\":0,\"duration\":1},"
            + "{\"type\":\"TEXT\",\"clipName\":\"t\",\"startTime\":0,\"duration\":1,\"textStyle\":{\"fontFile\":\"Fonts/F.ttf\",\"fontPath\":\"/storage/emulated/0/me/X.ttf\"}}]}]}";

    private File project() throws IOException {
        File p = folder.newFolder("My project");
        for (String f : new String[]{"Clips/a.mp4", "Clips/unused.mp4", "Clips/a.mp4.reversed.mp4", "Fonts/F.ttf", "Fonts/G.ttf", ".vcs/1",
                "Cutouts/a_cutout.mp4", "Cutouts/b_cutout.png", "project.settings", "ffmpegCmd.txt", "MediaLinks.json"}) {
            File file = new File(p, f);
            file.getParentFile().mkdirs();
            Files.write(file.toPath(), "{}".getBytes(StandardCharsets.UTF_8));
        }
        Files.write(new File(folder.getRoot(), "secret.txt").toPath(), new byte[]{1});
        return p;
    }

    @Test public void onlyWhatTheTimelineUses() throws IOException {
        TemplateProjectZip.Contents c = TemplateProjectZip.collect(project().getPath(), TIMELINE);
        assertEquals(new HashSet<>(Arrays.asList("Clips/a.mp4", "Fonts/F.ttf", "Cutouts/a_cutout.mp4", "project.settings")), c.files.keySet());
        assertEquals(Arrays.asList("gone.jpg", "../secret.txt"), c.missing);
        assertFalse(c.timelineJson.contains("/storage/"));
        assertFalse(c.timelineJson.contains("reversedCopy"));
    }

    @Test public void theImportReadsIt() throws IOException {
        File zip = folder.newFile("p.zip"), out = folder.newFolder("out");
        TemplateProjectZip.write(TemplateProjectZip.collect(project().getPath(), TIMELINE), "Trend: a/b", zip, f -> true);
        try (java.io.FileInputStream in = new java.io.FileInputStream(zip)) {
            ProjectZip.extract(in, null, zip.length(), out, null, null);
        }
        assertEquals(1, ProjectZip.findProjectRoots(out, "project.properties").size());
        File root = ProjectZip.findProjectRoots(out, "project.properties").get(0);
        assertEquals("Trend  a b", root.getName());
        assertTrue(new File(root, "Clips/a.mp4").isFile());
        String properties = new String(Files.readAllBytes(new File(root, "project.properties").toPath()), StandardCharsets.UTF_8);
        assertFalse(properties.contains(folder.getRoot().getPath()) || properties.contains("My project"));
    }

    @Test public void aStoppedOneIsDeleted() throws IOException {
        File zip = folder.newFile("s.zip");
        TemplateProjectZip.Contents c = TemplateProjectZip.collect(project().getPath(), TIMELINE);
        assertThrows(TemplateProjectZip.StoppedException.class, () -> TemplateProjectZip.write(c, "x", zip, f -> false));
        assertFalse(zip.exists());
    }
}
