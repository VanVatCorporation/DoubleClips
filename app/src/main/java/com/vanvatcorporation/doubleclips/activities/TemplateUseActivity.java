package com.vanvatcorporation.doubleclips.activities;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.slider.RangeSlider;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.TemplateContent;
import com.vanvatcorporation.doubleclips.TemplateContentClips;
import com.vanvatcorporation.doubleclips.TemplateRenderer;
import com.vanvatcorporation.doubleclips.TemplateSlotModel;
import com.vanvatcorporation.doubleclips.TemplateTimelineInfo;
import com.vanvatcorporation.doubleclips.TemplateTimelineLoader;
import com.vanvatcorporation.doubleclips.activities.export.VideoPropertiesExportSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen;
import com.vanvatcorporation.doubleclips.helper.ParserHelper;
import com.vanvatcorporation.doubleclips.helper.TemplateApi;
import com.vanvatcorporation.doubleclips.impl.AppCompatActivityImpl;
import com.vanvatcorporation.doubleclips.manager.LoggingManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Use template" for a template with a timeline, rendered by the OpenGL engine (the Rabbit; see TemplateEnginePicker).
 * <p>
 * The screen shows one TILE per replaceable clip of the template, in two stages when the template has groups: GROUPS (one tile
 * per group of clips that share one source + one per loose clip: one pick fills every member) and CLIPS (one tile per clip; a
 * clip picked on its own is detached from its group). The rules live in {@link TemplateSlotModel}. Render builds a temporary
 * project from the template and the picks ({@link TemplateRenderer}) and opens the export screen on it.
 */
public class TemplateUseActivity extends AppCompatActivityImpl {

    static final int[] GROUP_COLORS = {0xFFFF7043, 0xFF42A5F5, 0xFF66BB6A, 0xFFFFCA28, 0xFFAB47BC, 0xFF26C6DA, 0xFFEC407A, 0xFF8D6E63};
    private static final String PICKS_FOLDER = "TemplatePicks";

    private TemplateAreaScreen.TemplateData data;
    private TemplateSlotModel model = new TemplateSlotModel();
    /** The template's texts and sounds, listed under the tiles. */
    private TemplateContent content = new TemplateContent();
    private int pendingSound = -1;
    private EditingActivity.VideoSettings settings;
    private boolean groupStage = true;
    private boolean busy;
    private boolean loaded;
    private int pendingEntry = -1;
    private TemplateRenderer.Prepared prepared;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, Bitmap> thumbs = new HashMap<>();
    private float d;

    private RecyclerView grid;
    private TileAdapter adapter;
    private TextView hintText, logText;
    private Button renderButton, editButton, groupsTab, clipsTab;
    private LinearLayout tabs;
    private RelativeLayout modifyZone;
    private VideoPropertiesExportSpecificAreaScreen settingsScreen;

