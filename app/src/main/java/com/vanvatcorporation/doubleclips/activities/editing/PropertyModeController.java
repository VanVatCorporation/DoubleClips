package com.vanvatcorporation.doubleclips.activities.editing;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.TypedArray;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.RelativeLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.google.android.material.switchmaterial.SwitchMaterial;
import com.vanvatcorporation.doubleclips.Perspective;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;
import com.warkiz.widget.IndicatorSeekBar;
import com.warkiz.widget.OnSeekChangeListener;
import com.warkiz.widget.SeekParams;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The clip sheet's Simple / Advanced switch (the desktop pane's, on mobile).
 *
 * Simple: almost every property is a slider. The properties that are text boxes in the layout (position, rotation, scale, pivot,
 * hue, volume) get a slider under their row; the five that already are sliders (opacity, speed, saturation, brightness,
 * temperature) are untouched. Advanced: every property is a text box. The sliders of the five are hidden and a text box takes
 * their place under the row (the row itself, with its keyframe diamond, always stays).
 *
 * The sheet still reads and writes the ORIGINAL views (apply on close), so each companion only mirrors one of them.
 * "Uniform scale": while on, typing or dragging Scale X / Y moves the other axis by the same factor (their ratio is kept).
 */
public final class PropertyModeController {

    private static final String PREFS = "properties_mode";
    private static final String KEY_ADVANCED = "advanced", KEY_UNIFORM = "uniform_scale";

    private final Context context;
    private final ClipEditSpecificAreaScreen sheet;
    private final SharedPreferences prefs;
    private final List<Item> items = new ArrayList<>();
    private boolean advanced;
    private boolean syncing;
    private Item scaleX, scaleY;
    private final Item[] corners = new Item[8];
    /** Called when the box or the perspective was changed by a slider or a typed number, so that the preview can follow. */
    public Runnable onPlacementEdited;

    /** One property: the original view the sheet reads, and its companion in the other mode. */
    private final class Item {
        final String label;
        final EditText field;            // a text-box property, or null
        final IndicatorSeekBar seekbar;  // a slider property, or null
        final float min, max;
        final int decimals;
        View companion;                  // slider row (for a field) / text row (for a seekbar)
        SeekBar companionSeek;
        TextView companionValue;
        EditText companionField;
        View[] hiddenInAdvanced = new View[0];
        View hiddenInSimple;
        View diamond;                    // a text-box property's keyframe diamond: beside whichever of the two is shown
        boolean placement;
        float lastValue;

        Item(String label, EditText field, IndicatorSeekBar seekbar, float min, float max, int decimals) {
            this.label = label;
            this.field = field;
            this.seekbar = seekbar;
            this.min = min;
            this.max = max;
            this.decimals = decimals;
        }

        float value() {
            if (field != null) {
                try { return Float.parseFloat(field.getText().toString().trim().replace(',', '.')); } catch (NumberFormatException e) { return lastValue; }
            }
            return seekbar.getProgressFloat();
        }

        void setValue(float v) {
            if (field != null) field.setText(format(v, decimals));
            else seekbar.setProgress(v);
        }
    }

    public PropertyModeController(ClipEditSpecificAreaScreen sheet) {
        this.context = sheet.getContext();
        this.sheet = sheet;
        this.prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.advanced = prefs.getBoolean(KEY_ADVANCED, false);

        // Text-box properties (slider companions in Simple mode)
        add(sheet, ValueType.PosX, sheet.positionXField, "Position X", -4000f, 4000f, 0);
        add(sheet, ValueType.PosY, sheet.positionYField, "Position Y", -4000f, 4000f, 0);
        add(sheet, ValueType.Rot, sheet.rotationField, "Rotation", -360f, 360f, 1);
        scaleX = add(sheet, ValueType.ScaleX, sheet.scaleXField, "Scale X", 0f, 5f, 2);
        scaleY = add(sheet, ValueType.ScaleY, sheet.scaleYField, "Scale Y", 0f, 5f, 2);
        add(sheet, ValueType.PivotX, sheet.pivotXField, "Pivot X", 0f, 1f, 2);
        add(sheet, ValueType.PivotY, sheet.pivotYField, "Pivot Y", 0f, 1f, 2);
        add(sheet, ValueType.Hue, sheet.hueField, "Hue", -180f, 180f, 0);
        add(sheet, ValueType.Volume, sheet.volumeField, "Volume", 0f, 2f, 2);
        for (int i = 0; i < 8; i++) {
            corners[i] = add(sheet, ValueType.PERSPECTIVE[i], sheet.perspectiveFields[i], sheet.cornerLabel(i), -1f, 1f, 2);
            corners[i].hiddenInSimple = rowOf(sheet.perspectiveFields[i]);   // the sliders name the corner themselves
        }
        // Slider properties (text-box companions in Advanced mode)
        add(sheet.opacitySeekbar, "Opacity");
        add(sheet.speedSeekbar, "Speed");
        add(sheet.saturationSeekbar, "Saturation");
        add(sheet.brightnessSeekbar, "Brightness");
        add(sheet.temperatureSeekbar, "Temperature");

        installModeSwitch(sheet);
        installUniformSwitch();
        applyMode();
    }

