package com.vanvatcorporation.doubleclips;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Voice filters: a clip's sound through a short chain of plain stages (filters, echoes, a wobble, saturation...). The clip stores
 * {@code voiceFilter} (an id of {@link #ALL}) and {@code voiceFilterAmount} (0 ... 1). The table and the maths are the same on Android,
 * Desktop and iOS (VoiceFilter.swift): change one, change all.
 *
 * <p>The filter comes FIRST in the clip's chain (after noise reduction, before the volume, gain, pan and fades), because the saturation
 * depends on how loud its input is. The mixers run {@link Chain}; the FFmpeg audio graph gets {@link #ffmpeg}, where every stage is the
 * FFmpeg filter with the same formula. {@code pitch} is not a stage: it is added to the clip's own pitch (AudioFx.pitchAt).
 *
 * <p>Stages, in the order written: {@code hp f}, {@code lp f} (12 dB / octave), {@code pk f q dB}, {@code lo f dB}, {@code hi f dB}
 * (shelves), {@code echo ms:level,...} (repeats of its input, no feedback), {@code osc Hz depth} (times a sine), {@code trem Hz depth},
 * {@code drive k mix}, {@code crush levels mix}, {@code late ms} (right channel), {@code wide w}, {@code gain dB}, {@code pitch semitones}.
 */
public final class VoiceFilter {

    public final String id, name, vietnamese, group, stages;

    private VoiceFilter(String[] row) {
        id = row[0]; name = row[1]; vietnamese = row[2]; group = row[3]; stages = row[4];
    }

    /** id, name, Vietnamese name, group, stages. */
    private static final String[][] TABLE = {
            {"warm", "Warm Voice", "Giọng ấm", "clean", "lo 180 4; pk 3000 0.9 -2; lp 12000; gain -1.5"},
            {"clear", "Clear Speech", "Giọng rõ", "clean", "hp 100; pk 350 1 -3; pk 3200 0.9 4; hi 7500 3; gain 0"},
            {"morebass", "Extra Bass", "Thêm trầm", "clean", "lo 130 8; gain -2.5"},
            {"lessbass", "Cut the Bass", "Bớt trầm", "clean", "hp 260; hi 5000 1.5; gain 1.5"},
            {"close", "Close to the Mic", "Sát micro", "clean", "lo 200 5; pk 2600 1 2.5; drive 1.6 0.4; gain -4"},
            {"wide", "Wide Stereo", "Âm thanh rộng", "clean", "late 13; wide 1.35; gain -1"},
            {"phone", "Phone Call", "Cuộc gọi", "device", "hp 420; hp 420; pk 1500 0.8 4; lp 3100; lp 3100; drive 2 0.5; gain 1.5"},
            {"oldradio", "Old Radio", "Radio cũ", "device", "hp 480; hp 300; pk 1300 1.1 6; lp 2700; drive 4 0.7; trem 0.7 0.18; gain -3.5"},
            {"tape", "Worn Tape", "Băng cũ", "device", "lo 160 3; lp 5200; drive 1.8 0.5; trem 4.6 0.14; gain -3"},
            {"megaphone", "Street Megaphone", "Loa cầm tay", "device", "hp 650; hp 500; pk 1900 1.4 8; lp 3800; drive 6 0.8; echo 47:0.22; gain -6.5"},
            {"smalltv", "Little TV", "TV nhỏ", "device", "hp 280; pk 950 1.2 6; lp 4600; echo 7:0.3; gain -1"},
            {"walkie", "Walkie-Talkie", "Bộ đàm", "device", "hp 750; hp 500; lp 2500; lp 2800; crush 14 0.6; drive 4 0.6; gain 0"},
            {"console", "Game Console", "Máy chơi game", "device", "hp 200; crush 7 1; lp 6500; gain 0.5"},
            {"station", "Station Speaker", "Loa nhà ga", "device", "hp 350; pk 1600 1 5; lp 4300; drive 2.5 0.4; echo 130:0.42,270:0.3,430:0.18; gain -3"},
            {"smallroom", "Small Room", "Phòng nhỏ", "place", "echo 11:0.42,17:0.36,23:0.3; echo 29:0.3,41:0.24; lp 9000; gain -4.5"},
            {"hall", "Big Hall", "Hội trường", "place", "echo 31:0.5,47:0.44,71:0.38; echo 97:0.45,139:0.38; echo 211:0.4,307:0.3; lp 7500; gain -4.5"},
            {"stone", "Stone Temple", "Đền đá", "place", "echo 43:0.55,67:0.5,103:0.45; echo 149:0.5,223:0.45; echo 337:0.5,503:0.4; echo 761:0.35; lp 5600; gain -6"},
            {"canyon", "Canyon", "Hẻm núi", "place", "echo 390:0.5,780:0.27,1170:0.14; gain -2"},
            {"quickback", "Quick Echo", "Vọng nhanh", "place", "echo 115:0.5,230:0.22; gain -2"},
            {"nextdoor", "Next Door", "Phòng bên", "place", "lp 520; lp 700; echo 19:0.35; gain 1"},
            {"undersea", "Under the Sea", "Dưới biển", "place", "lp 640; lp 900; trem 0.9 0.4; echo 61:0.4,97:0.3; gain 1.5"},
            {"tiny", "Tiny Voice", "Giọng tí hon", "character", "pitch 7; hp 180; hi 6000 2; gain 1"},
            {"giant", "Gentle Giant", "Người khổng lồ", "character", "pitch -5; lo 150 4; gain -1"},
            {"robot", "Tin Robot", "Robot thiếc", "character", "osc 52 0.85; echo 6:0.5,12:0.3; hp 150; gain 4"},
            {"visitor", "Space Visitor", "Khách vũ trụ", "character", "pitch 3; osc 170 0.55; echo 85:0.35; hi 5000 3; gain 2.5"},
            {"monster", "Cave Monster", "Quái vật hang", "character", "pitch -8; lo 140 5; drive 3 0.6; osc 27 0.35; echo 71:0.35,113:0.25; gain -5"},
            {"ghost", "Pale Ghost", "Bóng ma", "character", "pitch 2; hp 380; trem 5.2 0.4; echo 83:0.55,167:0.45; echo 260:0.5,520:0.35; lp 6000; gain 1.5"},
            {"fan", "Desk Fan", "Quạt bàn", "character", "trem 13 0.8; echo 5:0.35; gain 1.5"},
            {"crowd", "Crowd of Me", "Đám đông tôi", "character", "pitch -1; echo 23:0.75,39:0.65,58:0.5; late 9; wide 1.25; gain -5"},
            {"dream", "Daydream", "Mơ màng", "character", "lp 5000; trem 0.45 0.3; echo 180:0.45,360:0.35; echo 61:0.4,89:0.35; wide 1.2; gain -1.5"},
    };

    public static final List<VoiceFilter> ALL;
    static {
        List<VoiceFilter> all = new ArrayList<>();
        for (String[] row : TABLE) all.add(new VoiceFilter(row));
        ALL = Collections.unmodifiableList(all);
    }

    /** The filter with this id; null for none, or for one a newer version of the app made (the clip then plays as it is). */
    public static VoiceFilter find(String id) {
        if (id == null || id.isEmpty()) return null;
        for (VoiceFilter f : ALL) if (f.id.equals(id)) return f;
        return null;
    }

    public static float amount(float a) { return Float.isNaN(a) ? 1f : Math.max(0f, Math.min(1f, a)); }

    public static boolean active(String id, float amount) { return amount(amount) > 0f && find(id) != null; }

    /** The semitones the filter adds to the clip's pitch. */
    public static float pitch(String id, float amount) {
        VoiceFilter f = find(id);
        if (f == null) return 0f;
        for (String s : f.stages.split(";")) {
            String[] w = s.trim().split(" ");
            if (w[0].equals("pitch")) return Float.parseFloat(w[1]) * amount(amount);
        }
        return 0f;
    }

    // ---- the stages at an amount ----------------------------------------------------------------------

    private static final int RATE = 44100;
    private static final double Q = 0.7071;

    /** One stage with its numbers already scaled by the amount. */
    private static final class Stage {
        final String kind;
        final double[] v;
        /** echo: delay (ms), level, delay, level... */
        Stage(String kind, double... v) { this.kind = kind; this.v = v; }
    }

    private static List<Stage> stagesOf(String id, float amount) {
        List<Stage> out = new ArrayList<>();
        VoiceFilter f = find(id);
        final double a = amount(amount);
        if (f == null || a <= 0) return out;
        for (String s : f.stages.split(";")) {
            String[] w = s.trim().split(" ");
            if (w[0].equals("pitch")) continue;
            if (w[0].equals("echo")) {
                String[] taps = w[1].split(",");
                double[] v = new double[taps.length * 2];
                for (int i = 0; i < taps.length; i++) {
                    String[] t = taps[i].split(":");
                    v[i * 2] = Double.parseDouble(t[0]);
                    v[i * 2 + 1] = Double.parseDouble(t[1]) * a;
                }
                out.add(new Stage("echo", v));
                continue;
            }
            double[] v = new double[w.length - 1];
            for (int i = 0; i < v.length; i++) v[i] = Double.parseDouble(w[i + 1]);
            switch (w[0]) {
                case "hp": v[0] = 10.0 * Math.pow(v[0] / 10.0, a); break;             // from "lets everything through"
                case "lp": v[0] = 20000.0 * Math.pow(v[0] / 20000.0, a); break;
                case "wide": v[0] = 1.0 + (v[0] - 1.0) * a; break;
                default: v[v.length - 1] *= a;                                          // dB, depth, mix, ms
            }
            out.add(new Stage(w[0], v));
        }
        return out;
    }

    private static String n(double v) { return String.format(Locale.US, "%.6f", v); }

    /** The same as FFmpeg filters for a clip of {@code seconds}, ending with a comma, or "" when there is nothing to do. */
    public static String ffmpeg(String id, float amount, double seconds) {
        List<Stage> stages = stagesOf(id, amount);
        if (stages.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("asetpts=PTS-STARTPTS,aresample=" + RATE + ",aformat=sample_fmts=fltp:channel_layouts=stereo,");
        for (Stage s : stages) {
            double[] v = s.v;
            switch (s.kind) {
                case "hp": sb.append("highpass=f=").append(n(v[0])).append(":t=q:w=").append(Q); break;
                case "lp": sb.append("lowpass=f=").append(n(v[0])).append(":t=q:w=").append(Q); break;
                case "pk": sb.append("equalizer=f=").append(n(v[0])).append(":t=q:w=").append(n(v[1])).append(":g=").append(n(v[2])); break;
                // (a shelf's width means sqrt(2) less in FFmpeg than in the cookbook)
                case "lo": sb.append("bass=f=").append(n(v[0])).append(":t=q:w=").append(Q / Math.sqrt(2)).append(":g=").append(n(v[1])); break;
                case "hi": sb.append("treble=f=").append(n(v[0])).append(":t=q:w=").append(Q / Math.sqrt(2)).append(":g=").append(n(v[1])); break;
                case "gain": sb.append("volume=").append(n(Math.pow(10, v[0] / 20))); break;
                case "echo": {
                    StringBuilder ms = new StringBuilder(), level = new StringBuilder();
                    for (int i = 0; i < v.length; i += 2) {
                        if (i > 0) { ms.append('|'); level.append('|'); }
                        ms.append(n(v[i]));
                        level.append(n(v[i + 1]));
                    }
                    sb.append("aecho=1:1:").append(ms).append(':').append(level);
                    break;
                }
                case "late": sb.append("adelay=0|").append((int) (v[0] * RATE / 1000)).append('S'); break;
                case "wide": both(sb, (n((1 + v[0]) / 2) + "*val(0)+(" + n((1 - v[0]) / 2) + ")*val(1)"),
                        (n((1 + v[0]) / 2) + "*val(1)+(" + n((1 - v[0]) / 2) + ")*val(0)")); break;
                case "osc": each(sb, "X*(" + n(1 - v[1]) + "+" + n(v[1]) + "*sin(2*PI*" + n(v[0]) + "*t))"); break;
                case "trem": each(sb, "X*(" + n(1 - v[1] / 2) + "+" + n(v[1] / 2) + "*sin(2*PI*" + n(v[0]) + "*t))"); break;
                case "drive": each(sb, n(1 - v[1]) + "*X+" + n(v[1] / Math.tanh(v[0])) + "*tanh(" + n(v[0]) + "*X)"); break;
                case "crush": each(sb, n(1 - v[1]) + "*X+" + n(v[1] / v[0]) + "*floor(" + n(v[0]) + "*X+0.5)"); break;
                default: continue;
            }
            sb.append(',');
        }
        // The echoes make the stream longer: it ends with the clip, as in the preview.
        return sb.append("atrim=duration=").append(n(Math.max(0.001, seconds))).append(',').toString();
    }

    private static void each(StringBuilder sb, String x) { both(sb, x.replace("X", "val(0)"), x.replace("X", "val(1)")); }

    /** c=same, not channel_layout=stereo: that hands on "2 channels" without a layout, and a frequency filter after it comes out wrong. */
    private static void both(StringBuilder sb, String left, String right) {
        sb.append("aeval=exprs='").append(left).append('|').append(right).append("':c=same,aformat=sample_fmts=fltp");
    }

    // ---- the same in the mixers -------------------------------------------------------------------------

    /** One clip's running filter. Not thread-safe: each player keeps its own. */
    public static final class Chain {
        private final String id;
        private final float amount;
        private final int rate;
        private final List<Unit> units = new ArrayList<>();
        private long next = Long.MIN_VALUE;

        private Chain(String id, float amount, int rate) {
            this.id = id;
            this.amount = amount;
            this.rate = rate;
            for (Stage s : stagesOf(id, amount)) units.add(new Unit(s, rate));
        }

        /** The chain for these settings: {@code old} when it still fits, a new one when they changed, null when there is no filter. */
        public static Chain keep(Chain old, String id, float amount, int rate) {
            if (!active(id, amount) || rate <= 0) return null;
            if (old != null && old.rate == rate && old.amount == amount && old.id.equals(id)) return old;
            return new Chain(id, amount, rate);
        }

        /**
         * Filters {@code frames} stereo frames of {@code lr} in place. {@code at}: the clip's frame number of the first one (a jump, such
         * as a seek, starts the echoes afresh). {@code full}: the value of full scale in {@code lr} (1, or 32768 for 16-bit numbers).
         */
        public void process(float[] lr, int frames, long at, float full) {
            if (next == Long.MIN_VALUE || Math.abs(at - next) > 2) {
                for (Unit u : units) u.clear();
                next = at;
            }
            for (Unit u : units) u.run(lr, frames, next, full);
            next += frames;
        }
    }

    private static final class Unit {
        private final char kind;
        private double b0, b1, b2, a1, a2;                                    // a filter
        private double l1, l2, r1, r2;
        private double p, q;                                                   // the numbers of the other stages
        private int[] delay;
        private float[] level, past;
        private int size, pos;

        Unit(Stage s, int rate) {
            final double[] v = s.v;
            char k = 0;
            switch (s.kind) {
                case "hp": case "lp": case "pk": case "lo": case "hi":
                    if (v[0] < rate * 0.49) { k = 'f'; design(s.kind, v, rate); }
                    break;
                case "gain": k = 'g'; p = Math.pow(10, v[0] / 20); break;
                case "wide": k = 'w'; p = (1 + v[0]) / 2; q = (1 - v[0]) / 2; break;
                case "osc": k = 'o'; p = 1 - v[1]; q = v[1]; b0 = 2 * Math.PI * v[0] / rate; break;
                case "trem": k = 'o'; p = 1 - v[1] / 2; q = v[1] / 2; b0 = 2 * Math.PI * v[0] / rate; break;
                case "drive": k = 'd'; p = 1 - v[1]; q = v[1] / Math.tanh(v[0]); b0 = v[0]; break;
                case "crush": k = 'c'; p = 1 - v[1]; q = v[1] / v[0]; b0 = v[0]; break;
                case "echo": case "late": {
                    k = s.kind.equals("echo") ? 'e' : 'l';
                    delay = new int[Math.max(1, v.length / 2)];
                    level = new float[delay.length];
                    for (int i = 0; i < delay.length; i++) {
                        delay[i] = (int) (v[i * 2] * rate / 1000);
                        level[i] = k == 'e' ? (float) v[i * 2 + 1] : 1f;
                        size = Math.max(size, delay[i] + 1);
                    }
                    past = new float[size * 2];
                    break;
                }
                default: break;
            }
            kind = k;
        }

        /** The usual audio-EQ-cookbook filters, which FFmpeg uses too. */
        private void design(String type, double[] v, int rate) {
            final boolean peak = type.equals("pk");
            final double w = 2 * Math.PI * v[0] / rate, c = Math.cos(w), al = Math.sin(w) / (2 * (peak ? v[1] : Q));
            final double A = Math.pow(10, (peak ? v[2] : type.equals("lo") || type.equals("hi") ? v[1] : 0) / 40), r = 2 * Math.sqrt(A) * al;
            double a0;
            switch (type) {
                case "hp": b0 = (1 + c) / 2; b1 = -(1 + c); b2 = b0; a0 = 1 + al; a1 = -2 * c; a2 = 1 - al; break;
                case "lp": b0 = (1 - c) / 2; b1 = 1 - c; b2 = b0; a0 = 1 + al; a1 = -2 * c; a2 = 1 - al; break;
                case "pk": b0 = 1 + al * A; b1 = -2 * c; b2 = 1 - al * A; a0 = 1 + al / A; a1 = -2 * c; a2 = 1 - al / A; break;
                case "lo":
                    b0 = A * ((A + 1) - (A - 1) * c + r); b1 = 2 * A * ((A - 1) - (A + 1) * c); b2 = A * ((A + 1) - (A - 1) * c - r);
                    a0 = (A + 1) + (A - 1) * c + r; a1 = -2 * ((A - 1) + (A + 1) * c); a2 = (A + 1) + (A - 1) * c - r; break;
                default:
                    b0 = A * ((A + 1) + (A - 1) * c + r); b1 = -2 * A * ((A - 1) + (A + 1) * c); b2 = A * ((A + 1) + (A - 1) * c - r);
                    a0 = (A + 1) - (A - 1) * c + r; a1 = 2 * ((A - 1) - (A + 1) * c); a2 = (A + 1) - (A - 1) * c - r;
            }
            b0 /= a0; b1 /= a0; b2 /= a0; a1 /= a0; a2 /= a0;
        }

        void clear() {
            l1 = l2 = r1 = r2 = 0;
            pos = 0;
            if (past != null) java.util.Arrays.fill(past, 0f);
        }

        void run(float[] x, int frames, long at, float full) {
            final int end = frames * 2;
            switch (kind) {
                case 'f':
                    for (int i = 0; i < end; i += 2) {
                        final double l = x[i], r = x[i + 1], yl = b0 * l + l1, yr = b0 * r + r1;
                        l1 = b1 * l - a1 * yl + l2; l2 = b2 * l - a2 * yl;
                        r1 = b1 * r - a1 * yr + r2; r2 = b2 * r - a2 * yr;
                        x[i] = (float) yl; x[i + 1] = (float) yr;
                    }
                    if (Math.abs(l1) + Math.abs(l2) + Math.abs(r1) + Math.abs(r2) < 1e-12) l1 = l2 = r1 = r2 = 0;   // silence stays cheap
                    break;
                case 'g':
                    for (int i = 0; i < end; i++) x[i] *= (float) p;
                    break;
                case 'w':
                    for (int i = 0; i < end; i += 2) {
                        final double l = x[i], r = x[i + 1];
                        x[i] = (float) (p * l + q * r); x[i + 1] = (float) (p * r + q * l);
                    }
                    break;
                case 'o':
                    for (int i = 0; i < frames; i++) {
                        final float g = (float) (p + q * Math.sin(b0 * (at + i)));
                        x[i * 2] *= g; x[i * 2 + 1] *= g;
                    }
                    break;
                case 'd':
                    for (int i = 0; i < end; i++) x[i] = (float) (p * x[i] + q * Math.tanh(b0 * x[i] / full) * full);
                    break;
                case 'c':
                    for (int i = 0; i < end; i++) x[i] = (float) (p * x[i] + q * Math.floor(b0 * x[i] / full + 0.5) * full);
                    break;
                case 'e':
                    for (int i = 0; i < end; i += 2) {
                        float l = x[i], r = x[i + 1];
                        past[pos * 2] = l; past[pos * 2 + 1] = r;
                        for (int k = 0; k < delay.length; k++) {
                            int from = pos - delay[k];
                            if (from < 0) from += size;
                            l += past[from * 2] * level[k]; r += past[from * 2 + 1] * level[k];
                        }
                        x[i] = l; x[i + 1] = r;
                        if (++pos == size) pos = 0;
                    }
                    break;
                case 'l':
                    for (int i = 0; i < end; i += 2) {
                        past[pos * 2] = x[i + 1];
                        int from = pos - delay[0];
                        if (from < 0) from += size;
                        x[i + 1] = past[from * 2];
                        if (++pos == size) pos = 0;
                    }
                    break;
                default:
                    break;
            }
        }
    }
}
