package com.vanvatcorporation.doubleclips.activities.editing;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.view.Gravity;
import android.view.ViewGroup;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import com.vanvatcorporation.doubleclips.R;
import java.util.Locale;
import android.graphics.Bitmap;
import com.vanvatcorporation.doubleclips.AnimationTilePreview;
import com.vanvatcorporation.doubleclips.StyleTileRenderer;
import com.vanvatcorporation.doubleclips.impl.TileGridDialog;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import com.vanvatcorporation.doubleclips.ClipAnimation;
import com.vanvatcorporation.doubleclips.ClipAnimationAssets;
import com.vanvatcorporation.doubleclips.ClipAnimationLoader;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;

/**
 * One animation row of the clip editor (a type spinner + a duration field) for one direction.
 * The choices come from the ClipAnimationLoader registry - "none" plus every installed
 * animation of this direction - instead of a hardcoded list, and show each animation's
 * display name while storing its id in {@code AnimationClip.type}.
 *
 * Picking a real animation by hand also fills the duration field with that animation's
 * own default (e.g. 1.5 s for unfold); loading a clip into the editor never does.
 */
public final class AnimationPicker {

    /** One spinner entry: stored id + shown label. */
    public static final class Choice {
        public final String id;
        public final String label;

        Choice(String id, String label) {
            this.id = id;
            this.label = label;
        }

        @Override public String toString() { return label; }
    }

    private final Spinner spinner;
    private final EditText durationField;
    private final ClipAnimation.Direction direction;
    private final ArrayAdapter<Choice> adapter;
    private boolean userIsPicking = false;

    // ---- strength (0 ... 2x) with its keyframe diamond: a row added under the duration row --------------------
    private LinearLayout strengthRow;
    private SeekBar strengthSeek;
    private TextView strengthValue;
    private ImageView strengthDiamond;
    private float strength = 1f;
    /** The slider moved (the owner writes it into the clip, or into the key at the playhead), and the diamond was tapped. */
    public Runnable onStrengthEdited, onStrengthDiamond;
    /** An animation was picked by hand (its own duration is already in the field), and the strength slider was let go. */
    public Runnable onPicked, onStrengthDone;
    /** The entry shown while several clips have different animations. */
    private static final String DIFFER = "";

