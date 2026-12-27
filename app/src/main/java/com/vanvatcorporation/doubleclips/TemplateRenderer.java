package com.vanvatcorporation.doubleclips;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen;
import com.vanvatcorporation.doubleclips.constants.Constants;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * "Use template" for a template that carries a timeline (iOS / Desktop: TemplateRenderer). It turns the template and the
 * user's media into a TEMPORARY PROJECT - a folder with Clips/ and Fonts/, a fresh copy of the template's timeline with
 * the user's files in its replaceable clips - that the normal export screen renders with the engine the user picked.
 * <p>
 * Nothing here renders: the temp project is handed to ExportActivity (project, timeline, settings), the same three things
 * the editor hands it. Run {@link #prepare} on a background thread; call {@link #cleanup} when the export screen is done.
 */
public final class TemplateRenderer {

    private TemplateRenderer() {
    }

    public static final String RENDER_FOLDER_PREFIX = "TemplateRender-";
    public static final String RESOURCES_CACHE_FOLDER = "TemplateResources";
    private static final String[] FONT_EXTENSIONS = {"ttf", "otf", "ttc", "otc"};
    private static final int TIMEOUT_MS = 30_000;

    public static final class RenderError extends Exception {
        public RenderError(String message) { super(message); }
    }

    public interface Log {
        void log(String line);
    }

    public static final class Prepared {
        public final MainAreaScreen.ProjectData project;
        public final EditingActivity.Timeline timeline;
        public final EditingActivity.VideoSettings settings;
        public final File directory;

        Prepared(MainAreaScreen.ProjectData project, EditingActivity.Timeline timeline, EditingActivity.VideoSettings settings, File directory) {
            this.project = project;
            this.timeline = timeline;
            this.settings = settings;
            this.directory = directory;
        }
    }

    /** What a picked file measures. */
    static final class Probe {
        int width, height;
        double duration;       // seconds, 0 for a photo
        boolean hasAudio;
    }

    public static Prepared prepare(Context context, TemplateAreaScreen.TemplateData template, List<TemplateSlotModel.Slot> slots,
                                   TemplateContent content, EditingActivity.VideoSettings settings, Log log) throws RenderError {
        return prepareIn(context, context.getCacheDir(), template, slots, content, settings, log);
    }

    /**
     * "Edit": the same preparation, but the result is a real project in the app's projects folder (named after the template),
     * saved with its timeline and settings, ready to open in the editor. The caller must NOT {@link #cleanup} it.
     */
    public static Prepared prepareAsProject(Context context, TemplateAreaScreen.TemplateData template, List<TemplateSlotModel.Slot> slots,
                                            TemplateContent content, EditingActivity.VideoSettings settings, Log log) throws RenderError {
        File projects = new File(Constants.DEFAULT_PROJECT_DIRECTORY(context));
        projects.mkdirs();
        Prepared prepared = prepareIn(context, projects, template, slots, content, settings, log);
        try {
            String title = prepared.project.getProjectTitle();
            String safe = title == null ? "" : title.replaceAll("[\\\\/:*?\"<>|]", " ").trim();
            if (safe.isEmpty()) safe = "Template";
            File target = new File(projects, safe);
            for (int n = 1; target.exists(); n++) target = new File(projects, safe + " (" + n + ")");
            if (!prepared.directory.renameTo(target)) throw new RenderError(I18n.t("The project folder couldn't be created."));
            prepared.project.setProjectPath(target.getAbsolutePath());
            prepared.project.setProjectTitle(context, target.getName(), false);
            prepared.project.version = com.vanvatcorporation.doubleclips.BuildConfig.VERSION_NAME;
            new File(target, Constants.DEFAULT_CLIP_TEMP_DIRECTORY + "/frames").mkdirs();
            new File(target, Constants.DEFAULT_PREVIEW_CLIP_DIRECTORY).mkdirs();
            MediaLinks.initNewProject(target.getAbsolutePath(), MediaLinks.globalCopyImports(context));   // later imports follow the app setting
            EditingActivity.Timeline.saveTimeline(context, prepared.timeline, prepared.project, prepared.settings);
            log.log(I18n.f("Project \"%s\" created.", target.getName()));
            return new Prepared(prepared.project, prepared.timeline, prepared.settings, target);
        } catch (RenderError e) {
            cleanup(prepared.directory);
            throw e;
        } catch (RuntimeException e) {
            cleanup(prepared.directory);
            throw new RenderError(I18n.f("The project couldn't be created: %s", e.getMessage()));
        }
    }

    private static Prepared prepareIn(Context context, File workRoot, TemplateAreaScreen.TemplateData template, List<TemplateSlotModel.Slot> slots,
                                      TemplateContent content, EditingActivity.VideoSettings settings, Log log) throws RenderError {
        // 1. A FRESH timeline (never the one the screen shows: this one gets edited).
        log.log(I18n.t("Loading the template's timeline..."));
        TemplateTimelineInfo info;
        try {
            info = TemplateTimelineLoader.load(context, template);
        } catch (IOException | RuntimeException e) {
            throw new RenderError(I18n.f("The template's timeline couldn't be loaded: %s", e.getMessage()));
        }
        if (info.timeline == null) throw new RenderError(I18n.t("This template has no timeline."));
        if (info.slots.size() != slots.size()) {
            throw new RenderError(I18n.f("The template changed: it now has %d replaceable clips, not %d. Reopen it.", info.slots.size(), slots.size()));
        }
        if (!TemplateContentClips.matches(info.timeline, content)) throw new RenderError(I18n.t("The template changed: its texts or sounds are different now. Reopen it."));

        File directory = new File(workRoot, RENDER_FOLDER_PREFIX + UUID.randomUUID());
        File clipsDir = new File(directory, Constants.DEFAULT_CLIP_DIRECTORY);
        File fontsDir = new File(directory, TextFonts.PROJECT_FONT_DIR);
        File previewDir = new File(directory, Constants.DEFAULT_PREVIEW_CLIP_DIRECTORY);
        if (!clipsDir.mkdirs() || !(fontsDir.isDirectory() || fontsDir.mkdirs())) throw new RenderError(I18n.t("The working folder couldn't be created."));
        previewDir.mkdirs();

        try {
            EditingActivity.Timeline timeline = info.timeline;
            List<EditingActivity.Clip> all = new ArrayList<>();
            for (EditingActivity.Track track : timeline.tracks) if (track.clips != null) all.addAll(track.clips);

            // 2. Resources: what the server lists, plus the media of the locked / audio clips and the project fonts of text.
            List<String> needed = new ArrayList<>();
            String[] listed = template.getTemplateAdditionalResourcesName();
            if (listed != null) for (String n : listed) needed.add(n);
            for (EditingActivity.Clip clip : all) {
                switch (TemplateTimelineInfo.roleOf(clip)) {
                    case LOCKED: case AUDIO: needed.add(clip.getClipName()); break;
                    case TEXT: {
                        String font = projectFontOf(clip);
                        if (!font.isEmpty()) needed.add(font);
                        break;
                    }
                    default: break;
                }
            }
            needed = cleanNames(needed);
            needed.removeAll(TemplateContentClips.replacedFiles(timeline, content));   // a sound the person replaced isn't downloaded
            fetchResources(context, needed, template, clipsDir, fontsDir, log);
            for (EditingActivity.Clip clip : all) {                      // a text clip's font now lives at Fonts/<name>
                String font = projectFontOf(clip);
                if (!font.isEmpty() && clip.textStyle != null) clip.textStyle.fontPath = TextFonts.PROJECT_FONT_DIR + "/" + new File(font).getName();
            }

            // The person's words and sounds.
            List<String> soundFiles = new ArrayList<>();
            for (TemplateContent.Sound sound : content.sounds) {
                String name = null;
                if (sound.isReplaced()) {
                    name = "template-sound-" + sound.number + "." + extensionOf(new File(sound.path).getName(), "m4a");
                    copy(new File(sound.path), new File(clipsDir, name));
                }
                soundFiles.add(name);
            }
            Set<String> measure = TemplateContentClips.apply(timeline, content, soundFiles, settings.getFrameRate());

            // 3. The user's media into the replaceable clips.
            final boolean stretch = settings.isStretchToFull();
            Map<String, String> copiedBySource = new HashMap<>();          // one copy per distinct source: a group shares its file
            for (int i = 0; i < info.slots.size(); i++) {
                TemplateSlotModel.Slot slot = slots.get(i);
                EditingActivity.Clip clip = info.slots.get(i).clip;
                if (!slot.isFilled() || clip == null) throw new RenderError(I18n.f("Clip %d is empty.", i + 1));

                String name = copiedBySource.get(slot.path);
                File source = new File(slot.path);
                if (name == null) {
                    String ext = extensionOf(source.getName(), slot.kind == TemplateSlotModel.Kind.VIDEO ? "mp4" : "png");
                    name = "template-slot-" + (i + 1) + "." + ext;
                    copy(source, new File(clipsDir, name));
                    copiedBySource.put(slot.path, name);
                }
                File placed = new File(clipsDir, name);
                boolean isVideo = slot.kind == TemplateSlotModel.Kind.VIDEO;
                Probe media = probe(placed, isVideo);

                // How loud the maker left this clip (muted under the music, for one); a slot that held a silent file has no say.
                float volume = clip.type == EditingActivity.ClipType.VIDEO && clip.isClipHasAudio ? clip.videoProperties.valueVolume : 1f;
                clip.reversedCopy = null;                                    // belongs to the maker's file
                clip.type = isVideo ? EditingActivity.ClipType.VIDEO : EditingActivity.ClipType.IMAGE;
                clip.adoptMedia(name);
                ClipBoxMath.retarget(clip, media.width, media.height, stretch);

                float target = (float) info.slots.get(i).duration;
                if (isVideo) {
                    float total = (float) Math.max(0.05, media.duration);
                    float start = Math.min((float) Math.max(0, slot.startTrim), Math.max(0, total - 0.05f));
                    float wanted = slot.endTrim > slot.startTrim ? (float) (slot.endTrim - slot.startTrim) : total - start;
                    float source1 = Math.min(wanted, total - start);        // the span of the media the user chose
                    clip.originalDuration = total;
                    clip.startClipTrim = start;
                    clip.endClipTrim = Math.max(0, total - start - source1);
                    clip.refitDuration();                                   // timeline length of that span at the clip's speed
                    if (clip.duration > target) {                           // the template only gives it `target` seconds
                        clip.duration = target;
                        clip.endClipTrim = Math.max(0, total - start - (float) clip.timeMap().sourceOffset(target));
                    }
                    clip.isClipHasAudio = media.hasAudio;
                    clip.videoProperties.valueVolume = media.hasAudio ? volume : 0f;
                } else {
                    clip.originalDuration = target;
                    clip.startClipTrim = 0;
                    clip.endClipTrim = 0;
                    clip.duration = target;
                    clip.isClipHasAudio = false;
                    clip.videoProperties.valueVolume = 0f;
                }
                log.log(I18n.f(isVideo ? "Clip %d placed: video, %.1fs of %.1fs" : "Clip %d placed: image, %.1fs of %.1fs", i + 1, clip.duration, target));
                if (isVideo && slot.shortFix != null && clip.duration < target - 0.05f) {
                    applyShortFix(timeline, clip, slot.shortFix, target, placed, clipsDir, i + 1, settings.getFrameRate(), log);
                }
            }

            // 4. The project record.
            timeline.reloadTrackIndex();
            timeline.recalculateDuration();
            String title = template.getTemplateTitle() == null || template.getTemplateTitle().isEmpty() ? "Template" : template.getTemplateTitle();
            MainAreaScreen.ProjectData project = new MainAreaScreen.ProjectData(directory.getAbsolutePath(), title,
                    System.currentTimeMillis(), 0, (long) (timeline.duration * 1000));
            List<EditingActivity.Clip> placed = new ArrayList<>();             // the short-video pieces included
            for (EditingActivity.Track track : timeline.tracks) if (track.clips != null) placed.addAll(track.clips);
            processMedia(context, placed, measure, project, log);
            log.log(I18n.t("Ready to render."));
            return new Prepared(project, timeline, settings, directory);
        } catch (RenderError e) {
            cleanup(directory);
            throw e;
        } catch (IOException | RuntimeException e) {
            cleanup(directory);
            throw new RenderError(I18n.f("The template couldn't be prepared: %s", e.getMessage()));
        }
    }

    // ---- a video shorter than the template's clip ---------------------------------------------------------

    private static final float MIN_LENGTH = 0.05f;

    /**
     * The clip is shorter than the slot: fill the rest of the slot's time the way the person chose.
     * STRETCH slows the clip down so it lasts the whole slot (not below the slowest speed the editor allows), LOOP puts copies of it
     * one after the other, FREEZE holds the last picture as a still. Whatever cannot be done leaves the clip ending early.
     */
    static void applyShortFix(EditingActivity.Timeline timeline, EditingActivity.Clip clip, TemplateSlotModel.ShortFix fix, float slot,
                              File videoFile, File clipsDir, int number, int frameRate, Log log) {
        final float source = Math.max(MIN_LENGTH, clip.originalDuration - clip.startClipTrim - clip.endClipTrim);   // source seconds it plays
        final float length = clip.duration;
        EditingActivity.Track track = null;
        for (EditingActivity.Track t : timeline.tracks) if (t.clips != null && t.clips.contains(clip)) { track = t; break; }

        switch (fix) {
            case STRETCH: {
                // the same speed, or the same speed curve, slowed down until the footage lasts the whole slot
                final float factor = source / (float) Math.max(1e-3, clip.timeMap().sourceOffset(slot));
                final EditingActivity.VideoProperties.ValueType type = EditingActivity.VideoProperties.ValueType.Speed;
                clip.videoProperties.valueSpeed = Math.max(0.1f, clip.videoProperties.valueSpeed * factor);
                if (clip.keyframes != null && clip.keyframes.keyframes != null) {
                    for (EditingActivity.Keyframe k : clip.keyframes.keyframes) {
                        if (k.animates(type)) k.value.setValue(Math.max(0.1f, k.value.getValue(type) * factor), type);
                    }
                }
                float speed = source / slot;
                clip.refitDuration();
                clip.duration = Math.min(slot, Math.max(MIN_LENGTH, clip.duration));
                log.log(I18n.f("Clip %d stretched to %.1fs (speed %.2fx).", number, clip.duration, speed));
                break;
            }
            case LOOP: {
                if (track == null || length <= MIN_LENGTH) return;
                int at = track.clips.indexOf(clip);
                float filled = length;
                int copies = 0;
                boolean speedCurve = clip.keyframes != null && clip.keyframes.isAnimated(EditingActivity.VideoProperties.ValueType.Speed);
                EditingActivity.Clip last = clip;
                while (filled < slot - 0.02f && copies < 200) {
                    EditingActivity.Clip copy = new EditingActivity.Clip(clip);
                    copy.startTime = clip.startTime + filled;
                    if (!speedCurve) continuePiece(copy, filled, frameRate);     // a speed curve plays again with each copy, and so does the rest
                    float remaining = slot - filled;
                    if (remaining < length) {                                // the last copy plays only the first part of the source
                        float playSource = (float) clip.timeMap().sourceOffset(remaining);
                        float span = Math.max(MIN_LENGTH, Math.min(source, playSource));
                        if (copy.playsBackwards()) copy.startClipTrim = Math.max(0f, copy.originalDuration - copy.endClipTrim - span);   // its first part is the footage's end
                        else copy.endClipTrim = Math.max(0f, copy.originalDuration - copy.startClipTrim - span);
                        copy.duration = Math.max(MIN_LENGTH, remaining);
                    }
                    track.clips.add(at + 1 + copies, copy);
                    handOverEnd(last, copy);
                    last = copy;
                    filled += copy.duration;
                    copies++;
                }
                log.log(I18n.f("Clip %d repeated %d more time(s) to fill %.1fs.", number, copies, slot));
                break;
            }
            case FREEZE: {
                if (track == null) return;
                // a reversed clip ends on its footage's start
                float lastSecond = clip.playsBackwards() ? clip.startClipTrim : Math.max(0f, clip.originalDuration - clip.endClipTrim - 0.05f);
                File still = new File(clipsDir, "template-freeze-" + number + ".png");
                if (!grabFrame(videoFile, lastSecond, still)) {
                    log.log(I18n.f("Clip %d: the last picture couldn't be read, the clip ends early.", number));
                    return;
                }
                EditingActivity.Clip hold = new EditingActivity.Clip(clip);
                hold.type = EditingActivity.ClipType.IMAGE;
                hold.adoptMedia(still.getName());
                hold.startTime = clip.startTime + length;
                hold.videoProperties.valueSpeed = 1f;
                hold.isReverse = false;
                continuePiece(hold, length, frameRate);
                float rest = slot - length;
                hold.originalDuration = rest;
                hold.startClipTrim = 0;
                hold.endClipTrim = 0;
                hold.duration = rest;
                hold.isClipHasAudio = false;
                hold.videoProperties.valueVolume = 0f;
                track.clips.add(track.clips.indexOf(clip) + 1, hold);
                handOverEnd(clip, hold);
                log.log(I18n.f("Clip %d holds its last picture for %.1fs.", number, rest));
                break;
            }
        }
    }

    /**
     * A piece that continues a clip {@code offset} seconds after its start: the movement goes on where it is by then instead of
     * starting over, and what belongs to the clip's start (in animation, fade-in) stays with the first piece, what belongs to its
     * end (out animation, fade-out, transition) goes to the last one.
     */
    static void continuePiece(EditingActivity.Clip piece, float offset, int frameRate) {
        KeyframeCut.shift(piece, -offset, frameRate);
        KeyframeCut.foldStart(piece, frameRate);
        piece.inAnimation = null;
        piece.audioFadeIn = 0f;
    }

    /** {@code next} now ends what {@code before} used to end. */
    static void handOverEnd(EditingActivity.Clip before, EditingActivity.Clip next) {
        next.outAnimation = before.outAnimation;
        next.audioFadeOut = before.audioFadeOut;
        next.endTransition = before.endTransition;
        before.endTransition = null;
        before.outAnimation = null;
        before.audioFadeOut = 0f;
    }

    // ---- what only the editor made so far ------------------------------------------------------------------

    /**
     * The clip settings that need work done on the media itself, which in the editor happens when the setting is switched on: the
     * cut-outs of Remove Background (of the user's media and of the template's own), and the gain of Normalize, measured on the
     * maker's sound so far. (Reversed copies, noise reduction, voice clean-up and optical flow are made by the export.) What can't
     * be made is logged and the clip renders without it.
     */
    private static void processMedia(Context context, List<EditingActivity.Clip> clips, Set<String> measure, MainAreaScreen.ProjectData project, Log log) {
        Map<String, Float> gains = new HashMap<>();
        for (EditingActivity.Clip clip : clips) {
            if (clip.removeBackground && (clip.type == EditingActivity.ClipType.VIDEO || clip.type == EditingActivity.ClipType.IMAGE)
                    && !com.vanvatcorporation.doubleclips.utils.BackgroundRemover.exists(clip, project)) {
                removeBackground(context, clip, project, log);
            }
            boolean usersVideo = clip.type == EditingActivity.ClipType.VIDEO && clip.isClipHasAudio && clip.getClipName().startsWith("template-slot-");
            boolean changedSound = clip.type == EditingActivity.ClipType.AUDIO && measure.contains(clip.getClipName());
            if (clip.audioNormalize && (usersVideo || changedSound)) {
                // the pieces of a repeated clip start on the same footage: one gain for all of them
                String key = clip.getClipName() + '|' + (clip.playsBackwards() ? "e" + clip.endClipTrim : "s" + clip.startClipTrim);
                Float db = gains.get(key);
                if (db == null) gains.put(key, db = measureGainDb(clip, project));
                clip.audioNormalizeDb = db;
            }
        }
    }

    /** Blocking (the remover has a thread of its own). */
    private static void removeBackground(Context context, EditingActivity.Clip clip, MainAreaScreen.ProjectData project, Log log) {
        log.log(I18n.f("Removing the background of %s...", clip.getClipName()));
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        final int[] shown = {0};
        com.vanvatcorporation.doubleclips.utils.BackgroundRemover.run(context, clip, project, new com.vanvatcorporation.doubleclips.utils.BackgroundRemover.Callback() {
            @Override public void onProgress(int percent) {
                int quarter = percent / 25;
                if (quarter > shown[0] && quarter < 4) { shown[0] = quarter; log.log(quarter * 25 + "%"); }
            }
            @Override public void onSuccess() { done.countDown(); }
            @Override public void onFailure(Exception e) {
                log.log(I18n.f("The background of %s couldn't be removed: %s", clip.getClipName(), e.getMessage()));
                done.countDown();
            }
        });
        try {
            done.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static float measureGainDb(EditingActivity.Clip clip, MainAreaScreen.ProjectData project) {
        File wav = new File(project.getProjectPath(), "normalize.wav");
        double seconds = clip.timeMap().sourceOffset(clip.duration);
        try {
            com.arthenica.ffmpegkit.FFmpegKit.execute(String.format(Locale.US, "-y -ss %f -t %f -i \"%s\" -vn -c:a pcm_s16le \"%s\"",
                    clip.startClipTrim, seconds, clip.getAbsolutePath(project), wav.getPath()));
            float db = AudioNormalize.measureGainDb(wav, 0, seconds);
            return Float.isNaN(db) ? 0f : db;
        } finally {
            wav.delete();
        }
    }

    /** Writes the frame of {@code video} at {@code seconds} to {@code out} as a PNG; true when the picture exists afterwards. */
    private static boolean grabFrame(File video, float seconds, File out) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(video.getAbsolutePath());
            android.graphics.Bitmap frame = retriever.getFrameAtTime((long) (seconds * 1_000_000L), MediaMetadataRetriever.OPTION_CLOSEST);
            if (frame == null) return false;
            try (OutputStream os = new FileOutputStream(out)) {
                frame.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, os);
            }
            return out.isFile() && out.length() > 0;
        } catch (IOException | RuntimeException e) {
            return false;
        } finally {
            try { retriever.release(); } catch (IOException | RuntimeException ignored) { }
        }
    }

    /** Deletes a prepared working folder (the export screen is done with it). Best effort. */
    public static void cleanup(File directory) {
        if (directory == null) return;
        deleteRecursive(directory);
    }

    /** Sweeps the working folders an earlier run left behind (the app was killed during an export). */
    public static void sweepOld(Context context) {
        File[] kids = context.getCacheDir().listFiles();
        if (kids == null) return;
        long dayAgo = System.currentTimeMillis() - 24L * 3600 * 1000;
        for (File f : kids) if (f.isDirectory() && f.getName().startsWith(RENDER_FOLDER_PREFIX) && f.lastModified() < dayAgo) deleteRecursive(f);
    }

    private static void deleteRecursive(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        f.delete();
    }

    // ---- resources --------------------------------------------------------------------------------

    private static String projectFontOf(EditingActivity.Clip clip) {
        if (clip.type != EditingActivity.ClipType.TEXT || clip.textStyle == null) return "";
        String path = clip.textStyle.fontPath;
        if (path == null || path.isEmpty() || new File(path).isAbsolute()) return "";     // a device font means nothing here
        return path;
    }

    /** Last path component, trimmed, no "." / "..", unique. */
    private static List<String> cleanNames(List<String> raw) {
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String n : raw) {
            if (n == null) continue;
            String name = new File(n.replace('\\', '/')).getName().trim();
            if (name.isEmpty() || name.equals(".") || name.equals("..")) continue;
            if (seen.add(name)) out.add(name);
        }
        return out;
    }

    private static File resourceCache(Context context, TemplateAreaScreen.TemplateData template) {
        String id = template.getTemplateId() == null ? "" : template.getTemplateId();
        StringBuilder safe = new StringBuilder();
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            safe.append(Character.isLetterOrDigit(c) || c == '-' ? c : '_');
        }
        return new File(new File(context.getCacheDir(), RESOURCES_CACHE_FOLDER), safe + "-" + template.getTemplateTimestamp());
    }

    private static boolean isFont(String name) {
        String ext = extensionOf(name, "");
        for (String f : FONT_EXTENSIONS) if (f.equals(ext)) return true;
        return false;
    }

    /** Downloads what is not cached yet (the cache is keyed by template id + timestamp) and copies every resource into the working folder. */
    private static void fetchResources(Context context, List<String> names, TemplateAreaScreen.TemplateData template,
                                       File clipsDir, File fontsDir, Log log) throws RenderError, IOException {
        if (names.isEmpty()) return;
        File cache = resourceCache(context, template);
        cache.mkdirs();
        String base = template.getResolvedContentLink();
        List<String> failed = new ArrayList<>();
        int index = 0;
        for (String name : names) {
            index++;
            File cached = new File(cache, name);
            if (!cached.isFile() || cached.length() == 0) {
                if (base.isEmpty()) {
                    failed.add(name + " (no content link)");
                    continue;
                }
                log.log(I18n.f("Downloading %s (%d/%d)...", name, index, names.size()));
                File part = new File(cache, name + ".part");
                try {
                    download(base + Uri.encode(name), part);
                    cached.delete();
                    if (!part.renameTo(cached)) throw new IOException("couldn't store " + name);
                } catch (IOException e) {
                    part.delete();
                    failed.add(name + " (" + e.getMessage() + ")");
                    continue;
                }
            }
            copy(cached, new File(isFont(name) ? fontsDir : clipsDir, name));
        }
        if (!failed.isEmpty()) throw new RenderError(I18n.f("The template's files couldn't be downloaded: %s", join(failed)));
    }

    private static String join(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) sb.append(sb.length() == 0 ? "" : ", ").append(p);
        return sb.toString();
    }

    private static void download(String link, File to) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(link).openConnection();
        conn.setConnectTimeout(TIMEOUT_MS);
        conn.setReadTimeout(TIMEOUT_MS);
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code > 299) throw new IOException("HTTP " + code);
            try (InputStream in = conn.getInputStream(); OutputStream out = new FileOutputStream(to)) {
                copyStream(in, out);
            }
        } finally {
            conn.disconnect();
        }
    }

    private static void copy(File from, File to) throws IOException {
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            copyStream(in, out);
        }
    }

    private static void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    static String extensionOf(String fileName, String fallback) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) return fallback;
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    // ---- probing ----------------------------------------------------------------------------------

    /** Size (as displayed: a 90/270 degree rotated video swaps), duration and sound of a copied file. */
    static Probe probe(File file, boolean isVideo) throws RenderError {
        Probe p = new Probe();
        if (!isVideo) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), o);
            p.width = o.outWidth;
            p.height = o.outHeight;
            if (p.width <= 0 || p.height <= 0) throw new RenderError(I18n.f("%s isn't a picture this device can read.", file.getName()));
            return p;
        }
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(file.getAbsolutePath());
            int w = parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int h = parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            int rotation = parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
            boolean swap = rotation == 90 || rotation == 270;
            p.width = swap ? h : w;
            p.height = swap ? w : h;
            p.duration = parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)) / 1000.0;
            p.hasAudio = "yes".equals(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
        } catch (RuntimeException e) {
            throw new RenderError(I18n.f("%s isn't a video this device can read.", file.getName()));
        } finally {
            try { r.release(); } catch (RuntimeException | IOException ignored) { } // release() declares IOException (API 29+)
        }
        if (p.width <= 0 || p.height <= 0) throw new RenderError(I18n.f("%s has no picture.", file.getName()));
        return p;
    }

    private static int parseInt(String s) {
        try { return s == null ? 0 : Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return 0; }
    }
}
