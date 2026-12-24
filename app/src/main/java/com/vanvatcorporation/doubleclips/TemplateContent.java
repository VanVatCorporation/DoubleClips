package com.vanvatcorporation.doubleclips;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What the person using a template can change besides the pictures: its TEXTS and its SOUNDS. Pure Java, the same file on Android
 * and Desktop (iOS: TemplateContent.swift); {@code TemplateContentClips} reads it from a timeline and puts the answers back.
 * <ul>
 *   <li>A text or sound its author locked ("Lock for template") is not listed: it stays as it is.</li>
 *   <li>A text can always get other words. Its font and colour only change when the author allowed it ({@code allowTemplateStyle}).</li>
 *   <li>Clips that play the same sound file (one song cut in pieces) are ONE sound: the pieces keep their places in the song.</li>
 *   <li>Whatever isn't touched is left exactly as the template has it.</li>
 * </ul>
 */
public final class TemplateContent {

    /** What a sound that is shorter than the template needs does for the rest of the time. */
    public enum SoundFix { LOOP, SILENCE }

    /** The shortest piece of sound worth playing, and the shortest part of a file that can be chosen (seconds). */
    public static final double MIN_PIECE = 0.05, MIN_WINDOW = 0.5;

    public static final class Text {
        public final int number;
        public final double start, duration;
        public final String original;
        /** The author lets the font and colour be changed. */
        public final boolean styleAllowed;
        /** "#RRGGBB" or "#RRGGBBAA". */
        public final String originalColor;
        /** The words now. Empty = the text is left out. */
        public String text;
        /** Null = the template's own colour. */
        public String color;
        /** False = the template's own font; true = {@link #font} (null there is the app's default font). */
        public boolean fontChanged;
        public String font;
        public String fontLabel;

        public Text(int number, double start, double duration, String original, boolean styleAllowed, String originalColor) {
            this.number = number;
            this.start = start;
            this.duration = duration;
            this.original = original == null ? "" : original;
            this.styleAllowed = styleAllowed;
            this.originalColor = originalColor;
            this.text = this.original;
        }

        public boolean isChanged() { return !text.equals(original) || styleChanged(); }
        public boolean styleChanged() { return styleAllowed && (color != null || fontChanged); }
        public boolean isRemoved() { return text.trim().isEmpty(); }

        public void reset() {
            text = original;
            color = null;
            fontChanged = false;
            font = null;
            fontLabel = null;
        }
    }

    public static final class Sound {
        public final int number;
        /** The template's own file. */
        public final String original;
        /** Seconds of the template's own file; 0 = unknown. */
        public final double originalLength;
        /** Where the template starts in its own file. */
        public final double originalStart;
        /** Timeline second at which it is first heard, and how long all its pieces are heard together. */
        public final double start, duration;
        /** Per clip: seconds after {@link #originalStart} it starts at, and seconds of sound it plays. */
        final double[] offsets, needs;

        /** The person's own file; null = the template's. */
        public String path;
        public String fileName;
        public double length;
        /** The part of the file that may play. */
        public double windowStart, windowEnd;
        /** The answer to "this sound is too short"; null = not asked yet. */
        public SoundFix fix;

        public Sound(int number, String original, double originalLength, double originalStart, double start, double duration,
                     double[] offsets, double[] needs) {
            this.number = number;
            this.original = original;
            this.originalLength = originalLength;
            this.originalStart = originalStart;
            this.start = start;
            this.duration = duration;
            this.offsets = offsets;
            this.needs = needs;
            reset();
        }

        /** Back to the template's own sound, as the template plays it. */
        public void reset() {
            path = null;
            fileName = null;
            length = originalLength;
            windowStart = originalStart;
            windowEnd = Math.max(originalLength, originalStart + needed());
            fix = null;
        }

        /** The person's own file, whole. */
        public void replace(String path, String fileName, double length) {
            this.path = path;
            this.fileName = fileName;
            this.length = length;
            windowStart = 0;
            windowEnd = length;
            fix = null;
        }

        /** Chooses the part that plays; an answer given for another part is asked again when this one is short as well. */
        public void setWindow(double from, double to) {
            double end = Math.min(Math.max(to, MIN_WINDOW), Math.max(length, MIN_WINDOW));
            double begin = Math.max(0, Math.min(from, end - MIN_WINDOW));
            if (Math.abs(begin - windowStart) < 1e-3 && Math.abs(end - windowEnd) < 1e-3) return;
            windowStart = begin;
            windowEnd = end;
            fix = null;
        }

        /** Seconds of the file the template plays, from its first piece to the end of its last. */
        public double needed() {
            double end = 0;
            for (int i = 0; i < needs.length; i++) end = Math.max(end, offsets[i] + needs[i]);
            return end;
        }

        public double window() { return windowEnd - windowStart; }
        /** Where the template stops playing the chosen part. */
        public double playsUntil() { return windowStart + Math.min(window(), needed()); }
        public boolean isReplaced() { return path != null; }
        public boolean canTrim() { return length > MIN_WINDOW; }
        public boolean isChanged() {
            return isReplaced() || Math.abs(windowStart - originalStart) > 1e-3
                    || Math.abs(windowEnd - Math.max(originalLength, originalStart + needed())) > 1e-3;
        }
        public boolean isShort() { return isChanged() && window() < needed() - MIN_PIECE; }
        public boolean needsAnswer() { return isShort() && fix == null; }

        /** What clip {@code index} of this sound plays: {source start, seconds}, one after the other. Empty = nothing is left for it. */
        public List<double[]> piecesOf(int index) {
            return pieces(windowStart, windowEnd, offsets[index], needs[index], fix == SoundFix.LOOP);
        }
    }

    public final List<Text> texts = new ArrayList<>();
    public final List<Sound> sounds = new ArrayList<>();

    public boolean isEmpty() { return texts.isEmpty() && sounds.isEmpty(); }

    /**
     * The parts of a file that fill {@code need} seconds, starting {@code offset} seconds into the chosen part. Looping goes round
     * the chosen part; without it the sound stops where the part ends.
     */
    public static List<double[]> pieces(double windowStart, double windowEnd, double offset, double need, boolean loop) {
        List<double[]> out = new ArrayList<>();
        double window = windowEnd - windowStart;
        if (window < MIN_PIECE || need <= 0) return out;
        double at = Math.max(0, offset);
        if (!loop) {
            if (window - at >= MIN_PIECE) out.add(new double[]{windowStart + at, Math.min(need, window - at)});
            return out;
        }
        at %= window;
        double left = need;
        while (left > 1e-3 && out.size() < 5000) {
            if (window - at < MIN_PIECE) at = 0;
            double length = Math.min(left, window - at);
            if (length < MIN_PIECE && !out.isEmpty()) break;          // a sliver nobody hears
            out.add(new double[]{windowStart + at, length});
            left -= length;
            at = 0;
        }
        return out;
    }

    @Override public String toString() {
        StringBuilder b = new StringBuilder();
        for (Sound s : sounds) b.append(s.original).append(Arrays.toString(s.offsets)).append(Arrays.toString(s.needs));
        return texts.size() + " texts, sounds: " + b;
    }
}
