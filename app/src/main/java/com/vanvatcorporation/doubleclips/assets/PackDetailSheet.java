package com.vanvatcorporation.doubleclips.assets;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.fragment.app.FragmentActivity;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.vanvatcorporation.doubleclips.AssetLibrary;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.AssetCommentsActivity;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.drivekit.AssetKind;
import com.vanvatcorporation.drivekit.AssetsClient;
import com.vanvatcorporation.drivekit.CommunityAsset;
import com.vanvatcorporation.drivekit.CommunityPack;
import com.vanvatcorporation.drivekit.DriveException;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One pack: its assets, heart / bookmark / comments, Share, Report, and "Add to project" which puts every asset into
 * Clips/&lt;pack name&gt;/&lt;asset name_author&gt;/ of the open project (or of a project the user picks, on the Assets tab).
 */
public final class PackDetailSheet {
    private PackDetailSheet() { }

    private static final ExecutorService IO = Executors.newFixedThreadPool(2);

    public static void show(Activity activity, CommunityPack card, boolean mine, AssetTarget target,
                     AssetDetailSheet.ProjectsProvider projects, Runnable onChanged) {
        new Screen(activity, card, mine, target, projects, onChanged).show();
    }

    private static final class Screen {
        final Activity activity;
        boolean mine;
        final AssetTarget target;
        final AssetDetailSheet.ProjectsProvider projects;
        final Runnable onChanged;
        final Handler ui = new Handler(Looper.getMainLooper());
        final BottomSheetDialog dialog;
        final LinearLayout body;
        final TextView notice;
        final ProgressBar progress;
        CommunityPack pack;
        MaterialButton heart, bookmark, comments, addButton;
        boolean hearted, bookmarked, busy, loaded;
        int heartCount, bookmarkCount;
        AtomicBoolean cancel = new AtomicBoolean(false);

