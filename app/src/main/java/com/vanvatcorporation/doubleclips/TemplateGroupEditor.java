package com.vanvatcorporation.doubleclips;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The "Custom group" screen's rules (iOS: CustomGroupModel): the author selects clips of the template and puts them in groups by
 * hand. The automatic grouping is a guess: two clips can be the same shot cut from different files, and one file can be used for
 * clips that should be filled apart. A clip is in one group at most, and a group needs two clips: when a change leaves one alone
 * in its group, that group is gone.
 * Plain Java, the SAME FILE in the Android and the desktop app.
 */
public final class TemplateGroupEditor {

    public static final class Group {
        public final String label;
        /** Indices of its clips, in slot order. */
        public final List<Integer> members;
        /** By first appearance: the numbering "Use template" gives its dots. */
        public final int colorIndex;

        Group(String label, List<Integer> members, int colorIndex) {
            this.label = label;
            this.members = members;
            this.colorIndex = colorIndex;
        }
    }

    private final String[] automatic;
    private String[] labels;
    private final Set<Integer> selection = new TreeSet<>();
    private int made = 0;

    /** @param initial the grouping made on an earlier visit; null = the automatic one */
    public TemplateGroupEditor(List<TemplateGrouping.Item> items, String[] initial) {
        automatic = TemplateGrouping.automatic(items);
        labels = initial != null && initial.length == automatic.length ? TemplateGrouping.dropSingles(initial) : automatic.clone();
        for (String l : labels) {                               // a new group must not get an earlier visit's label
            if (l != null && l.startsWith("custom-")) made = Math.max(made, Integer.parseInt(l.substring(7)));
        }
    }

    /** A label per clip, null = alone: what {@link TemplateGrouping#apply} takes. */
    public String[] labels() { return labels.clone(); }

    /** The same clips are together as in the automatic grouping (whatever the labels are called). */
    public boolean isAutomatic() {
        return Arrays.equals(TemplateGrouping.ids(labels), TemplateGrouping.ids(automatic));
    }

    public List<Group> groups() {
        Map<String, List<Integer>> members = new LinkedHashMap<>();
        for (int i = 0; i < labels.length; i++) if (labels[i] != null) members.computeIfAbsent(labels[i], k -> new ArrayList<>()).add(i);
        List<Group> out = new ArrayList<>();
        for (Map.Entry<String, List<Integer>> e : members.entrySet()) out.add(new Group(e.getKey(), e.getValue(), out.size()));
        return out;
    }

    /** The colour number of a clip's group, -1 when it stands alone. */
    public int colorIndexOf(int clip) {
        for (Group g : groups()) if (g.members.contains(clip)) return g.colorIndex;
        return -1;
    }

    // ---- selection -----------------------------------------------------------------------------------

    public boolean isSelected(int clip) { return selection.contains(clip); }
    public int selectedCount() { return selection.size(); }
    public void toggle(int clip) { if (!selection.remove(clip)) selection.add(clip); }
    public void clearSelection() { selection.clear(); }

    /** Selects the clips of a group, to take them apart or add to them. */
    public void select(Group group) {
        selection.clear();
        selection.addAll(group.members);
    }

    // ---- actions (each ends the selection) -----------------------------------------------------------

    public boolean canGroup() { return selection.size() > 1; }
    public boolean canAddToGroup() { return !selection.isEmpty() && !groups().isEmpty(); }
    public boolean canUngroup() {
        for (int i : selection) if (labels[i] != null) return true;
        return false;
    }

    /** Puts the selected clips in one new group; a clip leaves the group it was in. */
    public void group() { if (canGroup()) set(selection, "custom-" + ++made); }

    public void addTo(Group group) { if (!selection.isEmpty()) set(selection, group.label); }

    public void ungroup() { set(selection, null); }

    /** Back to what the automatic grouping made. */
    public void reset() {
        labels = automatic.clone();
        selection.clear();
    }

    private void set(Collection<Integer> clips, String label) {
        for (int i : clips) labels[i] = label;
        labels = TemplateGrouping.dropSingles(labels);
        selection.clear();
    }
}
