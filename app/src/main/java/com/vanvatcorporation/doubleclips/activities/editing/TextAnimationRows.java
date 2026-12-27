package com.vanvatcorporation.doubleclips.activities.editing;


import com.vanvatcorporation.doubleclips.i18n.I18n;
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
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The "Text animations" of a text clip, under its In / Out animation: an In, an Out and a Loop row that open the tiles and, once one
 * is chosen, its length (a loop's: one round) and its strength. Every change goes straight onto the clip.
 */
public final class TextAnimationRows extends LinearLayout {
    private static final float MIN_SECONDS = 0.1f;

    private EditingActivity.Clip clip;
    private Runnable onChanged;
    /** Several clips: the whole selection, and how to change every text clip of it as one undo step. Null for one clip. */
    private PanelClips several;
    private Consumer<Consumer<EditingActivity.Clip>> change;

    public TextAnimationRows(Context context) { this(context, null); }

    public TextAnimationRows(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
    }

    public void show(EditingActivity.Clip clip, Runnable onChanged) {
        this.clip = clip;
        this.onChanged = onChanged;
        this.several = null;
        rebuild();
    }

    public void showSeveral(EditingActivity.Clip shown, PanelClips clips, Consumer<Consumer<EditingActivity.Clip>> change) {
        this.clip = shown;
        this.onChanged = null;
        this.several = clips;
        this.change = change;
        rebuild();
    }

    /** Is this different between the selected text clips? {@code value} may be null for a clip that has none. */
    private boolean mixed(Function<EditingActivity.Clip, ?> value) {
        return several != null && several.mixed(c -> c.type == EditingActivity.ClipType.TEXT ? value.apply(c) : null);
    }

    private static String typeOf(EditingActivity.Clip c, ClipAnimation.Direction d) {
        EditingActivity.AnimationClip s = c.textAnimation(d);
        return s == null ? "none" : s.type;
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
        final boolean differ = mixed(c -> typeOf(c, d));
        SharedPackage.TextAnimation current = slot == null ? null : SharedPackage.textAnimation(slot.type);
        LinearLayout pick = row(52);
        pick.addView(text(getContext().getString(titleOf(d)), 15, android.R.attr.textColorPrimary), new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        pick.addView(text(differ ? "-" : slot == null ? getContext().getString(R.string.none) : current == null ? I18n.f("%s (not installed)", slot.type) : current.title(),
                15, android.R.attr.textColorSecondary));
        pick.setOnClickListener(v -> openTiles(d));
        if (slot == null && !differ) return;
        final EditingActivity.AnimationClip shown = slot != null ? slot : new EditingActivity.AnimationClip("none", 0.5f);
        boolean loop = d == ClipAnimation.Direction.LOOP;
        slider(loop ? R.string.text_loop_round : R.string.text_animation_duration, MIN_SECONDS, loop ? 8f : 4f, d, s -> s.duration, shown, "%.2f s", (s, v) -> s.duration = v);
        slider(R.string.text_animation_strength, 0f, 2f, d, s -> s.strength, shown, "%.2fx", (s, v) -> s.strength = v);
    }

    private void slider(int label, float min, float max, ClipAnimation.Direction d, Function<EditingActivity.AnimationClip, Float> get,
                        EditingActivity.AnimationClip slot, String format, BiConsumer<EditingActivity.AnimationClip, Float> set) {
        final boolean differ = mixed(c -> c.textAnimation(d) == null ? null : get.apply(c.textAnimation(d)));
        final float value = differ ? (min + max) / 2f : get.apply(slot);
        LinearLayout row = row(48);
        row.addView(text(getContext().getString(label), 14, android.R.attr.textColorSecondary), new LayoutParams(dp(92), LayoutParams.WRAP_CONTENT));
        SeekBar seek = new SeekBar(getContext());
        seek.setMax(Math.round((max - min) * 100f));
        seek.setProgress(Math.round((value - min) * 100f));
        TextView number = text(differ ? "-" : String.format(Locale.US, format, value), 13, android.R.attr.textColorSecondary);
        number.setGravity(Gravity.END);
        row.addView(seek, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        row.addView(number, new LayoutParams(dp(56), ViewGroup.LayoutParams.WRAP_CONTENT));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                float v = min + progress / 100f;
                number.setText(String.format(Locale.US, format, v));
                if (several != null) return;   // written when the thumb is let go: one undo step
                set.accept(slot, v);
                changed();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (several == null) return;
                final float v = min + bar.getProgress() / 100f;
                change.accept(c -> { if (c.textAnimation(d) != null) set.accept(c.textAnimation(d), v); });
            }
        });
    }

    private void changed() { if (onChanged != null) onChanged.run(); }

    private void openTiles(ClipAnimation.Direction d) {
        StyleTileRenderer.Kind kind = StyleTileRenderer.Kind.ofText(d);
        List<TileGridDialog.Tile> tiles = new ArrayList<>();
        tiles.add(tile(kind, "none", getContext().getString(R.string.none), null));
        for (SharedPackage.TextAnimation t : SharedPackage.textAnimations(d)) tiles.add(tile(kind, t.id, t.title(), t.author));
        EditingActivity.AnimationClip now = clip.textAnimation(d);
        String selected = mixed(c -> typeOf(c, d)) ? "" : now == null ? "none" : now.type;
        TileGridDialog.show(getContext(), getContext().getString(titleOf(d)), tiles, selected, new TileGridDialog.Listener() {
            @Override public void onPick(TileGridDialog.Tile tile) {
                if (clip == null || tile.id.equals(selected)) return;
                SharedPackage.TextAnimation t = SharedPackage.textAnimation(tile.id);
                if (several != null) {
                    change.accept(c -> c.setTextAnimation(d, t == null ? null : new EditingActivity.AnimationClip(t.id, t.defaultSeconds(d))));
                    return;
                }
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
