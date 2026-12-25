package com.vanvatcorporation.doubleclips.activities.editing;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.widget.ImageView;
import android.text.InputType;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.vanvatcorporation.doubleclips.AudioDuck;
import com.vanvatcorporation.doubleclips.AudioFx;
import com.vanvatcorporation.doubleclips.VoiceFilter;
import com.vanvatcorporation.doubleclips.AudioNormalize;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.EasingType;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Keyframe;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;
import com.vanvatcorporation.doubleclips.commands.base.CommandUtils;
import com.vanvatcorporation.doubleclips.impl.RulerSliderView;

import java.util.Locale;

/**
 * The "Audio" panel (toolbar: Audio) of a video / audio clip: gain (dB), pan, left / right volume and the two fades (AudioFx),
 * the same set as the Desktop's Audio tab and iOS. Each row is a ruler slider with a number box; a drag or a typed number is ONE
 * undo step (the six values before and after). The clip's own volume and its keyframes stay in the clip's volume row.
 *
 * <p>The preview reads the clip on every audio block, so a change is heard while the ruler is dragged.
 */
public class AudioEditSpecificAreaScreen extends BaseEditSpecificAreaScreen {

    /** What the panel needs from the editor. */
    public interface Host {
        PanelClips clips();
        default Clip selectedClip() { return clips().shown(); }
        void execute(CommandUtils.Command command);
        /** The audio effects of {@code clip} changed (a drag, a typed number, undo, redo): redraw what shows them (the waveform). */
        void audioChanged(Clip clip);
        void message(int stringRes);
        /** The playhead, in global seconds. */
        float currentTime();
        int frameRate();
        EasingType easing();
        /** The clip's keyframes changed (a diamond, a keyed edit, undo, redo): redraw the knots on the clip. */
        void keysChanged(Clip clip);
        /** The clip's preview sound file (a WAV), for measuring. */
        String previewWavPath(Clip clip);
        /** The project's folder (voice clean-up copies live in its PreviewClips). */
        String projectPath();
    }

    private static final int GAIN = 0, PAN = 1, LEFT = 2, RIGHT = 3, FADE_IN = 4, FADE_OUT = 5, PITCH = 6, DUCK = 7, DENOISE = 8, VOICE = 9;

    private Host host;
    private LinearLayout content;
    private final Row[] rows = new Row[10];
    private com.google.android.material.switchmaterial.SwitchMaterial normalizeSwitch, duckSwitch, denoiseSwitch;
    /** Voice clean-up (clips with sound): Off / Echo reduction / Enhance voice (VoiceCleanup). */
    private TextView cleanupTitle, cleanupNote;
    private android.widget.RadioGroup cleanupGroup;
    private final int[] cleanupIds = {View.generateViewId(), View.generateViewId(), View.generateViewId()};
    private TextView normalizeInfo;
    /** Voice filter (VoiceFilter): opens the list; its strength is the VOICE row. */
    private MaterialButton voiceButton;
    private com.google.android.material.switchmaterial.SwitchMaterial adjustSwitch;
    private TextView pitchNoteView;
    private MaterialButton reset;
    private boolean suppress;
    private State before;

    public AudioEditSpecificAreaScreen(Context context) { super(context); }

    public AudioEditSpecificAreaScreen(Context context, AttributeSet attrs) { super(context, attrs); }

    public AudioEditSpecificAreaScreen(Context context, AttributeSet attrs, int defStyleAttr) { super(context, attrs, defStyleAttr); }

    public void setHost(Host host) {
        this.host = host;
        onOpen.add(this::refresh);
    }

    @Override
    public void init() {
        super.init();
        content = findViewById(R.id.audioContent);
        build();
    }

    /** Video and audio clips carry sound. */
    public static boolean supports(Clip clip) {
        return clip != null && (clip.type == com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType.AUDIO
                || (clip.type == com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType.VIDEO && clip.isClipHasAudio));
    }

    public boolean isOpen() { return getVisibility() == View.VISIBLE; }

    /** The toolbar's Audio button. */
    public void openForSelection() {
        Clip clip = host == null ? null : host.selectedClip();
        if (clip == null) { if (host != null) host.message(R.string.you_need_to_pick_a_clip_first); return; }
        if (!supports(clip)) { host.message(R.string.audio_clip_only); return; }
        host.clips().forget();
        open();
    }

    /** Another clip was picked: the panel follows, or closes when the new one carries no sound. */
    public void onSelectionChanged() {
        if (!isOpen()) return;
        if (host == null || !supports(host.selectedClip())) { close(); return; }
        refresh();
    }