    public AnimationPicker(Context context, Spinner spinner, EditText durationField, ClipAnimation.Direction direction) {
        this.spinner = spinner;
        this.durationField = durationField;
        this.direction = direction;
        ClipAnimationAssets.loadAll(context); // built-ins + installed packs; no-op after the first call
        this.adapter = new ArrayAdapter<>(context, android.R.layout.simple_list_item_1);
        rebuildChoices();
        spinner.setAdapter(adapter);

        // Only a finger on the spinner counts as "the user picked this" - programmatic
        // setSelection() calls (loading a clip) also fire onItemSelected and must not
        // overwrite the clip's saved duration.
        // Tapping opens the tile grid (the same picker as the clip effect and the transitions) instead of the spinner's dropdown;
        // the picked tile is put on the spinner as if the user had chosen it there.
        spinner.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_UP) openGrid();
                return true;
            }
        });
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                updateStrengthVisibility();
                if (!userIsPicking) return;
                userIsPicking = false;
                Choice c = adapter.getItem(position);
                ClipAnimation a = c == null ? null : ClipAnimationLoader.get(c.id);
                if (a != null) AnimationPicker.this.durationField.setText(String.valueOf(a.getDefaultDuration()));
                if (onPicked != null) onPicked.run();
            }

            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        installStrengthRow();
    }

    private void installStrengthRow() {
        if (!(durationField.getParent() instanceof ViewGroup)) return;
        ViewGroup durationRow = (ViewGroup) durationField.getParent();
        if (!(durationRow.getParent() instanceof LinearLayout)) return;
        LinearLayout column = (LinearLayout) durationRow.getParent();
        Context context = spinner.getContext();
        float d = context.getResources().getDisplayMetrics().density;
        strengthRow = new LinearLayout(context);
        strengthRow.setOrientation(LinearLayout.HORIZONTAL);
        strengthRow.setGravity(Gravity.CENTER_VERTICAL);
        strengthRow.setPadding(Math.round(16 * d), 0, Math.round(8 * d), 0);
        TextView label = new TextView(context);
        label.setText(direction == ClipAnimation.Direction.IN ? R.string.in_animation_strength : R.string.out_animation_strength);
        label.setTextSize(15);
        TypedArray a = context.obtainStyledAttributes(new int[]{android.R.attr.textColorPrimary, android.R.attr.textColorSecondary});
        label.setTextColor(a.getColorStateList(0));
        strengthSeek = new SeekBar(context);
        strengthSeek.setMax(200);
        strengthSeek.setProgress(100);
        strengthValue = new TextView(context);
        strengthValue.setTextSize(13);
        strengthValue.setTextColor(a.getColorStateList(1));
        strengthValue.setMinWidth(Math.round(44 * d));
        strengthValue.setGravity(Gravity.END);
        a.recycle();
        strengthDiamond = new ImageView(context);
        strengthDiamond.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = Math.round(5 * d);
        strengthDiamond.setPadding(pad, pad, pad, pad);
        strengthDiamond.setContentDescription(I18n.t("Keyframe animation strength"));
        strengthDiamond.setOnClickListener(v -> { if (onStrengthDiamond != null) onStrengthDiamond.run(); });
        int size = Math.round(32 * d);
        strengthRow.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        seekLp.setMarginStart(Math.round(8 * d));
        strengthRow.addView(strengthSeek, seekLp);
        strengthRow.addView(strengthValue);
        strengthRow.addView(strengthDiamond, new LinearLayout.LayoutParams(size, size));
        column.addView(strengthRow, column.indexOfChild(durationRow) + 1,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(48 * d)));
        strengthSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                strength = progress / 100f;
                showStrength();
                if (onStrengthEdited != null) onStrengthEdited.run();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { if (onStrengthDone != null) onStrengthDone.run(); }
        });
        setStrengthKeyMode(ClipEditSpecificAreaScreen.KeyMode.OFF, true);
        updateStrengthVisibility();
    }

    private void showStrength() {
        if (strengthValue != null) strengthValue.setText(Float.isNaN(strength) ? "-" : String.format(Locale.US, "%.2fx", strength));
    }

    private void updateStrengthVisibility() {
        if (strengthRow == null) return;
        Choice c = (Choice) spinner.getSelectedItem();
        strengthRow.setVisibility(c == null || "none".equals(c.id) ? View.GONE : View.VISIBLE);
    }

    public float getStrength() { return strength; }

    /** Shows the strength (the one at the playhead when it is keyframed). */
    public void setStrengthValue(float value) {
        strength = Float.isNaN(value) ? value : Math.max(0f, Math.min(2f, value)); // NaN: several clips that differ
        if (strengthSeek != null) strengthSeek.setProgress(Float.isNaN(strength) ? 100 : Math.round(strength * 100f));
        showStrength();
    }

    /** The diamond's state; {@code enabled} is false while the playhead is outside the clip. */
    public void setStrengthKeyMode(ClipEditSpecificAreaScreen.KeyMode mode, boolean enabled) {
        if (strengthDiamond == null) return;
        Context context = spinner.getContext();
        strengthDiamond.setImageResource(mode == ClipEditSpecificAreaScreen.KeyMode.ON_KEY ? R.drawable.ic_key_on
                : (mode == ClipEditSpecificAreaScreen.KeyMode.ANIMATED ? R.drawable.ic_key_animated : R.drawable.ic_key_off));
        if (mode == ClipEditSpecificAreaScreen.KeyMode.OFF) {
            TypedArray a = context.obtainStyledAttributes(new int[]{android.R.attr.textColorSecondary});
            strengthDiamond.setImageTintList(a.getColorStateList(0));
            a.recycle();
        } else {
            strengthDiamond.setImageTintList(ColorStateList.valueOf(context.getColor(R.color.keyframe_active)));
        }
        strengthDiamond.setEnabled(enabled);
        strengthDiamond.setAlpha(enabled ? 1f : 0.3f);
    }

    private void openGrid() {
        final Context context = spinner.getContext();
        final StyleTileRenderer renderer = StyleTileRenderer.get(context);
        List<TileGridDialog.Tile> tiles = new ArrayList<>();
        for (int i = 0; i < adapter.getCount(); i++) {
            final Choice c = adapter.getItem(i);
            if (DIFFER.equals(c.id)) continue;
            final ClipAnimation def = "none".equals(c.id) ? null : ClipAnimationLoader.get(c.id);
            // Drawn by the real renderer, so reveals, 3D turns, blurs and light show as they will on the clip. The simple drawing
            // (AnimationTilePreview) is only for a device whose GPU can't draw tiles.
            tiles.add(new TileGridDialog.Tile(c.id, c.label, null, null, new TileGridDialog.AsyncPreview() {
                @Override public void staticFrame(Consumer<Bitmap> onReady) {
                    renderer.staticTile(StyleTileRenderer.Kind.ANIMATION, c.id,
                            made -> onReady.accept(made != null ? made : def == null ? AnimationTilePreview.frame(null, 0f) : AnimationTilePreview.still(def)));
                }

                @Override public void loopFrames(BooleanSupplier wanted, Consumer<List<Bitmap>> onReady) {
                    if (def == null) { onReady.accept(null); return; }
                    renderer.loopFrames(StyleTileRenderer.Kind.ANIMATION, c.id, wanted, onReady::accept);
                }

                @Override public int framesPerSecond() { return StyleTileRenderer.ANIMATION_FPS; }
            }, false));
        }
        Choice current = (Choice) spinner.getSelectedItem();
        TileGridDialog.show(context, I18n.t(direction == ClipAnimation.Direction.IN ? "In animation" : "Out animation"), tiles,
                current == null ? "none" : current.id, new TileGridDialog.Listener() {
            @Override public void onPick(TileGridDialog.Tile tile) {
                int idx = indexOf(tile.id);
                if (idx < 0) return;
                if (current != null && current.id.equals(tile.id)) return;
                userIsPicking = true;   // fills in the animation's own default duration, like a pick on the spinner
                spinner.setSelection(idx);
            }

            @Override public void onDelete(TileGridDialog.Tile tile) { }
        }, null, null);
    }

    private void rebuildChoices() {
        adapter.clear();
        adapter.add(new Choice("none", I18n.t("None")));
        for (ClipAnimation a : ClipAnimationLoader.listForClips(direction)) adapter.add(new Choice(a.getId(), a.getListName()));
    }

    /** A saved animation the list doesn't offer: one made for letters (it still plays), or one that isn't installed. */
    private static Choice missing(String id) {
        ClipAnimation a = ClipAnimationLoader.get(id);
        return new Choice(id, a != null ? a.getListName() : I18n.f("%s (not installed)", id));
    }

    private int indexOf(String id) {
        for (int i = 0; i < adapter.getCount(); i++) {
            if (adapter.getItem(i).id.equals(id)) return i;
        }
        return -1;
    }

    /** Re-reads the registry (after a pack was imported or removed) and keeps the current selection. */
    public void refresh() {
        Choice current = (Choice) spinner.getSelectedItem();
        String id = current == null ? "none" : current.id;
        userIsPicking = false;
        rebuildChoices();
        int idx = indexOf(id);
        if (idx < 0) {
            adapter.add(missing(id));
            idx = adapter.getCount() - 1;
        }
        spinner.setSelection(idx);
    }

    /** Shows a clip's saved animation. A saved id that isn't installed stays selectable (and is kept on save). */
    public void show(EditingActivity.AnimationClip anim) {
        userIsPicking = false;
        rebuildChoices();
        String type = (anim == null || anim.type == null || anim.type.isEmpty()) ? "none" : anim.type;
        int idx = indexOf(type);
        if (idx < 0) {
            adapter.add(missing(type));
            idx = adapter.getCount() - 1;
        }
        spinner.setSelection(idx);
        durationField.setText(String.valueOf(anim == null ? 0.5f : anim.duration));
        setStrengthValue(anim == null ? 1f : anim.strength);
        updateStrengthVisibility();
    }

    public String getTypeId() {
        Choice c = (Choice) spinner.getSelectedItem();
        return c == null ? "none" : c.id;
    }

    /** Several clips: "-" for the animation when they have different ones, and for the duration when it is NaN. */
    public void showSeveral(EditingActivity.AnimationClip anim, boolean typesDiffer, float duration) {
        show(anim);
        if (typesDiffer) {
            adapter.add(new Choice(DIFFER, "-"));
            spinner.setSelection(adapter.getCount() - 1);
        }
        if (!durationField.hasFocus()) durationField.setText(Float.isNaN(duration) ? "-" : String.valueOf(duration));
        updateStrengthVisibility();
    }

    /** Writes the chosen type and the typed duration (kept as before if the field isn't a positive number) into anim. */
    public void applyTo(EditingActivity.AnimationClip anim) {
        Choice c = (Choice) spinner.getSelectedItem();
        if (c != null) anim.type = c.id;
        try {
            float d = Float.parseFloat(durationField.getText().toString().trim());
            if (d > 0f && !Float.isInfinite(d)) anim.duration = d;
        } catch (NumberFormatException ignored) {
            // keep the previous duration
        }
    }
}
