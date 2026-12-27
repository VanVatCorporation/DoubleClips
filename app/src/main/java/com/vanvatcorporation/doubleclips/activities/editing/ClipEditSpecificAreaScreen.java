package com.vanvatcorporation.doubleclips.activities.editing;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import com.google.android.material.switchmaterial.SwitchMaterial;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.widget.TooltipCompat;

import com.vanvatcorporation.doubleclips.ClipAnimation;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.impl.NavigationIconLayout;
import com.warkiz.widget.IndicatorSeekBar;

import java.util.EnumMap;
import java.util.Locale;

public class ClipEditSpecificAreaScreen extends BaseEditSpecificAreaScreen {

    public TextView durationText, totalDurationText;
    public EditText clipNameField, startTrimField, endTrimField, positionXField, positionYField, rotationField, scaleXField, scaleYField, pivotXField, pivotYField, hueField, volumeField, additionFFmpegCommandField, inAnimationDurationField, outAnimationDurationField;
    public IndicatorSeekBar opacitySeekbar, speedSeekbar, saturationSeekbar, brightnessSeekbar, temperatureSeekbar;
    public SwitchMaterial muteAudioCheckbox, lockMediaForTemplateCheckbox, reverseCheckbox, removeBackgroundCheckbox;
    public android.widget.ProgressBar removeBackgroundProgress;
    public android.view.View removeBackgroundEdgeBox;
    public android.widget.SeekBar removeBackgroundFeatherSeek, removeBackgroundShiftSeek, removeBackgroundSharpnessSeek;
    public android.view.View removeBackgroundBrushButton;
    /** "Processing 52.6%" under the Reverse switch while its copy is being made. */
    public android.widget.TextView reverseProcessingText;
    /** "Crop / Zoom / Pan" (this clip's picture only); added under the Reverse row in code. */
    public Button cropButton;
    /** "Motion tracking" (the clip follows an object in another clip); under the crop button. */
    public Button trackingButton;
    /** Simple / Advanced switch and Uniform scale of the properties; call {@code sync()} after the fields are filled. */
    public PropertyModeController modeController;
    public LinearLayout keyframeScrollFrame;
    public Button clearKeyframeButton;
    public Spinner inAnimationTypeSpinner, outAnimationTypeSpinner;
    /** The easing of the keyframe at the playhead: a curve chip that opens a grid of curves (not a dropdown of names). */
    public com.vanvatcorporation.doubleclips.impl.EasingPickerField easingPicker;
    public AnimationPicker inAnimationPicker, outAnimationPicker;
    /** The "Effect" section: an effect for this clip only (Clip.clipEffect). */
    public ClipEffectPicker clipEffectPicker;
    public View clipEffectSection;
    public android.view.View animationPacksButton;
    public NavigationIconLayout importKeyframesButton, exportKeyframesButton;

    /** The state of the keyframe diamond beside a property (the iOS design). */
    public enum KeyMode {
        /** Hollow: no keyframe holds this property; it is just its value. */
        OFF,
        /** Left half filled: the property is animated, but no keyframe of it sits at the playhead. */
        ANIMATED,
        /** Filled: a keyframe of this property sits at the playhead (edits go into that keyframe). */
        ON_KEY
    }

    /** A keyframe diamond was tapped. */
    public interface KeyDiamondListener {
        void onKeyDiamond(EditingActivity.VideoProperties.ValueType type);
    }

    private final EnumMap<EditingActivity.VideoProperties.ValueType, ImageView> keyDiamonds =
            new EnumMap<>(EditingActivity.VideoProperties.ValueType.class);
    private KeyDiamondListener keyDiamondListener;

