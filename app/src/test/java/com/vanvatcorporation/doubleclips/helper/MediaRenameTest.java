package com.vanvatcorporation.doubleclips.helper;

import static org.junit.Assert.*;

import com.vanvatcorporation.doubleclips.R;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

/** Renaming a clip's media file: what is refused and why, and what goes along with the file. */
public class MediaRenameTest {
    private File project;

    @Before public void setUp() throws Exception {
        project = Files.createTempDirectory("rename").toFile();
        for (String f : new String[]{"Clips/a.mp4", "Clips/taken.mp4", "Clips/Intro/b.mp4", "Clips/a.mp4.reversed.mp4", "PreviewClips/a.wav", "PreviewClips/a_compat.mp4",
                "Cutouts/a_cutout.mp4", "Cutouts/a_cutout_strokes.png", "Cutouts/ab_cutout.png"}) {
            File file = new File(project, f);
            file.getParentFile().mkdirs();
            Files.write(file.toPath(), f.getBytes());
        }
    }

    private boolean has(String f) { return new File(project, f).isFile(); }

    private int refused(String typed) {
        try {
            MediaRename.rename(project.getPath(), "a.mp4", MediaRename.typedName("a.mp4", typed));
        } catch (MediaRename.Problem e) {
            assertTrue(has("Clips/a.mp4"));
            return e.text;
        }
        return 0;
    }

    @Test public void aNameThatCannotBeUsedChangesNothing() {
        for (String bad : new String[]{"x/y", "x\\y", "x:y", "x*", "x?", "\"x", "<x", "x>", "x|y", "x\ny"}) assertEquals(bad, R.string.rename_characters, refused(bad));
        assertEquals(R.string.rename_empty, refused("  "));
        assertEquals(R.string.rename_empty, refused(".mp4"));
        assertEquals(R.string.rename_dot, refused(".x"));
        assertEquals(R.string.rename_taken, refused("taken"));
    }

    @Test public void everythingNamedAfterTheFileFollows() throws Exception {
        String to = MediaRename.typedName("a.mp4", "Cảnh 1");
        assertEquals("Cảnh 1.mp4", to);
        MediaRename.rename(project.getPath(), "a.mp4", to);
        for (String f : new String[]{"Clips/Cảnh 1.mp4", "Clips/Cảnh 1.mp4.reversed.mp4", "PreviewClips/Cảnh 1.wav", "PreviewClips/Cảnh 1_compat.mp4",
                "Cutouts/Cảnh 1_cutout.mp4", "Cutouts/Cảnh 1_cutout_strokes.png", "Cutouts/ab_cutout.png"}) assertTrue(f, has(f));
        assertFalse(has("Clips/a.mp4"));
        MediaRename.rename(project.getPath(), to, "a.mp4");
        assertTrue(has("Clips/a.mp4") && has("Cutouts/a_cutout_strokes.png") && !has("Clips/Cảnh 1.mp4"));
    }

    @Test public void folderAndExtensionStay() throws Exception {
        assertEquals("Intro/c.mp4", MediaRename.typedName("Intro/b.mp4", "Intro/c.mp4"));
        assertEquals("Intro/c.mp4", MediaRename.typedName("Intro/b.mp4", "c"));
        MediaRename.rename(project.getPath(), "Intro/b.mp4", "Intro/c.mp4");
        assertTrue(has("Clips/Intro/c.mp4"));
    }
}
