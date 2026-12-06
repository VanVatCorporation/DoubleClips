package com.vanvatcorporation.doubleclips;

import java.util.List;
import java.util.Locale;

/**
 * A clip's audio at the clip's speed, as FFmpeg filter statements, for the export's audio graph (the FFmpeg export and the
 * audio pass of the OpenGL export build it the same way). Before this the export cut {@code duration} seconds of the
 * source whatever the speed, so a clip at 2x kept only the first half of what the preview plays and ended up the wrong
 * length; now it takes the source the clip actually consumes ({@link ClipTimeMap}) and plays it at that speed.
 *
 * <p>It matches the preview mixer (AudioEngine): VARISPEED, i.e. a faster clip is higher-pitched ({@code asetrate}, then back
 * to the common rate), at 44100 Hz like the mixer. A constant speed is one cut of the source; a speed that changes (keyframes)
 * is cut into pieces of nearly constant speed ({@link ClipTimeMap#pieces}), each played at its own average speed and joined
 * with {@code concat}, so the pitch follows the curve in small steps.
 *
 * <p>Plain Java on {@link ClipTimeMap}, no FFmpeg or UI types, so it can be checked on its own.
 */
public final class AudioSpeedGraph {

    /** The rate the speed pieces are played and handed on at (the preview mixer's rate). */
    public static final int SAMPLE_RATE = 44100;
    /** Longest piece of a changing speed, in timeline seconds... */
    public static final double MAX_PIECE_SECONDS = 0.25;
    /** ...but never more pieces than this for one clip (a long clip gets longer pieces rather than a huge graph). */
    public static final int MAX_PIECES = 200;

    private AudioSpeedGraph() {}

    /**
     * The statements (each ending {@code ;\n}) that read {@code inputLabel} (e.g. {@code [3:a]}), take the source from
     * {@code trimSeconds} on that {@code timelineDuration} seconds of the timeline consume at {@code map}'s speed, play it at
     * that speed from time 0, and leave it under {@code outputLabel}. {@code stem} names the intermediate labels (unique per
     * clip). Returns null when the clip plays at speed 1: the caller then keeps its plain {@code atrim}.
     */
    public static String statements(String inputLabel, String outputLabel, String stem, double trimSeconds, ClipTimeMap map,
                                    double timelineDuration) {
        return statements(inputLabel, outputLabel, stem, trimSeconds, map, timelineDuration, 0.0, true);
    }

    /**
     * Same, with the clip's pitch: {@code pitchSemitones} shifts it (duration kept) and {@code adjustPitch} says whether the speed
     * also changes the pitch (true: faster = higher, the old varispeed; false: the pitch stays where the semitones put it and
     * the sound is time-stretched). Returns null only when there is nothing to do (speed 1 and no pitch shift).
     */
    public static String statements(String inputLabel, String outputLabel, String stem, double trimSeconds, ClipTimeMap map,
                                    double timelineDuration, double pitchSemitones, boolean adjustPitch) {
        return statements(inputLabel, outputLabel, stem, trimSeconds, map, timelineDuration, pitchSemitones, adjustPitch, null);
    }

