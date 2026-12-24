package com.vanvatcorporation.doubleclips.activities;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.slider.RangeSlider;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.TemplateContent;
import com.vanvatcorporation.doubleclips.TextFonts;
import com.vanvatcorporation.doubleclips.TextStyle;
import com.vanvatcorporation.doubleclips.manager.LoggingManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The dialogs of "Use template" for the template's texts and sounds ({@link TemplateContent}). */
final class TemplateContentDialogs {

    private static final String[] SWATCHES = {"#FFFFFF", "#000000", "#FF3B30", "#FF9500", "#FFCC00", "#34C759", "#5AC8FA", "#007AFF", "#AF52DE", "#FF2D55"};

    private TemplateContentDialogs() { }

    private static int dp(Activity a, float v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }

    private static LinearLayout box(Activity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 20), dp(a, 12), dp(a, 20), dp(a, 4));
        return box;
    }

    static String time(double seconds) {
        double s = Math.max(0, seconds);
        int minutes = (int) (s / 60);
        return String.format(Locale.US, "%d:%04.1f", minutes, s - minutes * 60);
    }

    // ---- text -------------------------------------------------------------------------------------------

    static void editText(Activity a, TemplateContent.Text text, Runnable done) {
        LinearLayout box = box(a);
        EditText words = new EditText(a);
        words.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        words.setMinLines(2);
        words.setMaxLines(6);
        words.setText(text.text);
        words.setSelection(words.length());
        words.setHint(text.original);
        box.addView(words);
        TextView hint = new TextView(a);
        hint.setTextSize(12);
        hint.setAlpha(0.7f);
        hint.setText(R.string.template_text_hint);
        box.addView(hint);

        final EditText color = new EditText(a);
        final String[] font = {text.font, text.fontLabel};
        final boolean[] fontChanged = {text.fontChanged};
        if (text.styleAllowed) {
            LinearLayout colorRow = new LinearLayout(a);
            colorRow.setGravity(Gravity.CENTER_VERTICAL);
            colorRow.setPadding(0, dp(a, 10), 0, 0);
            TextView colorLabel = new TextView(a);
            colorLabel.setText(R.string.color);
            colorRow.addView(colorLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            color.setSingleLine(true);
            color.setTextSize(14);
            color.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            color.setText(text.color == null ? text.originalColor : text.color);
            color.setMinWidth(dp(a, 110));
            color.setGravity(Gravity.END);
            colorRow.addView(color);
            box.addView(colorRow);
            LinearLayout swatches = new LinearLayout(a);
            List<String> colors = new ArrayList<>();
            colors.add(text.originalColor);                      // the template's own first
            for (String s : SWATCHES) if (!s.equalsIgnoreCase(text.originalColor)) colors.add(s);
            for (String s : colors) {
                View dot = new View(a);
                GradientDrawable o = new GradientDrawable();
                o.setShape(GradientDrawable.OVAL);
                o.setColor(TextStyle.parseHex(s, Color.WHITE));
                o.setStroke(dp(a, 1), 0xFF888888);
                dot.setBackground(o);
                dot.setContentDescription(s);
                dot.setOnClickListener(v -> color.setText(s));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(a, 32), dp(a, 32));
                lp.setMargins(0, dp(a, 4), dp(a, 8), dp(a, 4));
                swatches.addView(dot, lp);
            }
            HorizontalScrollView scroll = new HorizontalScrollView(a);
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.addView(swatches);
            box.addView(scroll);

            Button fontButton = new Button(a);
            Runnable showFont = () -> fontButton.setText(a.getString(R.string.template_text_font,
                    fontChanged[0] ? font[1] : a.getString(R.string.template_text_font_own)));
            showFont.run();
            fontButton.setOnClickListener(v -> {
                List<TextFonts.Choice> choices = TextFonts.list(a.getCacheDir().getPath() + "/none");
                String[] labels = new String[choices.size() + 1];
                labels[0] = a.getString(R.string.template_text_font_own);
                for (int i = 0; i < choices.size(); i++) labels[i + 1] = choices.get(i).label;
                new AlertDialog.Builder(a).setTitle(R.string.font).setItems(labels, (d, which) -> {
                    fontChanged[0] = which > 0;
                    font[0] = which == 0 ? null : choices.get(which - 1).path;
                    font[1] = which == 0 ? null : choices.get(which - 1).label;
                    showFont.run();
                }).show();
            });
            box.addView(fontButton);
        }

        new AlertDialog.Builder(a).setTitle(a.getString(R.string.template_text_title, text.number)).setView(box)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    text.text = words.getText().toString();
                    if (text.styleAllowed) {
                        int own = TextStyle.parseHex(text.originalColor, Color.WHITE);
                        int now = TextStyle.parseHex(color.getText().toString().trim(), own);
                        text.color = now == own ? null : TextStyle.toHex(now);
                        text.fontChanged = fontChanged[0];
                        text.font = font[0];
                        text.fontLabel = font[1];
                    }
                    done.run();
                })
                .setNeutralButton(R.string.template_content_reset, (d, w) -> { text.reset(); done.run(); })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    // ---- sound ------------------------------------------------------------------------------------------

    /** @param templateFile where the template's own file can be heard from (a link), "" when there is none */
    static void editSound(Activity a, TemplateContent.Sound sound, String templateFile, Runnable choose, Runnable done) {
        LinearLayout box = box(a);
        TextView name = new TextView(a);
        name.setTextSize(15);
        name.setText(sound.isReplaced() ? sound.fileName : a.getString(R.string.template_sound_own));
        box.addView(name);
        TextView label = new TextView(a);
        label.setTextSize(13);
        label.setPadding(0, dp(a, 8), 0, 0);

        final double[] part = {sound.windowStart, sound.windowEnd};
        final boolean[] moved = {false};
        Runnable show = () -> {
            double plays = Math.min(part[1] - part[0], sound.needed());
            label.setText(a.getString(R.string.template_sound_part, time(part[0]), time(part[0] + plays), time(sound.length)));
        };
        Player player = new Player(a, sound.isReplaced() ? sound.path : templateFile);
        if (sound.canTrim()) {
            RangeSlider slider = new RangeSlider(a);
            float total = (float) sound.length;
            slider.setValueFrom(0f);
            slider.setValueTo(total);
            slider.setMinSeparationValue((float) TemplateContent.MIN_WINDOW);
            slider.setLabelFormatter(v -> time(v));
            slider.setValues((float) Math.min(part[0], total - TemplateContent.MIN_WINDOW), (float) Math.min(part[1], total));
            slider.addOnChangeListener((s, value, fromUser) -> {
                if (!fromUser) return;
                moved[0] = true;
                part[0] = s.getValues().get(0);
                part[1] = s.getValues().get(1);
                show.run();
            });
            slider.addOnSliderTouchListener(new RangeSlider.OnSliderTouchListener() {
                @Override public void onStartTrackingTouch(@NonNull RangeSlider s) { }
                @Override public void onStopTrackingTouch(@NonNull RangeSlider s) { if (player.isPlaying()) player.play(part[0], Math.min(part[1], part[0] + sound.needed())); }
            });
            box.addView(slider);
        }
        box.addView(label);
        TextView hint = new TextView(a);
        hint.setTextSize(12);
        hint.setAlpha(0.7f);
        hint.setText(a.getString(R.string.template_sound_needs, time(sound.needed())));
        box.addView(hint);
        show.run();

        Button listen = new Button(a);
        listen.setText(R.string.template_sound_play);
        listen.setVisibility(player.source.isEmpty() ? View.GONE : View.VISIBLE);
        player.onState = playing -> listen.setText(playing ? R.string.template_sound_stop : R.string.template_sound_play);
        listen.setOnClickListener(v -> {
            if (player.isPlaying()) player.stop();
            else player.play(part[0], Math.min(part[1], part[0] + sound.needed()));
        });
        box.addView(listen);
        Button other = new Button(a);
        other.setText(R.string.template_sound_choose);
        box.addView(other);

        AlertDialog dialog = new AlertDialog.Builder(a).setTitle(a.getString(R.string.template_sound_title, sound.number)).setView(box)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    if (moved[0]) sound.setWindow(part[0], part[1]);
                    done.run();
                })
                .setNeutralButton(R.string.template_content_reset, (d, w) -> { sound.reset(); done.run(); })
                .setNegativeButton(android.R.string.cancel, (d, w) -> done.run()).create();
        dialog.setOnDismissListener(d -> player.release());
        other.setOnClickListener(v -> { dialog.dismiss(); choose.run(); });
        dialog.show();
    }

    /** A sound shorter than the template needs: repeat it, silence after it, or keep the template's own. */
    static void askShort(Activity a, List<TemplateContent.Sound> sounds, int at, Runnable done) {
        while (at < sounds.size() && !sounds.get(at).needsAnswer()) at++;
        if (at >= sounds.size()) { done.run(); return; }
        final TemplateContent.Sound sound = sounds.get(at);
        final int next = at + 1;
        LinearLayout box = box(a);
        TextView message = new TextView(a);
        message.setText(a.getString(R.string.template_sound_short_message, time(sound.window()), time(sound.needed())));
        box.addView(message);
        AlertDialog dialog = new AlertDialog.Builder(a).setTitle(a.getString(R.string.template_sound_short_title, sound.number))
                .setView(box).setCancelable(false).create();
        int[] labels = {R.string.template_short_loop, R.string.template_sound_silence, R.string.template_short_cancel};
        TemplateContent.SoundFix[] fixes = {TemplateContent.SoundFix.LOOP, TemplateContent.SoundFix.SILENCE, null};
        for (int k = 0; k < labels.length; k++) {
            final TemplateContent.SoundFix fix = fixes[k];
            Button b = new Button(a);
            b.setText(labels[k]);
            b.setOnClickListener(v -> {
                dialog.dismiss();
                if (fix == null) sound.reset(); else sound.fix = fix;
                askShort(a, sounds, next, done);
            });
            box.addView(b);
        }
        dialog.show();
    }

    /** Plays one part of a file or link; a new part or {@link #release} stops the last one. */
    private static final class Player {
        interface State { void changed(boolean playing); }

        final Activity activity;
        final String source;
        State onState = p -> { };
        private final Handler ui = new Handler(Looper.getMainLooper());
        private MediaPlayer player;
        private boolean released;

        Player(Activity activity, String source) {
            this.activity = activity;
            this.source = source == null ? "" : source;
        }

        boolean isPlaying() { return player != null; }

        void play(double from, double to) {
            stop();
            MediaPlayer p = new MediaPlayer();
            player = p;
            onState.changed(true);
            try {
                p.setDataSource(activity, source.startsWith("/") ? Uri.fromFile(new java.io.File(source)) : Uri.parse(source));
            } catch (java.io.IOException | RuntimeException e) {
                failed(p);
                return;
            }
            p.setOnErrorListener((m, what, extra) -> { failed(p); return true; });
            p.setOnCompletionListener(m -> { if (player == p) stop(); });
            p.setOnSeekCompleteListener(m -> {
                if (player != p) return;
                p.start();
                ui.postDelayed(() -> { if (player == p) stop(); }, (long) (Math.max(0.1, to - from) * 1000));
            });
            p.setOnPreparedListener(m -> { if (player == p) p.seekTo((int) (from * 1000)); });
            p.prepareAsync();
        }

        private void failed(MediaPlayer p) {
            if (player != p) return;
            stop();
            if (!released) LoggingManager.LogToToast(activity, activity.getString(R.string.template_sound_cant_play));
        }

        void stop() {
            MediaPlayer p = player;
            player = null;
            ui.removeCallbacksAndMessages(null);
            if (p != null) p.release();
            if (!released) onState.changed(false);
        }

        void release() {
            released = true;
            stop();
        }
    }
}
