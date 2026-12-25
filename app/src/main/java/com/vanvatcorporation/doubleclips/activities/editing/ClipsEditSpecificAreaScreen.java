package com.vanvatcorporation.doubleclips.activities.editing;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.activities.EditingActivity.VideoProperties.ValueType;

import java.util.LinkedHashMap;
import java.util.Map;

import com.vanvatcorporation.doubleclips.R;

public class ClipsEditSpecificAreaScreen extends BaseEditSpecificAreaScreen {


    public EditText clipsDurationContent;

    /** The editable properties of several clips (built in {@link #init}): the field, its row, and what it showed when the sheet opened. */
    public final Map<ValueType, EditText> multiFields = new LinkedHashMap<>();
    public final Map<ValueType, View> multiRows = new LinkedHashMap<>();
    public final Map<ValueType, String> multiShown = new LinkedHashMap<>();
    /** The first clip's value of each property: where a slider's thumb sits while the clips differ (shown as "-"). */
    public final Map<ValueType, Float> multiFirst = new LinkedHashMap<>();
    /** Mute / Lock for Template: a three-way choice ("-" while the clips differ). Index 0 = mixed, 1 = off, 2 = on. */
    public Spinner muteSpinner, lockSpinner;
    public View muteRow, lockRow;
    public int muteShown, lockShown;
    /** Simple (a slider per property, "-" while the clips differ) / Advanced (a text box per property); persisted with the clip sheet's choice. */
    private boolean advanced;
    private android.content.SharedPreferences modePrefs;
    private final Map<ValueType, android.widget.SeekBar> multiSliders = new LinkedHashMap<>();
    private final Map<ValueType, TextView> multiValueLabels = new LinkedHashMap<>();
    private final Map<ValueType, float[]> multiRanges = new LinkedHashMap<>();
    private boolean syncing;
    /** A keyframe diamond per property; the editor answers a tap and draws their states. */
    public final Map<ValueType, android.widget.ImageView> multiDiamonds = new LinkedHashMap<>();
    public java.util.function.Consumer<ValueType> onDiamond;
    /** Asked to put properties of every clip back to their defaults: one, or everything under a title. */
    public java.util.function.Consumer<java.util.List<ValueType>> onReset;
    /** The titles over the picture's properties, by the first property under them: hidden with it. */
    public final Map<ValueType, View> multiTitles = new LinkedHashMap<>();
    /** Auto Remove Background (three-way, like mute) and its edge: feather, shift, sharpness ("-" while the clips differ). */
    public Spinner cutoutSpinner;
    public View cutoutRow;
    public int cutoutShown;
    public final EditText[] cutoutEdge = new EditText[3];
    public final View[] cutoutEdgeRows = new View[3];
    public final String[] cutoutEdgeShown = new String[3];
    /** Uniform scale: while on, editing Scale X / Y of several clips scales the other axis by the same factor (per clip). */
    public boolean isUniformScale() { return modePrefs != null && modePrefs.getBoolean("uniform_scale", true); }


    public ClipsEditSpecificAreaScreen(Context context) {
        super(context);
    }

