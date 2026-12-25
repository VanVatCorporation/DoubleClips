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
                if (a.spansClip()) continue; // a combo ends with the clip, with an exit of its own: nothing at rest follows it
                ClipAnimationFrame f = a.evaluate(d == ClipAnimation.Direction.IN ? 1f : 0f);
                if (Math.abs(f.opacity() - 1f) > 0.01f || Math.abs(f.scale() - 1f) > 0.01f || Math.abs(f.offsetX()) > 0.01f
                        || Math.abs(f.offsetY()) > 0.01f || Math.abs(f.brightness()) > 0.05f || f.blurWidthFraction() > 0.001f
                        || ShapeFx.isActive(f)) bad.append(d).append(' ').append(a.getId()).append("; ");
            }
        }
        assertEquals("", bad.toString());
    }

    /** A combo plays over the whole clip, entrance and exit included: in between, the picture has to be there. */
    @Test
    public void combosShowThePicture() throws Exception {
        loadAnimations();
        StringBuilder bad = new StringBuilder();
        int combos = 0;
        for (ClipAnimation a : ClipAnimationLoader.list(ClipAnimation.Direction.IN)) {
            if (!a.spansClip()) continue;
            combos++;
            if (a.evaluate(0.5f).opacity() < 0.99f) bad.append(a.getId()).append("; ");
        }
        assertTrue("no combos", combos > 0);
        assertEquals("", bad.toString());
    }

    /** The strip of colour is past the edge of the picture, also of a square one (a short word): where it is doesn't show. Same maths as ShapeFx. */
    private static boolean stripIsOutside(ClipAnimationFrame f) {
        if (f.get(ClipAnimation.Channel.FOCUS_SHAPE) < 1.5f) return false;
        double angle = Math.toRadians(f.get(ClipAnimation.Channel.REVEAL_ANGLE));
        double nearest = (2 * Math.abs(f.get(ClipAnimation.Channel.FOCUS_X)) - 1) * Math.abs(Math.cos(angle)) - Math.abs(Math.sin(angle));
        return nearest >= f.get(ClipAnimation.Channel.FOCUS_SIZE) + f.get(ClipAnimation.Channel.FOCUS_SOFT);
    }

    /** Only the swarm runs on fx.time: it is the same again after every whole turn (flames, smoke and confetti are not). */
    private static boolean onlySwarmMoves(ClipAnimationFrame f) {
        return f.get(ClipAnimation.Channel.SWARM) > 0 && f.get(ClipAnimation.Channel.FLAME) == 0 && f.get(ClipAnimation.Channel.SMOKE) == 0
                && f.get(ClipAnimation.Channel.CONFETTI) == 0;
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
                        || c == ClipAnimation.Channel.TURN_Y || c == ClipAnimation.Channel.BOX_TURN_X || c == ClipAnimation.Channel.BOX_TURN_Y
                        || c == ClipAnimation.Channel.BOX_TURN_Z;
                if (turns) by = Math.min(by % 360f, 360f - by % 360f);
                if (c == ClipAnimation.Channel.WAVE_PHASE || c == ClipAnimation.Channel.FX_TIME && onlySwarmMoves(first) && onlySwarmMoves(last))
                    by = Math.abs(by - Math.round(by));
                if (c == ClipAnimation.Channel.FOCUS_X && stripIsOutside(first) && stripIsOutside(last)) continue;
                if (by > 0.002f) bad.append(a.getId()).append(' ').append(c.json).append("; ");
            }
        }
        assertEquals("", bad.toString());
    }

    private static boolean atRest(ClipAnimationFrame f) {
        for (ClipAnimation.Channel c : ClipAnimation.Channel.values()) {
            if (c.modifier || c == ClipAnimation.Channel.BLUR_ANGLE || c == ClipAnimation.Channel.SQUEEZE_ANCHOR
                    || c == ClipAnimation.Channel.EDGE_FILL) continue; // settings: nothing to see while the amounts are neutral
            float by = Math.abs(f.get(c) - (float) c.neutral);
            if (c == ClipAnimation.Channel.PAN_TURN || c == ClipAnimation.Channel.ROTATION) by = Math.min(by % 360f, 360f - by % 360f);
            if (by > 0.01f) return false;
        }
        return true;
    }

    /** A transition starts from A as it is and ends on B as it is, or the cut to the clip before / after it jumps. */
    @Test
    public void transitionsStartOnAAndEndOnB() throws Exception {
        StringBuilder bad = new StringBuilder();
        for (File f : files("transitions")) {
            TransitionStyle s = TransitionStyleLoader.parse(read(f), f.getName());
            assertEquals(f.getName(), s.getId() + ".json");
            if (s.usesMask()) continue; // what shows there is up to the mask
            if (s.getId().equals("glitchblur")) continue; // read off CapCut frame by frame: it opens with a dark hit on purpose
            if (!atRest(s.getFrom().evaluate(0f))) bad.append(s.getId()).append(" from; ");
            if (!atRest(s.getTo().evaluate(1f))) bad.append(s.getId()).append(" to; ");
        }
        assertEquals("", bad.toString());
    }

    /** "top" picks the picture that lies on top, and only means something where both are layers. */
    @Test
    public void topIsForLayersOnly() throws Exception {
        String sides = "\"from\":{\"channels\":{\"opacity\":{\"kind\":\"constant\",\"value\":1}}},\"to\":{\"channels\":{\"opacity\":{\"kind\":\"constant\",\"value\":1}}}}";
        assertTrue(TransitionStyleLoader.parse("{\"schema\":1,\"id\":\"x\",\"mode\":\"layers\",\"top\":\"from\"," + sides, "").isFromOnTop());
        assertTrue(!TransitionStyleLoader.parse("{\"schema\":1,\"id\":\"x\",\"mode\":\"layers\"," + sides, "").isFromOnTop());
        for (String head : new String[]{"\"top\":\"from\"", "\"mode\":\"layers\",\"top\":\"a\""}) {
            try {
                TransitionStyleLoader.parse("{\"schema\":1,\"id\":\"x\"," + head + "," + sides, "");
                org.junit.Assert.fail(head + " must be refused");
            } catch (ClipAnimationLoader.FormatException expected) { /* as it should */ }
        }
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
