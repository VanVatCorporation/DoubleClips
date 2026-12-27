package com.vanvatcorporation.doubleclips.activities.editing;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.vanvatcorporation.doubleclips.ClipPreset;
import com.vanvatcorporation.doubleclips.ClipPresetLibrary;
import com.vanvatcorporation.doubleclips.ProjectGson;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.StyleSearch;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.Clip;
import com.vanvatcorporation.doubleclips.activities.EditingActivity.ClipType;
import com.vanvatcorporation.doubleclips.assets.PostAssetSheet;
import com.vanvatcorporation.doubleclips.constants.Constants;
import com.vanvatcorporation.doubleclips.manager.LoggingManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "Presets" in the editor: the list of saved clip presets (tap one to add it at the playhead; its menu renames, shares, exports and
 * deletes it) and "Save preset" for the selected clips. See {@link ClipPreset}; Desktop: ClipPresetsPanel, iOS: ClipPresetsView.
 */
public final class ClipPresetsController {

    public interface Host {
        String projectPath();
        /** Canvas width, height and frame rate. */
        int[] canvas();
        /** Adds the clips like a paste (one undo step), at the playhead or where they were dropped. */
        void paste(List<Clip> clips, Drop at);
        /** Where on the timeline a point of the screen is; null = not on the tracks. */
        Drop dropAt(float rawX, float rawY);
        /** New files are in the project's Clips folder. */
        void filesAdded();
    }

    /** Where on the timeline a preset was dropped: the start of its first clip, and the track of its topmost one. */
    public static final class Drop {
        public final float time;
        public final int track;
        public Drop(float time, int track) { this.time = time; this.track = track; }
    }

    private final AppCompatActivity activity;
    private final Host host;
    private final ActivityResultLauncher<Intent> importLauncher, exportLauncher;
    private ClipPresetLibrary.Entry exporting;
    private BottomSheetDialog sheet;
    private LinearLayout rows;
    private EditText search;