    // ---- building ------------------------------------------------------------------------------

    private static RelativeLayout rowOf(View v) {
        for (android.view.ViewParent p = v.getParent(); p != null; p = p.getParent()) {
            if (p instanceof RelativeLayout) return (RelativeLayout) p;
        }
        return null;
    }

    private Item add(ClipEditSpecificAreaScreen sheet, ValueType type, EditText field, String label, float min, float max, int decimals) {
        Item item = new Item(label, field, null, min, max, decimals);
        item.placement = type != ValueType.Hue && type != ValueType.Volume;
        item.diamond = sheet.keyDiamond(type);
        RelativeLayout row = rowOf(field);
        if (row == null || !(row.getParent() instanceof LinearLayout) || !(field.getParent() instanceof View)) return item;
        LinearLayout column = (LinearLayout) row.getParent();
        item.hiddenInSimple = (View) field.getParent();
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(16), 0, dp(16), 0);
        TextView name = new TextView(context);
        name.setText(I18n.t(label));
        name.setTextSize(13);
        name.setMinWidth(dp(84));
        SeekBar seek = new SeekBar(context);
        seek.setMax(1000);
        TextView value = new TextView(context);
        value.setTextSize(13);
        value.setMinWidth(dp(52));
        value.setGravity(Gravity.END);
        tint(name, value);
        box.addView(name);
        box.addView(seek, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(value);
        box.addView(ClipEditSpecificAreaScreen.resetIcon(context, () -> reset(java.util.Collections.singletonList(type))), new LinearLayout.LayoutParams(dp(28), dp(28)));
        addBoxReset(type, field);
        int at = column.indexOfChild(row) + 1;
        // keep several companions of one row (X then Y) in order
        while (at < column.getChildCount() && column.getChildAt(at).getTag() == row) at++;
        box.setTag(row);
        column.addView(box, at, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));
        item.companion = box;
        item.companionSeek = seek;
        item.companionValue = value;
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser || syncing) return;
                float v = item.min + (item.max - item.min) * progress / 1000f;
                v = Float.parseFloat(format(v, item.decimals).replace(',', '.'));
                v = drawable(item, v);
                item.setValue(v);
                item.companionValue.setText(format(v, item.decimals));
                committed(item, v);
                if (item.placement && onPlacementEdited != null) onPlacementEdited.run();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        // A typed value (Advanced) moves the slider and, for Scale, the other axis.
        field.setOnFocusChangeListener((v, focused) -> { if (!focused) typed(item); });
        field.setOnEditorActionListener((v, actionId, event) -> { typed(item); return false; });
        items.add(item);
        return item;
    }

    /** What the reset at the end of a row of text boxes puts back: both boxes of an X / Y row. */
    private final java.util.Map<View, List<ValueType>> rowResets = new java.util.HashMap<>();

    /** Advanced: one reset per row, after its last box. */
    private void addBoxReset(ValueType type, EditText field) {
        ViewGroup parent = (ViewGroup) field.getParent();
        List<ValueType> types = rowResets.get(parent);
        if (types != null) { types.add(type); return; }
        final List<ValueType> own = new ArrayList<>();
        own.add(type);
        rowResets.put(parent, own);
        View icon = ClipEditSpecificAreaScreen.resetIcon(context, () -> reset(own));
        if (parent instanceof RelativeLayout) {
            RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(dp(28), dp(28));
            lp.addRule(RelativeLayout.ALIGN_PARENT_END);
            lp.addRule(RelativeLayout.CENTER_VERTICAL);
            lp.setMarginEnd(dp(28));   // the diamond's place
            parent.addView(icon, lp);
            RelativeLayout.LayoutParams box = (RelativeLayout.LayoutParams) field.getLayoutParams();
            box.addRule(RelativeLayout.START_OF, icon.getId());
            field.setLayoutParams(box);
        } else {
            parent.addView(icon, new LinearLayout.LayoutParams(dp(28), dp(28)));
        }
    }

    /** With Uniform scale on, both axes go back together. */
    private void reset(List<ValueType> types) {
        boolean scale = types.contains(ValueType.ScaleX) || types.contains(ValueType.ScaleY);
        sheet.reset(scale && types.size() == 1 && uniformSwitch != null && uniformSwitch.isChecked()
                ? java.util.Arrays.asList(ValueType.ScaleX, ValueType.ScaleY) : types);
    }

    private void add(IndicatorSeekBar sb, String label) {
        Item item = new Item(label, null, sb, sb.getMin(), sb.getMax(), 2);
        if (!(sb.getParent() instanceof LinearLayout)) return;
        LinearLayout column = (LinearLayout) sb.getParent();
        int at = column.indexOfChild(sb);
        // the slider and the range labels under it are hidden in Advanced; the row above it (label, reset, diamond) stays
        View rangeLabels = at + 1 < column.getChildCount() ? column.getChildAt(at + 1) : null;
        item.hiddenInAdvanced = rangeLabels == null ? new View[]{sb} : new View[]{sb, rangeLabels};
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(16), 0, dp(16), 0);
        TextView name = new TextView(context);
        name.setText(I18n.t(label));
        name.setTextSize(13);
        name.setMinWidth(dp(84));
        EditText input = new EditText(context);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        input.setBackground(null);
        input.setGravity(Gravity.END);
        input.setTextSize(14);
        tint(name, input);
        box.addView(name);
        box.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        column.addView(box, at, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
        item.companion = box;
        item.companionField = input;
        input.setOnFocusChangeListener((v, focused) -> { if (!focused) typed(item); });
        input.setOnEditorActionListener((v, actionId, event) -> { typed(item); return false; });
        sb.setOnSeekChangeListener(new OnSeekChangeListener() {
            @Override public void onSeeking(SeekParams params) { if (!syncing) item.companionField.setText(format(params.progressFloat, 2)); }
            @Override public void onStartTrackingTouch(IndicatorSeekBar seekBar) { }
            @Override public void onStopTrackingTouch(IndicatorSeekBar seekBar) { }
        });
        items.add(item);
    }

    private void installModeSwitch(ClipEditSpecificAreaScreen sheet) {
        if (items.isEmpty() || items.get(0).companion == null) return;
        RelativeLayout row = rowOf(items.get(0).field);
        if (row == null || !(row.getParent() instanceof LinearLayout)) return;
        LinearLayout column = (LinearLayout) row.getParent();
        RadioGroup group = new RadioGroup(context);
        group.setOrientation(RadioGroup.HORIZONTAL);
        group.setGravity(Gravity.CENTER);
        group.setPadding(dp(16), dp(4), dp(16), dp(4));
        RadioButton simple = new RadioButton(context), adv = new RadioButton(context);
        simple.setId(View.generateViewId());
        adv.setId(View.generateViewId());
        simple.setText(R.string.properties_simple);
        adv.setText(R.string.properties_advanced);
        group.addView(simple);
        group.addView(adv);
        group.check(advanced ? adv.getId() : simple.getId());
        group.setOnCheckedChangeListener((g, id) -> {
            advanced = id == adv.getId();
            prefs.edit().putBoolean(KEY_ADVANCED, advanced).apply();
            applyMode();
            sync();
        });
        column.addView(group, column.indexOfChild(row), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private SwitchMaterial uniformSwitch;

    private void installUniformSwitch() {
        if (scaleY == null || scaleY.companion == null) return;
        LinearLayout column = (LinearLayout) scaleY.companion.getParent();
        uniformSwitch = new SwitchMaterial(context);
        uniformSwitch.setText(R.string.uniform_scale);
        uniformSwitch.setChecked(prefs.getBoolean(KEY_UNIFORM, true));
        uniformSwitch.setPadding(dp(16), 0, dp(16), 0);
        uniformSwitch.setOnCheckedChangeListener((b, on) -> prefs.edit().putBoolean(KEY_UNIFORM, on).apply());
        // after Scale Y's companion slider (Simple) - and the row stays in the same place in Advanced
        int at = column.indexOfChild(scaleY.companion) + 1;
        column.addView(uniformSwitch, at, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
    }

    // ---- behaviour -----------------------------------------------------------------------------

    private void applyMode() {
        for (Item item : items) {
            if (item.companion == null) continue;
            if (item.field != null) {
                // text-box property: the text group in Advanced, the slider row in Simple
                if (item.hiddenInSimple != null) item.hiddenInSimple.setVisibility(advanced ? View.VISIBLE : View.GONE);
                item.companion.setVisibility(advanced ? View.GONE : View.VISIBLE);
                moveDiamond(item);
            } else {
                for (View v : item.hiddenInAdvanced) v.setVisibility(advanced ? View.GONE : View.VISIBLE);
                item.companion.setVisibility(advanced ? View.VISIBLE : View.GONE);
            }
        }
    }

    /** The keyframe diamond sits after the text box in Advanced and at the end of the slider row in Simple. */
    private void moveDiamond(Item item) {
        if (item.diamond == null || !(item.diamond.getParent() instanceof ViewGroup)) return;
        ViewGroup to = (ViewGroup) (advanced ? item.field.getParent() : item.companion);
        if (item.diamond.getParent() == to) return;
        ((ViewGroup) item.diamond.getParent()).removeView(item.diamond);
        if (to instanceof RelativeLayout) {
            RelativeLayout.LayoutParams end = new RelativeLayout.LayoutParams(dp(28), dp(28));
            end.addRule(RelativeLayout.ALIGN_PARENT_END);
            end.addRule(RelativeLayout.CENTER_VERTICAL);
            to.addView(item.diamond, end);
        } else {
            to.addView(item.diamond, advanced ? to.indexOfChild(item.field) + 1 : to.getChildCount());
        }
    }

    /** A perspective corner stops where the picture couldn't be drawn any more; any other value stays as it is. */
    private float drawable(Item item, float v) {
        for (int i = 0; i < corners.length; i++) {
            if (corners[i] != item) continue;
            float[] from = new float[8];
            for (int k = 0; k < 8; k++) from[k] = corners[k] == item ? item.lastValue : corners[k].value();
            float[] to = from.clone();
            to[i] = v;
            return Perspective.limit(from, to)[i];
        }
        return v;
    }

    /** A box was left / confirmed: the other mirrors it; Scale X / Y keep their ratio while Uniform scale is on. */
    private void typed(Item item) {
        if (syncing) return;
        float v;
        if (item.field != null) {
            v = item.value();
            float allowed = drawable(item, v);
            if (allowed != v) { v = allowed; item.setValue(v); }
        } else {
            try { v = Float.parseFloat(item.companionField.getText().toString().trim().replace(',', '.')); } catch (NumberFormatException e) { return; }
            if (item.seekbar != null) item.seekbar.setProgress(v);
        }
        boolean moved = Math.abs(v - item.lastValue) > 1e-6f;
        committed(item, v);
        sync();
        if (moved && item.placement && onPlacementEdited != null) onPlacementEdited.run();
    }

    private void committed(Item item, float newValue) {
        if ((item == scaleX || item == scaleY) && uniformSwitch != null && uniformSwitch.isChecked()) {
            Item other = item == scaleX ? scaleY : scaleX;
            float old = item.lastValue, otherOld = other.value();
            float followed = Math.abs(old) > 1e-6f ? otherOld * (newValue / old) : newValue;
            syncing = true;
            other.setValue(followed);
            other.lastValue = followed;
            syncing = false;
        }
        item.lastValue = newValue;
    }

    /** Re-reads every original view into its companion (call after the sheet filled its fields). */
    public void sync() {
        syncing = true;
        try {
            for (Item item : items) {
                if (item.companion == null) continue;
                float v = item.value();
                item.lastValue = v;
                if (item.field != null) {
                    float t = item.max == item.min ? 0f : (v - item.min) / (item.max - item.min);
                    item.companionSeek.setProgress(Math.round(Math.max(0f, Math.min(1f, t)) * 1000f));
                    item.companionValue.setText(format(v, item.decimals));
                } else if (!item.companionField.hasFocus()) {
                    item.companionField.setText(format(v, 2));
                }
            }
        } finally {
            syncing = false;
        }
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static String format(float v, int decimals) {
        String s = String.format(Locale.US, "%." + decimals + "f", v);
        if (s.contains(".")) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s.isEmpty() || "-0".equals(s) ? "0" : s;
    }

    private int dp(float v) { return Math.round(v * context.getResources().getDisplayMetrics().density); }

    private void tint(TextView primary, TextView secondary) {
        TypedArray a = context.obtainStyledAttributes(new int[]{android.R.attr.textColorPrimary, android.R.attr.textColorSecondary});
        primary.setTextColor(a.getColorStateList(0));
        secondary.setTextColor(a.getColorStateList(1));
        a.recycle();
    }
}
