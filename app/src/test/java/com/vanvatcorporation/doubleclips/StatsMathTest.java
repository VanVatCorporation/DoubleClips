package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.assertEquals;

import com.vanvatcorporation.doubleclips.helper.StatsMath;

import org.junit.Test;

/** Findings 6 and 7: the Statistics number format and the chart's touch-to-day mapping. */
public class StatsMathTest {

    @Test
    public void compactNumbers() {
        assertEquals("0", StatsMath.compact(0));
        assertEquals("950", StatsMath.compact(950));
        assertEquals("999", StatsMath.compact(999));
        assertEquals("1K", StatsMath.compact(1000));
        assertEquals("1.2K", StatsMath.compact(1234));
        assertEquals("999.9K", StatsMath.compact(999_949));
        assertEquals("3.4M", StatsMath.compact(3_400_000));
        assertEquals("1.5B", StatsMath.compact(1_500_000_000L));
    }

    @Test
    public void roundingUpMovesToTheNextUnit() {
        // the bug: these printed "1000K" / "1000M"
        assertEquals("1M", StatsMath.compact(999_950));
        assertEquals("1M", StatsMath.compact(999_999));
        assertEquals("1B", StatsMath.compact(999_960_000L));
    }

    @Test
    public void touchPicksTheDayUnderTheFinger() {
        // 90 bars on 900 px: 10 px per day
        assertEquals(0, StatsMath.dayIndex(0f, 900, 90));
        assertEquals(0, StatsMath.dayIndex(9.9f, 900, 90));
        assertEquals(1, StatsMath.dayIndex(10f, 900, 90));
        assertEquals(89, StatsMath.dayIndex(899f, 900, 90));
        // outside the chart (a finger that slid off) clamps to the first / last day
        assertEquals(0, StatsMath.dayIndex(-20f, 900, 90));
        assertEquals(89, StatsMath.dayIndex(950f, 900, 90));
        assertEquals(6, StatsMath.dayIndex(899f, 900, 7));
        assertEquals(0, StatsMath.dayIndex(10f, 0, 7));
        assertEquals(0, StatsMath.dayIndex(10f, 900, 0));
    }
}
