package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The texts and sounds of a template timeline that may be changed ({@link TemplateContent}), and the person's changes put into it. */
public final class TemplateContentClips {

    private TemplateContentClips() { }

    private static final class Placed {
        final EditingActivity.Clip clip;
        final int row;
        Placed(EditingActivity.Clip clip, int row) { this.clip = clip; this.row = row; }
    }

    /** The unlocked clips of a type in time order, the top row first on a tie. */
    private static List<EditingActivity.Clip> open(EditingActivity.Timeline timeline, EditingActivity.ClipType type) {
        List<Placed> found = new ArrayList<>();
        for (EditingActivity.Track t : timeline.tracks) {
            if (t.clips == null) continue;
            for (EditingActivity.Clip c : t.clips) if (c.type == type && !c.isLockedForTemplate()) found.add(new Placed(c, t.timelineIndex));
        }
        Collections.sort(found, (a, b) -> a.clip.startTime != b.clip.startTime
                ? Float.compare(a.clip.startTime, b.clip.startTime) : Integer.compare(a.row, b.row));
        List<EditingActivity.Clip> out = new ArrayList<>();
        for (Placed p : found) out.add(p.clip);
        return out;
    }

    private static List<EditingActivity.Clip> texts(EditingActivity.Timeline timeline) {
        List<EditingActivity.Clip> out = new ArrayList<>();
        for (EditingActivity.Clip c : open(timeline, EditingActivity.ClipType.TEXT)) {
            if (c.textContent != null && !c.textContent.trim().isEmpty()) out.add(c);
        }
        return out;
    }

    private static List<List<EditingActivity.Clip>> sounds(EditingActivity.Timeline timeline) {
        Map<String, List<EditingActivity.Clip>> byFile = new LinkedHashMap<>();
        for (EditingActivity.Clip c : open(timeline, EditingActivity.ClipType.AUDIO)) {
            if (c.getClipName() != null && !c.getClipName().isEmpty() && c.duration > 0) byFile.computeIfAbsent(c.getClipName(), k -> new ArrayList<>()).add(c);
        }
        return new ArrayList<>(byFile.values());
    }

    public static TemplateContent read(EditingActivity.Timeline timeline) {
        TemplateContent content = new TemplateContent();
        if (timeline == null) return content;
        for (EditingActivity.Clip c : texts(timeline)) {
            TextStyle style = c.textStyle == null ? TextStyle.DEFAULT : c.textStyle;
            content.texts.add(new TemplateContent.Text(content.texts.size() + 1, c.startTime, c.duration, c.textContent,
                    c.allowTemplateStyle, TextStyle.toHex(style.colorArgb)));
        }
        for (List<EditingActivity.Clip> pieces : sounds(timeline)) {
            double base = Double.MAX_VALUE, length = 0, start = Double.MAX_VALUE, heard = 0;
            for (EditingActivity.Clip c : pieces) {
                base = Math.min(base, c.startClipTrim);
                length = Math.max(length, c.originalDuration);
                start = Math.min(start, c.startTime);
                heard += c.duration;
            }
            double[] offsets = new double[pieces.size()], needs = new double[pieces.size()];
            for (int i = 0; i < offsets.length; i++) {
                offsets[i] = pieces.get(i).startClipTrim - base;
                needs[i] = pieces.get(i).timeMap().sourceOffset(pieces.get(i).duration);
            }
            content.sounds.add(new TemplateContent.Sound(content.sounds.size() + 1, pieces.get(0).getClipName(), length, base, start, heard, offsets, needs));
        }
        return content;
    }

    /** Names of the template's files that are not needed any more: sounds the person replaced which nothing else plays. */
    static Set<String> replacedFiles(EditingActivity.Timeline timeline, TemplateContent content) {
        Set<String> gone = new HashSet<>();
        for (TemplateContent.Sound s : content.sounds) if (s.isReplaced()) gone.add(s.original);
        Set<EditingActivity.Clip> replaced = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (List<EditingActivity.Clip> pieces : sounds(timeline)) if (gone.contains(pieces.get(0).getClipName())) replaced.addAll(pieces);
        for (EditingActivity.Track t : timeline.tracks) if (t.clips != null) for (EditingActivity.Clip c : t.clips) {
            if (!replaced.contains(c)) gone.remove(c.getClipName());
        }
        return gone;
    }

