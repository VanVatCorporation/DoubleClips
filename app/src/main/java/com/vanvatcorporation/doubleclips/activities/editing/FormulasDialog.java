package com.vanvatcorporation.doubleclips.activities.editing;

import android.app.Activity;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.vanvatcorporation.doubleclips.Formulas;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;

/**
 * Advanced editing (experimental): the formulas of a clip, one line per property. A formula replaces the property's value; empty = none.
 * While the setting is off the lines are read-only and marked "script disabled" (the formulas stay stored, unused).
 */
public final class FormulasDialog {
    private FormulasDialog() {}

    private static final String[] KEYS_BASE = {"PosX", "PosY", "ScaleX", "ScaleY", "Rot", "Opacity"};
    private static final int[] LABELS_BASE = {
            R.string.adv_prop_posx, R.string.adv_prop_posy, R.string.adv_prop_scalex, R.string.adv_prop_scaley, R.string.adv_prop_rot, R.string.adv_prop_opacity};

    /** Is the button worth showing for this clip? (setting on, or the clip carries formulas that are now switched off) */
    public static boolean relevant(Clip clip) {
        return Formulas.enabled || Formulas.hasAny(clip);
    }

    /** @param onApplied called after the formulas were changed (the caller saves and redraws) */
    public static void show(Activity activity, Clip clip, Runnable onApplied, Runnable onSaveScript) {
        final boolean on = Formulas.enabled;
        // a text clip also has a formula for its text
        final boolean isText = clip.type == com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType.TEXT;
        final String[] KEYS = new String[KEYS_BASE.length + (isText ? 1 : 0)];
        final int[] LABELS = new int[KEYS.length];
        System.arraycopy(KEYS_BASE, 0, KEYS, 0, KEYS_BASE.length);
        System.arraycopy(LABELS_BASE, 0, LABELS, 0, KEYS_BASE.length);
        if (isText) { KEYS[KEYS.length - 1] = Formulas.TEXT; LABELS[KEYS.length - 1] = R.string.adv_prop_text; }
        final float dp = activity.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * dp);
        box.setPadding(pad, (int) (8 * dp), pad, 0);

        TextView hint = new TextView(activity);
        hint.setText(on ? R.string.adv_formulas_hint : R.string.adv_script_disabled_hint);
        hint.setTextSize(12);
        box.addView(hint);

        final EditText[] fields = new EditText[KEYS.length];
        final TextView[] errors = new TextView[KEYS.length];
        for (int i = 0; i < KEYS.length; i++) {
            TextView label = new TextView(activity);
            label.setText("f(x)  " + activity.getString(LABELS[i]));
            label.setTextSize(13);
            label.setPadding(0, (int) (12 * dp), 0, 0);
            box.addView(label);
            EditText field = new EditText(activity);
            String cur = Formulas.get(clip, KEYS[i]);
            field.setText(cur == null ? "" : cur);
            field.setHint(R.string.adv_formula_hint);
            field.setSingleLine(true);
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            field.setEnabled(on);
            fields[i] = field;
            box.addView(field, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView err = new TextView(activity);
            err.setTextSize(11);
            err.setTextColor(0xFFD32F2F);
            err.setVisibility(View.GONE);
            errors[i] = err;
            box.addView(err);
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(box);

        AlertDialog.Builder b = new AlertDialog.Builder(activity)
                .setTitle(R.string.adv_formulas_title)
                .setView(scroll)
                .setNegativeButton(android.R.string.cancel, null);
        if (on && onSaveScript != null && Formulas.hasAny(clip)) b.setNeutralButton(R.string.adv_save_script, (d, w) -> onSaveScript.run());
        if (on) b.setPositiveButton(R.string.adv_apply, null);   // set below, so that an error keeps the dialog open
        else b.setPositiveButton(android.R.string.ok, null);
        AlertDialog dialog = b.create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!on) { dialog.dismiss(); return; }
            boolean ok = true;
            for (int i = 0; i < KEYS.length; i++) {
                String problem = Formulas.check(clip, KEYS[i], fields[i].getText().toString());
                errors[i].setVisibility(problem == null ? View.GONE : View.VISIBLE);
                if (problem != null) { errors[i].setText(problem); ok = false; }
            }
            if (!ok) return;                                   // nothing is stored while one of them is wrong
            for (int i = 0; i < KEYS.length; i++) Formulas.set(clip, KEYS[i], fields[i].getText().toString());
            dialog.dismiss();
            if (onApplied != null) onApplied.run();
        }));
        dialog.show();
    }
}