    public void refresh() {
        Clip clip = host == null || host.clips().busy() ? null : host.selectedClip();
        if (clip == null || rows[0] == null) return;
        suppress = true;
        try {
            float longest = 0.1f;
            for (Clip c : host.clips().all()) longest = Math.max(longest, c.duration);
            final float dur = longest;
            rows[FADE_IN].slider.setRange(0f, dur);
            rows[FADE_OUT].slider.setRange(0f, dur);
            float t = host.currentTime();
            for (int i = 0; i < rows.length; i++) {
                final int row = i;
                rows[i].set(host.clips().number(c -> row == DUCK && !c.audioDuck && c != clip || row == DENOISE && !c.audioDenoise && c != clip || row == VOICE && c.voiceFilter == null && c != clip ? null : shown(c, row, t)));
                rows[i].setKeyMode(host.clips().keyMode(c -> inside(c, t), c -> modeOf(c, row, t)), host.clips().any(c -> inside(c, t)));
            }
            boolean oneKey = rows[PITCH] != null && pitchNoteView != null && countKeys(clip, ValueType.AudioPitch) == 1;
            if (pitchNoteView != null) pitchNoteView.setVisibility(oneKey ? View.VISIBLE : View.GONE);
            reset.setEnabled(host.clips().any(c -> !AudioFx.isDefault(c) || c.videoProperties.valueAudioPitch != 0f || AudioFx.isKeyed(c, ValueType.AudioPitch)
                    || c.audioNormalize || c.audioDuck || c.audioDenoise || c.voiceFilter != null));
            voiceButton.setText(host.clips().mixed(c -> String.valueOf(c.voiceFilter)) ? "-" : voiceName(VoiceFilter.find(clip.voiceFilter)));
            rows[VOICE].view.setVisibility(VoiceFilter.find(clip.voiceFilter) != null ? View.VISIBLE : View.GONE);
            adjustSwitch.setChecked(AudioFx.adjustPitch(clip) && !host.clips().mixed(AudioFx::adjustPitch));
            final boolean gains = host.clips().mixed(c -> c.audioNormalize ? String.format(Locale.US, "%.1f", c.audioNormalizeDb) : "");
            normalizeSwitch.setChecked(clip.audioNormalize && !host.clips().mixed(c -> c.audioNormalize));
            normalizeInfo.setText(gains ? "-" : clip.audioNormalize ? String.format(Locale.US, "%+.1f dB", clip.audioNormalizeDb) : "");
            duckSwitch.setChecked(clip.audioDuck && !host.clips().mixed(c -> c.audioDuck));
            rows[DUCK].view.setVisibility(clip.audioDuck ? View.VISIBLE : View.GONE);
            denoiseSwitch.setChecked(clip.audioDenoise && !host.clips().mixed(c -> c.audioDenoise));
            Clip audio = null;   // the clean-up is for clips with sound; of several, the first one is shown
            for (Clip c : host.clips().all()) if (audio == null && com.vanvatcorporation.doubleclips.VoiceCleanup.supports(c)) audio = c;
            boolean audioClip = audio != null;
            cleanupTitle.setVisibility(audioClip ? View.VISIBLE : View.GONE);
            cleanupGroup.setVisibility(audioClip ? View.VISIBLE : View.GONE);
            cleanupNote.setVisibility(audioClip ? View.VISIBLE : View.GONE);
            String mode = audio == null ? null : com.vanvatcorporation.doubleclips.VoiceCleanup.mode(audio);
            boolean modes = host.clips().mixed(c -> !com.vanvatcorporation.doubleclips.VoiceCleanup.supports(c) ? null : String.valueOf(com.vanvatcorporation.doubleclips.VoiceCleanup.mode(c)));
            if (modes) cleanupGroup.clearCheck();
            else cleanupGroup.check(mode == null ? cleanupIds[0] : com.vanvatcorporation.doubleclips.VoiceCleanup.ENHANCE.equals(mode) ? cleanupIds[2] : cleanupIds[1]);
            cleanupNote.setText(mode == null ? R.string.voice_cleanup_hint
                    : com.vanvatcorporation.doubleclips.VoiceCleanup.readyCopy(host.projectPath(), audio) != null ? R.string.voice_cleanup_ready
                    : R.string.voice_cleanup_pending);
            denoiseSwitch.setEnabled(mode == null || clip.audioDenoise);   // the clean-up already removes the noise
            rows[DENOISE].view.setVisibility(clip.audioDenoise ? View.VISIBLE : View.GONE);
        } finally {
            suppress = false;
        }
    }

    private static int countKeys(Clip c, ValueType type) {
        int n = 0;
        for (Keyframe k : c.keyframes.keyframes) if (k.animates(type)) n++;
        return n;
    }

    private static com.vanvatcorporation.doubleclips.activities.editing.ClipEditSpecificAreaScreen.KeyMode modeOf(Clip c, int i, float t) {
        com.vanvatcorporation.doubleclips.activities.editing.ClipEditSpecificAreaScreen.KeyMode off = com.vanvatcorporation.doubleclips.activities.editing.ClipEditSpecificAreaScreen.KeyMode.OFF;
        if (TYPES[i] == null || !AudioFx.isKeyed(c, TYPES[i])) return off;
        return c.keyframes.keyframeIndex(t - c.startTime, TYPES[i]) >= 0
                ? com.vanvatcorporation.doubleclips.activities.editing.ClipEditSpecificAreaScreen.KeyMode.ON_KEY
                : com.vanvatcorporation.doubleclips.activities.editing.ClipEditSpecificAreaScreen.KeyMode.ANIMATED;
    }

