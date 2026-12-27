package com.vanvatcorporation.doubleclips.activities;

import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.google.gson.Gson;
import com.vanvatcorporation.doubleclips.ExoPlayerExtended;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.export.VideoPropertiesExportSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.main.TemplateAreaScreen;
import com.vanvatcorporation.doubleclips.activities.template.CommentsAreaScreen;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.AuthRepository;
import com.vanvatcorporation.doubleclips.helper.TemplateApi;
import com.vanvatcorporation.doubleclips.assets.AssetDetailSheet;
import com.vanvatcorporation.doubleclips.helper.TemplateFeedSource;
import com.vanvatcorporation.doubleclips.helper.TemplateLink;
import com.vanvatcorporation.doubleclips.popups.ShareSheet;
import com.vanvatcorporation.doubleclips.helper.TemplatePager;
import com.vanvatcorporation.doubleclips.helper.AlgorithmHelper;
import com.vanvatcorporation.doubleclips.helper.DateHelper;
import com.vanvatcorporation.doubleclips.helper.ImageHelper;
import com.vanvatcorporation.doubleclips.helper.ParserHelper;
import com.vanvatcorporation.doubleclips.impl.AppCompatActivityImpl;
import com.vanvatcorporation.doubleclips.impl.java.RunnableImpl;
import com.vanvatcorporation.doubleclips.manager.LoggingManager;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import com.vanvatcorporation.doubleclips.TemplateTimelineStripView;
import com.vanvatcorporation.doubleclips.TemplateTimelineLoader;
import com.vanvatcorporation.doubleclips.TemplateTimelineInfo;
import android.os.Looper;
import android.os.Handler;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

@UnstableApi
public class TemplatePreviewActivity extends AppCompatActivityImpl {

