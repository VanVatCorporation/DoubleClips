package com.vanvatcorporation.doubleclips.assets;

import android.content.Context;
import android.os.CountDownTimer;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.ScriptAsset;

import java.util.Map;

/**
 * Every apply of a script from Assets goes through this: a CAUTION and a CRITICAL warning, the formulas it will set, and an Apply button
 * that stays disabled while a countdown (10, 9, 8...) runs (Advanced editing, experimental).
 */
public final class ScriptApplyDialog {
    private ScriptApplyDialog() {}

    public static final int COUNTDOWN_SECONDS = 10;

    public static void confirm(Context context, ScriptAsset script, String clipName, Runnable onApply) {
        final float dp = context.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * dp);
        box.setPadding(pad, (int) (8 * dp), pad, 0);

        box.addView(warning(context, dp, 0xFFFFB300, R.string.adv_caution_head, R.string.adv_caution_body));
        box.addView(warning(context, dp, 0xFFE53935, R.string.adv_critical_head, R.string.adv_critical_body));

        TextView listTitle = new TextView(context);
        listTitle.setText(R.string.adv_will_set);
        listTitle.setTextSize(13);
        listTitle.setPadding(0, (int) (12 * dp), 0, (int) (4 * dp));
        box.addView(listTitle);
        for (Map.Entry<String, String> e : script.formulas.entrySet()) {
            TextView t = new TextView(context);
            t.setText(e.getKey() + "  =  " + e.getValue());
            t.setTypeface(android.graphics.Typeface.MONOSPACE);
            t.setTextSize(12);
            box.addView(t);
        }
        ScrollView scroll = new ScrollView(context);
        scroll.addView(box);

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(context.getString(R.string.adv_apply_title, script.name, clipName))
                .setView(scroll)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(context.getString(R.string.adv_apply_countdown, COUNTDOWN_SECONDS), null)
                .create();
        dialog.setCancelable(false);
        final CountDownTimer[] timer = new CountDownTimer[1];
        dialog.setOnShowListener(d -> {
            final android.widget.Button apply = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            apply.setEnabled(false);
            apply.setOnClickListener(v -> { dialog.dismiss(); onApply.run(); });
            timer[0] = new CountDownTimer(COUNTDOWN_SECONDS * 1000L, 1000L) {
                @Override public void onTick(long msLeft) {
                    int left = (int) Math.ceil(msLeft / 1000.0);
                    apply.setText(context.getString(R.string.adv_apply_countdown, left));
                }
                @Override public void onFinish() {
                    apply.setText(R.string.adv_apply);
                    apply.setEnabled(true);
                }
            }.start();
        });
        dialog.setOnDismissListener(d -> { if (timer[0] != null) timer[0].cancel(); });
        dialog.show();
    }

    private static View warning(Context context, float dp, int color, int headRes, int bodyRes) {
        LinearLayout v = new LinearLayout(context);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding((int) (10 * dp), (int) (8 * dp), (int) (10 * dp), (int) (8 * dp));
        v.setBackgroundColor(0x1F808080);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = (int) (10 * dp);
        v.setLayoutParams(lp);
        TextView h = new TextView(context);
        h.setText(headRes);
        h.setTextColor(color);
        h.setTypeface(null, android.graphics.Typeface.BOLD);
        TextView b = new TextView(context);
        b.setText(bodyRes);
        b.setTextSize(13);
        v.addView(h);
        v.addView(b);
        return v;
    }
}
