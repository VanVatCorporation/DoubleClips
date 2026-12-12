package com.vanvatcorporation.doubleclips;

import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Timeline;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Track;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Advanced editing (experimental): RENDER scripts. A Script clip holds a {@link Script}; while a frame is being computed every
 * Script clip under the playhead runs, in track order, and the values it writes are kept in a throw-away table for that frame only.
 * {@code AnimatedProperty.getValueAtTime} reads that table, so preview and export see the same values and the project itself is
 * never edited: delete the Script clip and everything is as it was.
 *
 * What a script can reach (the property registry): {@code this}, {@code timeline}, {@code timeline.track(n)}, {@code track.clipAt(t)}
 * and clips with their listed properties. Nothing else exists; there is no reflection.
 */
public final class ScriptFrame {
    private ScriptFrame() {}

    /** Names a script sees besides the objects: seconds into the script clip, that times fps, its length, 0..1 progress, project fps. */
    public static final Set<String> NAMES = new HashSet<>(Arrays.asList("time", "frame", "duration", "progress", "fps", "this", "timeline"));

    /** The clip properties a render script may read and write: registry name -> value type. */
    public static final Map<String, ValueType> PROPERTIES = new LinkedHashMap<>();
    static {
        PROPERTIES.put("posX", ValueType.PosX);
        PROPERTIES.put("posY", ValueType.PosY);
        PROPERTIES.put("rot", ValueType.Rot);
        PROPERTIES.put("scaleX", ValueType.ScaleX);
        PROPERTIES.put("scaleY", ValueType.ScaleY);
        PROPERTIES.put("pivotX", ValueType.PivotX);
        PROPERTIES.put("pivotY", ValueType.PivotY);
        PROPERTIES.put("opacity", ValueType.Opacity);
        PROPERTIES.put("hue", ValueType.Hue);
        PROPERTIES.put("saturation", ValueType.Saturation);
        PROPERTIES.put("brightness", ValueType.Brightness);
        PROPERTIES.put("temperature", ValueType.Temperature);
    }

    /** The last error of each Script clip (cleared when it runs fine), for the editor to show. */
    public static final Map<Clip, String> errors = new ConcurrentHashMap<>();

    private static final class Frame {
        final Timeline timeline;
        final float t;
        final IdentityHashMap<Clip, EnumMap<ValueType, Float>> committed = new IdentityHashMap<>();
        IdentityHashMap<Clip, EnumMap<ValueType, Float>> pending;   // the script that is running now
        final IdentityHashMap<Clip, ClipHost> clipHosts = new IdentityHashMap<>();
        final IdentityHashMap<Track, TrackHost> trackHosts = new IdentityHashMap<>();
        TimelineHost timelineHost;
        Frame(Timeline timeline, float t) { this.timeline = timeline; this.t = t; }
    }

    private static final ThreadLocal<Frame> CURRENT = new ThreadLocal<>();

    // ---- the hook ---------------------------------------------------------------------------------------------

    /** The value a render script gave this property for the frame being computed on this thread, or null. */
    public static Float override(Clip clip, ValueType type) {
        Frame f = CURRENT.get();
        if (f == null) return null;
        if (f.pending != null) {
            EnumMap<ValueType, Float> m = f.pending.get(clip);
            if (m != null) { Float v = m.get(type); if (v != null) return v; }
        }
        EnumMap<ValueType, Float> m = f.committed.get(clip);
        return m == null ? null : m.get(type);
    }

    /**
     * Runs every Script clip under t, in track order, and keeps what they wrote until {@link #end()}. Does nothing when Advanced
     * editing is off or the timeline has no Script clip. A script that fails writes nothing at all (all or nothing) and its error
     * is kept in {@link #errors}.
     */
    public static void begin(Timeline timeline, float t) {
        CURRENT.remove();
        if (!Formulas.enabled || timeline == null || timeline.tracks == null) return;
        Frame f = null;
        for (Track track : timeline.tracks) {
            if (track == null || track.clips == null) continue;
            for (Clip c : track.clips) {
                if (c == null || c.type != ClipType.SCRIPT || c.scriptSource == null || c.scriptSource.trim().isEmpty()) continue;
                if (t < c.startTime || t >= c.startTime + c.duration) continue;
                if (f == null) { f = new Frame(timeline, t); CURRENT.set(f); }
                runOne(f, c);
            }
        }
    }

    public static void end() { CURRENT.remove(); }

