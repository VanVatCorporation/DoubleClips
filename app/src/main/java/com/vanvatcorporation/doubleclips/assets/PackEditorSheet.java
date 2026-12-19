package com.vanvatcorporation.doubleclips.assets;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.drivekit.AssetKind;
import com.vanvatcorporation.drivekit.AssetsClient;
import com.vanvatcorporation.drivekit.CommunityAsset;
import com.vanvatcorporation.drivekit.CommunityPack;
import com.vanvatcorporation.drivekit.MyAsset;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Makes or edits a pack: a name, a description, tags, the comments switch, and the assets (picked from the ones I liked, saved or
 * posted). A pack holds up to 30 videos, images, audio files or folders.
 */
final class PackEditorSheet {
    private PackEditorSheet() { }

    private static final ExecutorService IO = Executors.newFixedThreadPool(2);
    private static final int MAX_ITEMS = 30;
    private static final int POOL_PAGES = 3;

    /** @param existing null = a new pack. */
    static void show(Activity activity, CommunityPack existing, Runnable onSaved) {
        final Handler ui = new Handler(Looper.getMainLooper());
        final LinkedHashSet<String> chosen = new LinkedHashSet<>(existing == null ? new ArrayList<String>() : existing.assetIds);
        if (existing != null && existing.assetIds.isEmpty()) for (CommunityAsset a : existing.items) chosen.add(a.id);
        // id -> label of every asset I can pick (and the ones already in the pack)
        final Map<String, String> pool = new LinkedHashMap<>();
        if (existing != null) for (CommunityAsset a : existing.items) pool.put(a.id, label(activity, a.title, a.kind, a.ownerName));

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = PackUi.dp(activity, 20);
        box.setPadding(pad, pad / 2, pad, 0);
        final EditText name = new EditText(activity);
        name.setHint(R.string.packs_name_hint);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setText(existing == null ? "" : existing.title);
        final EditText tags = new EditText(activity);
        tags.setHint(R.string.assets_post_tags_hint);
        tags.setText(existing == null ? "" : android.text.TextUtils.join(", ", existing.tags));
        final EditText description = new EditText(activity);
        description.setHint(R.string.assets_post_description_hint);
        description.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        description.setMinLines(2);
        description.setText(existing == null || existing.description == null ? "" : existing.description);
        final CheckBox allowComments = new CheckBox(activity);
        allowComments.setText(R.string.assets_post_allow_comments);
        allowComments.setChecked(existing == null || existing.commentsEnabled);
        final android.widget.Spinner who = PackUi.visibilitySpinner(activity, existing == null ? CommunityPack.PRIVATE : existing.visibility);
        final TextView hint = new TextView(activity);
        hint.setText(R.string.packs_choose_hint);
        hint.setAlpha(0.7f);
        final com.google.android.material.button.MaterialButton choose = new com.google.android.material.button.MaterialButton(
                activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        final TextView error = new TextView(activity);
        box.addView(name);
        box.addView(who);
        box.addView(tags);
        box.addView(description);
        box.addView(allowComments);
        box.addView(choose);
        box.addView(hint);
        box.addView(error);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(box);

        final Runnable drawChoose = () -> choose.setText(activity.getString(R.string.packs_choose, chosen.size()));
        drawChoose.run();
        choose.setOnClickListener(v -> {
            choose.setEnabled(false);
            loadPool(activity, pool, () -> {
                choose.setEnabled(true);
                for (String id : chosen) if (!pool.containsKey(id)) pool.put(id, activity.getString(R.string.packs_hidden_asset));
                if (pool.isEmpty()) { error.setText(R.string.packs_choose_empty); return; }
                final List<String> ids = new ArrayList<>(pool.keySet());
                String[] labels = new String[ids.size()];
                boolean[] checked = new boolean[ids.size()];
                for (int i = 0; i < labels.length; i++) { labels[i] = pool.get(ids.get(i)); checked[i] = chosen.contains(ids.get(i)); }
                final Set<String> working = new LinkedHashSet<>(chosen);
                new AlertDialog.Builder(activity)
                        .setTitle(R.string.packs_choose_title)
                        .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> {
                            if (isChecked) working.add(ids.get(which)); else working.remove(ids.get(which));
                        })
                        .setPositiveButton(android.R.string.ok, (d, w) -> {
                            // keep the order the pack already had, then the new ones in the order picked
                            chosen.retainAll(working);
                            chosen.addAll(working);
                            drawChoose.run();
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
        });

        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(existing == null ? R.string.packs_editor_new : R.string.packs_editor_edit)
                .setView(scroll)
                .setPositiveButton(R.string.packs_save, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            final String title = name.getText().toString().trim();
            if (title.length() < 2) { error.setText(R.string.packs_name_short); return; }
            if (chosen.size() > MAX_ITEMS) { error.setText(R.string.packs_too_many); return; }
            final String text = description.getText().toString().trim();
            final List<String> tagList = AssetsClient.splitTags(tags.getText().toString());
            final List<String> ids = new ArrayList<>(chosen);
            final boolean comments = allowComments.isChecked();
            final String visibility = PackUi.VISIBILITIES[Math.max(0, who.getSelectedItemPosition())];
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            final AssetsClient client = AssetsSession.get(activity);
            IO.execute(() -> {
                try {
                    if (existing == null) client.createPack(title, text, tagList, ids, comments, visibility);
                    else client.updatePack(existing.id, title, text, tagList, ids, comments, visibility);
                    ui.post(() -> { dialog.dismiss(); if (onSaved != null) onSaved.run(); });
                } catch (Exception e) {
                    final String m = e.getMessage() == null ? e.toString() : e.getMessage();
                    ui.post(() -> { error.setText(m); dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true); });
                }
            });
        }));
        dialog.show();
    }

    private static String label(Activity a, String title, AssetKind kind, String owner) {
        return title + "  ·  " + AssetUi.singular(a, kind) + (owner == null || owner.isEmpty() ? "" : "  ·  " + owner);
    }

    private static boolean fits(AssetKind kind) {
        return CommunityPack.holds(kind);
    }

    /** Fills {@code pool} with what I liked, saved and posted (a few pages each), then runs {@code done} on the main thread. */
    private static void loadPool(Activity activity, Map<String, String> pool, Runnable done) {
        final Handler ui = new Handler(Looper.getMainLooper());
        final AssetsClient client = AssetsSession.get(activity);
        final Map<String, String> found = new LinkedHashMap<>();
        IO.execute(() -> {
            try {
                try {
                    for (MyAsset m : client.mine()) {
                        if (MyAsset.STATE_PUBLIC.equals(m.state) && fits(m.kind)) found.put(m.id, label(activity, m.title, m.kind, null));
                    }
                } catch (Exception ignored) { /* the other lists still work */ }
                for (int list = 0; list < 2; list++) {
                    String cursor = null;
                    for (int page = 0; page < POOL_PAGES; page++) {
                        AssetsClient.Page p = list == 0 ? client.hearted(cursor) : client.bookmarked(cursor);
                        for (CommunityAsset a : p.items) if (fits(a.kind)) found.put(a.id, label(activity, a.title, a.kind, a.ownerName));
                        cursor = p.next;
                        if (cursor == null) break;
                    }
                }
            } catch (Exception ignored) {
                // what was found so far is offered
            }
            ui.post(() -> {
                for (Map.Entry<String, String> e : found.entrySet()) pool.put(e.getKey(), e.getValue());
                done.run();
            });
        });
    }
}
