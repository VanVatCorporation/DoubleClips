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
    /** Mute / Lock for Template: a three-way choice ("-" while the clips differ). Index 0 = mixed, 1 = off, 2 = on. */
    public Spinner muteSpinner, lockSpinner;
    public View muteRow, lockRow;
    public int muteShown, lockShown;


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
        list.addView(hint);
        for (Object[] row : rows) {
            ValueType type = (ValueType) row[0];
            RelativeLayout line = new RelativeLayout(getContext());
            line.setPadding(0, dp(8), dp(16), dp(8));
            TextView label = new TextView(getContext());
            label.setText((int) row[1]);
            label.setTextSize(15);
            RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT);
            lp.setMarginStart(dp(34));
            lp.addRule(RelativeLayout.CENTER_VERTICAL);
            line.addView(label, lp);
            EditText field = new EditText(getContext());
            field.setBackground(null);
            field.setGravity(android.view.Gravity.END);
            field.setTextSize(15);
            field.setSingleLine(true);
            field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
            RelativeLayout.LayoutParams fp = new RelativeLayout.LayoutParams(dp(100), RelativeLayout.LayoutParams.WRAP_CONTENT);
            fp.addRule(RelativeLayout.ALIGN_PARENT_END);
            fp.addRule(RelativeLayout.CENTER_VERTICAL);
            line.addView(field, fp);
            list.addView(line);
            multiFields.put(type, field);
            multiRows.put(type, line);
        }
        muteRow = toggleRow(list, R.string.mute_audio, true);
        lockRow = toggleRow(list, R.string.lock_for_template, false);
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