    // ---- the clip's values, in the units the rows show ------------------------------------------------

    /** Row index -> the keyed property (null for the fades). */
    private static final ValueType[] TYPES = {ValueType.AudioGain, ValueType.AudioPan, ValueType.AudioLeft, ValueType.AudioRight, null, null, ValueType.AudioPitch, null, null, null};
    /** Row index -> shown units per stored unit. */
    private static final float[] SCALE = {1f, 100f, 100f, 100f, 1f, 1f, 1f, 1f, 1f, 1f};

    private float now() { return host.currentTime(); }

    private static boolean inside(Clip c, float t) { return t >= c.startTime - 0.001f && t <= c.startTime + c.duration + 0.001f; }

    /** What undo puts back: the clip's properties, every keyframe and the fades. */
    private static final class State {
        final VideoProperties statics;
        final java.util.List<Keyframe> keys = new java.util.ArrayList<>();
        final float fadeIn, fadeOut;
        final boolean normalize, duck;
        final float normalizeDb;
        final Float duckDb;
        final boolean denoise;
        final float denoiseDb;
        final String voiceCleanup, voiceFilter;
        final Float voiceFilterAmount;

        State(Clip c) {
            AudioFx.migrate(c);
            statics = new VideoProperties(c.videoProperties);
            for (Keyframe k : c.keyframes.keyframes) keys.add(k.copy());
            fadeIn = c.audioFadeIn;
            fadeOut = c.audioFadeOut;
            normalize = c.audioNormalize;
            normalizeDb = c.audioNormalizeDb;
            duck = c.audioDuck;
            duckDb = c.audioDuckDb;
            denoise = c.audioDenoise;
            denoiseDb = c.audioDenoiseDb;
            voiceCleanup = c.voiceCleanup;
            voiceFilter = c.voiceFilter;
            voiceFilterAmount = c.voiceFilterAmount;
        }

        void restore(Clip c) {
            c.videoProperties = new VideoProperties(statics);
            c.keyframes.keyframes.clear();
            for (Keyframe k : keys) c.keyframes.keyframes.add(k.copy());
            c.audioFadeIn = fadeIn;
            c.audioFadeOut = fadeOut;
            c.audioNormalize = normalize;
            c.audioNormalizeDb = normalizeDb;
            c.audioDuck = duck;
            c.audioDuckDb = duckDb;
            c.audioDenoise = denoise;
            c.audioDenoiseDb = denoiseDb;
            c.voiceCleanup = voiceCleanup;
            c.voiceFilter = voiceFilter;
            c.voiceFilterAmount = voiceFilterAmount;
        }

        boolean sameAs(State o) {
            if (fadeIn != o.fadeIn || fadeOut != o.fadeOut || keys.size() != o.keys.size()) return false;
            if (normalize != o.normalize || normalizeDb != o.normalizeDb || duck != o.duck || !java.util.Objects.equals(duckDb, o.duckDb)) return false;
            if (denoise != o.denoise || denoiseDb != o.denoiseDb) return false;
            if (!java.util.Objects.equals(voiceCleanup, o.voiceCleanup)) return false;
            if (!java.util.Objects.equals(voiceFilter, o.voiceFilter) || !java.util.Objects.equals(voiceFilterAmount, o.voiceFilterAmount)) return false;
            for (ValueType t : ValueType.AUDIO_TYPES) if (statics.getValue(t) != o.statics.getValue(t)) return false;
            for (int i = 0; i < keys.size(); i++) {
                Keyframe a = keys.get(i), b = o.keys.get(i);
                if (a.getLocalTime() != b.getLocalTime() || a.easing != b.easing || !java.util.Objects.equals(a.channels, b.channels)) return false;
                for (ValueType t : ValueType.AUDIO_TYPES) if (a.value.getValue(t) != b.value.getValue(t)) return false;
            }
            return true;
        }
    }

    private static float shown(Clip c, int i, float globalTime) {
        if (i == DUCK) return AudioDuck.depthDb(c);
        if (i == VOICE) return c.voiceFilterAmount() * 100f;
        if (i == DENOISE) return com.vanvatcorporation.doubleclips.AudioDenoise.strength(c);
        if (TYPES[i] == null) return i == FADE_IN ? c.audioFadeIn : c.audioFadeOut;
        float raw = AudioFx.valueAt(c, TYPES[i], globalTime);
        return raw * SCALE[i];
    }

    private void begin() {
        Clip clip = host.selectedClip();
        before = clip == null ? null : new State(clip);
    }

