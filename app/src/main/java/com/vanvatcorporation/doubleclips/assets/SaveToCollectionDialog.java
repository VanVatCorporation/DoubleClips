package com.vanvatcorporation.doubleclips.assets;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.drivekit.AssetsClient;
import com.vanvatcorporation.drivekit.CommunityAsset;
import com.vanvatcorporation.drivekit.CommunityPack;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Save to collection" of one asset, like saving a video to a playlist: my collections with a tick on those that hold it. A tick is
 * saved at once. "New collection" asks for a name and who can see it, and makes it with the asset already in.
 */
final class SaveToCollectionDialog {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    private final Activity activity;
    private final CommunityAsset asset;
    private final AssetsClient client;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final LinearLayout list;
    private final LinearLayout form;
    private final TextView status;
    private final MaterialButton newButton;

    static void show(Activity activity, CommunityAsset asset) { new SaveToCollectionDialog(activity, asset); }

    private SaveToCollectionDialog(Activity activity, CommunityAsset asset) {
        this.activity = activity;
        this.asset = asset;
        this.client = AssetsSession.get(activity);
        int pad = PackUi.dp(activity, 20);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        status = new TextView(activity);
        status.setPadding(0, pad / 2, 0, 0);
        newButton = new MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        newButton.setText(R.string.packs_new);
        newButton.setIconResource(R.drawable.baseline_add_24);
        newButton.setOnClickListener(v -> showForm(true));
        form = buildForm();
        box.addView(list);
        box.addView(newButton);
        box.addView(form);
        box.addView(status);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(box);
        new AlertDialog.Builder(activity).setTitle(R.string.packs_save_to).setView(scroll)
                .setPositiveButton(R.string.packs_done, null).show();
        showForm(false);
        newButton.setEnabled(false);
        setStatus(activity.getString(R.string.packs_loading));
        background(client::minePacks, packs -> { newButton.setEnabled(true); fill(packs); }, () -> { });
    }

    private void setStatus(String text) {
        status.setText(text);
        status.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void showForm(boolean on) {
        form.setVisibility(on ? View.VISIBLE : View.GONE);
        newButton.setVisibility(on ? View.GONE : View.VISIBLE);
        setStatus(null);
        if (on) form.getChildAt(0).requestFocus();
    }

    private LinearLayout buildForm() {
        LinearLayout f = new LinearLayout(activity);
        f.setOrientation(LinearLayout.VERTICAL);
        EditText name = new EditText(activity);
        name.setHint(R.string.packs_name_hint);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        Spinner who = PackUi.visibilitySpinner(activity, CommunityPack.PRIVATE);
        MaterialButton cancel = new MaterialButton(activity, null, android.R.attr.borderlessButtonStyle);
        cancel.setText(android.R.string.cancel);
        cancel.setOnClickListener(v -> showForm(false));
        MaterialButton create = new MaterialButton(activity);
        create.setText(R.string.packs_create);
        create.setOnClickListener(v -> {
            final String title = name.getText().toString().trim();
            if (title.length() < 2) { setStatus(activity.getString(R.string.packs_name_short)); return; }
            final String visibility = PackUi.VISIBILITIES[Math.max(0, who.getSelectedItemPosition())];
            create.setEnabled(false);
            setStatus(null);
            background(() -> {
                client.createPack(title, "", Collections.<String>emptyList(), Collections.singletonList(asset.id), true, visibility);
                return client.minePacks();
            }, packs -> {
                create.setEnabled(true);
                name.setText("");
                showForm(false);
                fill(packs);
                setStatus(activity.getString(R.string.packs_saved_to, title));
            }, () -> create.setEnabled(true));
        });
        LinearLayout buttons = new LinearLayout(activity);
        buttons.setGravity(Gravity.END);
        buttons.addView(cancel);
        buttons.addView(create);
        f.addView(name);
        f.addView(who);
        f.addView(buttons);
        return f;
    }

    private void fill(List<CommunityPack> packs) {
        list.removeAllViews();
        setStatus(packs.isEmpty() ? activity.getString(R.string.packs_none_mine) : null);
        for (CommunityPack p : packs) {
            LinearLayout row = new LinearLayout(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            CheckBox tick = new CheckBox(activity);
            tick.setText(p.title);
            tick.setChecked(p.assetIds.contains(asset.id));
            tick.setMinHeight(PackUi.dp(activity, 48));
            TextView count = new TextView(activity);
            count.setText(String.valueOf(p.assetIds.size()));
            count.setAlpha(0.7f);
            count.setCompoundDrawablePadding(PackUi.dp(activity, 6));
            count.setCompoundDrawablesRelativeWithIntrinsicBounds(PackUi.visibilityIcon(p.visibility), 0, 0, 0);
            count.setContentDescription(PackUi.visibilityName(activity, p.visibility) + ", " + PackUi.countText(activity, p.assetIds.size()));
            tick.setOnClickListener(v -> {
                final boolean in = tick.isChecked();
                tick.setEnabled(false);
                setStatus(null);
                background(() -> client.setInPack(p.id, asset.id, in), now -> {
                    tick.setEnabled(true);
                    count.setText(String.valueOf(now));
                    count.setContentDescription(PackUi.visibilityName(activity, p.visibility) + ", " + PackUi.countText(activity, now));
                    setStatus(activity.getString(in ? R.string.packs_saved_to : R.string.packs_removed_from, p.title));
                }, () -> { tick.setEnabled(true); tick.setChecked(!in); });
            });
            row.addView(tick, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(count);
            list.addView(row);
        }
    }

    private interface Result<T> { void accept(T value); }

    /** Runs {@code work} in the background; a failure is shown in the status line, after {@code failed} put the controls back. */
    private <T> void background(Callable<T> work, Result<T> ok, Runnable failed) {
        IO.execute(() -> {
            try {
                final T result = work.call();
                ui.post(() -> ok.accept(result));
            } catch (Exception e) {
                final String m = e.getMessage() == null ? e.toString() : e.getMessage();
                ui.post(() -> { failed.run(); setStatus(m); });
            }
        });
    }
}
