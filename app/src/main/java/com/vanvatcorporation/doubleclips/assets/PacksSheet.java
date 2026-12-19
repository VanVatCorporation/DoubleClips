package com.vanvatcorporation.doubleclips.assets;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.drivekit.AssetsClient;
import com.vanvatcorporation.drivekit.CommunityPack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Packs ("collections" on the screens): curated lists of community assets. Browse (search, newest / most added), Liked, Saved and Mine (with "New collection"). A row opens
 * {@link PackDetailSheet}. Opened from the Packs chip of the Assets browser, in the tab and in the editor (with the open project as
 * {@link AssetTarget}).
 */
public final class PacksSheet {
    private PacksSheet() { }

    private static final ExecutorService IO = Executors.newFixedThreadPool(2);
    private static final int BROWSE = 0, LIKED = 1, SAVED = 2, MINE = 3;

    public static void show(Activity activity, AssetTarget target, AssetDetailSheet.ProjectsProvider projects) {
        new Screen(activity, target, projects).show();
    }

    private static final class Screen {
        final Activity activity;
        final AssetTarget target;
        final AssetDetailSheet.ProjectsProvider projects;
        final Handler ui = new Handler(Looper.getMainLooper());
        final BottomSheetDialog dialog;
        final LinearLayout list;
        final TextView status;
        final MaterialButton moreButton, newButton;
        final EditText search;
        final List<CommunityPack> items = new ArrayList<>();
        final Set<String> ids = new HashSet<>();
        int mode = BROWSE, generation;
        String cursor;
        boolean loading;

