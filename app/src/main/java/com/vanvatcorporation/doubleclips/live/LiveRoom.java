package com.vanvatcorporation.doubleclips.live;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Editing a project together with others, live, as a guest of somebody who hosts it on the local network (the phones' side of Desktop's
 * LiveSession; iOS has the same class). Everything here runs on one thread, the {@link Loop}'s, except the network.
 * <p>
 * How it works: the project is a flat map ({@link LiveDoc}). It is compared with how it was after every edit; the difference is sent as one
 * change. So no feature needs to know about live editing. The host puts everybody's changes in one order and sends them to all;
 * {@link #confirmed} is that shared map. What is on screen is always confirmed plus {@link #pending} (my changes the host has not confirmed
 * yet), so my own edits never jump back. Undo takes back MY change only: an undo step is the reverse of the fields it changed.
 * <p>
 * The connection may drop: changes made meanwhile wait in {@code pending}. Leaving keeps what is needed to come back later
 * ({@link #FILE_NAME}), and what was edited in between is then sent as well.
 * Plain Java + Gson, no Android types.
 */
public final class LiveRoom {
    public enum State { CONNECTING, WAITING, LIVE, RECONNECTING, ENDED }
    /** Why it ended. */
    public enum End { LEFT, HOST_LEFT, RESTARTED, NO_ACCESS, TOO_LARGE, ERROR }
    public enum Trouble { NO_FILE, DISK_FULL, NO_ACCESS, LOST }

    public static final class Person {
        public final String id, name;
        public final boolean canEdit, me, host;
        Person(String id, String name, boolean canEdit, boolean me, boolean host) { this.id = id; this.name = name; this.canEdit = canEdit; this.me = me; this.host = host; }
    }

    /** The editor's thread. */
    public interface Loop {
        void post(Runnable r);
        void later(Runnable r, long millis);
    }

    /** The editor, as the session sees it. */
    public interface Screen {
        /** The project as its files would hold it now, every track and clip with its "uid". */
        JsonObject timeline();
        JsonObject settings();
        /** A finger is down: half a drag is not a change, and nothing may move under the finger. */
        boolean busy();
        /** Makes the editor show this project. {@code changed} is what differs from what it showed. A clip it cannot read stays as it was. */
        void show(LiveDoc.Project project, Set<String> clips, Map<String, JsonElement> changed);
        /** The media the project uses, by name: the file on this phone, or null when it is missing. */
        Map<String, File> media();
        /** Where missing media of this name goes; null when the name makes no sense. */
        File mediaTarget(String name);
        void mediaArrived(String name);
        void mediaTrouble(String name, Trouble what);
        /** State, people or {@link #canEdit} changed. */
        void changed();
        void ended(End why);
        double playhead();
        List<String> selection();
    }

    /** In the project's folder: which hosted project this is a copy of, and how it was when we left. */
    public static final String FILE_NAME = "live.json";
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final Gson OUT = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();   // null = remove
    private static final int MAX_CHANGE_CHARS = 600_000;      // the host refuses messages over 1 MB
    private static final long SILENCE_MILLIS = 60_000;        // the host speaks at least every 20 s
    private static final long TICK_MILLIS = 500, LOOK_MILLIS = 3000;

    private final LanLink link;
    private final File project;
    private final Screen screen;
    private final Loop loop;

    private State state = State.CONNECTING;
    private boolean canEdit;
    private List<Person> people = Collections.emptyList();
    private String myId = "";

    /** The shared map, as the host has it. */
    private TreeMap<String, JsonElement> confirmed = new TreeMap<>();
    /** My changes the host has not confirmed, by number, oldest first. */
    private final TreeMap<Long, TreeMap<String, JsonElement>> pending = new TreeMap<>();
    /** The editor's project as it was when last looked at. */
    private TreeMap<String, JsonElement> shadow;
    /** confirmed + pending, as last put into the editor. */
    private TreeMap<String, JsonElement> shown;
    private long nextNumber = 1;

    private LanLink.Line line;
    private int generation, retries;
    private boolean ready, needApply, dirty, applyPosted;
    private long lastHeard, lastLook;
    private String lastHere = "";
    private final Set<String> mediaBusy = new HashSet<>(), mediaFailed = new HashSet<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "live-media"); t.setDaemon(true); return t; });

    private static final class Change {
        final TreeMap<String, JsonElement> forward, back;
        Change(TreeMap<String, JsonElement> forward, TreeMap<String, JsonElement> back) { this.forward = forward; this.back = back; }
    }
    /** What each undo step changed. */
    private final Map<Object, Change> steps = new IdentityHashMap<>();
    /** My changes since the last undo step that went out before their step was recorded (typing in a panel: the step comes when it closes). */
    private Change loose = new Change(new TreeMap<>(), new TreeMap<>());

    public LiveRoom(LanLink link, File project, Screen screen, Loop loop) {
        this.link = link;
        this.project = project;
        this.screen = screen;
        this.loop = loop;
        canEdit = link.canEdit;
    }

    public State state() { return state; }
    public boolean isOn() { return state != State.ENDED; }
    public boolean canEdit() { return canEdit; }
    public List<Person> people() { return people; }
    public String host() { return link.host; }
    /** Nothing of mine is waiting and I see everything the others did (for tests). */
    boolean isSettled() { return state == State.LIVE && ready && pending.isEmpty() && !needApply; }
    TreeMap<String, JsonElement> sharedState() { return new TreeMap<>(confirmed); }

    // ---- start / leave -------------------------------------------------------------------------------------

    /** The id of the hosted project that the project in {@code folder} is a copy of, or null. */
    public static String linkedId(File folder) {
        JsonObject o = load(folder);
        return o != null && o.has("id") && o.get("id").isJsonPrimitive() ? o.get("id").getAsString() : null;
    }

    /** Marks a new, empty project as the copy of a hosted one. */
    public static void link(File folder, LanLink link) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("v", 1);
        o.addProperty("id", link.id);
        save(folder, o);
    }

    private static JsonObject load(File folder) {
        File f = new File(folder, FILE_NAME);
        if (!f.isFile()) return null;
        try (InputStreamReader in = new InputStreamReader(new FileInputStream(f), UTF_8)) { return JsonParser.parseReader(in).getAsJsonObject(); }
        catch (IOException | RuntimeException e) { return null; }
    }

    private static void save(File folder, JsonObject o) throws IOException {
        File f = new File(folder, FILE_NAME), tmp = new File(folder, FILE_NAME + ".tmp");
        try (OutputStreamWriter out = new OutputStreamWriter(new FileOutputStream(tmp), UTF_8)) { OUT.toJson(o, out); }
        if (!tmp.renameTo(f)) { tmp.delete(); throw new IOException("Could not write " + f); }
    }

    public void start() {
        shadow = flat();
        shown = new TreeMap<>(shadow);
        JsonObject was = load(project);
        if (canEdit && was != null && link.id.equals(linkedId(project)) && was.has("base") && was.get("base").isJsonObject()) {
            // What I did while away, for a room that went on without me.
            TreeMap<String, JsonElement> mine = was.has("unsent") && was.get("unsent").isJsonObject() ? map(was.getAsJsonObject("unsent")) : new TreeMap<>();
            TreeMap<String, JsonElement> base = map(was.getAsJsonObject("base"));
            TreeMap<String, JsonElement> since = LiveDoc.diff(base, shadow);
            LiveDoc.completeObjects(since, shadow, base);
            for (Map.Entry<String, JsonElement> e : since.entrySet()) {
                if (e.getValue().isJsonNull() && e.getKey().indexOf('/', 2) < 0) mine.subMap(e.getKey() + "/", e.getKey() + "0").clear();   // made and removed while away
                mine.put(e.getKey(), e.getValue());
            }
            queue(mine);
        }
        screen.changed();
        loop.later(this::tick, TICK_MILLIS);
        connect();
    }

    /** Leaves the room. The project stays here as a copy that can join again. */
    public void leave() { end(End.LEFT); }

    private void end(End why) {
        if (state == State.ENDED) return;
        boolean knew = shared();
        if (knew) { applyIfNeeded(); capture(); }              // what arrived together with the goodbye is not on screen yet
        remember();
        generation++;
        if (line != null) { line.close(); line = null; }       // what is waiting goes out before the goodbye
        worker.shutdownNow();
        state = State.ENDED;
        people = Collections.emptyList();
        steps.clear();
        screen.ended(why);
    }

    /** Writes down how things are, so that coming back (after the app was closed, too) sends only what I changed. */
    public void remember() {
        if (!shared()) return;                                  // nothing came yet: what is written from the last time still holds
        JsonObject o = new JsonObject(), unsent = new JsonObject();
        for (Map<String, JsonElement> p : pending.values()) for (Map.Entry<String, JsonElement> e : p.entrySet()) {
            if (e.getValue().isJsonNull() && e.getKey().indexOf('/', 2) < 0) for (String k : new ArrayList<>(unsent.keySet())) if (k.startsWith(e.getKey() + "/")) unsent.remove(k);
            unsent.add(e.getKey(), e.getValue());
        }
        o.addProperty("v", 1);
        o.addProperty("id", link.id);
        o.add("base", json(shadow));
        o.add("unsent", unsent);
        try { save(project, o); } catch (IOException ignored) { /* the disk is full: coming back then takes the host's version */ }
    }

    /** The host's project has been on screen. */
    private boolean shared() { return !confirmed.isEmpty(); }

    // ---- connection ----------------------------------------------------------------------------------------

    private void connect() {
        final int g = ++generation;
        ready = false;
        lastHeard = System.currentTimeMillis();
        link.open(l -> loop.post(() -> { if (g == generation) line = l; else l.abort(); }), new LanLink.Ears() {
            @Override public void text(String message) {
                final JsonObject m = JsonParser.parseString(message).getAsJsonObject();
                loop.post(() -> { if (g == generation) heard(m); });
            }
            @Override public void gone(int status) { loop.post(() -> { if (g == generation) lost(status); }); }
        });
    }

    private void lost(int status) {
        if (status == 401 || status == 503) { end(End.RESTARTED); return; }   // hosting ended or was started again: only the new code lets us in
        line = null;
        generation++;
        ready = false;
        people = Collections.emptyList();
        state = shared() ? State.RECONNECTING : State.CONNECTING;
        screen.changed();
        final int g = generation;
        long wait = Math.min(30_000, 1000L << Math.min(retries++, 5)) + (long) (Math.random() * 500);
        loop.later(() -> { if (g == generation) connect(); }, wait);
    }

    /** The app is on screen again: the system may have cut the connection without a word. */
    public void wake() {
        if (!isOn() || state == State.CONNECTING || line != null && System.currentTimeMillis() - lastHeard < 25_000) return;
        retries = 0;
        drop();
    }

    private void drop() { if (line != null) line.abort(); lost(0); }

    private void heard(JsonObject m) {
        lastHeard = System.currentTimeMillis();
        try {
            switch (m.get("t").getAsString()) {
                case "welcome":
                    myId = m.get("you").getAsString();
                    setCanEdit(m.get("canEdit").getAsBoolean());
                    if (!shared()) { state = State.WAITING; screen.changed(); }
                    break;
                case "role": setCanEdit(m.get("canEdit").getAsBoolean()); break;
                case "state": gotState(m.getAsJsonObject("state")); break;
                case "op": gotChange(m); break;
                case "peers": gotPeople(m.getAsJsonArray("peers")); break;
                case "error": {
                    String code = m.get("code").getAsString();
                    if (code.equals("too_fast")) drop();
                    else end(code.equals("host_left") ? End.HOST_LEFT : code.equals("no_access") ? End.NO_ACCESS : code.equals("too_large") ? End.TOO_LARGE : End.ERROR);
                    break;
                }
                default: break;
            }
        } catch (NullPointerException | ClassCastException | IllegalStateException | NumberFormatException e) { if (isOn()) drop(); }   // not a message we understand
    }

    private void setCanEdit(boolean edit) {
        if (canEdit && !edit) pending.clear();
        if (canEdit != edit) { canEdit = edit; screen.changed(); }
        soon();
    }

    private void gotState(JsonObject all) {
        confirmed = map(all);
        retries = 0;
        state = State.LIVE;
        if (!ready) {
            ready = true;
            if (canEdit) for (Map.Entry<Long, TreeMap<String, JsonElement>> p : pending.entrySet()) sendChange(p.getKey(), p.getValue());   // made while away
        }
        mediaBusy.removeAll(mediaFailed);                      // what failed before the connection came back is tried again
        mediaFailed.clear();
        needApply = true;
        applyIfNeeded();
        shareMedia();
        screen.changed();
    }

    private void gotChange(JsonObject m) {
        LiveDoc.apply(confirmed, map(m.getAsJsonObject("set")));
        if (m.get("from").getAsString().equals(myId)) pending.remove(m.get("n").getAsLong());
        soon();
    }

    /** Several changes that arrive together are drawn once. */
    private void soon() {
        needApply = true;
        if (applyPosted) return;
        applyPosted = true;
        loop.post(() -> { applyPosted = false; applyIfNeeded(); });
    }

    private void gotPeople(JsonArray list) {
        List<Person> now = new ArrayList<>();
        for (JsonElement e : list) {
            JsonObject p = e.getAsJsonObject();
            String id = p.get("id").getAsString();
            now.add(new Person(id, "@" + LanLink.clean(p.get("name").getAsString(), 40).replaceFirst("^@", ""), p.get("canEdit").getAsBoolean(), id.equals(myId), p.has("host") && p.get("host").getAsBoolean()));
        }
        people = now;
        screen.changed();
    }

    private void tick() {
        if (!isOn()) return;
        loop.later(this::tick, TICK_MILLIS);
        long now = System.currentTimeMillis();
        if (line != null && now - lastHeard > SILENCE_MILLIS) { drop(); return; }
        if (needApply) applyIfNeeded();
        else if (dirty || now - lastLook > LOOK_MILLIS) capture();   // not every edit announces itself
        if (state != State.LIVE || people.size() < 2) return;
        JsonObject here = new JsonObject();
        here.addProperty("t", "here");
        here.addProperty("playhead", screen.playhead());
        JsonArray sel = new JsonArray();
        for (String uid : screen.selection()) if (sel.size() < 50) sel.add(uid);
        here.add("sel", sel);
        String text = here.toString();
        if (!text.equals(lastHere)) { lastHere = text; send(text); }
    }

    private void send(String text) { if (line != null) line.send(text); }

    private static JsonObject json(Map<String, JsonElement> set) {
        JsonObject o = new JsonObject();
        for (Map.Entry<String, JsonElement> e : set.entrySet()) o.add(e.getKey(), e.getValue());
        return o;
    }

    private static TreeMap<String, JsonElement> map(JsonObject o) {
        TreeMap<String, JsonElement> m = new TreeMap<>();
        for (Map.Entry<String, JsonElement> e : o.entrySet()) m.put(e.getKey(), e.getValue());
        return m;
    }


    private void sendChange(long number, Map<String, JsonElement> set) {
        JsonObject o = new JsonObject();
        o.addProperty("t", "op");
        o.addProperty("n", number);
        o.add("set", json(set));
        send(OUT.toJson(o));
    }

    // ---- my changes ----------------------------------------------------------------------------------------

    private TreeMap<String, JsonElement> flat() { return LiveDoc.flatten(screen.timeline(), screen.settings()); }

    /** Something was probably edited (a finger was lifted, the project was saved). */
    public void touched() { dirty = true; }

    /** Compares the project with how it was and queues the difference; null when nothing changed. */
    private Change capture() { return capture(false); }

    /** {@code step}: an undo step was just carried out or is about to be taken back, whatever the finger does. */
    private Change capture(boolean step) {
        if (!shared() || (screen.busy() && !step)) return null;
        dirty = false;
        lastLook = System.currentTimeMillis();
        TreeMap<String, JsonElement> now = flat();
        TreeMap<String, JsonElement> set = LiveDoc.diff(shadow, now);
        for (java.util.Iterator<String> i = set.keySet().iterator(); i.hasNext(); ) if (!allowed(i.next())) i.remove();
        if (set.isEmpty()) return null;
        if (!canEdit) {                                         // only watching: put it back
            shadow = now;
            shown = new TreeMap<>(now);
            soon();
            return null;
        }
        LiveDoc.completeObjects(set, now, shown);
        Change change = new Change(set, LiveDoc.diff(now, shadow));
        shadow = now;
        LiveDoc.apply(shown, set);
        queue(set);
        shareMedia();
        loose.forward.putAll(change.forward);
        for (Map.Entry<String, JsonElement> k : change.back.entrySet()) if (!loose.back.containsKey(k.getKey())) loose.back.put(k.getKey(), k.getValue());
        return change;
    }

    private static boolean allowed(String key) {
        if (key.length() > 512) return false;
        for (int i = 0; i < key.length(); i++) if (Character.isISOControl(key.charAt(i))) return false;
        return true;
    }

    private void queue(TreeMap<String, JsonElement> set) {
        TreeMap<String, JsonElement> part = new TreeMap<>();
        long chars = 0;
        for (Map.Entry<String, JsonElement> k : set.entrySet()) {   // sorted, so a clip's own key is sent before its fields
            long size = k.getKey().length() + k.getValue().toString().length() + 8L;
            if (chars + size > MAX_CHANGE_CHARS && !part.isEmpty()) { queuePart(part); part = new TreeMap<>(); chars = 0; }
            part.put(k.getKey(), k.getValue());
            chars += size;
        }
        if (!part.isEmpty()) queuePart(part);
    }

    private void queuePart(TreeMap<String, JsonElement> part) {
        long n = nextNumber++;
        pending.put(n, part);
        if (ready) sendChange(n, part);
    }

    // ---- everybody's changes -------------------------------------------------------------------------------

    private void applyIfNeeded() {
        if (!isOn() || !needApply || !shared() || screen.busy()) return;   // the tick comes back to it when the finger is lifted
        capture();
        needApply = false;
        TreeMap<String, JsonElement> target = new TreeMap<>(confirmed);
        for (TreeMap<String, JsonElement> mine : pending.values()) LiveDoc.apply(target, mine);
        put(target);
        fetchMedia();
    }

    /** Makes the editor show {@code target}; only what differs is touched. */
    private void put(TreeMap<String, JsonElement> target) {
        TreeMap<String, JsonElement> was = new TreeMap<>(shown), will = new TreeMap<>(target);
        was.subMap("m/", "m0").clear();
        will.subMap("m/", "m0").clear();
        shown = target;
        TreeMap<String, JsonElement> changed = LiveDoc.diff(was, will);
        if (changed.isEmpty()) return;
        screen.show(LiveDoc.build(target), LiveDoc.clipsOf(changed), changed);
        shadow = flat();
    }

    // ---- undo: only what I did -----------------------------------------------------------------------------

    /** An undo step was carried out (not undone or redone). */
    public void stepDone(Object step) {
        Change before = new Change(new TreeMap<>(loose.forward), new TreeMap<>(loose.back)), c = capture(true);
        loose = new Change(new TreeMap<>(), new TreeMap<>());
        if (c == null) {
            if (!before.forward.isEmpty()) steps.put(step, before);   // all of it was sent already
            return;
        }
        // The rest of the same edit: earlier changes of the clips and tracks this step changed (not of those it added or removed).
        Set<String> items = new HashSet<>();
        for (String k : c.forward.keySet()) { String item = LiveDoc.itemOf(k); if (item != null && !c.forward.containsKey(item)) items.add(item); }
        for (Map.Entry<String, JsonElement> k : before.forward.entrySet()) if (items.contains(LiveDoc.itemOf(k.getKey())) && !c.forward.containsKey(k.getKey())) c.forward.put(k.getKey(), k.getValue());
        for (Map.Entry<String, JsonElement> k : before.back.entrySet()) if (items.contains(LiveDoc.itemOf(k.getKey()))) c.back.put(k.getKey(), k.getValue());
        steps.put(step, c);
    }

    /** Takes back what a step changed, or does it again. False when it is not known what that was: then the step itself has to do it. */
    public boolean replay(Object step, boolean back) {
        capture(true);
        if (!canEdit) return true;
        Change c = steps.get(step);
        if (c == null) { dirty = true; return false; }
        TreeMap<String, JsonElement> target = new TreeMap<>(shown), before = shown;
        LiveDoc.apply(target, back ? c.back : c.forward);
        put(target);
        TreeMap<String, JsonElement> sent = LiveDoc.diff(before, target);
        if (!sent.isEmpty()) queue(sent);
        fetchMedia();
        return true;
    }

    // ---- media ---------------------------------------------------------------------------------------------

    /** Files the project uses that the host lacks, one after the other. */
    private void shareMedia() {
        if (!ready || !canEdit) return;
        for (Map.Entry<String, File> f : screen.media().entrySet()) {
            final String name = f.getKey(), key = "m/" + name;
            final File file = f.getValue();
            if (file == null || confirmed.containsKey(key) || !allowed(key) || !mediaBusy.add(key)) continue;
            worker.execute(() -> {
                try {
                    final JsonObject entry = link.upload(file);
                    loop.post(() -> {
                        if (!isOn() || !canEdit) return;
                        TreeMap<String, JsonElement> set = new TreeMap<>();
                        set.put(key, entry);
                        LiveDoc.apply(shown, set);
                        queue(set);
                    });
                } catch (IOException | RuntimeException e) { mediaTrouble(name, key, e); }
            });
        }
    }

    /** Files the others added that this phone lacks. */
    private void fetchMedia() {
        for (Map.Entry<String, File> f : screen.media().entrySet()) {
            if (f.getValue() != null) continue;
            final String name = f.getKey();
            JsonElement entry = shown.get("m/" + name);
            final File target = screen.mediaTarget(name);
            final String key = "get " + name + entry;
            if (target == null || entry == null || !entry.isJsonObject() || !mediaBusy.add(key)) continue;
            final JsonObject copy = entry.getAsJsonObject().deepCopy();
            worker.execute(() -> {
                try {
                    link.download(copy, target);
                    loop.post(() -> { if (isOn()) screen.mediaArrived(name); });
                } catch (IOException | RuntimeException e) { mediaTrouble(name, key, e); }
            });
        }
    }

    private void mediaTrouble(final String name, final String key, Exception e) {
        int status = e instanceof LanLink.Refused ? ((LanLink.Refused) e).status : 0;
        final Trouble what = status == 404 ? Trouble.NO_FILE : status == 507 ? Trouble.DISK_FULL : status == 403 ? Trouble.NO_ACCESS : Trouble.LOST;
        loop.post(() -> { if (isOn()) { mediaFailed.add(key); screen.mediaTrouble(name, what); } });
    }

    /** The names of the others in the room. */
    public Collection<String> others() {
        Set<String> out = new java.util.LinkedHashSet<>();
        for (Person p : people) if (!p.me) out.add(p.name);
        return out;
    }
}