    /** The diamond of a whole section ("Transform", "Color & Effects") was tapped: key everything in it at the playhead, or take those keys off. */
    public interface SectionKeyListener {
        void onSectionDiamond(int section);
    }
    public static final int SECTION_TRANSFORM = 0, SECTION_COLOR = 1, SECTION_PERSPECTIVE = 2;
    /** The properties of each section, in the order of the sheet (Volume stays out: it is not a picture property). */
    public static final java.util.List<EditingActivity.VideoProperties.ValueType> TRANSFORM_TYPES = java.util.Arrays.asList(
            EditingActivity.VideoProperties.ValueType.PosX, EditingActivity.VideoProperties.ValueType.PosY, EditingActivity.VideoProperties.ValueType.Rot, EditingActivity.VideoProperties.ValueType.ScaleX, EditingActivity.VideoProperties.ValueType.ScaleY, EditingActivity.VideoProperties.ValueType.PivotX, EditingActivity.VideoProperties.ValueType.PivotY);
    public static final java.util.List<EditingActivity.VideoProperties.ValueType> COLOR_TYPES = java.util.Arrays.asList(
            EditingActivity.VideoProperties.ValueType.Opacity, EditingActivity.VideoProperties.ValueType.Speed, EditingActivity.VideoProperties.ValueType.Hue, EditingActivity.VideoProperties.ValueType.Saturation, EditingActivity.VideoProperties.ValueType.Brightness, EditingActivity.VideoProperties.ValueType.Temperature);
    private final ImageView[] sectionDiamonds = new ImageView[3];
    private SectionKeyListener sectionKeyListener;
    /** Asked to put properties back to their defaults: one, an X / Y pair, or everything in a section. */
    private java.util.function.Consumer<java.util.List<EditingActivity.VideoProperties.ValueType>> resetListener;

    public void setResetListener(java.util.function.Consumer<java.util.List<EditingActivity.VideoProperties.ValueType>> listener) { resetListener = listener; }

    void reset(java.util.List<EditingActivity.VideoProperties.ValueType> types) { if (resetListener != null) resetListener.accept(types); }

    private static java.util.List<EditingActivity.VideoProperties.ValueType> typesOf(int section) {
        return section == SECTION_TRANSFORM ? TRANSFORM_TYPES : section == SECTION_COLOR ? COLOR_TYPES
                : java.util.Arrays.asList(EditingActivity.VideoProperties.ValueType.PERSPECTIVE);
    }

    /** The "Reset" beside a section's title. */
    static TextView resetLabel(Context context, Runnable onClick) {
        TextView reset = new TextView(context);
        int pad = Math.round(8 * context.getResources().getDisplayMetrics().density);
        reset.setText(R.string.reset);
        reset.setTextSize(13);
        reset.setTextColor(context.getColor(R.color.ios_blue));
        reset.setPadding(pad, pad, pad, pad);
        reset.setContentDescription(context.getString(R.string.reset_section));
        reset.setOnClickListener(v -> onClick.run());
        return reset;
    }

    /** The round arrow that puts one property back to its default. */
    static ImageView resetIcon(Context context, Runnable onClick) {
        ImageView icon = new ImageView(context);
        int pad = Math.round(4 * context.getResources().getDisplayMetrics().density);
        icon.setId(View.generateViewId());
        icon.setImageResource(R.drawable.baseline_restore_24);
        icon.setPadding(pad, pad, pad, pad);
        TypedArray a = context.obtainStyledAttributes(new int[]{android.R.attr.textColorSecondary});
        icon.setImageTintList(a.getColorStateList(0));
        a.recycle();
        icon.setContentDescription(context.getString(R.string.reset_to_default));
        icon.setOnClickListener(v -> onClick.run());
        return icon;
    }

    public void setSectionKeyListener(SectionKeyListener listener) {
        sectionKeyListener = listener;
    }

    /** A title row with its diamond, put in front of the row that holds {@code firstRowChild}. */
    private void insertSectionHeader(int section, int titleRes, View firstRowChild) {
        if (firstRowChild == null || !(firstRowChild.getParent() instanceof View)) return;
        View row = (View) firstRowChild.getParent();
        if (!(row.getParent() instanceof LinearLayout)) return;
        LinearLayout container = (LinearLayout) row.getParent();

        LinearLayout header = new LinearLayout(getContext());
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(8), dp(16), 0);
        TextView title = new TextView(getContext());
        title.setText(titleRes);
        title.setTextSize(13);
        title.setAllCaps(true);
        TypedArray a = getContext().obtainStyledAttributes(new int[]{android.R.attr.textColorSecondary});
        title.setTextColor(a.getColorStateList(0));
        a.recycle();
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        header.addView(resetLabel(getContext(), () -> reset(typesOf(section))));

