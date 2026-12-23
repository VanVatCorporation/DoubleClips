package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.*;

import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType;
import com.vanvatcorporation.doubleclips.activities.editing.ClipEditSpecificAreaScreen.KeyMode;
import com.vanvatcorporation.doubleclips.activities.editing.PanelClips;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Editing several clips at once: which clips a panel's change reaches, and that it is one undo step. */
public class PanelClipsTest {

    private static final class Editor implements PanelClips.Editor {
        Clip one;
        List<Clip> several = new ArrayList<>();
        int steps;
        @Override public Clip one() { return one; }
        @Override public List<Clip> several() { return several; }
        @Override public void asOneStep(Runnable edits) { steps++; edits.run(); }
    }

    private static Clip clip(String name, ClipType type, float start) { return new Clip(name, start, 2f, 0, type, false, 0, 0); }

    private final Clip a = clip("a", ClipType.VIDEO, 0), b = clip("b", ClipType.VIDEO, 1), text = clip("t", ClipType.TEXT, 0), c = clip("c", ClipType.VIDEO, 5);
    private final Editor editor = new Editor();
    private final PanelClips clips = new PanelClips(editor, x -> x.type == ClipType.VIDEO, x -> x.fontSize == 99);

    private List<Clip> reached(Runnable run, List<Clip> into) { run.run(); return into; }

    @Test public void oneClipIsEditedByItself() {
        editor.one = a;
        List<Clip> got = new ArrayList<>();
        clips.each(() -> got.add(clips.shown()));
        assertEquals(Collections.singletonList(a), got);
        assertEquals("no extra step is made", 0, editor.steps);
    }

    @Test public void severalAreOneStepTheShownFirst() {
        b.fontSize = 99; // the one that uses the feature is shown
        editor.several = Arrays.asList(text, a, b, c);
        assertSame(b, clips.shown());
        List<Clip> got = new ArrayList<>();
        clips.each(() -> { assertTrue(clips.busy()); got.add(clips.shown()); });
        assertEquals(Arrays.asList(b, a, c), got);
        assertEquals(1, editor.steps);
        assertFalse(clips.busy());
        assertSame(b, clips.shown());
    }

    @Test public void theShownClipStaysWhileSelected() {
        editor.several = Arrays.asList(a, b);
        assertSame(a, clips.shown());
        b.fontSize = 99;
        assertSame(a, clips.shown());
        editor.several = Arrays.asList(b, c);
        assertSame(b, clips.shown());
    }

    @Test public void unsuitedClipsOnlyShowWhy() {
        editor.several = Collections.singletonList(text);
        assertSame(text, clips.shown());
        assertTrue(clips.all().isEmpty());
        assertFalse(clips.several());
    }

    @Test public void aFailedEditDoesNotKeepThePanelBusy() {
        editor.several = Arrays.asList(a, b);
        try { clips.each(() -> { throw new IllegalStateException(); }); fail(); } catch (IllegalStateException expected) { }
        assertFalse(clips.busy());
    }

    @Test public void aDiamondWorksOnTheClipsUnderThePlayhead() {
        editor.several = Arrays.asList(a, b, c);
        Set<Clip> keyed = new HashSet<>(Collections.singletonList(a));
        java.util.function.Predicate<Clip> inside = x -> 1.5f >= x.startTime && 1.5f <= x.startTime + x.duration;
        Runnable toggle = () -> { if (!keyed.remove(clips.shown())) keyed.add(clips.shown()); };
        clips.toggleKeys(inside, keyed::contains, toggle);
        assertEquals("the clip without a key gets one, the other keeps its own", new HashSet<>(Arrays.asList(a, b)), keyed);
        assertEquals(KeyMode.ON_KEY, clips.keyMode(inside, x -> keyed.contains(x) ? KeyMode.ON_KEY : KeyMode.OFF));
        clips.toggleKeys(inside, keyed::contains, toggle);
        assertTrue("all had one: taken off", keyed.isEmpty());
        assertEquals(KeyMode.OFF, clips.keyMode(inside, x -> KeyMode.OFF));
        keyed.add(a);
        assertEquals(KeyMode.ANIMATED, clips.keyMode(inside, x -> keyed.contains(x) ? KeyMode.ON_KEY : KeyMode.OFF));
    }

    @Test public void differingNumbersAreNotANumber() {
        editor.several = Arrays.asList(a, b);
        a.fontSize = 10; b.fontSize = 10.0001f;
        assertEquals(10f, clips.number(x -> x.fontSize), 0.01f);
        b.fontSize = 12;
        assertTrue(Float.isNaN(clips.number(x -> x.fontSize)));
        assertFalse("a clip without the value takes no part", clips.mixed(x -> x == a ? null : x.fontSize));
    }
}