    private static void runOne(Frame f, Clip c) {
        f.pending = new IdentityHashMap<>();
        try {
            Script s = compiled(c.scriptSource);
            double fps = Math.max(1, Formulas.fps), local = Math.max(0, f.t - c.startTime), dur = c.duration;
            Map<String, Object> vars = new HashMap<>();
            vars.put("time", local);
            vars.put("frame", (double) Math.round(local * fps));
            vars.put("duration", dur);
            vars.put("progress", dur > 0 ? Math.max(0, Math.min(1, local / dur)) : 0.0);
            vars.put("fps", fps);
            vars.put("this", clipHost(f, c));
            vars.put("timeline", timelineHost(f));
            s.run(vars);
            for (Map.Entry<Clip, EnumMap<ValueType, Float>> e : f.pending.entrySet()) {
                EnumMap<ValueType, Float> m = f.committed.get(e.getKey());
                if (m == null) f.committed.put(e.getKey(), m = new EnumMap<>(ValueType.class));
                m.putAll(e.getValue());
            }
            errors.remove(c);
        } catch (Script.ScriptException e) {
            errors.put(c, e.getMessage());
        } finally {
            f.pending = null;
        }
    }

    /** Checks a script against the registry without a project: syntax and unknown names. Returns null when fine, else the message. */
    public static String check(String source) {
        try {
            Script s = Script.compile(source);
            java.util.List<String> unknown = s.unknownNames(NAMES);
            if (!unknown.isEmpty()) return "Unknown name '" + unknown.get(0) + "'. Use time, frame, duration, progress, fps, this or timeline.";
            return null;
        } catch (Script.ScriptException e) { return e.getMessage(); }
    }

    /** Runs one Script clip at t without keeping anything (nothing is ever written to the project): null when it ran fine, else the error. */
    public static String dryRun(Timeline timeline, Clip scriptClip, float t) {
        Frame saved = CURRENT.get();
        Frame f = new Frame(timeline, t);
        CURRENT.set(f);
        try {
            runOne(f, scriptClip);
            return errors.get(scriptClip);
        } finally {
            if (saved == null) CURRENT.remove(); else CURRENT.set(saved);
        }
    }

