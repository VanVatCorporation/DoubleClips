package com.vanvatcorporation.doubleclips.activities;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.GestureDetector;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.tabs.TabLayout;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen.TemplateData;
import com.vanvatcorporation.doubleclips.activities.main.TemplateGridAdapter;
import com.vanvatcorporation.doubleclips.assets.AssetDetailSheet;
import com.vanvatcorporation.doubleclips.assets.AssetsGridAdapter;
import com.vanvatcorporation.doubleclips.assets.AssetsSession;
import com.vanvatcorporation.doubleclips.assets.PackDetailSheet;
import com.vanvatcorporation.doubleclips.helper.BlockedAuthors;
import com.vanvatcorporation.doubleclips.helper.CreatorApi;
import com.vanvatcorporation.doubleclips.helper.CreatorAvatars;
import com.vanvatcorporation.doubleclips.helper.IOHelper;
import com.vanvatcorporation.doubleclips.helper.NumberHelper;
import com.vanvatcorporation.doubleclips.helper.TemplateApi;
import com.vanvatcorporation.doubleclips.helper.TemplateFeedSource;
import com.vanvatcorporation.doubleclips.helper.TemplatePager;
import com.vanvatcorporation.doubleclips.impl.AppCompatActivityImpl;
import com.vanvatcorporation.drivekit.AssetKind;
import com.vanvatcorporation.drivekit.AssetsClient;
import com.vanvatcorporation.drivekit.CommunityAsset;
import com.vanvatcorporation.drivekit.CommunityPack;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A creator's page (desktop: CreatorWindow, iOS: CreatorView): picture, name, bio, links, numbers, Follow, and below their templates
 * and their assets. Opened from the picture on a template, a swipe to the left on it, a comment, an asset, or a list of followers.
 * On my own page the Follow button is "Edit page". With an older server the page still lists the templates and the assets.
 */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class CreatorActivity extends AppCompatActivityImpl {
    private static final String EXTRA_USERNAME = "CreatorUsername";
    private static final int HANDOFF_MAX = 100;
    private static final int PREFETCH_DISTANCE = 6;
    /** An older server ignores the owner filter: look through this many of its pages for this person's assets, then stop. */
    private static final int MAX_EMPTY_PAGES = 5;
    private static final ExecutorService IO = Executors.newFixedThreadPool(2);

    /** Opens somebody's page. When the screen it is asked from already belongs to that page, it goes back to it instead. */
    public static void open(Context context, String username) {
        if (username == null || username.trim().isEmpty()) return;
        Context c = context;
        while (!(c instanceof Activity) && c instanceof ContextWrapper) c = ((ContextWrapper) c).getBaseContext();
        if (c instanceof CreatorActivity && CreatorApi.same(((CreatorActivity) c).username, username)) return;
        if (c instanceof TemplatePreviewActivity && CreatorApi.same(((TemplatePreviewActivity) c).openedFromCreator(), username)) {
            ((Activity) c).finish();
            return;
        }
        Intent intent = new Intent(context, CreatorActivity.class).putExtra(EXTRA_USERNAME, username.trim());
        if (!(c instanceof Activity)) { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return; }
        c.startActivity(intent);
        ((Activity) c).overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
    }

    /** Follows or unfollows, asking to log in first when nobody is. Used by every follow button. */
    public static void toggleFollow(Activity activity, String username, @Nullable TemplateApi.ApiCallback<Integer> done) {
        if (TemplateApi.viewer(activity) == null) {
            new AlertDialog.Builder(activity).setTitle(R.string.login_required).setMessage(R.string.creator_login_to_follow)
                    .setPositiveButton(R.string.ok, null).show();
            return;
        }
        boolean want = !Boolean.TRUE.equals(CreatorApi.isFollowing(username));
        CreatorApi.setFollowing(activity, username, want, new TemplateApi.ApiCallback<Integer>() {
            @Override public void onSuccess(Integer followers) { if (done != null) done.onSuccess(followers); }
            @Override public void onError(String message) {
                Toast.makeText(activity.getApplicationContext(), message, Toast.LENGTH_SHORT).show();
                if (done != null) done.onError(message);
            }
        });
    }

    /** Paints a Follow / Following button. */
    static void paintFollow(MaterialButton button, String username) {
        boolean following = Boolean.TRUE.equals(CreatorApi.isFollowing(username));
        button.setText(following ? R.string.creator_following_state : R.string.creator_follow);
        int back = com.google.android.material.color.MaterialColors.getColor(button,
                following ? com.google.android.material.R.attr.colorSurfaceContainerHighest : androidx.appcompat.R.attr.colorPrimary);
        int text = com.google.android.material.color.MaterialColors.getColor(button,
                following ? com.google.android.material.R.attr.colorOnSurface : com.google.android.material.R.attr.colorOnPrimary);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(back));
        button.setTextColor(text);
    }

    private String username;
    private CreatorApi.Creator creator;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView nameText, idText, bioText, bioMore, emptyText, followersText, followingText, likesText;
    private LinearLayout linksBox;
    private View countsRow;
    private MaterialButton followButton;
    private RecyclerView templatesList, assetsList;
    private TemplateGridAdapter templatesAdapter;
    private AssetsGridAdapter assetsAdapter;
    private TemplatePager pager;
    private boolean templatesLoading = true;

    private final List<CommunityAsset> assets = new ArrayList<>();
    private final Set<String> assetIds = new HashSet<>();
    private String assetsCursor, assetsError;
    private boolean assetsStarted, assetsLoading, assetsMore = true;
    private GestureDetector swipe;

    private final CreatorApi.FollowListener followListener = who -> { if (CreatorApi.same(who, username)) paintButton(); };
    private final TemplateApi.StateListener stateListener = id -> { if (templatesAdapter != null) templatesAdapter.notifyTemplateChanged(id); };
    private final Runnable blockedListener = this::redrawAssets;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        username = getIntent().getStringExtra(EXTRA_USERNAME);
        if (username == null) { finish(); return; }
        setContentView(R.layout.layout_creator);

        nameText = findViewById(R.id.creatorName);
        idText = findViewById(R.id.creatorUsername);
        bioText = findViewById(R.id.creatorBio);
        bioMore = findViewById(R.id.creatorBioMore);
        linksBox = findViewById(R.id.creatorLinks);
        countsRow = findViewById(R.id.creatorCounts);
        followersText = findViewById(R.id.creatorFollowers);
        followingText = findViewById(R.id.creatorFollowing);
        likesText = findViewById(R.id.creatorLikes);
        followButton = findViewById(R.id.creatorFollowButton);
        templatesList = findViewById(R.id.creatorTemplates);
        assetsList = findViewById(R.id.creatorAssets);
        emptyText = findViewById(R.id.creatorEmpty);

        findViewById(R.id.creatorBack).setOnClickListener(v -> finish());
        View menuButton = findViewById(R.id.creatorMore);
        menuButton.setVisibility(CreatorApi.same(username, TemplateApi.viewer(this)) ? View.GONE : View.VISIBLE);
        menuButton.setOnClickListener(v -> {
            android.widget.PopupMenu menu = new android.widget.PopupMenu(this, v);
            menu.getMenu().add(getString(R.string.assets_hide_owner, username)).setEnabled(!BlockedAuthors.getInstance(this).contains(username));
            menu.setOnMenuItemClickListener(item -> {
                new AlertDialog.Builder(this).setMessage(getString(R.string.assets_hide_owner_confirm, username))
                        .setPositiveButton(android.R.string.ok, (d, w) -> BlockedAuthors.getInstance(this).block(username))
                        .setNegativeButton(android.R.string.cancel, null).show();
                return true;
            });
            menu.show();
        });
        nameText.setText(username);
        idText.setText("@" + username);
        CreatorAvatars.load((ImageView) findViewById(R.id.creatorAvatar), username);
        View.OnClickListener more = v -> { bioText.setMaxLines(Integer.MAX_VALUE); bioMore.setVisibility(View.GONE); };
        bioText.setOnClickListener(more);
        bioMore.setOnClickListener(more);
        findViewById(R.id.creatorFollowersBox).setOnClickListener(v -> CreatorPeopleActivity.open(this, creator, true));
        findViewById(R.id.creatorFollowingBox).setOnClickListener(v -> CreatorPeopleActivity.open(this, creator, false));
        followButton.setOnClickListener(v -> {
            if (creator == null) return;
            if (creator.isMe) editPage();
            else toggleFollow(this, username, new TemplateApi.ApiCallback<Integer>() {
                @Override public void onSuccess(Integer followers) { creator.followerCount = followers; paintCounts(); }
                @Override public void onError(String message) { }
            });
        });

        setupLists();
        TabLayout tabs = findViewById(R.id.creatorTabs);
        tabs.addTab(tabs.newTab().setText(R.string.creator_tab_templates));
        tabs.addTab(tabs.newTab().setText(R.string.creator_tab_assets));
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) { showTab(tab.getPosition()); }
            @Override public void onTabUnselected(TabLayout.Tab tab) { }
            @Override public void onTabReselected(TabLayout.Tab tab) { }
        });

        // The page came in from the right, so a swipe to the right puts it back.
        final float density = getResources().getDisplayMetrics().density;
        swipe = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(MotionEvent a, @NonNull MotionEvent b, float vx, float vy) {
                if (a == null || b.getX() - a.getX() < 80 * density || vx < 300 * density
                        || b.getX() - a.getX() < 2 * Math.abs(b.getY() - a.getY())) return false;
                finish();
                return true;
            }
        });

        CreatorApi.addListener(followListener);
        TemplateApi.addStateListener(stateListener);
        BlockedAuthors.getInstance(this).addListener(blockedListener);
        showTab(0);
        pager.start(TemplateFeedSource.author(username));
    }

    @Override
    protected void onDestroy() {
        CreatorApi.removeListener(followListener);
        TemplateApi.removeStateListener(stateListener);
        BlockedAuthors.getInstance(this).removeListener(blockedListener);
        super.onDestroy();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (username != null) loadCreator();      // also after coming back: the numbers may have changed
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (swipe != null && swipe.onTouchEvent(event)) {
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
            return true;
        }
        return super.dispatchTouchEvent(event);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }

    // ---- the person ------------------------------------------------------------------------------------------------

    private void loadCreator() {
        CreatorApi.fetch(this, username, new TemplateApi.ApiCallback<CreatorApi.Creator>() {
            @Override public void onSuccess(CreatorApi.Creator c) {
                creator = c;
                username = c.username;
                paint();
            }
            @Override public void onError(String message) { /* an older server, or no connection (the lists say so) */ }
        });
    }

    private void paint() {
        nameText.setText(creator.title());
        idText.setText("@" + creator.username);
        String bio = creator.bio == null ? "" : creator.bio.trim();
        bioText.setText(bio);
        bioText.setMaxLines(3);
        bioText.setVisibility(bio.isEmpty() ? View.GONE : View.VISIBLE);
        bioMore.setVisibility(View.GONE);
        bioText.post(() -> {
            android.text.Layout l = bioText.getLayout();
            boolean cut = l != null && l.getLineCount() > 0 && (l.getEllipsisCount(l.getLineCount() - 1) > 0 || l.getLineCount() > 3);
            bioMore.setVisibility(cut ? View.VISIBLE : View.GONE);
        });
        linksBox.removeAllViews();
        for (String link : creator.links()) {
            TextView t = (TextView) LayoutInflater.from(this).inflate(R.layout.cpn_creator_link, linksBox, false);
            t.setText(link.replaceFirst("^https?://(www\\.)?", "").replaceFirst("/$", ""));
            t.setOnClickListener(v -> openLink(link));
            linksBox.addView(t);
        }
        paintCounts();
        paintButton();
    }

    private void paintCounts() {
        followersText.setText(NumberHelper.abbreviateNumber(creator.followerCount));
        followingText.setText(NumberHelper.abbreviateNumber(creator.followingCount));
        likesText.setText(NumberHelper.abbreviateNumber((int) Math.min(Integer.MAX_VALUE, creator.likeCount)));
        countsRow.setVisibility(View.VISIBLE);
    }

    private void paintButton() {
        if (creator == null) return;
        followButton.setVisibility(View.VISIBLE);
        if (creator.isMe) followButton.setText(R.string.creator_edit_page);
        else paintFollow(followButton, username);
    }

    /** Only web addresses, and only after showing where it goes: the text comes from a stranger. */
    private void openLink(String link) {
        Uri uri = Uri.parse(link);
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
        if (!scheme.equals("https") && !scheme.equals("http")) return;
        new AlertDialog.Builder(this).setTitle(R.string.creator_open_link).setMessage(link)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.creator_open, (d, w) -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); }
                    catch (RuntimeException e) { Toast.makeText(this, R.string.creator_no_browser, Toast.LENGTH_SHORT).show(); }
                }).show();
    }

    private void editPage() {
        View form = LayoutInflater.from(this).inflate(R.layout.dialog_creator_edit, null);
        EditText name = form.findViewById(R.id.creatorEditName), bio = form.findViewById(R.id.creatorEditBio), links = form.findViewById(R.id.creatorEditLinks);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(CreatorApi.MAX_NAME)});
        bio.setFilters(new InputFilter[]{new InputFilter.LengthFilter(CreatorApi.MAX_BIO)});
        name.setText(creator.displayName);
        name.setHint(creator.username);
        bio.setText(creator.bio);
        links.setText(android.text.TextUtils.join("\n", creator.links()));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.creator_edit_page).setView(form)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.creator_save, null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            List<String> list = new ArrayList<>();
            for (String l : links.getText().toString().split("\n")) if (!l.trim().isEmpty()) list.add(l.trim());
            if (list.size() > CreatorApi.MAX_LINKS) {
                Toast.makeText(this, getString(R.string.creator_too_many_links, CreatorApi.MAX_LINKS), Toast.LENGTH_SHORT).show();
                return;
            }
            v.setEnabled(false);
            CreatorApi.saveMine(this, name.getText().toString(), bio.getText().toString(), list, new TemplateApi.ApiCallback<Boolean>() {
                @Override public void onSuccess(Boolean ok) { dialog.dismiss(); loadCreator(); }
                @Override public void onError(String message) {      // the text stays in the form
                    v.setEnabled(true);
                    Toast.makeText(CreatorActivity.this, message, Toast.LENGTH_LONG).show();
                }
            });
        }));
        dialog.show();
    }

    // ---- the two lists ---------------------------------------------------------------------------------------------

    private void setupLists() {
        final StaggeredGridLayoutManager grid = new StaggeredGridLayoutManager(2, StaggeredGridLayoutManager.VERTICAL);
        templatesList.setLayoutManager(grid);
        templatesAdapter = new TemplateGridAdapter(this, this::openPreview);
        templatesList.setAdapter(templatesAdapter);
        templatesList.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (dy <= 0) return;
                int max = 0;
                for (int p : grid.findLastVisibleItemPositions(null)) max = Math.max(max, p);
                if (max >= templatesAdapter.getItemCount() - PREFETCH_DISTANCE) pager.loadNext();
            }
        });
        pager = new TemplatePager(this, new TemplatePager.Listener() {
            @Override public void onReset() { templatesAdapter.clear(); }
            @Override public void onPage(List<TemplateData> items, boolean hasMore) { templatesAdapter.addAll(items); updateEmpty(); }
            @Override public void onLoading(boolean loading) { templatesLoading = loading; updateEmpty(); }
            @Override public void onError(String message) { Toast.makeText(CreatorActivity.this, message, Toast.LENGTH_SHORT).show(); }
        });

        final GridLayoutManager assetGrid = new GridLayoutManager(this, 2);
        assetsList.setLayoutManager(assetGrid);
        assetsAdapter = new AssetsGridAdapter(this, this::openAsset);
        assetsList.setAdapter(assetsAdapter);
        assetsList.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (dy > 0 && assetGrid.findLastVisibleItemPosition() >= assetsAdapter.getItemCount() - PREFETCH_DISTANCE) loadAssets(0);
            }
        });
        emptyText.setOnClickListener(v -> { if (assetsError != null && assetsList.getVisibility() == View.VISIBLE) loadAssets(0); });
    }

    private void showTab(int index) {
        templatesList.setVisibility(index == 0 ? View.VISIBLE : View.GONE);
        assetsList.setVisibility(index == 1 ? View.VISIBLE : View.GONE);
        if (index == 1 && !assetsStarted) { assetsStarted = true; loadAssets(0); }
        updateEmpty();
    }

    private void updateEmpty() {
        String text = null;
        if (assetsList.getVisibility() == View.VISIBLE) {
            if (BlockedAuthors.getInstance(this).contains(username)) text = getString(R.string.creator_assets_hidden);
            else if (!assets.isEmpty()) text = null;
            else if (assetsLoading) text = getString(R.string.assets_loading);
            else if (assetsError != null) text = getString(R.string.assets_error_retry, assetsError);
            else text = getString(R.string.creator_no_assets);
        } else if (templatesAdapter.getItemCount() == 0) {
            text = getString(templatesLoading ? R.string.assets_loading : R.string.creator_no_templates);
        }
        emptyText.setText(text == null ? "" : text);
        emptyText.setVisibility(text == null ? View.GONE : View.VISIBLE);
    }

    private void loadAssets(int emptyPages) {
        if (assetsLoading || !assetsMore) return;
        assetsLoading = true;
        assetsError = null;
        updateEmpty();
        final String cursor = assetsCursor;
        final AssetsClient client = AssetsSession.get(this);
        IO.execute(() -> {
            try {
                AssetsClient.Page page = client.listBy(username, cursor);
                ui.post(() -> {
                    if (isDestroyed()) return;
                    assetsLoading = false;
                    assetsCursor = page.next;
                    assetsMore = page.next != null && !page.items.isEmpty();
                    int before = assets.size();
                    for (CommunityAsset a : page.items) if (CreatorApi.same(a.ownerName, username) && assetIds.add(a.id)) assets.add(a);
                    if (assets.size() == before && assetsMore) {
                        if (emptyPages + 1 < MAX_EMPTY_PAGES) { loadAssets(emptyPages + 1); return; }
                        assetsMore = false;
                    }
                    redrawAssets();
                });
            } catch (Exception e) {
                String message = e.getMessage() == null ? e.toString() : e.getMessage();
                ui.post(() -> {
                    if (isDestroyed()) return;
                    assetsLoading = false;
                    assetsError = message;
                    updateEmpty();
                });
            }
        });
    }

    private void redrawAssets() {
        boolean hidden = BlockedAuthors.getInstance(this).contains(username);
        assetsAdapter.setItems(hidden ? new ArrayList<>() : assets);
        updateEmpty();
    }

    private void openPreview(List<TemplateData> items, int position) {
        Intent intent = new Intent(this, TemplatePreviewActivity.class);
        int end = Math.min(items.size(), position + HANDOFF_MAX);
        intent.putExtra("TemplateDataList", new ArrayList<>(items.subList(position, end)).toArray(new TemplateData[0]));
        intent.putExtra("TemplateFeedSource", TemplateFeedSource.author(username));
        intent.putExtra("TemplateNextCursor", end == items.size() ? pager.getCursor() : null);
        intent.putExtra(TemplatePreviewActivity.EXTRA_FROM_CREATOR, username);
        startActivity(intent);
    }

    private void openAsset(CommunityAsset asset) {
        if (asset.kind != AssetKind.COLLECTION) { AssetDetailSheet.show(this, asset, null, this::projects); return; }
        final AssetsClient client = AssetsSession.get(this);
        IO.execute(() -> {
            try {
                CommunityPack pack = client.pack(asset.id);
                ui.post(() -> { if (!isDestroyed()) PackDetailSheet.show(this, pack, false, null, this::projects, null); });
            } catch (Exception e) {
                ui.post(() -> Toast.makeText(getApplicationContext(), e.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    /** The projects on this phone, newest first: what a font or a video from this page can be added to. */
    private List<MainAreaScreen.ProjectData> projects() {
        List<MainAreaScreen.ProjectData> list = new ArrayList<>();
        File[] folders = new File(IOHelper.CombinePath(IOHelper.getPersistentDataPath(this), "projects")).listFiles();
        if (folders != null) for (File f : folders) {
            MainAreaScreen.ProjectData data = f.isDirectory() ? MainAreaScreen.ProjectData.loadProperties(this, f.getAbsolutePath()) : null;
            if (data != null) list.add(data);
        }
        java.util.Collections.sort(list, (a, b) -> Long.compare(b.getProjectTimestamp(), a.getProjectTimestamp()));
        return list;
    }
}
