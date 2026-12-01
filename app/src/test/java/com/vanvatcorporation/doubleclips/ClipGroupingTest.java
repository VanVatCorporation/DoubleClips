package com.vanvatcorporation.doubleclips;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The Clips Grouping rules (same checks as Desktop's ClipGroupingSelfTest). Pure Java: runs on the JVM. */
public class ClipGroupingTest {
    private static final class C {
        String id;
        final String name;
        C(String name, String id) { this.name = name; this.id = id; }
        @Override public String toString() { return name; }
    }

    private final C a = new C("a", "g1"), b = new C("b", "g1"), c = new C("c", "g2"), d = new C("d", null), e = new C("e", "");
    private final List<C> all = Arrays.asList(a, b, c, d, e);

    @Test
    public void aGroupNeedsTwoMembers() {
        Map<String, Integer> counts = ClipGrouping.counts(all, x -> x.id);
        assertEquals(2, (int) counts.get("g1"));
        assertEquals(1, (int) counts.get("g2"));
        assertTrue(ClipGrouping.isGrouped(a, counts, x -> x.id));
        assertFalse(ClipGrouping.isGrouped(c, counts, x -> x.id));
        assertFalse(ClipGrouping.isGrouped(d, counts, x -> x.id));
        assertFalse(ClipGrouping.isGrouped(e, counts, x -> x.id));
        assertEquals(Arrays.asList(a, b), ClipGrouping.membersOf(a, all, x -> x.id));
        assertEquals(Arrays.asList(c), ClipGrouping.membersOf(c, all, x -> x.id));
    }

    @Test
    public void pickingOneMemberPicksTheGroup() {
        Set<C> ex = ClipGrouping.expand(Arrays.asList(b, d), all, x -> x.id);
        assertEquals(Arrays.asList(b, d, a), new ArrayList<>(ex));
        assertEquals(Arrays.asList(c), new ArrayList<>(ClipGrouping.expand(Arrays.asList(c), all, x -> x.id)));
    }

    @Test
    public void groupAndUngroupPlans() {
        assertTrue(ClipGrouping.planGroup(Arrays.asList(a)).isEmpty());
        Map<C, String> g = ClipGrouping.planGroup(Arrays.asList(c, d, e));
        assertEquals(3, g.size());
        assertEquals(1, g.values().stream().distinct().count());
        assertTrue(g.get(c).startsWith("g-"));
        Map<C, String> u = ClipGrouping.planUngroup(Arrays.asList(a, b, c, d), all, x -> x.id);
        assertEquals(2, u.size());
        assertNull(u.get(a));
    }

    @Test
    public void copiesNeverJoinTheirOriginals() {
        C a2 = new C("a2", "g1"), b2 = new C("b2", "g1"), c2 = new C("c2", "g2"), x2 = new C("x2", "g3"), y2 = new C("y2", "g3");
        ClipGrouping.remapForCopy(Arrays.asList(a2, b2, c2, x2, y2), x -> x.id, (x, id) -> x.id = id);
        assertEquals(a2.id, b2.id);
        assertNotEquals("g1", a2.id);
        assertEquals(x2.id, y2.id);
        assertNotEquals(a2.id, x2.id);
        assertNull(c2.id);
        assertEquals("g1", a.id);
    }

    @Test
    public void rightHalvesAfterAMultiSplit() {
        C r1 = new C("r1", "g1"), r2 = new C("r2", "g1");
        ClipGrouping.separateRightHalves(Arrays.asList(r1, r2), x -> x.id, (x, id) -> x.id = id);
        assertEquals(r1.id, r2.id);
        assertNotEquals("g1", r1.id);
        C s1 = new C("s1", "g1");
        ClipGrouping.separateRightHalves(Arrays.asList(s1), x -> x.id, (x, id) -> x.id = id);
        assertEquals("g1", s1.id);
    }
}