    public ClipsEditSpecificAreaScreen(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public ClipsEditSpecificAreaScreen(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public ClipsEditSpecificAreaScreen(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    @Override
    public void init()
    {
        super.init();
        clipsDurationContent = findViewById(R.id.durationContent);

        onClose.add(() -> {
            clipsDurationContent.clearFocus();
            for (EditText field : multiFields.values()) field.clearFocus();
            for (EditText field : cutoutEdge) if (field != null) field.clearFocus();
        });
        buildMultiProperties();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** Adds one row per property under the duration row: a label and a number box that says "-" while the clips differ. */
    private void buildMultiProperties() {
        View anchor = clipsDurationContent;
        LinearLayout list = null;
        for (android.view.ViewParent p = anchor.getParent(); p != null; p = p.getParent()) {
            if (p instanceof LinearLayout && ((LinearLayout) p).getOrientation() == LinearLayout.VERTICAL && ((View) p).getParent() instanceof ScrollView) {
                list = (LinearLayout) p;
                break;
            }
        }
        if (list == null) return;
        Object[][] rows = {
                {ValueType.PosX, R.string.multi_position_x}, {ValueType.PosY, R.string.multi_position_y},
                {ValueType.Rot, R.string.rotation},
                {ValueType.ScaleX, R.string.multi_scale_x}, {ValueType.ScaleY, R.string.multi_scale_y},
                {ValueType.PivotX, R.string.multi_pivot_x}, {ValueType.PivotY, R.string.multi_pivot_y},
                {ValueType.Opacity, R.string.opacity}, {ValueType.Speed, R.string.speed},
                {ValueType.Hue, R.string.hue_degrees}, {ValueType.Saturation, R.string.saturation},
                {ValueType.Brightness, R.string.brightness}, {ValueType.Temperature, R.string.temperature_k},
                {ValueType.Volume, R.string.volume},
        };
        TextView hint = new TextView(getContext());
        hint.setText(R.string.multi_mixed_hint);
        hint.setTextSize(12);
        hint.setAlpha(0.7f);
        hint.setPadding(dp(34), dp(10), dp(16), dp(6));
        modePrefs = getContext().getSharedPreferences("properties_mode", Context.MODE_PRIVATE);
        advanced = modePrefs.getBoolean("advanced", false);
        list.addView(modeSwitch());
        list.addView(hint);
        for (Object[] row : rows) {
            ValueType type = (ValueType) row[0];
            if (type == ValueType.PosX) list.addView(title(type, R.string.section_transform, ClipEditSpecificAreaScreen.TRANSFORM_TYPES));
            if (type == ValueType.Opacity) list.addView(title(type, R.string.section_color_effects, ClipEditSpecificAreaScreen.COLOR_TYPES));
            RelativeLayout line = new RelativeLayout(getContext());
            line.setPadding(0, dp(8), dp(16), dp(8));
            TextView label = new TextView(getContext());
            label.setText((int) row[1]);
            label.setTextSize(15);
            RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT);
            lp.setMarginStart(dp(34));
            lp.addRule(RelativeLayout.CENTER_VERTICAL);
            line.addView(label, lp);
            EditText field = numberBox();
            android.widget.ImageView diamond = new android.widget.ImageView(getContext());
            diamond.setId(View.generateViewId());
            diamond.setPadding(dp(5), dp(5), dp(5), dp(5));
            diamond.setContentDescription(getContext().getString((int) row[1]) + " keyframe");
            diamond.setOnClickListener(v -> { if (onDiamond != null) onDiamond.accept(type); });
            RelativeLayout.LayoutParams dl = new RelativeLayout.LayoutParams(dp(32), dp(32));
            dl.addRule(RelativeLayout.ALIGN_PARENT_END);
            dl.addRule(RelativeLayout.CENTER_VERTICAL);
            line.addView(diamond, dl);
            multiDiamonds.put(type, diamond);
            View reset = ClipEditSpecificAreaScreen.resetIcon(getContext(), () -> {
                boolean scale = type == ValueType.ScaleX || type == ValueType.ScaleY;
                if (onReset != null) onReset.accept(scale && isUniformScale() ? java.util.Arrays.asList(ValueType.ScaleX, ValueType.ScaleY)
                        : java.util.Collections.singletonList(type));
            });
            RelativeLayout.LayoutParams rl = new RelativeLayout.LayoutParams(dp(28), dp(28));
            rl.addRule(RelativeLayout.START_OF, diamond.getId());
            rl.addRule(RelativeLayout.CENTER_VERTICAL);
            line.addView(reset, rl);
            RelativeLayout.LayoutParams fp = new RelativeLayout.LayoutParams(dp(100), RelativeLayout.LayoutParams.WRAP_CONTENT);
            fp.addRule(RelativeLayout.START_OF, reset.getId());
            fp.addRule(RelativeLayout.CENTER_VERTICAL);
            line.addView(field, fp);
            addSlider(line, type, field, reset.getId());
            list.addView(line);
            multiFields.put(type, field);
            multiRows.put(type, line);
            if (type == ValueType.ScaleY) list.addView(uniformSwitch());
        }
        applyMode();
        muteRow = toggleRow(list, R.string.mute_audio, true);
        lockRow = toggleRow(list, R.string.lock_for_template, false);
        View lock = lockRow;
        Spinner lockChoice = lockSpinner;
        cutoutRow = toggleRow(list, R.string.remove_background_auto, false);
        cutoutSpinner = lockSpinner;
        lockSpinner = lockChoice;
        lockRow = lock;
        int[] names = {R.string.remove_background_feather, R.string.remove_background_edge, R.string.remove_background_sharpness};
        for (int i = 0; i < 3; i++) {
            RelativeLayout line = new RelativeLayout(getContext());
            line.setPadding(0, dp(8), dp(16), dp(8));
            TextView label = new TextView(getContext());
            label.setText(names[i]);
            label.setTextSize(15);
            RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT);
            lp.setMarginStart(dp(50));
            lp.addRule(RelativeLayout.CENTER_VERTICAL);
            line.addView(label, lp);
            EditText field = numberBox();
            RelativeLayout.LayoutParams fp = new RelativeLayout.LayoutParams(dp(100), RelativeLayout.LayoutParams.WRAP_CONTENT);
            fp.addRule(RelativeLayout.ALIGN_PARENT_END);
            fp.addRule(RelativeLayout.CENTER_VERTICAL);
            line.addView(field, fp);
            list.addView(line);
            cutoutEdge[i] = field;
            cutoutEdgeRows[i] = line;
        }
    }

    /** A title over a group of properties, with the reset for all of them. */
    private View title(ValueType first, int name, java.util.List<ValueType> types) {
        LinearLayout header = new LinearLayout(getContext());
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        header.setPadding(dp(34), dp(8), dp(16), 0);
        TextView text = new TextView(getContext());
        text.setText(name);
        text.setTextSize(13);
        text.setAllCaps(true);
        text.setAlpha(0.7f);
        header.addView(text, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(ClipEditSpecificAreaScreen.resetLabel(getContext(), () -> { if (onReset != null) onReset.accept(types); }));
        multiTitles.put(first, header);
        return header;
    }

    private EditText numberBox() {
        EditText field = new EditText(getContext());
        field.setBackground(null);
        field.setGravity(android.view.Gravity.END);
        field.setTextSize(15);
        field.setSingleLine(true);
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        return field;
    }

    public void showDiamond(ValueType type, ClipEditSpecificAreaScreen.KeyMode mode, boolean enabled) {
        android.widget.ImageView d = multiDiamonds.get(type);
        if (d == null) return;
        boolean off = mode == ClipEditSpecificAreaScreen.KeyMode.OFF;
        d.setImageResource(off ? R.drawable.ic_key_off : mode == ClipEditSpecificAreaScreen.KeyMode.ON_KEY ? R.drawable.ic_key_on : R.drawable.ic_key_animated);
        android.content.res.TypedArray a = getContext().obtainStyledAttributes(new int[]{android.R.attr.textColorSecondary});
        d.setImageTintList(off ? a.getColorStateList(0) : android.content.res.ColorStateList.valueOf(getContext().getColor(R.color.keyframe_active)));
        a.recycle();
        d.setEnabled(enabled);
        d.setAlpha(enabled ? 1f : 0.3f);
    }

    private static float[] rangeOf(ValueType type) {
        switch (type) {
            case PosX: case PosY: return new float[]{-4000f, 4000f, 0};
            case Rot: return new float[]{-360f, 360f, 1};
            case ScaleX: case ScaleY: return new float[]{0f, 5f, 2};
            case PivotX: case PivotY: return new float[]{0f, 1f, 2};
            case Speed: return new float[]{0.1f, 5f, 2};
            case Hue: return new float[]{-180f, 180f, 0};
            case Saturation: return new float[]{0f, 3f, 2};
            case Brightness: return new float[]{-1f, 1f, 2};
            case Temperature: return new float[]{1000f, 12000f, 0};
            case Volume: return new float[]{0f, 2f, 2};
            default: return new float[]{0f, 1f, 2};
        }
    }

    private static String shortText(float v, int decimals) {
        String t = String.format(java.util.Locale.US, "%." + decimals + "f", v);
        if (t.contains(".")) t = t.replaceAll("0+$", "").replaceAll("\\.$", "");
        return t.isEmpty() || t.equals("-0") ? "0" : t;
    }

    /** The slider of Simple mode: it writes into the property's text box, which the sheet reads when it closes (so the apply logic is one). */
    private void addSlider(RelativeLayout line, ValueType type, EditText field, int before) {
        final float[] range = rangeOf(type);
        final android.widget.SeekBar seek = new android.widget.SeekBar(getContext());
        seek.setMax(1000);
        seek.setId(View.generateViewId());
        RelativeLayout.LayoutParams sp = new RelativeLayout.LayoutParams(dp(124), RelativeLayout.LayoutParams.WRAP_CONTENT);
        sp.addRule(RelativeLayout.START_OF, before);
        sp.addRule(RelativeLayout.CENTER_VERTICAL);
        line.addView(seek, sp);
        final TextView value = new TextView(getContext());
        value.setTextSize(13);
        value.setGravity(android.view.Gravity.END);
        RelativeLayout.LayoutParams vp = new RelativeLayout.LayoutParams(dp(56), RelativeLayout.LayoutParams.WRAP_CONTENT);
        vp.addRule(RelativeLayout.START_OF, seek.getId());
        vp.addRule(RelativeLayout.CENTER_VERTICAL);
        line.addView(value, vp);
        seek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar b, int progress, boolean fromUser) {
                if (!fromUser || syncing) return;
                float v = range[0] + (range[1] - range[0]) * progress / 1000f;
                String text = shortText(v, (int) range[2]);
                field.setText(text);
                value.setText(text);
                followScale(type, Float.parseFloat(text));
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar b) { }
            @Override public void onStopTrackingTouch(android.widget.SeekBar b) { }
        });
        multiSliders.put(type, seek);
        multiValueLabels.put(type, value);
        multiRanges.put(type, range);
    }