    /** Writes the value live: through the key at the playhead (adding one) when the property is keyed, else the plain value. */
    private void live(int param, float value) {
        Clip clip = host.selectedClip();
        if (clip == null) return;
        if (param == VOICE) { if (clip.voiceFilter != null) clip.voiceFilterAmount = Math.round(clamp(value, 0f, 100f)) / 100f; return; }
        if (param == DENOISE) { clip.audioDenoiseDb = Math.round(clamp(value, com.vanvatcorporation.doubleclips.AudioDenoise.MIN_DB, com.vanvatcorporation.doubleclips.AudioDenoise.MAX_DB)); return; }
        if (param == DUCK) { clip.audioDuckDb = clamp(value, AudioDuck.MIN_DB, AudioDuck.MAX_DB); return; }
        if (TYPES[param] == null) {
            if (param == FADE_IN) clip.audioFadeIn = Math.max(0f, value); else clip.audioFadeOut = Math.max(0f, value);
            return;
        }
        float raw = clamp(value, rowMin(param), rowMax(param)) / SCALE[param];
        if (AudioFx.isKeyed(clip, TYPES[param])) {
            float t = now();
            if (!inside(clip, t)) return;
            clip.keyframes.setKey(TYPES[param], t - clip.startTime, raw, clip, host.frameRate(), host.easing());
        } else {
            AudioFx.migrate(clip);
            clip.videoProperties.setValue(raw, TYPES[param]);
        }
    }

    private float rowMin(int p) { return rows[p].min; }
    private float rowMax(int p) { return rows[p].max; }

    private void commit(int param, float value) {
        Clip clip = host.selectedClip();
        if (clip == null) return;
        State start = before != null ? before : new State(clip);
        before = null;
        live(param, value);
        finish(clip, start);
    }

    private void finish(Clip clip, State start) {
        State after = new State(clip);
        if (!start.sameAs(after)) host.execute(new AudioCommand(clip, start, after, host));
        host.keysChanged(clip);
        host.audioChanged(clip);
        refresh();
    }

    private void commitAll(int param, float value) {
        host.clips().each(() -> {
            Clip c = host.selectedClip();
            if (host.clips().several() && c != host.clips().first() && (param == DUCK && !c.audioDuck || param == DENOISE && !c.audioDenoise || param == VOICE && c.voiceFilter == null)) return;
            commit(param, value);
        });
        refresh();
    }

    private void setAdjustPitch(Clip clip, boolean checked) {
        if (AudioFx.adjustPitch(clip) == checked) return;
        final Boolean old = clip.audioAdjustPitch, now = checked;
        clip.audioAdjustPitch = now;
        host.execute(new CommandUtils.Command() {
            @Override public void execute() { clip.audioAdjustPitch = now; host.audioChanged(clip); }
            @Override public void undo() { clip.audioAdjustPitch = old; host.audioChanged(clip); refresh(); }
        });
        host.audioChanged(clip);
    }

    private void resetAll() { all(this::resetOne); }

    private void all(Runnable edit) {
        host.clips().each(edit);
        refresh();
    }

    private void resetOne() {
        Clip clip = host.selectedClip();
        if (clip == null) return;
        State start = new State(clip);
        for (ValueType t : ValueType.AUDIO_TYPES) {
            for (int i = clip.keyframes.keyframes.size() - 1; i >= 0; i--) {
                Keyframe k = clip.keyframes.keyframes.get(i);
                if (!k.animates(t)) continue;
                k.animate(t, false);
                if (com.vanvatcorporation.doubleclips.KeyframeChannels.holdsNothing(k.channels)) clip.keyframes.keyframes.remove(i);
            }
        }
        VideoProperties v = clip.videoProperties;
        v.valueAudioGain = 0f; v.valueAudioPan = 0f; v.valueAudioLeft = 1f; v.valueAudioRight = 1f; v.valueAudioPitch = 0f;
        clip.audioFadeIn = 0f; clip.audioFadeOut = 0f;
        // Normalize, ducking and noise reduction go back to off too (their amounts to the defaults); one undo step with the rest
        clip.audioNormalize = false; clip.audioNormalizeDb = 0f;
        clip.audioDuck = false; clip.audioDuckDb = null;
        clip.audioDenoise = false; clip.audioDenoiseDb = 0f;
        clip.voiceFilter = null; clip.voiceFilterAmount = null;
        finish(clip, start);
    }

    private void setVoiceFilter(String id) {
        Clip clip = host.selectedClip();
        if (clip == null || java.util.Objects.equals(clip.voiceFilter, id)) return;
        State start = new State(clip);
        clip.voiceFilter = id;
        finish(clip, start);
    }

    private String voiceName(VoiceFilter f) {
        if (f == null) return getContext().getString(R.string.voice_filter_none);
        return "vi".equals(getResources().getConfiguration().getLocales().get(0).getLanguage()) ? f.vietnamese : f.name;
    }