    /** The system file picker for comment attachments: several images / videos / audio files at once. */
    private final androidx.activity.result.ActivityResultLauncher<android.content.Intent> commentFilePicker = registerForActivityResult(
            new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null || this.commentsAreaScreen == null) return;
                java.util.List<android.net.Uri> picked = new java.util.ArrayList<>();
                android.content.ClipData clip = result.getData().getClipData();
                if (clip != null) {
                    for (int i = 0; i < clip.getItemCount(); i++) picked.add(clip.getItemAt(i).getUri());
                } else if (result.getData().getData() != null) {
                    picked.add(result.getData().getData());
                }
                this.commentsAreaScreen.addAttachments(picked);
            });


    ViewPager2 mediaViewPager;
    private VideoAdapter adapter;
    private List<TemplateAreaScreen.TemplateData> dataList;
    ExoPlayerExtended exoPlayer;
    ProgressBar mediaLoadingIcon;
    ImageView mediaPausedIcon, mediaPlaybackErrorIcon;

    RelativeLayout commentLayout;
    CommentsAreaScreen commentsAreaScreen;



    /** Intent extra: the username whose page this preview was opened from (going to that page goes back instead). */
    public static final String EXTRA_FROM_CREATOR = "FromCreator";

    /** One cache for its folder, shared: a preview opened from a creator's page sits on top of the one underneath. */
    private static SimpleCache simpleCache;
    private static int simpleCacheUsers;
    private boolean usesCache;

    private void useCache() {
        if (usesCache) return;
        usesCache = true;
        simpleCacheUsers++;
        if (simpleCache != null) return;
        simpleCache = new SimpleCache(
                new File(getCacheDir(), "media"),
                new LeastRecentlyUsedCacheEvictor(100 * 1024 * 1024),      // 100 MB
                new StandaloneDatabaseProvider(getApplicationContext()));
    }

    private void leaveCache() {
        if (!usesCache) return;
        usesCache = false;
        if (--simpleCacheUsers > 0 || simpleCache == null) return;
        simpleCache.release();
        simpleCache = null;
    }

    public String openedFromCreator() { return getIntent().getStringExtra(EXTRA_FROM_CREATOR); }
    public static SimpleCache getSimpleCache() {
        return simpleCache;
    }


    /** Continues the list the user came from (feed / search / liked / saved) when they swipe near the end. */
    private TemplatePager templatePager;
    /** Templates whose view was already reported from this screen (the server dedupes too; this saves the request). */
    private final java.util.Set<String> viewReported = new HashSet<>();

    // ===========================       TEMPLATE STRIP       ====================================
    /** The strip of the page that is on screen; follows the player's clock. */
    private TemplateTimelineStripView activeStrip;
    private final Handler stripHandler = new Handler(Looper.getMainLooper());
    private boolean stripScrubbing, resumeAfterScrub;
    private final Runnable stripTicker = new Runnable() {
        @Override public void run() {
            if (activeStrip != null && exoPlayer != null && exoPlayer.getExoPlayer() != null && !stripScrubbing) {
                activeStrip.setCurrentTime(exoPlayer.getExoPlayer().getCurrentPosition() / 1000.0);
            }
            stripHandler.postDelayed(this, 33);
        }
    };

    private void bindActiveStrip(TemplateTimelineStripView strip) {
        activeStrip = strip;
        stripScrubbing = false;
        if (strip == null) return;
        strip.setListener(new TemplateTimelineStripView.Listener() {
            @Override public void onScrub(double timeSeconds) {
                if (exoPlayer == null || exoPlayer.getExoPlayer() == null) return;
                if (!stripScrubbing) {
                    stripScrubbing = true;
                    resumeAfterScrub = exoPlayer.getExoPlayer().isPlaying();
                    exoPlayer.getExoPlayer().pause();
                }
                exoPlayer.getExoPlayer().seekTo((long) (timeSeconds * 1000));
            }
            @Override public void onScrubEnd() {
                stripScrubbing = false;
                if (resumeAfterScrub && exoPlayer != null && exoPlayer.getExoPlayer() != null) exoPlayer.getExoPlayer().play();
            }
        });
        stripHandler.removeCallbacks(stripTicker);
        stripHandler.post(stripTicker);
    }

    // ===========================       TEMPLATE STRIP       ====================================




    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.layout_template_preview);



        useCache();


        dataList = new ArrayList<>(Arrays.asList((TemplateAreaScreen.TemplateData[]) Objects.requireNonNull(createrBundle.getSerializable("TemplateDataList"))));
        for (TemplateAreaScreen.TemplateData d : dataList) TemplateApi.overlay(this, d);   // newest numbers the app knows


        mediaLoadingIcon = findViewById(R.id.mediaLoadingIcon);
        mediaPausedIcon = findViewById(R.id.mediaPausedIcon);
        mediaPlaybackErrorIcon = findViewById(R.id.mediaPlaybackErrorIcon);

        commentLayout = findViewById(R.id.commentLayout);


        mediaViewPager = findViewById(R.id.mediaViewPager);

        adapter = new VideoAdapter(dataList);
        mediaViewPager.setAdapter(adapter);

        TemplateFeedSource feedSource = (TemplateFeedSource) createrBundle.getSerializable("TemplateFeedSource");
        if (feedSource != null) {
            templatePager = new TemplatePager(this, new TemplatePager.Listener() {
                @Override public void onReset() { }
                @Override public void onLoading(boolean loading) { }
                @Override public void onError(String message) { }
                @Override public void onPage(java.util.List<TemplateAreaScreen.TemplateData> items, boolean hasMore) {
                    int start = dataList.size();
                    dataList.addAll(items);
                    adapter.notifyItemRangeInserted(start, items.size());
                }
            });
            java.util.List<String> have = new ArrayList<>();
            for (TemplateAreaScreen.TemplateData d : dataList) have.add(d.getTemplateId());
            templatePager.resume(feedSource, createrBundle.getString("TemplateNextCursor"), have);
        }

        mediaViewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                setupMediaPlayer(position);
                reportView(position);
                // Load more when near end
                if (position >= dataList.size() - 2) {
                    loadMoreVideos();
                }
            }
        });

        exoPlayer = new ExoPlayerExtended(this);
        exoPlayer.getExoPlayer().setRepeatMode(Player.REPEAT_MODE_ONE);

        findViewById(R.id.backButton).setOnClickListener(v -> {
            finish();
        });
        TemplateApi.addStateListener(shareListener);

        setupSpecificEdit();

        // A swipe to the left opens the page of the creator on screen.
        final float density = getResources().getDisplayMetrics().density;
        creatorSwipe = new android.view.GestureDetector(this, new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(android.view.MotionEvent a, @NonNull android.view.MotionEvent b, float vx, float vy) {
                if (a == null || a.getX() - b.getX() < 80 * density || vx > -300 * density
                        || a.getX() - b.getX() < 2 * Math.abs(b.getY() - a.getY())) return false;
                if (commentsAreaScreen.getVisibility() == View.VISIBLE || isOver(activeStrip, a)) return false;   // the strip is dragged sideways
                openCurrentCreator();
                return true;
            }
        });
        com.vanvatcorporation.doubleclips.helper.CreatorApi.addListener(followListener);
    }

    // ---- the creator -------------------------------------------------------------------------------------------------

    private android.view.GestureDetector creatorSwipe;
    private final com.vanvatcorporation.doubleclips.helper.CreatorApi.FollowListener followListener = who -> refreshFollowButtons();

    private static boolean isOver(View view, android.view.MotionEvent e) {
        if (view == null || !view.isShown()) return false;
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return e.getRawX() >= at[0] && e.getRawX() <= at[0] + view.getWidth() && e.getRawY() >= at[1] && e.getRawY() <= at[1] + view.getHeight();
    }

    private void openCurrentCreator() {
        int position = mediaViewPager.getCurrentItem();
        if (position >= 0 && position < dataList.size()) CreatorActivity.open(this, dataList.get(position).getTemplateAuthor());
    }

    /** The pages already made (the one on screen and its neighbours) show the newest follow state; the player is left alone. */
    private void refreshFollowButtons() {
        RecyclerView pages = (RecyclerView) mediaViewPager.getChildAt(0);
        for (int i = 0; i < pages.getChildCount(); i++) {
            RecyclerView.ViewHolder holder = pages.getChildViewHolder(pages.getChildAt(i));
            int position = holder.getAdapterPosition();
            if (position >= 0 && position < dataList.size()) paintFollowButton(holder.itemView, dataList.get(position).getTemplateAuthor());
        }
    }

    /** The plus is there while it can do something: not on my own templates, and not once I follow them. */
    private void paintFollowButton(View page, String author) {
        View plus = page.findViewById(R.id.creatorFollow);
        boolean show = com.vanvatcorporation.doubleclips.helper.CreatorApi.canFollow(this, author)
                && !Boolean.TRUE.equals(com.vanvatcorporation.doubleclips.helper.CreatorApi.isFollowing(author));
        plus.setVisibility(show ? View.VISIBLE : View.GONE);
        plus.setContentDescription(getString(R.string.creator_follow_name, author));
        plus.setOnClickListener(v -> CreatorActivity.toggleFollow(this, author, null));
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        if (creatorSwipe != null && creatorSwipe.onTouchEvent(event)) {
            android.view.MotionEvent cancel = android.view.MotionEvent.obtain(event);    // the swipe is not also a tap on the video
            cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
            return true;
        }
        return super.dispatchTouchEvent(event);
    }


    // ---- share, save, report, hide -----------------------------------------------------------------------------------

    private void openShare(TemplateAreaScreen.TemplateData data) {
        ShareSheet sheet = new ShareSheet(this, data.getTemplateId(), data.getTemplateTitle(), TemplateLink.pageOf(data.getTemplateId()));
        sheet.action(R.drawable.baseline_save_alt_24, R.string.share_save, () -> saveVideo(data));
        String me = TemplateApi.viewer(this);
        if (me == null || !me.equalsIgnoreCase(data.getTemplateAuthor())) {
            sheet.action(R.drawable.baseline_flag_24, R.string.share_report, () -> report(data));
            sheet.action(R.drawable.baseline_not_interested_24, R.string.share_not_interested, this::hideCurrentTemplate);
        }
        sheet.show();
    }

    /** The template's video goes to the phone's Movies folder; the system downloads it and shows how far it is. */
    private void saveVideo(TemplateAreaScreen.TemplateData data) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 0);
            android.widget.Toast.makeText(this, R.string.share_save_allow, android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        try {
            String title = data.getTemplateTitle() == null ? "" : data.getTemplateTitle().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").trim();
            if (title.length() > 60) title = title.substring(0, 60).trim();
            android.app.DownloadManager.Request request = new android.app.DownloadManager.Request(android.net.Uri.parse(data.getTemplateVideoLink()))
                    .setTitle(title.isEmpty() ? "OpenEditz" : title)
                    .setMimeType("video/mp4")
                    .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_MOVIES, "OpenEditz/" + (title.isEmpty() ? data.getTemplateId() : title) + ".mp4");
            request.allowScanningByMediaScanner();
            ((android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(request);
            android.widget.Toast.makeText(this, R.string.share_saving, android.widget.Toast.LENGTH_LONG).show();
        } catch (RuntimeException e) {      // no link, or no storage to write to
            android.widget.Toast.makeText(this, R.string.share_save_failed, android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void report(TemplateAreaScreen.TemplateData data) {
        if (!requireLogin(I18n.t("Please login to report this template"))) return;
        AssetDetailSheet.askReport(this, R.string.template_report_what, (reason, note) ->
                TemplateApi.report(this, data.getTemplateId(), reason, note, new TemplateApi.ApiCallback<Boolean>() {
                    @Override public void onSuccess(Boolean sent) { LoggingManager.LogToToast(TemplatePreviewActivity.this, getString(R.string.assets_report_thanks)); }
                    @Override public void onError(String message) { LoggingManager.LogToToast(TemplatePreviewActivity.this, message); }
                }));
    }

    /** The pages already made show the newest share count (the app the link was sent to is on top by then). */
    private final TemplateApi.StateListener shareListener = id -> {
        if (mediaViewPager == null) return;
        RecyclerView pages = (RecyclerView) mediaViewPager.getChildAt(0);
        for (int i = 0; i < pages.getChildCount(); i++) {
            int position = pages.getChildViewHolder(pages.getChildAt(i)).getAdapterPosition();
            if (position < 0 || position >= dataList.size() || !dataList.get(position).getTemplateId().equalsIgnoreCase(id)) continue;
            TemplateApi.overlay(this, dataList.get(position));
            ((TextView) pages.getChildAt(i).findViewById(R.id.shareCount)).setText("" + dataList.get(position).getShareCount());
        }
    };

    /** Asks, then hides the template on this phone and closes the preview (the list underneath drops its card). */
    private void hideCurrentTemplate() {
        int position = mediaViewPager.getCurrentItem();
        if (position < 0 || position >= dataList.size()) return;
        final TemplateAreaScreen.TemplateData data = dataList.get(position);
        String title = data.getTemplateTitle();
        String name = title == null || title.trim().isEmpty() ? getString(R.string.template_hide_fallback_name) : title.trim();
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.template_hide_title, name))
                .setMessage(R.string.template_hide_message)
                .setPositiveButton(R.string.template_hide_confirm, (dialog, which) -> {
                    com.vanvatcorporation.doubleclips.helper.HiddenTemplates.getInstance(this).hide(data);
                    finish();
                })
                .setNegativeButton(R.string.assets_cancel, null)
                .show();
    }

    private void setupSpecificEdit() {


        // ===========================       COMMENT ZONE       ====================================
        commentsAreaScreen = (CommentsAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_template_comments, null);
        commentLayout.addView(commentsAreaScreen);
        commentsAreaScreen.onPickAttachments = () -> {
            android.content.Intent pick = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            pick.setType("*/*");
            pick.putExtra(android.content.Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*", "audio/*"});
            pick.putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true);
            commentFilePicker.launch(pick);
        };
        // ===========================       COMMENT ZONE       ====================================


        // ===========================       COMMENT ZONE       ====================================

        commentsAreaScreen.onClose.add(() -> {


        });
        commentsAreaScreen.onOpen.add(() -> {
            TemplateAreaScreen.TemplateData data = adapter.getTemplateData(mediaViewPager.getCurrentItem());
            commentsAreaScreen.fetchComments(data);
        });


        // ===========================       COMMENT ZONE       ====================================


    }



    void adjustMaximumAspectRatio(int width, int height, SurfaceView previewSurfaceView)
    {
        DisplayMetrics displayMetrics = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getMetrics(displayMetrics);
        // Extract width and height in pixels
        int displayWidth = displayMetrics.widthPixels;
        int displayHeight = displayMetrics.heightPixels;

        int[] res = AlgorithmHelper.calculateTargetRatio(displayWidth, displayHeight, width, height);

        ViewGroup.LayoutParams surfaceParams = previewSurfaceView.getLayoutParams();
        surfaceParams.width = res[0];
        surfaceParams.height = res[1];
        previewSurfaceView.setLayoutParams(surfaceParams);
    }


    private void loadMoreVideos() {
        if (templatePager != null) templatePager.loadNext();
    }

    /** The template on this page came on screen: tell the server (it counts once per viewer per 30 minutes). */
    private void reportView(int position) {
        if (position < 0 || position >= dataList.size()) return;
        String id = dataList.get(position).getTemplateId();
        if (viewReported.add(id)) TemplateApi.postView(this, id);
    }

    void setupMediaPlayer(int position) {


        try {
            mediaLoadingIcon.setVisibility(View.VISIBLE);
            View view = Objects.requireNonNull(((RecyclerView) mediaViewPager.getChildAt(0)).findViewHolderForAdapterPosition(position)).itemView;
            SurfaceView surfaceView = view.findViewById(R.id.previewSurfaceView);
            ImageView thumbnailView = view.findViewById(R.id.thumbnailView);
            TextView durationClipCount = view.findViewById(R.id.durationClipCount);
            bindActiveStrip(view.findViewById(R.id.templateStrip));

            SurfaceView previousSurfaceView = exoPlayer.getVideoSurfaceView();
            if(previousSurfaceView != null) {
                previousSurfaceView.setVisibility(View.GONE);
            }
            exoPlayer.setVideoSurfaceView(surfaceView);
            exoPlayer.getVideoSurfaceView().setVisibility(View.VISIBLE);

            ImageView previousThumbnailView = exoPlayer.getThumbnailView();
            if(previousThumbnailView != null) {
                previousThumbnailView.setVisibility(View.VISIBLE);
            }
            exoPlayer.setThumbnailView(thumbnailView);


            CacheDataSource.Factory cacheDataSourceFactory =
                    new CacheDataSource.Factory()
                            .setCache(getSimpleCache())
                            .setUpstreamDataSourceFactory(new DefaultHttpDataSource.Factory())
                            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR);

            MediaSource mediaSource = new ProgressiveMediaSource.Factory(cacheDataSourceFactory)
                    .createMediaSource(MediaItem.fromUri(dataList.get(position).getTemplateVideoLink()));

            exoPlayer.getExoPlayer().setMediaSource(mediaSource);
            exoPlayer.getExoPlayer().setVolume(1);


            // Add listener for errors
            exoPlayer.getExoPlayer().addListener(new Player.Listener() {
                @Override
                public void onPlayerError(@NonNull PlaybackException error) {
                    LoggingManager.LogToToast(TemplatePreviewActivity.this, error.getMessage());
                    mediaLoadingIcon.setVisibility(View.VISIBLE);
                }

                @Override
                public void onPlaybackStateChanged(int state) {
                    if (state == Player.STATE_READY) {
                        // Equivalent to MediaPlayer's onPrepared
                        // Player is ready to start playback
                        durationClipCount.setText(DateHelper.convertTimestampToMMSSFormat(exoPlayer.getExoPlayer().getDuration()));
                        dataList.get(position).setTemplateDuration(exoPlayer.getExoPlayer().getDuration());
                        TemplateTimelineStripView page = view.findViewById(R.id.templateStrip);
                        if (page != null && (page.getInfo() == null || page.getInfo().timeline == null) && !dataList.get(position).hasTimeline()) {
                            page.setInfo(TemplateTimelineInfo.legacy(dataList.get(position), exoPlayer.getExoPlayer().getDuration() / 1000.0));
                        }

                        mediaLoadingIcon.setVisibility(View.GONE);
                        mediaPlaybackErrorIcon.setVisibility(View.GONE);
                    }
                    if (state == Player.STATE_BUFFERING) {
                        mediaLoadingIcon.setVisibility(View.VISIBLE);
                        mediaPlaybackErrorIcon.setVisibility(View.GONE);
                    }
                    if (state == Player.STATE_IDLE) {
                        mediaPlaybackErrorIcon.setVisibility(View.GONE);
                        mediaLoadingIcon.setVisibility(View.VISIBLE);
                    }
                }

                @Override
                public void onVideoSizeChanged(VideoSize videoSize) {
                    Player.Listener.super.onVideoSizeChanged(videoSize);
                    adjustMaximumAspectRatio(videoSize.width, videoSize.height, surfaceView);
                }

                @Override
                public void onRenderedFirstFrame() {
                    exoPlayer.getThumbnailView().setVisibility(View.GONE);
                }

                // The view is reported when the page is selected (reportView); completion-based views are a later idea.

            });

            exoPlayer.getExoPlayer().setAudioAttributes(
                    new AudioAttributes.Builder()
                            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                            .setUsage(C.USAGE_MEDIA)
                            .build(),
                    true
            );


            // Prepare and play
            exoPlayer.getExoPlayer().prepare();
            exoPlayer.getExoPlayer().setPlayWhenReady(true);


        } catch (Exception e) {
            LoggingManager.LogExceptionToNoteOverlay(this, e);
        }

    }

    public void resumePlayer() {
        try {
            if (exoPlayer.getExoPlayer() != null) {
                exoPlayer.getExoPlayer().play();
                mediaPausedIcon.setVisibility(View.GONE);

                //mediaLoadingIcon.setVisibility(View.GONE);
            }
        } catch (IllegalStateException e) {
            LoggingManager.LogExceptionToNoteOverlay(this, e);
        }
    }
    public void pausePlayer() {
        try {
            if (exoPlayer.getExoPlayer() != null) {
                exoPlayer.getExoPlayer().pause();
                mediaPausedIcon.setVisibility(View.VISIBLE);
            }
        } catch (IllegalStateException e) {
            LoggingManager.LogExceptionToNoteOverlay(this, e);
        }
    }


    @Override
    public void finish() {
        super.finish();
        stripHandler.removeCallbacks(stripTicker);
        activeStrip = null;

        if (exoPlayer.getExoPlayer() != null) {
            exoPlayer.release();
        }
        leaveCache();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        com.vanvatcorporation.doubleclips.helper.CreatorApi.removeListener(followListener);
        TemplateApi.removeStateListener(shareListener);
        if (exoPlayer.getExoPlayer() != null) {
            exoPlayer.release();
        }
        leaveCache();
    }

    @Override
    protected void onPause() {
        super.onPause();
        stripHandler.removeCallbacks(stripTicker);
        pausePlayer();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (activeStrip != null) { stripHandler.removeCallbacks(stripTicker); stripHandler.post(stripTicker); }
        resumePlayer();
    }









    /** Likes need an account; the old dialog, shown once, instead of a silent no-op. */
    private boolean requireLogin(String message) {
        if (TemplateApi.viewer(this) != null) return true;
        new AlertDialog.Builder(this).setTitle(R.string.login_required).setMessage(message).create().show();
        return false;
    }

    /**
     * Like / unlike: the screen answers instantly, the request carries the wanted state (so a retry or a double tap cannot
     * undo itself), and the server's numbers then replace ours: no local +1 / -1 arithmetic left to drift.
     */
    private void setLike(VideoAdapter.VideoViewHolder holder, TemplateAreaScreen.TemplateData data, boolean want) {
        final boolean before = data.isLiked;
        final int heartBefore = data.getHeartCount();
        data.isLiked = want;
        data.setHeartCount(Math.max(0, heartBefore + (want == before ? 0 : (want ? 1 : -1))));
        updateHeartUI(holder, data);

        TemplateApi.setLike(this, data.getTemplateId(), want, new TemplateApi.ApiCallback<TemplateApi.State>() {
            @Override public void onSuccess(TemplateApi.State state) {
                state.applyTo(data);
                updateHeartUI(holder, data);
                updateBookmarkUI(holder, data);
            }
            @Override public void onError(String message) {
                data.isLiked = before;
                data.setHeartCount(heartBefore);
                updateHeartUI(holder, data);
                LoggingManager.LogToToast(TemplatePreviewActivity.this, message);
            }
        });
    }

    private void setBookmark(VideoAdapter.VideoViewHolder holder, TemplateAreaScreen.TemplateData data, boolean want) {
        final boolean before = data.isBookmarked;
        final int bookmarkBefore = data.getBookmarkCount();
        data.isBookmarked = want;
        data.setBookmarkCount(Math.max(0, bookmarkBefore + (want == before ? 0 : (want ? 1 : -1))));
        updateBookmarkUI(holder, data);

        TemplateApi.setBookmark(this, data.getTemplateId(), want, new TemplateApi.ApiCallback<TemplateApi.State>() {
            @Override public void onSuccess(TemplateApi.State state) {
                state.applyTo(data);
                updateHeartUI(holder, data);
                updateBookmarkUI(holder, data);
            }
            @Override public void onError(String message) {
                data.isBookmarked = before;
                data.setBookmarkCount(bookmarkBefore);
                updateBookmarkUI(holder, data);
                LoggingManager.LogToToast(TemplatePreviewActivity.this, message);
            }
        });
    }

    public class VideoAdapter extends RecyclerView.Adapter<VideoAdapter.VideoViewHolder> {
        private List<TemplateAreaScreen.TemplateData> templateData;

        public VideoAdapter(List<TemplateAreaScreen.TemplateData> templateData) {
            this.templateData = templateData;
        }

        @NonNull
        @Override
        public VideoViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.pager_template_preview_component, parent, false);
            return new VideoViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull VideoViewHolder holder, int position) {
            // SurfaceView is prepared here, but ExoPlayer will be attached in Activity

            TemplateAreaScreen.TemplateData data = templateData.get(position);

//            setupMediaPlayer(position);



            Executors.newSingleThreadExecutor().execute(() -> {
                try {
                    Bitmap thumbnailBitmap = data.getCacheThumbnailBitmap(holder.itemView.getContext());

                    if(thumbnailBitmap != null)
                    {
                        holder.itemView.post(() -> {
                            holder.thumbnailView.setImageBitmap(thumbnailBitmap);
                        });
                    }
                } catch (Exception e) {
                    LoggingManager.LogExceptionToNoteOverlay(holder.itemView.getContext(), e);
                }
            });




            holder.usernameText.setText("@" + data.getTemplateAuthor());
            ImageView avatar = holder.itemView.findViewById(R.id.creatorAvatar);
            com.vanvatcorporation.doubleclips.helper.CreatorAvatars.load(avatar, data.getTemplateAuthor());
            avatar.setContentDescription(getString(R.string.creator_open_page, data.getTemplateAuthor()));
            View.OnClickListener openPage = v -> CreatorActivity.open(TemplatePreviewActivity.this, data.getTemplateAuthor());
            avatar.setOnClickListener(openPage);
            holder.usernameText.setOnClickListener(openPage);
            paintFollowButton(holder.itemView, data.getTemplateAuthor());
            holder.replacementClipCount.setText("" + data.getTemplateClipCount());

            holder.heartCount.setText("" + data.getHeartCount());//NumberHelper.abbreviateNumber(Random.Range(1, 80000000))); // data.clipCount
            holder.commentCount.setText("" + Math.max(data.getCommentCount(), data.getComments().size()));//NumberHelper.abbreviateNumber(Random.Range(1, 300000))); // data.clipCount
            holder.bookmarkCount.setText("" + data.getBookmarkCount());//NumberHelper.abbreviateNumber(Random.Range(1, 500000))); // data.clipCount

            // 1. Initial State - Heart
            updateHeartUI(holder, data);

            // 2. Initial State - Bookmark
            updateBookmarkUI(holder, data);


            holder.heartButton.setOnClickListener(v -> {
                if (!requireLogin(I18n.t("Please login to like this template"))) return;
                setLike(holder, data, !data.isLiked);
            });

            holder.commentButton.setOnClickListener(v -> {
                commentsAreaScreen.open();
            });

            holder.bookmarkButton.setOnClickListener(v -> {
                if (!requireLogin(I18n.t("Please login to bookmark this template"))) return;
                setBookmark(holder, data, !data.isBookmarked);
            });


            ((TextView) holder.itemView.findViewById(R.id.shareCount)).setText("" + data.getShareCount());
            holder.itemView.findViewById(R.id.shareButton).setOnClickListener(v -> openShare(data));

            holder.previewSurfaceView.setOnClickListener(v -> {
                if(exoPlayer.getExoPlayer() != null) {
                    if (exoPlayer.getExoPlayer().isPlaying())
                        pausePlayer();
                    else
                        resumePlayer();
                }
            });



            // The template's timeline for the strip: drawn from the clip count first, replaced when the real one arrives.
            TemplateTimelineStripView strip = holder.itemView.findViewById(R.id.templateStrip);
            if (strip != null) {
                strip.setInfo(TemplateTimelineInfo.legacy(data, 0));
                if (data.hasTimeline()) {
                    final android.content.Context appContext = holder.itemView.getContext().getApplicationContext();
                    Executors.newSingleThreadExecutor().execute(() -> {
                        try {
                            TemplateTimelineInfo info = TemplateTimelineLoader.load(appContext, data);
                            holder.itemView.post(() -> {
                                if (holder.getAdapterPosition() != position) return; // the page was recycled
                                strip.setInfo(info);
                                holder.replacementClipCount.setText(info.slots.size() + " clips");
                            });
                        } catch (java.io.IOException | RuntimeException e) {
                            // keep the clip-count strip; the template still works as an old one
                            android.util.Log.w("TemplateStrip", "timeline not loaded: " + e.getMessage());
                        }
                    });
                }
            }

            // Rabbit (OpenGL, the template's timeline) or Turtle (FFmpeg, the template's command): the user chooses, like Desktop.
            holder.itemView.findViewById(R.id.useTemplateButton).setOnClickListener(v ->
                    TemplateEnginePicker.show(TemplatePreviewActivity.this, data));

            // "Edit template": the author shared the project itself; it opens as it is, nothing to fill in first.
            View edit = holder.itemView.findViewById(R.id.editTemplateButton);
            edit.setVisibility(data.getTemplateProjectLink().isEmpty() ? View.GONE : View.VISIBLE);
            edit.setOnClickListener(v -> {
                pausePlayer();
                com.vanvatcorporation.doubleclips.helper.TemplateProjectOpener.open(TemplatePreviewActivity.this, data);
            });
        }

        @Override
        public int getItemCount() {
            return templateData.size();
        }

        public TemplateAreaScreen.TemplateData getTemplateData(int position) {
            return templateData.get(position);
        }

        public class VideoViewHolder extends RecyclerView.ViewHolder {


            ImageView thumbnailView;
            SurfaceView previewSurfaceView;
            TextView usernameText, replacementClipCount, durationClipCount;
            TextView heartCount, commentCount, bookmarkCount;
            ImageButton heartButton, commentButton, bookmarkButton;

            public VideoViewHolder(@NonNull View itemView) {
                super(itemView);
                thumbnailView = itemView.findViewById(R.id.thumbnailView);
                previewSurfaceView = itemView.findViewById(R.id.previewSurfaceView);
                usernameText = itemView.findViewById(R.id.usernameText);
                replacementClipCount = itemView.findViewById(R.id.replacementClipCount);
                durationClipCount = itemView.findViewById(R.id.durationClipCount);
                heartCount = itemView.findViewById(R.id.heartCount);
                commentCount = itemView.findViewById(R.id.commentCount);
                bookmarkCount = itemView.findViewById(R.id.bookmarkCount);

                heartButton = itemView.findViewById(R.id.heartButton);
                commentButton = itemView.findViewById(R.id.commentButton);
                bookmarkButton = itemView.findViewById(R.id.bookmarkButton);


            }
        }
        }

        private void updateHeartUI(VideoAdapter.VideoViewHolder holder, TemplateAreaScreen.TemplateData data) {
            holder.heartCount.setText("" + data.getHeartCount());
            if (data.isLiked) {
                holder.heartButton.setImageResource(R.drawable.baseline_favorite_24);
                holder.heartButton.setColorFilter(holder.itemView.getContext().getColor(R.color.red));
            } else {
                holder.heartButton.setImageResource(R.drawable.baseline_favorite_border_24);
                holder.heartButton.setColorFilter(holder.itemView.getContext().getColor(R.color.white));
            }
        }

        private void updateBookmarkUI(VideoAdapter.VideoViewHolder holder, TemplateAreaScreen.TemplateData data) {
            holder.bookmarkCount.setText("" + data.getBookmarkCount());
            if (data.isBookmarked) {
                holder.bookmarkButton.setImageResource(R.drawable.baseline_bookmark_24);
                holder.bookmarkButton.setColorFilter(holder.itemView.getContext().getColor(R.color.ios_yellow));
            } else {
                holder.bookmarkButton.setImageResource(R.drawable.baseline_bookmark_border_24);
                holder.bookmarkButton.setColorFilter(holder.itemView.getContext().getColor(R.color.white));
            }
        }

}
