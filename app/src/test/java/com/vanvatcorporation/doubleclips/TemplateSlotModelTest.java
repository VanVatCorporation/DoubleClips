package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.vanvatcorporation.doubleclips.TemplateSlotModel.Entry;
import com.vanvatcorporation.doubleclips.TemplateSlotModel.Kind;
import com.vanvatcorporation.doubleclips.TemplateSlotModel.Picked;
import com.vanvatcorporation.doubleclips.TemplateSlotModel.Slot;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class TemplateSlotModelTest {

    private static Picked video(String name, double seconds) {
        return new Picked(Kind.VIDEO, "/tmp/" + name, name, "video", seconds);
    }

    private static Picked photo(String name) {
        return new Picked(Kind.IMAGE, "/tmp/" + name, name, "photo", 0);
    }

    /** 1: g1 (trim 0), 2: alone, 3: g1 (trim 4), 4: g2 (trim 0), 5: g2 (trim 3), 6: a group of one ("g3"). */
    private static TemplateSlotModel sample() {
        return new TemplateSlotModel(Arrays.asList(
                new Slot(1, 2, false, "g1", 0),
                new Slot(2, 1.5, true, null, 0),
                new Slot(3, 2, false, "g1", 4),
                new Slot(4, 1, false, "g2", 0),
                new Slot(5, 1, false, "g2", 3),
                new Slot(6, 1, false, "g3", 0)));
    }

    @Test public void groupStageHasOneTilePerGroupAndPerLooseClip() {
        List<Entry> e = sample().entries(true);
        assertEquals(4, e.size());                                  // g1, #2, g2, #6 (a group of one is just a clip)
        assertTrue(e.get(0).isGroup());
        assertEquals(Arrays.asList(0, 2), e.get(0).members);
        assertFalse(e.get(1).isGroup());
        assertEquals(Arrays.asList(3, 4), e.get(2).members);
        assertFalse(e.get(3).isGroup());
    }

    @Test public void clipStageHasOneTilePerClip() {
        assertEquals(6, sample().entries(false).size());
    }

    @Test public void colourNumbersSkipGroupsOfOne() {
        TemplateSlotModel m = sample();
        assertEquals(0, m.colorIndex("g1"));
        assertEquals(1, m.colorIndex("g2"));
        assertEquals(-1, m.colorIndex("g3"));
        assertEquals(-1, m.colorIndex(null));
    }

    @Test public void aGroupPickFillsEveryMemberWithItsOwnDefaultStart() {
        TemplateSlotModel m = sample();
        Entry g1 = m.entries(true).get(0);
        m.fillEntry(g1, video("a.mp4", 10), true);
        assertEquals(Kind.VIDEO, m.slots.get(0).kind);
        assertEquals(Kind.VIDEO, m.slots.get(2).kind);
        assertEquals(0, m.slots.get(0).startTrim, 1e-9);            // the template clip's own trim
        assertEquals(4, m.slots.get(2).startTrim, 1e-9);
        assertEquals(6, m.slots.get(2).endTrim, 1e-9);              // 2 s long
        assertFalse(m.slots.get(0).detached);
    }

    @Test public void theDefaultStartIsClampedToWhatTheMediaAllows() {
        TemplateSlotModel m = sample();
        m.fillEntry(m.entries(true).get(0), video("short.mp4", 5), true);   // clip 3 wants to start at 4 s, 2 s long
        assertEquals(3, m.slots.get(2).startTrim, 1e-9);                    // latest start that still leaves 2 s
        assertEquals(5, m.slots.get(2).endTrim, 1e-9);
    }

    @Test public void aShortVideoEndsEarlyAndAPhotoLastsTheSlot() {
        TemplateSlotModel m = sample();
        m.setMedia(0, video("tiny.mp4", 0.8), false);
        assertEquals(0.8, m.slots.get(0).endTrim, 1e-9);
        m.setMedia(1, photo("p.jpg"), false);
        assertEquals(1.5, m.slots.get(1).endTrim, 1e-9);
        assertEquals(1.5, m.slots.get(1).usedLength(), 1e-9);
    }

    @Test public void aClipPickedOnItsOwnIsDetachedAndAGroupPickLeavesItAlone() {
        TemplateSlotModel m = sample();
        Entry g1 = m.entries(true).get(0);
        m.fillEntry(g1, video("a.mp4", 10), true);
        m.fillEntry(m.entries(false).get(2), video("mine.mp4", 10), false);   // clip 3 alone, clip stage
        assertTrue(m.slots.get(2).detached);
        m.fillEntry(g1, video("b.mp4", 10), true);
        assertEquals("b.mp4", m.slots.get(0).fileName);
        assertEquals("mine.mp4", m.slots.get(2).fileName);
    }

    @Test public void whenEveryMemberIsDetachedAGroupPickTakesThemAllBack() {
        TemplateSlotModel m = sample();
        Entry g1 = m.entries(true).get(0);
        m.fillEntry(m.entries(false).get(0), video("x.mp4", 10), false);
        m.fillEntry(m.entries(false).get(2), video("y.mp4", 10), false);
        assertTrue(m.slots.get(0).detached && m.slots.get(2).detached);
        m.fillEntry(g1, video("all.mp4", 10), true);
        assertEquals("all.mp4", m.slots.get(0).fileName);
        assertEquals("all.mp4", m.slots.get(2).fileName);
        assertFalse(m.slots.get(0).detached || m.slots.get(2).detached);
    }

    @Test public void anUngroupedClipIsNeverDetached() {
        TemplateSlotModel m = sample();
        m.fillEntry(m.entries(false).get(1), photo("p.jpg"), false);
        assertFalse(m.slots.get(1).detached);
    }

    @Test public void trimIsKeptInsideTheMedia() {
        TemplateSlotModel m = sample();
        m.setMedia(0, video("a.mp4", 10), false);
        m.setTrim(0, 3, 99);
        assertEquals(3, m.slots.get(0).startTrim, 1e-9);
        assertEquals(10, m.slots.get(0).endTrim, 1e-9);
        m.setTrim(0, 12, 13);
        assertEquals(9.95, m.slots.get(0).startTrim, 1e-9);
    }

    @Test public void clearingAndAllFilled() {
        TemplateSlotModel m = sample();
        assertFalse(m.allFilled());
        for (int i = 0; i < 6; i++) m.setMedia(i, video("v" + i + ".mp4", 10), false);
        assertTrue(m.allFilled());
        m.clearEntry(m.entries(true).get(0));
        assertFalse(m.slots.get(0).isFilled());
        assertFalse(m.slots.get(2).isFilled());
        assertFalse(m.allFilled());
    }
}