    /** Uniform scale for a slider drag: the other axis's box follows by the same factor of the first value it showed. */
    private void followScale(ValueType type, float v) {
        // The per-clip proportion is applied when the sheet closes (EditingActivity.applyMultiProperties); here only the other
        // slider's shown value keeps up when both boxes held the same number.
        if (!isUniformScale() || (type != ValueType.ScaleX && type != ValueType.ScaleY)) return;
        ValueType other = type == ValueType.ScaleX ? ValueType.ScaleY : ValueType.ScaleX;
        String shown = multiShown.get(other), mine = multiShown.get(type);
        if (shown == null || mine == null || shown.equals("-") || mine.equals("-")) return;
        float old = parse(mine, Float.NaN), oldOther = parse(shown, Float.NaN);
        if (Float.isNaN(old) || Float.isNaN(oldOther)) return;
        float followed = Math.abs(old) < 1e-6f ? v : oldOther * (v / old);
        EditText box = multiFields.get(other);
        if (box != null) box.setText(shortText(followed, 2));
        syncSliders();
    }

    private static float parse(String t, float fallback) {
        try { return Float.parseFloat(t.trim().replace(',', '.')); } catch (RuntimeException e) { return fallback; }
    }

    private View modeSwitch() {
        android.widget.RadioGroup group = new android.widget.RadioGroup(getContext());
        group.setOrientation(android.widget.RadioGroup.HORIZONTAL);
        group.setGravity(android.view.Gravity.CENTER);
        group.setPadding(dp(16), dp(6), dp(16), dp(2));
        android.widget.RadioButton simple = new android.widget.RadioButton(getContext()), adv = new android.widget.RadioButton(getContext());
        simple.setId(View.generateViewId());
        adv.setId(View.generateViewId());
        simple.setText(R.string.properties_simple);
        adv.setText(R.string.properties_advanced);
        group.addView(simple);
        group.addView(adv);
        group.check(advanced ? adv.getId() : simple.getId());
        group.setOnCheckedChangeListener((g, id) -> {
            advanced = id == adv.getId();
            modePrefs.edit().putBoolean("advanced", advanced).apply();
            applyMode();
            syncSliders();
        });
        return group;
    }