    private static final Map<String, Script> CACHE = new LinkedHashMap<String, Script>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Script> e) { return size() > 64; }
    };

    private static Script compiled(String source) throws Script.ScriptException {
        synchronized (CACHE) {
            Script s = CACHE.get(source);
            if (s == null) { s = Script.compile(source); CACHE.put(source, s); }
            return s;
        }
    }

    // ---- the property registry: objects a script can reach ---------------------------------------------------------

    private static ClipHost clipHost(Frame f, Clip c) {
        ClipHost h = f.clipHosts.get(c);
        if (h == null) f.clipHosts.put(c, h = new ClipHost(f, c));
        return h;
    }

    private static TrackHost trackHost(Frame f, Track t) {
        TrackHost h = f.trackHosts.get(t);
        if (h == null) f.trackHosts.put(t, h = new TrackHost(f, t));
        return h;
    }

    private static TimelineHost timelineHost(Frame f) {
        if (f.timelineHost == null) f.timelineHost = new TimelineHost(f);
        return f.timelineHost;
    }

    private static Expression.ExprException err(String m) { return new Expression.ExprException(m, -1); }

    private static double number(Object[] a, int i, String fn) throws Expression.ExprException {
        if (i >= a.length || !(a[i] instanceof Double)) throw err(fn + "() needs a number.");
        return (Double) a[i];
    }

    private static final class TimelineHost implements Expression.Host {
        final Frame f;
        TimelineHost(Frame f) { this.f = f; }
        public String hostType() { return "timeline"; }
        public Object get(String n) throws Expression.ExprException {
            switch (n) {
                case "time": return (double) f.t;
                case "duration": return (double) f.timeline.duration;
                case "trackCount": return (double) f.timeline.tracks.size();
                default: throw err("timeline has no property '" + n + "'.");
            }
        }
        public void set(String n, Object v) throws Expression.ExprException {
            throw err(PROPS_ONLY_CLIPS);
        }
        public Object call(String n, Object[] a) throws Expression.ExprException {
            if (n.equals("track")) {
                int i = (int) Math.floor(number(a, 0, "track"));
                if (i < 0 || i >= f.timeline.tracks.size()) throw err("There is no track " + i + " (tracks count from 0, there are " + f.timeline.tracks.size() + ").");
                return trackHost(f, f.timeline.tracks.get(i));
            }
            if (n.equals("clipNamed")) {
                if (a.length != 1 || !(a[0] instanceof String)) throw err("clipNamed() needs a name.");
                for (Track tr : f.timeline.tracks) for (Clip c : tr.clips)
                    if (c != null && c.type != ClipType.SCRIPT && a[0].equals(c.getClipName())) return clipHost(f, c);
                return null;
            }
            throw err("timeline has no method '" + n + "'.");
        }
    }

    private static final String PROPS_ONLY_CLIPS = "Only the listed properties of a clip can be changed.";

    private static final class TrackHost implements Expression.Host {
        final Frame f;
        final Track track;
        TrackHost(Frame f, Track track) { this.f = f; this.track = track; }
        public String hostType() { return "track"; }
        public Object get(String n) throws Expression.ExprException {
            switch (n) {
                case "index": return (double) track.timelineIndex;
                case "count": return (double) track.clips.size();
                default: throw err("track has no property '" + n + "'.");
            }
        }
        public void set(String n, Object v) throws Expression.ExprException { throw err(PROPS_ONLY_CLIPS); }
        public Object call(String n, Object[] a) throws Expression.ExprException {
            if (n.equals("clipAt")) {
                double t = number(a, 0, "clipAt");
                for (Clip c : track.clips)
                    if (c != null && c.type != ClipType.SCRIPT && t >= c.startTime && t < c.startTime + c.duration) return clipHost(f, c);
                return null;
            }
            if (n.equals("clip")) {
                int i = (int) Math.floor(number(a, 0, "clip"));
                java.util.List<Clip> sorted = new java.util.ArrayList<>();
                for (Clip c : track.clips) if (c != null && c.type != ClipType.SCRIPT) sorted.add(c);
                sorted.sort((x, y) -> Float.compare(x.startTime, y.startTime));
                if (i < 0 || i >= sorted.size()) throw err("There is no clip " + i + " on this track (clips count from 0, there are " + sorted.size() + ").");
                return clipHost(f, sorted.get(i));
            }
            throw err("track has no method '" + n + "'.");
        }
    }

    private static final class ClipHost implements Expression.Host {
        final Frame f;
        final Clip clip;
        ClipHost(Frame f, Clip clip) { this.f = f; this.clip = clip; }
        public String hostType() { return clip.type == ClipType.SCRIPT ? "script clip" : "clip"; }
        public Object get(String n) throws Expression.ExprException {
            switch (n) {
                case "name": return clip.getClipName() == null ? "" : clip.getClipName();
                case "start": return (double) clip.startTime;
                case "duration": return (double) clip.duration;
                case "end": return (double) (clip.startTime + clip.duration);
                case "track": return (double) clip.trackIndex;
                case "type": return clip.type.name().toLowerCase(java.util.Locale.ROOT);
                case "localTime": return (double) (f.t - clip.startTime);
                case "progress": return clip.duration > 0 ? (double) Math.max(0f, Math.min(1f, (f.t - clip.startTime) / clip.duration)) : 0.0;
                case "text": return clip.textContent == null ? "" : clip.textContent;
                default:
            }
            ValueType vt = property(n);
            return (double) clip.keyframes.getValueAtTime(clip, f.t, vt);
        }
        public void set(String n, Object v) throws Expression.ExprException {
            ValueType vt = property(n);
            if (!(v instanceof Double)) throw err(n + " must be a number.");
            double d = (Double) v;
            if (Double.isNaN(d) || Double.isInfinite(d)) throw err(n + " must be a finite number.");
            if (f.pending == null) throw err("Nothing can be changed here.");
            EnumMap<ValueType, Float> m = f.pending.get(clip);
            if (m == null) f.pending.put(clip, m = new EnumMap<>(ValueType.class));
            m.put(vt, (float) d);
        }
        private ValueType property(String n) throws Expression.ExprException {
            ValueType vt = PROPERTIES.get(n);
            if (vt == null || clip.type == ClipType.SCRIPT) {
                if (isReadOnly(n)) throw err("'" + n + "' is read-only.");
                throw err(hostType() + " has no property '" + n + "'.");
            }
            return vt;
        }
        private static boolean isReadOnly(String n) {
            return n.equals("name") || n.equals("start") || n.equals("duration") || n.equals("end") || n.equals("track") || n.equals("type")
                    || n.equals("localTime") || n.equals("progress") || n.equals("text");
        }
        public Object call(String n, Object[] a) throws Expression.ExprException { throw err("clip has no method '" + n + "'."); }
    }
}