        Screen(Activity activity, AssetTarget target, AssetDetailSheet.ProjectsProvider projects) {
            this.activity = activity;
            this.list = new LinearLayout(activity);
            this.target = target;
            this.projects = projects;
            dialog = new BottomSheetDialog(activity);
            LinearLayout root = new LinearLayout(activity);
            root.setOrientation(LinearLayout.VERTICAL);
            int pad = PackUi.dp(activity, 12);
            root.setPadding(pad, pad, pad, 0);

            TextView title = new TextView(activity);
            title.setText(R.string.packs_title);
            title.setTextSize(20);
            title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
            root.addView(title);

            ChipGroup chips = new ChipGroup(activity);
            chips.setSingleSelection(true);
            int[] labels = {R.string.packs_tab_browse, R.string.packs_tab_liked, R.string.packs_tab_saved, R.string.packs_tab_mine};
            for (int i = 0; i < labels.length; i++) {
                final int which = i;
                Chip chip = (Chip) LayoutInflater.from(activity).inflate(R.layout.chip_asset_filter, chips, false);
                chip.setId(View.generateViewId());
                chip.setText(labels[i]);
                chip.setChecked(i == BROWSE);
                chip.setOnCheckedChangeListener((b, checked) -> { if (checked && mode != which) { mode = which; start(); } });
                chips.addView(chip);
            }
            root.addView(chips);

            search = new EditText(activity);
            search.setHint(R.string.packs_search_hint);
            search.setSingleLine(true);
            search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            search.setOnEditorActionListener((v, action, e) -> {
                String id = CommunityPack.idFromLink(search.getText().toString());
                if (id == null) start(); else openLink(id);
                return true;
            });
            root.addView(search);

            newButton = new MaterialButton(activity);
            newButton.setText(R.string.packs_new);
            newButton.setOnClickListener(v -> {
                if (!AssetsSession.hasSession(activity)) { setStatus(activity.getString(R.string.packs_login)); return; }
                PackEditorSheet.show(activity, null, () -> start());
            });
            root.addView(newButton);

            status = new TextView(activity);
            status.setPadding(pad, pad, pad, pad);
            root.addView(status);

            ScrollView scroll = new ScrollView(activity);
            LinearLayout content = new LinearLayout(activity);
            content.setOrientation(LinearLayout.VERTICAL);
            list.setOrientation(LinearLayout.VERTICAL);
            content.addView(list);
            moreButton = new MaterialButton(activity);
            moreButton.setText(R.string.packs_more);
            moreButton.setVisibility(View.GONE);
            moreButton.setOnClickListener(v -> loadNext());
            content.addView(moreButton);
            scroll.addView(content);
            root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            int height = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.88f);
            root.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height));
            dialog.setContentView(root);
            dialog.setOnShowListener(d -> {
                BottomSheetBehavior<?> behavior = dialog.getBehavior();
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                behavior.setSkipCollapsed(true);
            });
        }

        void show() {
            dialog.show();
            start();
        }

        void setStatus(String text) {
            status.setText(text == null ? "" : text);
            status.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
        }

        /** A pasted link opens its collection instead of searching for the text. */
        void openLink(String id) {
            setStatus(activity.getString(R.string.packs_loading));
            final AssetsClient client = AssetsSession.get(activity);
            final boolean signedIn = AssetsSession.hasSession(activity);
            IO.execute(() -> {
                try {
                    CommunityPack p = client.openPack(id, signedIn);
                    ui.post(() -> {
                        if (!dialog.isShowing()) return;
                        setStatus(null);
                        search.setText("");
                        PackDetailSheet.show(activity, p, p.mine, target, projects, () -> start());
                    });
                } catch (Exception e) {
                    final String message = e instanceof com.vanvatcorporation.drivekit.DriveException && ((com.vanvatcorporation.drivekit.DriveException) e).status == 404
                            ? activity.getString(R.string.packs_link_gone) : e.getMessage() == null ? e.toString() : e.getMessage();
                    ui.post(() -> setStatus(message));
                }
            });
        }

        void start() {
            generation++;
            items.clear();
            ids.clear();
            list.removeAllViews();
            cursor = null;
            loading = false;
            search.setVisibility(mode == BROWSE ? View.VISIBLE : View.GONE);
            newButton.setVisibility(mode == MINE ? View.VISIBLE : View.GONE);
            moreButton.setVisibility(View.GONE);
            loadNext();
        }

        boolean more;

        void loadNext() {
            if (loading) return;
            if (mode != BROWSE && !AssetsSession.hasSession(activity)) { setStatus(activity.getString(R.string.packs_login)); return; }
            loading = true;
            setStatus(activity.getString(R.string.packs_loading));
            final int gen = generation, askedMode = mode;
            final String askedCursor = cursor, askedQuery = search.getText().toString();
            final AssetsClient client = AssetsSession.get(activity);
            IO.execute(() -> {
                try {
                    List<CommunityPack> page;
                    String next = null;
                    if (askedMode == MINE) {
                        page = client.minePacks();
                    } else {
                        AssetsClient.PackPage p = askedMode == LIKED ? client.heartedPacks(askedCursor)
                                : askedMode == SAVED ? client.bookmarkedPacks(askedCursor)
                                : client.packs(askedQuery, AssetsClient.SORT_NEW, askedCursor);
                        page = p.items;
                        next = p.next;
                    }
                    final String nextCursor = next;
                    ui.post(() -> {
                        if (gen != generation) return;
                        loading = false;
                        for (CommunityPack p : page) {
                            if (!ids.add(p.id)) continue;
                            items.add(p);
                            View row = PackUi.packRow(activity, p);
                            row.setOnClickListener(v -> PackDetailSheet.show(activity, p, askedMode == MINE, target, projects, () -> start()));
                            list.addView(row);
                        }
                        cursor = nextCursor;
                        moreButton.setVisibility(cursor == null ? View.GONE : View.VISIBLE);
                        setStatus(items.isEmpty() ? activity.getString(R.string.packs_none) : null);
                    });
                } catch (Exception e) {
                    final String message = e.getMessage() == null ? e.toString() : e.getMessage();
                    ui.post(() -> {
                        if (gen != generation) return;
                        loading = false;
                        setStatus(message);
                    });
                }
            });
        }
    }
}