    private View uniformSwitch() {
        com.google.android.material.switchmaterial.SwitchMaterial sw = new com.google.android.material.switchmaterial.SwitchMaterial(getContext());
        sw.setText(R.string.uniform_scale);
        sw.setChecked(isUniformScale());
        sw.setPadding(dp(34), dp(4), dp(16), dp(4));
        sw.setOnCheckedChangeListener((b, on) -> modePrefs.edit().putBoolean("uniform_scale", on).apply());
        return sw;
    }

    /** Simple: sliders (a mixed value shows "-" and the thumb sits at the middle); Advanced: text boxes (a mixed value shows "-"). */
    private void applyMode() {
        for (Map.Entry<ValueType, EditText> e : multiFields.entrySet()) e.getValue().setVisibility(advanced ? View.VISIBLE : View.GONE);
        for (android.widget.SeekBar b : multiSliders.values()) b.setVisibility(advanced ? View.GONE : View.VISIBLE);
        for (TextView t : multiValueLabels.values()) t.setVisibility(advanced ? View.GONE : View.VISIBLE);
    }

    /** Re-reads every text box into its slider (call after the sheet filled them). */
    public void syncSliders() {
        syncing = true;
        try {
            for (Map.Entry<ValueType, EditText> e : multiFields.entrySet()) {
                android.widget.SeekBar seek = multiSliders.get(e.getKey());
                TextView value = multiValueLabels.get(e.getKey());
                float[] range = multiRanges.get(e.getKey());
                if (seek == null || range == null) continue;
                String text = e.getValue().getText().toString().trim();
                float v = parse(text, Float.NaN);
                if (Float.isNaN(v)) {   // "-": the clips differ; the thumb waits at the first clip's value
                    Float first = multiFirst.get(e.getKey());
                    float t0 = first == null ? 0.5f : (first - range[0]) / (range[1] - range[0]);
                    seek.setProgress(Math.round(Math.max(0f, Math.min(1f, t0)) * 1000f));
                    value.setText("-");
                } else {
                    float t = (v - range[0]) / (range[1] - range[0]);
                    seek.setProgress(Math.round(Math.max(0f, Math.min(1f, t)) * 1000f));
                    value.setText(shortText(v, (int) range[2]));
                }
            }
        } finally {
            syncing = false;
        }
    }

    private View toggleRow(LinearLayout list, int labelRes, boolean mute) {
        RelativeLayout line = new RelativeLayout(getContext());
        line.setPadding(0, dp(8), dp(16), dp(8));
        TextView label = new TextView(getContext());
        label.setText(labelRes);
        label.setTextSize(15);
        RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(dp(34));
        lp.addRule(RelativeLayout.CENTER_VERTICAL);
        line.addView(label, lp);
        Spinner spinner = new Spinner(getContext());
        ArrayAdapter<String> adapter = new ArrayAdapter<>(getContext(), android.R.layout.simple_spinner_item,
                new String[]{"-", getContext().getString(R.string.multi_state_off), getContext().getString(R.string.multi_state_on)});
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        RelativeLayout.LayoutParams sp = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT);
        sp.addRule(RelativeLayout.ALIGN_PARENT_END);
        sp.addRule(RelativeLayout.CENTER_VERTICAL);
        line.addView(spinner, sp);
        list.addView(line);
        if (mute) muteSpinner = spinner; else lockSpinner = spinner;
        return line;
    }

}
