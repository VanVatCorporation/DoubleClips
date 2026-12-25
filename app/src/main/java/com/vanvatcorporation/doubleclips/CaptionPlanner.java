package com.vanvatcorporation.doubleclips;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Pure rules that turn what the speech-to-text service heard (segments in the time of the SENT audio) into caption clips on
 * ONE timeline track: shifted by where that audio started, put on whole frames, never overlapping, never shorter than the
 * shortest clip the editor allows, never past the end of the range. No JavaFX / Clip here so it can be tested on its own.
 */
public final class CaptionPlanner {
    private CaptionPlanner() {}

    /** One thing heard: seconds in the sent audio, and its text. */
    public static final class Seg {
        public final double start, end;
        public final String text;
        /** A line to show above the text (the original of a translation), or null. */
        public final String above;
        public Seg(double start, double end, String text) { this(start, end, text, null); }
        public Seg(double start, double end, String text, String above) { this.start = start; this.end = end; this.text = text; this.above = above; }
    }

    /** One caption clip to create: timeline seconds (whole frames) and the text it shows. */
    public static final class Spec {
        public float start, duration;
        /** One line, or two when there is a line above. */
        public final String text;
        Spec(float start, float duration, String text) { this.start = start; this.duration = duration; this.text = text; }
        public float end() { return start + duration; }
    }

    /**
     * @param offset      the timeline second the sent audio started at (the range start)
     * @param limit       the timeline second the captions must end by (the range end); {@code <= 0} = no limit
     * @param fps         the project's frame rate: every start and end is put on a whole frame
     * @param minDuration the shortest clip the editor allows (seconds)
     */
    public static List<Spec> plan(List<Seg> segs, double offset, double limit, int fps, float minDuration) {
        int rate = Math.max(1, fps);
        float frame = 1f / rate;
        float shortest = Math.max(minDuration, frame);
        List<Seg> sorted = new ArrayList<>(segs);
        sorted.sort(Comparator.comparingDouble(s -> s.start));

        List<Spec> out = new ArrayList<>();
        for (Seg s : sorted) {
            String text = clean(s.text);
            if (text.isEmpty()) continue;
            float start = snap(offset + s.start, rate);
            float end = snap(offset + s.end, rate);
            if (limit > 0) {
                float cap = snap(limit, rate);
                if (start >= cap) continue;
                end = Math.min(end, cap);
            }
            // The previous caption gives way: a caption starts exactly where the next one begins, never on top of it.
            if (!out.isEmpty()) {
                Spec prev = out.get(out.size() - 1);
                if (start < prev.end()) {
                    float room = start - prev.start;
                    if (room >= shortest) prev.duration = room;       // cut the previous one short
                    else start = prev.end();                           // too short to cut: this one waits for it
                }
            }
            if (end - start < shortest) end = start + shortest;
            if (limit > 0 && end > snap(limit, rate) + 1e-4f) end = snap(limit, rate);
            if (end - start < shortest - 1e-4f) continue;              // nowhere left to put it
            String above = clean(s.above);
            out.add(new Spec(start, end - start, above.isEmpty() || above.equals(text) ? text : above + "\n" + text));
        }
        return out;
    }

    /** A pause between two words shorter than this doesn't take the caption off the screen. */
    private static final double BRIDGE = 0.5;

