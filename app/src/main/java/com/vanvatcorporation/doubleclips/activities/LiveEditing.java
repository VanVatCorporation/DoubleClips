package com.vanvatcorporation.doubleclips.activities;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RelativeLayout;
import android.widget.TextView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.annotations.Expose;
import com.vanvatcorporation.doubleclips.MediaLinks;
import com.vanvatcorporation.doubleclips.ProjectGson;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.UnknownKeysHolder;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Track;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoSettings;
import com.vanvatcorporation.doubleclips.commands.CommandManager;
import com.vanvatcorporation.doubleclips.commands.base.CommandUtils;
import com.vanvatcorporation.doubleclips.live.LanLink;
import com.vanvatcorporation.doubleclips.live.LiveDoc;
import com.vanvatcorporation.doubleclips.live.LiveRoom;
import com.vanvatcorporation.doubleclips.manager.LoggingManager;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The editor's side of live editing on the local network: it turns the timeline into JSON and back for {@link LiveRoom}, and shows who is
 * there. One per open editor that was opened by joining ("Join on this network" on the Home screen).
 */
final class LiveEditing implements LiveRoom.Screen, LiveRoom.Loop {
    /** Joined on the Home screen, waiting for its editor to open: by project folder. */
    private static final Map<String, LanLink> JOINED = new HashMap<>();
    private static LiveEditing current;

    private final EditingActivity editor;
    private final LanLink link;
    private final LiveRoom room;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean finger;
    private TextView chip;
    private boolean previewStale, previewRebuild, refreshPosted;

    static void joined(String projectPath, LanLink link) { JOINED.put(new File(projectPath).getAbsolutePath(), link); }

    static LiveEditing startIfJoined(EditingActivity editor) {
        LanLink link = JOINED.remove(new File(editor.project().getProjectPath()).getAbsolutePath());
        if (link == null || editor.isFinishing()) return null;
        LiveEditing live = new LiveEditing(editor, link);
        current = live;
        live.addChip();
        EditingActivity.actionManager.clearHistory();       // older undo steps hold objects that others may replace
        EditingActivity.actionManager.setJournal(live.journal);
        live.room.start();
        return live;
    }

    private LiveEditing(EditingActivity editor, LanLink link) {
        this.editor = editor;
        this.link = link;
        room = new LiveRoom(link, new File(editor.project().getProjectPath()), this, this);
    }

    /** Called by every save of a timeline: what is written to come back later must belong to the timeline in the project's file. */
    static void projectSaved(EditingActivity.Timeline timeline) {
        LiveEditing live = current;
        if (live != null && live.editor.timeline == timeline && live.room.isOn()) live.room.remember();
    }

    void editorClosing() {
        if (!room.isOn()) return;
        boolean turned = editor.isChangingConfigurations();   // the phone was turned: the same editor opens again at once
        room.leave();
        if (turned) joined(editor.project().getProjectPath(), link);
    }

    void wake() { room.wake(); }

