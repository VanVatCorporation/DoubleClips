package com.vanvatcorporation.doubleclips.activities;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.vanvatcorporation.doubleclips.ClipAnimationAssets;
import com.vanvatcorporation.doubleclips.ClipAnimationLoader;
import com.vanvatcorporation.doubleclips.CreatorProject;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.ui.PackagePreviewView;
import com.vanvatcorporation.doubleclips.SharedPackage;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.assets.AssetPreviewMaker;
import com.vanvatcorporation.doubleclips.assets.PostAssetSheet;
import com.vanvatcorporation.doubleclips.impl.AppCompatActivityImpl;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * The screen of a package (creator) project (desktop: CreatorProjectWindow, iOS: CreatorProjectView). The project is the draft of a
 * shared package ({@link CreatorProject}): a list of items (animations, effects, transitions, text animations) and, for the selected
 * one, its json to edit. Check runs the package's own validation, "Test in the editor" installs it into this app, Export writes the
 * bundle (.zip) or the package .json, "Post as asset" opens the post sheet with the package already chosen. Every change is saved
 * to the project at once. Built in code (no layout file) so it stays one self-contained screen.
 */
public class CreatorProjectActivity extends AppCompatActivityImpl {

    private MainAreaScreen.ProjectData project;
    private File draftFile;
    private String draft;

    private ListView list;
    private ArrayAdapter<String> listAdapter;
    private final List<CreatorProject.Item> items = new ArrayList<>();
    private EditText editor;
    private PackagePreviewView preview;
    /** The preview follows the typing, a moment after the last key. */
    private final Runnable showPreview = this::showPreview;
    private Button applyButton;
    private TextView itemStatus, status;
    private CreatorProject.Item current;
    private boolean dirty;
    private boolean loadingEditor;