    /**
     * Same, with a pitch that changes over the clip (experimental): {@code pitchCurve} gives the semitones at a timeline second of
     * the clip. The sound is cut into steps of at most {@link #MAX_PIECE_SECONDS}, each shifted by the curve's value at its middle.
     * With a null curve this is the plain overload.
     */
    public static String statements(String inputLabel, String outputLabel, String stem, double trimSeconds, ClipTimeMap map,
                                    double timelineDuration, double pitchSemitones, boolean adjustPitch,
                                    java.util.function.DoubleUnaryOperator pitchCurve) {
        if (map == null || timelineDuration <= 0) return null;
        if (pitchCurve == null && map.isIdentity() && Math.abs(pitchSemitones) < 1e-6) return null;

        double maxPiece = Math.max(MAX_PIECE_SECONDS, timelineDuration / MAX_PIECES);
        List<ClipTimeMap.Piece> pieces = map.pieces(timelineDuration, maxPiece);
        if (pieces.isEmpty()) return null;
        double[] semis = null;
        if (pitchCurve != null) {
            // Cut every piece further so the pitch can step: a sub-piece's source span is the piece's, by its share of the time.
            List<ClipTimeMap.Piece> cut = new java.util.ArrayList<>();
            for (ClipTimeMap.Piece p : pieces) {
                int n = Math.max(1, (int) Math.ceil((p.b - p.a) / maxPiece));
                for (int j = 0; j < n; j++) {
                    double u0 = j / (double) n, u1 = (j + 1) / (double) n;
                    cut.add(new ClipTimeMap.Piece(p.a + (p.b - p.a) * u0, p.a + (p.b - p.a) * u1,
                            p.s0 + (p.s1 - p.s0) * u0, p.s0 + (p.s1 - p.s0) * u1));
                }
            }
            pieces = cut;
            semis = new double[pieces.size()];
            for (int i = 0; i < semis.length; i++) semis[i] = pitchCurve.applyAsDouble((pieces.get(i).a + pieces.get(i).b) / 2.0);
        }

        StringBuilder sb = new StringBuilder();
        if (pieces.size() == 1) {
            sb.append(inputLabel).append(cut(trimSeconds, pieces.get(0), semis == null ? pitchSemitones : semis[0], adjustPitch)).append(outputLabel).append(";\n");
            return sb.toString();
        }

        // an input pad can be read once: the pieces each need their own copy of the stream
        sb.append(inputLabel).append("asplit=").append(pieces.size());
        for (int i = 0; i < pieces.size(); i++) sb.append("[").append(stem).append("p").append(i).append("]");
        sb.append(";\n");
        for (int i = 0; i < pieces.size(); i++) {
            sb.append("[").append(stem).append("p").append(i).append("]").append(cut(trimSeconds, pieces.get(i), semis == null ? pitchSemitones : semis[i], adjustPitch))
                    .append("[").append(stem).append("q").append(i).append("];\n");
        }
        for (int i = 0; i < pieces.size(); i++) sb.append("[").append(stem).append("q").append(i).append("]");
        sb.append("concat=n=").append(pieces.size()).append(":v=0:a=1").append(outputLabel).append(";\n");
        return sb.toString();
    }

    /**
     * One cut at one speed: the source span from time 0. The pitch factor F is the semitones' ratio, times the speed when the speed
     * is allowed to change the pitch; the sound is played at F ({@code asetrate}, back at the common rate) and then time-stretched
     * ({@code atempo}) by speed / F so it still lasts what the speed says. With the pitch following the speed and no semitones this
     * is exactly the old varispeed cut.
     */
    private static String cut(double trimSeconds, ClipTimeMap.Piece piece, double semitones, boolean adjustPitch) {
        double speed = piece.speed();
        double ratio = Math.pow(2.0, semitones / 12.0);
        double factor = ratio * (adjustPitch ? speed : 1.0);
        StringBuilder sb = new StringBuilder(String.format(Locale.US, "atrim=start=%.6f:end=%.6f,asetpts=PTS-STARTPTS,aresample=%d",
                trimSeconds + piece.s0, trimSeconds + piece.s1, SAMPLE_RATE));
        if (Math.abs(factor - 1.0) > 1e-6 || adjustPitch) {
            long rate = Math.max(1L, Math.round(SAMPLE_RATE * factor));
            sb.append(String.format(Locale.US, ",asetrate=%d,aresample=%d", rate, SAMPLE_RATE));
        }
        sb.append(tempoChain(speed / factor));
        return sb.toString();
    }

    /** {@code atempo} stages for a tempo ratio (each stage keeps to 0.5 ... 2, which every FFmpeg build accepts). */
    static String tempoChain(double tempo) {
        if (!(tempo > 0) || Math.abs(tempo - 1.0) < 1e-6) return "";
        StringBuilder sb = new StringBuilder();
        double t = tempo;
        while (t > 2.0) { sb.append(",atempo=2.0"); t /= 2.0; }
        while (t < 0.5) { sb.append(",atempo=0.5"); t *= 2.0; }
        if (Math.abs(t - 1.0) > 1e-6) sb.append(String.format(Locale.US, ",atempo=%.6f", t));
        return sb.toString();
    }
}