    private final ActivityResultLauncher<Intent> pickLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) return;
                List<Uri> uris = new ArrayList<>();
                if (result.getData().getClipData() != null) {
                    for (int i = 0; i < result.getData().getClipData().getItemCount(); i++) uris.add(result.getData().getClipData().getItemAt(i).getUri());
                } else if (result.getData().getData() != null) {
                    uris.add(result.getData().getData());
                }
                importPicks(uris, pendingEntry);
            });

    private final ActivityResultLauncher<Intent> soundLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) return;
                importSound(result.getData().getData(), pendingSound);
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        d = getResources().getDisplayMetrics().density;
        data = (TemplateAreaScreen.TemplateData) createrBundle.getSerializable("TemplateData");
        settings = new EditingActivity.VideoSettings(1366, 768, 30, 30, 30,
                EditingActivity.VideoSettings.FfmpegPreset.ULTRAFAST, EditingActivity.VideoSettings.FfmpegTune.ZEROLATENCY);
        settings.setRenderEngine("opengl");                         // the Rabbit

        buildUi();
        io.execute(() -> TemplateRenderer.sweepOld(getApplicationContext()));
        loadTemplate();
    }

    // ---- UI ----------------------------------------------------------------------------------------

    private int dp(float v) {
        return Math.round(v * d);
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        root.addView(main, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // top bar
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.baseline_keyboard_return_24);
        back.setBackground(null);
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(dp(50), dp(50)));
        ImageButton settingsButton = new ImageButton(this);
        settingsButton.setImageResource(R.drawable.baseline_display_settings_24);
        settingsButton.setBackground(null);
        settingsButton.setOnClickListener(v -> settingsScreen.open());
        top.addView(settingsButton, new LinearLayout.LayoutParams(dp(50), dp(50)));
        TextView title = new TextView(this);
        title.setText(data.getTemplateTitle());
        title.setTextSize(16);
        title.setTypeface(null, Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        renderButton = new Button(this);
        renderButton.setText(R.string.template_use_render);
        renderButton.setEnabled(false);
        renderButton.setOnClickListener(v -> render(false));
        // "Edit": the filled template becomes a project of the person's own (only when the author allows it)
        editButton = new Button(this);
        editButton.setText(R.string.template_use_edit);
        editButton.setEnabled(false);
        editButton.setOnClickListener(v -> render(true));
        editButton.setVisibility(data.isEditable() ? View.VISIBLE : View.GONE);
        top.addView(editButton);
        top.addView(renderButton);
        main.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        // stage tabs (only for a template with groups)
        tabs = new LinearLayout(this);
        tabs.setPadding(dp(8), 0, dp(8), 0);
        groupsTab = tabButton(R.string.template_use_groups, true);
        clipsTab = tabButton(R.string.template_use_clips, false);
        tabs.addView(groupsTab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabs.addView(clipsTab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabs.setVisibility(View.GONE);
        main.addView(tabs);

        hintText = new TextView(this);
        hintText.setText(R.string.template_use_loading);
        hintText.setTextSize(12);
        hintText.setAlpha(0.8f);
        hintText.setPadding(dp(12), dp(6), dp(12), dp(6));
        main.addView(hintText);

        grid = new RecyclerView(this);
        GridLayoutManager columns = new GridLayoutManager(this, 3);
        columns.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override public int getSpanSize(int position) { return adapter.getItemViewType(position) == TileAdapter.TILE ? 1 : 3; }
        });
        grid.setLayoutManager(columns);
        grid.setPadding(dp(6), 0, dp(6), 0);
        adapter = new TileAdapter();
        grid.setAdapter(adapter);
        main.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        ScrollView logScroll = new ScrollView(this);
        logText = new TextView(this);
        logText.setTextSize(11);
        logText.setPadding(dp(10), dp(4), dp(10), dp(4));
        logScroll.addView(logText);
        main.addView(logScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(80)));

        // the export-settings panel (the same one the other export screens use), over everything
        modifyZone = new RelativeLayout(this);
        root.addView(modifyZone, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setupSettingsScreen();
        setContentView(root);
    }

    private Button tabButton(int text, boolean selected) {
        Button b = new Button(this);
        b.setText(text);
        b.setAlpha(selected ? 1f : 0.5f);
        b.setOnClickListener(v -> setStage(v == groupsTab));
        return b;
    }

    private void setStage(boolean groups) {
        groupStage = groups;
        groupsTab.setAlpha(groups ? 1f : 0.5f);
        clipsTab.setAlpha(groups ? 0.5f : 1f);
        adapter.notifyDataSetChanged();
    }

    private void setupSettingsScreen() {
        settingsScreen = (VideoPropertiesExportSpecificAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_export_specific_video_properties, null);
        modifyZone.addView(settingsScreen);
        settingsScreen.onClose.add(() -> {
            settings.videoWidth = ParserHelper.TryParse(settingsScreen.resolutionXField.getText().toString(), settings.videoWidth);
            settings.videoHeight = ParserHelper.TryParse(settingsScreen.resolutionYField.getText().toString(), settings.videoHeight);
            settings.frameRate = ParserHelper.TryParse(settingsScreen.frameRateText.getText().toString(), settings.frameRate);
            settings.crf = ParserHelper.TryParse(settingsScreen.crfText.getText().toString(), settings.crf);
            settings.bitrate = ParserHelper.TryParse(settingsScreen.bitrateText.getText().toString(), settings.bitrate);
            settings.clipCap = ParserHelper.TryParse(settingsScreen.clipCapText.getText().toString(), settings.clipCap);
            settings.preset = settingsScreen.presetSpinner.getSelectedItem().toString();
            settings.tune = settingsScreen.tuneSpinner.getSelectedItem().toString();
            settings.useHardwareAccel = settingsScreen.hardwareAccelCheckbox.isChecked();
        });
        settingsScreen.onOpen.add(() -> {
            settingsScreen.resolutionXField.setText(String.valueOf(settings.getVideoWidth()));
            settingsScreen.resolutionYField.setText(String.valueOf(settings.getVideoHeight()));
            settingsScreen.frameRateText.setText(String.valueOf(settings.getFrameRate()));
            settingsScreen.crfText.setText(String.valueOf(settings.getCRF()));
            settingsScreen.bitrateText.setText(String.valueOf(settings.getBitrate()));
            settingsScreen.clipCapText.setText(String.valueOf(settings.getClipCap()));
            settingsScreen.presetSpinner.setSelection(settingsScreen.presetAdapter.getPosition(settings.preset));
            settingsScreen.tuneSpinner.setSelection(settingsScreen.tuneAdapter.getPosition(settings.tune));
            settingsScreen.hardwareAccelCheckbox.setChecked(settings.isUseHardwareAccel());
            settingsScreen.updateHardwareAccelState(settings.isUseHardwareAccel());
        });
    }

    // ---- loading the template ----------------------------------------------------------------------

    private void loadTemplate() {
        final android.content.Context app = getApplicationContext();
        io.execute(() -> {
            try {
                TemplateTimelineInfo info = TemplateTimelineLoader.load(app, data);
                ui.post(() -> onLoaded(info));
            } catch (java.io.IOException | RuntimeException e) {
                ui.post(() -> hintText.setText(getString(R.string.template_use_load_failed, String.valueOf(e.getMessage()))));
            }
        });
    }

    private void onLoaded(TemplateTimelineInfo info) {
        if (isFinishing() || isDestroyed()) return;
        List<TemplateSlotModel.Slot> slots = new ArrayList<>();
        for (TemplateTimelineInfo.Slot s : info.slots) {
            String group = s.clip == null ? null : s.clip.templateGroup;
            double sourceTrim = s.clip == null ? 0 : s.clip.startClipTrim;
            slots.add(new TemplateSlotModel.Slot(s.number, s.duration, s.sourceLength(), s.isImage, group, sourceTrim));
        }
        model = new TemplateSlotModel(slots);
        content = TemplateContentClips.read(info.timeline);
        if (info.canvas != null) {                                   // the canvas the template was made for
            settings.videoWidth = info.canvas.videoWidth;
            settings.videoHeight = info.canvas.videoHeight;
            if (info.canvas.frameRate > 0) settings.frameRate = info.canvas.frameRate;
            if (info.canvas.isStretchToFull != null) settings.isStretchToFull = info.canvas.isStretchToFull;
        }
        groupStage = model.hasGroups();
        tabs.setVisibility(model.hasGroups() ? View.VISIBLE : View.GONE);
        setStage(groupStage);
        hintText.setText(model.hasGroups() ? R.string.template_use_hint_groups : R.string.template_use_hint);
        loaded = true;
        refreshRenderButton();
    }

    private void refreshRenderButton() {
        renderButton.setEnabled(loaded && !busy && model.allFilled());
        editButton.setEnabled(loaded && !busy && model.allFilled());
    }

    // ---- picking media -----------------------------------------------------------------------------

    private void pickFor(int entryIndex) {
        if (busy) return;
        pendingEntry = entryIndex;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        pickLauncher.launch(intent);
    }

    /** Copies the picked files into the app, probes them and fills the tiles from the one that was tapped on (one file per tile). */
    private void importPicks(List<Uri> uris, int firstEntry) {
        if (uris.isEmpty() || firstEntry < 0) return;
        busy = true;
        refreshRenderButton();
        io.execute(() -> {
            List<TemplateSlotModel.Picked> picked = new ArrayList<>();
            int failed = 0;
            for (Uri uri : uris) {
                TemplateSlotModel.Picked p = importOne(uri);
                if (p == null) failed++; else picked.add(p);
            }
            final int failedCount = failed;
            ui.post(() -> {
                busy = false;
                List<TemplateSlotModel.Entry> entries = model.entries(groupStage);
                for (int k = 0; k < picked.size() && firstEntry + k < entries.size(); k++) {
                    model.fillEntry(entries.get(firstEntry + k), picked.get(k), groupStage);
                }
                adapter.notifyDataSetChanged();
                refreshRenderButton();
                if (failedCount > 0) LoggingManager.LogToToast(this, getString(R.string.template_use_pick_failed));
                askShortChoices();
            });
        });
    }

    private TemplateSlotModel.Picked importOne(Uri uri) {
        try {
            String mime = getContentResolver().getType(uri);
            boolean video = mime != null && mime.startsWith("video/");
            boolean image = mime != null && mime.startsWith("image/");
            if (!video && !image) return null;
            String display = displayName(uri);
            String ext = TemplateRendererExt.extensionOf(display, video ? "mp4" : "jpg");
            File dir = new File(getCacheDir(), PICKS_FOLDER);
            dir.mkdirs();
            File copy = new File(dir, "pick-" + UUID.randomUUID() + "." + ext);
            try (InputStream in = getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(copy)) {
                if (in == null) return null;
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            double seconds = 0;
            Bitmap thumb;
            if (video) {
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                try {
                    r.setDataSource(copy.getAbsolutePath());
                    String dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    seconds = dur == null ? 0 : Long.parseLong(dur.trim()) / 1000.0;
                    Bitmap frame = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    thumb = frame == null ? null : Bitmap.createScaledBitmap(frame, 240, Math.max(1, 240 * frame.getHeight() / Math.max(1, frame.getWidth())), true);
                } finally {
                    try { r.release(); } catch (RuntimeException ignored) { }
                }
            } else {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(copy.getAbsolutePath(), bounds);
                if (bounds.outWidth <= 0) return null;
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = Math.max(1, bounds.outWidth / 240);
                thumb = BitmapFactory.decodeFile(copy.getAbsolutePath(), o);
            }
            if (video && seconds <= 0) return null;
            if (thumb != null) synchronized (thumbs) { thumbs.put(copy.getAbsolutePath(), thumb); }
            return new TemplateSlotModel.Picked(video ? TemplateSlotModel.Kind.VIDEO : TemplateSlotModel.Kind.IMAGE,
                    copy.getAbsolutePath(), display, getString(video ? R.string.template_use_video : R.string.template_use_photo), seconds);
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }

    // ---- texts and sounds --------------------------------------------------------------------------

    private void openText(int index) {
        if (busy) return;
        TemplateContentDialogs.editText(this, content.texts.get(index), () -> adapter.notifyDataSetChanged());
    }

    private void openSound(int index) {
        if (busy) return;
        TemplateContent.Sound sound = content.sounds.get(index);
        String base = data.getResolvedContentLink();
        TemplateContentDialogs.editSound(this, sound, base.isEmpty() ? "" : base + Uri.encode(sound.original), () -> {
            pendingSound = index;
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("audio/*");
            soundLauncher.launch(intent);
        }, this::askShortSounds);
    }

    private void askShortSounds() {
        TemplateContentDialogs.askShort(this, content.sounds, 0, () -> adapter.notifyDataSetChanged());
    }

    /** Copies the picked sound into the app, then opens it so the part that plays can be chosen. */
    private void importSound(Uri uri, int index) {
        if (index < 0 || index >= content.sounds.size()) return;
        busy = true;
        refreshRenderButton();
        io.execute(() -> {
            String display = displayName(uri);
            File dir = new File(getCacheDir(), PICKS_FOLDER);
            dir.mkdirs();
            File copy = new File(dir, "sound-" + UUID.randomUUID() + "." + TemplateRendererExt.extensionOf(display, "m4a"));
            double seconds = 0;
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try (InputStream in = getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(copy)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while (in != null && (n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.flush();
                r.setDataSource(copy.getAbsolutePath());
                String duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                boolean sound = "yes".equals(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
                if (sound && duration != null) seconds = Long.parseLong(duration.trim()) / 1000.0;
            } catch (java.io.IOException | RuntimeException e) {
                seconds = 0;
            } finally {
                try { r.release(); } catch (java.io.IOException | RuntimeException ignored) { }
            }
            final double length = seconds;
            ui.post(() -> {
                busy = false;
                refreshRenderButton();
                if (isFinishing() || isDestroyed()) return;
                if (length < TemplateContent.MIN_PIECE) {
                    copy.delete();
                    LoggingManager.LogToToast(this, getString(R.string.template_sound_pick_failed));
                    return;
                }
                content.sounds.get(index).replace(copy.getAbsolutePath(), display, length);
                adapter.notifyDataSetChanged();
                openSound(index);
            });
        });
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) {
        }
        return "media";
    }

    // ---- trim ----------------------------------------------------------------------------------------

    private void showTrim(int slotIndex) {
        final TemplateSlotModel.Slot s = model.slots.get(slotIndex);
        if (s.kind != TemplateSlotModel.Kind.VIDEO) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(4));
        final TextView label = new TextView(this);
        label.setTextSize(14);
        box.addView(label);
        final RangeSlider slider = new RangeSlider(this);
        float total = (float) Math.max(0.1, s.mediaDuration);
        slider.setValueFrom(0f);
        slider.setValueTo(total);
        slider.setMinSeparationValue(0.05f);
        slider.setValues((float) s.startTrim, (float) Math.min(total, Math.max(s.endTrim, s.startTrim + 0.05)));
        slider.addOnChangeListener((sl, value, fromUser) -> {
            List<Float> v = sl.getValues();
            label.setText(String.format(Locale.US, "%.2f s - %.2f s  (%.2f s)", v.get(0), v.get(1), v.get(1) - v.get(0)));
        });
        List<Float> v0 = slider.getValues();
        label.setText(String.format(Locale.US, "%.2f s - %.2f s  (%.2f s)", v0.get(0), v0.get(1), v0.get(1) - v0.get(0)));
        box.addView(slider);
        TextView hint = new TextView(this);
        hint.setTextSize(12);
        hint.setAlpha(0.7f);
        hint.setText(getString(R.string.template_use_trim_hint, String.format(Locale.US, "%.1f", s.sourceLength)));
        box.addView(hint);
        new AlertDialog.Builder(this).setTitle(R.string.template_use_trim).setView(box)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    List<Float> v = slider.getValues();
                    model.setTrim(slotIndex, v.get(0), v.get(1));
                    adapter.notifyDataSetChanged();
                    askShortChoices();
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    // ---- render ----------------------------------------------------------------------------------------

    /**
     * A video shorter than the template's clip: ask once what to do (repeat it / hold its last picture / slow it down / don't use it).
     * "Do the same for the other short clips" answers the rest without asking again.
     */
    private void askShortChoices() {
        askShortChoices(new ArrayList<>(model.shortWithoutChoice()), 0, null);
    }

    private void askShortChoices(List<Integer> todo, int at, TemplateSlotModel.ShortFix rest) {
        // skip what an earlier answer already settled; answer the rest straight away when the person said "same for all"
        while (at < todo.size()) {
            TemplateSlotModel.Slot s = model.slots.get(todo.get(at));
            if (!s.needsShortChoice()) { at++; continue; }
            if (rest != null) { s.shortFix = rest; at++; continue; }
            break;
        }
        if (at >= todo.size()) { adapter.notifyDataSetChanged(); return; }

        final int index = todo.get(at);
        final int next = at + 1;
        final TemplateSlotModel.Slot slot = model.slots.get(index);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        TextView message = new TextView(this);
        message.setText(getString(R.string.template_short_message, slot.usedLength(), slot.sourceLength));
        box.addView(message);
        final android.widget.CheckBox same = new android.widget.CheckBox(this);
        same.setText(R.string.template_short_same);
        box.addView(same);
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(getString(R.string.template_short_title, slot.number))
                .setView(box).setCancelable(false).create();
        int[] labels = {R.string.template_short_loop, R.string.template_short_freeze, R.string.template_short_stretch, R.string.template_short_cancel};
        TemplateSlotModel.ShortFix[] fixes = {TemplateSlotModel.ShortFix.LOOP, TemplateSlotModel.ShortFix.FREEZE, TemplateSlotModel.ShortFix.STRETCH, null};
        for (int k = 0; k < labels.length; k++) {
            final TemplateSlotModel.ShortFix fix = fixes[k];
            Button b = new Button(this);
            b.setText(labels[k]);
            b.setOnClickListener(v -> {
                dialog.dismiss();
                if (fix == null) {                                   // "Don't use it": the clip is empty again
                    model.clear(index);
                    refreshRenderButton();
                    askShortChoices(todo, next, rest);
                } else {
                    slot.shortFix = fix;
                    askShortChoices(todo, next, same.isChecked() ? fix : rest);
                }
            });
            box.addView(b);
        }
        dialog.show();
    }

    private void render(boolean asProject) {
        if (busy || !loaded) return;
        if (!model.allFilled()) {
            LoggingManager.LogToToast(this, getString(R.string.template_use_fill_all));
            return;
        }
        busy = true;
        refreshRenderButton();
        logText.setText("");
        final android.content.Context app = getApplicationContext();
        io.execute(() -> {
            try {
                TemplateRenderer.Log log = line -> ui.post(() -> logText.append(line + "\n"));
                if (asProject) {
                    TemplateRenderer.Prepared p = TemplateRenderer.prepareAsProject(app, data, model.slots, content, settings, log);
                    ui.post(() -> openInEditor(p));
                } else {
                    TemplateRenderer.Prepared p = TemplateRenderer.prepare(app, data, model.slots, content, settings, log);
                    ui.post(() -> launchExport(p));
                }
            } catch (TemplateRenderer.RenderError e) {
                ui.post(() -> {
                    busy = false;
                    logText.append(e.getMessage() + "\n");
                    refreshRenderButton();
                    new AlertDialog.Builder(this).setTitle(R.string.template_use_render_failed).setMessage(e.getMessage())
                            .setPositiveButton(android.R.string.ok, null).show();
                });
            }
        });
    }

    /** "Edit": the template is now a project of the person's own; the editor opens on it. */
    private void openInEditor(TemplateRenderer.Prepared p) {
        busy = false;
        refreshRenderButton();
        TemplateApi.postUse(this, data.getTemplateId());   // using the template to edit it counts as using it
        com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen.enterEditing(this, p.project);
        finish();
    }

    private void launchExport(TemplateRenderer.Prepared p) {
        busy = false;
        refreshRenderButton();
        if (isFinishing() || isDestroyed()) {
            TemplateRenderer.cleanup(p.directory);
            return;
        }
        if (prepared != null) TemplateRenderer.cleanup(prepared.directory);    // an earlier try
        prepared = p;
        // The server counts a use per launch (it ignores an exact double-fire): the export screen has no way to say it succeeded.
        TemplateApi.postUse(this, data.getTemplateId());
        Intent intent = new Intent(this, ExportActivity.class);
        intent.putExtra("ProjectProperties", p.project);
        intent.putExtra("ProjectSettings", p.settings);
        intent.putExtra("ProjectTimeline", p.timeline);
        startActivity(intent);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdown();
        if (prepared != null) TemplateRenderer.cleanup(prepared.directory);
        File picks = new File(getCacheDir(), PICKS_FOLDER);
        File[] kids = picks.listFiles();
        if (kids != null) for (File f : kids) f.delete();
        synchronized (thumbs) { thumbs.clear(); }
    }

    // ---- tiles --------------------------------------------------------------------------------------------

    /** The tiles, and under them a row for each text and sound that can be changed. */
    private final class TileAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        static final int TILE = 0, HEADER = 1, ROW = 2;

        private int tiles() { return model.entries(groupStage).size(); }

        /** {header string, -1}, {0, text index} or {1, sound index} of the rows after the tiles. */
        private int[] rowAt(int position) {
            int at = position - tiles();
            if (!content.texts.isEmpty()) {
                if (at == 0) return new int[]{R.string.template_content_texts, -1};
                if (--at < content.texts.size()) return new int[]{0, at};
                at -= content.texts.size();
            }
            return at == 0 ? new int[]{R.string.template_content_sounds, -1} : new int[]{1, at - 1};
        }

        @Override
        public int getItemViewType(int position) {
            if (position < tiles()) return TILE;
            return rowAt(position)[1] < 0 ? HEADER : ROW;
        }

        @NonNull @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == TILE) return new TileHolder(new TileView(TemplateUseActivity.this));
            TextView view = viewType == HEADER ? new TextView(TemplateUseActivity.this) : new ContentRow(TemplateUseActivity.this);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(4), dp(viewType == HEADER ? 14 : 3), dp(4), dp(3));
            view.setLayoutParams(lp);
            if (viewType == HEADER) view.setTypeface(null, Typeface.BOLD);
            return new RecyclerView.ViewHolder(view) { };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            if (holder instanceof TileHolder) {
                List<TemplateSlotModel.Entry> entries = model.entries(groupStage);
                if (position < entries.size()) ((TileHolder) holder).tile.bind(entries.get(position), position);
                return;
            }
            int[] row = rowAt(position);
            if (row[1] < 0) ((TextView) holder.itemView).setText(row[0]);
            else if (row[0] == 0) ((ContentRow) holder.itemView).bindText(row[1]);
            else ((ContentRow) holder.itemView).bindSound(row[1]);
        }

        @Override
        public int getItemCount() {
            if (!loaded) return 0;
            return tiles() + (content.texts.isEmpty() ? 0 : content.texts.size() + 1) + (content.sounds.isEmpty() ? 0 : content.sounds.size() + 1);
        }
    }

    /** One text or sound: what it is now, and when it is on. Tap to change it. */
    private final class ContentRow extends androidx.appcompat.widget.AppCompatTextView {
        ContentRow(android.content.Context context) {
            super(context);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(10));
            bg.setColor(0xFF262626);
            setBackground(bg);
            setTextColor(Color.WHITE);
            setTextSize(14);
            setMaxLines(3);
            setEllipsize(android.text.TextUtils.TruncateAt.END);
            setPadding(dp(12), dp(10), dp(12), dp(10));
        }

        private void show(int number, String what, String when, boolean changed) {
            android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(number + "   " + what + "\n");
            int from = b.length();
            b.append(when);
            b.setSpan(new android.text.style.RelativeSizeSpan(0.8f), from, b.length(), 0);
            b.setSpan(new android.text.style.ForegroundColorSpan(changed ? 0xFF64B5F6 : 0xFFAAAAAA), from, b.length(), 0);
            setText(b);
        }

        void bindText(int index) {
            TemplateContent.Text t = content.texts.get(index);
            String words = t.isRemoved() ? getString(R.string.template_text_removed) : t.text.trim().replace('\n', ' ');
            show(t.number, words, TemplateContentDialogs.time(t.start) + " \u2013 " + TemplateContentDialogs.time(t.start + t.duration), t.isChanged());
            setOnClickListener(v -> openText(index));
        }

        void bindSound(int index) {
            TemplateContent.Sound s = content.sounds.get(index);
            String part = TemplateContentDialogs.time(s.windowStart) + " \u2013 " + TemplateContentDialogs.time(s.playsUntil());
            if (s.isShort() && s.fix != null) part += ", " + getString(s.fix == TemplateContent.SoundFix.LOOP ? R.string.template_sound_loops : R.string.template_sound_silent);
            show(s.number, s.isReplaced() ? s.fileName : getString(R.string.template_sound_own), part, s.isChanged());
            setOnClickListener(v -> openSound(index));
        }
    }

    private static final class TileHolder extends RecyclerView.ViewHolder {
        final TileView tile;
        TileHolder(TileView tile) {
            super(tile);
            this.tile = tile;
        }
    }

    /** One tile: thumbnail, number(s), a coloured dot for a group, how long the template shows it, the picked file. */
    private final class TileView extends FrameLayout {
        private final ImageView image;
        private final TextView number, caption, plus, dot;

        TileView(android.content.Context context) {
            super(context);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(130));
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            setLayoutParams(lp);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(10));
            bg.setColor(0xFF262626);
            setBackground(bg);
            setClipToOutline(true);

            image = new ImageView(context);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            addView(image, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            plus = new TextView(context);
            plus.setText("+");
            plus.setTextSize(34);
            plus.setTextColor(0xFFBBBBBB);
            plus.setGravity(Gravity.CENTER);
            addView(plus, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            number = new TextView(context);
            number.setTextColor(Color.WHITE);
            number.setTypeface(null, Typeface.BOLD);
            number.setTextSize(14);
            number.setPadding(dp(8), dp(4), dp(8), dp(4));
            number.setBackgroundColor(0x99000000);
            addView(number, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));

            dot = new TextView(context);
            LayoutParams dlp = new LayoutParams(dp(16), dp(16), Gravity.TOP | Gravity.END);
            dlp.setMargins(0, dp(6), dp(6), 0);
            addView(dot, dlp);

            caption = new TextView(context);
            caption.setTextColor(Color.WHITE);
            caption.setTextSize(11);
            caption.setSingleLine(true);
            caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
            caption.setPadding(dp(6), dp(3), dp(6), dp(3));
            caption.setBackgroundColor(0x99000000);
            addView(caption, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        }

        void bind(TemplateSlotModel.Entry entry, int entryIndex) {
            TemplateSlotModel.Slot first = model.slots.get(entry.first());
            // number(s)
            StringBuilder nums = new StringBuilder();
            for (int i = 0; i < entry.members.size(); i++) {
                if (i > 0) nums.append(" \u00B7 ");
                nums.append(model.slots.get(entry.members.get(i)).number);
                if (i == 3 && entry.members.size() > 4) { nums.append(" \u2026"); break; }
            }
            number.setText(nums);

            // the group dot (also in the clip stage, dimmed when the clip was picked on its own)
            int colorIndex = model.colorIndex(first.group);
            if (colorIndex >= 0) {
                GradientDrawable o = new GradientDrawable();
                o.setShape(GradientDrawable.OVAL);
                o.setColor(GROUP_COLORS[colorIndex % GROUP_COLORS.length]);
                o.setStroke(dp(1), Color.WHITE);
                dot.setBackground(o);
                dot.setAlpha(first.detached ? 0.35f : 1f);
                dot.setVisibility(VISIBLE);
            } else {
                dot.setVisibility(GONE);
            }

            // picture + caption
            boolean filled = model.entryFilled(entry);
            plus.setVisibility(filled ? GONE : VISIBLE);
            Bitmap thumb;
            synchronized (thumbs) { thumb = filled ? thumbs.get(first.path) : null; }
            image.setImageDrawable(thumb == null ? new ColorDrawable(0x00000000) : new android.graphics.drawable.BitmapDrawable(getResources(), thumb));
            String seconds = String.format(Locale.US, "%.1fs", first.targetDuration);
            caption.setText(filled ? seconds + "  " + first.fileName : seconds);

            setOnClickListener(v -> pickFor(entryIndex));
            setOnLongClickListener(v -> {
                if (!filled) return true;
                PopupMenu menu = new PopupMenu(TemplateUseActivity.this, v);
                boolean canTrim = first.kind == TemplateSlotModel.Kind.VIDEO && (!groupStage || !entry.isGroup());
                if (canTrim) menu.getMenu().add(0, 1, 0, R.string.template_use_trim);
                menu.getMenu().add(0, 2, 1, R.string.template_use_clear);
                menu.setOnMenuItemClickListener(item -> {
                    if (item.getItemId() == 1) showTrim(entry.first());
                    else { model.clearEntry(entry); adapter.notifyDataSetChanged(); refreshRenderButton(); }
                    return true;
                });
                menu.show();
                return true;
            });
        }
    }

    /** The file-name helper of the renderer is package-private in another package: a tiny copy keeps it that way. */
    private static final class TemplateRendererExt {
        static String extensionOf(String fileName, String fallback) {
            int dot = fileName.lastIndexOf('.');
            if (dot < 0 || dot == fileName.length() - 1) return fallback;
            return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        }
    }
}
