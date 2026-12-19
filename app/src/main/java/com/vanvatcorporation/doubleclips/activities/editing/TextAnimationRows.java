package com.vanvatcorporation.doubleclips.activities.editing;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.ClipAnimation;
import com.vanvatcorporation.doubleclips.ClipAnimationAssets;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.SharedPackage;
import com.vanvatcorporation.doubleclips.StyleTileRenderer;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.impl.TileGridDialog;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The "Text animations" of a text clip, under its In / Out animation: an In, an Out and a Loop row that open the tiles and, once one
 * is chosen, its length (a loop's: one round) and its strength. Every change goes straight onto the clip.
 */
public final class TextAnimationRows extends LinearLayout {
    private static final float MIN_SECONDS = 0.1f;

    private EditingActivity.Clip clip;
    private Runnable onChanged;

    public TextAnimationRows(Context context) { this(context, null); }

    public TextAnimationRows(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
    }

    public void show(EditingActivity.Clip clip, Runnable onChanged) {
        this.clip = clip;
        this.onChanged = onChanged;
        rebuild();
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private ColorStateList themeColor(int attr) {
        TypedArray a = getContext().obtainStyledAttributes(new int[]{attr});
        ColorStateList c = a.getColorStateList(0);
        a.recycle();
        return c;
    }

    private TextView text(CharSequence s, float sp, int colorAttr) {
        TextView v = new TextView(getContext());
        v.setText(s);
        v.setTextSize(sp);
        v.setTextColor(themeColor(colorAttr));
        return v;
    }

    private LinearLayout row(int height) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), 0, dp(16), 0);
        addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, dp(height)));
        return row;
    }

    private void rebuild() {
        removeAllViews();
        if (clip == null) return;
        ClipAnimationAssets.loadAll(getContext()); // the bundled and installed text animations; no-op after the first call
        TextView heading = text(getContext().getString(R.string.text_animations), 13, android.R.attr.textColorSecondary);
        heading.setPadding(dp(16), dp(12), dp(16), dp(4));
        addView(heading);
        for (ClipAnimation.Direction d : ClipAnimation.Direction.values()) addRows(d);
    }

    private static int titleOf(ClipAnimation.Direction d) {
        return d == ClipAnimation.Direction.IN ? R.string.text_in : d == ClipAnimation.Direction.OUT ? R.string.text_out : R.string.text_loop;
    }

    private void addRows(ClipAnimation.Direction d) {
        EditingActivity.AnimationClip slot = clip.textAnimation(d);
        SharedPackage.TextAnimation current = slot == null ? null : SharedPackage.textAnimation(slot.type);
        LinearLayout pick = row(52);
        pick.addView(text(getContext().getString(titleOf(d)), 15, android.R.attr.textColorPrimary), new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        pick.addView(text(slot == null ? getContext().getString(R.string.none) : current == null ? slot.type + " (not installed)" : current.name,
                15, android.R.attr.textColorSecondary));
        pick.setOnClickListener(v -> openTiles(d));
        if (slot == null) return;
        boolean loop = d == ClipAnimation.Direction.LOOP;
        slider(loop ? R.string.text_loop_round : R.string.text_animation_duration, MIN_SECONDS, loop ? 8f : 4f, slot.duration, "%.2f s", v -> slot.duration = v);
        slider(R.string.text_animation_strength, 0f, 2f, slot.strength, "%.2fx", v -> slot.strength = v);
    }

    private void slider(int label, float min, float max, float value, String format, Consumer<Float> set) {
        LinearLayout row = row(48);
        row.addView(text(getContext().getString(label), 14, android.R.attr.textColorSecondary), new LayoutParams(dp(92), LayoutParams.WRAP_CONTENT));
        SeekBar seek = new SeekBar(getContext());
        seek.setMax(Math.round((max - min) * 100f));
        seek.setProgress(Math.round((value - min) * 100f));
        TextView number = text(String.format(Locale.US, format, value), 13, android.R.attr.textColorSecondary);
        number.setGravity(Gravity.END);
        row.addView(seek, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        row.addView(number, new LayoutParams(dp(56), ViewGroup.LayoutParams.WRAP_CONTENT));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                float v = min + progress / 100f;
                number.setText(String.format(Locale.US, format, v));
                set.accept(v);
                changed();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
    }

    private void changed() { if (onChanged != null) onChanged.run(); }

    private void openTiles(ClipAnimation.Direction d) {
        StyleTileRenderer.Kind kind = StyleTileRenderer.Kind.ofText(d);
        List<TileGridDialog.Tile> tiles = new ArrayList<>();
        tiles.add(tile(kind, "none", getContext().getString(R.string.none), null));
        for (SharedPackage.TextAnimation t : SharedPackage.textAnimations(d)) tiles.add(tile(kind, t.id, t.name, t.author));
        EditingActivity.AnimationClip now = clip.textAnimation(d);
        String selected = now == null ? "none" : now.type;
        TileGridDialog.show(getContext(), getContext().getString(titleOf(d)), tiles, selected, new TileGridDialog.Listener() {
            @Override public void onPick(TileGridDialog.Tile tile) {
                if (clip == null || tile.id.equals(selected)) return;
                SharedPackage.TextAnimation t = SharedPackage.textAnimation(tile.id);
                clip.setTextAnimation(d, t == null ? null : new EditingActivity.AnimationClip(t.id, t.defaultSeconds(d)));
                rebuild();
                changed();
            }

            @Override public void onDelete(TileGridDialog.Tile tile) { }
        }, null, null);
    }

    private TileGridDialog.Tile tile(StyleTileRenderer.Kind kind, String id, String name, String author) {
        StyleTileRenderer renderer = StyleTileRenderer.get(getContext());
        return new TileGridDialog.Tile(id, name, author, null, new TileGridDialog.AsyncPreview() {
            @Override public void staticFrame(Consumer<Bitmap> onReady) { renderer.staticTile(kind, id, onReady::accept); }

            @Override public void loopFrames(BooleanSupplier wanted, Consumer<List<Bitmap>> onReady) {
                if ("none".equals(id)) { onReady.accept(null); return; }
                renderer.loopFrames(kind, id, wanted, onReady::accept);
            }

            @Override public int framesPerSecond() { return StyleTileRenderer.ANIMATION_FPS; }
        }, false);
    }
}
