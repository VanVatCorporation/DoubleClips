package com.vanvatcorporation.doubleclips.activities.editing;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.vanvatcorporation.doubleclips.Formulas;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.ScriptFrame;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Timeline;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Advanced editing (experimental): the Script clip's panel and its text editor window. The panel shows what the clip holds and has
 * the open-in-new button; the editor checks the script (syntax, unknown names) and can run it once at the playhead without keeping
 * anything (a script never writes to the project). Save hands the new text back as an undoable change.
 */
public final class ScriptClipUi {
    private ScriptClipUi() {}

    private static final String CHEAT =
            "Names:  time  frame  duration  progress  fps  this  timeline\n"
          + "timeline:  .time  .duration  .trackCount  .track(n)  .clipNamed(name)\n"
          + "track:  .index  .count  .clipAt(t)  .clip(i)\n"
          + "clip (read):  name start duration end track type localTime progress text\n"
          + "clip (read/write):  posX posY rot scaleX scaleY pivotX pivotY\n"
          + "                    opacity hue saturation brightness temperature\n\n"
          + "if / elif / else:   for i in range(n):   name = value   clip.prop = value\n"
          + "Functions: abs floor ceil round sqrt pow min max sin cos tan atan2 random\n"
          + "           clamp lerp smoothstep str int float len upper lower pad format substr\n"
          + "Tracks and clips count from 0. clipAt(t) takes timeline time (timeline.time)\n"
          + "and gives None when no clip is there.";

    private static int dp(Activity a, int v) { return (int) (v * a.getResources().getDisplayMetrics().density); }

    /** The Script clip's panel: size, whether it runs, its last error, and the button that opens the editor window. */
    public static void showPanel(Activity activity, Clip clip, Timeline timeline, Supplier<Float> playhead, Consumer<String> onSave) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(activity, 20);
        root.setPadding(pad, pad, pad, dp(activity, 8));

        String src = clip.scriptSource == null ? "" : clip.scriptSource;
        int lines = src.trim().isEmpty() ? 0 : src.split("\n", -1).length;
        TextView summary = new TextView(activity);
        summary.setText(activity.getString(R.string.script_lines_chars, lines, src.length()));
        root.addView(summary);

