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
        public Seg(double start, double end, String text) { this.start = start; this.end = end; this.text = text; }
    }

    /** One caption clip to create: timeline seconds (whole frames) and the text it shows. */
    public static final class Spec {
        public float start, duration;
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
            out.add(new Spec(start, end - start, text));
        }
        return out;
    }

    /** Whisper puts a space before most segments, and may break lines: one tidy line of text. */
    static String clean(String text) {
        return text == null ? "" : text.replaceAll("\\s+", " ").trim();
    }

    private static float snap(double seconds, int rate) {
        return Math.round(seconds * rate) / (float) rate;
    }
}
