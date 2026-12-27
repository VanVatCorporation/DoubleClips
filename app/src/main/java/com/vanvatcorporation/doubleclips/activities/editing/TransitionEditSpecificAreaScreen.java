package com.vanvatcorporation.doubleclips.activities.editing;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.AdapterView;
import android.widget.Spinner;
import android.widget.TextView;
import android.text.Editable;
import android.text.TextWatcher;
import android.graphics.Bitmap;
import com.vanvatcorporation.doubleclips.StyleTileRenderer;
import com.vanvatcorporation.doubleclips.impl.TileGridDialog;

import com.vanvatcorporation.doubleclips.ClipAnimationAssets;
import com.vanvatcorporation.doubleclips.FXCommandEmitter;
import com.vanvatcorporation.doubleclips.OpenGLEdit;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.TransitionStyleCatalog;
import com.vanvatcorporation.doubleclips.TransitionStyle;
import com.vanvatcorporation.doubleclips.TransitionStyleLoader;
import com.vanvatcorporation.doubleclips.TransitionTiming;
import com.vanvatcorporation.doubleclips.helper.ParserHelper;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public class TransitionEditSpecificAreaScreen extends BaseEditSpecificAreaScreen {

    public Button applyAllTransitionButton;
    /** Shows the chosen style's name; tapping it opens the tile grid. */
    public Button transitionEditContent;
    public EditText transitionDurationContent;
    public Spinner transitionModeEditContent;
    /** The custom offset: seconds from the cut to the middle of the blend (below 0 = earlier). Its row shows for the Custom mode only. */
    public EditText transitionOffsetContent;
    private View transitionOffsetRow, transitionOffsetDivider;
    private TextView transitionTimingHint;
    /** The lengths of the clips on both sides of the transition being edited. */
    private float aDuration = 1f, bDuration = 1f;
    /** The mode the fields show now, to tell the user's choice from the one made when the panel opens. */
    private TransitionTiming.Mode shownMode = TransitionTiming.Mode.OVERLAP;
    /** What the style spinner shows, in order: the built-in styles plus the data-driven ones. */
    public List<TransitionStyleCatalog.Entry> styleEntries = new ArrayList<>();
    /** The chosen entry of {@link #styleEntries} (-1 = none). */
    private int selectedIndex = -1;


    public TransitionEditSpecificAreaScreen(Context context) {
        super(context);
    }

    public TransitionEditSpecificAreaScreen(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public TransitionEditSpecificAreaScreen(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public TransitionEditSpecificAreaScreen(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }


    @Override
    public void init()
    {
        super.init();

        applyAllTransitionButton = findViewById(R.id.applyAllButton);
        transitionEditContent = findViewById(R.id.transitionContent);
        transitionDurationContent = findViewById(R.id.durationContent);
        transitionModeEditContent = findViewById(R.id.transitionModeContent);

        refreshStyles(null);
        transitionEditContent.setOnClickListener(v -> openStyleGrid());
        transitionOffsetContent = findViewById(R.id.transitionOffsetContent);
        transitionOffsetRow = findViewById(R.id.transitionOffsetRow);
        transitionOffsetDivider = findViewById(R.id.transitionOffsetDivider);
        transitionTimingHint = findViewById(R.id.transitionTimingHint);
        transitionModeEditContent.setAdapter(new ArrayAdapter<>(getContext(), android.R.layout.simple_list_item_1, new String[]{   // in the order of TransitionTiming.Mode
                getContext().getString(R.string.transition_end_first), getContext().getString(R.string.transition_overlap),
                getContext().getString(R.string.transition_begin_second), getContext().getString(R.string.transition_custom)}));
        transitionModeEditContent.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                TransitionTiming.Mode chosen = mode();
                // Custom starts from where the blend is now, so nothing jumps until the offset is changed.
                if (chosen == TransitionTiming.Mode.CUSTOM && shownMode != chosen) {
                    transitionOffsetContent.setText(number(TransitionTiming.clampOffset(
                            TransitionTiming.centre(shownMode, duration(), 0f), aDuration, bDuration)));
                }
                shownMode = chosen;
                showTiming();
            }

            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        TextWatcher limits = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) { showTiming(); }
        };
        transitionOffsetContent.addTextChangedListener(limits);
        transitionDurationContent.addTextChangedListener(limits);


        onClose.add(() -> {
            transitionDurationContent.clearFocus();
            transitionOffsetContent.clearFocus();
        });
    }

    /**
     * Rebuilds the style list (the data-driven styles may have loaded since) and selects {@code currentStyle}.
     * A stored style that is in neither list stays selectable as "[not installed]" so closing the picker
     * does not overwrite it.
     */
    public void refreshStyles(String currentStyle) {
        ClipAnimationAssets.loadAll(getContext()); // also loads the transition styles; no-op after the first call
        styleEntries = TransitionStyleCatalog.build(
                FXCommandEmitter.FXRegistry.transitionFXMap,
                OpenGLEdit.glTransitionStyles(),
                TransitionStyleLoader.list(),
                OpenGLEdit.SUPPORTS_DATA_DRIVEN_TRANSITIONS,
                currentStyle);
        selectedIndex = TransitionStyleCatalog.indexOf(styleEntries, currentStyle);
        showSelected();
    }

    private void showSelected() {
        transitionEditContent.setText(selectedIndex >= 0 && selectedIndex < styleEntries.size()
                ? TransitionStyleCatalog.plainTitle(styleEntries.get(selectedIndex)) : I18n.t("Choose..."));
    }

    private static String number(float value) {
        return new java.text.DecimalFormat("0.##", java.text.DecimalFormatSymbols.getInstance(java.util.Locale.US)).format(value);
    }

    private TransitionTiming.Mode mode() {
        int position = transitionModeEditContent.getSelectedItemPosition();
        TransitionTiming.Mode[] modes = TransitionTiming.Mode.values();
        return position >= 0 && position < modes.length ? modes[position] : TransitionTiming.Mode.OVERLAP;
    }

    private float duration() {
        return ParserHelper.TryParse(transitionDurationContent.getText().toString(), 0.5f);
    }

    private float offset() {
        return ParserHelper.TryParse(transitionOffsetContent.getText().toString(), 0f);
    }

    /** Fills the mode, the offset and the duration from a transition between clips of these lengths. */
    public void showTransition(EditingActivity.TransitionClip transition, float aDuration, float bDuration) {
        this.aDuration = aDuration;
        this.bDuration = bDuration;
        shownMode = transition.timing();
        transitionDurationContent.setText(String.valueOf(transition.duration));
        transitionOffsetContent.setText(number(transition.offsetSeconds()));
        transitionModeEditContent.setSelection(shownMode.ordinal());
        showTiming();
    }

    /** The offset row (Custom only), what the mode does and the longest blend that fits. */
    private void showTiming() {
        TransitionTiming.Mode mode = mode();
        int offsetVisible = mode == TransitionTiming.Mode.CUSTOM ? VISIBLE : GONE;
        transitionOffsetRow.setVisibility(offsetVisible);
        transitionOffsetDivider.setVisibility(offsetVisible);
        int what;
        switch (mode) {
            case END_FIRST: what = R.string.transition_end_first_hint; break;
            case BEGIN_SECOND: what = R.string.transition_begin_second_hint; break;
            case CUSTOM: what = R.string.transition_custom_hint; break;
            default: what = R.string.transition_overlap_hint; break;
        }
        float limit = TransitionTiming.maxDuration(mode, aDuration, bDuration, offset());
        transitionTimingHint.setText(getContext().getString(what) + "\n" + getContext().getString(R.string.transition_fits, number((float) Math.floor(limit * 10f + 1e-3f) / 10f)));
    }

    /** Gives {@code transition} the chosen style, mode, offset and duration; the duration is cut to what fits between its own two clips. */
    public void applyTo(EditingActivity.TransitionClip transition, float aDuration, float bDuration) {
        TransitionTiming.Mode mode = mode();
        transition.setTiming(mode, TransitionTiming.clampOffset(offset(), aDuration, bDuration));
        transition.duration = Math.min(duration(), transition.maxDuration(aDuration, bDuration));
        transition.effect.style = getStyleId(transition.effect.style);
        transition.effect.duration = transition.duration;
    }

    private void openStyleGrid() {
        final Context context = getContext();
        final StyleTileRenderer renderer = StyleTileRenderer.get(context);
        List<TileGridDialog.Tile> tiles = new ArrayList<>();
        for (TransitionStyleCatalog.Entry entry : styleEntries) {
            final String id = entry.id;
            String badge = entry.engine == TransitionStyleCatalog.Engine.OPENGL_ONLY ? "OpenGL"
                    : entry.engine == TransitionStyleCatalog.Engine.FFMPEG_ONLY ? "FFmpeg"
                    : entry.engine == TransitionStyleCatalog.Engine.UNKNOWN ? "?" : null;
            tiles.add(new TileGridDialog.Tile(id, TransitionStyleCatalog.plainTitle(entry), null, badge, new TileGridDialog.AsyncPreview() {
                @Override public void staticFrame(Consumer<Bitmap> onReady) {
                    renderer.staticTile(StyleTileRenderer.Kind.TRANSITION, id, onReady::accept);
                }

                @Override public void loopFrames(BooleanSupplier wanted, Consumer<List<Bitmap>> onReady) {
                    renderer.loopFrames(StyleTileRenderer.Kind.TRANSITION, id, wanted, onReady::accept);
                }
            }, false));
        }
        String selected = styleIdAt(selectedIndex, null);
        TileGridDialog.show(context, I18n.t("Transition style"), tiles, selected, new TileGridDialog.Listener() {
            @Override public void onPick(TileGridDialog.Tile tile) {
                for (int i = 0; i < styleEntries.size(); i++) {
                    if (styleEntries.get(i).id.equals(tile.id)) {
                        selectedIndex = i;
                        showSelected();
                        // A data-driven style brings its own default duration (Glitch Blur is 2.3 s): a pick the user
                        // made fills it in; opening the panel on a knot (refreshStyles) never does.
                        if (styleEntries.get(i).dataDriven) {
                            TransitionStyle style = TransitionStyleLoader.get(tile.id);
                            if (style != null) {
                                java.text.DecimalFormat format = new java.text.DecimalFormat("0.##", java.text.DecimalFormatSymbols.getInstance(java.util.Locale.US));
                                transitionDurationContent.setText(format.format(style.getDefaultDuration()));
                            }
                        }
                        return;
                    }
                }
            }

            @Override public void onDelete(TileGridDialog.Tile tile) { }
        }, null, null);
    }

    /** The chosen style's id, or {@code fallback} when nothing is chosen. */
    public String getStyleId(String fallback) {
        return styleIdAt(selectedIndex, fallback);
    }

    /** The style id of an entry position, or {@code fallback} when the position is not valid. */
    public String styleIdAt(int position, String fallback) {
        return position >= 0 && position < styleEntries.size() ? styleEntries.get(position).id : fallback;
    }





}