        Screen(Activity activity, CommunityPack card, boolean mine, AssetTarget target,
               AssetDetailSheet.ProjectsProvider projects, Runnable onChanged) {
            this.activity = activity;
            this.pack = card;
            this.mine = mine;
            this.target = target;
            this.projects = projects;
            this.onChanged = onChanged;
            dialog = new BottomSheetDialog(activity);
            ScrollView scroll = new ScrollView(activity);
            body = new LinearLayout(activity);
            body.setOrientation(LinearLayout.VERTICAL);
            int pad = PackUi.dp(activity, 16);
            body.setPadding(pad, pad, pad, pad);
            scroll.addView(body);
            notice = new TextView(activity);
            progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
            progress.setVisibility(View.GONE);
            int height = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.88f);
            scroll.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height));
            dialog.setContentView(scroll);
            dialog.setOnShowListener(d -> {
                BottomSheetBehavior<?> behavior = dialog.getBehavior();
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
            });
            dialog.setOnDismissListener(d -> cancel.set(true));
        }

        void show() {
            draw();
            dialog.show();
            // the card has no assets: ask for the whole pack
            final AssetsClient client = AssetsSession.get(activity);
            final String id = pack.id;
            final boolean signedIn = AssetsSession.hasSession(activity);
            IO.execute(() -> {
                try {
                    CommunityPack full = client.openPack(id, signedIn);
                    ui.post(() -> { pack = full; mine |= full.mine; loaded = true; draw(); loadStates(); });
                } catch (Exception e) {
                    final String m = e.getMessage() == null ? e.toString() : e.getMessage();
                    ui.post(() -> showNotice(m, true));
                }
            });
        }

        void loadStates() {
            if (!AssetsSession.hasSession(activity)) return;
            final AssetsClient client = AssetsSession.get(activity);
            final String id = pack.id;
            IO.execute(() -> {
                try {
                    boolean[] flags = client.packStates(java.util.Collections.singletonList(id)).get(id);
                    if (flags == null) return;
                    ui.post(() -> { hearted = flags[0]; bookmarked = flags[1]; drawSocial(); });
                } catch (Exception ignored) {
                    // the buttons simply start unlit
                }
            });
        }

        void showNotice(String text, boolean error) {
            notice.setText(text);
            notice.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
        }

        void draw() {
            body.removeAllViews();
            Context c = activity;
            TextView title = new TextView(c);
            title.setText(pack.title);
            title.setTextSize(22);
            title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
            body.addView(title);
            TextView by = new TextView(c);
            by.setText((mine ? PackUi.visibilityName(c, pack.visibility) + " · " : "") + (pack.ownerName == null || pack.ownerName.isEmpty() ? "" : c.getString(R.string.packs_by, pack.ownerName) + " · ")
                    + "↓ " + AssetUi.count(pack.downloads) + " · " + PackUi.countText(c, pack.itemCount));
            by.setAlpha(0.7f);
            if (pack.ownerName != null && !pack.ownerName.isEmpty()) by.setOnClickListener(v -> com.vanvatcorporation.doubleclips.activities.CreatorActivity.open(activity, pack.ownerName));
            body.addView(by);
            if (pack.description != null && !pack.description.trim().isEmpty()) {
                TextView d = new TextView(c);
                d.setText(pack.description);
                d.setPadding(0, PackUi.dp(c, 8), 0, 0);
                body.addView(d);
            }
            if (!pack.tags.isEmpty()) {
                TextView t = new TextView(c);
                t.setText("#" + android.text.TextUtils.join("  #", pack.tags));
                t.setAlpha(0.7f);
                body.addView(t);
            }

            LinearLayout social = new LinearLayout(c);
            social.setOrientation(LinearLayout.HORIZONTAL);
            heart = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            bookmark = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            comments = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            for (MaterialButton b : new MaterialButton[]{heart, bookmark, comments}) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.rightMargin = PackUi.dp(c, 6);
                social.addView(b, lp);
            }
            heartCount = pack.heartCount;
            bookmarkCount = pack.bookmarkCount;
            heart.setOnClickListener(v -> toggle(true));
            bookmark.setOnClickListener(v -> toggle(false));
            comments.setOnClickListener(v -> {
                if (!pack.commentsEnabled) { showNotice(c.getString(R.string.packs_comments_off), false); return; }
                c.startActivity(AssetCommentsActivity.intentForPack(c, pack));
            });
            drawSocial();
            // nobody else can see a private collection: nothing to like, save or discuss
            if (!CommunityPack.PRIVATE.equals(pack.visibility)) body.addView(social);

            addButton = new MaterialButton(c);
            addButton.setText(R.string.packs_add);
            addButton.setEnabled(!pack.items.isEmpty());
            addButton.setOnClickListener(v -> addToProject());
            body.addView(addButton);
            body.addView(progress);
            body.addView(notice);
            notice.setVisibility(View.GONE);

            if (mine || pack.shareUrl != null) {
                MaterialButton share = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
                share.setText(R.string.packs_share);
                share.setIconResource(R.drawable.baseline_link_24);
                share.setEnabled(loaded);
                share.setOnClickListener(v -> share());
                body.addView(share);
            }
            if (mine) {
                LinearLayout owner = new LinearLayout(c);
                owner.setOrientation(LinearLayout.HORIZONTAL);
                MaterialButton edit = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
                edit.setText(R.string.packs_edit);
                edit.setEnabled(loaded);        // the editor needs every asset id, or saving would drop the missing ones
                edit.setOnClickListener(v -> PackEditorSheet.show(activity, pack, () -> { dialog.dismiss(); if (onChanged != null) onChanged.run(); }));
                MaterialButton delete = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
                delete.setText(R.string.packs_delete);
                delete.setOnClickListener(v -> confirmDelete());
                owner.addView(edit, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                owner.addView(delete, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                body.addView(owner);
            } else {
                MaterialButton report = new MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
                report.setText(R.string.packs_report);
                report.setOnClickListener(v -> report());
                body.addView(report);
            }

            if (loaded && pack.items.isEmpty()) {
                TextView none = new TextView(c);
                none.setText("review".equals(pack.state) ? c.getString(R.string.packs_review) 
                        : c.getString(mine && pack.assetIds.isEmpty() ? R.string.packs_empty_mine : R.string.packs_nothing_shown));
                none.setPadding(0, PackUi.dp(c, 12), 0, 0);
                body.addView(none);
            }
            for (CommunityAsset a : pack.items) {
                View row = PackUi.assetRow(c, a);
                row.setOnClickListener(v -> {
                    if (activity instanceof FragmentActivity) AssetDetailSheet.show((FragmentActivity) activity, a, target, projects);
                });
                body.addView(row);
            }
        }

        void drawSocial() {
            if (heart == null) return;
            heart.setText(AssetUi.count(heartCount));
            heart.setIconResource(hearted ? R.drawable.baseline_favorite_24 : R.drawable.baseline_favorite_border_24);
            bookmark.setText(AssetUi.count(bookmarkCount));
            bookmark.setIconResource(bookmarked ? R.drawable.baseline_bookmark_24 : R.drawable.baseline_bookmark_border_24);
            comments.setText(AssetUi.count(pack.commentCount));
        }

        void toggle(boolean isHeart) {
            if (!AssetsSession.hasSession(activity)) { showNotice(activity.getString(R.string.assets_social_login), true); return; }
            final boolean was = isHeart ? hearted : bookmarked;
            final int wasCount = isHeart ? heartCount : bookmarkCount;
            final boolean want = !was;
            if (isHeart) { hearted = want; heartCount = Math.max(0, heartCount + (want ? 1 : -1)); }
            else { bookmarked = want; bookmarkCount = Math.max(0, bookmarkCount + (want ? 1 : -1)); }
            drawSocial();
            final AssetsClient client = AssetsSession.get(activity);
            IO.execute(() -> {
                try {
                    AssetsClient.Toggle t = isHeart ? client.heartPack(pack.id, want) : client.bookmarkPack(pack.id, want);
                    ui.post(() -> {
                        if (isHeart) { hearted = t.active; heartCount = t.count; } else { bookmarked = t.active; bookmarkCount = t.count; }
                        drawSocial();
                    });
                } catch (Exception e) {
                    final String m = e.getMessage() == null ? e.toString() : e.getMessage();
                    ui.post(() -> {
                        if (isHeart) { hearted = was; heartCount = wasCount; } else { bookmarked = was; bookmarkCount = wasCount; }
                        drawSocial();
                        showNotice(m, true);
                    });
                }
            });
        }

        /** The system share sheet with the link; a private collection first has to be opened to people with the link. */
        void share() {
            if (pack.shareUrl != null) { sendLink(pack.shareUrl); return; }
            new AlertDialog.Builder(activity)
                    .setMessage(R.string.packs_share_private)
                    .setPositiveButton(android.R.string.ok, (d, w) -> {
                        final AssetsClient client = AssetsSession.get(activity);
                        IO.execute(() -> {
                            try {
                                client.setPackVisibility(pack.id, CommunityPack.UNLISTED);
                                CommunityPack now = client.openPack(pack.id, true);
                                ui.post(() -> {
                                    pack = now;
                                    draw();
                                    if (now.shareUrl != null && dialog.isShowing()) sendLink(now.shareUrl);
                                    if (onChanged != null) onChanged.run();
                                });
                            } catch (Exception e) {
                                final String m = e.getMessage() == null ? e.toString() : e.getMessage();
                                ui.post(() -> showNotice(m, true));
                            }
                        });
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        void sendLink(String url) {
            android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_SUBJECT, pack.title).putExtra(android.content.Intent.EXTRA_TEXT, url);
            activity.startActivity(android.content.Intent.createChooser(send, pack.title));
        }

        void confirmDelete() {
            new AlertDialog.Builder(activity)
                    .setMessage(R.string.packs_delete_confirm)
                    .setPositiveButton(R.string.packs_delete, (d, w) -> {
                        final AssetsClient client = AssetsSession.get(activity);
                        IO.execute(() -> {
                            try {
                                client.deletePack(pack.id);
                                ui.post(() -> { dialog.dismiss(); if (onChanged != null) onChanged.run(); });
                            } catch (Exception e) {
                                final String m = e.getMessage() == null ? e.toString() : e.getMessage();
                                ui.post(() -> showNotice(m, true));
                            }
                        });
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        void report() {
            if (!AssetsSession.hasSession(activity)) { showNotice(activity.getString(R.string.assets_social_login), true); return; }
            final String[] reasons = AssetsClient.REPORT_REASONS;
            String[] labels = new String[reasons.length];
            for (int i = 0; i < labels.length; i++) labels[i] = AssetDetailSheet.reasonLabel(activity, reasons[i]);
            LinearLayout box = new LinearLayout(activity);
            box.setOrientation(LinearLayout.VERTICAL);
            int pad = PackUi.dp(activity, 20);
            box.setPadding(pad, pad / 2, pad, 0);
            Spinner spinner = new Spinner(activity);
            spinner.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_spinner_dropdown_item, labels));
            EditText note = new EditText(activity);
            note.setHint(R.string.assets_report_note_hint);
            box.addView(spinner);
            box.addView(note);
            new AlertDialog.Builder(activity)
                    .setTitle(R.string.packs_report)
                    .setMessage(R.string.assets_report_what)
                    .setView(box)
                    .setPositiveButton(android.R.string.ok, (d, w) -> {
                        final String reason = reasons[Math.max(0, spinner.getSelectedItemPosition())];
                        final String text = note.getText().toString();
                        final AssetsClient client = AssetsSession.get(activity);
                        IO.execute(() -> {
                            try {
                                client.reportPack(pack.id, reason, text);
                                ui.post(() -> showNotice(activity.getString(R.string.assets_report_thanks), false));
                            } catch (Exception e) {
                                final String m = e.getMessage() == null ? e.toString() : e.getMessage();
                                ui.post(() -> showNotice(m, true));
                            }
                        });
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        // ---- add to project ----------------------------------------------------------------------------

        void addToProject() {
            if (busy) return;
            if (!AssetsSession.hasSession(activity)) { showNotice(activity.getString(R.string.assets_social_login), true); return; }
            if (target != null) { run(target.projectPath(), target); return; }
            final List<MainAreaScreen.ProjectData> list = projects == null ? new ArrayList<>() : projects.projects();
            if (list == null || list.isEmpty()) { showNotice(activity.getString(R.string.assets_no_projects), true); return; }
            String[] titles = new String[list.size()];
            for (int i = 0; i < titles.length; i++) titles[i] = list.get(i).getProjectTitle();
            new AlertDialog.Builder(activity)
                    .setTitle(R.string.assets_pick_project_title)
                    .setItems(titles, (d, which) -> run(list.get(which).getProjectPath(), null))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        void setBusy(boolean b) {
            busy = b;
            addButton.setEnabled(!b);
            progress.setVisibility(b ? View.VISIBLE : View.GONE);
            if (b) { progress.setIndeterminate(false); progress.setMax(100); progress.setProgress(0); }
        }

        /** Downloads every asset of the pack, one after the other, into Clips/&lt;pack&gt;/&lt;asset name_author&gt;/. */
        void run(final String projectPath, final AssetTarget notify) {
            setBusy(true);
            showNotice(null, false);
            cancel = new AtomicBoolean(false);
            final AtomicBoolean cancelFlag = cancel;
            final AssetsClient client = AssetsSession.get(activity);
            final CommunityPack p = pack;
            IO.execute(() -> {
                try {
                    String root = AssetLibrary.beginFolder(projectPath, PackUi.cleanName(p.title, "Pack"));
                    int added = 0;
                    final int total = p.items.size();
                    for (int i = 0; i < total; i++) {
                        if (cancelFlag.get()) throw new DriveException(0, "cancelled", "Cancelled");
                        final int index = i;
                        ui.post(() -> {
                            progress.setProgress(index * 100 / Math.max(1, total));
                            showNotice(activity.getString(R.string.packs_adding, index + 1, total), false);
                        });
                        CommunityAsset a = p.items.get(i);
                        String dir = PackUi.cleanName(a.title, "Asset") + "_" + PackUi.cleanName(a.ownerName, "unknown");
                        if (a.kind == AssetKind.FOLDER) {
                            AssetsClient.FolderTree tree = client.tree(a);
                            AssetLibrary.addFolderDir(projectPath, root, dir);
                            boolean first = true;
                            for (AssetsClient.FolderEntry e : tree.items) {
                                if (cancelFlag.get()) throw new DriveException(0, "cancelled", "Cancelled");
                                if (e.isFolder) { AssetLibrary.addFolderDir(projectPath, root, dir + "/" + e.path); continue; }
                                File file = client.downloadEntry(a, e, first, null, cancelFlag);
                                first = false;
                                AssetLibrary.addFolderFile(projectPath, root, dir + "/" + e.path, file);
                                //noinspection ResultOfMethodCallIgnored
                                file.delete();
                                added++;
                            }
                        } else {
                            File file = client.download(a, (done, tot) -> { }, cancelFlag);
                            String name = a.fileName == null || a.fileName.trim().isEmpty() ? file.getName() : a.fileName;
                            AssetLibrary.addFolderFile(projectPath, root, dir + "/" + PackUi.cleanName(name, "file"), file);
                            //noinspection ResultOfMethodCallIgnored
                            file.delete();
                            added++;
                        }
                    }
                    try { client.packAdded(p.id); } catch (Exception ignored) { /* the count is best effort */ }
                    final int count = added;
                    final String folder = root;
                    ui.post(() -> {
                        setBusy(false);
                        showNotice(activity.getString(R.string.packs_added, count, folder), false);
                        if (notify != null) notify.onFilesAdded();
                    });
                } catch (DriveException stopped) {
                    if ("cancelled".equals(stopped.code)) ui.post(() -> setBusy(false));
                    else { final String m = stopped.getMessage(); ui.post(() -> { setBusy(false); showNotice(m, true); }); }
                } catch (Exception e) {
                    final String m = e.getMessage() == null ? e.toString() : e.getMessage();
                    ui.post(() -> { setBusy(false); showNotice(m, true); });
                }
            });
        }
    }
}
