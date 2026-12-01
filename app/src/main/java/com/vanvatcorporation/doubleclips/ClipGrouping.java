package com.vanvatcorporation.doubleclips;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Pure rules for Clips Grouping (no JavaFX, no Clip: the editor passes {@code c -> c.groupId}). Same style as ClipGroupMath.
 * <p>
 * A group is just clips that carry the same {@code groupId} string. The rules:
 *  - a group needs at least TWO members to exist: a clip whose id nobody else shares is simply not grouped (the stale id is
 *    harmless and never has to be cleaned up, so deleting members needs no bookkeeping and undo brings the group back);
 *  - selecting any member selects all members ({@link #expand});
 *  - a copy (paste, duplicate track) gets NEW ids so it never merges with the original ({@link #remapForCopy}).
 */
public final class ClipGrouping {
    private ClipGrouping() {}

    /** A fresh id. Opaque: only equality matters. */
    public static String newId() {
        return "g-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private static boolean has(String id) {
        return id != null && !id.isEmpty();
    }

    /** How many clips carry each id. Ids that nobody else shares (count 1) are not groups. */
    public static <T> Map<String, Integer> counts(Collection<T> all, Function<T, String> idOf) {
        Map<String, Integer> counts = new HashMap<>();
        for (T c : all) {
            String id = idOf.apply(c);
            if (has(id)) counts.merge(id, 1, Integer::sum);
        }
        return counts;
    }

    /** True when the clip shares its id with at least one other clip. */
    public static <T> boolean isGrouped(T clip, Map<String, Integer> counts, Function<T, String> idOf) {
        String id = idOf.apply(clip);
        return has(id) && counts.getOrDefault(id, 0) >= 2;
    }

    /** The clip's group, in the order of {@code all}; just the clip itself when it is not grouped. */
    public static <T> List<T> membersOf(T clip, Collection<T> all, Function<T, String> idOf) {
        List<T> list = new ArrayList<>();
        String id = idOf.apply(clip);
        if (has(id)) {
            for (T c : all) if (id.equals(idOf.apply(c))) list.add(c);
        }
        if (list.size() < 2) {
            list.clear();
            list.add(clip);
        }
        return list;
    }

    /** The picked clips plus every member of their groups (picked ones first, in their order). */
    public static <T> Set<T> expand(Collection<T> picked, Collection<T> all, Function<T, String> idOf) {
        Set<T> out = new LinkedHashSet<>(picked);
        Map<String, Integer> counts = counts(all, idOf);
        Set<String> wanted = new LinkedHashSet<>();
        for (T c : picked) {
            String id = idOf.apply(c);
            if (has(id) && counts.getOrDefault(id, 0) >= 2) wanted.add(id);
        }
        if (wanted.isEmpty()) return out;
        for (T c : all) if (wanted.contains(idOf.apply(c))) out.add(c);
        return out;
    }

    /** Group: every selected clip gets the same new id. Empty when fewer than two clips are selected. */
    public static <T> Map<T, String> planGroup(Collection<T> selection) {
        Map<T, String> plan = new LinkedHashMap<>();
        if (selection.size() < 2) return plan;
        String id = newId();
        for (T c : selection) plan.put(c, id);
        return plan;
    }

    /** Ungroup: only the selected clips that are really grouped are cleared (null id). */
    public static <T> Map<T, String> planUngroup(Collection<T> selection, Collection<T> all, Function<T, String> idOf) {
        Map<T, String> plan = new LinkedHashMap<>();
        Map<String, Integer> counts = counts(all, idOf);
        for (T c : selection) if (isGrouped(c, counts, idOf)) plan.put(c, null);
        return plan;
    }

    /**
     * A set of copies (pasted clips, a duplicated track) must not join the groups of their originals: every distinct old id
     * becomes one new id shared by the copies that had it; a copy left alone with its id loses it.
     */
    public static <T> void remapForCopy(Collection<T> copies, Function<T, String> idOf, BiConsumer<T, String> setId) {
        Map<String, Integer> inCopies = counts(copies, idOf);
        Map<String, String> fresh = new HashMap<>();
        for (T c : copies) {
            String id = idOf.apply(c);
            if (!has(id)) continue;
            if (inCopies.get(id) < 2) { setId.accept(c, null); continue; }
            setId.accept(c, fresh.computeIfAbsent(id, k -> newId()));
        }
    }

    /**
     * After several clips were split at the same moment: the new right-hand halves of one group must form a group of their own
     * (otherwise a left half and its right half would stay glued together). A single right half just stays in the original
     * group (e.g. one caption of a transcript being cut in two).
     *
     * @param rightHalves the clips created by the splits
     */
    public static <T> void separateRightHalves(Collection<T> rightHalves, Function<T, String> idOf, BiConsumer<T, String> setId) {
        // Same rule as a copy, except that a lone half KEEPS its id.
        Map<String, Integer> inHalves = counts(rightHalves, idOf);
        Map<String, String> fresh = new HashMap<>();
        for (T c : rightHalves) {
            String id = idOf.apply(c);
            if (!has(id) || inHalves.get(id) < 2) continue;
            setId.accept(c, fresh.computeIfAbsent(id, k -> newId()));
        }
    }
}