    /** Created with the activity (its file pickers have to be registered before it starts). */
    public ClipPresetsController(AppCompatActivity activity, Host host) {
        this.activity = activity;
        this.host = host;
        importLauncher = activity.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null && result.getData().getData() != null) importFile(result.getData().getData());
        });
        exportLauncher = activity.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            ClipPresetLibrary.Entry entry = exporting;
            exporting = null;
            if (entry == null || result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) return;
            try (OutputStream out = activity.getContentResolver().openOutputStream(result.getData().getData())) {
                if (out == null) throw new IOException("no stream");
                out.write(entry.preset.text().getBytes(StandardCharsets.UTF_8));
            } catch (IOException | RuntimeException e) {
                error(I18n.t("The preset could not be saved."));
            }
        });
    }

    private ClipPresetLibrary library() { return library(activity); }

    public static ClipPresetLibrary library(android.content.Context context) {
        return new ClipPresetLibrary(new File(context.getFilesDir(), "clip-presets"));
    }

    // ---- saving ------------------------------------------------------------------------------------------

    public void save(List<Clip> clips) {
        if (clips.isEmpty()) return;
        Clip first = clips.get(0);
        boolean media = false;
        for (Clip c : clips) media |= c.type == ClipType.VIDEO || c.type == ClipType.IMAGE || c.type == ClipType.AUDIO;
        String name = first.type == ClipType.TEXT && first.textContent != null && !first.textContent.trim().isEmpty()
                ? first.textContent.trim().split("\n")[0] : new File(String.valueOf(first.getClipName())).getName().replaceFirst("\\.[A-Za-z0-9]{1,5}$", "");
        if (name.length() > 40) name = name.substring(0, 40).trim();
        ask(R.string.preset_save_title, media ? R.string.preset_save_without_media : R.string.preset_save_everything, name, typed -> {
            try {
                int[] canvas = host.canvas();
                ClipPresetLibrary.Entry saved = library().add(ClipPreset.make(typed, sources(clips), canvas[0], canvas[1], canvas[2], System.currentTimeMillis()));
                LoggingManager.LogToToast(activity, activity.getString(R.string.preset_saved, saved.preset.name));
            } catch (ClipPreset.PresetException e) {
                error(e.getMessage());
            }
        });
    }

    public static List<ClipPreset.Source> sources(List<Clip> clips) {
        Gson gson = ProjectGson.forSave();
        List<ClipPreset.Source> out = new ArrayList<>();
        for (Clip c : clips) {
            double footage = c.type == ClipType.VIDEO || c.type == ClipType.AUDIO ? c.timeMap().sourceOffset(c.duration) : c.duration;
            out.add(new ClipPreset.Source(gson.toJsonTree(c).getAsJsonObject(), footage));
        }
        return out;
    }

    // ---- adding ------------------------------------------------------------------------------------------

    /**
     * Hold, then drag onto a track; held without moving, the menu opens when the finger lifts. A drag stays with the window it began in,
     * so the list can't be closed on the way: it is see-through while it would cover the timeline.
     */
    private void drag(View row, View sample, ClipPresetLibrary.Entry entry, View more) {
        View list = row.getRootView();
        float far = 16 * activity.getResources().getDisplayMetrics().density;
        float[] from = {Float.NaN, 0};
        boolean[] moved = {false}, dropped = {false};
        list.setOnDragListener((view, e) -> {
            switch (e.getAction()) {
                case DragEvent.ACTION_DRAG_LOCATION:
                    if (Float.isNaN(from[0])) { from[0] = e.getX(); from[1] = e.getY(); }
                    if (!moved[0] && Math.hypot(e.getX() - from[0], e.getY() - from[1]) > far) {
                        moved[0] = true;
                        seeThrough(list, true);
                    }
                    break;
                case DragEvent.ACTION_DROP: {
                    if (!moved[0]) break;
                    int[] origin = new int[2];
                    list.getLocationOnScreen(origin);
                    Drop at = host.dropAt(origin[0] + e.getX(), origin[1] + e.getY());
                    if (at == null) { LoggingManager.LogToToast(activity, activity.getString(R.string.assets_drop_on_track)); break; }
                    dropped[0] = true;
                    add(entry.preset, at);
                    break;
                }
                case DragEvent.ACTION_DRAG_ENDED:
                    list.setOnDragListener(null);
                    if (search != null) search.setCursorVisible(true);
                    if (dropped[0]) { if (sheet != null) sheet.dismiss(); }
                    else seeThrough(list, false);
                    if (!moved[0]) menu(more, entry);
                    break;
                default:
            }
            return true;
        });
        if (search != null) search.setCursorVisible(false);        // a text box with a cursor takes the drop for itself
        if (row.startDragAndDrop(ClipData.newPlainText("", ""), new View.DragShadowBuilder(sample), entry, 0)) {
            row.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        } else {
            list.setOnDragListener(null);
            if (search != null) search.setCursorVisible(true);
            menu(more, entry);
        }
    }

    private void seeThrough(View list, boolean on) {
        list.setAlpha(on ? 0f : 1f);
        if (sheet == null || sheet.getWindow() == null) return;
        if (on) sheet.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        else sheet.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    }

    public void add(ClipPreset preset) { add(preset, null); }

    /** Adds the preset at the playhead (or where it was dropped); each media file it played gets a grey stand-in in the project, ready for "Replace file". */
    private void add(ClipPreset preset, Drop at) {
        try {
            Map<ClipPreset.Media, String> files = new LinkedHashMap<>();
            File folder = new File(host.projectPath(), Constants.DEFAULT_CLIP_DIRECTORY);
            if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException(folder.getName());
            for (ClipPreset.Media m : preset.media()) {
                File file = uniqueFile(folder, m.fileName(preset.name));
                try (InputStream in = activity.getAssets().open("placeholders/" + m.standIn()); OutputStream out = new FileOutputStream(file)) {
                    byte[] buffer = new byte[32 * 1024];
                    int n;
                    while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
                }
                files.put(m, file.getName());
            }
            Gson gson = ProjectGson.forSave();
            List<Clip> clips = new ArrayList<>();
            for (JsonObject o : preset.place(files)) {
                Clip c = gson.fromJson(o, Clip.class);
                c.filterNullAfterLoad();
                clips.add(c);
            }
            if (!files.isEmpty()) host.filesAdded();
            host.paste(clips, at);
            boolean fontMissing = false;
            for (String f : preset.fontFiles()) fontMissing |= !new File(new File(host.projectPath(), "Fonts"), f).exists();
            if (fontMissing) LoggingManager.LogToToast(activity, activity.getString(R.string.preset_font_missing));
            else if (!files.isEmpty()) LoggingManager.LogToToast(activity, activity.getString(R.string.preset_replace_hint));
        } catch (IOException | RuntimeException e) {
            error(activity.getString(R.string.preset_add_failed) + "\n\n" + e.getMessage());
        }
    }

    private static File uniqueFile(File folder, String name) {
        int dot = name.lastIndexOf('.');
        File file = new File(folder, name);
        for (int i = 1; file.exists(); i++) file = new File(folder, name.substring(0, dot) + " (" + i + ")" + name.substring(dot));
        return file;
    }

    // ---- the list ----------------------------------------------------------------------------------------

    public void open() {
        float d = activity.getResources().getDisplayMetrics().density;
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(px(16, d), px(16, d), px(16, d), px(8, d));

        LinearLayout head = new LinearLayout(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(activity);
        title.setText(R.string.presets);
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(color(android.R.attr.textColorPrimary));
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView importButton = new TextView(activity);
        importButton.setText(R.string.preset_import);
        importButton.setTextSize(15);
        importButton.setTextColor(activity.getColor(R.color.ios_blue));
        importButton.setPadding(px(12, d), px(10, d), 0, px(10, d));
        importButton.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("*/*");      // file managers disagree on the type of a .json file
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            importLauncher.launch(Intent.createChooser(intent, activity.getString(R.string.preset_import)));
        });
        head.addView(importButton);
        page.addView(head);

        search = new EditText(activity);
        search.setHint(R.string.preset_search);
        search.setSingleLine(true);
        search.setTextSize(15);
        search.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.baseline_search_24, 0, 0, 0);
        search.setCompoundDrawablePadding(px(8, d));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) { fill(); }
        });
        page.addView(search);

        rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(rows);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(360, d)));

        sheet = new BottomSheetDialog(activity);
        FrameLayout holder = new FrameLayout(activity);      // the sheet sets the padding of its content view for the system bars: page keeps its own
        holder.addView(page);
        sheet.setContentView(holder);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);
        sheet.setOnDismissListener(x -> { sheet = null; rows = null; search = null; });
        fill();
        sheet.show();
    }

    private void fill() {
        if (rows == null) return;
        rows.removeAllViews();
        float d = activity.getResources().getDisplayMetrics().density;
        List<ClipPresetLibrary.Entry> all = library().list();
        search.setVisibility(all.isEmpty() ? View.GONE : View.VISIBLE);
        for (ClipPresetLibrary.Entry e : all) {
            if (StyleSearch.matches(search.getText().toString(), e.preset.name, e.preset.words(), typeName(e.preset.mainType()))) rows.addView(row(e, d));
        }
        if (rows.getChildCount() > 0) return;
        TextView empty = new TextView(activity);
        empty.setText(all.isEmpty() ? R.string.preset_none : R.string.preset_nothing_found);
        empty.setGravity(Gravity.CENTER);
        empty.setTextColor(color(android.R.attr.textColorSecondary));
        empty.setPadding(px(16, d), px(48, d), px(16, d), px(16, d));
        rows.addView(empty);
    }

    private View row(ClipPresetLibrary.Entry entry, float d) {
        ClipPreset p = entry.preset;
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, px(6, d), 0, px(6, d));

        FrameLayout sample = new FrameLayout(activity);
        android.graphics.drawable.GradientDrawable box = new android.graphics.drawable.GradientDrawable();
        box.setColor(p.hasDarkWords() ? 0xFFE9EAEF : 0xFF15161B);
        box.setCornerRadius(px(8, d));
        sample.setBackground(box);
        FrameLayout.LayoutParams centred = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        if (p.words().isEmpty()) {
            ImageView icon = new ImageView(activity);
            icon.setImageResource(icon(p.mainType()));
            icon.setColorFilter(Color.WHITE);
            sample.addView(icon, centred);
        } else {
            TextView words = new TextView(activity);
            words.setText(p.words());
            words.setSingleLine(true);
            words.setEllipsize(TextUtils.TruncateAt.END);
            words.setTextSize(12);
            words.setTypeface(null, Typeface.BOLD);
            words.setTextColor(p.wordsColor().isEmpty() ? Color.WHITE : Color.parseColor(p.wordsColor().substring(0, 7)));
            words.setPadding(px(6, d), 0, px(6, d), 0);
            sample.addView(words, centred);
        }
        row.addView(sample, new LinearLayout.LayoutParams(px(88, d), px(50, d)));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(px(12, d), 0, px(8, d), 0);
        TextView name = new TextView(activity);
        name.setText(p.name);
        name.setTextSize(15);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setTextColor(color(android.R.attr.textColorPrimary));
        TextView meta = new TextView(activity);
        int n = p.clips().size();
        meta.setText((n == 1 ? typeName(p.mainType()) : activity.getResources().getQuantityString(R.plurals.preset_clips, n, n)) + String.format(Locale.ROOT, " \u00b7 %.1fs", p.seconds()));
        meta.setTextSize(12);
        meta.setTextColor(color(android.R.attr.textColorSecondary));
        texts.addView(name);
        texts.addView(meta);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView more = new TextView(activity);
        more.setText("\u22EE");
        more.setTextSize(22);
        more.setGravity(Gravity.CENTER);
        more.setTextColor(color(android.R.attr.textColorSecondary));
        more.setContentDescription(activity.getString(R.string.preset_more));
        more.setOnClickListener(v -> menu(v, entry));
        row.addView(more, new LinearLayout.LayoutParams(px(44, d), px(44, d)));

        row.setOnClickListener(v -> {
            if (sheet != null) sheet.dismiss();
            add(p);
        });
        row.setOnLongClickListener(v -> { drag(v, sample, entry, more); return true; });
        return row;
    }

    private void menu(View anchor, ClipPresetLibrary.Entry entry) {
        PopupMenu menu = new PopupMenu(activity, anchor);
        menu.getMenu().add(0, 1, 0, R.string.preset_rename);
        menu.getMenu().add(0, 2, 1, R.string.preset_share);
        menu.getMenu().add(0, 3, 2, R.string.preset_export);
        menu.getMenu().add(0, 4, 3, R.string.delete);
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    ask(R.string.preset_rename, 0, entry.preset.name, typed -> {
                        try { library().rename(entry, typed); } catch (ClipPreset.PresetException e) { error(e.getMessage()); }
                        fill();
                    });
                    break;
                case 2:
                    PostAssetSheet.showFile(activity, entry.file, entry.preset.name, null);
                    break;
                case 3:
                    exporting = entry;
                    Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    intent.setType("application/json");
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.putExtra(Intent.EXTRA_TITLE, ClipPresetLibrary.fileName(entry.preset.name));
                    exportLauncher.launch(intent);
                    break;
                default:
                    new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.preset_delete_title, entry.preset.name)).setMessage(R.string.preset_delete_note)
                            .setPositiveButton(R.string.delete, (x, w) -> { library().delete(entry); fill(); })
                            .setNegativeButton(android.R.string.cancel, null).show();
            }
            return true;
        });
        menu.show();
    }

    private void importFile(Uri uri) {
        try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("no stream");
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) {
                bytes.write(buffer, 0, n);
                if (bytes.size() > ClipPreset.MAX_CHARS * 4L) throw new ClipPreset.PresetException(I18n.t("This preset file is too big."));
            }
            library().add(ClipPreset.parse(new String(bytes.toByteArray(), StandardCharsets.UTF_8)));
            if (search != null) search.setText("");
            fill();
        } catch (ClipPreset.PresetException e) {
            error(e.getMessage());
        } catch (IOException | RuntimeException e) {
            error(I18n.t("The file could not be read."));
        }
    }

    // ---- bits --------------------------------------------------------------------------------------------

    private interface Typed { void done(String text); }

    private void ask(int title, int message, String value, Typed typed) {
        float d = activity.getResources().getDisplayMetrics().density;
        EditText field = new EditText(activity);
        field.setSingleLine(true);
        field.setText(value);
        field.setSelection(field.length());
        field.setHint(R.string.preset_name);
        FrameLayout frame = new FrameLayout(activity);
        frame.setPadding(px(20, d), px(4, d), px(20, d), 0);
        frame.addView(field);
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity).setTitle(title).setView(frame)
                .setPositiveButton(R.string.preset_save, (x, w) -> {
                    String text = field.getText().toString().trim();
                    if (!text.isEmpty()) typed.done(text);
                })
                .setNegativeButton(android.R.string.cancel, null);
        if (message != 0) dialog.setMessage(message);
        dialog.show();
    }

    private void error(String english) {
        new AlertDialog.Builder(activity).setMessage(message(activity, english)).setPositiveButton(android.R.string.ok, null).show();
    }

    /** What {@link ClipPreset.PresetException} says, in the app's language. */
    public static String message(android.content.Context context, String english) {
        switch (String.valueOf(english)) {
            case "This preset file is too big.": return context.getString(R.string.preset_too_big);
            case "This file is not a clip preset.": return context.getString(R.string.preset_not_one);
            case "This preset has no clips.": return context.getString(R.string.preset_empty);
            case "This preset was made with a newer version of the app. Update the app to use it.": return context.getString(R.string.preset_newer);
            case "The file could not be read.": return context.getString(R.string.preset_unreadable);
            case "The preset could not be saved.": return context.getString(R.string.preset_save_failed);
            default: return String.valueOf(english);
        }
    }

    private static int icon(String type) {
        switch (type) {
            case "VIDEO": return R.drawable.ic_asset_video;
            case "IMAGE": return R.drawable.ic_asset_image;
            case "AUDIO": return R.drawable.ic_asset_audio;
            case "EFFECT": return R.drawable.ic_asset_effect;
            default: return R.drawable.baseline_bookmark_border_24;
        }
    }

    private String typeName(String type) {
        switch (type) {
            case "VIDEO": return activity.getString(R.string.assets_kind_video);
            case "IMAGE": return activity.getString(R.string.assets_kind_image);
            case "AUDIO": return activity.getString(R.string.assets_kind_audio_one);
            case "EFFECT": return activity.getString(R.string.assets_kind_effect);
            case "TEXT": return activity.getString(R.string.text);
            default: return activity.getString(R.string.preset_clip);
        }
    }

    private int color(int attr) {
        TypedArray a = activity.obtainStyledAttributes(new int[]{attr});
        int c = a.getColor(0, 0xFF888888);
        a.recycle();
        return c;
    }

    private static int px(int dp, float density) { return Math.round(dp * density); }
}
