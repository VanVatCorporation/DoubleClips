package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Every style file the app ships must load, start / end where its kind should, and have a file name of its own. */
public class BundledStylesTest {
    private static final File ROOT = new File("src/main/assets/animations");

    private static File[] files(String folder) {
        File[] files = new File(ROOT, folder).listFiles((dir, name) -> name.endsWith(".json"));
        assertNotNull(folder, files);
        Arrays.sort(files);
        assertTrue(folder + " is empty", files.length > 0);
        return files;
    }

    private static String read(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /** The in files first: an out file may be the mirror of one. */
    private static void loadAnimations() throws Exception {
        ClipAnimationLoader.clearForTests();
        for (File f : files("in")) ClipAnimationLoader.register(read(f), "in/" + f.getName(), true, ClipAnimation.Direction.IN);
        for (File f : files("out")) ClipAnimationLoader.register(read(f), "out/" + f.getName(), true, ClipAnimation.Direction.OUT);
        for (File f : files("loop")) ClipAnimationLoader.register(read(f), "loop/" + f.getName(), true, ClipAnimation.Direction.LOOP);
    }

    /** An animation must hand over to the resting picture without a jump. */
    @Test
    public void animationsMeetThePictureAtRest() throws Exception {
        loadAnimations();
        StringBuilder bad = new StringBuilder();
        for (ClipAnimation.Direction d : new ClipAnimation.Direction[]{ClipAnimation.Direction.IN, ClipAnimation.Direction.OUT}) {
            for (ClipAnimation a : ClipAnimationLoader.list(d)) {
                ClipAnimationFrame f = a.evaluate(d == ClipAnimation.Direction.IN ? 1f : 0f);
                if (Math.abs(f.opacity() - 1f) > 0.01f || Math.abs(f.scale() - 1f) > 0.01f || Math.abs(f.offsetX()) > 0.01f
                        || Math.abs(f.offsetY()) > 0.01f || Math.abs(f.brightness()) > 0.05f || f.blurWidthFraction() > 0.001f
                        || ShapeFx.isActive(f)) bad.append(d).append(' ').append(a.getId()).append("; ");
            }
        }
        assertEquals("", bad.toString());
    }

    /** A loop's last picture is its first one (a whole turn counts as none), or it would jump at every round. */
    @Test
    public void loopsEndAsTheyStart() throws Exception {
        loadAnimations();
        StringBuilder bad = new StringBuilder();
        for (ClipAnimation a : ClipAnimationLoader.list(ClipAnimation.Direction.LOOP)) {
            ClipAnimationFrame first = a.evaluate(0f), last = a.evaluate(1f);
            for (ClipAnimation.Channel c : ClipAnimation.Channel.values()) {
                float by = Math.abs(last.get(c) - first.get(c));
                boolean turns = c == ClipAnimation.Channel.HUE || c == ClipAnimation.Channel.ROTATION || c == ClipAnimation.Channel.TURN_X
                        || c == ClipAnimation.Channel.TURN_Y;
                if (turns) by = Math.min(by % 360f, 360f - by % 360f);
                if (c == ClipAnimation.Channel.WAVE_PHASE) by = Math.abs(by - Math.round(by));
                if (by > 0.002f) bad.append(a.getId()).append(' ').append(c.json).append("; ");
            }
        }
        assertEquals("", bad.toString());
    }

    private static TextMotion motion(float t, TextMotion.Slot in, TextMotion.Slot out, TextMotion.Slot loop, float clipInEnd, float clipOutStart) {
        return TextMotion.at(t, 10f, 4f, in, out, loop, clipInEnd, clipOutStart);
    }

    /** A 4 s clip from 10 s: In, then Loop, then Out, without a gap or a jump; the clip's own In / Out keeps the loop waiting. */
    @Test
    public void textMotionTakesTurns() throws Exception {
        effectsAndTextAnimationsLoad();
        TextMotion.Slot in = TextMotion.Slot.of("text-pop", 1f, 1f, ClipAnimation.Direction.IN);
        TextMotion.Slot out = TextMotion.Slot.of("text-pop", 1f, 1f, ClipAnimation.Direction.OUT);
        TextMotion.Slot loop = TextMotion.Slot.of("loop-swing", 1f, 1f, ClipAnimation.Direction.LOOP);
        assertNotNull(in); assertNotNull(out); assertNotNull(loop);
        org.junit.Assert.assertNull("it has no loop", TextMotion.Slot.of("text-pop", 1f, 1f, ClipAnimation.Direction.LOOP));
        org.junit.Assert.assertNull("not installed", TextMotion.Slot.of("nope", 1f, 1f, ClipAnimation.Direction.IN));

        assertEquals("CHARACTER", motion(10.5f, in, out, loop, 10f, 14f).unitMode());
        org.junit.Assert.assertNull(motion(12f, in, out, loop, 10f, 14f).unitMode());
        assertEquals("CHARACTER", motion(13.5f, in, out, loop, 10f, 14f).unitMode());
        // the first letter is done and the last one has not started halfway through the In
        assertEquals(1f, motion(10.5f, in, out, loop, 10f, 14f).unit(0f).scale(), 0.001f);
        assertTrue(motion(10.2f, in, out, loop, 10f, 14f).unit(1f).opacity() < 0.01f);
        // the loop starts from rest after the In, and is at rest again when the Out takes over
        assertEquals(0f, motion(11.001f, in, out, loop, 10f, 14f).whole().rotationDegrees(), 0.2f);
        assertEquals(0f, motion(12.999f, in, out, loop, 10f, 14f).whole().rotationDegrees(), 0.2f);
        assertTrue(Math.abs(motion(12.25f, in, out, loop, 10f, 14f).whole().rotationDegrees()) > 5f);
        // alone it fills the clip; next to a clip In / Out it waits for them
        assertNotNull(motion(10f, null, null, loop, 10f, 14f));
        org.junit.Assert.assertNull(motion(10.4f, null, null, loop, 10.5f, 13.5f));
        assertNotNull(motion(10.6f, null, null, loop, 10.5f, 13.5f));
        org.junit.Assert.assertNull(motion(13.6f, null, null, loop, 10.5f, 13.5f));
        // nothing at all
        org.junit.Assert.assertNull(motion(12f, in, out, null, 10f, 14f));
        // an In and an Out longer than the clip share it
        TextMotion.Slot longIn = TextMotion.Slot.of("text-pop", 6f, 1f, ClipAnimation.Direction.IN), longOut = TextMotion.Slot.of("text-pop", 2f, 1f, ClipAnimation.Direction.OUT);
        assertTrue(motion(12.9f, longIn, longOut, loop, 10f, 14f) != null && motion(13.1f, longIn, longOut, loop, 10f, 14f) != null);
    }

    @Test
    public void effectsAndTextAnimationsLoad() throws Exception {
        loadAnimations();
        for (File f : files("effects")) EffectStyleLoader.register(read(f), "effects/" + f.getName());
        for (File f : files("text")) SharedPackage.registerBuiltInText(read(f), "text/" + f.getName());
        assertEquals(files("text").length, SharedPackage.textAnimations().size());
        for (SharedPackage.TextAnimation t : SharedPackage.textAnimations()) {
            if (t.inId != null) assertNotNull(t.id, ClipAnimationLoader.get(t.inId));
            if (t.outId != null) assertNotNull(t.id, ClipAnimationLoader.get(t.outId));
            if (t.loopId != null) assertNotNull(t.id, t.part(ClipAnimation.Direction.LOOP));
            assertTrue(t.id + " does nothing", t.inId != null || t.outId != null || t.loopId != null);
        }
    }

    /** Xcode puts every resource in one folder, so two files of the same name would collide there. */
    @Test
    public void fileNamesAreUniqueAcrossFolders() {
        Set<String> seen = new HashSet<>();
        for (String folder : new String[]{"in", "out", "loop", "effects", "transitions", "text"}) {
            for (File f : files(folder)) assertTrue(folder + "/" + f.getName(), seen.add(f.getName().toLowerCase(java.util.Locale.ROOT)));
        }
    }
}
