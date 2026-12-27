package com.vanvatcorporation.doubleclips.helper;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class AutoSaveTest {
    @Test public void secondsAreReadAndKeptInRange() {
        assertEquals(3f, AutoSave.parse("3"), 0);
        assertEquals(2.5f, AutoSave.parse(" 2,5 "), 0);
        assertEquals(1f, AutoSave.parse("0.2"), 0);
        assertEquals(600f, AutoSave.parse("99999"), 0);
        for (String bad : new String[]{"", "abc", "0", "-3", "NaN", "Infinity", null}) assertEquals(-1f, AutoSave.parse(bad), 0);
        assertEquals("3", AutoSave.format(3f));
        assertEquals("2.5", AutoSave.format(2.5f));
    }

    @Test public void onlyTheRestIsWaitedFor() {
        assertEquals(3000, AutoSave.left(10_000, 10_000, 3000));
        assertEquals(1000, AutoSave.left(12_000, 10_000, 3000));
        assertEquals(0, AutoSave.left(13_000, 10_000, 3000));
        assertEquals(0, AutoSave.left(90_000, 10_000, 3000));
    }
}