    private final ActivityResultLauncher<Intent> bundleLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) return;
                writeBundleTo(result.getData().getData());
            });

    private final ActivityResultLauncher<Intent> jsonLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) return;
                writeJsonTo(result.getData().getData());
            });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        project = (MainAreaScreen.ProjectData) getIntent().getSerializableExtra("ProjectProperties");
        if (project == null) { finish(); return; }
        draftFile = new File(project.getProjectPath(), CreatorProject.FILE);
        try {
            draft = new String(Files.readAllBytes(draftFile.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            finish();
            return;
        }
        buildUi();
        reloadList(null);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (dirty) confirmDiscard(() -> { dirty = false; finish(); });
                else finish();
            }
        });
    }

    // ---- UI ---------------------------------------------------------------------------------------------------

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private Button button(int text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return b;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(12), dp(12), dp(12));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText(project.getProjectTitle());
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button details = new Button(this);
        details.setText(R.string.creator_details);
        details.setAllCaps(false);
        details.setOnClickListener(v -> showDetails());
        top.addView(title);
        top.addView(details);
        root.addView(top);

        preview = new PackagePreviewView(this);
        root.addView(preview);

        list = new ListView(this);
        list.setNestedScrollingEnabled(true);
        list.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        listAdapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_activated_1, new ArrayList<String>());
        list.setAdapter(listAdapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            CreatorProject.Item picked = items.get(position);
            if (picked == current) return;
            if (dirty) {
                int back = current == null ? -1 : items.indexOf(current);
                list.setItemChecked(back, true);
                confirmDiscard(() -> { dirty = false; list.setItemChecked(position, true); showItem(picked); });
                return;
            }
            showItem(picked);
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(110)));

        LinearLayout addRow = new LinearLayout(this);
        Button add = new Button(this);
        add.setText(R.string.creator_add);
        add.setAllCaps(false);
        add.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        add.setOnClickListener(v -> {
            PopupMenu menu = new PopupMenu(this, v);
            menu.getMenu().add(0, 0, 0, R.string.creator_kind_animation);
            menu.getMenu().add(0, 1, 1, R.string.creator_kind_effect);
            menu.getMenu().add(0, 2, 2, R.string.creator_kind_transition);
            menu.getMenu().add(0, 3, 3, R.string.creator_kind_text);
            menu.setOnMenuItemClickListener(mi -> { addItem(CreatorProject.SECTIONS[mi.getItemId()]); return true; });
            menu.show();
        });
        addRow.addView(add);
        addRow.addView(button(R.string.creator_remove, v -> removeSelected()));
        root.addView(addRow);

        editor = new EditText(this);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setTextSize(12);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);   // no autocorrect / smart quotes inside json
        editor.setHorizontallyScrolling(false);
        editor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                if (loadingEditor) return;
                dirty = true;
                applyButton.setEnabled(true);
                editor.removeCallbacks(showPreview);
                editor.postDelayed(showPreview, 350);
            }
        });
        editor.setMinHeight(dp(200));
        root.addView(editor, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout applyRow = new LinearLayout(this);
        applyRow.setGravity(Gravity.CENTER_VERTICAL);
        applyButton = new Button(this);
        applyButton.setText(R.string.creator_apply);
        applyButton.setAllCaps(false);
        applyButton.setEnabled(false);
        applyButton.setOnClickListener(v -> applyEditor());
        itemStatus = new TextView(this);
        itemStatus.setPadding(dp(8), 0, 0, 0);
        itemStatus.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        applyRow.addView(applyButton);
        applyRow.addView(itemStatus);
        root.addView(applyRow);

        LinearLayout actions1 = new LinearLayout(this);
        actions1.addView(button(R.string.creator_check, v -> runCheck(true)));
        actions1.addView(button(R.string.creator_test, v -> testInstall()));
        actions1.addView(button(R.string.creator_post, v -> postAsAsset()));
        root.addView(actions1);
        LinearLayout actions2 = new LinearLayout(this);
        actions2.addView(button(R.string.creator_export_bundle, v -> exportBundle()));
        actions2.addView(button(R.string.creator_export_json, v -> exportJson()));
        root.addView(actions2);

        status = new TextView(this);
        status.setTextSize(13);
        root.addView(status);
        TextView hint = new TextView(this);
        hint.setText(R.string.creator_hint);
        hint.setTextSize(11);
        hint.setAlpha(0.7f);
        root.addView(hint);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(scroll);
        // the root must be at least the screen high so the editor (weight 1) gets the space
        root.setMinimumHeight(getResources().getDisplayMetrics().heightPixels - dp(48));
    }

    // ---- the draft on screen ---------------------------------------------------------------------------------

    private String label(CreatorProject.Item it) {
        int kind = it.section.equals("animations") ? R.string.creator_kind_animation : it.section.equals("effects") ? R.string.creator_kind_effect
                : it.section.equals("transitions") ? R.string.creator_kind_transition : R.string.creator_kind_text;
        return getString(kind) + "  ·  " + (it.name.isEmpty() ? it.id : it.name);
    }

    /** Fills the list from the draft and selects the item with this key ("section:id"), or the first one. */
    private void reloadList(@Nullable String select) {
        try {
            items.clear();
            items.addAll(CreatorProject.items(draft));
        } catch (ClipAnimationLoader.FormatException e) {
            fail(e.getMessage());
            return;
        }
        listAdapter.clear();
        CreatorProject.Item pick = null;
        for (CreatorProject.Item it : items) {
            listAdapter.add(label(it));
            if (select != null && (it.section + ":" + it.id).equals(select)) pick = it;
        }
        if (pick == null && !items.isEmpty()) pick = items.get(0);
        listAdapter.notifyDataSetChanged();
        if (pick != null) list.setItemChecked(items.indexOf(pick), true);
        showItem(pick);
    }

    private void showItem(@Nullable CreatorProject.Item item) {
        current = item;
        loadingEditor = true;
        String text = "";
        try {
            if (item != null) text = CreatorProject.itemJson(draft, item.section, item.id);
        } catch (ClipAnimationLoader.FormatException ignored) {
            text = "";
        }
        editor.setText(text == null ? "" : text);
        editor.setEnabled(item != null);
        loadingEditor = false;
        dirty = false;
        applyButton.setEnabled(false);
        itemStatus.setText("");
        showPreview();
    }

    /** Plays what the editor holds now, applied or not; text that can't be read keeps the last picture and says why. */
    private void showPreview() {
        editor.removeCallbacks(showPreview);
        if (current == null) { preview.clear(); return; }
        try {
            preview.show(draft, current.section, editor.getText().toString());
            if (dirty) itemStatus.setText("");
        } catch (ClipAnimationLoader.FormatException e) {
            itemStatus.setText(e.getMessage());
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (preview != null) preview.setRunning(true);
    }

    @Override protected void onPause() {
        if (preview != null) preview.setRunning(false);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (editor != null) editor.removeCallbacks(showPreview);
        if (preview != null) preview.close();
        super.onDestroy();
    }

    // ---- editing ---------------------------------------------------------------------------------------------

    private void showDetails() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText name = field(R.string.creator_name, "name", InputType.TYPE_CLASS_TEXT);
        final EditText id = field(R.string.creator_id, "id", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        final EditText author = field(R.string.creator_author, "author", InputType.TYPE_CLASS_TEXT);
        final EditText version = field(R.string.creator_version, "version", InputType.TYPE_CLASS_NUMBER);
        final EditText description = field(R.string.creator_description, "description", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        form.addView(name);
        form.addView(id);
        form.addView(author);
        form.addView(version);
        form.addView(description);
        new AlertDialog.Builder(this)
                .setTitle(R.string.creator_details)
                .setView(form)
                .setPositiveButton(R.string.creator_save_details, (d, w) -> {
                    int v;
                    try { v = Integer.parseInt(version.getText().toString().trim()); }
                    catch (NumberFormatException e) { fail(getString(R.string.creator_bad_version)); return; }
                    try {
                        String oldId = CreatorProject.meta(draft, "id");
                        String newId = id.getText().toString().trim();
                        commit(CreatorProject.setMeta(draft, newId.equals(oldId) ? null : newId, name.getText().toString(),
                                author.getText().toString(), description.getText().toString(), v), null);
                        ok(getString(R.string.creator_details_saved));
                    } catch (ClipAnimationLoader.FormatException e) {
                        fail(e.getMessage());
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private EditText field(int hint, String key, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(inputType);
        try { e.setText(CreatorProject.meta(draft, key)); } catch (ClipAnimationLoader.FormatException ignored) { /* left empty */ }
        return e;
    }

    private void applyEditor() {
        if (current == null) return;
        try {
            String text = editor.getText().toString();
            String newDraft = CreatorProject.putItem(draft, current.section, current.id, text);
            String newId = CreatorProject.idOfItem(text);
            commit(newDraft, current.section + ":" + (newId == null ? current.id : newId));
            itemStatus.setTextColor(Color.parseColor("#2E7D32"));
            itemStatus.setText(R.string.creator_applied);
        } catch (ClipAnimationLoader.FormatException e) {
            itemStatus.setTextColor(Color.parseColor("#D32F2F"));
            itemStatus.setText(e.getMessage());
        }
    }

    private void addItem(String section) {
        Runnable go = () -> {
            try {
                String newDraft = CreatorProject.addStarter(draft, section);
                String key = null;
                for (CreatorProject.Item it : CreatorProject.items(newDraft)) {
                    boolean old = false;
                    for (CreatorProject.Item b : items) if (b.section.equals(it.section) && b.id.equals(it.id)) old = true;
                    if (!old) key = it.section + ":" + it.id;
                }
                commit(newDraft, key);
            } catch (ClipAnimationLoader.FormatException e) {
                fail(e.getMessage());
            }
        };
        if (dirty) confirmDiscard(() -> { dirty = false; go.run(); }); else go.run();
    }

    private void removeSelected() {
        final CreatorProject.Item item = current;
        if (item == null) return;
        new AlertDialog.Builder(this)
                .setTitle(item.name.isEmpty() ? item.id : item.name)
                .setMessage(R.string.creator_remove_confirm)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    try {
                        dirty = false;
                        commit(CreatorProject.removeItem(draft, item.section, item.id), null);
                    } catch (ClipAnimationLoader.FormatException e) {
                        fail(e.getMessage());
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Keeps the new draft: written to the project (a rename, so a crash never leaves half a file), then the list follows. */
    private void commit(String newDraft, @Nullable String select) throws ClipAnimationLoader.FormatException {
        File part = new File(draftFile.getPath() + ".part");
        try {
            Files.write(part.toPath(), newDraft.getBytes(StandardCharsets.UTF_8));
            Files.move(part.toPath(), draftFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            fail(getString(R.string.creator_cant_save, e.getMessage()));
            return;
        }
        draft = newDraft;
        project.setProjectTimestamp(System.currentTimeMillis());
        project.savePropertiesAtProject(this);
        reloadList(select);
    }

    private void confirmDiscard(Runnable discard) {
        new AlertDialog.Builder(this)
                .setMessage(R.string.creator_discard_confirm)
                .setPositiveButton(R.string.creator_discard, (d, w) -> discard.run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- check / test / export / post ------------------------------------------------------------------------

    private boolean runCheck(boolean say) {
        try {
            SharedPackage.Info info = CreatorProject.check(draft, ClipAnimationAssets.packagesDir(this));
            if (say) ok(getString(R.string.creator_valid, info.itemCount()));
            return true;
        } catch (ClipAnimationLoader.FormatException e) {
            fail(e.getMessage());
            return false;
        }
    }

    private void testInstall() {
        if (!runCheck(false)) return;
        try {
            SharedPackage.Info info = ClipAnimationAssets.importPackage(this, draft);
            ok(getString(R.string.creator_installed, info.name));
        } catch (ClipAnimationLoader.FormatException e) {
            fail(e.getMessage());
        }
    }

    private String safeId() {
        try { return CreatorProject.meta(draft, "id"); } catch (ClipAnimationLoader.FormatException e) { return "package"; }
    }

    private void exportBundle() {
        if (!runCheck(false)) return;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_TITLE, safeId() + ".zip");
        bundleLauncher.launch(intent);
    }

    private void exportJson() {
        if (!runCheck(false)) return;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, safeId() + ".json");
        jsonLauncher.launch(intent);
    }

    private void writeBundleTo(Uri uri) {
        File temp = new File(getCacheDir(), "creator-export.zip");
        try {
            CreatorProject.exportBundle(draft, AssetPreviewMaker.jpegForPackage(draft), temp, ClipAnimationAssets.packagesDir(this));
            copyTo(temp, uri);
            ok(getString(R.string.creator_exported));
        } catch (ClipAnimationLoader.FormatException | IOException e) {
            fail(e.getMessage());
        } finally {
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
        }
    }

    private void writeJsonTo(Uri uri) {
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new IOException("Couldn't write the file.");
            out.write(draft.getBytes(StandardCharsets.UTF_8));
            ok(getString(R.string.creator_exported_json));
        } catch (IOException e) {
            fail(e.getMessage());
        }
    }

    private void copyTo(File from, Uri to) throws IOException {
        try (InputStream in = new FileInputStream(from); OutputStream out = getContentResolver().openOutputStream(to)) {
            if (out == null) throw new IOException("Couldn't write the file.");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private void postAsAsset() {
        if (!runCheck(false)) return;
        try {
            File dir = new File(getCacheDir(), "asset-post");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Couldn't make a temporary folder.");
            File file = new File(dir, safeId() + ".json");
            Files.write(file.toPath(), draft.getBytes(StandardCharsets.UTF_8));
            String title = CreatorProject.meta(draft, "name");
            PostAssetSheet.showFile(this, file, title, null);
        } catch (IOException | ClipAnimationLoader.FormatException e) {
            fail(e.getMessage());
        }
    }

    private void ok(String message) {
        status.setTextColor(Color.parseColor("#2E7D32"));
        status.setText(message);
    }

    private void fail(String message) {
        status.setTextColor(Color.parseColor("#D32F2F"));
        status.setText(message);
    }
}