    /**
     * One thing heard, cut into pieces of at most {@code perClip} words ({@code <= 0}: left as it is). In Chinese and Japanese, which
     * have no spaces, a character counts as a word.
     * @param words when each word was said, in order (null: not known, the time is then shared out by how long the pieces are). Only
     *              for a text in the language that was spoken.
     */
    public static List<Seg> split(Seg s, List<Seg> words, int perClip) {
        List<Seg> out = new ArrayList<>();
        String text = clean(s.text);
        List<int[]> units = units(text);
        if (perClip <= 0 || units.isEmpty()) {
            out.add(s);
            return out;
        }
        List<double[]> times = new ArrayList<>();
        List<int[]> said = said(text, words, times);
        boolean timed = said != null;
        if (timed) units = said;
        int n = units.size(), count = (n + perClip - 1) / perClip;
        List<String> above = share(clean(s.above), count);
        for (int g = 0; g < count; g++) {
            int first = g * perClip, next = first + perClip;
            int from = g == 0 ? 0 : units.get(first)[0], to = next < n ? units.get(next)[0] : text.length();
            double start, end;
            if (timed) {
                start = times.get(first)[0];
                end = times.get(Math.min(n, next) - 1)[1];
                if (next < n && times.get(next)[0] - end < BRIDGE) end = times.get(next)[0];
            } else {
                start = s.start + (s.end - s.start) * from / text.length();
                end = s.start + (s.end - s.start) * to / text.length();
            }
            out.add(new Seg(start, Math.max(start, end), text.substring(from, to).trim(), above.get(g)));
        }
        return out;
    }

    /** The text in {@code count} pieces of about as many words each; with fewer words than that, some are empty. */
    private static List<String> share(String text, int count) {
        List<int[]> units = units(text);
        List<String> out = new ArrayList<>();
        int n = units.size();
        for (int g = 0; g < count; g++) {
            int first = (int) ((long) g * n / count), next = (int) ((long) (g + 1) * n / count);
            out.add(first == next ? "" : text.substring(first == 0 ? 0 : units.get(first)[0], next < n ? units.get(next)[0] : text.length()).trim());
        }
        return out;
    }

    /** Where the words that were timed are in the text, {from, to} each, with their times; null when they don't match it. */
    private static List<int[]> said(String text, List<Seg> words, List<double[]> times) {
        if (words == null) return null;
        List<int[]> at = new ArrayList<>();
        int from = 0;
        for (Seg w : words) {
            String word = clean(w.text);
            if (units(word).isEmpty()) continue;                       // a comma of its own
            int i = text.indexOf(word, from);
            if (i < 0) return null;
            from = i + word.length();
            if (!at.isEmpty() && !Character.isWhitespace(text.charAt(i - 1)) && !unspaced(text.codePointAt(i))) {   // "don" + "'t"
                at.get(at.size() - 1)[1] = from;
                times.get(times.size() - 1)[1] = w.end;
            } else {
                at.add(new int[]{i, from});
                times.add(new double[]{w.start, w.end});
            }
        }
        return at.isEmpty() ? null : at;
    }

    /** The words of a text, {from, to} each; signs standing alone are not words. */
    private static List<int[]> units(String text) {
        List<int[]> out = new ArrayList<>();
        int from = -1;
        boolean letters = false, lastUnspaced = false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            boolean space = Character.isWhitespace(cp), own = unspaced(cp), letter = own || Character.isLetterOrDigit(cp);
            if (from >= 0 && letters && (space || own || (lastUnspaced && letter && cp != 0x30FC))) {
                out.add(new int[]{from, i});
                from = -1;
                letters = false;
            }
            if (space) from = -1;
            else if (from < 0) { from = i; letters = false; }
            if (letter) { letters = true; lastUnspaced = own || (cp == 0x30FC && lastUnspaced); }
            i += Character.charCount(cp);
        }
        if (from >= 0 && letters) out.add(new int[]{from, text.length()});
        return out;
    }

    /** Han, Hiragana and Katakana: written without spaces between words. */
    private static boolean unspaced(int cp) {
        return (cp >= 0x3041 && cp <= 0x30FA) || (cp >= 0x3400 && cp <= 0x4DBF) || (cp >= 0x4E00 && cp <= 0x9FFF)
                || (cp >= 0xF900 && cp <= 0xFAFF) || (cp >= 0x20000 && cp <= 0x3FFFF);
    }

    /** Whisper puts a space before most segments, and may break lines: one tidy line of text. */
    static String clean(String text) {
        return text == null ? "" : text.replaceAll("\\s+", " ").trim();
    }

    private static float snap(double seconds, int rate) {
        return Math.round(seconds * rate) / (float) rate;
    }
}