        ImageView diamond = new ImageView(getContext());
        diamond.setScaleType(ImageView.ScaleType.FIT_CENTER);
        diamond.setPadding(dp(5), dp(5), dp(5), dp(5));
        diamond.setContentDescription(getContext().getString(titleRes));
        diamond.setOnClickListener(v -> {
            if (sectionKeyListener != null) sectionKeyListener.onSectionDiamond(section);
        });
        header.addView(diamond, new LinearLayout.LayoutParams(dp(28), dp(28)));
        container.addView(header, container.indexOfChild(row));
        sectionDiamonds[section] = diamond;
        setSectionKeyMode(section, KeyMode.OFF, true);
    }

    private static final int[] CORNERS = {R.string.corner_top_left, R.string.corner_top_right, R.string.corner_bottom_right, R.string.corner_bottom_left};
    /** How far the corners TL, TR, BR, BL are pulled: X and Y of each, in the order of ValueType.PERSPECTIVE. */
    public final EditText[] perspectiveFields = new EditText[8];

    /** The Perspective section: a row "corner   X __ Y __" for each corner. */
    private void buildPerspectiveRows() {
        LinearLayout column = findViewById(R.id.perspectiveRows);
        TypedArray a = getContext().obtainStyledAttributes(new int[]{android.R.attr.textColorPrimary, android.R.attr.textColorSecondary});
        ColorStateList primary = a.getColorStateList(0), secondary = a.getColorStateList(1);
        a.recycle();
        for (int corner = 0; corner < 4; corner++) {
            RelativeLayout row = new RelativeLayout(getContext());
            row.setPadding(dp(16), 0, dp(16), 0);
            TextView name = new TextView(getContext());
            name.setText(CORNERS[corner]);
            name.setTextSize(15);
            name.setTextColor(primary);
            RelativeLayout.LayoutParams start = new RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            start.addRule(RelativeLayout.CENTER_VERTICAL);
            row.addView(name, start);
            LinearLayout pair = new LinearLayout(getContext());
            pair.setGravity(android.view.Gravity.CENTER_VERTICAL);
            for (int axis = 0; axis < 2; axis++) {
                TextView letter = new TextView(getContext());
                letter.setText(axis == 0 ? "X " : "Y ");
                letter.setTextSize(13);
                letter.setTextColor(secondary);
                pair.addView(letter);
                EditText field = new EditText(getContext());
                field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
                field.setBackground(null);
                field.setGravity(android.view.Gravity.CENTER);
                field.setHint("0.0");
                field.setTextSize(14);
                field.setTextColor(secondary);
                field.setSingleLine(true);
                pair.addView(field, new LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.WRAP_CONTENT));
                perspectiveFields[corner * 2 + axis] = field;
            }
            RelativeLayout.LayoutParams end = new RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            end.addRule(RelativeLayout.ALIGN_PARENT_END);
            end.addRule(RelativeLayout.CENTER_VERTICAL);
            row.addView(pair, end);
            column.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));
        }
    }

    /** "Top left X"... for the sliders and the diamonds. */
    String cornerLabel(int index) {
        return getContext().getString(CORNERS[index / 2]) + (index % 2 == 0 ? " X" : " Y");
    }

    /** Everything on the sheet that only a picture has: hidden for sound, which keeps its trims, speed, volume, mute and reverse. */
    private final java.util.List<View> pictureSettings = new java.util.ArrayList<>();

    private void collectPictureSettings() {
        View position = (View) findViewById(R.id.positionText).getParent(), volume = (View) findViewById(R.id.volumeText).getParent();
        View opacity = (View) findViewById(R.id.opacityText).getParent(), speed = (View) findViewById(R.id.speedText).getParent();
        View hue = (View) findViewById(R.id.hueText).getParent();
        pictureSettings.add((View) sectionDiamonds[SECTION_TRANSFORM].getParent());
        pictureSettings.add((View) sectionDiamonds[SECTION_COLOR].getParent());
        pictureSettings.add(group(position, volume));
        pictureSettings.add(group(opacity, speed));
        pictureSettings.add(group(hue, null));
        for (int id : new int[]{R.id.animationPacksButton, R.id.removeBackgroundCheckbox, R.id.tblendMotionBlurCheckbox}) {
            View section = findViewById(id);
            while (section != null && !(section instanceof com.vanvatcorporation.doubleclips.impl.SectionView))
                section = section.getParent() instanceof View ? (View) section.getParent() : null;
            if (section != null) pictureSettings.add(section);
        }
    }

    /** Puts the rows from {@code first} up to (not with) {@code end} into one box, so they can be hidden whatever each of them shows. */
    private View group(View first, @androidx.annotation.Nullable View end) {
        LinearLayout column = (LinearLayout) first.getParent();
        int at = column.indexOfChild(first), stop = end == null ? column.getChildCount() : column.indexOfChild(end);
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        for (int i = at; i < stop; i++) {
            View row = column.getChildAt(at);
            ViewGroup.LayoutParams size = row.getLayoutParams();
            column.removeViewAt(at);
            box.addView(row, size);
        }
        column.addView(box, at, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return box;
    }

    public void showPictureSettings(boolean show) {
        for (View v : pictureSettings) v.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /** What the handles on the preview do (box or perspective). A clip without a picture has neither. */
    public void showGizmoMode(com.vanvatcorporation.doubleclips.impl.GizmoMode mode, boolean hasPicture,
                              java.util.function.Consumer<com.vanvatcorporation.doubleclips.impl.GizmoMode> onMode) {
        android.widget.RadioGroup group = findViewById(R.id.gizmoModeGroup);
        View row = (View) group.getParent();
        row.setVisibility(hasPicture ? View.VISIBLE : View.GONE);
        findViewById(R.id.gizmoPivotHint).setVisibility(row.getVisibility());
        findViewById(R.id.perspectiveRows).setVisibility(row.getVisibility());
        final int[] ids = {R.id.gizmoModeBox, R.id.gizmoModePerspective};
        group.setOnCheckedChangeListener(null);
        group.check(ids[mode.ordinal()]);
        group.setOnCheckedChangeListener((g, checked) -> {
            for (int i = 0; i < ids.length; i++) if (ids[i] == checked) onMode.accept(com.vanvatcorporation.doubleclips.impl.GizmoMode.values()[i]);
        });
    }

    /** Shows the diamond of a section: filled = every property has a key at the playhead, half = some are animated. */
    public void setSectionKeyMode(int section, KeyMode mode, boolean enabled) {
        ImageView diamond = sectionDiamonds[section];
        if (diamond == null) return;
        diamond.setImageResource(mode == KeyMode.ON_KEY ? R.drawable.ic_key_on
                : (mode == KeyMode.ANIMATED ? R.drawable.ic_key_animated : R.drawable.ic_key_off));
        if (mode == KeyMode.OFF) {
            TypedArray a = getContext().obtainStyledAttributes(new int[]{android.R.attr.textColorSecondary});
            diamond.setImageTintList(a.getColorStateList(0));
            a.recycle();
        } else {
            diamond.setImageTintList(ColorStateList.valueOf(getContext().getColor(R.color.keyframe_active)));
        }
        diamond.setEnabled(enabled);
        diamond.setAlpha(enabled ? 1f : 0.3f);
    }


    public ClipEditSpecificAreaScreen(Context context) {
        super(context);
    }

    public ClipEditSpecificAreaScreen(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public ClipEditSpecificAreaScreen(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public ClipEditSpecificAreaScreen(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    @Override
    public void init()
    {
        super.init();

        totalDurationText = findViewById(R.id.totalDurationText);
        durationText = findViewById(R.id.durationCText);
        startTrimField = findViewById(R.id.startTrimContent);
        endTrimField = findViewById(R.id.endTrimContent);
        clipNameField = findViewById(R.id.clipNameField);
        keyframeScrollFrame = findViewById(R.id.keyframeScrollFrame);
        clearKeyframeButton = findViewById(R.id.clearKeyframeButton);
        positionXField = findViewById(R.id.positionXField);
        positionYField = findViewById(R.id.positionYField);
        rotationField = findViewById(R.id.rotationField);
        scaleXField = findViewById(R.id.scaleXField);
        scaleYField = findViewById(R.id.scaleYField);
        pivotXField = findViewById(R.id.pivotXField);
        pivotYField = findViewById(R.id.pivotYField);
        volumeField = findViewById(R.id.volumeField);
        opacitySeekbar = findViewById(R.id.opacitySeekbar);
        speedSeekbar = findViewById(R.id.speedSeekbar);
        hueField = findViewById(R.id.hueField);
        additionFFmpegCommandField = findViewById(R.id.additionFFmpegCommandField);
        saturationSeekbar = findViewById(R.id.saturationSeekbar);
        brightnessSeekbar = findViewById(R.id.brightnessSeekbar);
        temperatureSeekbar = findViewById(R.id.temperatureSeekbar);
        muteAudioCheckbox = findViewById(R.id.muteAudioCheckbox);
        lockMediaForTemplateCheckbox = findViewById(R.id.lockMediaForTemplateCheckbox);
        reverseCheckbox = findViewById(R.id.reverseCheckbox);
        reverseProcessingText = findViewById(R.id.reverseProcessingText);
        cropButton = new Button(getContext());
        cropButton.setText(R.string.crop_zoom_pan);
        cropButton.setAllCaps(false);
        trackingButton = new Button(getContext());
        trackingButton.setText(R.string.motion_tracking);
        trackingButton.setAllCaps(false);
        android.view.ViewParent cropParent = reverseProcessingText.getParent();
        if (cropParent instanceof ViewGroup) {
            ViewGroup col = (ViewGroup) cropParent;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            int m = (int) (16 * getResources().getDisplayMetrics().density);
            lp.setMargins(m, 0, m, m / 2);
            col.addView(cropButton, col.indexOfChild(reverseProcessingText) + 1, col instanceof LinearLayout ? lp : null);
            col.addView(trackingButton, col.indexOfChild(cropButton) + 1, col instanceof LinearLayout ? new LinearLayout.LayoutParams(lp) : null);
        }
        removeBackgroundCheckbox = findViewById(R.id.removeBackgroundCheckbox);
        removeBackgroundProgress = findViewById(R.id.removeBackgroundProgress);
        removeBackgroundEdgeBox = findViewById(R.id.removeBackgroundEdgeBox);
        removeBackgroundFeatherSeek = findViewById(R.id.removeBackgroundFeatherSeek);
        removeBackgroundShiftSeek = findViewById(R.id.removeBackgroundShiftSeek);
        removeBackgroundSharpnessSeek = findViewById(R.id.removeBackgroundSharpnessSeek);
        removeBackgroundBrushButton = findViewById(R.id.removeBackgroundBrushButton);

        inAnimationTypeSpinner = findViewById(R.id.inAnimationTypeContent);
        inAnimationDurationField = findViewById(R.id.inAnimationDurationContent);

        outAnimationTypeSpinner = findViewById(R.id.outAnimationTypeContent);
        outAnimationDurationField = findViewById(R.id.outAnimationDurationContent);

        // Choices come from the animation registry (none + installed animations of that direction)
        inAnimationPicker = new AnimationPicker(getContext(), inAnimationTypeSpinner, inAnimationDurationField, ClipAnimation.Direction.IN);
        outAnimationPicker = new AnimationPicker(getContext(), outAnimationTypeSpinner, outAnimationDurationField, ClipAnimation.Direction.OUT);
        animationPacksButton = findViewById(R.id.animationPacksButton);

        clipEffectSection = findViewById(R.id.clipEffectSection);
        clipEffectPicker = new ClipEffectPicker(getContext(), clipEffectSection);

        opacitySeekbar.setDecimalScale(2);
        speedSeekbar.setDecimalScale(2);
        saturationSeekbar.setDecimalScale(2);
        brightnessSeekbar.setDecimalScale(2);
        temperatureSeekbar.setDecimalScale(2);


        findViewById(R.id.opacityResetButton).setOnClickListener(v -> reset(java.util.Collections.singletonList(EditingActivity.VideoProperties.ValueType.Opacity)));
        findViewById(R.id.speedResetButton).setOnClickListener(v -> reset(java.util.Collections.singletonList(EditingActivity.VideoProperties.ValueType.Speed)));
        findViewById(R.id.saturationResetButton).setOnClickListener(v -> reset(java.util.Collections.singletonList(EditingActivity.VideoProperties.ValueType.Saturation)));
        findViewById(R.id.brightnessResetButton).setOnClickListener(v -> reset(java.util.Collections.singletonList(EditingActivity.VideoProperties.ValueType.Brightness)));
        findViewById(R.id.temperatureResetButton).setOnClickListener(v -> reset(java.util.Collections.singletonList(EditingActivity.VideoProperties.ValueType.Temperature)));



        easingPicker = findViewById(R.id.easingContent);

        importKeyframesButton = findViewById(R.id.importKeyframesButton);
        exportKeyframesButton = findViewById(R.id.exportKeyframesButton);





        buildPerspectiveRows();
        installKeyDiamonds();
        insertSectionHeader(SECTION_TRANSFORM, R.string.section_transform, findViewById(R.id.positionText));
        insertSectionHeader(SECTION_COLOR, R.string.section_color_effects, findViewById(R.id.opacityText));
        insertSectionHeader(SECTION_PERSPECTIVE, R.string.perspective, ((ViewGroup) ((ViewGroup) findViewById(R.id.perspectiveRows)).getChildAt(0)).getChildAt(0));
        modeController = new PropertyModeController(this);
        collectPictureSettings();

        // Clear focus after edit
        onClose.add(() -> {
            clipNameField.clearFocus();
            startTrimField.clearFocus();
            endTrimField.clearFocus();
            positionXField.clearFocus();
            positionYField.clearFocus();
            rotationField.clearFocus();
            scaleXField.clearFocus();
            scaleYField.clearFocus();
            if (pivotXField != null) pivotXField.clearFocus();
            if (pivotYField != null) pivotYField.clearFocus();
            for (EditText field : perspectiveFields) field.clearFocus();
            hueField.clearFocus();
            volumeField.clearFocus();
            additionFFmpegCommandField.clearFocus();
            inAnimationDurationField.clearFocus();
            outAnimationDurationField.clearFocus();
        });
    }

    private Drawable getThumb(int progress) {
        View thumbView = LayoutInflater.from(getContext()).inflate(R.layout.seekbar_tv, null, false);
        ((TextView) thumbView.findViewById(R.id.tvProgress)).setText(progress + "");
        thumbView.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        Bitmap bitmap = Bitmap.createBitmap(thumbView.getMeasuredWidth(), thumbView.getMeasuredHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        thumbView.layout(0, 0, thumbView.getMeasuredWidth(), thumbView.getMeasuredHeight());
        thumbView.draw(canvas);
        return new BitmapDrawable(getResources(), bitmap);
    }

    // ---- keyframe diamonds ---------------------------------------------------------------

    public void setKeyDiamondListener(KeyDiamondListener listener) {
        keyDiamondListener = listener;
    }

    /**
     * Puts one diamond beside every property (hollow = not animated, half = animated but no keyframe of it at the
     * playhead, filled = a keyframe of it is at the playhead). Added in code so the layout stays as it is: after the
     * field of a "X / Y" pair, or at the end of a row whose value or reset button sits at the row's end.
     */
    private void installKeyDiamonds() {
        insertKeyDiamond(EditingActivity.VideoProperties.ValueType.PosX, positionXField);
        insertKeyDiamond(EditingActivity.VideoProperties.ValueType.PosY, positionYField);
        insertKeyDiamond(EditingActivity.VideoProperties.ValueType.Rot, rotationField);
        insertKeyDiamond(EditingActivity.VideoProperties.ValueType.ScaleX, scaleXField);
        insertKeyDiamond(EditingActivity.VideoProperties.ValueType.ScaleY, scaleYField);
        insertKeyDiamond(EditingActivity.VideoProperties.ValueType.PivotX, pivotXField);
        insertKeyDiamond(EditingActivity.VideoProperties.ValueType.PivotY, pivotYField);
        for (int i = 0; i < perspectiveFields.length; i++) insertKeyDiamond(EditingActivity.VideoProperties.ValueType.PERSPECTIVE[i], perspectiveFields[i]);
        insertKeyDiamond(EditingActivity.VideoProperties.ValueType.Volume, volumeField);
        insertKeyDiamond(EditingActivity.VideoProperties.ValueType.Hue, hueField);
        insertKeyDiamond(EditingActivity.VideoProperties.ValueType.Opacity, findViewById(R.id.opacityResetButton));
        insertKeyDiamond(EditingActivity.VideoProperties.ValueType.Speed, findViewById(R.id.speedResetButton));
        insertKeyDiamond(EditingActivity.VideoProperties.ValueType.Saturation, findViewById(R.id.saturationResetButton));
        insertKeyDiamond(EditingActivity.VideoProperties.ValueType.Brightness, findViewById(R.id.brightnessResetButton));
        insertKeyDiamond(EditingActivity.VideoProperties.ValueType.Temperature, findViewById(R.id.temperatureResetButton));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void insertKeyDiamond(EditingActivity.VideoProperties.ValueType type, View anchor) {
        if (anchor == null || !(anchor.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) anchor.getParent();

        ImageView diamond = new ImageView(getContext());
        diamond.setId(View.generateViewId());
        diamond.setScaleType(ImageView.ScaleType.FIT_CENTER);
        diamond.setPadding(dp(5), dp(5), dp(5), dp(5));
        diamond.setContentDescription(I18n.f("Keyframe %s", I18n.t(type.displayName())));
        diamond.setOnClickListener(v -> {
            if (keyDiamondListener != null) keyDiamondListener.onKeyDiamond(type);
        });

        int size = dp(28); // two of them sit in each X / Y row, so keep them compact
        if (parent instanceof LinearLayout) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.gravity = android.view.Gravity.CENTER_VERTICAL;
            parent.addView(diamond, parent.indexOfChild(anchor) + 1, lp);
        } else if (parent instanceof RelativeLayout) {
            // The anchor was pinned to the end of the row: it now sits next to the diamond, which takes the end.
            RelativeLayout.LayoutParams anchorParams = (RelativeLayout.LayoutParams) anchor.getLayoutParams();
            anchorParams.removeRule(RelativeLayout.ALIGN_PARENT_END);
            anchorParams.removeRule(RelativeLayout.ALIGN_PARENT_RIGHT);
            anchorParams.addRule(RelativeLayout.START_OF, diamond.getId());
            anchor.setLayoutParams(anchorParams);

            RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(size, size);
            lp.addRule(RelativeLayout.ALIGN_PARENT_END);
            lp.addRule(RelativeLayout.CENTER_VERTICAL);
            parent.addView(diamond, lp);
        } else {
            return;
        }
        keyDiamonds.put(type, diamond);
        setKeyMode(type, KeyMode.OFF, true);
    }

    /** The diamond of one property (it moves between the text box and the slider with the Simple / Advanced switch), or null. */
    View keyDiamond(EditingActivity.VideoProperties.ValueType type) { return keyDiamonds.get(type); }

    /** Shows the diamond of one property; {@code enabled} is false while the playhead is outside the clip. */
    public void setKeyMode(EditingActivity.VideoProperties.ValueType type, KeyMode mode, boolean enabled) {
        ImageView diamond = keyDiamonds.get(type);
        if (diamond == null) return;
        int icon = mode == KeyMode.ON_KEY ? R.drawable.ic_key_on
                : (mode == KeyMode.ANIMATED ? R.drawable.ic_key_animated : R.drawable.ic_key_off);
        diamond.setImageResource(icon);
        if (mode == KeyMode.OFF) {
            TypedArray a = getContext().obtainStyledAttributes(new int[]{android.R.attr.textColorSecondary});
            ColorStateList off = a.getColorStateList(0);
            a.recycle();
            diamond.setImageTintList(off);
        } else {
            diamond.setImageTintList(ColorStateList.valueOf(getContext().getColor(R.color.keyframe_active)));
        }
        diamond.setEnabled(enabled);
        diamond.setAlpha(enabled ? 1f : 0.3f);
    }

    public void createKeyframeElement(EditingActivity.Clip clip, EditingActivity.Keyframe keyframe, Runnable onClickKeyframe, Runnable onLongClickKeyframe)
    {
        LinearLayout layout = new LinearLayout(getContext());
        layout.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView text = new TextView(getContext());
        text.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        text.setText(I18n.f("Keyframe | %.2fs | %s", keyframe.getLocalTime(), keyframe.channelSummary()));
        text.setOnClickListener(v -> {
            text.setBackgroundColor(getResources().getColor(R.color.colorHighlightedButton, null));
            onClickKeyframe.run();
        });
        text.setOnLongClickListener(v -> {
            onLongClickKeyframe.run();

            keyframeScrollFrame.removeView(layout);
            return true;
        });

        layout.addView(text);

        keyframeScrollFrame.addView(layout);
    }

}
