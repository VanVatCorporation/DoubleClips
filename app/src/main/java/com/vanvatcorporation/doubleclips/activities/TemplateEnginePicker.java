package com.vanvatcorporation.doubleclips.activities;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen;

/**
 * "Use template" asks how to render it, like Desktop: the RABBIT renders the template's timeline with the OpenGL engine
 * (the user's clips keep the template's text, effects and motion; needs a template with a timeline), the TURTLE runs the
 * template's FFmpeg command (the old way; needs a template that has one). A way the template cannot do is shown greyed with
 * the reason - the other is never picked for the user.
 */
public final class TemplateEnginePicker {

    private TemplateEnginePicker() {
    }

    public static void show(Activity activity, TemplateAreaScreen.TemplateData data) {
        final float d = activity.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * d), (int) (12 * d), (int) (20 * d), (int) (4 * d));

        final AlertDialog[] dialog = new AlertDialog[1];
        box.addView(card(activity, d, "\uD83D\uDC07 " + activity.getString(R.string.template_engine_opengl),
                activity.getString(R.string.template_engine_opengl_desc), data.hasTimeline() ? null : activity.getString(R.string.template_engine_no_timeline),
                v -> {
                    dialog[0].dismiss();
                    Intent intent = new Intent(activity, TemplateUseActivity.class);
                    intent.putExtra("TemplateData", data);
                    activity.startActivity(intent);
                }));
        box.addView(card(activity, d, "\uD83D\uDC22 " + activity.getString(R.string.template_engine_ffmpeg),
                activity.getString(R.string.template_engine_ffmpeg_desc), data.isFfmpegAvailable() ? null : activity.getString(R.string.template_engine_no_command),
                v -> {
                    dialog[0].dismiss();
                    Intent intent = new Intent(activity, TemplateExportActivity.class);
                    intent.putExtra("TemplateData", data);
                    activity.startActivity(intent);
                }));

        dialog[0] = new AlertDialog.Builder(activity)
                .setTitle(R.string.template_engine_title)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog[0].show();
    }

    private static View card(Activity activity, float d, String title, String description, String unavailableReason, View.OnClickListener onClick) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (14 * d);
        card.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(12 * d);
        bg.setColor(0x1F808080);
        bg.setStroke((int) Math.max(1, d), 0x55808080);
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = (int) (10 * d);
        card.setLayoutParams(lp);

        TextView t = new TextView(activity);
        t.setText(title);
        t.setTextSize(16);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(t);
        TextView body = new TextView(activity);
        body.setText(description);
        body.setTextSize(13);
        body.setAlpha(0.8f);
        card.addView(body);
        if (unavailableReason != null) {
            TextView why = new TextView(activity);
            why.setText(unavailableReason);
            why.setTextSize(12);
            why.setTextColor(Color.parseColor("#E57373"));
            why.setPadding(0, (int) (4 * d), 0, 0);
            card.addView(why);
            card.setAlpha(0.45f);
            card.setEnabled(false);
        } else {
            card.setOnClickListener(onClick);
        }
        return card;
    }
}
