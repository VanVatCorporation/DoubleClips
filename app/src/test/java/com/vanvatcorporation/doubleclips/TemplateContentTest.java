package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.List;

public class TemplateContentTest {
    private static TemplateContent.Sound song() {   // 60 s file; plays 10..14 and, later, 20..25
        return new TemplateContent.Sound(1, "song.mp3", 60, 10, 0, 9, new double[]{0, 10}, new double[]{4, 5});
    }
    private static String text(List<double[]> p) {
        StringBuilder b = new StringBuilder();
        for (double[] x : p) b.append(String.format(java.util.Locale.US, "%.2f+%.2f ", x[0], x[1]));
        return b.toString().trim();
    }

    @Test public void untouchedSoundPlaysWhatTheTemplatePlays() {
        TemplateContent.Sound s = song();
        assertFalse(s.isChanged());
        assertEquals(15, s.needed(), 1e-9);
        assertEquals("10.00+4.00", text(s.piecesOf(0)));
        assertEquals("20.00+5.00", text(s.piecesOf(1)));
    }
    @Test public void piecesOfOneSongKeepTheirPlacesInTheNewOne() {
        TemplateContent.Sound s = song();
        s.replace("/x.mp3", "x.mp3", 100);
        s.setWindow(30, 100);
        assertFalse(s.isShort());
        assertEquals("30.00+4.00", text(s.piecesOf(0)));
        assertEquals("40.00+5.00", text(s.piecesOf(1)));
    }
    @Test public void aShortSoundLoopsOrStops() {
        TemplateContent.Sound s = song();
        s.replace("/x.mp3", "x.mp3", 3);
        assertTrue(s.needsAnswer());
        s.fix = TemplateContent.SoundFix.LOOP;
        assertEquals("0.00+3.00 0.00+1.00", text(s.piecesOf(0)));
        assertEquals("1.00+2.00 0.00+3.00", text(s.piecesOf(1)));   // 10 s in = 1 s into the 4th round
        s.fix = TemplateContent.SoundFix.SILENCE;
        assertEquals("0.00+3.00", text(s.piecesOf(0)));
        assertEquals("", text(s.piecesOf(1)));
        s.setWindow(1, 3);
        assertTrue("another part asks again", s.needsAnswer());
        s.reset();
        assertFalse(s.isChanged());
    }
    @Test public void windowIsNeverEmptyOrOutside() {
        TemplateContent.Sound s = song();
        s.setWindow(59.9, 80);
        assertEquals(59.5, s.windowStart, 1e-9);
        assertEquals(60, s.windowEnd, 1e-9);
    }
    @Test public void textStyleNeedsTheAuthorsPermission() {
        TemplateContent.Text t = new TemplateContent.Text(1, 0, 1, "Hi", false, "#FFFFFF");
        t.color = "#FF0000";
        assertFalse(t.isChanged());
        t.text = "  ";
        assertTrue(t.isRemoved() && t.isChanged());
        t.reset();
        assertEquals("Hi", t.text);
    }
}
