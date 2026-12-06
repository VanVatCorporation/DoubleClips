package com.vanvatcorporation.doubleclips.activities.editing;

import android.content.Context;
import android.content.res.TypedArray;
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
import com.vanvatcorporation.doubleclips.AudioFx;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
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
        Clip selectedClip();
        void execute(CommandUtils.Command command);
        /** The audio effects of {@code clip} changed (a drag, a typed number, undo, redo): redraw what shows them (the waveform). */
        void audioChanged(Clip clip);
        void message(int stringRes);
    }

    private static final int GAIN = 0, PAN = 1, LEFT = 2, RIGHT = 3, FADE_IN = 4, FADE_OUT = 5, PITCH = 6;

    private Host host;
    private LinearLayout content;
    private final Row[] rows = new Row[7];
    private com.google.android.material.switchmaterial.SwitchMaterial adjustSwitch;
    private MaterialButton reset;
    private boolean suppress;
    private float[] before;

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
        open();
    }

    /** Another clip was picked: the panel follows, or closes when the new one carries no sound. */
    public void onSelectionChanged() {
        if (!isOpen()) return;
        if (host == null || !supports(host.selectedClip())) { close(); return; }
        refresh();
    }

    public void refresh() {
        Clip clip = host == null ? null : host.selectedClip();
        if (clip == null || rows[0] == null) return;
        suppress = true;
        try {
            float dur = Math.max(0.1f, clip.duration);
            rows[FADE_IN].slider.setRange(0f, dur);
            rows[FADE_OUT].slider.setRange(0f, dur);
            float[] v = read(clip);
            for (int i = 0; i < rows.length; i++) rows[i].set(v[i]);
            reset.setEnabled(!AudioFx.isDefault(clip) || clip.audioPitchSemitones != 0f);
            adjustSwitch.setChecked(AudioFx.adjustPitch(clip));
        } finally {
            suppress = false;
        }
    }

    // ---- the clip's values, in the units the rows show ------------------------------------------------

    private static float[] read(Clip c) {
        return new float[]{c.audioGainDb, c.audioPan * 100f, AudioFx.volumeL(c) * 100f, AudioFx.volumeR(c) * 100f, c.audioFadeIn, c.audioFadeOut, c.audioPitchSemitones};
    }

    private static void write(Clip c, float[] v) {
        c.audioGainDb = clamp(v[GAIN], AudioFx.GAIN_MIN_DB, AudioFx.GAIN_MAX_DB);
        c.audioPan = clamp(v[PAN], -100f, 100f) / 100f;
        c.audioVolumeL = v[LEFT] == 100f ? null : clamp(v[LEFT], 0f, 200f) / 100f;
        c.audioVolumeR = v[RIGHT] == 100f ? null : clamp(v[RIGHT], 0f, 200f) / 100f;
        c.audioFadeIn = Math.max(0f, v[FADE_IN]);
        c.audioFadeOut = Math.max(0f, v[FADE_OUT]);
        c.audioPitchSemitones = clamp(v[PITCH], -12f, 12f);
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    private void begin() {
        Clip clip = host.selectedClip();
        before = clip == null ? null : read(clip);
    }

    private void live(int param, float value) {
        Clip clip = host.selectedClip();
        if (clip == null) return;
        float[] v = read(clip);
        v[param] = value;
        write(clip, v);
    }

    private void commit(int param, float value) {
        Clip clip = host.selectedClip();
        if (clip == null) return;
        float[] start = before != null ? before : read(clip);
        before = null;
        float[] after = read(clip);
        after[param] = value;
        write(clip, after);
        after = read(clip);
        if (!java.util.Arrays.equals(start, after)) host.execute(new AudioCommand(clip, start, after, host));
        host.audioChanged(clip);
        refresh();
    }

    private void resetAll() {
        Clip clip = host.selectedClip();
        if (clip == null) return;
        float[] start = read(clip);
        float[] defaults = {0f, 0f, 100f, 100f, 0f, 0f, 0f};
        if (java.util.Arrays.equals(start, defaults)) return;
        write(clip, defaults);
        host.execute(new AudioCommand(clip, start, read(clip), host));
        host.audioChanged(clip);
        refresh();
    }

    private static final class AudioCommand implements CommandUtils.Command {
        private final Clip clip;
        private final float[] before, after;
        private final Host host;

        AudioCommand(Clip clip, float[] before, float[] after, Host host) {
            this.clip = clip; this.before = before.clone(); this.after = after.clone(); this.host = host;
        }

        @Override public void execute() { write(clip, after); host.audioChanged(clip); }

        @Override public void undo() { write(clip, before); host.audioChanged(clip); }
    }

    // ---- building ------------------------------------------------------------------------------------

    private void build() {
        rows[GAIN] = new Row(GAIN, R.string.audio_gain_db, -30f, 30f, 1);
        rows[PAN] = new Row(PAN, R.string.audio_pan, -100f, 100f, 0);
        rows[LEFT] = new Row(LEFT, R.string.audio_left_volume, 0f, 200f, 0);
        rows[RIGHT] = new Row(RIGHT, R.string.audio_right_volume, 0f, 200f, 0);
        rows[FADE_IN] = new Row(FADE_IN, R.string.audio_fade_in, 0f, 10f, 2);
        rows[FADE_OUT] = new Row(FADE_OUT, R.string.audio_fade_out, 0f, 10f, 2);
        rows[PITCH] = new Row(PITCH, R.string.audio_pitch, -12f, 12f, 1);
        for (Row r : rows) content.addView(r.view);

        adjustSwitch = new com.google.android.material.switchmaterial.SwitchMaterial(getContext());
        adjustSwitch.setText(R.string.audio_adjust_pitch);
        adjustSwitch.setTextColor(primaryColor());
        adjustSwitch.setOnCheckedChangeListener((v, checked) -> {
            if (suppress || host == null) return;
            Clip clip = host.selectedClip();
            if (clip == null || AudioFx.adjustPitch(clip) == checked) return;
            final Boolean old = clip.audioAdjustPitch, now = checked;
            clip.audioAdjustPitch = now;
            host.execute(new CommandUtils.Command() {
                @Override public void execute() { clip.audioAdjustPitch = now; host.audioChanged(clip); }
                @Override public void undo() { clip.audioAdjustPitch = old; host.audioChanged(clip); refresh(); }
            });
            host.audioChanged(clip);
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

        Row(int param, int labelRes, float min, float max, int decimals) {
            this.param = param;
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
                @Override public void onCommit(float value) { if (host != null) commit(Row.this.param, value); }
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
        }

        void set(float value) {
            slider.setValue(value);
            if (!number.hasFocus()) number.setText(format(value));
        }

        private String format(float v) {
            return String.format(Locale.US, "%." + decimals + "f", v);
        }

        private void typed() {
            if (suppress || host == null) return;
            try {
                float v = Float.parseFloat(number.getText().toString().trim().replace(',', '.'));
                begin();
                commit(param, v);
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
