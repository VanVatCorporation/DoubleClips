package com.vanvatcorporation.doubleclips;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the "Use template" screen holds: one {@link Slot} per replaceable clip of the template timeline, the user's media
 * in them, and the TILES the screen shows (an {@link Entry} is one tile). Pure Java (no Android types) so it can be tested
 * on the JVM; the rules are the same as iOS's TemplateExportView / TemplateClipSlot.
 * <p>
 * GROUPS: clips that share one source (the pieces of a split video, one photo used several times) carry a group id in the
 * template ({@code Clip.templateGroup}: "g1", "g2", ... in order of first appearance; only groups of 2+). The screen has
 * two stages: the GROUP stage (one tile per group + one per ungrouped clip: one pick fills every member) and the CLIP stage
 * (one tile per clip: a member picked on its own is DETACHED, so a later group pick leaves it alone). Groups only ever
 * affect this screen: the renderer sees plain filled slots.
 */
public final class TemplateSlotModel {

    public enum Kind { EMPTY, VIDEO, IMAGE }

    /** A media file the user picked, already copied and probed by the screen. */
    public static final class Picked {
        public final Kind kind;
        public final String path;
        public final String fileName;
        public final String typeDescription;
        /** Seconds; 0 for an image. */
        public final double duration;

        public Picked(Kind kind, String path, String fileName, String typeDescription, double duration) {
            this.kind = kind;
            this.path = path;
            this.fileName = fileName;
            this.typeDescription = typeDescription;
            this.duration = duration;
        }
    }

    /** What a video that is shorter than the template's clip does for the rest of the clip's time. */
    public enum ShortFix { LOOP, FREEZE, STRETCH }

    public static final class Slot {
        /** 1-based, the template's own numbering (time order). */
        public final int number;
        /** How long the template keeps this clip on screen (seconds). */
        public final double targetDuration;
        /** Seconds of footage that takes at the clip's speed (2x: twice {@link #targetDuration}). */
        public final double sourceLength;
        public final boolean isImage;
        /** Null = not in a group. */
        public final String group;
        /** The template clip's own start inside its source: where a grouped clip starts by default. */
        public final double sourceTrim;

        public Kind kind = Kind.EMPTY;
        public String path = "";
        public String fileName = "";
        public String typeDescription = "";
        public double mediaDuration;
        public double startTrim;
        public double endTrim;
        /** Picked on its own in the clip stage: a group pick leaves it alone. */
        public boolean detached;
        /** The person's answer to "this video is shorter than the clip"; null = not asked yet (the clip just ends early). */
        public ShortFix shortFix;

        /** A clip at normal speed. */
        public Slot(int number, double targetDuration, boolean isImage, String group, double sourceTrim) {
            this(number, targetDuration, targetDuration, isImage, group, sourceTrim);
        }

        public Slot(int number, double targetDuration, double sourceLength, boolean isImage, String group, double sourceTrim) {
            this.sourceLength = sourceLength;
            this.number = number;
            this.targetDuration = targetDuration;
            this.isImage = isImage;
            this.group = group == null || group.isEmpty() ? null : group;
            this.sourceTrim = Math.max(0, sourceTrim);
        }

        public boolean isFilled() { return kind != Kind.EMPTY; }

        /** A video that ends before the template's clip does. */
        public boolean endsEarly() {
            return kind == Kind.VIDEO && targetDuration > 0 && usedLength() < sourceLength - 0.05;
        }

        /** Too short and no answer yet. */
        public boolean needsShortChoice() { return endsEarly() && shortFix == null; }

        /** Seconds of the media this clip will use (the trim for a video, the slot's length for a photo). */
        public double usedLength() {
            if (kind == Kind.VIDEO) return Math.max(0, endTrim - startTrim);
            return targetDuration;
        }
    }

    /** One tile: a group (2+ members) or a single clip. */
    public static final class Entry {
        public final String groupId;                 // null for a single clip
        public final List<Integer> members;          // indices into the slot list, in order
        Entry(String groupId, List<Integer> members) { this.groupId = groupId; this.members = members; }
        public boolean isGroup() { return groupId != null && members.size() > 1; }
        public int first() { return members.get(0); }
    }

    public final List<Slot> slots = new ArrayList<>();

    public TemplateSlotModel() { }

    public TemplateSlotModel(List<Slot> initial) { slots.addAll(initial); }

    public boolean hasGroups() {
        for (Slot s : slots) if (s.group != null) return true;
        return false;
    }

