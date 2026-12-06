package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Ducking: a clip with {@code audioDuck} on (a voice, say) lowers every OTHER clip's sound by {@code audioDuckDb} while it plays.
 * The level eases down over {@link #ATTACK} seconds before the voice starts and back up over {@link #RELEASE} seconds after it ends;
 * where several voices overlap, the lowest level wins. Clips that duck are never ducked themselves.
 *
 * <p>One definition for the preview mixer ({@link #factor}) and the export ({@link #ffmpegStage}, the same curve as one {@code volume}
 * expression of the clip's own time). Same keys and numbers on iOS / Android.
 */
public final class AudioDuck {

    public static final float ATTACK = 0.3f, RELEASE = 0.5f;
    public static final float MIN_DB = -30f, MAX_DB = 0f;

    private AudioDuck() {}

    /** One ducking clip's span and the level it brings the others to (linear). */
    public static final class Zone {
        public final double start, end;
        public final float gain;

        public Zone(double start, double end, float gain) {
            this.start = start;
            this.end = end;
            this.gain = gain;
        }
    }

    /** Gives the editor's current zones (set by the editor; read by the preview's audio threads). */
    public static volatile java.util.function.Supplier<List<Zone>> provider;

    public static final float DEFAULT_DB = -12f;

    public static float depthDb(Clip clip) { return clip.audioDuckDb == null ? DEFAULT_DB : clip.audioDuckDb; }

    /** The zones of every audible clip that ducks the others, on tracks that are not muted. */
    public static List<Zone> zonesOf(EditingActivity.Timeline timeline) {
        List<Zone> zones = new ArrayList<>();
        if (timeline == null || timeline.tracks == null) return zones;
        try {
            for (EditingActivity.Track track : timeline.tracks) {
                if (track == null || track.muted || track.clips == null) continue;
                for (Clip c : track.clips) {
                    if (c == null || !c.audioDuck) continue;
                    if (c.type == EditingActivity.ClipType.VIDEO && (c.isMute() || !c.isClipHasAudio())) continue;
                    if (c.type != EditingActivity.ClipType.VIDEO && c.type != EditingActivity.ClipType.AUDIO) continue;
                    zones.add(zoneOf(c));
                }
            }
        } catch (RuntimeException editedWhileReading) {
            // the next read sees it settled
        }
        return zones;
    }

    public static Zone zoneOf(Clip clip) {
        float db = Math.max(MIN_DB, Math.min(MAX_DB, depthDb(clip)));
        return new Zone(clip.startTime, clip.startTime + clip.duration, (float) Math.pow(10.0, db / 20.0));
    }

    /** The multiplier (0..1) the zones put on a clip at timeline time {@code t}. */
    public static float factor(List<Zone> zones, double t) {
        if (zones == null || zones.isEmpty()) return 1f;
        float f = 1f;
        for (Zone z : zones) {
            double k;                                   // 0 = untouched, 1 = fully ducked
            if (t < z.start - ATTACK || t > z.end + RELEASE) continue;
            if (t < z.start) k = (t - (z.start - ATTACK)) / ATTACK;
            else if (t <= z.end) k = 1.0;
            else k = 1.0 - (t - z.end) / RELEASE;
            float level = (float) (1.0 + (z.gain - 1.0) * k);
            if (level < f) f = level;
        }
        return f;
    }

    /** The zones that touch [from, to] (timeline seconds), so a clip only reads the ones that matter to it. */
    public static List<Zone> near(List<Zone> zones, double from, double to) {
        List<Zone> out = new ArrayList<>();
        if (zones == null) return out;
        for (Zone z : zones) if (z.end + RELEASE >= from && z.start - ATTACK <= to) out.add(z);
        return out;
    }

    /**
     * The {@code volume} stage that ducks one clip (starting at {@code clipStart}, {@code duration} long), ending with a comma, or ""
     * when no zone touches it. {@code t} is seconds into the clip after the trim / speed stage; a reversed clip is reversed last, so its
     * curve is read backwards.
     */
    public static String ffmpegStage(List<Zone> zones, double clipStart, double duration, boolean reverse) {
        List<Zone> mine = near(zones, clipStart, clipStart + duration);
        if (mine.isEmpty() || duration <= 0) return "";
        List<Double> ts = new ArrayList<>();
        ts.add(0.0);
        ts.add(duration);
        for (Zone z : mine) {
            double[] edges = {z.start - ATTACK, z.start, z.end, z.end + RELEASE};
            for (double e : edges) {
                double local = e - clipStart;
                if (local > 0 && local < duration) ts.add(local);
            }
        }
        java.util.Collections.sort(ts);
        List<Double> pts = new ArrayList<>();
        for (double t : ts) if (pts.isEmpty() || t - pts.get(pts.size() - 1) > 1e-4) pts.add(t);
        // The lowest of several ramps bends between their edges: one sample in the middle of every span keeps it close.
        List<Double> dense = new ArrayList<>();
        for (int i = 0; i < pts.size(); i++) {
            dense.add(pts.get(i));
            if (i + 1 < pts.size()) dense.add((pts.get(i) + pts.get(i + 1)) / 2.0);
        }
        String time = reverse ? "(" + num(duration) + "-t)" : "t";
        StringBuilder sb = new StringBuilder("asetpts=PTS-STARTPTS,volume=volume='");
        int open = 0;
        for (int i = 0; i + 1 < dense.size(); i++) {
            double t0 = dense.get(i), t1 = dense.get(i + 1);
            double v0 = factor(mine, clipStart + t0), v1 = factor(mine, clipStart + t1);
            sb.append("if(lt(").append(time).append(',').append(num(t1)).append("),")
                    .append(num(v0)).append('+').append(num((v1 - v0) / (t1 - t0))).append("*(").append(time).append('-').append(num(t0)).append("),");
            open++;
        }
        sb.append(num(factor(mine, clipStart + duration)));
        for (int i = 0; i < open; i++) sb.append(')');
        return sb.append("':eval=frame,").toString();
    }

    private static String num(double v) {
        String s = String.format(Locale.ROOT, "%.6f", v);
        if (s.indexOf('.') >= 0) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s.equals("-0") || s.isEmpty() ? "0" : s;
    }
}
