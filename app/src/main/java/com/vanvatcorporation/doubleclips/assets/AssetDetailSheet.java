package com.vanvatcorporation.doubleclips.assets;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.vanvatcorporation.doubleclips.AssetLibrary;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.helper.BlockedAuthors;
import com.vanvatcorporation.doubleclips.helper.TemplateApi;
import com.vanvatcorporation.doubleclips.helper.TemplateLink;
import com.vanvatcorporation.doubleclips.popups.ShareSheet;
import com.vanvatcorporation.drivekit.AssetKind;
import com.vanvatcorporation.drivekit.AssetsClient;
import com.vanvatcorporation.drivekit.CommunityAsset;
import com.vanvatcorporation.drivekit.DriveException;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One community asset (desktop: AssetDetailWindow, iOS: AssetDetailView): preview, details, and what to do with it.
 * <p>
 * "Get" downloads the file (sign-in needed; it counts against YOUR daily download allowance, never the poster's) and then, by kind:
 * an effect or an animation pack is installed in the app; video / image / audio / font go into the open project when this was opened
 * from the editor ({@link AssetTarget}). From the Assets tab a font goes into a project you pick, and the other media are saved as a
 * file (a project that is not open has no preview proxies yet: the editor's own import makes them). "Save a copy" always saves the file.
 * <p>
 * The target and the projects list are plain fields set by {@link #show}: when Android recreates the sheet (rotation) they are gone,
 * and it behaves like the tab's sheet.
 */
public class AssetDetailSheet extends BottomSheetDialogFragment {

    /** The projects of the app (the tab has no open project). */
    public interface ProjectsProvider {
        List<MainAreaScreen.ProjectData> projects();
    }

    private static final String ARG_ASSET = "asset";
    private static final ExecutorService IO = Executors.newFixedThreadPool(2);

    private final Handler ui = new Handler(Looper.getMainLooper());

    private CommunityAsset asset;
    private AssetTarget target;
    private ProjectsProvider projects;

    private TextView notice;
    // preview: the cover picture, or a streamed player / image in its place
    private ImageView coverImage, kindIcon, playButton, closeButton, fullscreenButton;
    private View previewBox;
    /** What the preview shows now, for full screen: the stream address and login of a video, or the picture. */
    private String playingUrl;
    private java.util.Map<String, String> playingHeaders;
    private AssetKind playingMedia;
    private android.widget.VideoView videoView;
    private View previewLoading;
    private TextView nowPlaying;
    private LinearLayout treeBox;
    private AssetsClient.FolderTree folderTree;
    /** Folders of the outline that are open (they all start closed). */
    private final java.util.Set<String> openFolders = new java.util.HashSet<>();
    private String playingEntryId;
    private int previewGeneration;
    /** Folder assets: the preview stays at the top while the list scrolls (so it may take only 40% of the screen, not 60%). */
    private boolean pinPreview;
    private MaterialButton getButton, saveButton;
    private View progressRow;
    private LinearProgressIndicator progressBar;
    private boolean busy;
    private AtomicBoolean cancel;
    /** The downloaded file waiting for the user to pick where "Save a copy" puts it. */
    private File pendingSave;

    private final ActivityResultLauncher<Intent> createDocument = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                File file = pendingSave;
                pendingSave = null;
                if (file == null || result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) return;
                saveTo(file, result.getData().getData());
            });

    public static void show(FragmentActivity activity, CommunityAsset asset, AssetTarget target, ProjectsProvider projects) {
        AssetDetailSheet sheet = new AssetDetailSheet();
        Bundle args = new Bundle();
        args.putString(ARG_ASSET, asset.toStoredJson());
        sheet.setArguments(args);
        sheet.target = target;
        sheet.projects = projects;
        sheet.show(activity.getSupportFragmentManager(), "asset_detail");
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String json = getArguments() == null ? null : getArguments().getString(ARG_ASSET);
        asset = json == null ? null : CommunityAsset.fromStoredJson(AssetsSession.get(requireContext()).drive(), json);
        if (asset == null) dismissAllowingStateLoss();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View root = inflater.inflate(R.layout.sheet_asset_detail, container, false);
        if (asset == null) return root;
        Context context = requireContext();

        kindIcon = root.findViewById(R.id.detailKindIcon);
        kindIcon.setImageResource(AssetUi.icon(asset.kind));
        coverImage = root.findViewById(R.id.detailPreview);
        previewBox = root.findViewById(R.id.detailPreviewBox);
        fullscreenButton = root.findViewById(R.id.detailFullscreen);
        fullscreenButton.setOnClickListener(v -> openFullScreen());
        loadCover();
        videoView = root.findViewById(R.id.detailVideo);
        playButton = root.findViewById(R.id.detailPlay);
        closeButton = root.findViewById(R.id.detailPreviewClose);
        previewLoading = root.findViewById(R.id.detailPreviewLoading);
        nowPlaying = root.findViewById(R.id.detailNowPlaying);
        treeBox = root.findViewById(R.id.detailTree);
        // A folder asset keeps its preview pinned above the scrolling list (pick a file, watch it, pick the next one, no scrolling back);
        // any other asset has the preview scroll with the rest, as before.
        pinPreview = asset.kind.isFolder();
        if (!pinPreview) {
            LinearLayout header = root.findViewById(R.id.detailHeader);
            LinearLayout content = root.findViewById(R.id.detailContent);
            header.removeView(previewBox);
            header.removeView(nowPlaying);
            content.addView(previewBox, 0);
            content.addView(nowPlaying, 1);
            content.setPadding(content.getPaddingLeft(), Math.round(20 * getResources().getDisplayMetrics().density),
                    content.getPaddingRight(), content.getPaddingBottom());
            header.setVisibility(View.GONE);
        }
        closeButton.setOnClickListener(v -> stopPreview());
        if (asset.kind == AssetKind.VIDEO || asset.kind == AssetKind.AUDIO) {
            playButton.setVisibility(View.VISIBLE);
            playButton.setOnClickListener(v -> startPreview(streamUrl("/assets/" + asset.id + "/content?inline=1&preview=1"),
                    asset.kind == AssetKind.VIDEO ? AssetKind.VIDEO : AssetKind.AUDIO, asset.title, null));
        }
        ((TextView) root.findViewById(R.id.detailTitle)).setText(asset.title);
        ((TextView) root.findViewById(R.id.detailMeta)).setText(AssetUi.singular(context, asset.kind) + "  \u00b7  "
                + (asset.kind.isFolder() ? "" : AssetUi.size(asset.size) + "  \u00b7  ") + "\u2193 " + AssetUi.count(asset.downloads));

        TextView owner = root.findViewById(R.id.detailOwner);
        if (asset.ownerName != null && !asset.ownerName.isEmpty()) {
            owner.setText("@" + asset.ownerName + "  \u203a");
            owner.setContentDescription(getString(R.string.creator_open_page, asset.ownerName));
            owner.setOnClickListener(v -> com.vanvatcorporation.doubleclips.activities.CreatorActivity.open(requireActivity(), asset.ownerName));
        }
        else owner.setVisibility(View.GONE);

        TextView tags = root.findViewById(R.id.detailTags);
        if (asset.tags.isEmpty()) {
            tags.setVisibility(View.GONE);
        } else {
            StringBuilder b = new StringBuilder();
            for (String tag : asset.tags) b.append(b.length() == 0 ? "" : "  ").append('#').append(tag);
            tags.setText(b);
        }

        TextView description = root.findViewById(R.id.detailDescription);
        if (asset.description != null && !asset.description.trim().isEmpty()) description.setText(asset.description.trim());
        else description.setVisibility(View.GONE);

        notice = root.findViewById(R.id.detailNotice);
        progressRow = root.findViewById(R.id.detailProgressRow);
        progressBar = root.findViewById(R.id.detailProgress);
        getButton = root.findViewById(R.id.detailGetButton);
        saveButton = root.findViewById(R.id.detailSaveButton);
        getButton.setText(getLabel());
        getButton.setOnClickListener(v -> { if (asset.kind.isFolder()) getFolder(); else get(false); });
        saveButton.setOnClickListener(v -> get(true));
        if (asset.kind.isFolder()) {
            saveButton.setVisibility(View.GONE);
            loadFolderSummary(root.findViewById(R.id.detailMeta));
        }
        root.findViewById(R.id.detailCancelButton).setOnClickListener(v -> { if (cancel != null) cancel.set(true); });
        setupSocial(root);
        root.findViewById(R.id.detailReportButton).setOnClickListener(v -> report());
        MaterialButton hide = root.findViewById(R.id.detailHideButton);
        if (asset.ownerName == null || asset.ownerName.trim().isEmpty()) {
            hide.setVisibility(View.GONE);
        } else {
            hide.setText(getString(R.string.assets_hide_owner, asset.ownerName));
            hide.setOnClickListener(v -> hideOwner());
        }
        return root;
    }

    // ---- hearts, bookmarks, comments ---------------------------------------------------------------------

    private MaterialButton heartButton, bookmarkButton, commentsButton, shareButton;
    private boolean hearted, bookmarked;
    private int heartCount, bookmarkCount;

    private void setupSocial(View root) {
        heartButton = root.findViewById(R.id.detailHeartButton);
        bookmarkButton = root.findViewById(R.id.detailBookmarkButton);
        commentsButton = root.findViewById(R.id.detailCommentsButton);
        shareButton = root.findViewById(R.id.detailShareButton);
        shareButton.setOnClickListener(v -> new ShareSheet(requireActivity(), TemplateApi.assetKey(asset.id), asset.title, TemplateLink.pageOfAsset(asset.id))
                .action(R.drawable.baseline_flag_24, R.string.share_report, this::report).show());
        heartCount = asset.heartCount;
        bookmarkCount = asset.bookmarkCount;
        drawSocial();
        heartButton.setOnClickListener(v -> toggleSocial(true));
        bookmarkButton.setOnClickListener(v -> toggleSocial(false));
        commentsButton.setOnClickListener(v -> startActivity(com.vanvatcorporation.doubleclips.activities.AssetCommentsActivity.intent(requireContext(), asset)));
        View collect = root.findViewById(R.id.detailCollectButton);
        collect.setVisibility(com.vanvatcorporation.drivekit.CommunityPack.holds(asset.kind) ? View.VISIBLE : View.GONE);
        collect.setOnClickListener(v -> {
            if (!AssetsSession.hasSession(requireContext())) { showNotice(getString(R.string.packs_login), true); return; }
            SaveToCollectionDialog.show(requireActivity(), asset);
        });
        if (!AssetsSession.hasSession(requireContext())) return;
        final AssetsClient client = AssetsSession.get(requireContext());
        IO.execute(() -> {
            try {
                boolean[] flags = client.states(java.util.Collections.singletonList(asset.id)).get(asset.id);
                if (flags == null) return;
                onUi(() -> { hearted = flags[0]; bookmarked = flags[1]; drawSocial(); });
            } catch (Exception ignored) {
                // the buttons simply start unlit
            }
        });
    }

    private void drawSocial() {
        heartButton.setText(AssetUi.count(heartCount));
        heartButton.setIconResource(hearted ? R.drawable.baseline_favorite_24 : R.drawable.baseline_favorite_border_24);
        bookmarkButton.setText(AssetUi.count(bookmarkCount));
        bookmarkButton.setIconResource(bookmarked ? R.drawable.baseline_bookmark_24 : R.drawable.baseline_bookmark_border_24);
        commentsButton.setText(AssetUi.count(asset.commentCount));
        shareButton.setText(AssetUi.count(TemplateApi.shareCountOf(TemplateApi.assetKey(asset.id), asset.shareCount)));
    }

    private void toggleSocial(boolean heart) {
        if (!AssetsSession.hasSession(requireContext())) { showNotice(getString(R.string.assets_social_login), true); return; }
        // lit at once; put back when the server says no
        final boolean was = heart ? hearted : bookmarked;
        final int wasCount = heart ? heartCount : bookmarkCount;
        final boolean want = !was;
        if (heart) { hearted = want; heartCount = Math.max(0, heartCount + (want ? 1 : -1)); }
        else { bookmarked = want; bookmarkCount = Math.max(0, bookmarkCount + (want ? 1 : -1)); }
        drawSocial();
        final AssetsClient client = AssetsSession.get(requireContext());
        IO.execute(() -> {
            try {
                AssetsClient.Toggle t = heart ? client.heart(asset, want) : client.bookmark(asset, want);
                onUi(() -> {
                    if (heart) { hearted = t.active; heartCount = t.count; } else { bookmarked = t.active; bookmarkCount = t.count; }
                    drawSocial();
                });
            } catch (Exception e) {
                onUi(() -> {
                    if (heart) { hearted = was; heartCount = wasCount; } else { bookmarked = was; bookmarkCount = wasCount; }
                    drawSocial();
                    showNotice(e.getMessage() == null ? e.toString() : e.getMessage(), true);
                });
            }
        });
    }

    private final TemplateApi.StateListener shareListener = id -> { if (getView() != null && id.equalsIgnoreCase(TemplateApi.assetKey(asset.id))) drawSocial(); };

    @Override
    public void onStop() {
        super.onStop();
        TemplateApi.removeStateListener(shareListener);
    }

    @Override
    public void onStart() {
        super.onStart();
        if (asset != null && getView() != null) { TemplateApi.addStateListener(shareListener); drawSocial(); }
        // open fully: the actions are at the bottom of a tall sheet
        if (getDialog() instanceof BottomSheetDialog) {
            BottomSheetBehavior<?> behavior = ((BottomSheetDialog) getDialog()).getBehavior();
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            behavior.setSkipCollapsed(true);
        }
    }

    @Override
    public void onDestroyView() {
        if (videoView != null) videoView.stopPlayback();
        previewGeneration++;
        if (cancel != null) cancel.set(true);   // closing the sheet stops a running download
        super.onDestroyView();
    }

    // ---- small helpers -----------------------------------------------------------------------------------

    private String getLabel() {
        if (asset.kind.isInstalledInApp()) return getString(R.string.assets_install);
        if (target != null) return getString(R.string.assets_add_to, target.projectTitle());
        return getString(R.string.assets_get);
    }

    /** Runs on the main thread, and only while the sheet is still on screen. */
    private void onUi(Runnable r) {
        ui.post(() -> { if (isAdded() && getView() != null) r.run(); });
    }

    private void showNotice(String text, boolean error) {
        if (notice == null) return;
        notice.setText(text);
        notice.setTextColor(error ? 0xFFFF3B30 : 0xFF34C759);
        notice.setVisibility(View.VISIBLE);
    }

    private void setBusy(boolean b) {
        busy = b;
        getButton.setEnabled(!b);
        saveButton.setEnabled(!b);
        progressRow.setVisibility(b ? View.VISIBLE : View.GONE);
        if (b) progressBar.setIndeterminate(true);
    }

    private boolean requireSignIn() {
        if (AssetsSession.hasSession(requireContext())) return true;
        showNotice(getString(R.string.assets_sign_in_needed), true);
        return false;
    }

    // ---- folder assets -----------------------------------------------------------------------------------

    /** "12 files · 340 MB" next to the kind, once the tree is known. */
    private void loadFolderSummary(final TextView meta) {
        final AssetsClient client = AssetsSession.get(requireContext().getApplicationContext());
        IO.execute(() -> {
            try {
                AssetsClient.FolderTree tree = client.tree(asset);
                onUi(() -> { folderTree = tree; renderTree(); });
                String line = AssetUi.singular(requireContext(), asset.kind) + "  \u00b7  "
                        + getResources().getQuantityString(R.plurals.folder_files, tree.fileCount, tree.fileCount)
                        + "  \u00b7  " + AssetUi.size(tree.totalSize) + "  \u00b7  \u2193 " + AssetUi.count(asset.downloads);
                onUi(() -> meta.setText(line));
            } catch (Exception ignored) { /* the summary is a nicety */ }
        });
    }

    // ---- preview: play / show without downloading ----------------------------------------------------------

    private String streamUrl(String path) {
        return AssetsSession.get(requireContext().getApplicationContext()).drive().absoluteUrl("/api/v2/drive" + path);
    }

    /** The cover picture; the preview box takes its shape (a 9:16 video's cover is 9:16, not squeezed into 16:9). */
    private void loadCover() {
        fullscreenButton.setVisibility(asset.kind == AssetKind.IMAGE ? View.VISIBLE : View.GONE);
        AssetImages.load(coverImage, asset.previewUrl, 1000, bitmap -> {
            if (playingUrl == null && isAdded()) fitPreview(bitmap.getWidth(), bitmap.getHeight());
        });
    }

    /** Gives the preview box the shape of what it shows: as wide as the sheet, as tall as the picture needs, at most 60% of the screen (40% when it stays pinned above a folder's list). */
    private void fitPreview(int width, int height) {
        if (previewBox == null || width <= 0 || height <= 0) return;
        final float ratio = (float) width / height;
        previewBox.post(() -> {
            int w = previewBox.getWidth();
            if (w <= 0 || !isAdded()) return;
            float density = getResources().getDisplayMetrics().density;
            int maxHeight = (int) (getResources().getDisplayMetrics().heightPixels * (pinPreview ? 0.4f : 0.6f));
            int h = Math.max((int) (120 * density), Math.min(maxHeight, Math.round(w / ratio)));
            ViewGroup.LayoutParams params = previewBox.getLayoutParams();
            if (params.height != h) {
                params.height = h;
                previewBox.setLayoutParams(params);
            }
        });
    }

    /** Full screen: a video carries on from where it is (in its own player, the sheet's pauses), a picture is shown on black. */
    private void openFullScreen() {
        Context context = getContext();
        if (context == null) return;
        final android.app.Dialog dialog = new android.app.Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        final android.widget.FrameLayout frame = new android.widget.FrameLayout(context);
        frame.setBackgroundColor(android.graphics.Color.BLACK);
        final android.widget.VideoView[] full = new android.widget.VideoView[1];
        final android.widget.MediaController[] controller = new android.widget.MediaController[1];
        final int resumeAt;
        final boolean wasPlaying;
        if (playingUrl != null && playingMedia == AssetKind.VIDEO) {
            resumeAt = videoView.getCurrentPosition();
            wasPlaying = videoView.isPlaying();
            videoView.pause();
            full[0] = new android.widget.VideoView(context);
            frame.addView(full[0], new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT, android.view.Gravity.CENTER));
            controller[0] = new android.widget.MediaController(context);
            controller[0].setAnchorView(full[0]);
            full[0].setMediaController(controller[0]);
            full[0].setOnPreparedListener(mp -> {
                full[0].seekTo(resumeAt);
                if (wasPlaying) full[0].start();
                controller[0].show(0);
            });
            full[0].setVideoURI(Uri.parse(playingUrl), playingHeaders);
        } else if (coverImage.getDrawable() != null) {
            resumeAt = 0;
            wasPlaying = false;
            ImageView picture = new ImageView(context);
            picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
            picture.setImageDrawable(coverImage.getDrawable());
            frame.addView(picture, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            picture.setOnClickListener(v -> dialog.dismiss());
        } else return;
        ImageView exit = new ImageView(context);
        exit.setImageResource(R.drawable.baseline_close_24);
        exit.setColorFilter(android.graphics.Color.WHITE);
        exit.setContentDescription(getString(android.R.string.cancel));
        int pad = (int) (12 * context.getResources().getDisplayMetrics().density);
        exit.setPadding(pad, pad, pad, pad);
        exit.setOnClickListener(v -> dialog.dismiss());
        android.widget.FrameLayout.LayoutParams exitParams = new android.widget.FrameLayout.LayoutParams(pad * 4, pad * 4,
                android.view.Gravity.TOP | android.view.Gravity.END);
        exitParams.topMargin = pad;
        exitParams.rightMargin = pad;
        frame.addView(exit, exitParams);
        dialog.setContentView(frame);
        dialog.setOnDismissListener(d -> {
            if (full[0] == null) return;
            int at = full[0].getCurrentPosition();
            boolean playingNow = full[0].isPlaying();
            full[0].stopPlayback();
            if (playingUrl != null && videoView != null) {
                videoView.seekTo(at);
                if (playingNow) videoView.start();
            }
        });
        dialog.show();
    }

    /** The media kind of a file of a folder asset (by its extension), or null when it can't be previewed. */
    @Nullable
    private static AssetKind mediaKindOf(String fileName) {
        AssetKind k = AssetKind.detect(fileName);
        return k == AssetKind.VIDEO || k == AssetKind.AUDIO || k == AssetKind.IMAGE ? k : null;
    }

    /** Streams {@code url} (the login goes along with every request; the server answers ranges, so seeking works). */
    private void startPreview(String url, AssetKind media, String title, @Nullable String entryId) {
        if (!requireSignIn()) return;
        final String header = AssetsSession.get(requireContext().getApplicationContext()).drive().authHeader();
        final java.util.Map<String, String> headers = new java.util.HashMap<>();
        if (header != null) headers.put("Authorization", header);
        stopPlayback();
        playingEntryId = entryId;
        final int generation = ++previewGeneration;
        playButton.setVisibility(View.GONE);
        closeButton.setVisibility(View.VISIBLE);
        playingUrl = url;
        playingHeaders = headers;
        playingMedia = media;
        fullscreenButton.setVisibility(media == AssetKind.AUDIO ? View.GONE : View.VISIBLE);
        nowPlaying.setText(title);
        nowPlaying.setVisibility(View.VISIBLE);
        previewLoading.setVisibility(View.VISIBLE);
        renderTree();
        if (media == AssetKind.IMAGE) {
            videoView.setVisibility(View.GONE);
            kindIcon.setVisibility(View.GONE);
            coverImage.setImageDrawable(null);
            coverImage.setVisibility(View.VISIBLE);
            IO.execute(() -> {
                android.graphics.Bitmap bitmap = null;
                try (okhttp3.Response r = new okhttp3.OkHttpClient().newCall(new okhttp3.Request.Builder().url(url)
                        .header("Authorization", header == null ? "" : header).build()).execute()) {
                    if (r.isSuccessful() && r.body() != null) {
                        byte[] bytes = r.body().bytes();
                        android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
                        bounds.inJustDecodeBounds = true;
                        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                        o.inSampleSize = Math.max(1, Math.max(bounds.outWidth, bounds.outHeight) / 1600);
                        bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, o);
                    }
                } catch (Exception ignored) { /* shown below */ }
                final android.graphics.Bitmap shown = bitmap;
                onUi(() -> {
                    if (generation != previewGeneration) return;
                    previewLoading.setVisibility(View.GONE);
                    if (shown != null) { coverImage.setImageBitmap(shown); fitPreview(shown.getWidth(), shown.getHeight()); }
                    else showNotice(getString(R.string.assets_preview_failed), true);
                });
            });
            return;
        }
        coverImage.setVisibility(View.INVISIBLE);
        kindIcon.setVisibility(media == AssetKind.AUDIO ? View.VISIBLE : View.GONE);
        videoView.setVisibility(View.VISIBLE);
        android.widget.MediaController controller = new android.widget.MediaController(requireContext());
        controller.setAnchorView(videoView);
        videoView.setMediaController(controller);
        videoView.setOnPreparedListener(mp -> {
            if (generation != previewGeneration) return;
            previewLoading.setVisibility(View.GONE);
            if (media == AssetKind.VIDEO) fitPreview(mp.getVideoWidth(), mp.getVideoHeight());     // the video's own shape
            mp.start();
            controller.show(0);       // the controls stay up until the file is closed
        });
        videoView.setOnErrorListener((mp, what, extra) -> {
            if (generation == previewGeneration) {
                previewLoading.setVisibility(View.GONE);
                showNotice(getString(R.string.assets_preview_failed), true);
            }
            return true;
        });
        videoView.setVideoURI(Uri.parse(url), headers);
    }

    private void stopPlayback() {
        if (videoView != null) {
            videoView.stopPlayback();
            videoView.setMediaController(null);
        }
    }

    /** Back to the cover picture. */
    private void stopPreview() {
        previewGeneration++;
        stopPlayback();
        playingEntryId = null;
        videoView.setVisibility(View.GONE);
        previewLoading.setVisibility(View.GONE);
        closeButton.setVisibility(View.GONE);
        playingUrl = null;
        playingMedia = null;
        fullscreenButton.setVisibility(asset.kind == AssetKind.IMAGE ? View.VISIBLE : View.GONE);
        nowPlaying.setVisibility(View.GONE);
        kindIcon.setVisibility(View.VISIBLE);
        coverImage.setVisibility(View.VISIBLE);
        loadCover();
        if (asset.kind == AssetKind.VIDEO || asset.kind == AssetKind.AUDIO) playButton.setVisibility(View.VISIBLE);
        renderTree();
    }

    /** The folder asset's files and sub-folders as an outline: a folder opens and closes, a media file plays / shows when tapped. */
    private void renderTree() {
        if (treeBox == null || folderTree == null) return;
        treeBox.removeAllViews();
        treeBox.setVisibility(View.VISIBLE);
        float d = getResources().getDisplayMetrics().density;
        java.util.Map<String, List<AssetsClient.FolderEntry>> byParent = new java.util.HashMap<>();
        for (AssetsClient.FolderEntry e : folderTree.items) {
            int slash = e.path.lastIndexOf('/');
            String parent = slash < 0 ? "" : e.path.substring(0, slash);
            List<AssetsClient.FolderEntry> list = byParent.get(parent);
            if (list == null) { list = new ArrayList<>(); byParent.put(parent, list); }
            list.add(e);
        }
        addTreeHeader();
        addTreeLevel(byParent, "", 1, d);
    }

    private void addTreeLevel(java.util.Map<String, List<AssetsClient.FolderEntry>> byParent, String folder, int depth, float d) {
        List<AssetsClient.FolderEntry> list = byParent.get(folder);
        if (list == null) return;
        java.util.Collections.sort(list, (a, b) -> a.isFolder != b.isFolder ? (a.isFolder ? -1 : 1)
                : a.path.substring(a.path.lastIndexOf('/') + 1).compareToIgnoreCase(b.path.substring(b.path.lastIndexOf('/') + 1)));
        for (AssetsClient.FolderEntry e : list) {
            String leaf = e.path.substring(e.path.lastIndexOf('/') + 1);
            if (e.isFolder) {
                boolean open = openFolders.contains(e.path);
                addTreeRow(leaf, true, depth, open, e);
                if (open) addTreeLevel(byParent, e.path, depth + 1, d);
            } else {
                addTreeRow(leaf, false, depth, false, e);
            }
        }
    }

    /** The first row: the folder's own name, and two small buttons that open every folder / close every folder. */
    private void addTreeHeader() {
        float d = getResources().getDisplayMetrics().density;
        LinearLayout header = new LinearLayout(requireContext());
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        header.setPadding(Math.round(12 * d), Math.round(2 * d), Math.round(4 * d), Math.round(2 * d));
        TextView name = new TextView(requireContext());
        name.setText("\u25BE  " + folderTree.root);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setTextSize(14f);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        header.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(treeIconButton(R.drawable.ic_unfold_more_24, R.string.assets_expand_all, () -> {
            for (AssetsClient.FolderEntry e : folderTree.items) if (e.isFolder) openFolders.add(e.path);
            renderTree();
        }));
        header.addView(treeIconButton(R.drawable.ic_unfold_less_24, R.string.assets_collapse_all, () -> {
            openFolders.clear();
            renderTree();
        }));
        treeBox.addView(header);
    }

    private ImageView treeIconButton(int icon, int description, Runnable action) {
        float d = getResources().getDisplayMetrics().density;
        ImageView button = new ImageView(requireContext());
        button.setImageResource(icon);
        button.setContentDescription(getString(description));
        button.setPadding(Math.round(8 * d), Math.round(8 * d), Math.round(8 * d), Math.round(8 * d));
        android.util.TypedValue outValue = new android.util.TypedValue();
        requireContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true);
        button.setBackgroundResource(outValue.resourceId);
        button.setOnClickListener(v -> action.run());
        button.setLayoutParams(new LinearLayout.LayoutParams(Math.round(40 * d), Math.round(40 * d)));
        return button;
    }

    private void addTreeRow(String label, boolean isFolder, int depth, boolean open, @Nullable AssetsClient.FolderEntry entry) {
        float d = getResources().getDisplayMetrics().density;
        TextView row = new TextView(requireContext());
        boolean root = entry == null && isFolder;
        AssetKind media = entry != null && !isFolder ? mediaKindOf(label) : null;
        String glyph = root ? "\u25BE  " : isFolder ? (open ? "\u25BE  " : "\u25B8  ")
                : media == AssetKind.VIDEO ? "\u25B6  " : media == AssetKind.AUDIO ? "\u266A  " : "\u25A3  ";
        row.setText(glyph + label + (entry != null && !isFolder && entry.size > 0 ? "   " + AssetUi.size(entry.size) : ""));
        row.setSingleLine(true);
        row.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.setTextSize(14f);
        row.setTypeface(null, isFolder ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        android.content.res.TypedArray colors = requireContext().obtainStyledAttributes(
                new int[]{android.R.attr.textColorPrimary, android.R.attr.textColorSecondary});
        row.setTextColor(media == null && !isFolder ? colors.getColor(1, 0xFF888888) : colors.getColor(0, 0xFF000000));
        colors.recycle();
        int pad = Math.round(12 * d);
        row.setPadding(pad + Math.round(depth * 16 * d), Math.round(9 * d), pad, Math.round(9 * d));
        if (entry != null && entry.id.equals(playingEntryId)) row.setBackgroundColor(0x33007AFF);
        if (entry != null && isFolder) {
            row.setOnClickListener(v -> {
                if (!openFolders.remove(entry.path)) openFolders.add(entry.path);
                renderTree();
            });
        } else if (entry != null && media != null) {
            row.setOnClickListener(v -> startPreview(
                    streamUrl("/assets/" + asset.id + "/entries/" + entry.id + "/content?inline=1"), media, entry.path, entry.id));
        }
        treeBox.addView(row);
    }

    /** Folder: into the open project, or into the project the user picks on the Assets tab. */
    private void getFolder() {
        if (busy || !requireSignIn()) return;
        if (target != null) {
            addFolderTo(target.projectPath(), target);
            return;
        }
        pickProject(project -> addFolderTo(project.getProjectPath(), null));
    }

    /** Downloads the folder file by file into Clips/&lt;folder name&gt;/ of the project, keeping its sub-folders. */
    private void addFolderTo(final String projectPath, @Nullable final AssetTarget notify) {
        setBusy(true);
        notice.setVisibility(View.GONE);
        cancel = new AtomicBoolean(false);
        final AtomicBoolean cancelFlag = cancel;
        final Context context = requireContext().getApplicationContext();
        final AssetsClient client = AssetsSession.get(context);
        IO.execute(() -> {
            try {
                AssetsClient.FolderTree tree = client.tree(asset);
                List<AssetsClient.FolderEntry> files = new ArrayList<>();
                for (AssetsClient.FolderEntry e : tree.items) if (!e.isFolder) files.add(e);
                if (files.isEmpty()) throw new AssetLibrary.InstallException(getString(R.string.assets_folder_empty));
                String root = AssetLibrary.beginFolder(projectPath, tree.root);
                for (AssetsClient.FolderEntry e : tree.items) if (e.isFolder) AssetLibrary.addFolderDir(projectPath, root, e.path);
                for (int i = 0; i < files.size(); i++) {
                    if (cancelFlag.get()) throw new DriveException(0, "cancelled", "Cancelled");
                    final int index = i, total = files.size();
                    AssetsClient.FolderEntry entry = files.get(i);
                    File file = client.downloadEntry(asset, entry, i == 0, null, cancelFlag);
                    AssetLibrary.addFolderFile(projectPath, root, entry.path, file);
                    //noinspection ResultOfMethodCallIgnored
                    file.delete(); // the project has its own copy: the cache doesn't keep a second one
                    onUi(() -> {
                        progressBar.setIndeterminate(false);
                        progressBar.setProgressCompat((index + 1) * 100 / total, true);
                    });
                }
                final String line = getString(R.string.assets_folder_added, root, files.size())
                        + (tree.truncated ? " " + getString(R.string.assets_folder_truncated) : "");
                onUi(() -> { setBusy(false); showNotice(line, false); if (notify != null) notify.onFilesAdded(); });
            } catch (DriveException stopped) {
                if ("cancelled".equals(stopped.code)) onUi(() -> setBusy(false));
                else onUi(() -> { setBusy(false); showNotice(describe(stopped), true); });
            } catch (Exception e) {
                onUi(() -> { setBusy(false); showNotice(describe(e), true); });
            }
        });
    }

    /** Which project of this phone a downloaded font or folder goes into. */
    private void pickProject(final java.util.function.Consumer<MainAreaScreen.ProjectData> then) {
        final List<MainAreaScreen.ProjectData> list = projects == null ? new ArrayList<>() : projects.projects();
        if (list == null || list.isEmpty()) {
            showNotice(getString(R.string.assets_no_projects), true);
            return;
        }
        String[] titles = new String[list.size()];
        for (int i = 0; i < titles.length; i++) titles[i] = list.get(i).getProjectTitle();
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.assets_pick_project_title)
                .setItems(titles, (dialog, which) -> then.accept(list.get(which)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- get ---------------------------------------------------------------------------------------------

    /** Downloads the file, then installs / adds it ({@code saveCopy} false) or saves it as a file ({@code saveCopy} true). */
    private void get(boolean saveCopy) {
        if (busy || !requireSignIn()) return;
        setBusy(true);
        notice.setVisibility(View.GONE);
        cancel = new AtomicBoolean(false);
        final AtomicBoolean cancelFlag = cancel;
        final Context context = requireContext().getApplicationContext();
        final AssetsClient client = AssetsSession.get(context);
        IO.execute(() -> {
            try {
                File file = client.download(asset, (done, total) -> onUi(() -> {
                    long whole = total > 0 ? total : asset.size;
                    if (whole > 0) {
                        progressBar.setIndeterminate(false);
                        progressBar.setProgressCompat((int) Math.min(100, done * 100 / whole), true);
                    }
                }), cancelFlag);
                onUi(() -> { setBusy(false); finish(file, saveCopy); });
            } catch (DriveException stopped) {
                if ("cancelled".equals(stopped.code)) onUi(() -> setBusy(false));
                else onUi(() -> { setBusy(false); showNotice(describe(stopped), true); });
            } catch (Exception e) {
                onUi(() -> { setBusy(false); showNotice(describe(e), true); });
            }
        });
    }

    private static String describe(Exception e) {
        return e.getMessage() == null || e.getMessage().isEmpty() ? e.toString() : e.getMessage();
    }

    private void finish(File file, boolean saveCopy) {
        if (saveCopy) {
            saveAs(file);
            return;
        }
        switch (asset.kind) {
            case EFFECT:
            case PACK:
            case PACKAGE:
            case PRESET:
                install(file);
                break;
            case FOLDER:
                break;            // handled by getFolder()
            default:
                if (target != null) {
                    addToTarget(file);
                } else if (asset.kind == AssetKind.FONT) {
                    pickProjectForFont(file);
                } else {
                    showNotice(getString(R.string.assets_save_media_hint), false);
                    saveAs(file);
                }
                break;
        }
    }

    /** An effect or a pack: installed in the app (file work: off the main thread). */
    private void install(File file) {
        final Context context = requireContext().getApplicationContext();
        setBusy(true);
        progressBar.setIndeterminate(true);
        IO.execute(() -> {
            try {
                if (asset.kind == AssetKind.EFFECT) {
                    String name = AssetLibrary.installEffect(context, file);
                    onUi(() -> { setBusy(false); showNotice(getString(R.string.assets_effect_installed, name), false); installed(); });
                } else if (asset.kind == AssetKind.PACKAGE) {
                    String name = AssetLibrary.installPackage(context, file);
                    onUi(() -> { setBusy(false); showNotice(getString(R.string.assets_package_installed, name), false); installed(); });
                } else if (asset.kind == AssetKind.PRESET) {
                    String name;
                    try {
                        name = com.vanvatcorporation.doubleclips.activities.editing.ClipPresetsController.library(context)
                                .add(com.vanvatcorporation.doubleclips.ClipPresetLibrary.read(file)).preset.name;
                    } catch (com.vanvatcorporation.doubleclips.ClipPreset.PresetException e) {
                        throw new AssetLibrary.InstallException(com.vanvatcorporation.doubleclips.activities.editing.ClipPresetsController.message(context, e.getMessage()));
                    }
                    onUi(() -> { setBusy(false); showNotice(getString(R.string.assets_preset_installed, name), false); installed(); });
                } else {
                    String name = AssetLibrary.installPack(context, file);
                    onUi(() -> { setBusy(false); showNotice(getString(R.string.assets_pack_installed, name), false); installed(); });
                }
            } catch (AssetLibrary.InstallException e) {
                onUi(() -> { setBusy(false); showNotice(e.getMessage(), true); });
            }
        });
    }

    private void installed() {
        if (target != null) target.onInstalled(asset.kind);
    }

    /** Media or a font into the editor's open project. */
    private void addToTarget(File file) {
        final AssetTarget t = target;
        setBusy(true);
        progressBar.setIndeterminate(true);
        IO.execute(() -> {
            try {
                String line = t.add(file, asset.kind);
                onUi(() -> { setBusy(false); showNotice(line, false); });
            } catch (AssetLibrary.InstallException e) {
                onUi(() -> { setBusy(false); showNotice(e.getMessage(), true); });
            }
        });
    }

    // ---- a font from the tab: which project? -------------------------------------------------------------

    private void pickProjectForFont(File file) {
        final List<MainAreaScreen.ProjectData> list = projects == null ? new ArrayList<>() : projects.projects();
        if (list == null || list.isEmpty()) {
            showNotice(getString(R.string.assets_no_projects), true);
            return;
        }
        String[] titles = new String[list.size()];
        for (int i = 0; i < titles.length; i++) titles[i] = list.get(i).getProjectTitle();
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.assets_pick_project_title)
                .setItems(titles, (dialog, which) -> {
                    final MainAreaScreen.ProjectData project = list.get(which);
                    final Context context = requireContext().getApplicationContext();
                    setBusy(true);
                    IO.execute(() -> {
                        try {
                            AssetLibrary.addFont(context, project.getProjectPath(), file);
                            onUi(() -> { setBusy(false); showNotice(getString(R.string.assets_font_added, project.getProjectTitle()), false); });
                        } catch (AssetLibrary.InstallException e) {
                            onUi(() -> { setBusy(false); showNotice(e.getMessage(), true); });
                        }
                    });
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- save a copy -------------------------------------------------------------------------------------

    private void saveAs(File file) {
        pendingSave = file;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(asset.mimeType != null && !asset.mimeType.isEmpty() ? asset.mimeType : "*/*");
        intent.putExtra(Intent.EXTRA_TITLE, file.getName());
        try {
            createDocument.launch(intent);
        } catch (RuntimeException e) {
            pendingSave = null;
            showNotice(getString(R.string.assets_save_failed, describe(e)), true);
        }
    }

    private void saveTo(File file, Uri uri) {
        final Context context = requireContext().getApplicationContext();
        IO.execute(() -> {
            try (InputStream in = new FileInputStream(file); OutputStream out = context.getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new java.io.IOException(I18n.t("Couldn't open the destination."));
                byte[] buffer = new byte[64 * 1024];
                int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
                onUi(() -> showNotice(getString(R.string.assets_saved), false));
            } catch (Exception e) {
                onUi(() -> showNotice(getString(R.string.assets_save_failed, describe(e)), true));
            }
        });
    }

    // ---- hide ----------------------------------------------------------------------------------------------

    /** "Hide assets from ...": asks, then hides every asset from this poster on this phone (Settings > Hidden content shows them again). */
    private void hideOwner() {
        final String owner = asset.ownerName;
        new AlertDialog.Builder(requireContext())
                .setMessage(getString(R.string.assets_hide_owner_confirm, owner))
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    BlockedAuthors.getInstance(requireContext()).block(owner);   // the lists redraw without them
                    dismissAllowingStateLoss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- report ------------------------------------------------------------------------------------------

    private String reasonLabel(String reason) { return reasonLabel(requireContext(), reason); }

    static String reasonLabel(Context context, String reason) {
        switch (reason) {
            case "spam": return context.getString(R.string.assets_reason_spam);
            case "copyright": return context.getString(R.string.assets_reason_copyright);
            case "inappropriate": return context.getString(R.string.assets_reason_inappropriate);
            case "malware": return context.getString(R.string.assets_reason_malware);
            default: return context.getString(R.string.assets_reason_other);
        }
    }

    private void report() {
        if (!requireSignIn()) return;
        final AssetsClient client = AssetsSession.get(requireContext());
        askReport(requireContext(), R.string.assets_report_what, (reason, text) -> IO.execute(() -> {
            try {
                client.report(asset, reason, text);
                onUi(() -> showNotice(getString(R.string.assets_report_thanks), false));
            } catch (Exception e) {
                onUi(() -> showNotice(describe(e), true));
            }
        }));
    }

    public interface ReportSender { void send(String reason, String note); }

    /** The report form: why, and a note. Also for templates (the server takes the same reasons). */
    public static void askReport(Context context, int question, ReportSender sender) {
        final String[] reasons = AssetsClient.REPORT_REASONS;
        String[] labels = new String[reasons.length];
        for (int i = 0; i < labels.length; i++) labels[i] = reasonLabel(context, reasons[i]);

        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * context.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        Spinner spinner = new Spinner(context);
        spinner.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, labels));
        EditText note = new EditText(context);
        note.setHint(R.string.assets_report_note_hint);
        box.addView(spinner);
        box.addView(note);

        new AlertDialog.Builder(context)
                .setTitle(R.string.assets_report)
                .setMessage(question)
                .setView(box)
                .setPositiveButton(android.R.string.ok, (dialog, which) ->
                        sender.send(reasons[Math.max(0, spinner.getSelectedItemPosition())], note.getText().toString()))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
