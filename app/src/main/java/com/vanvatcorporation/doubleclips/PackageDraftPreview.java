package com.vanvatcorporation.doubleclips;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Makes one item of a package draft drawable without installing it, for the preview in the package editor. The item's json is read
 * by the same parser an installed package goes through, then put in the registries under ids no file can have ("~draft"), where the
 * renderers find it like any other style and no picker lists it. Plain Java, the same file on desktop and Android.
 */
public final class PackageDraftPreview {

    /** The ids the stand-in clips use. */
    public static final String EFFECT = EffectStyleLoader.DRAFT, TRANSITION = TransitionStyleLoader.DRAFT;

    private PackageDraftPreview() {}

    /** What was loaded: which registry ids to put on the clips. */
    public static final class Item {
        public final String section;
        /** Ids for the clip's In / Out slot, or null. */
        public final String inId, outId;
        /** Seconds: an animation's or a transition's default length, half a second (what a new slot gets) otherwise. */
        public final float seconds;
        /** The look and the per-letter settings of a text animation, else null. */
        public final SharedPackage.TextAnimation text;

        Item(String section, String inId, String outId, float seconds, SharedPackage.TextAnimation text) {
            this.section = section; this.inId = inId; this.outId = outId; this.seconds = seconds; this.text = text;
        }
    }

    /**
     * Reads {@code itemText} (the editor's text, applied or not) as an item of {@code section} and registers it as the previewed one.
     * The draft's other animations can be referred to, as in an installed package.
     */
    public static Item load(String draft, String section, String itemText) throws ClipAnimationLoader.FormatException {
        switch (section) {
            case "animations": {
                ClipAnimation a = ClipAnimationLoader.parse(itemText, "", animationsOf(draft), null);
                String slot = ClipAnimationLoader.putDraft(a);
                boolean in = a.getDirection() == ClipAnimation.Direction.IN;
                return new Item(section, in ? slot : null, in ? null : slot, seconds(a.getDefaultDuration()), null);
            }
            case "effects":
                EffectStyleLoader.putDraft(EffectStyleLoader.parse(itemText, ""));
                return new Item(section, null, null, 0.5f, null);
            case "transitions": {
                TransitionStyle t = TransitionStyleLoader.parse(itemText, "");
                TransitionStyleLoader.putDraft(t);
                return new Item(section, null, null, seconds(t.getDefaultDuration()), null);
            }
            default: {
                Map<String, ClipAnimation> mine = animationsOf(draft);
                SharedPackage.TextAnimation t = SharedPackage.parseText(
                        ClipAnimationLoader.parseObject(itemText, SharedPackage.MAX_CHARS), "$", mine);
                return new Item(section, slot(t.inId, mine), slot(t.outId, mine), 0.5f, t);
            }
        }
    }

    private static String slot(String id, Map<String, ClipAnimation> mine) {
        if (id == null) return null;
        ClipAnimation a = mine.get(id);
        if (a == null) a = ClipAnimationLoader.get(id);
        return a == null ? null : ClipAnimationLoader.putDraft(a);
    }

    private static float seconds(float s) { return Math.max(0.2f, Math.min(5f, s)); }

    /** The draft's animations by id; one that isn't valid (yet) is simply not there. */
    private static Map<String, ClipAnimation> animationsOf(String draft) {
        Map<String, ClipAnimation> mine = new LinkedHashMap<>();
        try {
            for (Map<String, Object> m : SharedPackage.section(ClipAnimationLoader.parseObject(draft, SharedPackage.MAX_CHARS), "animations")) {
                try {
                    ClipAnimation a = ClipAnimationLoader.parse(SharedPackage.toJson(m), "", mine, null);
                    mine.put(a.getId(), a);
                } catch (ClipAnimationLoader.FormatException ignored) {
                    // "Check" reports it; the previewed item only misses it when it refers to it, and then says so itself
                }
            }
        } catch (ClipAnimationLoader.FormatException ignored) {
            // an unreadable draft has no animations to refer to
        }
        return mine;
    }
}