    /** The list of voice filters with a search box; a pick applies to the selected clips and closes it. */
    private void pickVoiceFilter() {
        final String[] groups = {"clean", "device", "place", "character"};
        final int[] groupNames = {R.string.voice_group_clean, R.string.voice_group_device, R.string.voice_group_place, R.string.voice_group_character};
        final java.util.List<String> ids = new java.util.ArrayList<>();
        final android.widget.ArrayAdapter<String> list = new android.widget.ArrayAdapter<>(getContext(), android.R.layout.simple_list_item_single_choice);
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        EditText search = new EditText(getContext());
        search.setHint(R.string.search_styles);
        search.setSingleLine(true);
        android.widget.ListView view = new android.widget.ListView(getContext());
        view.setChoiceMode(android.widget.ListView.CHOICE_MODE_SINGLE);
        view.setAdapter(list);
        box.addView(search, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(360)));
        final Clip shown = host.selectedClip();
        final boolean mixed = host.clips().mixed(c -> String.valueOf(c.voiceFilter));
        Runnable fill = () -> {
            String query = search.getText().toString();
            ids.clear();
            list.clear();
            view.clearChoices();
            if (query.trim().isEmpty()) { ids.add(null); list.add(voiceName(null)); }
            for (int g = 0; g < groups.length; g++) for (VoiceFilter f : VoiceFilter.ALL) {
                String group = getContext().getString(groupNames[g]);
                if (!f.group.equals(groups[g]) || !com.vanvatcorporation.doubleclips.StyleSearch.matches(query, f.name, f.vietnamese, group)) continue;
                ids.add(f.id);
                list.add(voiceName(f) + "  \u00b7  " + group);
            }
            if (!mixed && shown != null) for (int i = 0; i < ids.size(); i++) if (java.util.Objects.equals(ids.get(i), shown.voiceFilter)) view.setItemChecked(i, true);
            if (ids.isEmpty()) list.add(getContext().getString(R.string.nothing_found));
        };
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable e) { fill.run(); }
        });
        fill.run();
        final android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(getContext()).setTitle(R.string.voice_filter).setView(box)
                .setNegativeButton(android.R.string.cancel, null).show();
        view.setOnItemClickListener((parent, item, place, rowId) -> {
            if (place >= ids.size()) return;
            final String id = ids.get(place);
            dialog.dismiss();
            all(() -> setVoiceFilter(id));
        });
    }

    private void setDenoise(boolean on) {
        Clip clip = host.selectedClip();
        if (clip == null || clip.audioDenoise == on) return;
        State start = new State(clip);
        clip.audioDenoise = on;
        if (on && clip.audioDenoiseDb <= 0f) clip.audioDenoiseDb = com.vanvatcorporation.doubleclips.AudioDenoise.DEFAULT_DB;
        finish(clip, start);
    }

    /** Voice clean-up: one undo step; the cleaned copy is made in the background (host.audioChanged rebuilds the preview). */
    private void setVoiceCleanup(String mode) {
        Clip clip = host.selectedClip();
        if (clip == null || java.util.Objects.equals(clip.voiceCleanup, mode)) return;
        State start = new State(clip);
        clip.voiceCleanup = mode;
        finish(clip, start);
    }

    private void setDuck(boolean on) {
        Clip clip = host.selectedClip();
        if (clip == null || clip.audioDuck == on) return;
        State start = new State(clip);
        clip.audioDuck = on;
        finish(clip, start);
    }

    /** Peak normalize: switching it on measures each clip's loudest sample (off the main thread) and keeps the gain that brings it to -2 dBFS. */
    private void setNormalize(boolean on) {
        final java.util.List<Clip> clips = host.clips().all();
        clips.removeIf(c -> c.audioNormalize == on);
        if (clips.isEmpty()) return;
        if (!on) {
            host.clips().each(clips, () -> normalized(host.selectedClip(), false, 0f));
            refresh();
            return;
        }
        normalizeInfo.setText(R.string.audio_measuring);
        final int n = clips.size();
        final java.io.File[] wav = new java.io.File[n];
        final double[] from = new double[n], seconds = new double[n];
        for (int i = 0; i < n; i++) {
            Clip c = clips.get(i);
            wav[i] = new java.io.File(host.previewWavPath(c));
            from[i] = c.startClipTrim;
            seconds[i] = c.timeMap().sourceOffset(c.duration);
        }
        new Thread(() -> {
            final java.util.Map<Clip, Float> gains = new java.util.IdentityHashMap<>();
            for (int i = 0; i < n; i++) {
                float db = AudioNormalize.measureGainDb(wav[i], from[i], seconds[i]);
                if (!Float.isNaN(db)) gains.put(clips.get(i), db);
            }
            post(() -> {
                if (host == null || !host.clips().all().containsAll(clips)) return;   // something else was selected meanwhile
                if (gains.isEmpty()) host.message(R.string.audio_nothing_to_measure);
                else host.clips().each(new java.util.ArrayList<>(gains.keySet()), () -> normalized(host.selectedClip(), true, gains.get(host.selectedClip())));
                refresh();
            });
        }, "normalize-measure").start();
    }

    private void normalized(Clip clip, boolean on, float db) {
        State start = new State(clip);
        clip.audioNormalize = on;
        clip.audioNormalizeDb = db;
        finish(clip, start);
    }

    /** The diamond of a row: key the property at the playhead (from its value), or take the key there off. */
    private void diamond(int param) {
        Clip clip = host.selectedClip();
        if (clip == null || TYPES[param] == null) return;
        float t = now();
        if (!host.clips().any(c -> inside(c, t))) return;
        final ValueType type = TYPES[param];
        final Runnable toggle = () -> {
            host.clips().toggleKeys(c -> inside(c, t), c -> AudioFx.isKeyed(c, type) && c.keyframes.keyframeIndex(t - c.startTime, type) >= 0,
                    () -> toggleKey(host.selectedClip(), type, t));
            refresh();
        };
        if (type == ValueType.AudioPitch && !AudioFx.isKeyed(clip, type)) {
            // Keyframing the pitch is experimental: say so once before the first key.
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(getContext())
                    .setTitle(R.string.audio_pitch_keys_title)
                    .setMessage(R.string.audio_pitch_keys_message)
                    .setPositiveButton(android.R.string.ok, (d, w) -> toggle.run())
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return;
        }
        toggle.run();
    }

    private void toggleKey(Clip clip, ValueType type, float t) {
        State start = new State(clip);
        float local = t - clip.startTime;
        if (AudioFx.isKeyed(clip, type) && clip.keyframes.keyframeIndex(local, type) >= 0) {
            Float held = clip.keyframes.removeKey(type, local);
            if (!AudioFx.isKeyed(clip, type) && held != null) clip.videoProperties.setValue(held, type); // no longer animated: stays where it was
        } else {
            float v = AudioFx.valueAt(clip, type, t);
            clip.keyframes.setKey(type, local, v, clip, host.frameRate(), host.easing());
        }
        finish(clip, start);
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    private static final class AudioCommand implements CommandUtils.Command {
        private final Clip clip;
        private final State before, after;
        private final Host host;

        AudioCommand(Clip clip, State before, State after, Host host) {
            this.clip = clip; this.before = before; this.after = after; this.host = host;
        }

        @Override public void execute() { after.restore(clip); host.keysChanged(clip); host.audioChanged(clip); }

        @Override public void undo() { before.restore(clip); host.keysChanged(clip); host.audioChanged(clip); }
    }

    /** The playhead moved: the rows show the values there. */
    public void onPlayheadMoved() {
        if (isOpen() && host != null) refresh();
    }

    // ---- building ------------------------------------------------------------------------------------

    private void build() {
        rows[GAIN] = new Row(GAIN, R.string.audio_gain_db, -30f, 30f, 1);
        rows[PAN] = new Row(PAN, R.string.audio_pan, -100f, 100f, 0);
        rows[LEFT] = new Row(LEFT, R.string.audio_left_volume, 0f, 200f, 0);
        rows[RIGHT] = new Row(RIGHT, R.string.audio_right_volume, 0f, 200f, 0);
        rows[FADE_IN] = new Row(FADE_IN, R.string.audio_fade_in, 0f, 10f, 2);
        rows[FADE_OUT] = new Row(FADE_OUT, R.string.audio_fade_out, 0f, 10f, 2);
        rows[PITCH] = new Row(PITCH, R.string.audio_pitch_experimental, -12f, 12f, 1);
        rows[VOICE] = new Row(VOICE, R.string.voice_filter_strength, 0f, 100f, 0);
        TextView voiceTitle = new TextView(getContext());
        voiceTitle.setText(R.string.voice_filter);
        voiceTitle.setTextColor(primaryColor());
        voiceTitle.setPadding(dp(4), dp(4), dp(4), dp(2));
        content.addView(voiceTitle);
        voiceButton = new MaterialButton(getContext());
        voiceButton.setAllCaps(false);
        voiceButton.setOnClickListener(v -> { if (host != null && host.selectedClip() != null) pickVoiceFilter(); });
        content.addView(voiceButton, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(rows[VOICE].view);
        rows[VOICE].view.setVisibility(View.GONE);
        // Only the rows made so far; the duck and noise rows are made (and placed under their switches) further down.
        for (int i = GAIN; i <= PITCH; i++) content.addView(rows[i].view);
        pitchNoteView = new TextView(getContext());
        pitchNoteView.setText(R.string.audio_pitch_one_key);
        pitchNoteView.setTextSize(11f);
        pitchNoteView.setTextColor(secondaryColor());
        pitchNoteView.setPadding(dp(4), dp(2), dp(4), dp(4));
        pitchNoteView.setVisibility(View.GONE);
        content.addView(pitchNoteView);

        adjustSwitch = new com.google.android.material.switchmaterial.SwitchMaterial(getContext());
        adjustSwitch.setText(R.string.audio_adjust_pitch);
        adjustSwitch.setTextColor(primaryColor());
        adjustSwitch.setOnCheckedChangeListener((v, checked) -> {
            if (suppress || host == null) return;
            Clip clip = host.selectedClip();
            if (clip == null) return;
            host.clips().each(() -> setAdjustPitch(host.selectedClip(), checked));
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(8);
        content.addView(adjustSwitch, sp);
        TextView adjustNote = new TextView(getContext());
        adjustNote.setText(R.string.audio_adjust_pitch_note);
        adjustNote.setTextSize(11f);
        adjustNote.setTextColor(secondaryColor());
        adjustNote.setPadding(dp(4), dp(2), dp(4), dp(4));
        content.addView(adjustNote);

        rows[DUCK] = new Row(DUCK, R.string.audio_duck_depth, -30f, 0f, 1);
        rows[DENOISE] = new Row(DENOISE, R.string.audio_denoise_db, com.vanvatcorporation.doubleclips.AudioDenoise.MIN_DB, com.vanvatcorporation.doubleclips.AudioDenoise.MAX_DB, 0);
        denoiseSwitch = new com.google.android.material.switchmaterial.SwitchMaterial(getContext());
        denoiseSwitch.setText(R.string.audio_denoise);
        denoiseSwitch.setTextColor(primaryColor());
        denoiseSwitch.setOnCheckedChangeListener((v, checked) -> { if (!suppress && host != null) all(() -> { if (!checked || com.vanvatcorporation.doubleclips.VoiceCleanup.mode(host.selectedClip()) == null) setDenoise(checked); }); });
        normalizeSwitch = new com.google.android.material.switchmaterial.SwitchMaterial(getContext());
        normalizeSwitch.setText(R.string.audio_normalize);
        normalizeSwitch.setTextColor(primaryColor());
        normalizeInfo = new TextView(getContext());
        normalizeInfo.setTextSize(11f);
        normalizeInfo.setTextColor(secondaryColor());
        normalizeInfo.setPadding(dp(4), 0, dp(4), dp(4));
        duckSwitch = new com.google.android.material.switchmaterial.SwitchMaterial(getContext());
        duckSwitch.setText(R.string.audio_duck);
        duckSwitch.setTextColor(primaryColor());
        normalizeSwitch.setOnCheckedChangeListener((v, checked) -> { if (!suppress && host != null) setNormalize(checked); });
        duckSwitch.setOnCheckedChangeListener((v, checked) -> { if (!suppress && host != null) all(() -> setDuck(checked)); });
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        np.topMargin = dp(8);
        cleanupTitle = new TextView(getContext());
        cleanupTitle.setText(R.string.voice_cleanup);
        cleanupTitle.setTextColor(primaryColor());
        cleanupTitle.setPadding(dp(4), dp(8), dp(4), dp(2));
        content.addView(cleanupTitle);
        cleanupGroup = new android.widget.RadioGroup(getContext());
        cleanupGroup.setOrientation(android.widget.RadioGroup.HORIZONTAL);
        cleanupGroup.setBaselineAligned(false);      // a name on two lines was pushed down and cut off
        int[] labels = {R.string.voice_cleanup_off, R.string.voiceover_echo_reduction, R.string.voiceover_enhance};
        for (int i = 0; i < 3; i++) {
            android.widget.RadioButton b = new android.widget.RadioButton(getContext());
            b.setId(cleanupIds[i]);
            b.setText(labels[i]);
            b.setTextColor(primaryColor());
            cleanupGroup.addView(b, new android.widget.RadioGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        cleanupGroup.setOnCheckedChangeListener((g, id) -> {
            if (suppress || host == null) return;
            if (id == View.NO_ID) return;
            final String mode = id == cleanupIds[2] ? com.vanvatcorporation.doubleclips.VoiceCleanup.ENHANCE
                    : id == cleanupIds[1] ? com.vanvatcorporation.doubleclips.VoiceCleanup.ECHO : null;
            all(() -> { if (com.vanvatcorporation.doubleclips.VoiceCleanup.supports(host.selectedClip())) setVoiceCleanup(mode); });
        });
        content.addView(cleanupGroup);
        cleanupNote = new TextView(getContext());
        cleanupNote.setTextSize(11f);
        cleanupNote.setTextColor(secondaryColor());
        cleanupNote.setPadding(dp(4), dp(2), dp(4), dp(4));
        content.addView(cleanupNote);
        content.addView(normalizeSwitch, np);
        content.addView(normalizeInfo);
        content.addView(denoiseSwitch, np);
        content.addView(rows[DENOISE].view);
        rows[DENOISE].view.setVisibility(View.GONE);
        content.addView(duckSwitch, np);
        content.addView(rows[DUCK].view);
        rows[DUCK].view.setVisibility(View.GONE);

        reset = new MaterialButton(getContext());
        reset.setText(R.string.audio_reset);
        reset.setAllCaps(false);
        reset.setOnClickListener(v -> resetAll());
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(12);
        content.addView(reset, rp);

        TextView note = new TextView(getContext());
        note.setText(R.string.audio_note);
        note.setTextSize(11f);
        note.setTextColor(secondaryColor());
        note.setPadding(dp(4), dp(8), dp(4), dp(4));
        content.addView(note);
    }

    private final class Row {
        final int param;
        final int decimals;
        final LinearLayout view;
        final RulerSliderView slider;
        final EditText number;
        final ImageView diamond;
        final float min, max;
        /** What the box said before anyone typed. */
        private String said;

        Row(int param, int labelRes, float min, float max, int decimals) {
            this.param = param;
            this.min = min;
            this.max = max;
            this.decimals = decimals;
            Context context = getContext();
            view = new LinearLayout(context);
            view.setOrientation(LinearLayout.HORIZONTAL);
            view.setGravity(Gravity.CENTER_VERTICAL);

            TextView label = new TextView(context);
            label.setText(labelRes);
            label.setTextSize(14f);
            label.setTextColor(primaryColor());
            view.addView(label, new LinearLayout.LayoutParams(dp(78), ViewGroup.LayoutParams.WRAP_CONTENT));

            slider = new RulerSliderView(context);
            slider.setRange(min, max);
            slider.setListener(new RulerSliderView.Listener() {
                @Override public void onStart() { if (host != null) begin(); }
                @Override public void onChanging(float value) {
                    number.setText(format(value));
                    if (!suppress && host != null) live(Row.this.param, value);
                }
                @Override public void onCommit(float value) { if (host != null) commitAll(Row.this.param, value); }
            });
            view.addView(slider, new LinearLayout.LayoutParams(0, dp(44), 1f));

            number = new EditText(context);
            number.setBackground(null);
            number.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            number.setSingleLine(true);
            number.setTextSize(15f);
            number.setTextColor(secondaryColor());
            number.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
            number.setImeOptions(EditorInfo.IME_ACTION_DONE);
            number.setSelectAllOnFocus(true);
            number.setOnEditorActionListener((v, actionId, event) -> {
                if (actionId == EditorInfo.IME_ACTION_DONE) { typed(); number.clearFocus(); }
                return false;
            });
            number.setOnFocusChangeListener((v, hasFocus) -> { if (!hasFocus) typed(); });
            view.addView(number, new LinearLayout.LayoutParams(dp(60), ViewGroup.LayoutParams.WRAP_CONTENT));

            diamond = new ImageView(context);
            diamond.setScaleType(ImageView.ScaleType.FIT_CENTER);
            diamond.setPadding(dp(5), dp(5), dp(5), dp(5));
            if (TYPES[param] != null) {
                diamond.setOnClickListener(v -> { if (host != null) diamond(Row.this.param); });
                view.addView(diamond, new LinearLayout.LayoutParams(dp(36), dp(36)));
                setKeyMode(com.vanvatcorporation.doubleclips.activities.editing.ClipEditSpecificAreaScreen.KeyMode.OFF, true);
            }
        }

        void setKeyMode(com.vanvatcorporation.doubleclips.activities.editing.ClipEditSpecificAreaScreen.KeyMode mode, boolean enabled) {
            if (TYPES[param] == null) return;
            diamond.setImageResource(mode == com.vanvatcorporation.doubleclips.activities.editing.ClipEditSpecificAreaScreen.KeyMode.ON_KEY ? R.drawable.ic_key_on
                    : (mode == com.vanvatcorporation.doubleclips.activities.editing.ClipEditSpecificAreaScreen.KeyMode.ANIMATED ? R.drawable.ic_key_animated : R.drawable.ic_key_off));
            if (mode == com.vanvatcorporation.doubleclips.activities.editing.ClipEditSpecificAreaScreen.KeyMode.OFF) {
                diamond.setImageTintList(ColorStateList.valueOf(secondaryColor()));
            } else {
                diamond.setImageTintList(ColorStateList.valueOf(getContext().getColor(R.color.keyframe_active)));
            }
            diamond.setEnabled(enabled);
            diamond.setAlpha(enabled ? 1f : 0.3f);
        }

        void set(float value) {
            PanelClips.show(slider, number, value, slider.getMin(), slider.getMax(), this::format);
            said = Float.isNaN(value) ? "-" : format(value);
        }

        private String format(float v) {
            return String.format(Locale.US, "%." + decimals + "f", v);
        }

        private void typed() {
            if (suppress || host == null) return;
            try {
                float v = Float.parseFloat(number.getText().toString().trim().replace(',', '.'));
                if (number.getText().toString().equals(said)) return;
                commitAll(param, v);
            } catch (NumberFormatException e) {
                refresh();
            }
        }
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private int primaryColor() {
        TypedArray a = getContext().obtainStyledAttributes(new int[]{android.R.attr.textColorPrimary});
        int c = a.getColor(0, 0xFFFFFFFF);
        a.recycle();
        return c;
    }

    private int secondaryColor() {
        TypedArray a = getContext().obtainStyledAttributes(new int[]{android.R.attr.textColorSecondary});
        int c = a.getColor(0, 0xFF888888);
        a.recycle();
        return c;
    }
}
