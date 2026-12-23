package com.vanvatcorporation.doubleclips.activities.editing;

import android.content.Context;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.AnimStrength;
import com.vanvatcorporation.doubleclips.ClipAnimation;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.AnimationClip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.EffectTemplate;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Keyframe;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;
import com.vanvatcorporation.doubleclips.KeyframeChannels;

import java.util.ArrayList;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The In / Out animation (with a text's own In / Out / Loop) and the effect of several selected clips. One clip has these in its own
 * editor; here a change goes onto every selected clip at once, as one undo step, and "-" stands where the clips differ.
 */
public final class LooksPanel {

    public enum Kind { ANIMATION, EFFECT }

    public interface Host {
        PanelClips clips(Kind kind);
        float currentTime();
        /** The clip's effect strength at the playhead. */
        float effectStrength(Clip clip);
        void setKey(Clip clip, ValueType type, float localTime, float value);
        /** Runs {@code change} on the clip as an undo step of its looks and keyframes. */
        void edit(String name, Clip clip, Runnable change);
    }

    private final PanelScreen panel;
    private final Host host;
    private final Context context;
    private Kind kind = Kind.ANIMATION;
    private AnimationPicker in, out;
    private TextAnimationRows textRows;
    private ClipEffectPicker effect;

    public LooksPanel(PanelScreen panel, Host host) {
        this.panel = panel;
        this.host = host;
        this.context = panel.getContext();
        panel.onClose.add(() -> {
            View focused = panel.findFocus();
            if (focused != null) focused.clearFocus();   // a number still being typed counts
        });
    }

    public static boolean supports(Clip c) {
        return c != null && (c.type == EditingActivity.ClipType.VIDEO || c.type == EditingActivity.ClipType.IMAGE || c.type == EditingActivity.ClipType.TEXT);
    }

    public void open(Kind kind) {
        this.kind = kind;
        clips().forget();
        panel.title.setText(kind == Kind.ANIMATION ? R.string.panel_animation : R.string.effect);
        build();
        panel.open();
        refresh();
    }

    private PanelClips clips() { return host.clips(kind); }

    // ---- views ---------------------------------------------------------------------------------

    private void build() {
        panel.content.removeAllViews();
        in = out = null;
        textRows = null;
        effect = null;
        if (clips().all().isEmpty()) {
            note(R.string.looks_not_for_these);
            return;
        }
        note(R.string.multi_mixed_hint);
        if (clips().all().size() < clips().selected())
            ((TextView) note(R.string.multi_mixed_hint)).setText(context.getString(R.string.looks_some_only, clips().all().size(), clips().selected()));
        if (kind == Kind.EFFECT) buildEffect();
        else {
            in = animation(true);
            out = animation(false);
            if (clips().any(c -> c.type == EditingActivity.ClipType.TEXT)) {
                textRows = new TextAnimationRows(context);
                panel.content.addView(textRows);
            }
        }
    }

    private View note(int text) {
        TextView v = new TextView(context);
        v.setText(text);
        v.setTextSize(12);
        v.setAlpha(0.7f);
        v.setPadding(dp(16), dp(6), dp(16), dp(6));
        panel.content.addView(v);
        return v;
    }

    private int dp(float v) { return Math.round(v * context.getResources().getDisplayMetrics().density); }

    private LinearLayout row(LinearLayout column, int label) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        TextView t = new TextView(context);
        t.setText(label);
        t.setTextSize(15);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        column.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));
        return row;
    }

    private AnimationPicker animation(boolean isIn) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        panel.content.addView(column);
        Spinner type = new Spinner(context);
        row(column, isIn ? R.string.in_animation : R.string.out_animation).addView(type, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        EditText seconds = new EditText(context);
        seconds.setBackground(null);
        seconds.setGravity(Gravity.END);
        seconds.setSingleLine(true);
        seconds.setTextSize(15);
        seconds.setImeOptions(EditorInfo.IME_ACTION_DONE);
        seconds.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        row(column, R.string.text_animation_duration).addView(seconds, new LinearLayout.LayoutParams(dp(90), LinearLayout.LayoutParams.WRAP_CONTENT));

        AnimationPicker picker = new AnimationPicker(context, type, seconds, isIn ? ClipAnimation.Direction.IN : ClipAnimation.Direction.OUT);
        final String name = isIn ? "In Animation" : "Out Animation";
        picker.onPicked = () -> {
            final String id = picker.getTypeId();
            final Float lasts = "none".equals(id) ? null : number(seconds);
            edit(name, c -> {
                AnimationClip slot = slot(c, isIn);
                slot.type = id;
                if (lasts != null && lasts > 0f) slot.duration = lasts;
            });
        };
        whenTyped(seconds, v -> { if (v > 0f) edit(name + " duration", c -> slot(c, isIn).duration = v); });
        picker.onStrengthDone = () -> {
            final float v = AnimStrength.clamp(picker.getStrength());
            strength(name + " strength", AnimStrength.typeOf(isIn), c -> hasAnimation(c, isIn), v, (c, value) -> slot(c, isIn).strength = value);
        };
        picker.onStrengthDiamond = () -> diamond(name + " strength", AnimStrength.typeOf(isIn), c -> hasAnimation(c, isIn),
                c -> AnimStrength.at(c, isIn, host.currentTime()), (c, value) -> slot(c, isIn).strength = AnimStrength.clamp(value));
        return picker;
    }

    private void buildEffect() {
        View section = LayoutInflater.from(context).inflate(R.layout.view_clip_effect_section, panel.content, false);
        panel.content.addView(section);
        effect = new ClipEffectPicker(context, section);
        effect.onStyleChanged = () -> {
            final String style = effect.getStyleId();
            final float strength = effect.getStrength();
            effect.clearStyleChanged();
            edit("Clip Effect", c -> {
                if (style.isEmpty()) {
                    c.clipEffect = null;
                    for (Keyframe k : new ArrayList<>(c.keyframes.keyframes)) {
                        k.animate(ValueType.Strength, false);
                        if (KeyframeChannels.holdsNothing(k.channels)) c.keyframes.keyframes.remove(k);
                    }
                } else {
                    if (c.clipEffect == null) c.clipEffect = new EffectTemplate(style, 0, 0);
                    c.clipEffect.style = style;
                    setEffectStrength(c, strength);
                }
            });
        };
        effect.onStrengthDone = () -> strength("Clip Effect strength", ValueType.Strength, LooksPanel::hasEffect, effect.getStrength(), LooksPanel::setEffectStrength);
        effect.onStrengthDiamond = () -> diamond("Clip Effect strength", ValueType.Strength, LooksPanel::hasEffect, host::effectStrength, LooksPanel::setEffectStrength);
        whenTyped(effect.startField(), v -> edit("Clip Effect start", c -> {
            if (!hasEffect(c)) return;
            c.clipEffect.offset = v < 0f || v >= c.duration ? 0.0 : v;   // past the end it would never show
            if (c.clipEffect.offset + c.clipEffect.duration >= c.duration - 0.001) c.clipEffect.duration = 0.0;
        }));
        whenTyped(effect.durationField(), v -> edit("Clip Effect duration", c -> {
            if (!hasEffect(c)) return;
            double room = c.duration - Math.max(c.clipEffect.offset, 0.0);
            c.clipEffect.duration = v <= 0f || v >= room - 0.001 ? 0.0 : v;   // 0: until the clip's end
        }));
    }

    // ---- showing -------------------------------------------------------------------------------

    public void onSelectionChanged() {
        if (!panel.isOpen()) return;
        if (clips().shown() == null) { panel.close(); return; }
        build();
        refresh();
    }

    public void onPlayheadMoved() { if (panel.isOpen() && !clips().busy()) refreshStrengths(); }

    public void refresh() {
        if (!panel.isOpen() || clips().busy() || clips().all().isEmpty()) return;
        PanelClips clips = clips();
        Clip shown = clips.shown();
        if (in != null) {
            for (boolean isIn : new boolean[]{true, false}) {
                AnimationClip slot = AnimStrength.slot(shown, isIn);
                (isIn ? in : out).showSeveral(slot, clips.mixed(c -> typeOf(c, isIn)),
                        clips.number(c -> hasAnimation(c, isIn) ? (Float) AnimStrength.slot(c, isIn).duration : c == shown && slot != null ? (Float) slot.duration : null));
            }
        }
        if (textRows != null) {
            Clip text = null;
            for (Clip c : clips.all()) if (text == null && c.type == EditingActivity.ClipType.TEXT) text = c;
            textRows.showSeveral(text, clips, change -> edit("Text Animation", c -> { if (c.type == EditingActivity.ClipType.TEXT) change.accept(c); }));
        }
        if (effect != null) {
            effect.showSeveral(shown, host.effectStrength(shown), clips.mixed(LooksPanel::styleOf),
                    clips.mixed(c -> hasEffect(c) ? (Float) (float) Math.max(c.clipEffect.offset, 0.0) : null),
                    clips.mixed(c -> hasEffect(c) ? (Float) (float) (c.clipEffect.duration > 0 ? c.clipEffect.duration : Math.max(c.duration - Math.max(c.clipEffect.offset, 0.0), 0.0)) : null));
        }
        refreshStrengths();
    }

    private void refreshStrengths() {
        PanelClips clips = clips();
        if (in != null) {
            for (boolean isIn : new boolean[]{true, false}) {
                AnimationPicker p = isIn ? in : out;
                p.setStrengthValue(clips.number(c -> hasAnimation(c, isIn) ? (Float) AnimStrength.at(c, isIn, host.currentTime()) : null));
                p.setStrengthKeyMode(mode(AnimStrength.typeOf(isIn), c -> hasAnimation(c, isIn)), clips.any(this::inside));
            }
        }
        if (effect != null) {
            effect.setStrengthValue(clips.number(c -> hasEffect(c) ? (Float) host.effectStrength(c) : null));
            effect.setStrengthKeyMode(mode(ValueType.Strength, LooksPanel::hasEffect), clips.any(this::inside));
        }
    }

    private ClipEditSpecificAreaScreen.KeyMode mode(ValueType type, java.util.function.Predicate<Clip> has) {
        return clips().keyMode(this::inside, c -> !has.test(c) ? null : !c.keyframes.isAnimated(type) ? ClipEditSpecificAreaScreen.KeyMode.OFF
                : c.keyframes.keyframeIndex(local(c), type) >= 0 ? ClipEditSpecificAreaScreen.KeyMode.ON_KEY : ClipEditSpecificAreaScreen.KeyMode.ANIMATED);
    }

    // ---- editing -------------------------------------------------------------------------------

    private void edit(String name, Consumer<Clip> change) {
        clips().each(() -> {
            Clip c = clips().shown();
            host.edit(name, c, () -> change.accept(c));
        });
        refresh();
    }

    /** A strength let go: the plain value, or the key at the playhead for a clip that has keys (when the playhead is on it). */
    private void strength(String name, ValueType type, java.util.function.Predicate<Clip> has, float v, BiConsumer<Clip, Float> plain) {
        if (Float.isNaN(v)) return;
        edit(name, c -> {
            if (!has.test(c)) return;
            if (!c.keyframes.isAnimated(type)) plain.accept(c, v);
            else if (inside(c)) host.setKey(c, type, local(c), v);
        });
    }

    private void diamond(String name, ValueType type, java.util.function.Predicate<Clip> has, Function<Clip, Float> now, BiConsumer<Clip, Float> plain) {
        clips().toggleKeys(c -> inside(c) && has.test(c), c -> c.keyframes.keyframeIndex(local(c), type) >= 0, () -> {
            Clip c = clips().shown();
            if (!inside(c) || !has.test(c)) return;
            host.edit(name, c, () -> {
                if (c.keyframes.keyframeIndex(local(c), type) >= 0) {
                    Float removed = c.keyframes.removeKey(type, local(c));
                    if (removed != null && !c.keyframes.isAnimated(type)) plain.accept(c, removed);   // the strength stays where it was
                } else {
                    host.setKey(c, type, local(c), now.apply(c));
                }
            });
        });
        refresh();
    }

    /** Calls {@code then} once a number was typed and left (or Done was pressed); text that is the same or no number changes nothing. */
    private void whenTyped(EditText field, Consumer<Float> then) {
        final String[] before = {""};
        final Runnable done = () -> {
            String text = field.getText().toString().trim();
            Float v = number(field);
            if (text.equals(before[0])) return;
            before[0] = text;
            if (v != null) then.accept(v); else refresh();
        };
        field.setOnFocusChangeListener((view, focused) -> {
            if (focused) before[0] = field.getText().toString().trim();
            else done.run();
        });
        field.setOnEditorActionListener((view, action, event) -> { field.clearFocus(); return false; });
    }

    private static Float number(EditText field) {
        try {
            float v = Float.parseFloat(field.getText().toString().trim().replace(',', '.'));
            return Float.isNaN(v) || Float.isInfinite(v) ? null : v;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ---- a clip --------------------------------------------------------------------------------

    private boolean inside(Clip c) { return host.currentTime() >= c.startTime - 0.001f && host.currentTime() <= c.startTime + c.duration + 0.001f; }

    private float local(Clip c) { return Math.min(Math.max(host.currentTime() - c.startTime, 0f), c.duration); }

    private static AnimationClip slot(Clip c, boolean isIn) {
        AnimationClip s = AnimStrength.slot(c, isIn);
        if (s != null) return s;
        s = new AnimationClip("none", 0.5f);
        if (isIn) c.inAnimation = s; else c.outAnimation = s;
        return s;
    }

    private static String typeOf(Clip c, boolean isIn) {
        AnimationClip s = AnimStrength.slot(c, isIn);
        return s == null || s.type == null || s.type.isEmpty() ? "none" : s.type;
    }

    public static boolean hasAnimation(Clip c, boolean isIn) { return !"none".equals(typeOf(c, isIn)); }

    private static String styleOf(Clip c) { return c.clipEffect == null || c.clipEffect.style == null || "none".equals(c.clipEffect.style) ? "" : c.clipEffect.style; }

    public static boolean hasEffect(Clip c) { return !styleOf(c).isEmpty(); }

    private static void setEffectStrength(Clip c, float v) {
        if (c.clipEffect == null) return;
        if (c.clipEffect.params == null) c.clipEffect.params = new java.util.HashMap<>();
        c.clipEffect.params.put("intensity", (double) v);
    }
}
