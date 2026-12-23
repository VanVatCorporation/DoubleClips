package com.vanvatcorporation.doubleclips.activities.editing;

import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The clips an edit panel works on. One selected clip: just that one. Several: the panel shows one of them (one that already uses
 * the feature, if any) and every edit is made on each selected clip the panel suits, as ONE undo step. Same idea as Desktop's
 * ClipPeers: an edit is written for "the panel's clip" ({@link #shown}) and simply run again with each clip in that place.
 */
public final class PanelClips {

    /** What the editor provides. */
    public interface Editor {
        /** The selected clip while one is selected, else null. */
        Clip one();
        /** The selected clips while several can be selected, else an empty list. */
        List<Clip> several();
        /** Runs {@code edits}: every undo step made inside becomes part of one. */
        void asOneStep(Runnable edits);
    }

    private final Editor editor;
    private final Predicate<Clip> supports, uses;
    /** The clip an edit is running on right now. */
    private Clip target;
    /** The clip the panel shows: it stays the same one while it is selected. */
    private Clip kept;

    public PanelClips(Editor editor, Predicate<Clip> supports, Predicate<Clip> uses) {
        this.editor = editor;
        this.supports = supports;
        this.uses = uses;
    }

    /** The selected clips the panel suits. */
    public List<Clip> all() {
        List<Clip> out = new ArrayList<>();
        Clip one = editor.one();
        if (one != null) {
            if (supports.test(one)) out.add(one);
        } else {
            for (Clip c : editor.several()) if (c != null && supports.test(c)) out.add(c);
        }
        return out;
    }

    public boolean several() { return editor.one() == null && all().size() > 1; }

    /** How many clips are selected, suited or not. */
    public int selected() { return editor.one() != null ? 1 : editor.several().size(); }

    /** The clip to show and edit; an unsuited one when no selected clip suits the panel (so it can say why), null without any. */
    public Clip shown() {
        if (target != null) return target;
        Clip one = editor.one();
        if (one != null) return one;
        List<Clip> all = all();
        if (all.isEmpty()) return editor.several().isEmpty() ? null : editor.several().get(0);
        if (kept == null || !all.contains(kept)) {
            kept = all.get(0);
            for (Clip c : all) if (uses.test(c)) { kept = c; break; }
        }
        return kept;
    }

    /** The clip the panel shows, also while an edit runs on another one. */
    public Clip first() { return editor.one() != null ? editor.one() : kept; }

    /** The panel is opened: start again from the clip that uses the feature. */
    public void forget() { kept = null; }

    /** An edit is running: the panel must not redraw itself for each clip. */
    public boolean busy() { return target != null; }

    /** Runs {@code edit} with each clip as {@link #shown}, the shown one first. */
    public void each(Runnable edit) { each(all(), edit); }

    public void each(List<Clip> clips, Runnable edit) {
        if (target != null || !several()) { edit.run(); return; }
        final Clip first = shown();
        final List<Clip> order = new ArrayList<>(clips);
        if (order.remove(first)) order.add(0, first);
        editor.asOneStep(() -> {
            try {
                for (Clip c : order) {
                    target = c;
                    edit.run();
                }
            } finally {
                target = null;
            }
        });
    }

    /**
     * A diamond. Only the clips under the playhead ({@code inside}) take part: when all of them have a key there it is taken off,
     * else the ones without get one. With none under it the edit runs on the shown clip, which says why it can't.
     */
    public void toggleKeys(Predicate<Clip> inside, Predicate<Clip> hasKey, Runnable toggle) {
        if (target != null || !several()) { toggle.run(); return; }
        List<Clip> under = new ArrayList<>(), some = new ArrayList<>();
        for (Clip c : all()) if (inside.test(c)) under.add(c);
        if (under.isEmpty()) { toggle.run(); return; }
        boolean every = true;
        for (Clip c : under) every &= hasKey.test(c);
        for (Clip c : under) if (hasKey.test(c) == every) some.add(c);
        each(some, toggle);
    }

    /** The diamond to draw for several clips: a key on all of those under the playhead, keyed somewhere, or not at all. */
    public ClipEditSpecificAreaScreen.KeyMode keyMode(Predicate<Clip> inside, Function<Clip, ClipEditSpecificAreaScreen.KeyMode> mode) {
        if (!several()) return mode.apply(shown());
        int under = 0, on = 0;
        boolean animated = false;
        for (Clip c : all()) {
            ClipEditSpecificAreaScreen.KeyMode m = mode.apply(c);
            if (m == null) continue;
            animated |= m != ClipEditSpecificAreaScreen.KeyMode.OFF;
            if (!inside.test(c)) continue;
            under++;
            if (m == ClipEditSpecificAreaScreen.KeyMode.ON_KEY) on++;
        }
        return under > 0 && on == under ? ClipEditSpecificAreaScreen.KeyMode.ON_KEY
                : animated ? ClipEditSpecificAreaScreen.KeyMode.ANIMATED : ClipEditSpecificAreaScreen.KeyMode.OFF;
    }

    public boolean any(Predicate<Clip> test) {
        for (Clip c : all()) if (test.test(c)) return true;
        return false;
    }

    /** Do the clips differ in this? Null values take no part. */
    public boolean mixed(Function<Clip, ?> value) {
        if (!several()) return false;
        Object first = null;
        for (Clip c : all()) {
            Object v = value.apply(c);
            if (v == null) continue;
            if (first == null) first = v;
            else if (v instanceof Float && first instanceof Float ? Math.abs((Float) v - (Float) first) > 1e-3f : !v.equals(first)) return true;
        }
        return false;
    }

    /** The shown clip's number, or NaN ("-" in the panels) while the clips differ. */
    public float number(Function<Clip, Float> value) {
        if (mixed(value)) return Float.NaN;
        Float v = value.apply(shown());
        return v == null ? 0f : v;
    }

    /** A ruler and its number box: NaN shows "-" and leaves the thumb in the middle, where nothing is meant by it. */
    static void show(com.vanvatcorporation.doubleclips.impl.RulerSliderView ruler, android.widget.EditText box, float value, float min, float max, Function<Float, String> text) {
        boolean mixed = Float.isNaN(value);
        ruler.setValue(mixed ? (min + max) / 2f : value);
        if (!box.hasFocus()) box.setText(mixed ? "-" : text.apply(value));
    }
}