    /** Is this content still about this timeline (the template may have been posted again in between)? */
    static boolean matches(EditingActivity.Timeline timeline, TemplateContent content) {
        TemplateContent now = read(timeline);
        if (now.texts.size() != content.texts.size() || now.sounds.size() != content.sounds.size()) return false;
        for (int i = 0; i < now.sounds.size(); i++) {
            if (!now.sounds.get(i).original.equals(content.sounds.get(i).original) || now.sounds.get(i).needs.length != content.sounds.get(i).needs.length) return false;
        }
        for (int i = 0; i < now.texts.size(); i++) if (!now.texts.get(i).original.equals(content.texts.get(i).original)) return false;
        return true;
    }

    /**
     * Puts the changes into the timeline. {@code soundFiles}: per sound, the name its replacement has in Clips/ (null = not replaced).
     * Returns the names of the files whose loudness has to be measured again (Normalize).
     */
    static Set<String> apply(EditingActivity.Timeline timeline, TemplateContent content, List<String> soundFiles, int frameRate) {
        Set<String> measure = new HashSet<>();
        List<EditingActivity.Clip> texts = texts(timeline);
        List<List<EditingActivity.Clip>> sounds = sounds(timeline);
        for (int i = 0; i < texts.size(); i++) applyText(timeline, texts.get(i), content.texts.get(i));
        for (int i = 0; i < sounds.size(); i++) {
            TemplateContent.Sound sound = content.sounds.get(i);
            if (!sound.isChanged()) continue;
            String name = soundFiles.get(i);
            measure.add(name == null ? sound.original : name);
            List<EditingActivity.Clip> clips = sounds.get(i);
            for (int k = 0; k < clips.size(); k++) applySound(timeline, clips.get(k), sound, k, name, frameRate);
        }
        return measure;
    }

    private static EditingActivity.Track trackOf(EditingActivity.Timeline timeline, EditingActivity.Clip clip) {
        for (EditingActivity.Track t : timeline.tracks) if (t.clips != null && t.clips.contains(clip)) return t;
        return null;
    }

    private static void applyText(EditingActivity.Timeline timeline, EditingActivity.Clip clip, TemplateContent.Text text) {
        if (text.isRemoved()) {
            EditingActivity.Track track = trackOf(timeline, clip);
            if (track != null) track.clips.remove(clip);
            return;
        }
        clip.textContent = text.text;
        if (!text.styleChanged()) return;
        TextStyle style = new TextStyle(clip.textStyle == null ? TextStyle.DEFAULT : clip.textStyle);
        style.id = null;
        style.name = "Custom";
        style.author = null;
        if (text.color != null) style.colorArgb = TextStyle.parseHex(text.color, style.colorArgb);
        if (text.fontChanged) {
            style.fontPath = text.font;
            style.fontName = null;
        }
        clip.textStyle = style;
    }

    private static void applySound(EditingActivity.Timeline timeline, EditingActivity.Clip clip, TemplateContent.Sound sound, int index,
                                   String name, int frameRate) {
        EditingActivity.Track track = trackOf(timeline, clip);
        if (track == null) return;
        List<double[]> pieces = sound.piecesOf(index);
        if (pieces.isEmpty()) {
            track.clips.remove(clip);
            return;
        }
        if (clip.playsBackwards()) Collections.reverse(pieces);
        // When each piece starts and ends on the clip's own time, at the clip's speed (or along its speed curve).
        double[] at = new double[pieces.size() + 1];
        double played = 0;
        for (int i = 0; i < pieces.size(); i++) {
            played += pieces.get(i)[1];
            at[i + 1] = Math.min(clip.timeMap().localTime(played), clip.duration);
        }
        if (name != null) {
            clip.adoptMedia(name);
            clip.reversedCopy = null;                              // belongs to the maker's file
        }
        clip.originalDuration = (float) sound.length;
        EditingActivity.Clip source = new EditingActivity.Clip(clip), before = clip;
        int place = track.clips.indexOf(clip);
        for (int i = 0; i < pieces.size(); i++) {
            EditingActivity.Clip piece = i == 0 ? clip : new EditingActivity.Clip(source);
            if (i > 0) {
                piece.startTime = source.startTime + (float) at[i];
                TemplateRenderer.continuePiece(piece, (float) at[i], frameRate);
                track.clips.add(place + i, piece);
                TemplateRenderer.handOverEnd(before, piece);
                before = piece;
            }
            piece.startClipTrim = (float) pieces.get(i)[0];
            piece.endClipTrim = (float) Math.max(0, sound.length - pieces.get(i)[0] - pieces.get(i)[1]);
            piece.duration = (float) (at[i + 1] - at[i]);
        }
    }
}