        if (!Formulas.enabled) {
            TextView off = new TextView(activity);
            off.setText(R.string.script_off_warning);
            off.setTextColor(0xFFD9921F);
            off.setPadding(0, dp(activity, 8), 0, 0);
            root.addView(off);
        }
        String err = ScriptFrame.errors.get(clip);
        if (err != null) {
            TextView bad = new TextView(activity);
            bad.setText(err);
            bad.setTextColor(0xFFE5534B);
            bad.setPadding(0, dp(activity, 8), 0, 0);
            root.addView(bad);
        }

        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(activity, 12), 0, 0);
        ImageButton open = new ImageButton(activity);
        open.setImageResource(R.drawable.baseline_open_in_new_24);
        open.setContentDescription(activity.getString(R.string.script_open_editor));
        open.setBackgroundResource(android.R.drawable.list_selector_background);
        TextView label = new TextView(activity);
        label.setText(R.string.script_open_editor);
        label.setPadding(dp(activity, 8), 0, 0, 0);
        row.addView(open);
        row.addView(label);
        root.addView(row);

        AlertDialog panel = new AlertDialog.Builder(activity).setTitle(R.string.script_clip_title).setView(root)
                .setPositiveButton(android.R.string.ok, null).create();
        View.OnClickListener go = v -> {
            panel.dismiss();
            showEditor(activity, clip, timeline, playhead, onSave);
        };
        open.setOnClickListener(go);
        label.setOnClickListener(go);
        panel.show();
    }

    /** The text editor window. */
    public static void showEditor(Activity activity, Clip clip, Timeline timeline, Supplier<Float> playhead, Consumer<String> onSave) {
        final String original = clip.scriptSource == null ? "" : clip.scriptSource;

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(activity, 12);
        root.setPadding(pad, pad, pad, pad);

        EditText area = new EditText(activity);
        area.setText(original);
        area.setTypeface(Typeface.MONOSPACE);
        area.setTextSize(13);
        area.setGravity(Gravity.TOP | Gravity.START);
        area.setHorizontallyScrolling(true);
        area.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);   // no auto-correct, no smart quotes
        LinearLayout.LayoutParams areaLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(area, areaLp);

        // Enter keeps the indent of the line above, and adds one level after a ':' (tabs are refused by the language)
        area.addTextChangedListener(new TextWatcher() {
            int newlineAt = -1;
            boolean busy;
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                newlineAt = (!busy && before == 0 && count == 1 && s.charAt(start) == '\n') ? start : -1;
            }
            @Override public void afterTextChanged(Editable e) {
                if (newlineAt < 0 || busy) return;
                int at = newlineAt;
                newlineAt = -1;
                int lineStart = at;
                while (lineStart > 0 && e.charAt(lineStart - 1) != '\n') lineStart--;
                String line = e.subSequence(lineStart, at).toString();
                int indent = 0;
                while (indent < line.length() && line.charAt(indent) == ' ') indent++;
                String code = line.split("#", 2)[0];
                int end = code.length();
                while (end > 0 && Character.isWhitespace(code.charAt(end - 1))) end--;
                StringBuilder pad = new StringBuilder();
                for (int i = 0; i < indent + (end > 0 && code.charAt(end - 1) == ':' ? 4 : 0); i++) pad.append(' ');
                if (pad.length() == 0) return;
                busy = true;
                e.insert(at + 1, pad);
                busy = false;
            }
        });

        TextView status = new TextView(activity);
        status.setPadding(0, dp(activity, 6), 0, dp(activity, 6));
        root.addView(status);

        Runnable check = () -> {
            String err = ScriptFrame.check(area.getText().toString());
            status.setText(err == null ? activity.getString(R.string.script_no_problems) : err);
            status.setTextColor(err == null ? 0xFF2F8F5B : 0xFFE5534B);
        };

        LinearLayout bar = new LinearLayout(activity);
        Button checkBtn = new Button(activity);
        checkBtn.setAllCaps(false);
        checkBtn.setText(R.string.script_check);
        checkBtn.setOnClickListener(v -> check.run());
        Button testBtn = new Button(activity);
        testBtn.setAllCaps(false);
        testBtn.setText(R.string.script_test_run);
        testBtn.setOnClickListener(v -> {
            String err = ScriptFrame.check(area.getText().toString());
            if (err == null) {
                // Run a copy so the unsaved text is what gets tested; nothing is kept and the project is never touched
                Clip probe = new Clip(clip);
                probe.scriptSource = area.getText().toString();
                float t = Math.max(clip.startTime, Math.min(clip.startTime + clip.duration - 0.001f, playhead.get()));
                err = ScriptFrame.dryRun(timeline, probe, t);
                ScriptFrame.errors.remove(probe);
            }
            status.setText(err == null ? activity.getString(R.string.script_ran_ok) : err);
            status.setTextColor(err == null ? 0xFF2F8F5B : 0xFFE5534B);
        });
        bar.addView(checkBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(testBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar);

        TextView help = new TextView(activity);
        help.setText(CHEAT);
        help.setTypeface(Typeface.MONOSPACE);
        help.setTextSize(10);
        help.setPadding(0, dp(activity, 6), 0, 0);
        ScrollView helpScroll = new ScrollView(activity);
        helpScroll.addView(help);
        root.addView(helpScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 110)));

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.script_editor_title, clip.getClipName()))
                .setView(root)
                .setPositiveButton(R.string.script_save, null)   // set below so a refusal keeps the window open
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.setCancelable(false);   // a stray tap outside must not throw the text away
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        dialog.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        check.run();

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String text = area.getText().toString();
            Runnable commit = () -> {
                if (!text.equals(original)) onSave.accept(text);
                dialog.dismiss();
            };
            String err = ScriptFrame.check(text);
            if (err == null) { commit.run(); return; }
            status.setText(err);
            status.setTextColor(0xFFE5534B);
            new AlertDialog.Builder(activity).setMessage(R.string.script_save_anyway)
                    .setPositiveButton(android.R.string.yes, (d, w) -> commit.run())
                    .setNegativeButton(android.R.string.no, null).show();
        });
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
            if (area.getText().toString().equals(original)) { dialog.dismiss(); return; }
            new AlertDialog.Builder(activity).setMessage(R.string.script_close_unsaved)
                    .setPositiveButton(android.R.string.yes, (d, w) -> dialog.dismiss())
                    .setNegativeButton(android.R.string.no, null).show();
        });
    }
}