    void touch(MotionEvent event) {
        int a = event.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) finger = true;
        else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { finger = false; room.touched(); }
    }

    private final CommandManager.Journal journal = new CommandManager.Journal() {
        @Override public void done(CommandUtils.Command command) { room.stepDone(command); }
        @Override public boolean undo(CommandUtils.Command command) { return room.replay(command, true); }
        @Override public boolean redo(CommandUtils.Command command) { return room.replay(command, false); }
    };

    // ---- the project as JSON -------------------------------------------------------------------------------

    /** Who had which id first: a copy of a clip (split, clone, paste) carries the original's id along and needs its own. */
    private final WeakHashMap<Object, String> owners = new WeakHashMap<>();
    private final SecureRandom random = new SecureRandom();

    private static String uid(UnknownKeysHolder o) {
        JsonObject keys = o.getUnknownKeys();
        JsonElement e = keys == null ? null : keys.get("uid");
        String uid = e != null && e.isJsonPrimitive() ? e.getAsString() : "";
        return uid.isEmpty() || uid.indexOf('/') >= 0 ? null : uid;
    }

    private void setUid(UnknownKeysHolder o, String uid) {
        JsonObject keys = o.getUnknownKeys() == null ? new JsonObject() : o.getUnknownKeys();
        keys.addProperty("uid", uid);
        o.setUnknownKeys(keys);
        owners.put(o, uid);
    }

    private void ensureIds() {
        List<UnknownKeysHolder> all = new ArrayList<>();
        for (Track t : editor.timeline.tracks) { all.add(t); all.addAll(t.clips); }
        Set<String> taken = new HashSet<>();
        List<UnknownKeysHolder> rest = new ArrayList<>();
        for (UnknownKeysHolder o : all) {
            String uid = uid(o);
            if (uid == null || !uid.equals(owners.get(o)) || !taken.add(uid)) rest.add(o);
        }
        for (UnknownKeysHolder o : rest) {
            String uid = uid(o);
            if (uid == null || !taken.add(uid)) do { uid = newId(); } while (!taken.add(uid));
            setUid(o, uid);
        }
    }

    private String newId() {
        StringBuilder b = new StringBuilder(8);
        for (int i = 0; i < 8; i++) b.append("abcdefghijklmnopqrstuvwxyz0123456789".charAt(random.nextInt(36)));
        return b.toString();
    }

    @Override public JsonObject timeline() {
        ensureIds();
        return ProjectGson.forSave().toJsonTree(editor.timeline).getAsJsonObject();
    }

    @Override public JsonObject settings() { return ProjectGson.forLoad().toJsonTree(editor.settings).getAsJsonObject(); }

    /** A clip from its JSON; null when this app can't make one of it (a newer version's clip type, or nonsense). */
    private static Clip read(JsonObject json) {
        try {
            Clip c = ProjectGson.forLoad().fromJson(json, Clip.class);
            if (c.type == null || Float.isNaN(c.startTime + c.duration) || Float.isInfinite(c.startTime + c.duration)) return null;
            c.filterNullAfterLoad();
            return c;
        } catch (RuntimeException e) { return null; }
    }

    /** Writes what others changed into the clip the timeline and its views hold. */
    private static void copyInto(Clip from, Clip to) {
        boolean sameSource = from.isReverse == to.isReverse && String.valueOf(from.getClipName()).equals(to.getClipName());
        for (Field f : Clip.class.getDeclaredFields()) {
            int m = f.getModifiers();
            if (Modifier.isStatic(m) || Modifier.isTransient(m) || f.getAnnotation(Expose.class) == null) continue;
            if (f.getName().equals("trackIndex") || sameSource && f.getName().equals("reversedCopy")) continue;
            try { f.setAccessible(true); f.set(to, f.get(from)); }
            catch (IllegalAccessException e) { throw new IllegalStateException(e); }
        }
        to.masks = from.masks;
        to.setUnknownKeys(from.getUnknownKeys());
    }

    @Override public void show(LiveDoc.Project project, Set<String> clips, Map<String, JsonElement> changed) {
        ensureIds();
        Map<String, Clip> clipsNow = new HashMap<>();
        Map<String, Track> tracksNow = new HashMap<>();
        Map<Clip, Track> trackNow = new HashMap<>();
        for (Track t : editor.timeline.tracks) {
            tracksNow.put(uid(t), t);
            for (Clip c : t.clips) { clipsNow.put(uid(c), c); trackNow.put(c, t); }
        }
        boolean structure = false;
        List<Clip> redraw = new ArrayList<>();
        LinkedHashMap<Track, List<Clip>> rows = new LinkedHashMap<>();
        for (LiveDoc.TrackDoc td : project.tracks) {
            Track t = tracksNow.get(td.uid);
            if (t == null) { t = new Track(); setUid(t, td.uid); structure = true; }
            structure |= t.muted != td.muted;
            t.muted = td.muted;
            List<Clip> row = new ArrayList<>();
            for (JsonObject json : td.clips) {
                String uid = json.get("uid").getAsString();
                Clip c = clipsNow.remove(uid);
                boolean redrawn = false;
                if (c == null || clips.contains(uid)) {
                    Clip read = read(json);
                    if (read == null && c == null) continue;      // left out here only; the others keep it
                    if (read != null && c == null) { c = read; structure = true; }
                    else if (read != null) copyInto(read, c);
                    setUid(c, uid);
                    redrawn = true;
                }
                if (redrawn || trackNow.get(c) != t) redraw.add(c);
                row.add(c);
            }
            rows.put(t, row);
        }
        structure |= !clipsNow.isEmpty();

        VideoSettings s = editor.settings;
        int width = s.videoWidth, height = s.videoHeight, fps = s.frameRate;
        takeSettings(project.settings, s);
        editor.showLiveTracks(rows, redraw, s.videoWidth != width || s.videoHeight != height, s.frameRate != fps, fps);

        if (structure) editor.syncLiveMedia();
        refreshPreview(structure || !onlyLooks(changed));
    }

    /** Only where clips are on the canvas changed, or their keyframes and masks: the preview reads those anew for every frame. */
    private static boolean onlyLooks(Map<String, JsonElement> changed) {
        for (String k : changed.keySet()) {
            int field = k.startsWith("c/") ? k.indexOf('/', 2) : -1;
            if (field < 0) return false;
            String f = k.substring(field + 1);
            if (!f.startsWith("videoProperties.") && !f.startsWith("keyframes") && !f.startsWith("mask")) return false;
        }
        return true;
    }

    /** The video settings of the project; this phone's own choices stay, and so does anything that makes no sense. */
    private static void takeSettings(JsonObject from, VideoSettings to) {
        JsonObject all = ProjectGson.forLoad().toJsonTree(to).getAsJsonObject();
        for (Map.Entry<String, JsonElement> e : from.entrySet()) {
            JsonElement mine = all.get(e.getKey());
            all.add(e.getKey(), e.getValue());
            try { ProjectGson.forLoad().fromJson(all, VideoSettings.class); }
            catch (RuntimeException x) { if (mine == null) all.remove(e.getKey()); else all.add(e.getKey(), mine); }
        }
        VideoSettings n = ProjectGson.forLoad().fromJson(all, VideoSettings.class);
        if (n.videoWidth >= 16 && n.videoWidth <= 16384 && n.videoHeight >= 16 && n.videoHeight <= 16384) { to.videoWidth = n.videoWidth; to.videoHeight = n.videoHeight; }
        if (n.frameRate >= 1 && n.frameRate <= 480) to.frameRate = n.frameRate;
        if (n.crf >= 0 && n.crf <= 63) to.crf = n.crf;
        if (n.bitrate >= 1 && n.bitrate <= 2000) to.bitrate = n.bitrate;
        if (n.preset != null && n.preset.matches("[a-z]{1,20}")) to.preset = n.preset;
        if (n.tune != null && n.tune.matches("[a-z]{1,20}")) to.tune = n.tune;
        to.isStretchToFull = n.isStretchToFull;
        to.setUnknownKeys(n.getUnknownKeys());
    }

    /** Building the preview again is heavy: once for a burst of changes, and never under a running playback. */
    private void refreshPreview(boolean rebuild) {
        previewStale = true;
        previewRebuild |= rebuild;
        if (refreshPosted) return;
        refreshPosted = true;
        main.postDelayed(this::refreshPreviewNow, rebuild ? 400 : 30);
    }

    private void refreshPreviewNow() {
        refreshPosted = false;
        if (!previewStale || editor.isFinishing() || editor.isDestroyed()) return;
        if (editor.isPlayingNow() || finger) { refreshPosted = true; main.postDelayed(this::refreshPreviewNow, 400); return; }
        boolean rebuild = previewRebuild;
        previewStale = previewRebuild = false;
        editor.refreshLivePreview(rebuild);
    }

    // ---- the rest of the screen ------------------------------------------------------------------------------

    @Override public void post(Runnable r) { main.post(r); }
    @Override public void later(Runnable r, long millis) { main.postDelayed(r, millis); }
    @Override public boolean busy() { return finger; }
    @Override public double playhead() { return editor.playhead(); }

    @Override public List<String> selection() {
        List<String> out = new ArrayList<>();
        for (Clip c : editor.liveSelection()) if (uid(c) != null) out.add(uid(c));
        return out;
    }

    @Override public Map<String, File> media() {
        Map<String, File> out = new LinkedHashMap<>();
        String path = editor.project().getProjectPath();
        for (Clip c : editor.timeline.getAllClips()) {
            String name = c.getClipName();
            if (c.type != ClipType.VIDEO && c.type != ClipType.AUDIO && c.type != ClipType.IMAGE || name == null || name.isEmpty() || out.containsKey(name)) continue;
            File f = MediaLinks.resolveFile(path, name);
            out.put(name, f.isFile() ? f : null);
        }
        return out;
    }

    @Override public File mediaTarget(String name) {
        try {
            File clips = new File(editor.project().getProjectPath(), "Clips").getCanonicalFile(), f = new File(clips, name).getCanonicalFile();
            return f.getPath().startsWith(clips.getPath() + File.separator) ? f : null;   // a name from another device is not trusted
        } catch (IOException e) { return null; }
    }

    @Override public void mediaArrived(String name) {
        editor.liveMediaArrived(name);
        refreshPreview(true);
    }

    @Override public void mediaTrouble(String name, LiveRoom.Trouble what) {
        int text = what == LiveRoom.Trouble.NO_FILE ? R.string.live_trouble_no_file : what == LiveRoom.Trouble.DISK_FULL ? R.string.live_trouble_disk
                : what == LiveRoom.Trouble.NO_ACCESS ? R.string.live_trouble_access : R.string.live_trouble_lost;
        LoggingManager.LogToToast(editor, editor.getString(text, LanLink.clean(name, 60)));
    }

    @Override public void changed() { refreshChip(); }

    @Override public void ended(LiveRoom.End why) {
        if (current == this) current = null;
        if (EditingActivity.actionManager.getJournal() == journal) {
            EditingActivity.actionManager.setJournal(null);
            EditingActivity.actionManager.clearHistory();
        }
        EditingActivity.Timeline.saveTimeline(editor, editor.timeline, editor.project(), editor.settings);
        if (chip != null && chip.getParent() instanceof ViewGroup) ((ViewGroup) chip.getParent()).removeView(chip);
        editor.live = null;
        if (why == LiveRoom.End.LEFT || editor.isFinishing() || editor.isDestroyed()) return;
        int text = why == LiveRoom.End.HOST_LEFT ? R.string.live_end_host_left : why == LiveRoom.End.RESTARTED ? R.string.live_end_restarted
                : why == LiveRoom.End.NO_ACCESS ? R.string.live_end_no_access : why == LiveRoom.End.TOO_LARGE ? R.string.live_end_too_large : R.string.live_end_error;
        new MaterialAlertDialogBuilder(editor).setTitle(R.string.live_ended).setMessage(editor.getString(text) + "\n\n" + editor.getString(R.string.live_copy_stays))
                .setPositiveButton(android.R.string.ok, null).show();
    }

    // ---- who is there ------------------------------------------------------------------------------------------

    private int dp(int v) { return Math.round(v * editor.getResources().getDisplayMetrics().density); }

    private void addChip() {
        ViewGroup bar = editor.findViewById(R.id.top_bar);
        if (bar == null) return;
        chip = new TextView(editor);
        chip.setTextSize(12);
        chip.setTypeface(Typeface.DEFAULT_BOLD);
        chip.setTextColor(Color.WHITE);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setPadding(dp(10), 0, dp(10), 0);
        chip.setMinHeight(dp(28));
        RelativeLayout.LayoutParams p = new RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28));
        View settings = editor.findViewById(R.id.settingsButton);
        p.addRule(RelativeLayout.END_OF, settings != null && settings.getParent() == bar ? R.id.settingsButton : R.id.backButton);
        p.addRule(RelativeLayout.CENTER_VERTICAL);
        bar.addView(chip, p);
        chip.setOnClickListener(v -> showPeople());
        refreshChip();
    }

    private void refreshChip() {
        if (chip == null) return;
        boolean on = room.state() == LiveRoom.State.LIVE;
        chip.setText(on ? editor.getString(R.string.live_chip, Math.max(1, room.people().size())) : editor.getString(R.string.live_chip_waiting));
        chip.setContentDescription(status());
        GradientDrawable back = new GradientDrawable();
        back.setCornerRadius(dp(14));
        back.setColor(on ? 0xFF1B873F : 0xFFB26A00);
        chip.setBackground(back);
    }

    private String status() {
        switch (room.state()) {
            case LIVE: return editor.getString(room.canEdit() ? R.string.live_status_on : R.string.live_status_watching, link.host);
            case WAITING: return editor.getString(R.string.live_status_waiting);
            case RECONNECTING: return editor.getString(R.string.live_status_lost);
            default: return editor.getString(R.string.live_status_connecting);
        }
    }

    private void showPeople() {
        StringBuilder b = new StringBuilder(status());
        for (LiveRoom.Person p : room.people()) {
            b.append("\n\n").append(p.name);
            String what = p.me ? editor.getString(R.string.live_you) : p.host ? editor.getString(R.string.live_host) : p.canEdit ? "" : editor.getString(R.string.live_watching);
            if (!what.isEmpty()) b.append("  (").append(what).append(")");
        }
        new MaterialAlertDialogBuilder(editor).setTitle(link.project).setMessage(b)
                .setPositiveButton(R.string.live_close, null)
                .setNegativeButton(R.string.live_leave, (d, w) -> room.leave()).show();
    }

    // ---- joining (Home screen) -----------------------------------------------------------------------------------

    /** The name others see: the last one typed, the account's, or the phone's model. */
    static String myName(Context context) {
        String name = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).getString("lan_name", "");
        if (!name.isEmpty()) return name;
        com.vanvatcorporation.doubleclips.dynamiclibs.auth.User user = com.vanvatcorporation.doubleclips.dynamiclibs.auth.AuthRepository.getInstance(context).getCurrentUser();
        if (user != null && user.getUsername() != null && !user.getUsername().trim().isEmpty()) return user.getUsername().trim();
        return android.os.Build.MODEL == null ? "Android" : android.os.Build.MODEL;
    }
}