    /** The tiles of a stage. In the clip stage (or a template without groups) every clip is its own tile. */
    public List<Entry> entries(boolean groupStage) {
        List<Entry> out = new ArrayList<>();
        if (!groupStage) {
            for (int i = 0; i < slots.size(); i++) {
                List<Integer> one = new ArrayList<>();
                one.add(i);
                out.add(new Entry(slots.get(i).group, one));
            }
            return out;
        }
        Map<String, List<Integer>> byGroup = new LinkedHashMap<>();
        for (int i = 0; i < slots.size(); i++) {
            String g = slots.get(i).group;
            if (g != null) byGroup.computeIfAbsent(g, k -> new ArrayList<>()).add(i);
        }
        java.util.Set<String> emitted = new java.util.HashSet<>();
        for (int i = 0; i < slots.size(); i++) {
            String g = slots.get(i).group;
            List<Integer> members = g == null ? null : byGroup.get(g);
            if (g == null || members.size() < 2) {          // a group of one is just a clip
                List<Integer> one = new ArrayList<>();
                one.add(i);
                out.add(new Entry(null, one));
            } else if (emitted.add(g)) {
                out.add(new Entry(g, members));
            }
        }
        return out;
    }

    /** 0-based colour number of a group (order of first appearance among the groups of 2+), -1 for a clip with no group. */
    public int colorIndex(String groupId) {
        if (groupId == null) return -1;
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Slot s : slots) if (s.group != null) counts.merge(s.group, 1, Integer::sum);
        int n = 0;
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (e.getValue() < 2) continue;
            if (e.getKey().equals(groupId)) return n;
            n++;
        }
        return -1;
    }

    public boolean allFilled() {
        if (slots.isEmpty()) return false;
        for (Slot s : slots) if (!s.isFilled()) return false;
        return true;
    }

    public boolean entryFilled(Entry e) {
        for (int i : e.members) if (!slots.get(i).isFilled()) return false;
        return true;
    }

    /**
     * Which clips a pick on this tile fills in the GROUP stage: the members that are not detached. When every member is
     * detached the pick takes them all back (otherwise the tile could never be filled again).
     */
    public List<Integer> groupTargets(Entry e) {
        List<Integer> out = new ArrayList<>();
        boolean allDetached = true;
        for (int i : e.members) if (!slots.get(i).detached) { allDetached = false; break; }
        if (allDetached) for (int i : e.members) slots.get(i).detached = false;
        for (int i : e.members) if (!slots.get(i).detached) out.add(i);
        return out;
    }

    /** Puts a picked file in ONE clip. {@code detach}: it was picked on its own in the clip stage (only matters for a grouped clip). */
    public void setMedia(int index, Picked p, boolean detach) {
        Slot s = slots.get(index);
        s.kind = p.kind;
        s.path = p.path;
        s.fileName = p.fileName;
        s.typeDescription = p.typeDescription;
        s.mediaDuration = p.duration;
        s.detached = detach && s.group != null;
        s.shortFix = null;
        applyDefaultTrim(s);
    }

    /**
     * Fills a tile with a picked file. In the group stage a group tile fills all its non-detached members (each with its own
     * default start); anywhere else the single clip is filled, and detached when it belongs to a group.
     */
    public void fillEntry(Entry e, Picked p, boolean groupStage) {
        if (groupStage && e.isGroup()) {
            for (int i : groupTargets(e)) setMedia(i, p, false);
        } else {
            for (int i : e.members) setMedia(i, p, !groupStage);
        }
    }

    /** The default trim of a freshly filled clip: a video ends early when short; a grouped clip starts at its own template trim. */
    public static void applyDefaultTrim(Slot s) {
        if (s.kind == Kind.VIDEO) {
            double total = Math.max(0.05, s.mediaDuration);
            double length = Math.min(s.sourceLength, total);
            double start = 0;
            if (s.group != null) start = Math.min(s.sourceTrim, Math.max(0, total - length));   // clamped to what the media allows
            s.startTrim = start;
            s.endTrim = start + Math.min(length, total - start);
        } else {
            s.startTrim = 0;
            s.endTrim = s.targetDuration;
        }
    }

    public void setTrim(int index, double start, double end) {
        Slot s = slots.get(index);
        if (s.kind != Kind.VIDEO) return;
        double total = Math.max(0.05, s.mediaDuration);
        double a = Math.max(0, Math.min(start, total - 0.05));
        double b = Math.max(a + 0.05, Math.min(end, total));
        s.startTrim = a;
        s.endTrim = b;
    }

    public void clear(int index) {
        Slot s = slots.get(index);
        s.kind = Kind.EMPTY;
        s.path = "";
        s.fileName = "";
        s.typeDescription = "";
        s.mediaDuration = 0;
        s.startTrim = 0;
        s.endTrim = 0;
        s.detached = false;
        s.shortFix = null;
    }

    /** Indices of the filled videos that are shorter than their clip and have no answer yet. */
    public List<Integer> shortWithoutChoice() {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < slots.size(); i++) if (slots.get(i).needsShortChoice()) out.add(i);
        return out;
    }

    public void clearEntry(Entry e) {
        for (int i : e.members) clear(i);
    }
}
