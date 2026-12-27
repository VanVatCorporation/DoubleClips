package com.vanvatcorporation.doubleclips.activities;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import com.vanvatcorporation.doubleclips.KeyframeClipboard;
import com.vanvatcorporation.doubleclips.KeyframeCut;
import com.vanvatcorporation.doubleclips.AudioDuck;
import com.vanvatcorporation.doubleclips.MediaLinks;
import com.vanvatcorporation.doubleclips.AudioDenoise;
import com.vanvatcorporation.doubleclips.AudioFx;
import com.vanvatcorporation.doubleclips.AudioPitch;
import com.vanvatcorporation.doubleclips.AnimStrength;
import com.vanvatcorporation.doubleclips.ClipEndSnap;
import com.vanvatcorporation.doubleclips.ClipTimeMap;
import com.vanvatcorporation.doubleclips.EffectStyleLoader;

import static com.vanvatcorporation.doubleclips.FFmpegEdit.runAnyCommand;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.PorterDuff;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.core.content.res.ResourcesCompat;

import com.arthenica.ffmpegkit.Log;
import com.arthenica.ffmpegkit.Statistics;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.annotations.Expose;

import com.vanvatcorporation.doubleclips.KeyframeChannels;
import com.vanvatcorporation.doubleclips.FFmpegEdit;
import com.vanvatcorporation.doubleclips.FXCommandEmitter;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.ClipAnimation;
import com.vanvatcorporation.doubleclips.ClipAnimationAssets;
import com.vanvatcorporation.doubleclips.ClipAnimationLoader;
import com.vanvatcorporation.doubleclips.SharedPackage;
import com.vanvatcorporation.doubleclips.ClipAnimationPacks;
import com.vanvatcorporation.doubleclips.ClipMask;
import com.vanvatcorporation.doubleclips.ClipMaskResolver;
import com.vanvatcorporation.doubleclips.OpenGLEdit;
import com.vanvatcorporation.doubleclips.activities.editing.AnimationPackDialog;
import com.vanvatcorporation.doubleclips.activities.editing.AnimationPicker;
import com.vanvatcorporation.doubleclips.activities.editing.BaseEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.editing.ClipEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.editing.ClipEffectPicker;
import com.vanvatcorporation.doubleclips.activities.editing.MaskEditController;
import com.vanvatcorporation.doubleclips.activities.editing.MaskEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.editing.ClipsEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.editing.ClipCropWindow;
import com.vanvatcorporation.doubleclips.activities.editing.EffectEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.editing.ProjectFilesEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.editing.TextEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.editing.Scene3dEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.editing.TransitionEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.editing.VideoPropertiesEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.ChromaKey;
import com.vanvatcorporation.doubleclips.PreviewEngine;
import com.vanvatcorporation.doubleclips.activities.editing.ChromaEditController;
import com.vanvatcorporation.doubleclips.activities.editing.ChromaEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.editing.MotionEditController;
import com.vanvatcorporation.doubleclips.activities.editing.PanelClips;
import com.vanvatcorporation.doubleclips.activities.editing.AudioEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.editing.MotionEditSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.ClipMotionBlur;
import com.vanvatcorporation.doubleclips.MotionTrackApply;
import com.vanvatcorporation.doubleclips.activities.editing.MotionTrackWindow;
import com.vanvatcorporation.doubleclips.ClipOpticalFlow;
import com.vanvatcorporation.doubleclips.ProjectGson;
import com.vanvatcorporation.doubleclips.AssetLibrary;
import com.vanvatcorporation.doubleclips.FolderImport;
import com.vanvatcorporation.doubleclips.TextFonts;
import com.vanvatcorporation.doubleclips.assets.AssetTarget;
import com.vanvatcorporation.doubleclips.assets.AssetsSheet;
import com.vanvatcorporation.drivekit.AssetKind;
import com.vanvatcorporation.doubleclips.TextRasterizer;
import com.vanvatcorporation.doubleclips.TextStyle;
import com.vanvatcorporation.doubleclips.TextStyleInterop;
import com.vanvatcorporation.doubleclips.UnknownKeysHolder;
import com.vanvatcorporation.doubleclips.commands.TransformGestureCommand;
import com.vanvatcorporation.doubleclips.impl.NavigationIconLayout;
import com.vanvatcorporation.doubleclips.impl.TrackReorderController;
import com.vanvatcorporation.doubleclips.impl.MaskGizmoView;
import com.vanvatcorporation.doubleclips.impl.PreviewGizmoView;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.commands.CommandManager;
import com.vanvatcorporation.doubleclips.commands.CombineClipsCommand;
import com.vanvatcorporation.doubleclips.ClipCombiner;
import com.vanvatcorporation.doubleclips.commands.AddClipCommand;
import com.vanvatcorporation.doubleclips.commands.CloseTrackGapsCommand;
import com.vanvatcorporation.doubleclips.commands.DeleteTrackCommand;
import com.vanvatcorporation.doubleclips.commands.DuplicateTrackCommand;
import com.vanvatcorporation.doubleclips.commands.MuteTrackCommand;
import com.vanvatcorporation.doubleclips.voiceover.VoiceoverController;
import com.vanvatcorporation.doubleclips.voiceover.VoiceoverLiveClipView;
import com.vanvatcorporation.doubleclips.voiceover.VoiceoverReference;
import com.vanvatcorporation.doubleclips.commands.AddClipsCommand;
import com.vanvatcorporation.doubleclips.commands.DeleteClipsCommand;
import com.vanvatcorporation.doubleclips.commands.MoveTrackCommand;
import com.vanvatcorporation.doubleclips.commands.MoveClipsCommand;
import com.vanvatcorporation.doubleclips.commands.DeleteClipCommand;
import com.vanvatcorporation.doubleclips.commands.SplitClipCommand;
import com.vanvatcorporation.doubleclips.commands.FreezeFrameCommand;
import com.vanvatcorporation.doubleclips.commands.BatchCommand;
import com.vanvatcorporation.doubleclips.commands.base.CommandUtils;
import com.vanvatcorporation.doubleclips.constants.Constants;
import com.vanvatcorporation.doubleclips.ClipProcessingTracker;
import com.vanvatcorporation.doubleclips.ReverseManager;
import com.vanvatcorporation.doubleclips.PreviewMedia;
import com.vanvatcorporation.doubleclips.PreviewMediaManager;
import com.vanvatcorporation.doubleclips.ReverseMap;
import com.vanvatcorporation.doubleclips.MarqueeSelection;
import com.vanvatcorporation.doubleclips.ClipGrouping;
import com.vanvatcorporation.doubleclips.commands.GroupClipsCommand;
import com.vanvatcorporation.doubleclips.commands.PasteTrackCommand;
import com.vanvatcorporation.doubleclips.ReverseWav;
import com.vanvatcorporation.doubleclips.commands.ClipPropertyCommand;
import com.vanvatcorporation.doubleclips.helper.AutoSave;
import com.vanvatcorporation.doubleclips.helper.EdgeScrollSpeed;
import com.vanvatcorporation.doubleclips.helper.ClipGroupMath;
import com.vanvatcorporation.doubleclips.helper.ClipSplitMath;
import com.vanvatcorporation.doubleclips.helper.DateHelper;
import com.vanvatcorporation.doubleclips.helper.FrameHelper;
import com.vanvatcorporation.doubleclips.helper.GsonHelper;
import com.vanvatcorporation.doubleclips.helper.IOHelper;
import com.vanvatcorporation.doubleclips.helper.IOImageHelper;
import com.vanvatcorporation.doubleclips.helper.ImageHelper;
import com.vanvatcorporation.doubleclips.helper.MimeHelper;
import com.vanvatcorporation.doubleclips.helper.ParserHelper;
import com.vanvatcorporation.doubleclips.helper.StringFormatHelper;
import com.vanvatcorporation.doubleclips.impl.AppCompatActivityImpl;
import com.vanvatcorporation.doubleclips.ClipCurve;
import com.vanvatcorporation.doubleclips.impl.ClipCurveView;
import com.vanvatcorporation.doubleclips.impl.ImageGroupView;
import com.vanvatcorporation.doubleclips.impl.WaveformBandView;
import com.vanvatcorporation.doubleclips.impl.ProcessingBadgeView;
import com.vanvatcorporation.doubleclips.impl.TrackFrameLayout;
import com.vanvatcorporation.doubleclips.impl.java.RunnableImpl;
import com.vanvatcorporation.doubleclips.manager.LoggingManager;
import com.vanvatcorporation.doubleclips.utils.AudioUtils;
import com.vanvatcorporation.doubleclips.utils.BackgroundBrushDialog;
import com.vanvatcorporation.doubleclips.utils.BackgroundRemover;
import com.vanvatcorporation.doubleclips.utils.VideoMaskGenerator;
import com.vanvatcorporation.doubleclips.utils.TimelineUtils;

import org.rajawali3d.view.SurfaceView;

import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

public class EditingActivity extends AppCompatActivityImpl {


    //List<Track> trackList = new ArrayList<>();
    public Timeline timeline = new Timeline();
    MainAreaScreen.ProjectData properties;
    VideoSettings settings;

    private LinearLayout timelineTracksContainer, trackInfoLayout;
    private TimelineRulerView rulerContainer;
    private RelativeLayout timelineWrapper, editingZone, previewZone, editingToolsZone, outerPreviewViewGroup, pausedCanvasAlertPanel;
    private HorizontalScrollView timelineScroll, rulerScroll;
    private ScrollView timelineVerticalScroll, trackInfoVerticalScroll;
    private TextView currentTimePosText, durationTimePosText, textCanvasControllerInfo;
    private ImageButton addNewTrackButton;
    private FrameLayout previewViewGroup;
    private ImageButton playPauseButton, snapshotButton, undoButton, redoButton, backButton, settingsButton;
    private Button exportButton;
    private TimelineRenderer timelineRenderer;
    private ChromaEditSpecificAreaScreen chromaEditSpecificAreaScreen;
    private ChromaEditController chromaController;
    private MotionEditSpecificAreaScreen motionEditSpecificAreaScreen; // the Motion panel (toolbar: Motion): optical flow + motion blur
    private MotionEditController motionController;
    private com.vanvatcorporation.doubleclips.activities.editing.SpeedPanel speedPanel; // toolbar: Speed (curve, smooth slow-mo, velocity effects)
    private com.vanvatcorporation.doubleclips.activities.editing.ColorPanel colorPanel; // toolbar: Adjust (colour grading)
    private java.util.function.Consumer<Uri> colorFilePicked;
    /** The Adjust panel's files: a .cube LUT, or a picture to match. */
    private final ActivityResultLauncher<Intent> colorFileLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                java.util.function.Consumer<Uri> then = colorFilePicked;
                colorFilePicked = null;
                if (then != null && result.getResultCode() == Activity.RESULT_OK && result.getData() != null && result.getData().getData() != null)
                    then.accept(result.getData().getData());
            });
    private AudioEditSpecificAreaScreen audioEditSpecificAreaScreen; // the Audio panel (toolbar: Audio): gain, pan, L/R volume, fades

    private TrackFrameLayout addNewTrackBlankTrackSpacer;

    private TextEditSpecificAreaScreen textEditSpecificAreaScreen;
    private Scene3dEditSpecificAreaScreen scene3dEditSpecificAreaScreen;
    private EffectEditSpecificAreaScreen effectEditSpecificAreaScreen;
    private MaskEditSpecificAreaScreen maskEditSpecificAreaScreen; // the clip mask panel (toolbar: Mask)
    private MaskEditController maskController;
    private TransitionEditSpecificAreaScreen transitionEditSpecificAreaScreen;
    private ClipsEditSpecificAreaScreen clipsEditSpecificAreaScreen;
    private ClipEditSpecificAreaScreen clipEditSpecificAreaScreen;
    private VideoPropertiesEditSpecificAreaScreen videoPropertiesEditSpecificAreaScreen;
    private ProjectFilesEditSpecificAreaScreen projectFilesEditSpecificAreaScreen;



    private HorizontalScrollView toolbarDefault, toolbarClip, toolbarTrack, toolbarClips;



    private int trackCount = 0;
    private static final int TRACK_HEIGHT = 100;
    private static final float MIN_CLIP_DURATION = 0.1f; // in seconds
    public static int pixelsPerSecond = 100;

    public static int previewAvailableWidth, previewAvailableHeight;

    public static int centerOffset;
    int currentTimelineEnd = 0; // Keep a variable that tracks the furthest X position of any clip


    float currentTime = 0f; // seconds


    static TransitionClip selectedKnot = null;
    public static Clip selectedClip = null;
    public static Track selectedTrack = null;

    static ArrayList<Clip> selectedClips = new ArrayList<>();
    boolean isClipSelectMultiple;
    boolean getClipSelectMultiple() { return isClipSelectMultiple;}
    void setClipSelectMultiple(boolean value) {
        isClipSelectMultiple = value;

        // Convert from selectedClip to selectedClips
        if(value && (selectedClip != null))
            selectingClip(selectedClip, true, false);

        // Convert from selectedClips to selectedClip
        if(!value && (selectedClips != null && !selectedClips.isEmpty() && selectedClips.get(0) != null))
            selectingClip(selectedClips.get(0), true, false);
    }

    static CommandManager actionManager = new CommandManager();

    // ---- Group edit state: multi-select drag, clipboard copy / cut / paste ----
    /** In a multi-selection, the clip tapped last. Only this one shows trim handles. */
    private Clip lastPickedClip = null;
    /** Clips marked by Cut. They are only MOVED when the cut is pasted (see pasteCut). */
    private final List<Clip> pendingCut = new ArrayList<>();
    /** The exact clipboard text Cut wrote, so Paste can tell the clipboard still holds that cut. */
    private String pendingCutPayload = null;
    private static final float CUT_ALPHA = 0.45f;
    /** Same JSON layout as the project file (only @Expose fields), so what is copied is what is saved. */
    private final Gson clipboardGson = GsonHelper.createExposeOnlyGson();
    private final Handler edgeScrollHandler = new Handler(Looper.getMainLooper());
    private Runnable edgeScrollTick = null;



    private ScaleGestureDetector scaleDetector;
    private float scaleFactor = 1f;
    private float MIN_SCALE_FACTOR = 0.01f; // 0.05 before
    private float MAX_SCALE_FACTOR = 32f; // 8 before
    private int basePixelsPerSecond = 100;
    private float currentTimeBeforeScrolling = -1;




    Handler playheadHandler = new Handler(Looper.getMainLooper());
    Runnable updatePlayhead = new Runnable() {
        @Override
        public void run() {
//            if (mediaPlayer != null && mediaPlayer.isPlaying()) {
//                int currentPositionMs = mediaPlayer.getCurrentPosition();
//                float currentSeconds = currentPositionMs / 1000f;
//
//                int newScrollX = (int) (currentSeconds * pixelsPerSecond);
//                timelineScroll.scrollTo(newScrollX, 0);
//
//                playheadHandler.postDelayed(this, 16); // ~60fps
//            }
        }
    };
    private boolean isPlaying = false;

    // ---- Voiceover (voiceover package): a take records while the timeline plays past its end ----
    private VoiceoverController voiceover;
    private VoiceoverLiveClipView voiceoverLive;
    private boolean voiceoverRecording;
    private float voiceoverSavedFps = -1f;
    private boolean voiceoverSavedReverse;
    private Runnable voiceoverPermissionGranted;
    private final ActivityResultLauncher<String> micPermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                Runnable next = voiceoverPermissionGranted;
                voiceoverPermissionGranted = null;
                if (granted && next != null) next.run();
                else if (!granted) LoggingManager.LogToToast(this, getString(R.string.voiceover_permission_denied));
            });
    private boolean isPlayingInReverse = false;
    private boolean keepPlayingWhenClipSelected = false;
    private float previewFpsRuntime = -1f;
    private static int thumbnailAudioBarWidth = 1, thumbnailAudioBarGap = 0;
    private Handler playbackHandler = new Handler(Looper.getMainLooper());
    private Runnable playbackLoop;
    /** The running playback tick (display-refresh driven). Null when not playing. */
    private Choreographer.FrameCallback playbackFrameCallback;



    FFmpegEdit.FfmpegRenderQueue previewRenderQueue = new FFmpegEdit.FfmpegRenderQueue();


    @SuppressLint("Range")
    public static String getFileName(ContentResolver contentResolver, Uri uri) {
        String result = null;
        if (uri.getScheme().equals("content")) {
            Cursor cursor = contentResolver.query(uri, null, null, null, null);
            try {
                if (cursor != null && cursor.moveToFirst()) {
                    result = cursor.getString(cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME));
                }
            } finally {
                cursor.close();
            }
        }
        if (result == null) {
            result = uri.getPath();
            int cut = result.lastIndexOf('/');
            if (cut != -1) {
                result = result.substring(cut + 1);
            }
        }
        return result;
    }
    public String getFileName(Uri uri) {
        return getFileName(getContentResolver(), uri);
    }
    int getCurrentTimeInX()
    {
        return getTimeInX(currentTime);
    }
    int getTimeInX(float time)
    {
        return (int) (centerOffset + time * pixelsPerSecond);
    }

    // ---- Link media (media a project only points at, which is gone or changed) -------------------------------------------
    private LinkMediaDialog linkMediaDialog;
    private final ActivityResultLauncher<Intent> linkMediaFileLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (linkMediaDialog != null && result.getResultCode() == Activity.RESULT_OK && result.getData() != null)
                    linkMediaDialog.filePicked(result.getData().getData());
            });
    private final ActivityResultLauncher<Intent> linkMediaFolderLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (linkMediaDialog != null && result.getResultCode() == Activity.RESULT_OK && result.getData() != null)
                    linkMediaDialog.folderPicked(result.getData().getData());
            });

    /** Opens the Link media dialog when the project has lost media; cancelling it keeps the project open and it shows again next load. */
    private void showLinkMediaIfNeeded() {
        if (properties == null || isFinishing()) return;
        linkMediaDialog = LinkMediaDialog.showIfNeeded(this, properties.getProjectPath(), new LinkMediaDialog.Host() {
            @Override public void pickMediaFile() {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                linkMediaFileLauncher.launch(i);
            }
            @Override public void pickMediaFolder() {
                linkMediaFolderLauncher.launch(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE));
            }
        }, this::afterMediaRelinked);
    }

    /**
     * The project's "copy imported media" switch. Off: what is copied stays in Clips, new imports are pointers. On: every valid pointer is
     * copied into Clips now (a lost one stays a pointer). The copying runs in the background.
     */
    private void applyCopyImportsSetting(boolean copy) {
        MediaLinks links = MediaLinks.of(properties.getProjectPath());
        if (links.copyImports() == copy) return;
        if (!copy) { links.setCopyImports(false); return; }
        LoggingManager.LogToToast(this, getString(R.string.copying_linked_media));
        new Thread(() -> {
            int[] result = links.setCopyImports(true);
            runOnUiThread(() -> {
                if (result[0] > 0) afterMediaRelinked();
                LoggingManager.LogToToast(this, result[1] > 0 ? getString(R.string.copied_linked_media_left, result[0], result[1])
                        : getString(R.string.copied_linked_media, result[0]));
            });
        }, "media-links-copy").start();
    }

    // ------------------------------------  live editing  ------------------------------------

    /** Editing together with others on the local network, or null. See LiveEditing. */
    LiveEditing live;

    MainAreaScreen.ProjectData project() { return properties; }
    boolean isPlayingNow() { return isPlaying; }
    /** The preview was let go (the app was in the background): it comes back when the user taps Resume. */
    private boolean isPreviewPaused() { return pausedCanvasAlertPanel.getVisibility() == View.VISIBLE; }
    float playhead() { return currentTime; }
    List<Clip> liveSelection() { return currentSelection(); }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (!timelineLoaded) return true;       // the project is still being read: nothing to edit yet
        if (live != null) live.touch(event);
        autoSave.touch(event);
        return super.dispatchTouchEvent(event);
    }

    /** A dialog over the editor (crop, motion tracking...) takes the window's focus: what it does isn't finished yet. */
    private final AutoSave autoSave = new AutoSave(this,
            () -> !hasWindowFocus() || (this.voiceover != null && this.voiceover.isRecording()), this::saveIfChanged);
    private String lastSaved;
    private final com.vanvatcorporation.doubleclips.helper.FreezeWatch freezeWatch = new com.vanvatcorporation.doubleclips.helper.FreezeWatch(this);

    /** The project's file was read into {@link #timeline}. Before that nothing may be written: an empty timeline would replace the real one. */
    private boolean timelineLoaded;

    /** The end of auto-save's wait: most touches change nothing, then nothing is written. The files are written in the background. */
    private void saveIfChanged() {
        if (!timelineLoaded || timeline == null || properties == null || settings == null) return;
        if (live != null) { saveNow(); return; }
        final Timeline.Snapshot now = Timeline.snapshot(timeline, properties, settings);
        if (now.content().equals(lastSaved)) return;
        final Context app = getApplicationContext();
        Timeline.WRITER.execute(() -> {
            final boolean worked = now.write(app);
            runOnUiThread(() -> {
                if (worked) lastSaved = now.content();
                else if (!isDestroyed()) {
                    LoggingManager.LogToToast(this, getString(R.string.auto_save_failed));
                    autoSave.edited();      // tried again after the next wait
                }
            });
        });
    }

    /** What there is to do once {@link #timeline} is there. */
    private Runnable timelineLoadedActions;

    /** Reads the project in the background: a long one took a moment in which the screen didn't answer. */
    private void readTimeline() {
        final Context app = getApplicationContext();
        new Thread(() -> {
            Timeline read = null;
            RuntimeException problem = null;
            try { read = Timeline.loadRawTimeline(app, properties); }
            catch (RuntimeException e) { problem = e; }
            final Timeline raw = read;
            final RuntimeException failure = problem;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (failure != null) {          // left as it is: opening it empty would end in saving it empty
                    LoggingManager.LogToPersistentDataPath(this, LoggingManager.getStackTraceFromException(failure));
                    new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.project_unreadable).setCancelable(false)
                            .setPositiveButton(android.R.string.ok, (d, w) -> finish()).show();
                    return;
                }
                timeline = Timeline.loadTimeline(this, this, raw);
                timelineLoaded = true;
                timelineLoadedActions.run();
            });
        }, "project-reader").start();
    }

    /** Writes the project now, if it was read at all. */
    private void saveNow() {
        if (timelineLoaded) Timeline.saveTimeline(this, timeline, properties, settings);
    }

    /**
     * Live editing: the timeline becomes {@code rows} (each track with the clips it holds now), in place. {@code redraw} are the clips
     * that are new or whose fields were just written: only their views are built again, and a clip that is selected stays selected.
     */
    void showLiveTracks(java.util.LinkedHashMap<Track, List<Clip>> rows, List<Clip> redraw, boolean canvasSizeChanged, boolean frameRateChanged, int oldFrameRate) {
        java.util.Set<Clip> staying = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (List<Clip> clips : rows.values()) staying.addAll(clips);
        for (Clip clip : timeline.getAllClips()) if (!staying.contains(clip)) detachClipUi(clip);
        for (Track track : new ArrayList<>(timeline.tracks)) {
            if (rows.containsKey(track)) continue;
            if (selectedTrack == track) { deselectingTrack(); selectedTrack = null; }
            if (track.viewRef != null) timelineTracksContainer.removeView(track.viewRef);
            if (trackInfoLayout.getChildCount() >= 2) trackInfoLayout.removeView(trackInfoLayout.getChildAt(trackInfoLayout.getChildCount() - 2));
            trackCount--;
        }
        timeline.tracks.clear();
        int at = 0;
        for (java.util.Map.Entry<Track, List<Clip>> row : rows.entrySet()) {
            Track track = row.getKey();
            List<Clip> clips = new ArrayList<>(row.getValue());
            track.clips.clear();                                 // the same list: views and undo steps may hold it
            track.clips.addAll(clips);
            timeline.tracks.add(track);
            if (track.viewRef == null) { track.viewRef = addNewTrackUi(); track.viewRef.trackInfo = track; }
            if (timelineTracksContainer.getChildAt(at) != track.viewRef) {
                timelineTracksContainer.removeView(track.viewRef);
                timelineTracksContainer.addView(track.viewRef, at);
            }
            at++;
        }
        timeline.reloadTrackIndex();
        for (Clip clip : redraw) clip.keyframes.reassignKeyframes(settings.frameRate);
        timeline.reassignClips(settings.frameRate);
        timeline.recalculateDuration();
        for (Clip clip : redraw) {
            attachClipUi(timeline.tracks.get(clip.trackIndex), clip);
            if (clip != selectedClip && !selectedClips.contains(clip)) continue;
            clip.select();
            refreshHandlesWhenLaidOut(clip);
        }
        if (trackReorder != null) trackReorder.refresh();
        refreshTrackLabels();
        refreshMuteButton();
        afterGroupEdit();
        if (canvasSizeChanged || frameRateChanged) {
            if (isPreviewPaused()) {                             // in the background: the preview is built when the user comes back
                if (canvasSizeChanged) fitPreviewCanvas();
                if (frameRateChanged) previewFpsRuntime = settings.frameRate;
            } else onVideoSettingsChanged(canvasSizeChanged, frameRateChanged, oldFrameRate);
        }
    }

    /** Live editing: the preview shows what others changed. {@code rebuild}: clips, files or sound changed, not just where things are. */
    void refreshLivePreview(boolean rebuild) {
        if (timelineRenderer == null || isPreviewPaused()) return;
        if (!rebuild && timelineRenderer.hasGpuPreview()) { timelineRenderer.renderNow(currentTime); timelineRenderer.refreshGizmo(); return; }
        timeline.reassignClips(settings.frameRate);
        timelineRenderer.buildTimeline(timeline, properties, settings, this, previewViewGroup, textCanvasControllerInfo);
        previewViewGroup.post(() -> { if (timelineRenderer != null && !isPreviewPaused()) timelineRenderer.updateTime(currentTime, true); });
    }

    /** Live editing: clips or files came or went. */
    void syncLiveMedia() {
        refreshProcessingLabels();
        if (previewMedia != null) previewMedia.sync(timeline.getAllClips(), settings.isUseProxyPreview());
        if (reverseManager != null) reverseManager.syncAll();
    }

    /** Live editing: a file this phone lacked is here: the clips that use it draw themselves again. */
    void liveMediaArrived(String name) {
        for (Track track : timeline.tracks) for (Clip clip : new ArrayList<>(track.clips)) {
            if (!name.equals(clip.getClipName())) continue;
            attachClipUi(track, clip);
            if (clip == selectedClip || selectedClips.contains(clip)) { clip.select(); refreshHandlesWhenLaidOut(clip); }
        }
        afterGroupEdit();
        syncLiveMedia();
        if (projectFilesEditSpecificAreaScreen != null) projectFilesEditSpecificAreaScreen.reloadingProject();
    }

    /** Some lost media got linked: the clips read their file again. */
    private void afterMediaRelinked() {
        refreshProcessingLabels();
        if (previewMedia != null && timeline != null) previewMedia.sync(timeline.getAllClips(), settings.isUseProxyPreview());
        if (reverseManager != null) reverseManager.syncAll();
        regeneratingTimelineRenderer();
        if (projectFilesEditSpecificAreaScreen != null) projectFilesEditSpecificAreaScreen.reloadingProject();
    }

    private ActivityResultLauncher<Intent> filePickerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    Intent data = result.getData();
                    // Check if multiple files are selected

                    if (data.getClipData() != null) {
                        int count = data.getClipData().getItemCount();
                        Uri[] uris = new Uri[count];
                        for (int i = 0; i < count; i++) {
                            uris[i] = data.getClipData().getItemAt(i).getUri();
                        }
                        processingMultiPreview(uris);
                    } else if (data.getData() != null) {
                        // Single file selected
                        Uri fileUri = data.getData();
                        // Process the file URI
                        parseFileIntoWorkPathAndAddToTrack(fileUri, 0);
                    }
                }
            }
    );

    float parseFileIntoWorkPathAndAddToTrack(Uri uri, float offsetTime)
    {

        if(uri == null) return offsetTime;
        if(selectedTrack == null) return offsetTime;
        String filename = getFileName(uri);
        String clipPath = IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY, filename);
        // "Keep the original where it is": a project that doesn't copy imports only gets a pointer to the file (see MediaLinks), when
        // the picked document has a path to point at; otherwise (a cloud file, the photo picker) it is copied as always.
        com.vanvatcorporation.doubleclips.MediaLinks mediaLinks = com.vanvatcorporation.doubleclips.MediaLinks.of(properties.getProjectPath());
        boolean pointer = false;
        if (!mediaLinks.copyImports()) {
            String original = com.vanvatcorporation.doubleclips.MediaLinks.pathFromUri(this, uri);
            if (original != null) {
                filename = mediaLinks.linkIn(new File(original), "", 0);
                clipPath = original;
                pointer = true;
            } else {
                LoggingManager.LogToToast(this, getString(R.string.import_link_unavailable));
            }
        }
        if (!pointer) IOHelper.writeToFileAsRaw(this, clipPath, IOHelper.readFromFileAsRaw(this, getContentResolver(), uri));

        float duration = 3f; // fallback default if needed
        MimeHelper.MimeType mimeType = MimeHelper.getMimeTypeFromUri(this, uri);


        ClipType type;

        if (mimeType.isAudio()) type = ClipType.AUDIO;
        else if (mimeType.isImage()) type = ClipType.IMAGE;
        else if (mimeType.isVideo()) type = ClipType.VIDEO;
        else type = ClipType.EFFECT; // if effect or unknown



        if(type == ClipType.VIDEO || type == ClipType.AUDIO)
            try {
                MediaExtractor extractor = new MediaExtractor();
                extractor.setDataSource(clipPath);



                for (int i = 0; i < extractor.getTrackCount(); i++) {
                    MediaFormat format = extractor.getTrackFormat(i);
                    String trackMime = format.getString(MediaFormat.KEY_MIME);
                    if (trackMime != null) {
                        // For MOV type, it has 2 track, so before this version, this applied to the below ClipType, which turn MOV to audio type
                        //mimeType = trackMime;

                        if (format.containsKey(MediaFormat.KEY_DURATION)) {
                            long d = format.getLong(MediaFormat.KEY_DURATION);
                            duration = d / 1_000_000f; // microseconds to seconds
                            break;
                        }
                    }
                }

                extractor.release();
            } catch (Exception e) {
                LoggingManager.LogExceptionToNoteOverlay(this, e);
            }


        boolean isClipHasAudio = false;
        int width = 0, height = 0;
        // Video check
        if(type == ClipType.VIDEO)
        {
            try {
                MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                retriever.setDataSource(clipPath);

                width = Integer.parseInt(Objects.requireNonNull(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)));
                height = Integer.parseInt(Objects.requireNonNull(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)));

                isClipHasAudio = "yes".equals(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
                retriever.close();
            } catch (Exception e) {
                // Not only IOException: a codec the platform can't read (e.g. ProRes) can leave the size
                // metadata null, which used to escape as a NullPointerException / NumberFormatException.
                LoggingManager.LogExceptionToNoteOverlay(this, e);
            }
        }
        if(type == ClipType.AUDIO)
        {
            // Audio always has audio, of course
            // Add this to fix the noSound icon appear at Audio Clip, which make no sense
            isClipHasAudio = true;
        }
        if(type == ClipType.IMAGE)
        {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true; // Don't load the full bitmap
            BitmapFactory.decodeFile(clipPath, options);
            width = options.outWidth;
            height = options.outHeight;
        }


        if (pointer) mediaLinks.setDuration(filename, duration);
        Clip newClip = new Clip(filename, currentTime + offsetTime, duration, selectedTrack.timelineIndex, type, isClipHasAudio, width, height);


        addClipToTrack(selectedTrack, newClip);

        offsetTime += duration;


        // The preview files of the new clip are made in the background and shown like a reversed copy: its preview sound (always),
        // a compatible copy when MediaCodec can't decode the video, and the video proxy only while "Use proxy" is on.
        if (previewMedia != null) previewMedia.syncClip(newClip, settings.isUseProxyPreview());

        return offsetTime;
    }

    public void addProjectFileMediaToTrack(String filename, String filepath)
    {
        addProjectFileMediaToTrack(filename, filepath, selectedTrack, currentTime, false);
    }

    /** A file being dragged out of the Project files panel (see ProjectFilesEditSpecificAreaScreen). */
    public static final class ProjectFileDrag {
        public final String title, path;
        float startX, startY;
        /** The finger travelled: a press-and-hold that never moved opens the file's menu instead of dropping. */
        public boolean moved;
        public ProjectFileDrag(String title, String path) { this.title = title; this.path = path; }
    }

    /** The whole screen takes the drop: a file dragged from Project files lands on the track and time under the finger. */
    private void installProjectFileDrop() {
        final View root = findViewById(android.R.id.content);
        root.setOnDragListener((v, e) -> {
            if (!(e.getLocalState() instanceof ProjectFileDrag)) return false;
            ProjectFileDrag drag = (ProjectFileDrag) e.getLocalState();
            switch (e.getAction()) {
                case android.view.DragEvent.ACTION_DRAG_STARTED:
                    drag.startX = e.getX();
                    drag.startY = e.getY();
                    return true;
                case android.view.DragEvent.ACTION_DRAG_LOCATION:
                    if (Math.hypot(e.getX() - drag.startX, e.getY() - drag.startY) > 24 * getResources().getDisplayMetrics().density) drag.moved = true;
                    return true;
                case android.view.DragEvent.ACTION_DROP: {
                    int[] origin = new int[2];
                    v.getLocationOnScreen(origin);
                    return dropProjectFile(drag, origin[0] + e.getX(), origin[1] + e.getY());
                }
                default:
                    return true;
            }
        });
    }

    /** The track in the row under the finger, also right of its last clip, where its view has ended. */
    private Track trackAt(float rawX, float rawY) {
        android.graphics.Rect visible = new android.graphics.Rect();
        if (!timelineVerticalScroll.getGlobalVisibleRect(visible) || !visible.contains((int) rawX, (int) rawY)) return null;
        int[] where = new int[2];
        for (Track track : timeline.tracks) {
            if (track.viewRef == null) continue;
            track.viewRef.getLocationOnScreen(where);
            if (rawY >= where[1] && rawY < where[1] + track.viewRef.getHeight()) return track;
        }
        return null;
    }

    /** The blank part of the timeline under the last track; all of it in a new project, which has no track yet. */
    private boolean isUnderLastTrack(float rawX, float rawY) {
        android.graphics.Rect visible = new android.graphics.Rect();
        return trackAt(rawX, rawY) == null && timelineVerticalScroll.getGlobalVisibleRect(visible) && visible.contains((int) rawX, (int) rawY);
    }

    private float timeAt(float rawX) {
        int[] where = new int[2];
        timelineScroll.getLocationOnScreen(where);
        return Math.round(Math.max(0f, (rawX - where[0] + timelineScroll.getScrollX() - centerOffset) / pixelsPerSecond) * 100f) / 100f;
    }

    /** Puts the dragged file on the track under (rawX, rawY) at the time under it; below the last track it makes a new track. */
    private boolean dropProjectFile(ProjectFileDrag drag, float rawX, float rawY) {
        if (!drag.moved || timeline == null) return false;
        Track target = trackAt(rawX, rawY);
        if (target == null && isUnderLastTrack(rawX, rawY)) target = addNewTrack();
        if (target == null || target.viewRef == null) {
            LoggingManager.LogToToast(this, getString(R.string.assets_drop_on_track));
            return false;
        }
        addProjectFileMediaToTrack(drag.title, drag.path, target, timeAt(rawX), true);
        return true;
    }

    public void addProjectFileMediaToTrack(String filename, String filepath, Track targetTrack, float startTime, boolean avoidOverlap)
    {
        if(filepath == null) return;
        if(targetTrack == null) return;
        float duration = 3f; // fallback default if needed

        MimeHelper.MimeType mimeType = MimeHelper.getMimeTypeFromPath(filepath);

        if(mimeType == null) return;


        ClipType type;

        if (mimeType.isAudio()) type = ClipType.AUDIO;
        else if (mimeType.isImage()) type = ClipType.IMAGE;
        else if (mimeType.isVideo()) type = ClipType.VIDEO;
        else type = ClipType.EFFECT; // if effect or unknown



        if(type == ClipType.VIDEO || type == ClipType.AUDIO)
            try {
                MediaExtractor extractor = new MediaExtractor();
                extractor.setDataSource(filepath);



                for (int i = 0; i < extractor.getTrackCount(); i++) {
                    MediaFormat format = extractor.getTrackFormat(i);
                    String trackMime = format.getString(MediaFormat.KEY_MIME);
                    if (trackMime != null) {
                        // For MOV type, it has 2 track, so before this version, this applied to the below ClipType, which turn MOV to audio type
                        //mimeType = trackMime;

                        if (format.containsKey(MediaFormat.KEY_DURATION)) {
                            long d = format.getLong(MediaFormat.KEY_DURATION);
                            duration = d / 1_000_000f; // microseconds to seconds
                            break;
                        }
                    }
                }

                extractor.release();
            } catch (Exception e) {
                LoggingManager.LogExceptionToNoteOverlay(this, e);
            }


        boolean isClipHasAudio = false;
        int width = 0, height = 0;
        // Video check
        if(type == ClipType.VIDEO)
        {
            try {
                MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                retriever.setDataSource(filepath);

                width = Integer.parseInt(Objects.requireNonNull(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)));
                height = Integer.parseInt(Objects.requireNonNull(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)));

                isClipHasAudio = "yes".equals(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
                retriever.close();
            } catch (Exception e) {
                // Not only IOException: a codec the platform can't read (e.g. ProRes) can leave the size
                // metadata null, which used to escape as a NullPointerException / NumberFormatException.
                LoggingManager.LogExceptionToNoteOverlay(this, e);
            }
        }
        if(type == ClipType.AUDIO)
        {
            // Audio always has audio, of course
            // Add this to fix the noSound icon appear at Audio Clip, which make no sense
            isClipHasAudio = true;
        }
        if(type == ClipType.IMAGE)
        {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true; // Don't load the full bitmap
            BitmapFactory.decodeFile(filepath, options);
            width = options.outWidth;
            height = options.outHeight;
        }


        // Not on top of a clip that is already there: it goes after the ones it would overlap.
        boolean pushed = avoidOverlap;
        while (pushed) {
            pushed = false;
            for (Clip other : targetTrack.clips) {
                if (other.startTime < startTime + duration && other.startTime + other.duration > startTime) {
                    startTime = other.startTime + other.duration;
                    pushed = true;
                }
            }
        }

        Clip newClip = new Clip(filename, startTime, duration, targetTrack.timelineIndex, type, isClipHasAudio, width, height);


        addClipToTrack(targetTrack, newClip);

        // Its preview files may not exist yet (a file imported from another project, say): same rules as an import.
        if (previewMedia != null) previewMedia.syncClip(newClip, settings.isUseProxyPreview());
    }

    // ==============       Unsorted feature          =============

    AnimatedProperty currentExportingKeyframes;
    Clip currentExportingClip;
    Track currentExportingTrack;


    private ActivityResultLauncher<Intent> keyframesImportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    Intent data = result.getData();
                    // Check if multiple files are selected

                    if (data.getClipData() != null) {
                        int count = data.getClipData().getItemCount();
                        Uri[] uris = new Uri[count];
                        for (int i = 0; i < count; i++) {
                            uris[i] = data.getClipData().getItemAt(i).getUri();
                        }

                        for (int i = 0; i < uris.length; i++) {
                            try {
                                AnimatedProperty keyframes = GsonHelper.createStrictGson(new String[]{"keyframes"}, AnimatedProperty.class).fromJson(IOHelper.readFromFile(this, getContentResolver(), uris[i]), AnimatedProperty.class);
                                if(selectedClip != null)
                                    selectedClip.importKeyframes(this, keyframes);
                                else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();

                            } catch (JsonParseException e) {
                                new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(e.getMessage()).show();
                            }


                        }
                    } else if (data.getData() != null) {
                        // Single file selected
                        Uri fileUri = data.getData();
                        // Process the file URI
                        try {
                            AnimatedProperty keyframes = GsonHelper.createStrictGson(new String[]{"keyframes"}, AnimatedProperty.class).fromJson(IOHelper.readFromFile(this, getContentResolver(), fileUri), AnimatedProperty.class);
                            if(selectedClip != null)
                                selectedClip.importKeyframes(this, keyframes);
                            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();

                        } catch (JsonParseException e) {
                            new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(e.getMessage()).show();
                        }

                    }

                }
            }
    );
    private ActivityResultLauncher<Intent> keyframesExportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    Intent data = result.getData();
                    // Check if multiple files are selected
                    if(currentExportingKeyframes == null) return;
                    IOHelper.writeToFile(
                            this,
                            getContentResolver(),
                            data.getData(),
                            GsonHelper.createExposeOnlyGson().toJson(currentExportingKeyframes));
                    currentExportingKeyframes = null;
                }
            }
    );
    private ActivityResultLauncher<Intent> clipImportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    Intent data = result.getData();
                    // Check if multiple files are selected

                    if (data.getClipData() != null) {
                        int count = data.getClipData().getItemCount();
                        Uri[] uris = new Uri[count];
                        for (int i = 0; i < count; i++) {
                            uris[i] = data.getClipData().getItemAt(i).getUri();
                        }

                        for (int i = 0; i < uris.length; i++) {
                            try {
                                Clip clip = GsonHelper.createStrictGson(new String[]{"clipName"}, Clip.class).fromJson(IOHelper.readFromFile(this, getContentResolver(), uris[i]), Clip.class);
                                clip.filterNullAfterLoad();
                                if(selectedTrack != null)
                                    addClipToTrack(selectedTrack, clip);
                                else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();

                            } catch (JsonParseException e) {
                                new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(e.getMessage()).show();
                            }


                        }
                    } else if (data.getData() != null) {
                        // Single file selected
                        Uri fileUri = data.getData();
                        // Process the file URI
                        try {
                            Clip clip = GsonHelper.createStrictGson(new String[]{"clipName"}, Clip.class).fromJson(IOHelper.readFromFile(this, getContentResolver(), fileUri), Clip.class);
                            clip.filterNullAfterLoad();
                            if(selectedTrack != null)
                                addClipToTrack(selectedTrack, clip);
                            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();

                        } catch (JsonParseException e) {
                            new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(e.getMessage()).show();
                        }

                    }

                }
            }
    );
    // Animation packs: the picked .zip is validated and installed by ClipAnimationAssets / ClipAnimationPacks.
    private ActivityResultLauncher<Intent> animationPackImportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) return;
                try {
                    // a package bundle (from a package project) is not an animation pack: it installs as a shared package
                    SharedPackage.Info bundle = ClipAnimationAssets.tryImportBundle(this, result.getData().getData());
                    if (bundle != null) {
                        refreshAnimationPickers();
                        new AlertDialog.Builder(this).setTitle(R.string.animation_pack).setMessage(getString(R.string.creator_bundle_installed, bundle.name)).show();
                        return;
                    }
                    ClipAnimationPacks.InstallResult installed = ClipAnimationAssets.importPack(this, result.getData().getData());
                    refreshAnimationPickers();
                    String what = installed.replacedVersion > 0
                            ? I18n.f("Updated \"%s\" (v%d -> v%d).", installed.pack.name, installed.replacedVersion, installed.pack.version)
                            : I18n.f("Installed \"%s\".", installed.pack.name);
                    new AlertDialog.Builder(this).setTitle(R.string.animation_pack).setMessage(what + "\n\n"
                            + I18n.f("%d animation(s) are now in the in / out pickers.", installed.pack.animationCount())).show();
                } catch (ClipAnimationPacks.PackException | ClipAnimationLoader.FormatException e) {
                    new AlertDialog.Builder(this).setTitle(R.string.couldn_t_install_the_pack).setMessage(e.getMessage()).show();
                }
            }
    );
    // Text fonts: the picked .ttf / .otf / .ttc is validated and copied into the project's Fonts folder.
    private ActivityResultLauncher<Intent> fontImportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) return;
                try {
                    String relative = TextFonts.importFont(this, properties.getProjectPath(), result.getData().getData());
                    textEditSpecificAreaScreen.fontImported(relative);
                } catch (java.io.IOException e) {
                    new AlertDialog.Builder(this).setTitle(R.string.couldn_t_import_the_font).setMessage(e.getMessage()).show();
                }
            }
    );
    /** Puts a picked text style's animation on one of the clip's in / out slots (a null id leaves the slot as it is). */
    private void applyStyleAnimation(AnimationClip slot, String animationId)
    {
        if (slot == null || animationId == null) return;
        ClipAnimationAssets.loadAll(this);
        ClipAnimation def = ClipAnimationLoader.get(animationId);
        if (def == null) return; // not installed: leave the slot alone
        slot.type = animationId;
        slot.duration = def.getDefaultDuration();
    }
    private void importFontFile()
    {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"font/ttf", "font/otf", "font/collection", "application/x-font-ttf",
                "application/x-font-otf", "application/vnd.ms-opentype", "application/octet-stream"});
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        fontImportLauncher.launch(Intent.createChooser(intent, I18n.t("Select a font (.ttf, .otf)")));
    }
    private ActivityResultLauncher<Intent> clipExportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    Intent data = result.getData();
                    // Check if multiple files are selected
                    if(currentExportingClip == null) return;
                    IOHelper.writeToFile(
                            this,
                            getContentResolver(),
                            data.getData(),
                            GsonHelper.createExposeOnlyGson().toJson(currentExportingClip));
                    currentExportingClip = null;
                }
            }
    );
    private ActivityResultLauncher<Intent> trackImportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    Intent data = result.getData();
                    // Check if multiple files are selected

                    if (data.getClipData() != null) {
                        int count = data.getClipData().getItemCount();
                        Uri[] uris = new Uri[count];
                        for (int i = 0; i < count; i++) {
                            uris[i] = data.getClipData().getItemAt(i).getUri();
                        }

                        for (Uri uri : uris) {
                            try {
                                Track track = GsonHelper.createStrictGson(new String[]{"timelineIndex"}, Track.class).fromJson(IOHelper.readFromFile(this, getContentResolver(), uri), Track.class);
                                loadExistingTrack(track);

                                timeline.addTrack(track);
                            } catch (JsonParseException e) {
                                new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(e.getMessage()).show();
                            }



                        }
                    } else if (data.getData() != null) {
                        // Single file selected
                        Uri fileUri = data.getData();
                        // Process the file URI
                        try {
                            Track track = GsonHelper.createStrictGson(new String[]{"timelineIndex"}, Track.class).fromJson(IOHelper.readFromFile(this, getContentResolver(), fileUri), Track.class);
                            loadExistingTrack(track);

                            timeline.addTrack(track);
                        } catch (JsonParseException e) {
                            new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(e.getMessage()).show();
                        }
                    }

                }
            }
    );
    private ActivityResultLauncher<Intent> trackExportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    Intent data = result.getData();
                    // Check if multiple files are selected
                    if(currentExportingTrack == null) return;
                    IOHelper.writeToFile(
                            this,
                            getContentResolver(),
                            data.getData(),
                            GsonHelper.createExposeOnlyGson().toJson(currentExportingTrack));
                    currentExportingTrack = null;
                }
            }
    );


    /**
     * Renames a media file of the project to what the user typed, with every clip that uses it (a clip finds its file by its name). One
     * undo step. A name that can't be used changes nothing: the user is told why. Returns whether the file has the wanted name now.
     */
    public boolean renameProjectFile(String oldName, String typed)
    {
        try {
            final String newName = com.vanvatcorporation.doubleclips.helper.MediaRename.typedName(oldName, typed);
            if (newName.equals(oldName)) return true;
            com.vanvatcorporation.doubleclips.helper.MediaRename.rename(properties.getProjectPath(), oldName, newName);
            pointClipsAt(oldName, newName);
            final boolean[] done = {true};          // it is renamed already: putting the command on the stack runs it once
            executeCommand(new TransformGestureCommand("Rename " + oldName,
                    () -> { if (done[0]) done[0] = false; else renameAgain(oldName, newName); },
                    () -> renameAgain(newName, oldName)));
            return true;
        } catch (com.vanvatcorporation.doubleclips.helper.MediaRename.Problem e) {
            LoggingManager.LogToToast(this, getString(e.text, e.detail));
            return false;
        }
    }

    /** Undo / redo of a rename. */
    private void renameAgain(String from, String to)
    {
        try {
            com.vanvatcorporation.doubleclips.helper.MediaRename.rename(properties.getProjectPath(), from, to);
            pointClipsAt(from, to);
            regeneratingTimelineRenderer();
            if (projectFilesEditSpecificAreaScreen != null) projectFilesEditSpecificAreaScreen.reloadingProject();
        } catch (com.vanvatcorporation.doubleclips.helper.MediaRename.Problem e) {
            LoggingManager.LogToToast(this, getString(e.text, e.detail));
        }
    }

    private void pointClipsAt(String oldName, String newName)
    {
        for (Track track : timeline.tracks) {
            for (Clip clip : track.clips) {
                if (!clip.isMedia() || !oldName.equals(clip.clipName)) continue;
                clip.clipName = newName;
                if (com.vanvatcorporation.doubleclips.ReverseMap.cacheName(oldName).equals(clip.reversedCopy))
                    clip.reversedCopy = com.vanvatcorporation.doubleclips.ReverseMap.cacheName(newName);
            }
        }
    }

    /** The clip the open sheet's Name field belongs to. */
    private Clip namedClip;

    /** The Name field was left (or the sheet closes): the clip, and its file, take the name; the old one comes back when they can't. */
    private void commitClipName()
    {
        Clip clip = namedClip;
        if (clip == null) return;
        String typed = clipEditSpecificAreaScreen.clipNameField.getText().toString();
        if (typed.equals(clip.getClipName())) return;
        if (clip.isMedia()) renameProjectFile(clip.getClipName(), typed);
        else clip.clipName = typed;
        clipEditSpecificAreaScreen.clipNameField.setText(clip.getClipName());
    }

    /** How many clips use each project file, by file name: the files panel shows it as "x2" and uses it for "Unused". */
    public Map<String, Integer> projectFileUsage()
    {
        Map<String, Integer> counts = new java.util.HashMap<>();
        for (Track track : timeline.tracks) {
            for (Clip clip : track.clips) {
                if (clip.clipName == null) continue;
                if (clip.type == ClipType.VIDEO || clip.type == ClipType.IMAGE || clip.type == ClipType.AUDIO) {
                    Integer n = counts.get(clip.clipName);
                    counts.put(clip.clipName, n == null ? 1 : n + 1);
                }
            }
        }
        return counts;
    }

    /**
     * Which of these file names the timeline mentions anywhere (as saved), a safety net before an "unused" file is deleted for
     * good: a feature that refers to a file by name without being a clip of it must keep the file.
     */
    public java.util.Set<String> projectFilesMentionedInTimeline(java.util.Collection<String> names)
    {
        java.util.Set<String> mentioned = new java.util.HashSet<>();
        String json = ProjectGson.forSave().toJson(timeline);
        for (String name : names) if (json.contains("\"" + name + "\"")) mentioned.add(name);
        return mentioned;
    }

    // ---- Duplicate / export a copy of a project file (the Media tab's long-press menu) ----------------------------

    private String exportingFileName;
    private final ActivityResultLauncher<Intent> projectFileExportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                String name = exportingFileName;
                exportingFileName = null;
                if (name == null || result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) return;
                final Uri destination = result.getData().getData();
                final File source = com.vanvatcorporation.doubleclips.MediaLinks.resolveFile(properties.getProjectPath(), name);
                Executors.newSingleThreadExecutor().execute(() -> {
                    boolean ok = false;
                    try (java.io.InputStream in = new java.io.FileInputStream(source);
                         java.io.OutputStream out = getContentResolver().openOutputStream(destination)) {
                        if (out != null) {
                            byte[] buffer = new byte[64 * 1024];
                            int n;
                            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
                            ok = true;
                        }
                    } catch (Exception e) {
                        LoggingManager.LogExceptionToNoteOverlay(this, e);
                    }
                    final boolean saved = ok;
                    runOnUiThread(() -> LoggingManager.LogToToast(this, getString(saved ? R.string.media_export_done : R.string.media_export_failed)));
                });
            }
    );

    /** Asks where to save a copy of a project file (the system's "save as" screen), then writes it. A pointer exports its original file. */
    public void exportProjectFileCopy(String name)
    {
        File source = com.vanvatcorporation.doubleclips.MediaLinks.resolveFile(properties.getProjectPath(), name);
        if (!source.isFile()) { LoggingManager.LogToToast(this, getString(R.string.media_file_missing)); return; }
        exportingFileName = name;
        MimeHelper.MimeType kind = MimeHelper.getMimeTypeFromPath(name);
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(kind.isVideo() ? "video/*" : kind.isImage() ? "image/*" : kind.isAudio() ? "audio/*" : "*/*");
        intent.putExtra(Intent.EXTRA_TITLE, new File(name).getName());
        projectFileExportLauncher.launch(intent);
    }

    /** Makes "name copy.ext" next to the file (for a pointer: a real copy of the original, in the same Clips folder). */
    public void duplicateProjectFile(String name)
    {
        final File source = com.vanvatcorporation.doubleclips.MediaLinks.resolveFile(properties.getProjectPath(), name);
        if (!source.isFile()) { LoggingManager.LogToToast(this, getString(R.string.media_file_missing)); return; }
        final File clips = new File(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY));
        final String leaf = new File(name).getName();
        final String folder = name.contains("/") ? name.substring(0, name.lastIndexOf('/')) : "";
        final File dir = folder.isEmpty() ? clips : new File(clips, folder);
        int dot = leaf.lastIndexOf('.');
        final String copyName = (dot > 0 ? leaf.substring(0, dot) + " copy" + leaf.substring(dot) : leaf + " copy");
        Executors.newSingleThreadExecutor().execute(() -> {
            boolean ok = false;
            try {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                File target = uniqueFileIn(dir, copyName);
                try (java.io.InputStream in = new java.io.FileInputStream(source);
                     java.io.OutputStream out = new java.io.FileOutputStream(target)) {
                    byte[] buffer = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
                }
                ok = true;
            } catch (Exception e) {
                LoggingManager.LogExceptionToNoteOverlay(this, e);
            }
            final boolean copied = ok;
            runOnUiThread(() -> {
                LoggingManager.LogToToast(this, getString(copied ? R.string.media_duplicated : R.string.media_duplicate_failed));
                if (projectFilesEditSpecificAreaScreen != null) projectFilesEditSpecificAreaScreen.reloadingProject();
            });
        });
    }

    /** Moves a project file (path inside Clips) to a new path and points every clip that used it at the new path. */
    public boolean moveProjectFile(String oldName, String newName)
    {
        File from = new File(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY, oldName));
        File to = new File(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY, newName));
        com.vanvatcorporation.doubleclips.MediaLinks links = com.vanvatcorporation.doubleclips.MediaLinks.of(properties.getProjectPath());
        if (!from.exists() && links.isLink(oldName)) {          // a pointer: only its name moves
            if (links.nameTaken(newName)) return false;
            links.rename(oldName, newName);
            for (Track track : timeline.tracks)
                for (Clip clip : track.clips)
                    if (oldName.equals(clip.clipName)) clip.clipName = newName;
            PreviewMedia.moveFilesOf(properties.getProjectPath(), oldName, newName);
            actionManager.clearHistory();
            return true;
        }
        if (!from.isFile() || to.exists()) return false;
        File parent = to.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return false;
        if (!from.renameTo(to)) return false;
        for (Track track : timeline.tracks)
            for (Clip clip : track.clips)
                if (oldName.equals(clip.clipName)) clip.clipName = newName;
        // The preview copies are named after the file and are made again when missing.
        PreviewMedia.moveFilesOf(properties.getProjectPath(), oldName, newName);   // the preview files follow into the new folder
        actionManager.clearHistory(); // earlier steps still name the old path
        return true;
    }

    /** I18n.t("Import files to project"): picks files and copies them into the project's Clips folder without touching the timeline. */
    public void importFilesToProject()
    {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"video/*", "image/*", "audio/*"});
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        projectFilesImportLauncher.launch(Intent.createChooser(intent, I18n.t("Import files to project")));
    }

    private final ActivityResultLauncher<Intent> projectFilesImportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) return;
                Intent data = result.getData();
                List<Uri> uris = new ArrayList<>();
                if (data.getClipData() != null) {
                    for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
                } else if (data.getData() != null) {
                    uris.add(data.getData());
                }
                copyIntoProjectClips(uris);
            });

    /** "Import folder to project": every video, image and audio file of a folder and its subfolders, in folders of the same names. */
    public void importFolderToProject()
    {
        projectFolderImportLauncher.launch(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE));
    }

    private final ActivityResultLauncher<Intent> projectFolderImportLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) return;
                final Uri tree = result.getData().getData();
                final String into = projectFilesEditSpecificAreaScreen != null ? projectFilesEditSpecificAreaScreen.currentFolder : "";
                LoggingManager.LogToToast(this, getString(R.string.importing_folder));
                Executors.newSingleThreadExecutor().execute(() -> {
                    final int[] done = FolderImport.run(this, tree, new File(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY)), into);
                    runOnUiThread(() -> {
                        LoggingManager.LogToToast(this, done[0] == 0 && done[1] == 0 ? getString(R.string.import_folder_empty)
                                : done[1] > 0 ? getString(R.string.import_folder_some, done[0], done[1]) : getString(R.string.import_folder_done, done[0]));
                        if (projectFilesEditSpecificAreaScreen != null) projectFilesEditSpecificAreaScreen.reloadingProject();
                    });
                });
            });

    private void copyIntoProjectClips(List<Uri> uris)
    {
        Executors.newSingleThreadExecutor().execute(() -> {
            String into = projectFilesEditSpecificAreaScreen != null ? projectFilesEditSpecificAreaScreen.currentFolder : "";
            File dir = new File(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY), into);
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            int copied = 0;
            for (Uri uri : uris) {
                try {
                    File target = uniqueFileIn(dir, getFileName(uri));
                    try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                         java.io.OutputStream out = new java.io.FileOutputStream(target)) {
                        if (in == null) continue;
                        byte[] buffer = new byte[64 * 1024]; // streamed: a big video doesn't have to fit in memory
                        int n;
                        while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
                    }
                    copied++;
                } catch (Exception e) {
                    LoggingManager.LogExceptionToNoteOverlay(this, e);
                }
            }
            final int total = copied;
            runOnUiThread(() -> {
                LoggingManager.LogToToast(this, total == 1 ? I18n.t("Imported 1 file") : I18n.f("Imported %d files", total));
                if (projectFilesEditSpecificAreaScreen != null) projectFilesEditSpecificAreaScreen.reloadingProject();
            });
        });
    }

    /** A file in {@code dir} named like {@code name}, or "name (1).ext", "name (2).ext"... when that is taken (never overwrites). */
    private static File uniqueFileIn(File dir, String name)
    {
        String safe = new File(name == null || name.isEmpty() ? "file" : name).getName();
        int dot = safe.lastIndexOf('.');
        String stem = dot > 0 ? safe.substring(0, dot) : safe;
        String extension = dot > 0 ? safe.substring(dot) : "";
        File file = new File(dir, safe);
        for (int i = 1; file.exists(); i++) file = new File(dir, stem + " (" + i + ")" + extension);
        return file;
    }

    // ---- Replace file (Project Files) -----------------------------------------------------------
    // Same rules as iOS (ProjectLibrary.replace) and Desktop ("Replace file..."): a file of the same kind takes the old one's
    // place and every clip that used it follows. The same file name overwrites in place; another name is copied in next to the
    // old file and the old file goes once the clips point at the new one. A clip longer than the new file is shortened.

    /** The project file a pick is replacing (the picker answers later). */
    private String replacingFileName;

    private final ActivityResultLauncher<Intent> projectFileReplaceLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                String old = replacingFileName;
                replacingFileName = null;
                if (old == null || result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) return;
                replaceProjectFile(old, result.getData().getData());
            });

    /** Opens the picker for a file to put in place of {@code fileName} (a path inside Clips). */
    public void pickReplacementFor(String fileName)
    {
        replacingFileName = fileName;
        MimeHelper.MimeType kind = MimeHelper.getMimeTypeFromPath(fileName);
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType(kind.isVideo() ? "video/*" : kind.isImage() ? "image/*" : kind.isAudio() ? "audio/*" : "*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        projectFileReplaceLauncher.launch(Intent.createChooser(intent, getString(R.string.replace_file)));
    }

    private static String kindName(MimeHelper.MimeType t) {
        return t.isVideo() ? "video" : t.isImage() ? "image" : t.isAudio() ? "audio" : "other";
    }

    private void replaceProjectFile(String oldName, Uri uri)
    {
        final String projectPath = properties.getProjectPath();
        final boolean useProxy = settings.isUseProxyPreview();
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                MimeHelper.MimeType oldKind = MimeHelper.getMimeTypeFromPath(oldName);
                MimeHelper.MimeType newKind = MimeHelper.getMimeTypeFromUri(this, uri);
                if (!kindName(oldKind).equals(kindName(newKind))) {
                    String k = kindName(oldKind);
                    runOnUiThread(() -> LoggingManager.LogToToast(this, getString(R.string.replace_kind_mismatch, k, k)));
                    return;
                }
                File clipsDir = new File(IOHelper.CombinePath(projectPath, Constants.DEFAULT_CLIP_DIRECTORY));
                File oldFile = new File(clipsDir, oldName);
                File folder = oldFile.getParentFile() != null ? oldFile.getParentFile() : clipsDir;
                String picked = new File(getFileName(uri) == null ? "file" : getFileName(uri)).getName();

                // 1. The new file goes in (into a temporary name first, so a failed copy leaves the old file alone).
                File temporary = new File(folder, ".replace-" + System.nanoTime());
                try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                     java.io.OutputStream out = new java.io.FileOutputStream(temporary)) {
                    if (in == null) throw new java.io.IOException(I18n.t("Couldn't open the picked file."));
                    byte[] buffer = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
                }
                final boolean sameName = picked.equalsIgnoreCase(oldFile.getName());
                File target = sameName ? oldFile : uniqueFileIn(folder, picked);
                if (sameName && oldFile.exists() && !oldFile.delete()) {
                    //noinspection ResultOfMethodCallIgnored
                    temporary.delete();
                    throw new java.io.IOException(I18n.t("Couldn't replace the file."));
                }
                if (!temporary.renameTo(target)) {
                    //noinspection ResultOfMethodCallIgnored
                    temporary.delete();
                    throw new java.io.IOException(I18n.t("Couldn't replace the file."));
                }
                int cut = oldName.lastIndexOf('/');
                final String newName = (cut >= 0 ? oldName.substring(0, cut + 1) : "") + target.getName();

                // 2. What the new file is.
                float sourceDuration = -1f;
                int width = 0, height = 0;
                boolean hasAudio = newKind.isAudio();
                String path = target.getAbsolutePath();
                if (newKind.isVideo() || newKind.isAudio()) {
                    MediaExtractor extractor = new MediaExtractor();
                    try {
                        extractor.setDataSource(path);
                        for (int i = 0; i < extractor.getTrackCount(); i++) {
                            MediaFormat format = extractor.getTrackFormat(i);
                            if (format.containsKey(MediaFormat.KEY_DURATION)) {
                                sourceDuration = Math.max(sourceDuration, format.getLong(MediaFormat.KEY_DURATION) / 1_000_000f);
                            }
                        }
                    } finally { extractor.release(); }
                }
                if (newKind.isVideo()) {
                    MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                    try {
                        retriever.setDataSource(path);
                        String w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
                        String h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                        String r = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                        width = w == null ? 0 : Integer.parseInt(w);
                        height = h == null ? 0 : Integer.parseInt(h);
                        if ("90".equals(r) || "270".equals(r)) { int t = width; width = height; height = t; }
                        hasAudio = "yes".equals(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
                    } catch (Exception ignored) {
                        // a codec the platform can't read: the clips keep their old size
                    } finally {
                        try { retriever.release(); } catch (Exception ignored) { }
                    }
                } else if (newKind.isImage()) {
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(path, options);
                    width = options.outWidth;
                    height = options.outHeight;
                }

                // 3. The old file's preview copies are stale now (proxy video, preview sound).
                //noinspection ResultOfMethodCallIgnored
                PreviewMedia.proxyFile(projectPath, oldName).delete();
                //noinspection ResultOfMethodCallIgnored
                PreviewMedia.audioFile(projectPath, oldName).delete();

                final float source = sourceDuration;
                final int w = width, h = height;
                final boolean audio = hasAudio;
                runOnUiThread(() -> afterFileReplaced(oldName, newName, newKind, source, w, h, audio, useProxy));
            } catch (Exception e) {
                LoggingManager.LogExceptionToNoteOverlay(this, e);
            }
        });
    }

    /** UI thread: every clip that used {@code oldName} plays {@code newName} now. */
    private void afterFileReplaced(String oldName, String newName, MimeHelper.MimeType kind, float source,
                                   int width, int height, boolean hasAudio, boolean useProxy)
    {
        int updated = 0, shortened = 0;
        List<Clip> moved = new ArrayList<>();
        for (Track track : timeline.tracks) {
            for (Clip clip : track.clips) {
                if (!oldName.equals(clip.clipName)) continue;
                clip.clipName = newName;
                if ((kind.isVideo() || kind.isAudio()) && source > 0) {
                    clip.originalDuration = source;
                    if (clip.startClipTrim >= source - 0.1f) clip.startClipTrim = 0;
                    float room = Math.max(0.1f, source - clip.startClipTrim);
                    float sourceUsed = (float) clip.timeMap().sourceOffset(clip.duration);
                    if (sourceUsed > room + 1e-3f) {
                        // keep the clip's speed: its timeline length shrinks with the source it may use
                        clip.duration = Math.max(0.1f, clip.duration * room / Math.max(1e-3f, sourceUsed));
                        shortened++;
                    }
                    clip.endClipTrim = Math.max(0f, source - clip.startClipTrim - (float) clip.timeMap().sourceOffset(clip.duration));
                }
                if (!kind.isAudio() && width > 0 && height > 0) {
                    if (clip.mediaWidth > 0 && clip.mediaHeight > 0) {   // a template's frame: it stays, the new picture is cut to it
                        clip.mediaWidth = width;
                        clip.mediaHeight = height;
                    } else {
                        clip.width = width;
                        clip.height = height;
                    }
                }
                if (kind.isVideo()) clip.isClipHasAudio = hasAudio;
                attachClipUi(track, clip);  // fresh thumbnails / waveform at the new length
                moved.add(clip);
                updated++;
            }
        }
        if (!newName.equals(oldName)) {
            IOHelper.deleteFile(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY, oldName));
        }
        // The file under the clips changed: earlier undo steps may hold the old trims. Same as deleting a file.
        actionManager.clearHistory();
        afterGroupEdit();
        if (previewMedia != null && !moved.isEmpty()) previewMedia.sync(moved, useProxy);
        if (!moved.isEmpty()) regeneratingTimelineRenderer();
        saveNow();
        if (projectFilesEditSpecificAreaScreen != null) projectFilesEditSpecificAreaScreen.reloadingProject();

        String leaf = oldName.substring(oldName.lastIndexOf('/') + 1);
        String text = updated == 0 ? getString(R.string.replaced_file, leaf)
                : getResources().getQuantityString(R.plurals.replaced_in_clips, updated, updated);
        if (shortened > 0) text += getString(R.string.replaced_shortened, shortened);
        LoggingManager.LogToToast(this, text);
    }

    // ---- Blend (iOS BlendPanel / Desktop BlendSection) ------------------------------------------------------------
    // How the clip mixes with what lower tracks drew (com.vanvatcorporation.doubleclips.ClipBlendMode): a grid of the 17 modes,
    // each tile drawn with the mode's own maths; a pick is one undo step and the preview redraws.

    private void showBlendPicker(Clip clip)
    {
        if (clip == null) {
            new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();
            return;
        }
        if (clip.type != ClipType.VIDEO && clip.type != ClipType.IMAGE && clip.type != ClipType.TEXT) {
            LoggingManager.LogToToast(this, getString(R.string.blend_not_for_this_clip));
            return;
        }
        float d = getResources().getDisplayMetrics().density;
        com.vanvatcorporation.doubleclips.ClipBlendMode[] modes = com.vanvatcorporation.doubleclips.ClipBlendMode.values();
        String[] titles = getResources().getStringArray(R.array.blend_mode_titles);
        com.vanvatcorporation.doubleclips.ClipBlendMode current =
                blendClips.mixed(c -> c.blendMode == null ? com.vanvatcorporation.doubleclips.ClipBlendMode.NORMAL : c.blendMode) ? null
                        : clip.blendMode == null ? com.vanvatcorporation.doubleclips.ClipBlendMode.NORMAL : clip.blendMode;

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * d);
        content.setPadding(pad, Math.round(8 * d), pad, 0);
        android.widget.GridLayout grid = new android.widget.GridLayout(this);
        grid.setColumnCount(4);
        content.addView(grid);
        TextView hint = new TextView(this);
        hint.setText(R.string.blend_hint);
        hint.setTextSize(12);
        hint.setAlpha(0.7f);
        hint.setPadding(0, Math.round(10 * d), 0, 0);
        content.addView(hint);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.blend)
                .setView(scroll)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        int tile = Math.round(56 * d);
        for (int i = 0; i < modes.length; i++) {
            final com.vanvatcorporation.doubleclips.ClipBlendMode mode = modes[i];
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            int m = Math.round(4 * d);
            cell.setPadding(m, m, m, m);
            ImageView image = new ImageView(this);
            image.setImageBitmap(blendTile(mode, 48));
            image.setScaleType(ImageView.ScaleType.FIT_XY);
            GradientDrawable frame = new GradientDrawable();
            frame.setCornerRadius(6 * d);
            frame.setStroke(Math.round((mode == current ? 2.5f : 1f) * d), mode == current ? 0xFF4FC3F7 : 0x33FFFFFF);
            image.setBackground(frame);
            int inset = Math.round(3 * d);
            image.setPadding(inset, inset, inset, inset);
            cell.addView(image, new LinearLayout.LayoutParams(tile, tile));
            TextView label = new TextView(this);
            label.setText(i < titles.length ? titles[i] : mode.title);
            label.setTextSize(10);
            label.setGravity(android.view.Gravity.CENTER);
            label.setMaxLines(2);
            cell.addView(label, new LinearLayout.LayoutParams(tile + Math.round(8 * d), LinearLayout.LayoutParams.WRAP_CONTENT));
            cell.setOnClickListener(v -> {
                dialog.dismiss();
                blendClips.each(() -> setBlendMode(blendClips.shown(), mode));
            });
            grid.addView(cell);
        }
        dialog.show();
    }

    /** Sets the clip's blend mode as one undo step; the preview redraws. */
    private void setBlendMode(Clip clip, com.vanvatcorporation.doubleclips.ClipBlendMode mode)
    {
        com.vanvatcorporation.doubleclips.ClipBlendMode before = clip.blendMode;
        com.vanvatcorporation.doubleclips.ClipBlendMode after = mode == com.vanvatcorporation.doubleclips.ClipBlendMode.NORMAL ? null : mode;
        if (before == after) return;
        executeCommand(new ClipPropertyCommand<com.vanvatcorporation.doubleclips.ClipBlendMode>(this, clip, "Blend", before, after, (c, value) -> {
            c.blendMode = value;
            if (timelineRenderer != null) timelineRenderer.updateTime(currentTime, true);
        }));
    }

    /** A picker tile: a warm horizontal ramp below, a cool vertical ramp on top, mixed by {@code mode} (its own maths). */
    private static Bitmap blendTile(com.vanvatcorporation.doubleclips.ClipBlendMode mode, int size)
    {
        int[] px = new int[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float u = x / (float) (size - 1), v = y / (float) (size - 1);
                float[] below = {0.95f - 0.5f * u, 0.55f + 0.3f * u, 0.2f + 0.2f * u};
                float[] top = {0.15f + 0.7f * v, 0.35f + 0.25f * (1 - v), 0.9f - 0.6f * v};
                float[] c = mode.composite(below, top, 1f);
                px[y * size + x] = 0xFF000000 | (Math.round(clamp01(c[0]) * 255) << 16) | (Math.round(clamp01(c[1]) * 255) << 8) | Math.round(clamp01(c[2]) * 255);
            }
        }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888);
    }

    private static float clamp01(float v) { return v < 0f ? 0f : (v > 1f ? 1f : v); }

    public void deleteAllClipWithName(String name)
    {
        for (Track track : timeline.tracks) {
            ArrayList<Clip> deleteClip = new ArrayList<>();
            for (Clip clip : track.clips) {
                if(name.equals(clip.clipName))
                    deleteClip.add(clip);
            }
            for (Clip clip : deleteClip) {
                clip.deleteClip(timeline, this);
                detachClipUi(clip);
                if (selectedClip == clip) selectedClip = null;
            }
        }
        // The media file goes away with these clips, so no undo can bring them back, and steps recorded earlier may
        // still point at them: start a fresh history.
        actionManager.clearHistory();
        afterGroupEdit();
    }
    public void exportSingularKeyframesList(AnimatedProperty data)
    {
        currentExportingKeyframes = data;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.setType("application/json");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_TITLE, "export_keyframes_data.json");
        keyframesExportLauncher.launch(Intent.createChooser(intent, I18n.t("Select Export Keyframes Json Data File")));
    }
    public void importSingularKeyframesList()
    {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("application/json");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        keyframesImportLauncher.launch(Intent.createChooser(intent, I18n.t("Select Import Keyframes Json Data File")));
    }
    public void exportSingularClip(Clip data)
    {
        currentExportingClip = data;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.setType("application/json");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_TITLE, "export_clip_" + data.getClipName() + ".json");
        clipExportLauncher.launch(Intent.createChooser(intent, I18n.t("Select Export Clip Json Data File")));
    }
    public void importAnimationPack()
    {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("*/*");
        // file managers disagree on the zip MIME type, so accept the usual ones
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        animationPackImportLauncher.launch(Intent.createChooser(intent, I18n.t("Select Animation Pack (.zip)")));
    }
    /** The in / out pickers re-read the registry (after a pack was imported or removed). */
    private void refreshAnimationPickers()
    {
        clipEditSpecificAreaScreen.inAnimationPicker.refresh();
        clipEditSpecificAreaScreen.outAnimationPicker.refresh();
        textEditSpecificAreaScreen.inAnimationPicker.refresh();
        textEditSpecificAreaScreen.outAnimationPicker.refresh();
    }

    /**
     * The editor's Assets sheet: the community's assets, live from the server. Video / image / audio and fonts go straight into
     * this project; effects and animation packs are installed in the app (iOS: the Assets sheet next to Files).
     */
    public void openAssetsSheet()
    {
        AssetsSheet.show(this, new AssetTarget() {
            @Override public String projectTitle() { return properties.getProjectTitle(); }

            @Override public String projectPath() { return properties.getProjectPath(); }

            @Override public void onFilesAdded() {
                if (projectFilesEditSpecificAreaScreen != null) projectFilesEditSpecificAreaScreen.reloadingProject();
            }

            @Override public String add(File file, AssetKind kind) throws AssetLibrary.InstallException {
                String line;
                if (kind == AssetKind.FONT) {
                    String relative = AssetLibrary.addFont(EditingActivity.this, properties.getProjectPath(), file);
                    line = getString(R.string.assets_added_font, TextFonts.labelFor(properties.getProjectPath(), relative));
                } else {
                    AssetLibrary.addMedia(properties.getProjectPath(), file);
                    line = getString(R.string.assets_added_media);
                }
                runOnUiThread(() -> {
                    if (projectFilesEditSpecificAreaScreen != null) projectFilesEditSpecificAreaScreen.reloadingProject();
                });
                return line;
            }

            @Override public void onInstalled(AssetKind kind) {
                if (kind == AssetKind.PACK) refreshAnimationPickers();
            }
        });
    }
    public void importSingularClip()
    {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("application/json");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        clipImportLauncher.launch(Intent.createChooser(intent, I18n.t("Select Import Clip Json Data File")));
    }


    public void exportSingularTrack(Track data)
    {
        currentExportingTrack = data;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.setType("application/json");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_TITLE, "export_track_" + data.timelineIndex + ".json");
        trackExportLauncher.launch(Intent.createChooser(intent, I18n.t("Select Export Track Json Data File")));
    }
    public void importSingularTrack()
    {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("application/json");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        trackImportLauncher.launch(Intent.createChooser(intent, I18n.t("Select Import Track Json Data File")));
    }


    // ==============       Unsorted feature          =============







    void processingMultiPreview(Uri[] uris) {
//        AlertDialog.Builder builder = new AlertDialog.Builder(this);
//
//        // Inflate your custom layout
//        LayoutInflater inflater = LayoutInflater.from(this);
//        View dialogView = inflater.inflate(R.layout.popup_processing_preview, null);
//        builder.setCancelable(false);
//        builder.setView(dialogView);
//        builder.setNegativeButton(getText(R.string.alert_processing_without_preview_confirmation),
//                (dialog, which) -> {
//                    // This initial listener might be simple or a placeholder
//                    dialog.dismiss();
//                });
//
//        // Get references to the EditText and Buttons in your custom layout
//        TextView processingText = dialogView.findViewById(R.id.adsDescriptionText);
//        TextView processingDescription = dialogView.findViewById(R.id.processingDescription);
//        ProgressBar previewProgressBar = dialogView.findViewById(R.id.previewProgressBar);
//        TextView processingPercent = dialogView.findViewById(R.id.processingPercent);
//
//        // Create the AlertDialog
//        AlertDialog dialog = builder.create();
//
//        // Already prevent using the setCancelable above
//        //dialog.setCanceledOnTouchOutside(false);
//        // Show the dialog
//        dialog.show();

        // TODO: Find a way to render 2 uncancelable dialog for these commented line of code to work

        ExecutorService service = Executors.newSingleThreadExecutor();
        service.execute(() -> {
            int index = 0;
            AtomicReference<Float> offsetTime = new AtomicReference<>((float) 0);
//            previewProgressBar.setMax(100);
            for (Uri uri : uris) {
                index++;
                int percent = ((index * 100) / uris.length);

                runOnUiThread(() -> {
                    offsetTime.set(parseFileIntoWorkPathAndAddToTrack(uri, offsetTime.get()));
//                    processingText.setText(getString(R.string.processing));
//                    previewProgressBar.setProgress(percent);
//                    processingPercent.setText(percent + "%");
                });
                try {
                    Thread.sleep(200);
                } catch (InterruptedException e) {

                }
//                if(index == uris.length) dialog.dismiss();
            }
        });

    }


    void pickingContent()
    {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true); // Allow multiple
        filePickerLauncher.launch(Intent.createChooser(intent, I18n.t("Select Media")));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);


        properties = (MainAreaScreen.ProjectData) createrBundle.getSerializable("ProjectProperties");

        //settings = new VideoSettings(1280, 720, 30, 30, VideoSettings.FfmpegPreset.MEDIUM, VideoSettings.FfmpegTune.ZEROLATENCY);
        assert properties != null;
        settings = VideoSettings.loadSettings(this, properties);

        if(settings == null)
        {
            settings = new VideoSettings(1366, 768, 30, 30, 30, VideoSettings.FfmpegPreset.MEDIUM, VideoSettings.FfmpegTune.ZEROLATENCY);
        }

        pixelsPerSecond = basePixelsPerSecond;
        previewFpsRuntime = settings.frameRate;


        setContentView(R.layout.layout_editing);
        installProjectFileDrop();
        timelineTracksContainer = findViewById(R.id.timeline_tracks_container);
        trackInfoLayout = findViewById(R.id.trackInfoLayout);

        timelineWrapper = findViewById(R.id.timeline_wrapper);


        editingZone = findViewById(R.id.editingZone);
        previewZone = findViewById(R.id.previewZone);
        editingToolsZone = findViewById(R.id.editingToolsZone);

        currentTimePosText = findViewById(R.id.currentTimePosText);
        durationTimePosText = findViewById(R.id.durationTimePosText);
        textCanvasControllerInfo = findViewById(R.id.textCanvasControllerInfo);

        // Example: Add button to add more tracks
        addNewTrackButton = findViewById(R.id.addTrackButton);
        addNewTrackButton.setOnClickListener(v -> {
            Track track = addNewTrack();
            track.viewRef.trackInfo = track;
        });
        //timelineTracksContainer.addView(addTrackButton);

        previewViewGroup = findViewById(R.id.previewViewGroup);

        ViewGroup.LayoutParams previewViewGroupParams = previewViewGroup.getLayoutParams();
        previewViewGroupParams.width = settings.videoWidth;
        previewViewGroupParams.height = settings.videoHeight;
        previewViewGroup.setLayoutParams(previewViewGroupParams);


        outerPreviewViewGroup = findViewById(R.id.outerPreviewViewGroup);

        outerPreviewViewGroup.post(this::fitPreviewCanvas);
        // The first fit can run before the final layout; refit whenever the available area changes.
        outerPreviewViewGroup.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
            if (r - l != orr - ol || b - t != ob - ot) v.post(this::fitPreviewCanvas);
        });
        // The selection box and the mask outline are placed from the canvas pane's laid-out size.
        previewViewGroup.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
            if (timelineRenderer != null) timelineRenderer.refreshGizmo();
        });

        pausedCanvasAlertPanel = findViewById(R.id.pausedCanvasAlertPanel);
        findViewById(R.id.pausedCanvasAlertResumeButton).setOnClickListener(v -> {
            regeneratingTimelineRenderer();
        });

        playPauseButton = findViewById(R.id.playPauseButton);
        playPauseButton.setOnClickListener(v -> {

            // While a voiceover take runs, the play button ends the take (the same as the record button).
            if (voiceover != null && voiceover.isRecording()) {
                voiceover.stopFromEditor();
                return;
            }

            isPlaying = !isPlaying;

            if (isPlaying) {
                startPlayback();
                playPauseButton.setImageResource(R.drawable.baseline_pause_circle_24);
            } else {
                stopPlayback(true);
            }
        });
        playPauseButton.setOnLongClickListener(v -> {
            regeneratingPreviewThumbnail();
            return true;
        });

        snapshotButton = findViewById(R.id.snapshotButton);
        snapshotButton.setOnClickListener(v -> {
            captureSnapshot();
        });


        undoButton = findViewById(R.id.undoButton);
        undoButton.setEnabled(actionManager.isUndoAvailable());
        undoButton.setOnClickListener(v -> {
            if (actionManager.isUndoAvailable()) {
                actionManager.undo();
            }
        });

        redoButton = findViewById(R.id.redoButton);
        redoButton.setEnabled(actionManager.isRedoAvailable());
        redoButton.setOnClickListener(v -> {
            if (actionManager.isRedoAvailable()) {
                actionManager.redo();
            }
        });
        
        // Set up state change listener to update button states automatically
        actionManager.setStateChangeListener((canUndo, canRedo) -> {
            undoButton.setEnabled(canUndo);
            redoButton.setEnabled(canRedo);
            autoSave.edited();
            refreshJoinButton();   // a command may have changed what sits next to the selected clip
        });
        
        // Initialize button states
        updateUndoRedoButtons();
        
        // Set up command action listener for toast notifications
        actionManager.setCommandActionListener(new CommandManager.CommandActionListener() {
            @Override
            public void onCommandExecuted(CommandUtils.Command command) {
                // Don't show toast for regular executions, only for undo/redo
                if (reverseManager != null) reverseManager.syncAll();
            }

            @Override
            public void onCommandUndone(CommandUtils.Command command) {
                if (reverseManager != null) reverseManager.syncAll();
                showUndoRedoToast(I18n.t("Undo"), I18n.loose(command.toString()), R.drawable.baseline_undo_24);
            }

            @Override
            public void onCommandRedone(CommandUtils.Command command) {
                if (reverseManager != null) reverseManager.syncAll();
                showUndoRedoToast(I18n.t("Redo"), I18n.loose(command.toString()), R.drawable.baseline_redo_24);
            }
        });

        exportButton = findViewById(R.id.exportButton);
        exportButton.setOnClickListener(v -> {
            // Media a project points at that is gone can't be exported: offer to link it instead.
            if (!MediaLinks.of(properties.getProjectPath()).lostLinks().isEmpty()) {
                LoggingManager.LogToToast(this, getString(R.string.export_media_lost));
                showLinkMediaIfNeeded();
                return;
            }
            saveNow();
            Intent intent = new Intent(this, ExportActivity.class);
            intent.putExtra("ProjectProperties", properties);
            intent.putExtra("ProjectSettings", settings);
            intent.putExtra("ProjectTimeline", timeline);
            exportScreenOpened = true;
            startActivity(intent);
        });
        backButton = findViewById(R.id.backButton);
        backButton.setOnClickListener(v -> {
            finish();
        });
        settingsButton = findViewById(R.id.settingsButton);
        settingsButton.setOnClickListener(v -> {
            videoPropertiesEditSpecificAreaScreen.open();
        });




        // Time ruler
        rulerContainer = findViewById(R.id.ruler_container);

        timelineScroll = findViewById(R.id.trackHorizontalScrollView);
        rulerScroll = findViewById(R.id.ruler_scroll);
        timelineScroll.post(() -> {

            centerOffset = timelineScroll.getWidth() / 2;
            timelineScroll.scrollTo(centerOffset, 0);
            updateVisualsWindow();

            // Push centerOffset to ruler so 0s aligns with the centre playhead
            updateRuler(timeline.duration, currentRulerInterval);

            // Add initial track after centerOffset is taken
            //addNewTrack();



            readTimeline();
        });
        timelineLoadedActions = () -> {

            for (Clip clip : timeline.getAllClips())
            {
                clip.keyframes.reassignKeyframes(settings.frameRate);
            }

            // Reversed copies: make the missing ones of flagged clips, drop the unused ones.
            reverseManager = new ReverseManager(() -> properties.getProjectPath(), () -> timeline.getAllClips(),
                    task -> runOnUiThread(task),
                    () -> {
                        autoSave.edited();
                        regeneratingTimelineRenderer(); // the preview now plays the copy
                    },
                    this::onReverseFailed, ClipProcessingTracker.get());
            reverseStatusListener = () -> runOnUiThread(this::refreshReverseStatus);
            ClipProcessingTracker.get().addListener(reverseStatusListener);
            reverseManager.syncAll();

            // The preview files (the sound the preview plays, compatible copies, and - while "Use proxy" is on - the video proxies) are
            // not part of an export, and an imported or older project may lack them: check on EVERY entry and make what is missing in
            // the background, shown like the reversed copies. With "Use proxy" off no video proxy is made.
            previewMedia = new PreviewMediaManager(this, () -> properties.getProjectPath(), previewRenderQueue,
                    ClipProcessingTracker.get(), previewMediaHost);
            previewMedia.sync(timeline.getAllClips(), settings.isUseProxyPreview());

            // Regenerate timeline renderer when timeline finishes loading.
            regeneratingTimelineRenderer();
            refreshProcessingLabels();
            showLinkMediaIfNeeded();
            live = LiveEditing.startIfJoined(this); // opened by "Join on this network"
        };
        timelineScroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
            rulerScroll.scrollTo(timelineScroll.getScrollX(), 0);
            updateVisualsWindow();   // clips coming near the screen get their thumbnails / waveform
            // While playing, the playback tick scrolls the timeline every frame, which fires this every frame. The
            // selection follow-up and the time label don't need 60 updates a second (that is UI-thread time the
            // preview wants); a user scroll, or a paused one, still does everything every time.
            long nowMs = System.nanoTime() / 1_000_000L;
            boolean heavyDue = !isPlaying || nowMs - lastHeavyScrollWorkMs >= HEAVY_SCROLL_WORK_INTERVAL_MS;
            if (heavyDue) lastHeavyScrollWorkMs = nowMs;
            if(selectedClip != null) {
                selectedClip.movePropertiesLayoutAlong(timelineScroll.getScrollX());


                if(heavyDue && (selectedClip.startTime > currentTime || currentTime > selectedClip.startTime + selectedClip.duration))
                {
                    deselectingClip();
                    selectedClip = null;
                }
            }
            else if (heavyDue && selectedTrack != null && selectedClips.isEmpty())
            {
                List<Clip> listClip = selectedTrack.getClipsAtCurrentTime(currentTime);
                if(!listClip.isEmpty())
                    selectingClip(listClip.get(0), true, false);
            }

            if(!isPlaying) {
                float scrolledTo = (timelineScroll.getScrollX()) / (float) pixelsPerSecond;
                // A tap on a keyframe puts the playhead exactly on it, but the scroll position is whole pixels: keep that
                // exact time until the playhead is moved away, or "the keyframe at the playhead" would miss by a pixel.
                if (!Float.isNaN(playheadSnapTime) && Math.abs(scrolledTo - playheadSnapTime) <= 1.5f / pixelsPerSecond) {
                    currentTime = playheadSnapTime;
                } else {
                    // A finger scrub lands on a whole frame (the scroll itself is whole pixels, so at most zoom levels it
                    // can't say which frame it means). Playback is not snapped: it runs smoothly and settles on stop.
                    currentTime = nearestFrameTime(scrolledTo);
                    playheadSnapTime = Float.NaN;
                }
            }
            if (heavyDue) {
                refreshKeyframeKnotHighlight();
                refreshMaskKnotHighlight();
                if (maskController != null) maskController.onPlayheadMoved(); // the open mask panel shows the values at the playhead
                if (chromaController != null) chromaController.onPlayheadMoved(); // so does the Background panel
                if (motionController != null) motionController.onPlayheadMoved();   // and the Motion panel
                if (speedPanel != null) speedPanel.onPlayheadMoved();
                if (colorPanel != null) colorPanel.onPlayheadMoved();
                if (looksPanel != null) looksPanel.onPlayheadMoved();
                if (audioEditSpecificAreaScreen != null) audioEditSpecificAreaScreen.onPlayheadMoved();   // and the Audio panel
                refreshJoinButton();                                                // and the Split button, which says Join on a seam
            }

            // Get time (- centerOffset mean remove the start spacer)
            //float totalSeconds = (timelineScroll.getScrollX()) / (float) pixelsPerSecond;
            if (heavyDue) currentTimePosText.post(() -> currentTimePosText.setText(DateHelper.convertTimestampToMMSSFormat((long) (currentTime * 1000L)) + String.format(".%02d", ((long)((currentTime % 1) * 100)))));

            if(isPlayingInReverse || !isPlaying || previewFpsRuntime != settings.frameRate) {
                timelineRenderer.updateTime(currentTime, true);
            }
        });



        timelineVerticalScroll = findViewById(R.id.trackVerticalScrollView);
        trackInfoVerticalScroll = findViewById(R.id.trackInfoScroll);


        timelineVerticalScroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
            trackInfoVerticalScroll.scrollTo(0, timelineVerticalScroll.getScrollY());
        });



        addNewTrackBlankTrackSpacer = new TrackFrameLayout(this);
        addNewTrackBlankTrackSpacer.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,//ViewGroup.LayoutParams.MATCH_PARENT,
                TRACK_HEIGHT
        ));
        addNewTrackBlankTrackSpacer.setBackgroundColor(Color.parseColor("#222222"));
        addNewTrackBlankTrackSpacer.setPadding(4, 4, 4, 4);
        handleTrackInteraction(addNewTrackBlankTrackSpacer);





        setupPreview();

        setupTimelinePinchAndZoom();

        setupSpecificEdit();

        setupToolbars();

        handleEditZoneInteraction(timelineScroll);
    }
    private void editingMultiple() {
        clipsEditSpecificAreaScreen.open();
    }
    private void editingSpecific(ClipType type) {
        switch (type)
        {
            case TEXT:
                textEditSpecificAreaScreen.open();
                break;
            case EFFECT:
                effectEditSpecificAreaScreen.open();
                break;
            case TRANSITION:
                transitionEditSpecificAreaScreen.open();
                break;
            case SCENE_3D:
                scene3dEditSpecificAreaScreen.open();
                break;
            case VIDEO:
            case IMAGE:
            case AUDIO:
                clipEditSpecificAreaScreen.open();
                break;
        }
    }

    // Bottom Navigation Bar
    private void setupToolbars()
    {
        // ===========================       CRITICAL ZONE       ====================================

        toolbarDefault = (HorizontalScrollView) LayoutInflater.from(this).inflate(R.layout.view_toolbar_default, null);
        RelativeLayout.LayoutParams params = new RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
        editingToolsZone.addView(toolbarDefault, params);

        toolbarTrack = (HorizontalScrollView) LayoutInflater.from(this).inflate(R.layout.view_toolbar_track, null);
        RelativeLayout.LayoutParams paramsTrack = new RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        paramsTrack.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
        editingToolsZone.addView(toolbarTrack, paramsTrack);
        toolbarTrack.setVisibility(View.GONE);

        toolbarClip = (HorizontalScrollView) LayoutInflater.from(this).inflate(R.layout.view_toolbar_clip, null);
        RelativeLayout.LayoutParams paramsClip = new RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        paramsClip.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
        editingToolsZone.addView(toolbarClip, paramsClip);
        toolbarClip.setVisibility(View.GONE);

        toolbarClips = (HorizontalScrollView) LayoutInflater.from(this).inflate(R.layout.view_toolbar_clips, null);
        RelativeLayout.LayoutParams paramsClips = new RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        paramsClips.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
        editingToolsZone.addView(toolbarClips, paramsClips);
        toolbarClips.setVisibility(View.GONE);

        // ===========================       CRITICAL ZONE       ====================================


        // ===========================       DEFAULT ZONE       ====================================


        toolbarDefault.findViewById(R.id.pasteMediaButton).setOnClickListener(v -> handlePaste());
        toolbarDefault.findViewById(R.id.addTrackButton).setOnClickListener(v -> {
            Track track = addNewTrack();
            track.viewRef.trackInfo = track;
        });
        trackReorder = new TrackReorderController(trackInfoLayout, timelineTracksContainer, TRACK_HEIGHT,
                getResources().getDisplayMetrics().density, new TrackReorderController.Host() {
            @Override public int trackCount() { return timeline.tracks.size(); }
            @Override public void onDragStart() { if (isPlaying) stopPlayback(false); }
            @Override public void move(int from, int to) { executeCommand(new MoveTrackCommand(EditingActivity.this, from, to)); }
        });
        reorderTracksButton = toolbarDefault.findViewById(R.id.reorderTracksButton);
        reorderTracksButton.setOnClickListener(v -> toggleTrackReorder());
        toolbarDefault.findViewById(R.id.splitMediaButton).setOnClickListener(v -> splitAtPlayhead(false));
        toolbarDefault.findViewById(R.id.projectFilesViewerButton).setOnClickListener(v -> {
            projectFilesEditSpecificAreaScreen.open();
        });
        toolbarDefault.findViewById(R.id.importTrackButton).setOnClickListener(v -> {
            importSingularTrack();
        });
        toolbarDefault.findViewById(R.id.presetsButton).setOnClickListener(v -> clipPresets.open());
        toolbarClip.findViewById(R.id.savePresetButton).setOnClickListener(v -> {
            if (selectedClip != null) clipPresets.save(java.util.Collections.singletonList(selectedClip));
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();
        });
        toolbarClips.findViewById(R.id.savePresetButton).setOnClickListener(v -> {
            if (selectedClips != null && !selectedClips.isEmpty()) clipPresets.save(new ArrayList<>(selectedClips));
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_clips_first).show();
        });
        toolbarDefault.findViewById(R.id.captionsButton).setOnClickListener(v -> openCaptions());
        toolbarDefault.findViewById(R.id.translateButton).setOnClickListener(v -> openTranslate());
        toolbarClip.findViewById(R.id.captionsButton).setOnClickListener(v -> openCaptions());
        toolbarClips.findViewById(R.id.captionsButton).setOnClickListener(v -> openCaptions());
        toolbarClip.findViewById(R.id.translateButton).setOnClickListener(v -> openTranslate());
        toolbarClips.findViewById(R.id.translateButton).setOnClickListener(v -> openTranslate());
        toolbarDefault.findViewById(R.id.voiceoverButton).setOnClickListener(v -> {
            if (isPlaying && !voiceoverRecording) stopPlayback(false);
            if (voiceover == null) voiceover = new VoiceoverController(createVoiceoverHost());
            voiceover.open();
        });


        // ===========================       DEFAULT ZONE       ====================================



        // ===========================       TRACK ZONE       ====================================


        toolbarTrack.findViewById(R.id.addMediaButton).setOnClickListener(v -> {
            if(selectedTrack != null)
                pickingContent();
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();
        });

        toolbarTrack.findViewById(R.id.addMediaButton).setOnLongClickListener(v -> {
            if(selectedTrack != null) {
                addClipToTrack(selectedTrack, new Clip("3DScene", currentTime, 3f, selectedTrack.timelineIndex, ClipType.SCENE_3D, false, 1366, 768));
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();
            return true;
        });
        toolbarTrack.findViewById(R.id.deleteTrackButton).setOnClickListener(v -> {
            if(selectedTrack != null) confirmDeleteTrack(selectedTrack);
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();
        });
        toolbarTrack.findViewById(R.id.splitMediaButton).setOnClickListener(v -> splitAtPlayhead(false));

        toolbarTrack.findViewById(R.id.addTextButton).setOnClickListener(v -> {

            if(selectedTrack == null) {
                new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();
                return;
            }

            float duration = 3f; // fallback default if needed
            ClipType type = ClipType.TEXT; // if effect or unknown



            Clip newClip = new Clip("TEXT", currentTime, duration, selectedTrack.timelineIndex, type, false, 0, 0);
            newClip.textContent = com.vanvatcorporation.doubleclips.i18n.I18n.t("Simple text");
            newClip.fontSize = 30;
            addClipToTrack(selectedTrack, newClip);
        });
        toolbarTrack.findViewById(R.id.addEffectButton).setOnClickListener(v -> {

            if(selectedTrack == null) {
                new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();
                return;
            }

            float duration = 3f; // fallback default if needed
            ClipType type = ClipType.EFFECT; // if effect or unknown

            Clip newClip = new Clip("EFFECT", currentTime, duration, selectedTrack.timelineIndex, type, false, 0, 0);
            newClip.effect = new EffectTemplate("glitch-pulse", 1.2, 4.0);

            addClipToTrack(selectedTrack, newClip);
        });
        toolbarTrack.findViewById(R.id.copyMediaButton).setOnClickListener(v -> handleCopy(true));
        toolbarTrack.findViewById(R.id.pasteMediaButton).setOnClickListener(v -> handlePaste());
        toolbarTrack.findViewById(R.id.selectAllButton).setOnClickListener(v -> {
            // Todo: Not fully implemented yet. The idea is to remake the whole thing, get the "array" of selected clip is completed
            // now if one clip is move then the whole array move along. Also ghost will be as well


            if(selectedTrack != null) {
                setClipSelectMultiple(true);

                deselectingClip();

                // A clip of a group brings the whole group along, even from other tracks.
                for (Clip clip : ClipGrouping.expand(new ArrayList<>(selectedTrack.clips), timeline.getAllClips(), gc -> gc.groupId)) {
                    selectingClip(clip, true, false);
                }
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();
        });
        toolbarTrack.findViewById(R.id.autoSnapButton).setOnClickListener(v -> {
            if(selectedTrack != null) {
                closeTrackGaps(selectedTrack);
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();
        });
        toolbarTrack.findViewById(R.id.duplicateTrackButton).setOnClickListener(v -> {
            if(selectedTrack != null) duplicateTrack(selectedTrack);
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();
        });
        toolbarTrack.findViewById(R.id.muteTrackButton).setOnClickListener(v -> {
            if(selectedTrack != null) executeCommand(new MuteTrackCommand(this, selectedTrack, !selectedTrack.muted));
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();
        });
        toolbarTrack.findViewById(R.id.importClipButton).setOnClickListener(v -> {
            if(selectedTrack != null) {
                importSingularClip();
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();
        });
        toolbarTrack.findViewById(R.id.exportTrackButton).setOnClickListener(v -> {
            if(selectedTrack != null) {
                exportSingularTrack(selectedTrack);
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();
        });


        // ===========================       TRACK ZONE       ====================================





        // ===========================       CLIP ZONE       ====================================


        toolbarClip.findViewById(R.id.deleteMediaButton).setOnClickListener(v -> {
            if(selectedClip != null) {
                // Use command for undo/redo support
                executeCommand(new DeleteClipCommand(this, selectedClip));
                updateCurrentClipEnd();
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();

        });
        toolbarClip.findViewById(R.id.splitMediaButton).setOnClickListener(v -> {
            Clip[] pair = joinPairAtPlayhead();
            if (pair != null) joinClips(pair[0], pair[1]);
            else splitAtPlayhead(true);
        });
        toolbarClip.findViewById(R.id.cloneMediaButton).setOnClickListener(v -> {
            if(selectedClip != null) {
                Clip cloneClip = new Clip(selectedClip);
                cloneClip.startTime = selectedClip.startTime + selectedClip.duration;
                cloneClip.groupId = null;   // a clone is a new clip, not another member of the group
                if(selectedTrack != null) {
                    // Use command for undo/redo support
                    executeCommand(new AddClipCommand(this, selectedTrack, cloneClip));
                }
                else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_track_first).show();
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();
        });
        toolbarClip.findViewById(R.id.copyMediaButton).setOnClickListener(v -> handleCopy(false));
        toolbarClip.findViewById(R.id.cutMediaButton).setOnClickListener(v -> handleCut());
        toolbarClip.findViewById(R.id.pasteMediaButton).setOnClickListener(v -> handlePaste());
        toolbarClip.findViewById(R.id.copyKeyframesButton).setOnClickListener(v -> handleCopyKeyframes());
        toolbarClip.findViewById(R.id.pasteKeyframesButton).setOnClickListener(v -> handlePasteKeyframes());
        toolbarClip.findViewById(R.id.editMediaButton).setOnClickListener(v -> {
            if(selectedClip != null) {
                editingSpecific(selectedClip.type);
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();
        });
        toolbarClip.findViewById(R.id.maskMediaButton).setOnClickListener(v -> {
            if (maskController != null) maskController.open();
        });
        toolbarClip.findViewById(R.id.cropMediaButton).setOnClickListener(v -> showCropDialog(selectedClip));
        toolbarClip.findViewById(R.id.trackingMediaButton).setOnClickListener(v -> showMotionTracking(selectedClip));
        toolbarClip.findViewById(R.id.freezeMediaButton).setOnClickListener(v -> freezeFrameAtPlayhead());
        toolbarClip.findViewById(R.id.reverseMediaButton).setOnClickListener(v -> {
            if (selectedClip == null) { new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show(); return; }
            onReverseSwitched(!selectedClip.isReverse());
        });
        toolbarClip.findViewById(R.id.mirrorMediaButton).setOnClickListener(v -> showMirrorChoice());
        toolbarClip.findViewById(R.id.rotateMediaButton).setOnClickListener(v -> rotateSelection90());
        toolbarClip.findViewById(R.id.chromaMediaButton).setOnClickListener(v -> {
            if (chromaController != null) chromaController.open();
        });
        toolbarClip.findViewById(R.id.blendMediaButton).setOnClickListener(v -> showBlendPicker(blendClips.shown()));
        toolbarClip.findViewById(R.id.detachAudioButton).setOnClickListener(v -> detachAudioUndoable(selectedClip));
        toolbarClip.findViewById(R.id.audioMediaButton).setOnClickListener(v -> {
            if (audioEditSpecificAreaScreen != null) audioEditSpecificAreaScreen.openForSelection();
        });
        toolbarClip.findViewById(R.id.motionMediaButton).setOnClickListener(v -> {
            if (motionController != null) motionController.open();
        });
        toolbarClip.findViewById(R.id.speedMediaButton).setOnClickListener(v -> {
            if (speedPanel != null) speedPanel.open();
        });
        toolbarClip.findViewById(R.id.adjustMediaButton).setOnClickListener(v -> {
            if (colorPanel != null) colorPanel.open();
        });
        toolbarClip.findViewById(R.id.addKeyframeButton).setOnClickListener(v -> {
            if(selectedClip != null) {
                keyAllAtPlayhead(selectedClip);
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();
        });
        toolbarClip.findViewById(R.id.selectMultipleButton).setOnClickListener(v -> {
            // Todo: Not fully implemented yet. The idea is to remake the whole thing, get the "array" of selected clip is completed
            // now if one clip is move then the whole array move along. Also ghost will be as well

            setClipSelectMultiple(!getClipSelectMultiple());

            //((NavigationIconLayout) toolbarClip.findViewById(R.id.selectMultipleButton)).getIconView().setColorFilter((isClipSelectMultiple ? 0xFFFF0000 : 0xFFFFFFFF), PorterDuff.Mode.SRC_ATOP);
        });
        toolbarClip.findViewById(R.id.restateButton).setOnClickListener(v -> {
            if(selectedClip != null) {
                restateUndoable(java.util.Collections.singletonList(selectedClip));
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();
        });
        toolbarClip.findViewById(R.id.exportClipButton).setOnClickListener(v -> {
            if(selectedClip != null) {
                exportSingularClip(selectedClip);
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();
        });

        // ===========================       CLIP ZONE       ====================================



        // ===========================       CLIPS ZONE       ====================================


        toolbarClips.findViewById(R.id.deleteMediaButton).setOnClickListener(v -> {
            if(selectedClips != null && !selectedClips.isEmpty()) {
                // One undo step; every clip goes back to the track it came from
                executeCommand(new DeleteClipsCommand(this, new ArrayList<>(selectedClips)));
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_clips_first).show();

        });
        toolbarClips.findViewById(R.id.cloneMediaButton).setOnClickListener(v -> {
            if(selectedClips != null && !selectedClips.isEmpty()) {
                // One undo step. Every copy stays on its own clip's track and keeps its place in the group; the group
                // goes right after the selection, pushed further along until it covers no clip.
                List<Clip> group = new ArrayList<>(selectedClips);
                int n = group.size();
                float[] starts = new float[n], durations = new float[n];
                int[] tracks = new int[n];
                for (int i = 0; i < n; i++) {
                    starts[i] = group.get(i).startTime;
                    durations[i] = group.get(i).duration;
                    tracks[i] = group.get(i).trackIndex;
                }
                float[][][] existing = new float[timeline.tracks.size()][][];
                for (int t = 0; t < existing.length; t++) {
                    List<Clip> onTrack = timeline.tracks.get(t).clips;
                    existing[t] = new float[onTrack.size()][];
                    for (int c = 0; c < onTrack.size(); c++)
                        existing[t][c] = new float[]{onTrack.get(c).startTime, onTrack.get(c).startTime + onTrack.get(c).duration};
                }
                float offset = ClipGroupMath.cloneGroupOffset(starts, durations, tracks, existing);
                List<AddClipsCommand.Entry> entries = new ArrayList<>();
                List<Clip> clones = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    Clip cloneClip = new Clip(group.get(i));
                    cloneClip.startTime = starts[i] + offset;
                    clones.add(cloneClip);
                    entries.add(new AddClipsCommand.Entry(cloneClip, tracks[i]));
                }
                // The copies form their own groups: they never join the groups of the originals.
                ClipGrouping.remapForCopy(clones, gc -> gc.groupId, (gc, gid) -> gc.groupId = gid);
                executeCommand(new AddClipsCommand(this, entries));
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_clips_first).show();
        });
        toolbarClips.findViewById(R.id.copyMediaButton).setOnClickListener(v -> handleCopy(false));
        toolbarClips.findViewById(R.id.cutMediaButton).setOnClickListener(v -> handleCut());
        toolbarClips.findViewById(R.id.pasteMediaButton).setOnClickListener(v -> handlePaste());
        toolbarClips.findViewById(R.id.pasteKeyframesButton).setOnClickListener(v -> handlePasteKeyframes());
        toolbarClips.findViewById(R.id.editMediaButton).setOnClickListener(v -> {
            if(!selectedClips.isEmpty())
            {
                editingMultiple();
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clips_first).show();
        });
        toolbarClips.findViewById(R.id.selectMultipleButton).setOnClickListener(v -> {
            // Todo: Not fully implemented yet. The idea is to remake the whole thing, get the "array" of selected clip is completed
            // now if one clip is move then the whole array move along. Also ghost will be as well

            setClipSelectMultiple(!getClipSelectMultiple());

            //((NavigationIconLayout) toolbarClips.findViewById(R.id.selectMultipleButton)).getIconView().setColorFilter((isClipSelectMultiple ? 0xFFFF0000 : 0xFFFFFFFF), PorterDuff.Mode.SRC_ATOP);
        });
        // The panels of one clip, for all selected clips (each says so when none of them suits it).
        clipsTool(R.id.maskMediaButton, () -> { if (maskController != null) maskController.open(); });
        clipsTool(R.id.chromaMediaButton, () -> { if (chromaController != null) chromaController.open(); });
        clipsTool(R.id.blendMediaButton, () -> { blendClips.forget(); showBlendPicker(blendClips.shown()); });
        clipsTool(R.id.audioMediaButton, () -> { if (audioEditSpecificAreaScreen != null) audioEditSpecificAreaScreen.openForSelection(); });
        clipsTool(R.id.adjustMediaButton, () -> { if (colorPanel != null) colorPanel.open(); });
        clipsTool(R.id.speedMediaButton, () -> { if (speedPanel != null) speedPanel.open(); });
        clipsTool(R.id.motionMediaButton, () -> { if (motionController != null) motionController.open(); });
        clipsTool(R.id.animationButton, () -> looksPanel.open(com.vanvatcorporation.doubleclips.activities.editing.LooksPanel.Kind.ANIMATION));
        clipsTool(R.id.effectButton, () -> looksPanel.open(com.vanvatcorporation.doubleclips.activities.editing.LooksPanel.Kind.EFFECT));
        clipsTool(R.id.textStyleButton, () -> {
            textClips.forget();
            List<Clip> texts = textClips.all();
            if (texts.isEmpty()) { LoggingManager.LogToToast(this, getString(R.string.text_style_needs_text)); return; }
            severalTexts = texts;
            textEditSpecificAreaScreen.open();
        });
        toolbarClips.findViewById(R.id.groupClipsButton).setOnClickListener(v -> handleGroup());
        toolbarClips.findViewById(R.id.ungroupClipsButton).setOnClickListener(v -> handleUngroup());
        toolbarClips.findViewById(R.id.joinClipsButton).setOnClickListener(v -> joinSelected());
        toolbarClips.findViewById(R.id.restateButton).setOnClickListener(v -> {
            if(selectedClips != null && !selectedClips.isEmpty()) {
                restateUndoable(new ArrayList<>(selectedClips));
            }
            else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clips_first).show();
        });

        // ===========================       CLIPS ZONE       ====================================
    }

    private void clipsTool(int button, Runnable open) {
        toolbarClips.findViewById(button).setOnClickListener(v -> {
            if (selectedClips.isEmpty()) new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_clips_first).show();
            else open.run();
        });
    }

    /** Every target gets its own copies of {@code source} in place of its keyframes, as ONE undo step. */
    private void replaceKeyframesUndoable(String name, List<Keyframe> source, List<Clip> targets) {
        if (targets.isEmpty()) return;
        final List<Keyframe> keys = new ArrayList<>();
        for (Keyframe k : source) keys.add(k.copy());
        final List<Clip> clips = new ArrayList<>(targets);
        final List<KeyframeSnapshot> before = new ArrayList<>();
        final List<Float> lengths = new ArrayList<>();
        for (Clip clip : clips) {
            before.add(KeyframeSnapshot.of(clip));
            lengths.add(clip.duration);
        }
        final int frameRate = settings.frameRate;
        executeCommand(new TransformGestureCommand(name, () -> {
            for (Clip clip : clips) {
                float length = clip.duration;
                KeyframeClipboard.apply(clip, keys, frameRate);
                keyframesReplaced(clip, length);
            }
        }, () -> {
            for (int i = 0; i < clips.size(); i++) {
                Clip clip = clips.get(i);
                float length = clip.duration;
                before.get(i).restoreInto(clip);
                clip.duration = lengths.get(i);
                keyframesReplaced(clip, length);
            }
        }));
    }

    /** A clip's keyframes were replaced: its block takes the new length when the speed changed, then knots, panels and preview follow. */
    private void keyframesReplaced(Clip clip, float lengthBefore) {
        if (Math.abs(clip.duration - lengthBefore) >= 1e-4f) {
            if (clip.viewRef != null) {
                revalidationClipView(clip);
                clip.viewRef.requestLayout();
            }
            updateCurrentClipEnd();
        }
        keyframesRestored(clip);
    }

    /** "Copy keys": the selected clip's keyframes go on the clipboard, without going through a file. */
    private void handleCopyKeyframes() {
        if (!KeyframeClipboard.canCopy(selectedClip)) {
            LoggingManager.LogToToast(this, getString(R.string.keyframes_none_to_copy));
            return;
        }
        cancelPendingCut();   // the clipboard no longer holds the cut
        putOnClipboard(KeyframeClipboard.toText(selectedClip));
        LoggingManager.LogToToast(this, getString(R.string.keyframes_copied));
    }

    /** "Paste keys": every selected clip gets the copied keyframes in place of its own. */
    private void handlePasteKeyframes() {
        List<Keyframe> keys = KeyframeClipboard.parse(readClipboardText());
        List<Clip> clips = orderedSelection();
        if (keys == null) LoggingManager.LogToToast(this, getString(R.string.keyframes_none_on_clipboard));
        else if (clips.isEmpty()) LoggingManager.LogToToast(this, getString(R.string.you_need_to_pick_a_clip_first));
        else replaceKeyframesUndoable("Paste keyframes", keys, clips);
    }

    /** Resets the clips' properties as ONE undo step; undo gives each clip its properties back. */
    private void restateUndoable(List<Clip> targets) {
        final List<Clip> clips = new ArrayList<>(targets);
        final List<VideoProperties> before = new ArrayList<>();
        for (Clip clip : clips) before.add(new VideoProperties(clip.videoProperties));
        // TODO: Find a way to specifically build only the edited clip. Not entire timeline
        //  this is just for testing. Resource-consuming asf.
        executeCommand(new CommandUtils.GenericCommand(
                () -> {
                    for (int i = 0; i < clips.size(); i++) clips.get(i).videoProperties = new VideoProperties(before.get(i));
                    regeneratingTimelineRenderer();
                },
                () -> {
                    for (Clip clip : clips) clip.restate();
                    regeneratingTimelineRenderer();
                }));
    }

    /** What each panel edits: the selected clip, or every selected clip it suits (they show one that already uses the feature). */
    private final PanelClips.Editor panelEditor = new PanelClips.Editor() {
        @Override public Clip one() { return isClipSelectMultiple ? null : selectedClip; }
        @Override public List<Clip> several() { return isClipSelectMultiple ? new ArrayList<>(selectedClips) : java.util.Collections.emptyList(); }
        @Override public void asOneStep(Runnable edits) { EditingActivity.this.asOneStep(edits); }
    };
    private final PanelClips maskClips = new PanelClips(panelEditor, MaskEditController::supports, Clip::hasMasks);
    private final PanelClips chromaClips = new PanelClips(panelEditor, ChromaEditController::supports, c -> c.chromaKeys != null && !c.chromaKeys.isEmpty());
    private final PanelClips audioClips = new PanelClips(panelEditor, AudioEditSpecificAreaScreen::supports, c -> c.audioDuck || c.audioDenoise);
    private final PanelClips motionClips = new PanelClips(panelEditor, MotionEditController::supports, c -> c.hasOpticalFlow() || c.hasMotionBlur());
    private final PanelClips speedClips = new PanelClips(panelEditor, com.vanvatcorporation.doubleclips.activities.editing.SpeedPanel::supports,
            c -> com.vanvatcorporation.doubleclips.SpeedCurveKeys.read(c) != null);
    private final PanelClips colorClips = new PanelClips(panelEditor, com.vanvatcorporation.doubleclips.activities.editing.ColorPanel::supports, c -> c.colorGrade != null);
    private final PanelClips animationClips = new PanelClips(panelEditor, com.vanvatcorporation.doubleclips.activities.editing.LooksPanel::supports,
            c -> com.vanvatcorporation.doubleclips.activities.editing.LooksPanel.hasAnimation(c, true) || com.vanvatcorporation.doubleclips.activities.editing.LooksPanel.hasAnimation(c, false));
    private final PanelClips effectClips = new PanelClips(panelEditor, com.vanvatcorporation.doubleclips.activities.editing.LooksPanel::supports,
            com.vanvatcorporation.doubleclips.activities.editing.LooksPanel::hasEffect);
    private final PanelClips textClips = new PanelClips(panelEditor, c -> c.type == ClipType.TEXT, c -> c.textStyle != null);
    private final PanelClips cutoutClips = new PanelClips(panelEditor, c -> c.type == ClipType.VIDEO || c.type == ClipType.IMAGE, c -> c.removeBackground);
    private com.vanvatcorporation.doubleclips.activities.editing.LooksPanel looksPanel;
    /** The text clips the open text screen changes together; null while it edits one clip. */
    private List<Clip> severalTexts;
    private final PanelClips blendClips = new PanelClips(panelEditor, c -> c.type == ClipType.VIDEO || c.type == ClipType.IMAGE || c.type == ClipType.TEXT, c -> false);

    private void setupSpecificEdit()
    {
        // ===========================       TEXT ZONE       ====================================
        textEditSpecificAreaScreen = (TextEditSpecificAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_specific_text, null);
        textEditSpecificAreaScreen.projectPath = properties.getProjectPath();
        textEditSpecificAreaScreen.onImportFontRequested = this::importFontFile;
        TextRasterizer.setFontRoot(properties.getProjectPath()); // imported fonts resolve against the project folder
        if (settings != null) TextRasterizer.setCanvasWidth(settings.videoWidth); // text wraps at a fraction of the canvas width
        scene3dEditSpecificAreaScreen = (Scene3dEditSpecificAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_specific_scene3d, null);
        editingZone.addView(textEditSpecificAreaScreen);
        editingZone.addView(scene3dEditSpecificAreaScreen);
        // ===========================       TEXT ZONE       ====================================


        // ===========================       EFFECT ZONE       ====================================
        effectEditSpecificAreaScreen = (EffectEditSpecificAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_specific_effect, null);
        editingZone.addView(effectEditSpecificAreaScreen);
        // ===========================       EFFECT ZONE       ====================================

        // ===========================       MASK ZONE       ====================================
        maskEditSpecificAreaScreen = (MaskEditSpecificAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_specific_mask, null);
        editingZone.addView(maskEditSpecificAreaScreen);
        maskController = new MaskEditController(maskEditSpecificAreaScreen, new MaskEditController.Host() {
            @Override public PanelClips clips() { return maskClips; }
            @Override public float currentTime() { return currentTime; }
            @Override public int frameRate() { return settings.frameRate; }
            @Override public ClipMaskResolver.Easing easing() { return OpenGLEdit.MASK_EASING; }
            @Override public void requestRender() { if (timelineRenderer != null) timelineRenderer.renderNow(currentTime); }
            @Override public void execute(CommandUtils.Command command) { executeCommand(command); }
            @Override public void maskChanged(Clip clip) {
                syncMaskKnots(clip);
                if (maskController != null) maskController.refresh();
            }
            @Override public void message(String text) { LoggingManager.LogToToast(EditingActivity.this, text); }
        });
        // Opening the panel turns on canvas editing of the mask (outline and handles over the preview); closing it turns it off.
        maskEditSpecificAreaScreen.onOpen.add(() -> { if (timelineRenderer != null) timelineRenderer.setMaskEditing(!isClipSelectMultiple); }); // (its handles are for one clip)
        maskEditSpecificAreaScreen.onClose.add(() -> { if (timelineRenderer != null) timelineRenderer.setMaskEditing(false); });
        // ===========================       MASK ZONE       ====================================


        // ===========================       BACKGROUND (CHROMA KEY) ZONE       ====================================
        chromaEditSpecificAreaScreen = (ChromaEditSpecificAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_specific_chroma, null);
        editingZone.addView(chromaEditSpecificAreaScreen);
        chromaController = new ChromaEditController(chromaEditSpecificAreaScreen, new ChromaEditController.Host() {
            @Override public PanelClips clips() { return chromaClips; }
            @Override public float currentTime() { return currentTime; }
            @Override public int frameRate() { return settings.frameRate; }
            @Override public EasingType easing() { return KEYFRAME_DEFAULT_EASING; }
            @Override public void requestRender() { if (timelineRenderer != null) timelineRenderer.renderNow(currentTime); }
            @Override public void execute(CommandUtils.Command command) { executeCommand(command); }
            @Override public void chromaChanged(Clip clip) {
                syncKeyframeKnots(clip);
                if (chromaController != null) chromaController.refresh();
            }
            @Override public void message(String text) { LoggingManager.LogToToast(EditingActivity.this, text); }
            @Override public void startColorPick(Clip clip, ChromaEditController.ColorPick pick) {
                if (timelineRenderer != null) timelineRenderer.startColorPick(clip, pick);
                else pick.onCancelled();
            }
            @Override public void cancelColorPick() { if (timelineRenderer != null) timelineRenderer.cancelColorPick(); }
        });
        // ===========================       BACKGROUND (CHROMA KEY) ZONE       ====================================


        // ===========================       AUDIO ZONE       ====================================
        audioEditSpecificAreaScreen = (AudioEditSpecificAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_specific_audio, null);
        editingZone.addView(audioEditSpecificAreaScreen);
        AudioDuck.provider = () -> AudioDuck.zonesOf(timeline);
        audioEditSpecificAreaScreen.setHost(new AudioEditSpecificAreaScreen.Host() {
            @Override public PanelClips clips() { return audioClips; }
            @Override public void execute(CommandUtils.Command command) { executeCommand(command); }
            @Override public void audioChanged(Clip clip) {
                if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
                denoiseMayHaveChanged(clip);
            }
            @Override public void message(int stringRes) { LoggingManager.LogToToast(EditingActivity.this, getString(stringRes)); }
            @Override public float currentTime() { return currentTime; }
            @Override public int frameRate() { return settings.frameRate; }
            @Override public EasingType easing() { return KEYFRAME_DEFAULT_EASING; }
            @Override public void keysChanged(Clip clip) { syncKeyframeKnots(clip); }
            @Override public String previewWavPath(Clip clip) { return clip.getAbsolutePreviewPath(properties, Constants.DEFAULT_PREVIEW_CLIP_AUDIO_EXTENSION); }
            @Override public String projectPath() { return properties.getProjectPath(); }
        });
        // ===========================       AUDIO ZONE       ====================================

        // ===========================       MOTION (OPTICAL FLOW + MOTION BLUR) ZONE       ====================================
        motionEditSpecificAreaScreen = (MotionEditSpecificAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_specific_motion, null);
        editingZone.addView(motionEditSpecificAreaScreen);
        motionController = new MotionEditController(motionEditSpecificAreaScreen, new MotionEditController.Host() {
            @Override public PanelClips clips() { return motionClips; }
            @Override public float currentTime() { return currentTime; }
            @Override public int frameRate() { return settings.frameRate; }
            @Override public EasingType easing() { return KEYFRAME_DEFAULT_EASING; }
            @Override public void requestRender() { if (timelineRenderer != null) timelineRenderer.renderNow(currentTime); }
            @Override public void execute(CommandUtils.Command command) { executeCommand(command); }
            @Override public void motionChanged(Clip clip) {
                syncKeyframeKnots(clip);
                if (motionController != null) motionController.refresh();
            }
            @Override public void message(int stringRes) { LoggingManager.LogToToast(EditingActivity.this, getString(stringRes)); }
        });
        // ===========================       MOTION (OPTICAL FLOW + MOTION BLUR) ZONE       ====================================

        // ===========================       SPEED CURVE ZONE       ====================================
        com.vanvatcorporation.doubleclips.activities.editing.PanelScreen speedScreen =
                (com.vanvatcorporation.doubleclips.activities.editing.PanelScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_specific_panel, null);
        editingZone.addView(speedScreen);
        speedPanel = new com.vanvatcorporation.doubleclips.activities.editing.SpeedPanel(speedScreen, new com.vanvatcorporation.doubleclips.activities.editing.SpeedPanel.Host() {
            @Override public PanelClips clips() { return speedClips; }
            @Override public float currentTime() { return currentTime; }
            @Override public int frameRate() { return settings.frameRate; }
            @Override public void edit(String name, Clip clip, Runnable change) {
                KeyframeSnapshot before = KeyframeSnapshot.of(clip);
                change.run();
                commitKeyframeEdit(name + ": " + clip.getClipName(), clip, before);
            }
            @Override public void message(int stringRes) { LoggingManager.LogToToast(EditingActivity.this, getString(stringRes)); }
        });
        // ===========================       SPEED CURVE ZONE       ====================================

        // ===========================       ANIMATION / EFFECT OF SEVERAL CLIPS ZONE       ====================================
        com.vanvatcorporation.doubleclips.activities.editing.PanelScreen looksScreen =
                (com.vanvatcorporation.doubleclips.activities.editing.PanelScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_specific_panel, null);
        editingZone.addView(looksScreen);
        looksPanel = new com.vanvatcorporation.doubleclips.activities.editing.LooksPanel(looksScreen, new com.vanvatcorporation.doubleclips.activities.editing.LooksPanel.Host() {
            @Override public PanelClips clips(com.vanvatcorporation.doubleclips.activities.editing.LooksPanel.Kind kind) {
                return kind == com.vanvatcorporation.doubleclips.activities.editing.LooksPanel.Kind.EFFECT ? effectClips : animationClips;
            }
            @Override public float currentTime() { return currentTime; }
            @Override public float effectStrength(Clip clip) { return clipFxStrengthAt(clip, currentTime); }
            @Override public void setKey(Clip clip, VideoProperties.ValueType type, float localTime, float value) {
                clip.keyframes.setKey(type, localTime, value, clip, settings.frameRate, KEYFRAME_DEFAULT_EASING);
            }
            @Override public void edit(String name, Clip clip, Runnable change) { editLook(name, clip, change); }
        });

        // ===========================       ADJUST (COLOUR GRADING) ZONE       ====================================
        com.vanvatcorporation.doubleclips.activities.editing.PanelScreen colorScreen =
                (com.vanvatcorporation.doubleclips.activities.editing.PanelScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_specific_panel, null);
        editingZone.addView(colorScreen);
        colorPanel = new com.vanvatcorporation.doubleclips.activities.editing.ColorPanel(colorScreen, new com.vanvatcorporation.doubleclips.activities.editing.ColorPanel.Host() {
            @Override public PanelClips clips() { return colorClips; }
            @Override public float currentTime() { return currentTime; }
            @Override public int frameRate() { return settings.frameRate; }
            @Override public List<Clip> projectClips() {
                List<Clip> all = new ArrayList<>();
                for (Track t : timeline.tracks) all.addAll(t.clips);
                return all;
            }
            @Override public String projectPath() { return properties.getProjectPath(); }
            @Override public void requestRender() { if (timelineRenderer != null) timelineRenderer.renderNow(currentTime); }
            @Override public void edited(String name, List<Clip> clips, Runnable redo, Runnable undo) {
                Runnable show = () -> {
                    if (colorPanel != null) colorPanel.refresh();
                    if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
                };
                executeCommand(new TransformGestureCommand(name, () -> { redo.run(); show.run(); }, () -> { undo.run(); show.run(); }));
            }
            @Override public void pickFile(String type, java.util.function.Consumer<Uri> then) {
                colorFilePicked = then;
                colorFileLauncher.launch(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type));
            }
            @Override public void startColorPick(Clip clip, ChromaEditController.ColorPick pick) {
                if (timelineRenderer != null) timelineRenderer.startColorPick(clip, pick); else pick.onCancelled();
            }
            @Override public void cancelColorPick() { if (timelineRenderer != null) timelineRenderer.cancelColorPick(); }
            @Override public void message(int stringRes) { LoggingManager.LogToToast(EditingActivity.this, getString(stringRes)); }
        });
        // ===========================       ADJUST (COLOUR GRADING) ZONE       ====================================


        // ===========================       TRANSITION ZONE       ====================================
        transitionEditSpecificAreaScreen = (TransitionEditSpecificAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_specific_transition, null);
        editingZone.addView(transitionEditSpecificAreaScreen);
        // ===========================       TRANSITION ZONE       ====================================

        // ===========================       MULTIPLE CLIPS ZONE       ====================================
        clipsEditSpecificAreaScreen = (ClipsEditSpecificAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_multiple_clips, null);
        editingZone.addView(clipsEditSpecificAreaScreen);
        // ===========================       MULTIPLE CLIPS ZONE       ====================================

        // ===========================       CLIP ZONE       ====================================
        clipEditSpecificAreaScreen = (ClipEditSpecificAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_specific_clip, null);
        editingZone.addView(clipEditSpecificAreaScreen);
        clipEditSpecificAreaScreen.cropButton.setOnClickListener(v -> showCropDialog(selectedClip));
        clipEditSpecificAreaScreen.trackingButton.setOnClickListener(v -> showMotionTracking(selectedClip));
        // ===========================       CLIP ZONE       ====================================


        // ===========================       VIDEO PROPERTIES ZONE       ====================================
        videoPropertiesEditSpecificAreaScreen = (VideoPropertiesEditSpecificAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_specific_video_properties, null);
        previewZone.addView(videoPropertiesEditSpecificAreaScreen);
        // ===========================       VIDEO PROPERTIES ZONE       ====================================


        // ===========================       PROJECT FILES ZONE       ====================================
        projectFilesEditSpecificAreaScreen = (ProjectFilesEditSpecificAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_edit_project_files, null);
        projectFilesEditSpecificAreaScreen.properties = properties;
        projectFilesEditSpecificAreaScreen.activityInstance = this;
        // The panel sits ABOVE the timeline, in the root next to the preview (like iOS): opening it slides it up and
        // the preview zone gives way instead of being covered, so the clip can still be dropped on any track.
        {
            RelativeLayout rootLayout = (RelativeLayout) previewZone.getParent();
            RelativeLayout.LayoutParams filesParams = new RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.MATCH_PARENT, (int) (270 * getResources().getDisplayMetrics().density));
            filesParams.addRule(RelativeLayout.ABOVE, R.id.editingZone);
            rootLayout.addView(projectFilesEditSpecificAreaScreen, filesParams);
            projectFilesEditSpecificAreaScreen.previewHost = previewZone;
            projectFilesEditSpecificAreaScreen.editingZoneView = editingZone;
        }
        // ===========================       PROJECT FILES ZONE       ====================================






        // ===========================       TEXT ZONE       ====================================

        textEditSpecificAreaScreen.onClose.add(() -> {
            if (severalTexts != null) { applySeveralTexts(); return; }
            if(selectedClip != null)
            {
                selectedClip.textContent = textEditSpecificAreaScreen.textEditContent.getText().toString();
                selectedClip.fontSize = ParserHelper.TryParse(textEditSpecificAreaScreen.textSizeContent.getText().toString(), 28f);
                if (selectedClip.type == ClipType.TEXT) {
                    selectedClip.setLockedForTemplate(textEditSpecificAreaScreen.templateLockSwitch.isChecked());
                    selectedClip.allowTemplateStyle = textEditSpecificAreaScreen.templateStyleSwitch.isChecked();
                    textEditSpecificAreaScreen.clipEffectPicker.applyTimingTo(selectedClip);
                    selectedClip.textStyle = textEditSpecificAreaScreen.readStyle(selectedClip.textStyle);
                    textEditSpecificAreaScreen.inAnimationPicker.applyTo(animSlot(selectedClip, true));
                    textEditSpecificAreaScreen.outAnimationPicker.applyTo(animSlot(selectedClip, false));
                    TextStyle animated = textEditSpecificAreaScreen.takePendingAnimationStyle();
                    if (animated != null) {
                        if (animated.inAnimationId != null) {
                            if (selectedClip.inAnimation == null) selectedClip.inAnimation = new AnimationClip("none", 0.5f);
                            applyStyleAnimation(selectedClip.inAnimation, animated.inAnimationId);
                        }
                        if (animated.outAnimationId != null) {
                            if (selectedClip.outAnimation == null) selectedClip.outAnimation = new AnimationClip("none", 0.5f);
                            applyStyleAnimation(selectedClip.outAnimation, animated.outAnimationId);
                        }
                    }
                    if (timelineRenderer != null) {
                        timelineRenderer.renderNow(currentTime); // GPU preview: show the new text / look
                        timelineRenderer.refreshGizmo();         // the box follows the new text size
                    }
                }
            }
        });
        
        scene3dEditSpecificAreaScreen.onClose.add(() -> {
            if (selectedClip != null && selectedClip.type == ClipType.SCENE_3D) {
                selectedClip.sceneConfig = scene3dEditSpecificAreaScreen.sceneConfigContent.getText().toString();
                selectedClip.textureClipName = scene3dEditSpecificAreaScreen.textureClipNameContent.getText().toString();
            }
        });
        textEditSpecificAreaScreen.onOpen.add(() -> {
            if (severalTexts != null) { textEditSpecificAreaScreen.showSeveral(textClips); return; }
            textEditSpecificAreaScreen.prepareForOne();
            if (selectedClip != null && selectedClip.type == ClipType.TEXT) {
                textEditSpecificAreaScreen.textEditContent.setText(selectedClip.textContent);
                textEditSpecificAreaScreen.textSizeContent.setText(String.valueOf(selectedClip.fontSize));
                textEditSpecificAreaScreen.showStyle(selectedClip.textStyle);
                textEditSpecificAreaScreen.showTemplateRights(selectedClip.isLockedForTemplate(), selectedClip.allowTemplateStyle);
                textEditSpecificAreaScreen.inAnimationPicker.show(animSlot(selectedClip, true));
                textEditSpecificAreaScreen.outAnimationPicker.show(animSlot(selectedClip, false));
                populateAnimStrength();
                // Each change of the text's own In / Out / Loop is put on the clip at once, so the preview shows it.
                textEditSpecificAreaScreen.textAnimationRows.show(selectedClip, () -> {
                    if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
                });
                textEditSpecificAreaScreen.clipEffectPicker.show(selectedClip, clipFxStrengthAt(selectedClip, currentTime));
                refreshClipEffectStrengthKey();
            }
        });

        scene3dEditSpecificAreaScreen.onOpen.add(() -> {
            if (selectedClip != null && selectedClip.type == ClipType.SCENE_3D) {
                scene3dEditSpecificAreaScreen.sceneConfigContent.setText(selectedClip.sceneConfig);
                scene3dEditSpecificAreaScreen.textureClipNameContent.setText(selectedClip.textureClipName);
            }
        });

        // ===========================       TEXT ZONE       ====================================


        // ===========================       EFFECT ZONE       ====================================


        effectEditSpecificAreaScreen.onClose.add(() -> {
            if(selectedClip != null)
            {
                // Edit the effect in place: keeps its other params / unknown keys (the old code built a new one each time).
                String style = effectEditSpecificAreaScreen.getStyleId();
                double duration = ParserHelper.TryParse(effectEditSpecificAreaScreen.effectDurationContent.getText().toString(), 1.0); // double: "2.5" must not fall back to 1
                if (selectedClip.effect == null) selectedClip.effect = new EffectTemplate(style, duration, 1);
                selectedClip.effect.style = style;
                selectedClip.effect.duration = duration;
                applyEffectStrength(); // (a style this build doesn't know keeps whatever strength it had)
            }
        });
        effectEditSpecificAreaScreen.onOpen.add(() -> {
            if (selectedClip == null || selectedClip.effect == null) {
                effectEditSpecificAreaScreen.setEffect("", 1f);
                return;
            }
            effectEditSpecificAreaScreen.setEffect(selectedClip.effect.style, effectStrengthAt(selectedClip, currentTime));
            effectEditSpecificAreaScreen.effectDurationContent.setText(String.valueOf(selectedClip.effect.duration));
            refreshEffectStrengthKey();
        });
        // Moving the slider edits live (the preview follows), into the keyframe at the playhead when the strength is animated.
        effectEditSpecificAreaScreen.onStrengthEdited = () -> {
            applyEffectStrength();
            refreshEffectStrengthKey();
            if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
        };
        effectEditSpecificAreaScreen.onStrengthDiamond = this::onEffectStrengthDiamond;

        for (AnimationPicker in : new AnimationPicker[]{clipEditSpecificAreaScreen.inAnimationPicker, textEditSpecificAreaScreen.inAnimationPicker}) {
            in.onStrengthEdited = () -> onAnimStrengthEdited(true);
            in.onStrengthDiamond = () -> onAnimStrengthDiamond(true);
        }
        for (AnimationPicker out : new AnimationPicker[]{clipEditSpecificAreaScreen.outAnimationPicker, textEditSpecificAreaScreen.outAnimationPicker}) {
            out.onStrengthEdited = () -> onAnimStrengthEdited(false);
            out.onStrengthDiamond = () -> onAnimStrengthDiamond(false);
        }

        // A clip's own effect (the "Effect" section of the clip and the text screens): one set of handlers for both pickers.
        for (ClipEffectPicker picker : new ClipEffectPicker[]{clipEditSpecificAreaScreen.clipEffectPicker, textEditSpecificAreaScreen.clipEffectPicker}) {
            picker.onStyleChanged = this::onClipEffectStyleChanged;
            picker.onStrengthEdited = () -> {
                applyClipEffectStrength();
                refreshClipEffectStrengthKey();
                if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
            };
            picker.onStrengthDiamond = this::onClipEffectStrengthDiamond;
        }

        // ===========================       EFFECT ZONE       ====================================


        // ===========================       TRANSITION ZONE       ====================================



        transitionEditSpecificAreaScreen.onClose.add(() -> {
            if(selectedKnot != null)
            {
                for (int i = 0; i < timeline.tracks.get(selectedKnot.trackIndex).clips.size(); i++)
                {
                    TransitionClip clip = timeline.tracks.get(selectedKnot.trackIndex).clips.get(i).endTransition;
                    if(clip == selectedKnot)
                    {
                        float[] lengths = transitionSides(timeline.tracks.get(selectedKnot.trackIndex), i);
                        transitionEditSpecificAreaScreen.applyTo(clip, lengths[0], lengths[1]);
//
//                        for (TransitionClip clip2 : timeline.tracks.get(selectedKnot.trackIndex).transitions)
//                            System.err.println(clip2.duration);
                        selectedKnot = null;
                        break;
                    }
                }
                refreshTransitionKnotLooks();
            }
        });
        transitionEditSpecificAreaScreen.applyAllTransitionButton.setOnClickListener(v -> {
            transitionEditSpecificAreaScreen.animateLayout(BaseEditSpecificAreaScreen.AnimationType.Close);
            if(selectedKnot != null)
            {
                for (int i = 0; i < timeline.tracks.get(selectedKnot.trackIndex).clips.size(); i++)
                {
                    TransitionClip clip = timeline.tracks.get(selectedKnot.trackIndex).clips.get(i).endTransition;
                    if(clip == null) continue;
                    float[] lengths = transitionSides(timeline.tracks.get(selectedKnot.trackIndex), i);
                    transitionEditSpecificAreaScreen.applyTo(clip, lengths[0], lengths[1]);
                }
//                for (TransitionClip clip : timeline.tracks.get(selectedKnot.trackIndex).transitions)
//                    System.err.println(clip.duration);
                selectedKnot = null;
                refreshTransitionKnotLooks();
            }
        });
        transitionEditSpecificAreaScreen.onOpen.add(() -> {
            transitionEditSpecificAreaScreen.refreshStyles(selectedKnot.effect.style);
            Track track = timeline.tracks.get(selectedKnot.trackIndex);
            int at = 0;
            for (int i = 0; i < track.clips.size(); i++) if (track.clips.get(i).endTransition == selectedKnot) at = i;
            float[] lengths = transitionSides(track, at);
            transitionEditSpecificAreaScreen.showTransition(selectedKnot, lengths[0], lengths[1]);
        });

        // ===========================       TRANSITION ZONE       ====================================



        // ===========================       MULTIPLE CLIPS ZONE       ====================================

        clipsEditSpecificAreaScreen.onClose.add(() -> {
            if(!selectedClips.isEmpty())
            {
                applyMultiProperties();
                applyMultiDuration();
                applyMultiCutout();
                updateClipLayouts();
                updateCurrentClipEnd();
            }
        });
        clipsEditSpecificAreaScreen.onOpen.add(() -> {
            // TODO: Didn't change following the endClipTrim/startClipTrim rule yet.
            boolean sameLength = true;
            for (Clip c : selectedClips) if (Math.abs(c.duration - selectedClips.get(0).duration) > 1e-3f) sameLength = false;
            multiDurationShown = sameLength ? String.valueOf(selectedClips.get(0).duration) : "-";
            clipsEditSpecificAreaScreen.clipsDurationContent.setText(multiDurationShown);
            populateMultiProperties();
            populateMultiCutout();
        });
        clipsEditSpecificAreaScreen.onDiamond = this::onMultiKeyDiamond;
        clipsEditSpecificAreaScreen.onReset = this::onMultiReset;


        // ===========================       MULTIPLE CLIPS ZONE       ====================================



        // ===========================       CLIP ZONE       ====================================

        clipEditSpecificAreaScreen.onClose.add(() -> {
            if(selectedClip != null)
            {
                commitClipName();
                namedClip = null;
                // The first field is the clip's LEFT edge, the second its right edge (like the trim handles): for a reversed video
                // the left edge is the source's end, so the first field holds endClipTrim.
                float leftEdgeTrim = ParserHelper.TryParse(clipEditSpecificAreaScreen.startTrimField.getText().toString(), selectedClip.leadTrim());
                float rightEdgeTrim = ParserHelper.TryParse(clipEditSpecificAreaScreen.endTrimField.getText().toString(), selectedClip.tailTrim());
                if (selectedClip.playsBackwards()) {
                    selectedClip.setStartClipTrim(rightEdgeTrim);
                    selectedClip.setEndClipTrim(leftEdgeTrim);
                } else {
                    selectedClip.setStartClipTrim(leftEdgeTrim);
                    selectedClip.setEndClipTrim(rightEdgeTrim);
                }

                // Per-property keyframes: a property with keyframes is written into the keyframe at the playhead (added when
                // there is none), any other property is edited as before. One undo step for the whole sheet.
                applySheetProperties();
                commitKeyframeEdit("Change properties: " + selectedClip.getClipName(), selectedClip, sheetBefore);
                sheetBefore = null;
                refreshClipCurves(selectedClip);

                selectedClip.setAdditionalFFmpegCommand(clipEditSpecificAreaScreen.additionFFmpegCommandField.getText().toString());
                selectedClip.setMute(clipEditSpecificAreaScreen.muteAudioCheckbox.isChecked());
                selectedClip.setLockedForTemplate(clipEditSpecificAreaScreen.lockMediaForTemplateCheckbox.isChecked());
                // (Reverse is applied the moment its switch is flipped, see onReverseSwitched.)
                selectedClip.removeBackground = clipEditSpecificAreaScreen.removeBackgroundCheckbox.isChecked();

                if (selectedClip.inAnimation == null) selectedClip.inAnimation = new AnimationClip("none", 0.5f);
                clipEditSpecificAreaScreen.inAnimationPicker.applyTo(selectedClip.inAnimation);
                if (selectedClip.outAnimation == null) selectedClip.outAnimation = new AnimationClip("none", 0.5f);
                clipEditSpecificAreaScreen.outAnimationPicker.applyTo(selectedClip.outAnimation);
                // (The effect itself and its strength are written as they are picked; here the typed window.)
                if (clipEditSpecificAreaScreen.clipEffectSection.getVisibility() == View.VISIBLE) {
                    clipEditSpecificAreaScreen.clipEffectPicker.applyTimingTo(selectedClip);
                }

                updateClipLayouts();
                updateCurrentClipEnd();
                // TODO: Find a way to specifically build only the edited clip. Not entire timeline
                //  this is just for testing. Resource-consuming asf.
                regeneratingTimelineRenderer();


                clipEditSpecificAreaScreen.keyframeScrollFrame.removeAllViews();
            }
        });
        clipEditSpecificAreaScreen.clipNameField.setOnFocusChangeListener((v, focused) -> { if (!focused) commitClipName(); });
        clipEditSpecificAreaScreen.clipNameField.setOnEditorActionListener((v, action, event) -> { v.clearFocus(); return false; });
        clipEditSpecificAreaScreen.onOpen.add(() -> {
            clipEditSpecificAreaScreen.totalDurationText.setText(String.valueOf(selectedClip.originalDuration));
            clipEditSpecificAreaScreen.durationText.setText(String.valueOf(selectedClip.duration));
            namedClip = null;
            clipEditSpecificAreaScreen.clipNameField.setText(String.valueOf(selectedClip.getClipName()));
            namedClip = selectedClip;
            clipEditSpecificAreaScreen.startTrimField.setText(String.valueOf(selectedClip.leadTrim()));
            clipEditSpecificAreaScreen.endTrimField.setText(String.valueOf(selectedClip.tailTrim()));
            sheetBefore = KeyframeSnapshot.of(selectedClip);
            clipEditSpecificAreaScreen.setKeyDiamondListener(this::onSheetKeyDiamond);
            clipEditSpecificAreaScreen.setSectionKeyListener(this::onSheetSectionDiamond);
            clipEditSpecificAreaScreen.showPictureSettings(selectedClip.type != ClipType.AUDIO);
            clipEditSpecificAreaScreen.showGizmoMode(com.vanvatcorporation.doubleclips.impl.GizmoMode.of(selectedClip), selectedClip.type != ClipType.AUDIO, mode -> {
                com.vanvatcorporation.doubleclips.impl.GizmoMode.set(selectedClip, mode);
                if (timelineRenderer != null) timelineRenderer.refreshGizmo();
            });
            clipEditSpecificAreaScreen.setResetListener(this::onResetProperties);
            clipEditSpecificAreaScreen.modeController.onPlacementEdited = this::onSheetPlacementEdited;
            populateSheetProperties();

            clipEditSpecificAreaScreen.additionFFmpegCommandField.setText(selectedClip.additionalFFmpegCommand);
            clipEditSpecificAreaScreen.muteAudioCheckbox.setChecked(selectedClip.isMute());
            clipEditSpecificAreaScreen.lockMediaForTemplateCheckbox.setChecked(selectedClip.isLockedForTemplate());
            clipEditSpecificAreaScreen.reverseCheckbox.setOnCheckedChangeListener(null);
            clipEditSpecificAreaScreen.reverseCheckbox.setChecked(selectedClip.isReverse());
            clipEditSpecificAreaScreen.reverseCheckbox.setOnCheckedChangeListener((button, checked) -> onReverseSwitched(checked));
            refreshReverseStatus();
            clipEditSpecificAreaScreen.removeBackgroundCheckbox.setChecked(selectedClip.removeBackground);
            clipEditSpecificAreaScreen.removeBackgroundProgress.setVisibility(View.GONE);

            if (selectedClip.inAnimation == null) selectedClip.inAnimation = new AnimationClip("none", 0.5f);
            clipEditSpecificAreaScreen.inAnimationPicker.show(selectedClip.inAnimation);
            if (selectedClip.outAnimation == null) selectedClip.outAnimation = new AnimationClip("none", 0.5f);
            clipEditSpecificAreaScreen.outAnimationPicker.show(selectedClip.outAnimation);

            // Sound has nothing to filter (an effect clip has its own screen, and is itself the effect).
            boolean canHaveClipEffect = selectedClip.type != ClipType.AUDIO && selectedClip.type != ClipType.EFFECT
                    && selectedClip.type != ClipType.TRANSITION;
            clipEditSpecificAreaScreen.clipEffectSection.setVisibility(canHaveClipEffect ? View.VISIBLE : View.GONE);
            if (canHaveClipEffect) {
                clipEditSpecificAreaScreen.clipEffectPicker.show(selectedClip, clipFxStrengthAt(selectedClip, currentTime));
                refreshClipEffectStrengthKey();
            }

            clipEditSpecificAreaScreen.removeBackgroundProgress.setVisibility(View.GONE);
            bindBackgroundEdgeControls(selectedClip);


            rebuildSheetKeyframeList();
            populateAnimStrength();

            clipEditSpecificAreaScreen.clearKeyframeButton.setOnClickListener(v -> {
                if(selectedClip != null)
                {
                    KeyframeSnapshot beforeClear = KeyframeSnapshot.of(selectedClip);
                    clearKeyframe(selectedClip);
                    commitKeyframeEdit("Clear keyframes: " + selectedClip.getClipName(), selectedClip, beforeClear);
                    rebuildSheetKeyframeList();
                    populateSheetProperties();
                }
            });

            clipEditSpecificAreaScreen.animationPacksButton.setOnClickListener(v ->
                    AnimationPackDialog.show(this, this::importAnimationPack, this::refreshAnimationPickers));

            clipEditSpecificAreaScreen.importKeyframesButton.setOnClickListener(v -> {
                if(selectedClip != null) {
                    importSingularKeyframesList();
                }
                else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();
            });
            clipEditSpecificAreaScreen.exportKeyframesButton.setOnClickListener(v -> {
                if(selectedClip != null) {
                    exportSingularKeyframesList(selectedClip.keyframes);
                }
                else new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();
            });


        });


        // ===========================       CLIP ZONE       ====================================



        // ===========================       VIDEO PROPERTIES ZONE       ====================================

        videoPropertiesEditSpecificAreaScreen.onClose.add(() -> {
            final int oldWidth = settings.videoWidth, oldHeight = settings.videoHeight, oldFrameRate = settings.frameRate;
            // Same rules as Desktop's VideoSettingsDialog: an even canvas of at least 16 px (H.264 4:2:0), a frame rate of at least 1;
            // anything that isn't a number keeps the old value.
            settings.videoWidth = evenCanvasSide(ParserHelper.TryParse(videoPropertiesEditSpecificAreaScreen.resolutionXField.getText().toString(), oldWidth), oldWidth);
            settings.videoHeight = evenCanvasSide(ParserHelper.TryParse(videoPropertiesEditSpecificAreaScreen.resolutionYField.getText().toString(), oldHeight), oldHeight);
            settings.frameRate = Math.max(1, ParserHelper.TryParse(videoPropertiesEditSpecificAreaScreen.frameRateField.getText().toString(), oldFrameRate));
            final boolean canvasSizeChanged = settings.videoWidth != oldWidth || settings.videoHeight != oldHeight;
            final boolean frameRateChanged = settings.frameRate != oldFrameRate;
            settings.crf = ParserHelper.TryParse(videoPropertiesEditSpecificAreaScreen.crfField.getText().toString(), settings.crf);
            settings.bitrate = ParserHelper.TryParse(videoPropertiesEditSpecificAreaScreen.bitrateField.getText().toString(), settings.bitrate);
            settings.clipCap = ParserHelper.TryParse(videoPropertiesEditSpecificAreaScreen.clipCapField.getText().toString(), settings.clipCap);
            settings.preset = videoPropertiesEditSpecificAreaScreen.presetSpinner.getSelectedItem().toString();
            settings.tune = videoPropertiesEditSpecificAreaScreen.tuneSpinner.getSelectedItem().toString();
            settings.isStretchToFull = videoPropertiesEditSpecificAreaScreen.stretchMediaToFullCheckbox.isChecked();
            settings.useHardwareAccel = videoPropertiesEditSpecificAreaScreen.hardwareAccelCheckbox.isChecked();
            boolean legacyNow = !videoPropertiesEditSpecificAreaScreen.gpuPreviewCheckbox.isChecked();
            boolean gpuPreviewChanged = settings.legacyPreview != legacyNow;
            settings.legacyPreview = legacyNow;
            boolean proxyPreviewChanged = settings.isUseProxyPreview() != videoPropertiesEditSpecificAreaScreen.useProxyPreviewCheckbox.isChecked();
            settings.setUseProxyPreview(videoPropertiesEditSpecificAreaScreen.useProxyPreviewCheckbox.isChecked());
            settings.noSnapGuides = !videoPropertiesEditSpecificAreaScreen.snapGuidesCheckbox.isChecked();
            applyCopyImportsSetting(videoPropertiesEditSpecificAreaScreen.copyImportsCheckbox.isChecked());

            settings.saveSettings(this, properties);



            if (timelineRenderer != null) timelineRenderer.setSnapGuides(settings.isSnapGuides());

            if (canvasSizeChanged || frameRateChanged) {
                // A new canvas size or frame rate rebuilds the preview (and the ruler / clips), which also covers a preview engine switch.
                onVideoSettingsChanged(canvasSizeChanged, frameRateChanged, oldFrameRate);
            } else {
                updateRuler(timeline.duration, currentRulerInterval);
                // Preview engine changed: rebuild. Proxy/original only: the live engine switches by itself.
                if (gpuPreviewChanged) {
                    if (isPlaying) stopPlayback(true);
                    else regeneratingTimelineRenderer();
                } else if (proxyPreviewChanged) {
                    timelineRenderer.setUseProxyPreview(settings.isUseProxyPreview());
                }
            }
            // Switched ON: say how many clips will be processed (and flip it back off if the user declines).
            if (proxyPreviewChanged && settings.isUseProxyPreview()) confirmProxyProcessing();
        });
        videoPropertiesEditSpecificAreaScreen.onOpen.add(() -> {
            videoPropertiesEditSpecificAreaScreen.resolutionXField.setText(String.valueOf(settings.getVideoWidth()));
            videoPropertiesEditSpecificAreaScreen.resolutionYField.setText(String.valueOf(settings.getVideoHeight()));
            videoPropertiesEditSpecificAreaScreen.frameRateField.setText(String.valueOf(settings.getFrameRate()));
            videoPropertiesEditSpecificAreaScreen.crfField.setText(String.valueOf(settings.getCRF()));
            videoPropertiesEditSpecificAreaScreen.bitrateField.setText(String.valueOf(settings.getBitrate()));
            videoPropertiesEditSpecificAreaScreen.clipCapField.setText(String.valueOf(settings.getClipCap()));
            videoPropertiesEditSpecificAreaScreen.presetSpinner.setSelection(videoPropertiesEditSpecificAreaScreen.presetAdapter.getPosition(settings.getPreset()));
            videoPropertiesEditSpecificAreaScreen.tuneSpinner.setSelection(videoPropertiesEditSpecificAreaScreen.tuneAdapter.getPosition(settings.getTune()));
            videoPropertiesEditSpecificAreaScreen.stretchMediaToFullCheckbox.setChecked(settings.isStretchToFull());
            videoPropertiesEditSpecificAreaScreen.hardwareAccelCheckbox.setChecked(settings.isUseHardwareAccel());
            videoPropertiesEditSpecificAreaScreen.updateHardwareAccelState(settings.isUseHardwareAccel());
            videoPropertiesEditSpecificAreaScreen.gpuPreviewCheckbox.setChecked(!settings.isLegacyPreview());
            videoPropertiesEditSpecificAreaScreen.useProxyPreviewCheckbox.setChecked(settings.isUseProxyPreview());
            videoPropertiesEditSpecificAreaScreen.copyImportsCheckbox.setChecked(MediaLinks.of(properties.getProjectPath()).copyImports());
            videoPropertiesEditSpecificAreaScreen.snapGuidesCheckbox.setChecked(settings.isSnapGuides());

            float activeFps = previewFpsRuntime > 0 ? previewFpsRuntime : settings.frameRate;
            videoPropertiesEditSpecificAreaScreen.previewFpsField.setText(String.format(java.util.Locale.US, "%.1f", activeFps));
            videoPropertiesEditSpecificAreaScreen.previewSpeedField.setText(String.format(java.util.Locale.US, "%.2f", activeFps / settings.frameRate));

            videoPropertiesEditSpecificAreaScreen.reversePlaybackCheckbox.setChecked(isPlayingInReverse);
            videoPropertiesEditSpecificAreaScreen.keepPlaybackWhenClipSelectedCheckbox.setChecked(keepPlayingWhenClipSelected);


            videoPropertiesEditSpecificAreaScreen.audioBarWidthField.setText(String.valueOf(thumbnailAudioBarWidth));
            videoPropertiesEditSpecificAreaScreen.audioBarGapField.setText(String.valueOf(thumbnailAudioBarGap));


        });

        videoPropertiesEditSpecificAreaScreen.previewFpsField.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                if(videoPropertiesEditSpecificAreaScreen.previewFpsField.hasFocus()) {
                    try {
                        float fps = Float.parseFloat(s.toString());
                        if (fps > 0) {
                            videoPropertiesEditSpecificAreaScreen.previewSpeedField.setText(String.format(java.util.Locale.US, "%.2f", fps / settings.frameRate));
                            previewFpsRuntime = fps;
                        }
                    } catch (Exception ignored) {}
                }
            }
        });

        videoPropertiesEditSpecificAreaScreen.previewSpeedField.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                if(videoPropertiesEditSpecificAreaScreen.previewSpeedField.hasFocus()) {
                    try {
                        float speed = Float.parseFloat(s.toString());
                        if (speed > 0) {
                            float fps = speed * settings.frameRate;
                            videoPropertiesEditSpecificAreaScreen.previewFpsField.setText(String.format(java.util.Locale.US, "%.1f", fps));
                            previewFpsRuntime = fps;
                        }
                    } catch (Exception ignored) {}
                }
            }
        });

        videoPropertiesEditSpecificAreaScreen.reversePlaybackCheckbox.setOnCheckedChangeListener(
                (buttonView, isChecked) -> isPlayingInReverse = isChecked);

        videoPropertiesEditSpecificAreaScreen.keepPlaybackWhenClipSelectedCheckbox.setOnCheckedChangeListener(
                (buttonView, isChecked) -> keepPlayingWhenClipSelected = isChecked);


        videoPropertiesEditSpecificAreaScreen.audioBarWidthField.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                if(videoPropertiesEditSpecificAreaScreen.audioBarWidthField.hasFocus()) {
                    try {
                        int barWidth = Integer.parseInt(s.toString());
                        if (barWidth > 0) {
                            thumbnailAudioBarWidth = barWidth;
                        }
                        else  {
                            thumbnailAudioBarWidth = 1;
                        }
                    } catch (Exception ignored) {}
                }
            }
        });
        videoPropertiesEditSpecificAreaScreen.audioBarGapField.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                if(videoPropertiesEditSpecificAreaScreen.audioBarGapField.hasFocus()) {
                    try {
                        int barGap = Integer.parseInt(s.toString());
                        if (barGap >= 0) {
                            thumbnailAudioBarGap = barGap;
                        }
                        else  {
                            thumbnailAudioBarGap = 0;
                        }
                    } catch (Exception ignored) {}
                }
            }
        });



        // ===========================       VIDEO PROPERTIES ZONE       ====================================



        // ===========================       PROJECT FILES ZONE       ====================================
        projectFilesEditSpecificAreaScreen.onClose.add(() -> {

        });
        projectFilesEditSpecificAreaScreen.onOpen.add(() -> {

        });
        // ===========================       PROJECT FILES ZONE       ====================================


    }
    public void setupTimelinePinchAndZoom() {
        scaleDetector = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(@NonNull ScaleGestureDetector detector) {
                if(currentTimeBeforeScrolling == -1)
                {
                    currentTimeBeforeScrolling = currentTime;
                }

                scaleFactor *= detector.getScaleFactor();

                // Clamp scale factor
                scaleFactor = Math.max(MIN_SCALE_FACTOR, Math.min(scaleFactor, MAX_SCALE_FACTOR));

                pixelsPerSecond = (int) (basePixelsPerSecond * scaleFactor);
                stopPlayback(false);
                updateTimelineZoom();
                return true;
            }
        });

    }


    /** A positive even number of pixels, at least 16; the old value when the typed one can't be used. */
    private static int evenCanvasSide(int typed, int fallback) {
        if (typed < 16) return fallback;
        return typed - (typed % 2);
    }

    /**
     * The project's canvas size and/or frame rate changed in the video settings (Desktop's onVideoSettingsChanged): what each
     * one touches is rebuilt right away, without leaving the editor.
     *  - frame rate: keyframes and clips snap to the new frame grid, the ruler and the playhead count in the new frames,
     *    the preview speed keeps its ratio;
     *  - canvas size: the preview canvas is re-fitted to the new aspect ratio and a new preview engine (and the gizmos on it)
     *    is built at the new size, since the engine's canvas is fixed when it starts.
     */
    private void onVideoSettingsChanged(boolean canvasSizeChanged, boolean frameRateChanged, int oldFrameRate) {
        if (isPlaying) stopPlayback(false); // a canvas that changes under a playing preview helps nobody

        if (frameRateChanged) {
            float speedRatio = (previewFpsRuntime > 0 && oldFrameRate > 0) ? previewFpsRuntime / oldFrameRate : 1f;
            previewFpsRuntime = speedRatio * settings.frameRate;
            for (Clip clip : timeline.getAllClips()) clip.keyframes.reassignKeyframes(settings.frameRate);
            timeline.reassignClips(settings.frameRate); // starts and ends onto the new frame grid
        }
        if (canvasSizeChanged) fitPreviewCanvas(); // the outer area is already laid out; the new aspect ratio shows at once

        updateClipLayouts();                        // clip widths / positions / keyframe knots after the snap
        updateCurrentClipEnd(true);                 // duration label, end spacers and the ruler (new fps)
        if (frameRateChanged) snapPlayheadTo(nearestFrameTime(currentTime));

        regeneratingTimelineRenderer();             // new PreviewEngine at the new size / fps, gizmos rebuilt
        previewViewGroup.post(() -> {
            if (timelineRenderer != null) timelineRenderer.updateTime(currentTime, true);
        });
        autoSave.edited();
    }

    /** Scales the canvas view (laid out at the project resolution) to fit the available area, keeping the project's aspect ratio. */
    private void fitPreviewCanvas() {
        if (outerPreviewViewGroup == null || previewViewGroup == null) return;

        int previewAvailableWidth = outerPreviewViewGroup.getWidth();
        int previewAvailableHeight = outerPreviewViewGroup.getHeight();

        if (previewAvailableWidth <= 0 || previewAvailableHeight <= 0 || settings.videoWidth <= 0 || settings.videoHeight <= 0) {
            return;
        }

        // Calculate aspect ratios
        float videoAspect = (float) settings.videoWidth / settings.videoHeight;
        float containerAspect = (float) previewAvailableWidth / previewAvailableHeight;

        int targetWidth;
        int targetHeight;

        // Determine whether to fit by width or by height to maximize space
        if (videoAspect > containerAspect) {
            // Video is wider relative to container -> fit to width
            targetWidth = previewAvailableWidth;
            targetHeight = Math.round(previewAvailableWidth / videoAspect);
        } else {
            // Video is taller relative to container -> fit to height
            targetHeight = previewAvailableHeight;
            targetWidth = Math.round(previewAvailableHeight * videoAspect);
        }

        // Apply the correct dimensions to the ViewGroup's LayoutParams
        ViewGroup.LayoutParams params = previewViewGroup.getLayoutParams();
        if (params != null) {
            params.width = targetWidth;
            params.height = targetHeight;
            previewViewGroup.setLayoutParams(params);
        }

        // Optional: Reset scale just in case it was scaled previously
        previewViewGroup.setScaleX(1f);
        previewViewGroup.setScaleY(1f);

        android.util.Log.i("PreviewCanvas", "project " + settings.videoWidth + "x" + settings.videoHeight
                + ", available " + previewAvailableWidth + "x" + previewAvailableHeight
                + ", target layout size -> " + targetWidth + "x" + targetHeight);
    }
    private void startPlayback() {


        if(selectedClip != null) {
            if(selectedClip.startTime > currentTime || currentTime > selectedClip.startTime + selectedClip.duration)
            {
                currentTime = selectedClip.startTime;
            }
        }

        timelineRenderer.setPreviewSpeed(currentPreviewSpeed());   // before the clips start their sound
        timelineRenderer.startPlayAt(currentTime);
        // Driven by the display refresh (Choreographer) instead of Handler.postDelayed: the old loop waited a whole
        // frame interval AFTER its work (and measured "time spent" before the heavy part), so at 30 fps it ticked
        // about 27 times a second and never lined up with the screen. Now every vsync advances the playhead by the
        // real elapsed time and scrolls the timeline; the preview frame is requested at the project/preview fps,
        // on a vsync boundary.
        final Choreographer choreographer = Choreographer.getInstance();
        playbackFrameCallback = new Choreographer.FrameCallback() {
            private long lastVsyncNanos = -1;
            private long lastRenderNanos = -1;

            @Override
            public void doFrame(long frameTimeNanos) {
                if (!isPlaying || playbackFrameCallback != this) return;

                float activeFps = previewFpsRuntime > 0 ? previewFpsRuntime : settings.frameRate;
                float playbackSpeed = activeFps / settings.frameRate;
                long targetIntervalNanos = (long) (1_000_000_000f / activeFps);
                timelineRenderer.setPreviewSpeed(currentPreviewSpeed());   // a speed changed during playback applies at once

                if (lastVsyncNanos >= 0) {
                    float elapsed = (frameTimeNanos - lastVsyncNanos) / 1_000_000_000f;
                    currentTime += (isPlayingInReverse ? -elapsed : elapsed) * playbackSpeed;
                }
                lastVsyncNanos = frameTimeNanos;

                // A frame is due when a full interval has passed, less half a refresh so 30 fps on a 60 Hz screen
                // lands on every second vsync instead of drifting to every third.
                boolean renderDue = lastRenderNanos < 0 || frameTimeNanos - lastRenderNanos >= targetIntervalNanos - 8_000_000L;
                if (renderDue) {
                    lastRenderNanos = frameTimeNanos;
                    timelineRenderer.updateTime(currentTime, false);
                }

                int newScrollX = (int) (currentTime * pixelsPerSecond);
                timelineScroll.scrollTo(newScrollX, 0);

                if (selectedClip != null) {
                    if (selectedClip.startTime > currentTime || currentTime > selectedClip.startTime + selectedClip.duration) {
                        if (!keepPlayingWhenClipSelected && !voiceoverRecording) {
                            stopPlayback(false);
                            return;
                        }
                    }
                }

                // A voiceover take keeps the clock running past the end of the last clip: the take ends it, not the timeline.
                if (!voiceoverRecording && (currentTime >= timeline.duration || (currentTime <= 0f && isPlayingInReverse))) {
                    currentTime = isPlayingInReverse ? timeline.duration : 0f;
                    stopPlayback(true);
                    return; // avoid scheduling after stop
                }

                choreographer.postFrameCallback(this);
            }
        };
        choreographer.postFrameCallback(playbackFrameCallback);
    }

    /**
     * The speed the preview's SOUND plays at: the preview speed while playing forwards (time-stretched, pitch kept, like iOS),
     * 1 otherwise (scrub bursts, reverse).
     */
    private float currentPreviewSpeed() {
        if (isPlayingInReverse) return 1f;
        float activeFps = previewFpsRuntime > 0 ? previewFpsRuntime : settings.frameRate;
        return activeFps / settings.frameRate;
    }

    private void stopPlayback(boolean recreateTimeline) {
        boolean wasPlaying = isPlaying;
        isPlaying = false;
        if (timelineRenderer != null) timelineRenderer.setPreviewSpeed(1f);   // scrubbing sounds at 1x

        if (playbackFrameCallback != null) {
            Choreographer.getInstance().removeFrameCallback(playbackFrameCallback);
            playbackFrameCallback = null;
        }
        if (playbackLoop != null) playbackHandler.removeCallbacks(playbackLoop);
        playPauseButton.setImageResource(R.drawable.baseline_play_circle_24);

        // The clock runs between frames; a paused playhead sits on the frame that was showing. (The end of the timeline stays.)
        if (wasPlaying && currentTime < timeline.duration) snapPlayheadTo(floorToFrameTime(currentTime));

        timelineRenderer.updateTime(currentTime, true); // To stop audio playback

        if(recreateTimeline)
            regeneratingTimelineRenderer();
    }
    /** What each clip's preview sound was last built from with noise reduction (the denoised copy's path, or "" when off). */
    private final java.util.Map<Clip, String> denoiseSignature = new java.util.WeakHashMap<>();

    /**
     * Noise reduction switched on / off or its strength changed: the clip's renderer reads its sound when it is built, so the preview is
     * rebuilt - at once when the denoised copy exists, else when it has been made.
     */
    private void denoiseMayHaveChanged(Clip clip) {
        if (clip == null || properties == null) return;
        // Voice clean-up first (it replaces noise reduction): same rule, its cleaned copy.
        final String projectPath = properties.getProjectPath();
        if (com.vanvatcorporation.doubleclips.VoiceCleanup.active(clip)) {
            File cleaned = com.vanvatcorporation.doubleclips.VoiceCleanup.readyCopy(projectPath, clip);
            String sig = cleaned != null ? cleaned.getPath() : "vc-pending";
            if (sig.equals(denoiseSignature.get(clip))) return;
            denoiseSignature.put(clip, sig);
            if (cleaned == null) {
                com.vanvatcorporation.doubleclips.VoiceCleanup.ensure(projectPath, clip,
                        () -> runOnUiThread(() -> { denoiseSignature.remove(clip); denoiseMayHaveChanged(clip); }));
                return;
            }
            regeneratingTimelineRenderer();
            return;
        }
        File plain = new File(clip.getAbsolutePreviewPath(properties, Constants.DEFAULT_PREVIEW_CLIP_AUDIO_EXTENSION));
        File ready = AudioDenoise.readyCopy(plain, clip);
        String sig = ready != null ? ready.getPath() : "";
        String old = denoiseSignature.get(clip);
        if (old == null) old = AudioDenoise.active(clip) ? null : "";
        if (sig.equals(old)) return;
        denoiseSignature.put(clip, sig);
        if (AudioDenoise.active(clip) && ready == null) {
            AudioDenoise.ensure(plain, clip, () -> runOnUiThread(() -> { denoiseSignature.remove(clip); denoiseMayHaveChanged(clip); }));
            return;
        }
        regeneratingTimelineRenderer();
    }

    void regeneratingTimelineRenderer()
    {

        LoggingManager.LogToToast(this, this.getString(R.string.begin_prepare_for_preview));
        //refreshPreviewClip();

        // TODO: Tested for dragging back and forth clips. They're doing fine with the extractor SYNC_EXACT
        //  Limit the time of refreshing entire timeline like this.

        timeline.reassignClips(settings.frameRate);

        timelineRenderer.buildTimeline(timeline, properties, settings, this, previewViewGroup, textCanvasControllerInfo);

        pausedCanvasAlertPanel.setVisibility(View.GONE);
    }
    private void regeneratingPreviewThumbnail()
    {

        LoggingManager.LogToToast(this, this.getString(R.string.begin_prepare_for_thumbnail));

        for (Clip clip : timeline.getStreamOfClip()) {
            clip.viewRef.setFilledImageBitmap(ImageHelper.createSolidColorBitmap(100, 100, 0xFF000000));
            clip.viewRef.showLoading();
            loadClipVisuals(clip, clip.viewRef);
        }
    }
    private void releaseTimelineRenderer()
    {
        timelineRenderer.release();
        pausedCanvasAlertPanel.setVisibility(View.VISIBLE);
    }
    /** The time of the NEAREST frame (what a scrub lands on). */
    private float nearestFrameTime(float seconds) {
        return FrameHelper.calculateToNearestFrame(Math.max(0f, seconds), settings.frameRate);
    }

    /** The time at the start of the frame {@code seconds} is inside (what playback was showing at that moment). */
    private float floorToFrameTime(float seconds) {
        int fps = Math.max(1, settings.frameRate);
        double frame = Math.floor(Math.max(0f, seconds) * (double) fps + 1e-4);
        return (float) (frame / fps);
    }

    private void setCurrentTime(float value)
    {
        currentTime = value;
        timelineScroll.scrollTo((int) (currentTime * pixelsPerSecond), 0);
    }

    void setupPreview()
    {
        timelineRenderer = new TimelineRenderer(this);

        DisplayMetrics metrics = getResources().getDisplayMetrics();
        int screenHeight = metrics.heightPixels;
        editingZone.getLayoutParams().height = (int) (screenHeight * 0.35);
        editingZone.requestLayout();
    }
    void reloadPreviewClip()
    {
//        mediaPlayer.reset();
//        try {
//            mediaPlayer.setDataSource(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_PREVIEW_CLIP_FILENAME));
//        } catch (IOException e) {
//            LoggingManager.LogExceptionToNoteOverlay(this, e);
//        }
//        mediaPlayer.prepareAsync();
//
//        mediaPlayer.setOnPreparedListener(mp -> {
//            playPauseButton.setOnClickListener(v -> {
//                if (mediaPlayer.isPlaying()) {
//                    mediaPlayer.pause();
//                    playPauseButton.setImageResource(R.drawable.baseline_play_circle_24);
//                } else {
//                    mediaPlayer.start();
//                    playheadHandler.post(updatePlayhead); // Start syncing
//                    playPauseButton.setImageResource(R.drawable.baseline_pause_circle_24);
//                }
//            });
//        });
//
//        mediaPlayer.setOnCompletionListener(mp -> {
//            playPauseButton.setImageResource(R.drawable.baseline_play_circle_24);
//            playPauseButton.setOnClickListener(v -> {
//                mediaPlayer.start();
//                playheadHandler.post(updatePlayhead); // Start syncing
//                playPauseButton.setImageResource(R.drawable.baseline_pause_circle_24);
//            });
//        });


    }

    @Override
    public void finish() {
        super.finish();

        releaseTimelineRenderer();
        if (live != null) live.editorClosing();
        saveNow();
    }
    @Override
    public void onPause() {
        super.onPause();
        freezeWatch.stop();

        if (voiceover != null) voiceover.stopFromEditor();   // the app is leaving the screen: end the take and keep it
        stopPlayback(false);
        releaseTimelineRenderer();
        autoSave.stop();
        saveNow();
    }
    @Override
    public void onResume() {
        super.onResume();
        freezeWatch.start();
        if (live != null) live.wake();
        if (exportScreenOpened) {
            exportScreenOpened = false;
            takeSettingsFromExportScreen();
        }
    }

    private boolean exportScreenOpened;

    /**
     * The export screen works on a copy of the settings and saves it (format, engine, size, frame rate ...). Without taking them over the
     * editor's next save would write its own old ones back.
     */
    private void takeSettingsFromExportScreen() {
        final int oldWidth = settings.videoWidth, oldHeight = settings.videoHeight, oldFrameRate = settings.frameRate;
        settings.loadSettingsFromProject(this, properties);
        // That screen takes any number: the same rules as the editor's own video settings.
        settings.videoWidth = evenCanvasSide(settings.videoWidth, oldWidth);
        settings.videoHeight = evenCanvasSide(settings.videoHeight, oldHeight);
        settings.frameRate = Math.max(1, settings.frameRate);
        final boolean canvasSizeChanged = settings.videoWidth != oldWidth || settings.videoHeight != oldHeight;
        final boolean frameRateChanged = settings.frameRate != oldFrameRate;
        if (canvasSizeChanged || frameRateChanged) onVideoSettingsChanged(canvasSizeChanged, frameRateChanged, oldFrameRate);
    }

    private void loadExistingTrack(Track track) {
        track.viewRef = addNewTrackUi();
        track.viewRef.trackInfo = track;
        for (Clip clip : track.clips) {
            clip.trackIndex = track.timelineIndex;
            // Projects saved after the old (unsynced) track swap can hold a stale transition track number.
            if (clip.endTransition != null) clip.endTransition.trackIndex = track.timelineIndex;
            clip.filterNullAfterLoad();
            addClipToTrackUi(track.viewRef, clip);
        }
    }
    /** What the Voiceover controller needs from the editor. */
    private VoiceoverController.Host createVoiceoverHost() {
        return new VoiceoverController.Host() {
            @Override public android.app.Activity activity() { return EditingActivity.this; }

            @Override public ViewGroup panelHost() { return (ViewGroup) findViewById(android.R.id.content); }

            @Override public float playhead() { return currentTime; }

            @Override public int chooseTrack(float start) {
                // The first track that holds only audio clips and is free from `start` on; otherwise a new one at the end.
                for (int i = 0; i < timeline.tracks.size(); i++) {
                    Track t = timeline.tracks.get(i);
                    boolean ok = true;
                    for (Clip c : t.clips) {
                        if (c.type != ClipType.AUDIO || c.startTime + c.duration > start) { ok = false; break; }
                    }
                    if (ok) return i;
                }
                Track track = addNewTrack();                       // shows as a blank row while recording
                track.viewRef.trackInfo = track;
                return timeline.tracks.indexOf(track);
            }

            @Override public void beginPlayback() {
                if (isPlaying) stopPlayback(false);
                deselectingClip();                                 // a selected clip would limit playback to itself
                voiceoverSavedFps = previewFpsRuntime;
                voiceoverSavedReverse = isPlayingInReverse;
                previewFpsRuntime = settings.frameRate;            // normal speed ...
                isPlayingInReverse = false;                        // ... forward
                voiceoverRecording = true;
                isPlaying = true;
                playPauseButton.setImageResource(R.drawable.baseline_pause_circle_24);
                startPlayback();
            }

            @Override public void endPlayback() {
                voiceoverRecording = false;
                stopPlayback(false);
                if (voiceoverSavedFps > 0) previewFpsRuntime = voiceoverSavedFps;
                isPlayingInReverse = voiceoverSavedReverse;
            }

            @Override public void setProjectMuted(boolean muted) {
                if (timelineRenderer != null) timelineRenderer.setProjectMuted(muted);
            }

            @Override public void liveShow(int track, float start) {
                liveHide();
                if (track < 0 || track >= timeline.tracks.size()) return;
                voiceoverLive = new VoiceoverLiveClipView(EditingActivity.this, getString(R.string.voiceover));
                TrackFrameLayout.LayoutParams params = new TrackFrameLayout.LayoutParams(2, TRACK_HEIGHT - 4);
                voiceoverLive.setX(getTimeInX(start));
                voiceoverLive.setLayoutParams(params);
                timeline.tracks.get(track).viewRef.addView(voiceoverLive);
            }

            @Override public void liveUpdate(double seconds, float[] peaks, int blocks) {
                if (voiceoverLive == null) return;
                voiceoverLive.update((float) pixelsPerSecond, seconds, peaks, blocks);
                // The take runs past the last clip: widen the timeline with it so the playhead keeps scrolling.
                int end = (int) (voiceoverLive.getX() + seconds * pixelsPerSecond);
                if (end > currentTimelineEnd) {
                    currentTimelineEnd = end;
                    for (Track t : timeline.tracks) {
                        updateEndSpacer(t);
                        updateTrackWidth(t);
                    }
                }
            }

            @Override public void liveHide() {
                if (voiceoverLive != null && voiceoverLive.getParent() instanceof ViewGroup)
                    ((ViewGroup) voiceoverLive.getParent()).removeView(voiceoverLive);
                voiceoverLive = null;
                updateCurrentClipEnd();                            // the timeline's length goes back to what the clips say
            }

            @Override public float[] audioReference(double t0, double seconds, int rate) {
                return VoiceoverReference.render(timeline, properties.getProjectPath(), t0, seconds, rate);
            }

            @Override public String projectPath() { return properties.getProjectPath(); }

            @Override public void addClip(String fileName, float start, float duration, int trackIndex, String cleanup) {
                Track track = timeline.tracks.get(trackIndex);
                Clip clip = new Clip(fileName, start, duration, track.timelineIndex, ClipType.AUDIO, true, 0, 0);
                clip.voiceCleanup = cleanup;
                executeCommand(new AddClipCommand(EditingActivity.this, track, clip));   // "Add Clip: Voiceover1.wav"
                selectingClip(clip, false);
                autoSave.edited();
            }

            @Override public void showError(String message) {
                new AlertDialog.Builder(EditingActivity.this).setTitle(R.string.voiceover).setMessage(message)
                        .setPositiveButton(android.R.string.ok, null).show();
            }

            @Override public void ensureMicPermission(Runnable granted) {
                if (androidx.core.content.ContextCompat.checkSelfPermission(EditingActivity.this, android.Manifest.permission.RECORD_AUDIO)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    granted.run();
                } else {
                    voiceoverPermissionGranted = granted;
                    micPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO);
                }
            }
        };
    }

    private Track addNewTrack() {
        Track trackInfo = new Track();
        loadExistingTrack(trackInfo);

        timeline.addTrack(trackInfo);

        return trackInfo;
        // Add a sample clip to the new track
//        addClipToTrack(trackInfo, "/storage/emulated/0/DoubleClips/sample.mp4", 0, Random.Range(1, 6));
    }

    private TrackFrameLayout addNewTrackUi() {
        TrackFrameLayout track = new TrackFrameLayout(this);
        track.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,//ViewGroup.LayoutParams.MATCH_PARENT,
                TRACK_HEIGHT
        ));
        track.setBackgroundColor(Color.parseColor("#222222"));
        track.setPadding(4, 4, 4, 4);

        // 👻 Add spacer to align 0s with center playhead
        // This spacer is crucial to the new project as it provide a space for new track to have room to click
        View startSpacer = new View(this);
        TrackFrameLayout.LayoutParams spacerParams = new TrackFrameLayout.LayoutParams(
                centerOffset,
                ViewGroup.LayoutParams.MATCH_PARENT
        );
        startSpacer.setLayoutParams(spacerParams);
        track.addView(startSpacer); // Add spacer before any clips

        TextView trackInfoView = new TextView(this);
        LinearLayout.LayoutParams trackInfoParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                TRACK_HEIGHT
        );
        trackInfoView.setLayoutParams(trackInfoParams);
        trackInfoView.setGravity(Gravity.CENTER);
        trackInfoView.setText(I18n.f("Track %d", trackCount));


        final TrackFrameLayout finalRow = track;
        trackInfoView.setOnClickListener(v -> showTrackMenu(v, finalRow));   // the row is looked up at the click: positions change



        timelineTracksContainer.removeView(addNewTrackBlankTrackSpacer);
        timelineTracksContainer.addView(track, trackCount);
        timelineTracksContainer.addView(addNewTrackBlankTrackSpacer);
        trackCount++;

        trackInfoLayout.removeView(addNewTrackButton);
        trackInfoLayout.addView(trackInfoView);
        trackInfoLayout.addView(addNewTrackButton);

        handleTrackInteraction(track);
        if (trackReorder != null) trackReorder.refresh(); // reorder mode: the new label gets a grip too

        return track;
    }

    // ------------------------------------  track reorder  ------------------------------------

    /** The timeline's scroll listener runs every frame during playback; its selection / label work is done this often then. */
    private static final long HEAVY_SCROLL_WORK_INTERVAL_MS = 66;
    private long lastHeavyScrollWorkMs;

    private TrackReorderController trackReorder;
    private NavigationIconLayout reorderTracksButton;

    // ------------------------------------  track actions  ------------------------------------
    // Mute / duplicate / delete / close gaps / move: the same set as Desktop's track menu, each ONE undo step.

    private int trackPositionOf(TrackFrameLayout row) {
        for (int i = 0; i < timeline.tracks.size(); i++) if (timeline.tracks.get(i).viewRef == row) return i;
        return -1;
    }

    /** The menu of a track's label (tap "Track N"). Positions are looked up now: they change with every move / delete. */
    private void showTrackMenu(View anchor, TrackFrameLayout row) {
        final int position = trackPositionOf(row);
        if (position < 0) return;
        final Track track = timeline.tracks.get(position);
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenuInflater().inflate(R.menu.menu_cpn_edit_track_more, popup.getMenu());
        android.view.Menu menu = popup.getMenu();
        menu.findItem(R.id.action_mute_track).setTitle(track.muted ? R.string.track_unmute : R.string.track_mute);
        menu.findItem(R.id.action_close_gaps).setEnabled(track.clips.size() > 1);
        menu.findItem(R.id.action_move_up).setEnabled(position > 0);
        menu.findItem(R.id.action_move_down).setEnabled(position < timeline.tracks.size() - 1);

        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_move_up) { moveTrackByOne(position, -1); return true; }
            if (id == R.id.action_move_down) { moveTrackByOne(position, +1); return true; }
            if (id == R.id.action_duplicate_track) { duplicateTrack(track); return true; }
            if (id == R.id.action_close_gaps) { closeTrackGaps(track); return true; }
            if (id == R.id.action_mute_track) { executeCommand(new MuteTrackCommand(this, track, !track.muted)); return true; }
            if (id == R.id.action_delete_track) { confirmDeleteTrack(track); return true; }
            return false;
        });
        popup.show();
    }

    /** The copy goes right below the original and becomes the selected track. */
    private void duplicateTrack(Track track) {
        DuplicateTrackCommand cmd = new DuplicateTrackCommand(this, track);
        executeCommand(cmd);
        if (cmd.getCopy() != null) selectingTrack(cmd.getCopy());
    }

    /** Deletes a track as one undo step; a track with clips asks first (it takes every clip with it). */
    private void confirmDeleteTrack(Track track) {
        if (track.clips.isEmpty()) {
            executeCommand(new DeleteTrackCommand(this, track));   // one undo step
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_track_title)
                .setMessage(getResources().getQuantityString(R.plurals.delete_track_message, track.clips.size(), track.clips.size()))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    if (timeline.tracks.contains(track)) executeCommand(new DeleteTrackCommand(this, track));
                })
                .show();
    }

    private void closeTrackGaps(Track track) {
        CloseTrackGapsCommand cmd = new CloseTrackGapsCommand(this, track);
        if (cmd.hasChanges()) executeCommand(cmd);        // nothing to close: no empty undo step
    }

    /** MuteTrackCommand: the model flag, the preview sound, the label's speaker icon and the toolbar button. */
    public void setTrackMutedUi(Track track, boolean muted) {
        track.muted = muted;
        if (timelineRenderer != null) timelineRenderer.setTrackMuted(track);
        refreshTrackLabels();
        refreshMuteButton();
        LoggingManager.LogToToast(this, getString(muted ? R.string.track_sound_off : R.string.track_sound_on));
    }

    /** A muted track's label carries a speaker-off icon. Labels are generic ("Track N"), one per position, in track order. */
    private void refreshTrackLabels() {
        for (int i = 0; i < timeline.tracks.size() && i < trackInfoLayout.getChildCount(); i++) {
            View v = trackInfoLayout.getChildAt(i);
            if (!(v instanceof TextView)) continue;
            ((TextView) v).setCompoundDrawablesWithIntrinsicBounds(0, timeline.tracks.get(i).muted ? R.drawable.baseline_volume_off_24 : 0, 0, 0);
        }
    }

    /** The track toolbar's mute button says what a tap will do. */
    private void refreshMuteButton() {
        if (toolbarTrack == null) return;
        NavigationIconLayout button = toolbarTrack.findViewById(R.id.muteTrackButton);
        if (button == null) return;
        boolean muted = selectedTrack != null && selectedTrack.muted;
        button.getIconView().setImageResource(muted ? R.drawable.baseline_volume_up_24 : R.drawable.baseline_volume_off_24);
        button.getTextView().setText(muted ? R.string.track_unmute : R.string.track_mute);
    }

    /**
     * Puts a track that already exists as a model object (a duplicate, or one that was deleted) at position {@code at}: its
     * row, its clip views and its label. Called by DuplicateTrackCommand and by the undo of DeleteTrackCommand.
     */
    public void insertTrackUi(Track track, int at) {
        at = Math.max(0, Math.min(at, timeline.tracks.size()));
        timeline.tracks.add(at, track);
        timeline.reloadTrackIndex();                          // the clips and transitions learn their track number
        loadExistingTrack(track);                             // the row (appended after the last one), its clip views, one more label
        if (track.viewRef != null && track.viewRef.getParent() == timelineTracksContainer) {
            timelineTracksContainer.removeView(track.viewRef);
            timelineTracksContainer.addView(track.viewRef, at);
        }
        finishTrackListChange();
    }

    /** Takes a track out of the timeline and the screen (DeleteTrackCommand, and the undo of a duplicate). */
    public void removeTrackUi(Track track) {
        if (!timeline.tracks.contains(track)) return;
        if (selectedTrack == track) { deselectingTrack(); selectedTrack = null; }
        if (selectedClip != null && track.clips.contains(selectedClip)) deselectingClip();
        timeline.tracks.remove(track);
        timeline.reloadTrackIndex();
        if (track.viewRef != null) timelineTracksContainer.removeView(track.viewRef);
        // The labels are generic ("Track N"): the last one goes (the add-track button is after it).
        if (trackInfoLayout.getChildCount() >= 2) trackInfoLayout.removeView(trackInfoLayout.getChildAt(trackInfoLayout.getChildCount() - 2));
        trackCount--;
        finishTrackListChange();
    }

    private void finishTrackListChange() {
        timeline.recalculateDuration();
        if (trackReorder != null) trackReorder.refresh();
        refreshTrackLabels();
        afterGroupEdit();
        if (timelineRenderer != null) regeneratingTimelineRenderer();   // clips were added / removed: their sound too
    }

    /** CloseTrackGapsCommand: moves the clips (and their end transitions with them) to the given starts. */
    public void applyClipStarts(List<Clip> clips, List<Float> starts) {
        for (int i = 0; i < clips.size(); i++) {
            Clip c = clips.get(i);
            float shift = starts.get(i) - c.startTime;
            c.startTime = starts.get(i);
            if (c.endTransition != null && shift != 0f) {
                c.endTransition.startTime += shift;
                if (c.endTransition.effect != null) c.endTransition.effect.offset += shift;   // the effect's offset mirrors the transition's start
            }
        }
        for (Clip c : clips) placeClipUi(c);
        afterGroupEdit();
    }

    /** The menu's "Move up / down": one row (towards the first row = underneath, towards the last = on top). */
    private void moveTrackByOne(int position, int delta) {
        int to = position + delta;
        if (position < 0 || position >= timeline.tracks.size()) return;
        if (to < 0) { LoggingManager.LogToToast(this, this.getString(R.string.this_is_already_the_first_track)); return; }
        if (to >= timeline.tracks.size()) { LoggingManager.LogToToast(this, this.getString(R.string.this_is_already_the_last_track)); return; }
        executeCommand(new MoveTrackCommand(this, position, to));
    }

    /**
     * Puts the track at position {@code from} at position {@code to}: the model, every number that points at a track
     * (tracks, clips, transitions), the rows, and the preview. Track order is layer order, so what covers what changes.
     * Called by {@link MoveTrackCommand} for both do and undo.
     */
    public void moveTrackUi(int from, int to) {
        int n = timeline.tracks.size();
        if (from == to || from < 0 || to < 0 || from >= n || to >= n) return;
        Track moved = timeline.tracks.remove(from);
        timeline.tracks.add(to, moved);
        timeline.reloadTrackIndex();

        // The rows are the first n children of the container (the blank spacer is last), in track order.
        if (moved.viewRef != null && moved.viewRef.getParent() == timelineTracksContainer) {
            timelineTracksContainer.removeView(moved.viewRef);
            timelineTracksContainer.addView(moved.viewRef, to);
        }
        timeline.recalculateDuration();
        afterGroupEdit();
        if (timelineRenderer != null) {
            if (timelineRenderer.hasGpuPreview()) timelineRenderer.renderNow(currentTime); // reads the live order
            else regeneratingTimelineRenderer();                                           // legacy views stack in build order
            timelineRenderer.refreshGizmo();
        }
    }

    private void toggleTrackReorder() {
        if (trackReorder == null) return;
        boolean on = !trackReorder.isEnabled();
        if (on && timeline.tracks.size() < 2) {
            LoggingManager.LogToToast(this, this.getString(R.string.add_a_second_track_to_reorder_them));
            return;
        }
        trackReorder.setEnabled(on);
        if (reorderTracksButton != null) {
            reorderTracksButton.runAnimation(on ? NavigationIconLayout.AnimationType.SELECTED : NavigationIconLayout.AnimationType.UNSELECTED);
        }
        if (on) LoggingManager.LogToToast(this, this.getString(R.string.drag_to_reorder_lower_tracks_cover));
    }

    /**
     * Execute a command through the command manager.
     * This is the preferred way to perform editing operations.
     */
    // ===========================       CAPTIONS & TRANSLATE       ====================================

    /** Auto captions (speech-to-text, optionally translated): the audio of the timeline or of the selected clips becomes a track of text clips. */
    private void openCaptions() {
        if (isPlaying) stopPlayback(false);
        new com.vanvatcorporation.doubleclips.popups.CaptionsSheet(textAiHost()).show();
    }

    /** Translates the text of the selected text clips (and their group), or of all the text on the timeline. */
    private void openTranslate() {
        if (isPlaying) stopPlayback(false);
        new com.vanvatcorporation.doubleclips.popups.TranslateSheet(textAiHost()).show();
    }

    /** What the captions sheet was told to use: kept while the editor is open, because choosing means leaving the sheet to select clips. */
    private final com.vanvatcorporation.doubleclips.popups.CaptionPicks captionPicks = new com.vanvatcorporation.doubleclips.popups.CaptionPicks();

    private com.vanvatcorporation.doubleclips.popups.TextAiHost textAiHost() {
        final EditingActivity self = this;
        return new com.vanvatcorporation.doubleclips.popups.TextAiHost() {
            @Override public android.app.Activity activity() { return self; }
            @Override public Timeline timeline() { return timeline; }
            @Override public VideoSettings settings() { return settings; }
            @Override public MainAreaScreen.ProjectData project() { return properties; }
            @Override public List<Clip> selectedClips() {
                List<Clip> list = new ArrayList<>();
                if (isClipSelectMultiple) { for (Clip c : selectedClips) if (c != null) list.add(c); }
                else if (selectedClip != null) list.add(selectedClip);
                return list;
            }
            @Override public com.vanvatcorporation.doubleclips.popups.CaptionPicks captionPicks() { return captionPicks; }
            @Override public int frameRate() { return settings == null ? 30 : settings.frameRate; }
            @Override public int videoHeight() { return settings == null ? 0 : settings.videoHeight; }
            @Override public void placeCaptions(List<Clip> clips, boolean replaceOld) { placeCaptionClips(clips, replaceOld); }
            @Override public void replaceTexts(Map<Clip, String> newText) { applyTranslatedTexts(newText); }
            @Override public void addTranslatedCopies(Map<Clip, Clip> copies) { placeTranslatedCopies(copies); }
        };
    }

    /**
     * Puts the generated captions on ONE new track (or, replacing the previous captions, on the track they were on), as a single undo
     * step. They already share one group id, so the whole transcript moves as one.
     */
    private void placeCaptionClips(List<Clip> clips, boolean replaceOld) {
        if (clips.isEmpty()) return;
        BatchCommand batch = new BatchCommand("Generate captions");
        int track = timeline.tracks.size();   // a new track on top
        if (replaceOld) {
            List<Clip> old = new ArrayList<>();
            for (Clip c : timeline.getAllClips()) {
                if (c.groupId != null && c.groupId.startsWith(com.vanvatcorporation.doubleclips.popups.CaptionsSheet.GROUP_PREFIX)) old.add(c);
            }
            if (!old.isEmpty()) {
                int first = old.get(0).trackIndex;
                boolean oneTrack = true;
                for (Clip c : old) if (c.trackIndex != first) oneTrack = false;
                if (oneTrack) track = first;
                batch.addCommand(new DeleteClipsCommand(this, old));
            }
        }
        List<AddClipsCommand.Entry> entries = new ArrayList<>();
        for (Clip c : clips) entries.add(new AddClipsCommand.Entry(c, track));
        batch.addCommand(new AddClipsCommand(this, entries));
        executeCommand(batch);
        if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
    }

    /** Replaces the text of the clips in one undo step. */
    private void applyTranslatedTexts(Map<Clip, String> newText) {
        BatchCommand batch = new BatchCommand("Translate text");
        for (Map.Entry<Clip, String> e : newText.entrySet()) {
            batch.addCommand(new ClipPropertyCommand<String>(this, e.getKey(), "text", e.getKey().textContent, e.getValue(), (c, v) -> c.textContent = v));
        }
        executeCommand(batch);
        if (timelineRenderer != null) {
            timelineRenderer.renderNow(currentTime);
            timelineRenderer.refreshGizmo();
        }
    }

    /** Adds each translated twin on one new track above everything, at the time of its original, as one undo step. */
    private void placeTranslatedCopies(Map<Clip, Clip> copies) {
        if (copies.isEmpty()) return;
        int track = timeline.tracks.size();
        List<AddClipsCommand.Entry> entries = new ArrayList<>();
        for (Clip twin : copies.values()) entries.add(new AddClipsCommand.Entry(twin, track));
        executeCommand(new AddClipsCommand(this, entries));
        if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
    }

    public void executeCommand(CommandUtils.Command cmd) {
        if (gathered != null) {
            cmd.execute();
            gathered.add(cmd);
            return;
        }
        actionManager.executeCommand(cmd);
    }

    /** While edits of several clips run: their commands, which become one undo step. */
    private List<CommandUtils.Command> gathered;

    private void asOneStep(Runnable edits) {
        if (gathered != null) { edits.run(); return; }
        gathered = new ArrayList<>();
        List<CommandUtils.Command> made;
        try {
            edits.run();
        } finally {
            made = gathered;
            gathered = null;
        }
        if (made.isEmpty()) return;
        final List<CommandUtils.Command> steps = made;
        actionManager.executeCommand(new CommandUtils.Command() {
            private boolean ran = true;   // they ran while they were gathered: only a redo runs them again
            @Override public void execute() {
                if (ran) { ran = false; return; }
                for (CommandUtils.Command c : steps) c.execute();
            }
            @Override public void undo() { for (int i = steps.size() - 1; i >= 0; i--) steps.get(i).undo(); }
            @Override public String toString() { return steps.size() == 1 ? steps.get(0).toString() : "Edit " + steps.size() + " clips"; }
        });
    }

    /** Below this (seconds) a cut would leave a half with no length: such a clip is not split. */
    private static final float MIN_SPLIT_PART = 0.001f;

    /**
     * The Split button of every toolbar, as ONE undo step. The selected clip is cut when the playhead is on it;
     * otherwise ({@code selectedOnly} false) every clip under the playhead is.
     */
    // ------------------------------------  join (the opposite of split)  ------------------------------------
    // Same rules as Desktop and iOS (ClipCombiner). The Split button of the clip toolbar reads "Join" while the playhead sits on the
    // seam of the one selected clip and its other half; two selected clips can be joined from the multi-select toolbar.

    private boolean joinButtonShowsJoin = false;

    /** The clips the clip toolbar's button would join right now, or null (then it splits). */
    private Clip[] joinPairAtPlayhead() {
        if (selectedClip == null || !selectedClips.isEmpty() || settings == null) return null;
        return ClipCombiner.pairAtSeam(timeline, selectedClip, currentTime, settings.frameRate);
    }

    // ------------------------------------  detach audio  ------------------------------------

    /** A video with sound of its own to take out. */
    private static boolean canDetachAudio(Clip c) {
        // Muted or not, reversed or not: the button takes the sound out of this clip. A reversed video gives a reversed audio clip,
        // which from then on is its own clip (reversing the video again doesn't touch it).
        return c != null && c.type == ClipType.VIDEO && c.isClipHasAudio && c.duration > 0;
    }

    private void refreshDetachAudioButton() {
        if (toolbarClip == null) return;
        View b = toolbarClip.findViewById(R.id.detachAudioButton);
        if (b != null) b.setVisibility(canDetachAudio(selectedClip) ? View.VISIBLE : View.GONE);
    }

    /**
     * "Detach audio": the video's sound becomes an audio clip of its own (same file, part, speed, volume and effects, same start)
     * on the first track where it fits - or a new one - and the video is muted. ONE undo step. Same as Desktop.
     */
    private void detachAudioUndoable(Clip video) {
        if (!canDetachAudio(video)) return;
        final Clip source = video;
        final Clip audio = new Clip(source);
        audio.type = ClipType.AUDIO;
        audio.isClipHasAudio = true;
        audio.isMute = false;
        audio.isReverse = source.isReverse;     // the sound plays as it did inside the video
        audio.reversedCopy = null;              // the reversed picture copy belongs to the video
        audio.groupId = null;
        audio.viewRef = null;
        // Nothing of the picture comes along.
        audio.chromaKeys = null;
        audio.masks = null;
        audio.clipEffect = null;
        audio.removeBackground = false;
        audio.endTransition = null;
        audio.endTransitionEnabled = false;
        audio.opticalFlow = null;
        audio.velocityEffect = null;
        audio.colorGrade = null;
        audio.motionBlur = null;
        audio.motionTracking = null;
        AudioFx.migrate(audio);

        Track found = null;
        for (Track t : timeline.tracks) {
            if (t == timeline.getTrackFromClip(source)) continue;
            boolean ok = true;
            for (Clip other : t.clips) {
                if (other.type != ClipType.AUDIO
                        || (audio.startTime < other.startTime + other.duration - 1e-4f && other.startTime < audio.startTime + audio.duration - 1e-4f)) { ok = false; break; }
            }
            if (ok) { found = t; break; }
        }
        final Track existing = found;
        final Track fresh = existing == null ? new Track() : null;
        if (fresh != null) fresh.clips.add(audio);
        final boolean wasMuted = source.isMute;
        executeCommand(new CommandUtils.GenericCommand(
                () -> {   // undo
                    if (fresh != null) removeTrackUi(fresh);
                    else {
                        existing.removeClip(audio);
                        if (audio.viewRef != null && existing.viewRef != null) existing.viewRef.removeView(audio.viewRef);
                        if (selectedClip == audio) deselectingClip();
                        timeline.recalculateDuration();
                    }
                    source.setMute(wasMuted);
                    regeneratingTimelineRenderer();
                    refreshDetachAudioButton();
                },
                () -> {   // do / redo
                    if (fresh != null) insertTrackUi(fresh, timeline.tracks.size());
                    else addClipToTrack(existing, audio);
                    source.setMute(true);
                    timeline.recalculateDuration();
                    regeneratingTimelineRenderer();
                    refreshDetachAudioButton();
                }));
    }

    private void refreshJoinButton() {
        if (toolbarClip == null) return;
        boolean join = joinPairAtPlayhead() != null;
        if (join == joinButtonShowsJoin) return;
        joinButtonShowsJoin = join;
        NavigationIconLayout button = toolbarClip.findViewById(R.id.splitMediaButton);
        if (button == null) return;
        button.setIcon(join ? R.drawable.baseline_call_merge_24 : R.drawable.baseline_content_cut_24);
        button.setText(join ? R.string.join : R.string.split);
    }

    /** The multi-select toolbar's Join: exactly two clips. */
    private void joinSelected() {
        if (selectedClips.size() != 2) {
            new AlertDialog.Builder(this).setTitle(R.string.join_clips_title).setMessage(R.string.join_pick_two).setPositiveButton(android.R.string.ok, null).show();
            return;
        }
        joinClips(selectedClips.get(0), selectedClips.get(1));
    }

    private void joinClips(Clip a, Clip b) {
        Clip[] ordered = ClipCombiner.inTimelineOrder(a, b);
        final Clip left = ordered[0], right = ordered[1];
        final int fps = settings.frameRate;
        ClipCombiner.Plan plan = ClipCombiner.plan(left, right, fps);
        if (!plan.ok()) {
            new AlertDialog.Builder(this).setTitle(R.string.join_cant_title).setMessage(joinRefusalText(plan.refusal))
                    .setPositiveButton(android.R.string.ok, null).show();
            return;
        }
        if (plan.differences.isEmpty()) {
            finishJoin(left, right, ClipCombiner.Policy.SAME, fps);
        } else {
            askJoinPolicy(left, right, plan, fps);
        }
    }

    private void finishJoin(Clip left, Clip right, ClipCombiner.Policy policy, int fps) {
        Clip merged = ClipCombiner.combine(left, right, policy, fps);
        executeCommand(new CombineClipsCommand(this, left, right, merged));
        selectingClip(merged, false, false);
    }

    private int joinRefusalText(ClipCombiner.Refusal r) {
        switch (r) {
            case TRACK: return R.string.join_refuse_track;
            case TYPE: return R.string.join_refuse_type;
            case SOURCE: return R.string.join_refuse_source;
            case REVERSE: return R.string.join_refuse_reverse;
            case SOURCE_GAP: return R.string.join_refuse_source_gap;
            case TIME_GAP: return R.string.join_refuse_time_gap;
            case TRANSITION: return R.string.join_refuse_transition;
            default: return R.string.join_refuse_unsupported;
        }
    }

    private int joinDifferenceText(String id) {
        switch (id) {
            case "posX": return R.string.join_diff_posX;
            case "posY": return R.string.join_diff_posY;
            case "rot": return R.string.join_diff_rot;
            case "scaleX": return R.string.join_diff_scaleX;
            case "scaleY": return R.string.join_diff_scaleY;
            case "pivotX": return R.string.join_diff_pivotX;
            case "pivotY": return R.string.join_diff_pivotY;
            case "opacity": return R.string.join_diff_opacity;
            case "speed": return R.string.join_diff_speed;
            case "volume": return R.string.join_diff_volume;
            case "hue": return R.string.join_diff_hue;
            case "saturation": return R.string.join_diff_saturation;
            case "brightness": return R.string.join_diff_brightness;
            case "temperature": return R.string.join_diff_temperature;
            case "mute": return R.string.join_diff_mute;
            case "blend": return R.string.join_diff_blend;
            case "masks": return R.string.join_diff_masks;
            case "background": return R.string.join_diff_background;
            case "clipEffect": return R.string.join_diff_clipEffect;
            case "motion": return R.string.join_diff_motion;
            case "ffmpeg": return R.string.join_diff_ffmpeg;
            default: return R.string.join_diff_combo;
        }
    }

    /** One question for all the differences: the first clip's look, the second's, or hold at the cut. Dismissing it = cancel. */
    private void askJoinPolicy(Clip left, Clip right, ClipCombiner.Plan plan, int fps) {
        StringBuilder text = new StringBuilder(getString(R.string.join_differ_intro)).append('\n');
        for (ClipCombiner.Difference d : plan.differences) text.append("\n  \u2022 ").append(getString(joinDifferenceText(d.id)));
        text.append("\n\n").append(getString(R.string.join_differ_question));

        // A look that changes the speed changes the length too: it must not run into the next clip.
        boolean firstFits = ClipCombiner.fits(timeline, left, right, ClipCombiner.combine(left, right, ClipCombiner.Policy.FIRST, fps), fps);
        boolean secondFits = ClipCombiner.fits(timeline, left, right, ClipCombiner.combine(left, right, ClipCombiner.Policy.SECOND, fps), fps);

        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (20 * density);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        TextView message = new TextView(this);
        message.setText(text.toString());
        box.addView(message);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.join_differ_title)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        addJoinChoice(box, dialog, R.string.join_use_first, firstFits, R.string.join_no_fit, left, right, ClipCombiner.Policy.FIRST, fps);
        addJoinChoice(box, dialog, R.string.join_use_second, secondFits, R.string.join_no_fit, left, right, ClipCombiner.Policy.SECOND, fps);
        addJoinChoice(box, dialog, R.string.join_hold, plan.canHold, R.string.join_no_hold, left, right, ClipCombiner.Policy.HOLD, fps);
        dialog.show();
    }

    private void addJoinChoice(LinearLayout box, AlertDialog dialog, int label, boolean allowed, int whyNot,
                               Clip left, Clip right, ClipCombiner.Policy policy, int fps) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setEnabled(allowed);
        button.setOnClickListener(v -> {
            dialog.dismiss();
            finishJoin(left, right, policy, fps);
        });
        box.addView(button);
        if (!allowed) {
            TextView why = new TextView(this);
            why.setText(whyNot);
            why.setTextSize(12f);
            why.setAlpha(0.7f);
            box.addView(why);
        }
    }

    /** The project's frames per second. */
    public int projectFrameRate() {
        return settings.frameRate;
    }

    private void splitAtPlayhead(boolean selectedOnly) {
        List<Clip> affectedClips = timeline.getClipsAtCurrentTime(currentTime);
        List<Clip> targets = new ArrayList<>();
        if (selectedClip != null && affectedClips.contains(selectedClip)) targets.add(selectedClip);
        else if (!selectedOnly) targets.addAll(affectedClips);

        for (int i = targets.size() - 1; i >= 0; i--) {
            float local = targets.get(i).getLocalClipTime(currentTime);
            if (local < MIN_SPLIT_PART || local > targets.get(i).getDuration() - MIN_SPLIT_PART) targets.remove(i);
        }
        if (targets.isEmpty()) {
            new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();
            return;
        }
        // Clips that exist before the cut: the new ones are the right-hand halves.
        final java.util.Set<Clip> before = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        before.addAll(timeline.getAllClips());
        if (targets.size() == 1) {
            executeCommand(new SplitClipCommand(this, targets.get(0), currentTime));
        } else {
            BatchCommand batch = new BatchCommand("Split " + targets.size() + " Clips");
            for (Clip clip : targets) batch.addCommand(new SplitClipCommand(this, clip, currentTime));
            executeCommand(batch);
        }
        // Several clips of one group cut at once: their right halves form a group of their own (a lone one stays in the group).
        // Undo removes those halves and redo puts the very same ones back, so nothing else has to be recorded.
        List<Clip> rightHalves = new ArrayList<>();
        for (Clip c : timeline.getAllClips()) if (!before.contains(c)) rightHalves.add(c);
        ClipGrouping.separateRightHalves(rightHalves, gc -> gc.groupId, (gc, gid) -> gc.groupId = gid);
        scheduleGroupMarkRefresh();
    }
    
    /**
     * Update undo/redo button states.
     * Called by the CommandManager state change listener.
     */
    private void updateUndoRedoButtons() {
        if (undoButton != null) {
            undoButton.setEnabled(actionManager.isUndoAvailable());
        }
        if (redoButton != null) {
            redoButton.setEnabled(actionManager.isRedoAvailable());
        }
    }

    /**
     * Legacy method for adding clip to track.
     * Consider using AddClipCommand instead for undo/redo support.
     */
    public void addClipToTrack(Track track, Clip data) {
        addClipToTrackUi(track.viewRef, data);

        track.addClip(data);
    }

    private void captureSnapshot() {
        if (timeline == null) return;

        Clip targetClip = selectedClip;
        if (targetClip == null || currentTime < targetClip.startTime || currentTime > targetClip.startTime + targetClip.duration) {
            List<Clip> clipsAtTime = timeline.getClipsAtCurrentTime(currentTime);
            if (!clipsAtTime.isEmpty()) {
                targetClip = clipsAtTime.get(0);
            }
        }

        if (targetClip == null || targetClip.type != ClipType.VIDEO) {
            LoggingManager.LogToToast(this, this.getString(R.string.no_video_clip_found_at_current_pos));
            return;
        }

        float localTime = currentTime - targetClip.startTime + targetClip.startClipTrim;
        String sourcePath = targetClip.getAbsolutePath(properties);

        if (!IOHelper.isFileExist(sourcePath)) {
            LoggingManager.LogToToast(this, I18n.f("Source file not found: %s", sourcePath));
            return;
        }

        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(sourcePath);
            Bitmap bitmap = retriever.getFrameAtTime((long) (localTime * 1000000), MediaMetadataRetriever.OPTION_CLOSEST);
            if (bitmap != null) {
                String snapshotName = "snapshot_" + targetClip.getClipName() + "_" + System.currentTimeMillis() + ".png";
                String destinationPath = IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY, snapshotName);

                IOImageHelper.SaveFileAsPNGImage(this, destinationPath, bitmap);

                // Notify Gallery
                MediaScannerConnection.scanFile(this, new String[]{destinationPath}, null, (path, uri) -> {
                    // Log to note overlay if needed
                });

                LoggingManager.LogToToast(this, I18n.f("Snapshot saved: %s", snapshotName));
            } else {
                LoggingManager.LogToToast(this, this.getString(R.string.failed_to_capture_snapshot));
            }
        } catch (Exception e) {
            LoggingManager.LogExceptionToNoteOverlay(this, e);
            LoggingManager.LogToToast(this, this.getString(R.string.error_capturing_snapshot));
        } finally {
            try {
                retriever.release();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    /**
     * Show a fade-away toast notification for undo/redo actions.
     * @param action "Undo" or "Redo"
     * @param commandDescription Description of the command
     * @param iconResId Icon resource ID
     */
    // ── Reverse (a reversed copy of the whole source file, made once; see ReverseManager) ─────────────

    private ReverseManager reverseManager;
    private Runnable reverseStatusListener;

    // ── Preview files (PreviewClips: preview sound, video proxies, compatible copies; see PreviewMedia) ─────────────

    private PreviewMediaManager previewMedia;

    private final PreviewMediaManager.Host previewMediaHost = new PreviewMediaManager.Host() {
        @Override public void runOnUi(Runnable r) {
            if (!isFinishing() && !isDestroyed()) runOnUiThread(r);
        }

        @Override public void onBatchDone(boolean anyMade) {
            // The preview opened the originals (and no sound) for the clips that waited: open the files that now exist.
            if (!anyMade) return;
            if (isPlaying) stopPlayback(true);
            else regeneratingTimelineRenderer();
        }

        @Override public void onFailed(PreviewMedia.Need need, String why) {
            android.widget.Toast.makeText(EditingActivity.this,
                    getString(R.string.preview_media_failed, need.original.substring(need.original.lastIndexOf('/') + 1)),
                    android.widget.Toast.LENGTH_LONG).show();
        }

        @Override public void onMissingSources(int clips) {
            android.widget.Toast.makeText(EditingActivity.this, getString(R.string.preview_media_missing_source, clips),
                    android.widget.Toast.LENGTH_LONG).show();
        }
    };

    /**
     * "Use proxy" was just switched ON: if clips are missing their proxy, say how many will be processed. Agreeing makes them in the
     * background (shown like Reverse / motion); declining switches "Use proxy" back off.
     */
    private void confirmProxyProcessing() {
        if (previewMedia == null || timeline == null) return;
        final String project = properties.getProjectPath();
        final List<Clip> clips = new ArrayList<>(timeline.getAllClips());
        Executors.newSingleThreadExecutor().execute(() -> {
            final int missing = PreviewMedia.countMissingProxies(project, clips);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || missing == 0) return; // nothing to make: the proxies are all there
                new AlertDialog.Builder(this)
                        .setTitle(R.string.use_proxy_confirm_title)
                        .setMessage(getString(R.string.use_proxy_confirm_message, missing))
                        .setCancelable(false)
                        .setPositiveButton(R.string.use_proxy_confirm_process,
                                (d, w) -> previewMedia.sync(timeline.getAllClips(), true))
                        .setNegativeButton(R.string.use_proxy_confirm_cancel, (d, w) -> turnProxyOff())
                        .show();
            });
        });
    }

    /** The user declined to process the proxies: "Use proxy" goes back off. */
    private void turnProxyOff() {
        settings.setUseProxyPreview(false);
        settings.saveSettings(this, properties);
        if (timelineRenderer != null) timelineRenderer.setUseProxyPreview(false);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Back in the editor: a "finish your project" reminder waiting from last time is not needed any more.
        com.vanvatcorporation.doubleclips.helper.AppNotifications.cancelProjectReminder(this);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Leaving the editor (home screen, another app, the export screen): one reminder about a day later if this project
        // has something in it and isn't exported by then (an export cancels it).
        if (properties != null && timelineHasClips()) {
            com.vanvatcorporation.doubleclips.helper.AppNotifications.scheduleProjectReminder(this, properties.getProjectPath());
        }
    }

    private boolean timelineHasClips() {
        if (timeline == null || timeline.tracks == null) return false;
        for (Track track : timeline.tracks) {
            if (track != null && track.clips != null && !track.clips.isEmpty()) return true;
        }
        return false;
    }

    @Override
    protected void onDestroy() {
        autoSave.stop();
        if (live != null) live.editorClosing();
        if (properties != null) MediaLinks.close(properties.getProjectPath());
        if (reverseStatusListener != null) ClipProcessingTracker.get().removeListener(reverseStatusListener);
        if (reverseManager != null) reverseManager.shutdown();
        if (previewMedia != null) previewMedia.destroy();
        if (voiceover != null) voiceover.shutdown();
        visualsPool.shutdownNow();
        synchronized (visualsLock) { pendingVisuals.clear(); }
        super.onDestroy();
    }

    /** The Reverse switch of the clip panel was flipped: applied at once (and undoable), the copy is made in the background. */
    private void onReverseSwitched(boolean checked) {
        final Clip clip = selectedClip;
        if (clip == null || reverseManager == null) return;
        final boolean before = clip.isReverse();
        if (before == checked) return;
        if (clip.type == ClipType.AUDIO) {
            // An audio clip reverses its sound only: no picture copy to make (the reversed sound is a twin of its preview WAV)
            executeCommand(new ClipPropertyCommand<Boolean>(this, clip, "Reverse", before, checked, (c, value) -> {
                c.setReverse(value);
                autoSave.edited();
                refreshClipWaveform(c);
                regeneratingTimelineRenderer();
            }));
            return;
        }
        if (clip.type != ClipType.VIDEO) {
            clipEditSpecificAreaScreen.reverseCheckbox.setOnCheckedChangeListener(null);
            clipEditSpecificAreaScreen.reverseCheckbox.setChecked(before);
            clipEditSpecificAreaScreen.reverseCheckbox.setOnCheckedChangeListener((button, c) -> onReverseSwitched(c));
            return;
        }
        executeCommand(new ClipPropertyCommand<Boolean>(this, clip, "Reverse", before, checked, (c, value) -> {
            c.setReverse(value);
            if (value) reverseManager.apply(c, true);
            else reverseManager.release(c);
            autoSave.edited();
            refreshReverseStatus();
            refreshClipWaveform(c);
            regeneratingTimelineRenderer(); // plays the copy when there is one, forward when there isn't
        }));
    }

    /** A copy could not be made for a clip the user had just switched on: it goes back off, and the user is told. */
    private void onReverseFailed(Clip clip, String why) {
        if (clip.isReverse()) clip.setReverse(false);
        clip.reversedCopy = null;
        if (clip == selectedClip && clipEditSpecificAreaScreen != null) {
            clipEditSpecificAreaScreen.reverseCheckbox.setOnCheckedChangeListener(null);
            clipEditSpecificAreaScreen.reverseCheckbox.setChecked(false);
            clipEditSpecificAreaScreen.reverseCheckbox.setOnCheckedChangeListener((button, c) -> onReverseSwitched(c));
        }
        autoSave.edited();
        android.widget.Toast.makeText(this, getString(R.string.reverse_failed, why), android.widget.Toast.LENGTH_LONG).show();
        refreshReverseStatus();
    }

    /** The "Processing xx%" line under the Reverse switch follows the running job of the selected clip. */
    private void refreshReverseStatus() {
        refreshProcessingLabels();
        refreshProcessingBadge();
        if (clipEditSpecificAreaScreen == null || clipEditSpecificAreaScreen.reverseProcessingText == null) return;
        String label = selectedClip == null ? null : ClipProcessingTracker.get().propertiesLabel(selectedClip);
        if (label == null) {
            clipEditSpecificAreaScreen.reverseProcessingText.setVisibility(View.GONE);
        } else {
            clipEditSpecificAreaScreen.reverseProcessingText.setText(getString(R.string.processing_percent,
                    ClipProcessingTracker.percent(averageProgress(selectedClip))));
            clipEditSpecificAreaScreen.reverseProcessingText.setVisibility(View.VISIBLE);
        }
    }

    /** Every clip with a running job shows "Applying Proxy... 52.6%" over its timeline block; the others show nothing. */
    private void refreshProcessingLabels() {
        if (timeline == null) return;
        ClipProcessingTracker tracker = ClipProcessingTracker.get();
        for (Clip clip : timeline.getAllClips()) {
            if (clip.viewRef == null) continue;
            String label = ProcessingBadgeView.clipLabel(this, clip); // in the user's language
            // A pointer whose file is gone or changed says so on the clip (the processing text wins while a job runs).
            if (label == null && properties != null && clip.clipName != null && MediaLinks.isLost(properties.getProjectPath(), clip.clipName))
                label = getString(R.string.media_lost);
            clip.viewRef.setProcessingLabel(label);
        }
    }

    private ProcessingBadgeView processingBadge;

    private int dpToPx(float dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    /**
     * A small badge over the preview: "Applying 3 features..." with a spinner while anything is being made (tap it to list which clip and
     * feature are at what percent), "<feature> applied" with a green tick for a moment once it is all done, nothing otherwise.
     */
    private void refreshProcessingBadge() {
        if (outerPreviewViewGroup == null) return;
        if (processingBadge == null) {
            processingBadge = new ProcessingBadgeView(this);
            RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.addRule(RelativeLayout.ALIGN_PARENT_TOP);
            lp.addRule(RelativeLayout.CENTER_HORIZONTAL);
            lp.topMargin = dpToPx(8);
            outerPreviewViewGroup.addView(processingBadge, lp);
        }
        processingBadge.refresh();
        if (processingBadge.getVisibility() == View.VISIBLE) processingBadge.bringToFront();
    }

    private static double averageProgress(Clip clip) {
        double sum = 0;
        java.util.List<ClipProcessingTracker.Job> jobs = ClipProcessingTracker.get().runningFor(clip);
        for (ClipProcessingTracker.Job j : jobs) sum += j.progress();
        return jobs.isEmpty() ? 0 : sum / jobs.size();
    }

    private void showUndoRedoToast(String action, String commandDescription, int iconResId) {
        try {
            LayoutInflater inflater = getLayoutInflater();
            View layout = inflater.inflate(R.layout.toast_undo_redo, null);

            ImageView icon = layout.findViewById(R.id.toastIcon);
            TextView text = layout.findViewById(R.id.toastText);

            icon.setImageResource(iconResId);
            text.setText(action + ": " + commandDescription);

            android.widget.Toast toast = new android.widget.Toast(getApplicationContext());
            toast.setDuration(android.widget.Toast.LENGTH_SHORT);
            toast.setView(layout);
            toast.show();
        } catch (Exception e) {
            // Fallback to simple toast if custom layout fails
            android.widget.Toast.makeText(this, action + ": " + commandDescription, android.widget.Toast.LENGTH_SHORT).show();
        }
    }
    public void addClipToTrackUi(TrackFrameLayout trackLayout, Clip data)
    {
        ImageGroupView clipView = new ImageGroupView(this);
        TrackFrameLayout.LayoutParams params = new TrackFrameLayout.LayoutParams(
                (int) (data.duration * pixelsPerSecond),
                TRACK_HEIGHT - 4 // 16
        );
        //params.leftMargin = getTimeInX(data.startTime);
        //params.topMargin = 4; // 8
        clipView.setX(getTimeInX(data.startTime));
        clipView.setLayoutParams(params);
        clipView.setBackgroundColor(0xFF000000);
        clipView.showLoading();
        // Set the thumbnail using preview for less resource consumption.
        loadClipVisuals(data, clipView);
//        clipView.setFilledImageBitmap(combineThumbnails(extractThumbnail(this, data.getAbsolutePreviewPath(properties), data)));
        clipView.setTag(data);


        data.initClip(clipView, this, timelineScroll);

        if (properties != null && data.clipName != null && MediaLinks.isLost(properties.getProjectPath(), data.clipName))
            clipView.setProcessingLabel(getString(R.string.media_lost));



        clipView.post(() -> {
            // Once for all the clips added together (opening a project adds them all): each of them ran this over EVERY clip,
            // the ruler and every track before, which made opening a long project quadratic.
            scheduleClipEndUpdate();

            for (Keyframe keyframe : data.keyframes.keyframes) {
                addKeyframeUi(data, keyframe);
            }
            syncMaskKnots(data);
        });




        trackLayout.addView(clipView);
        data.addTransitionKnotToTrack(trackLayout);

        handleClipInteraction(clipView);
        scheduleGroupMarkRefresh();
    }

    // ======================================================================
    //  Per-property keyframes in the clip sheet and on the timeline (the iOS design)
    // ======================================================================
    //
    // A property with keyframes shows (and edits) its value AT THE PLAYHEAD: changing it adds a keyframe of just that
    // property there, or changes the one that is there. A property without keyframes is edited as before. The diamond
    // beside each property turns its animation on at the playhead, or takes its keyframe there off (when that was the
    // last one, the property stays at that value). On the timeline a keyframe's diamond lights up while the playhead is
    // on it; tapping one moves the playhead onto it, so the sheet then edits that keyframe.

    /** Easing of a keyframe the editor creates (a diamond, editing an animated property, the toolbar button): iOS's default. */
    public static final EasingType KEYFRAME_DEFAULT_EASING = EasingType.LINEAR;
    /** A timeline keyframe lights up when the playhead is within this many seconds of it. */
    private static final float KEYFRAME_KNOT_ACTIVE_SECONDS = 0.02f;
    /** Exact time of the keyframe the playhead was last snapped onto (NaN = none), see the timeline scroll listener. */
    private float playheadSnapTime = Float.NaN;
    /** The clip's properties and keyframes when the clip sheet opened: one undo step for everything done in it. */
    private KeyframeSnapshot sheetBefore;

    /** A copy of a clip's static properties and keyframes, for undo. */
    private static final class KeyframeSnapshot {
        final VideoProperties statics;
        final List<Keyframe> keys = new ArrayList<>();
        final String speedSignature;
        final float inAnimStrength, outAnimStrength;
        final com.vanvatcorporation.doubleclips.MotionTracking tracking;
        final ClipOpticalFlow flow;
        final String velocity;
        final com.vanvatcorporation.doubleclips.ColorGrade grade;

        private KeyframeSnapshot(Clip clip) {
            tracking = com.vanvatcorporation.doubleclips.MotionTracking.copy(clip.motionTracking);
            flow = clip.opticalFlow == null ? null : new ClipOpticalFlow(clip.opticalFlow);
            velocity = clip.velocityEffect;
            grade = com.vanvatcorporation.doubleclips.ColorGrade.copy(clip.colorGrade);
            speedSignature = clip.speedSignature();
            inAnimStrength = clip.inAnimation == null ? 1f : clip.inAnimation.strength;
            outAnimStrength = clip.outAnimation == null ? 1f : clip.outAnimation.strength;
            statics = new VideoProperties(clip.videoProperties);
            for (Keyframe k : clip.keyframes.keyframes) keys.add(k.copy());
        }

        static KeyframeSnapshot of(Clip clip) { return new KeyframeSnapshot(clip); }

        private static boolean sameLook(VideoProperties a, VideoProperties b) {
            for (VideoProperties.ValueType type : VideoProperties.ValueType.CHANNELS) {
                if (a.getValue(type) != b.getValue(type)) return false;
            }
            if (a.valueCropZoom != b.valueCropZoom || a.valueCropRatio != b.valueCropRatio || a.valueCropRot != b.valueCropRot || a.valueCropPanX != b.valueCropPanX || a.valueCropPanY != b.valueCropPanY) return false;
            if (!java.util.Arrays.equals(a.perspective(), b.perspective())) return false;
            return a.flipH == b.flipH && a.flipV == b.flipV;
        }

        boolean sameAs(KeyframeSnapshot other) {
            if (keys.size() != other.keys.size() || !sameLook(statics, other.statics)) return false;
            if (inAnimStrength != other.inAnimStrength || outAnimStrength != other.outAnimStrength) return false;
            if (!com.vanvatcorporation.doubleclips.MotionTracking.same(tracking, other.tracking)) return false;
            if (!java.util.Objects.equals(velocity, other.velocity) || !ClipOpticalFlow.same(flow, other.flow)) return false;
            if (!com.vanvatcorporation.doubleclips.ColorGrade.same(grade, other.grade)) return false;
            for (int i = 0; i < keys.size(); i++) {
                Keyframe a = keys.get(i), b = other.keys.get(i);
                if (a.getLocalTime() != b.getLocalTime() || a.easing != b.easing
                        || !java.util.Objects.equals(a.channels, b.channels) || !sameLook(a.value, b.value)) return false;
            }
            return true;
        }

        void restoreInto(Clip clip) {
            clip.videoProperties = new VideoProperties(statics);
            clip.motionTracking = com.vanvatcorporation.doubleclips.MotionTracking.copy(tracking);
            clip.opticalFlow = flow == null ? null : new ClipOpticalFlow(flow);
            clip.velocityEffect = velocity;
            clip.colorGrade = com.vanvatcorporation.doubleclips.ColorGrade.copy(grade);
            if (clip.inAnimation != null) clip.inAnimation.strength = inAnimStrength;
            if (clip.outAnimation != null) clip.outAnimation.strength = outAnimStrength;
            clip.keyframes.keyframes.clear();
            for (Keyframe k : keys) clip.keyframes.keyframes.add(k.copy());
        }
    }

    /** A clip's animations, effect and text look (with its keyframes), for undo. */
    private static final class LookSnapshot {
        final AnimationClip in, out, textIn, textOut, textLoop;
        final EffectTemplate effect;
        final TextStyle style;
        final float fontSize;
        final KeyframeSnapshot keys;

        LookSnapshot(Clip c) {
            in = copy(c.inAnimation);
            out = copy(c.outAnimation);
            textIn = copy(c.textInAnimation);
            textOut = copy(c.textOutAnimation);
            textLoop = copy(c.textLoopAnimation);
            effect = copy(c.clipEffect);
            style = c.textStyle == null ? null : new TextStyle(c.textStyle);
            fontSize = c.fontSize;
            keys = KeyframeSnapshot.of(c);
        }

        private static AnimationClip copy(AnimationClip a) { return a == null ? null : new AnimationClip(a); }

        private static EffectTemplate copy(EffectTemplate e) {
            if (e == null) return null;
            EffectTemplate made = new EffectTemplate(e.style, e.duration, e.offset);
            made.type = e.type;
            made.params = e.params == null ? null : new java.util.HashMap<>(e.params);
            made.setUnknownKeys(e.getUnknownKeys());
            return made;
        }

        void restoreInto(Clip c) {
            c.inAnimation = copy(in);
            c.outAnimation = copy(out);
            c.textInAnimation = copy(textIn);
            c.textOutAnimation = copy(textOut);
            c.textLoopAnimation = copy(textLoop);
            c.clipEffect = copy(effect);
            c.textStyle = style == null ? null : new TextStyle(style);
            c.fontSize = fontSize;
            keys.restoreInto(c);
        }

        private static boolean same(AnimationClip a, AnimationClip b) {
            return a == null || b == null ? a == b : java.util.Objects.equals(a.type, b.type) && a.duration == b.duration && a.strength == b.strength;
        }

        boolean sameAs(LookSnapshot o) {
            boolean effects = effect == null || o.effect == null ? effect == o.effect : java.util.Objects.equals(effect.style, o.effect.style)
                    && effect.duration == o.effect.duration && effect.offset == o.effect.offset && java.util.Objects.equals(effect.params, o.effect.params);
            boolean styles = style == null || o.style == null ? style == o.style : style.sameLookAs(o.style) && java.util.Objects.equals(style.name, o.style.name);
            return effects && styles && fontSize == o.fontSize && same(in, o.in) && same(out, o.out)
                    && same(textIn, o.textIn) && same(textOut, o.textOut) && same(textLoop, o.textLoop) && keys.sameAs(o.keys);
        }
    }

    /** Runs {@code change} on the clip's look as one undo step (nothing is recorded when nothing changed). */
    private void editLook(String name, Clip clip, Runnable change) {
        final LookSnapshot before = new LookSnapshot(clip);
        change.run();
        final LookSnapshot after = new LookSnapshot(clip);
        if (before.sameAs(after)) return;
        executeCommand(new TransformGestureCommand(name + ": " + clip.getClipName(),
                () -> { after.restoreInto(clip); lookRestored(clip); }, () -> { before.restoreInto(clip); lookRestored(clip); }));
    }

    private void lookRestored(Clip clip) {
        keyframesRestored(clip);
        if (timelineRenderer != null) timelineRenderer.refreshGizmo();   // a text's box follows its size
    }

    /** What the text screen changed, put on every text clip it was opened for: one undo step. */
    private void applySeveralTexts() {
        final List<Clip> targets = severalTexts;
        severalTexts = null;
        final TextEditSpecificAreaScreen screen = textEditSpecificAreaScreen;
        if (targets == null || !screen.showsSeveral()) return;
        final Float size = screen.sizeForAll();
        final boolean look = screen.lookChanged();
        final TextStyle animated = screen.takePendingAnimationStyle();
        if (size == null && !look && animated == null) return;
        asOneStep(() -> {
            for (Clip c : targets) editLook("Text style", c, () -> {
                if (size != null) c.fontSize = size;
                if (look) c.textStyle = screen.applyChangesTo(c.textStyle);
                if (animated != null) {
                    if (animated.inAnimationId != null) applyStyleAnimation(animSlot(c, true), animated.inAnimationId);
                    if (animated.outAnimationId != null) applyStyleAnimation(animSlot(c, false), animated.outAnimationId);
                }
            });
        });
    }

    /** Records one undo step if the clip's properties / keyframes differ from {@code before}. */
    private void commitKeyframeEdit(String name, Clip clip, KeyframeSnapshot before) {
        if (clip == null || before == null) return;
        KeyframeSnapshot after = KeyframeSnapshot.of(clip);
        if (before.sameAs(after)) return;
        // A speed key added / removed / moved / changed (by the sheet, the keyframe list, the timeline knots or "clear"):
        // the clip plays a different amount of source, so its timeline length follows.
        if (!before.speedSignature.equals(after.speedSignature)) refitForSpeed(clip);
        // The clip already holds the "after" state; executing the command re-applies it (idempotent) and puts it on the stack.
        executeCommand(new TransformGestureCommand(name,
                () -> { String speedBefore = clip.speedSignature(); after.restoreInto(clip); refitIfSpeedMoved(clip, speedBefore); keyframesRestored(clip); },
                () -> { String speedBefore = clip.speedSignature(); before.restoreInto(clip); refitIfSpeedMoved(clip, speedBefore); keyframesRestored(clip); }));
    }

    /** The clip's speed (a value or a keyframe) changed: its timeline length follows, as on Desktop / iOS. Video and audio only. */
    private void refitForSpeed(Clip clip) {
        if (clip == null || (clip.type != ClipType.VIDEO && clip.type != ClipType.AUDIO)) return;
        float before = clip.duration;
        clip.refitDuration();
        if (Math.abs(clip.duration - before) < 1e-4f) return;
        if (clip.viewRef != null) {
            revalidationClipView(clip);
            clip.viewRef.requestLayout();
        }
        updateCurrentClipEnd();
    }

    /** Undo / redo put the properties back: refit only when that moved the speed (a clip never refitted keeps its length). */
    private void refitIfSpeedMoved(Clip clip, String speedBefore) {
        if (clip != null && !clip.speedSignature().equals(speedBefore)) refitForSpeed(clip);
    }

    private void keyframesRestored(Clip clip) {
        syncKeyframeKnots(clip);
        if (speedPanel != null && (selectedClip == clip || isClipSelectMultiple)) speedPanel.refresh();
        if (colorPanel != null) colorPanel.refresh();
        if (motionController != null && (selectedClip == clip || isClipSelectMultiple)) motionController.refresh();
        if (looksPanel != null) looksPanel.refresh();
        if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
        if (selectedClip == clip && clipEditSpecificAreaScreen != null && clipEditSpecificAreaScreen.getVisibility() == View.VISIBLE) {
            rebuildSheetKeyframeList();
            populateSheetProperties();
        }
    }

    /** The toolbar's keyframe button: keys EVERY property at the playhead, from the look at that moment. */
    private void keyAllAtPlayhead(Clip clip) {
        KeyframeSnapshot before = KeyframeSnapshot.of(clip);
        if (!clip.keyframes.keyAll(clip, currentTime - clip.startTime, settings.frameRate, KEYFRAME_DEFAULT_EASING)) return;
        commitKeyframeEdit("Add Keyframe: " + clip.getClipName(), clip, before);
    }

    // ---- timeline diamonds ---------------------------------------------------------------

    /** Puts the playhead exactly on a keyframe (a tap on its diamond). */
    private void snapPlayheadTo(float time) {
        playheadSnapTime = time;
        setCurrentTime(time);
        refreshKeyframeKnotHighlight();
        refreshJoinButton();
    }

    private boolean keyframeAtPlayhead(Clip clip, Keyframe keyframe) {
        return Math.abs(keyframe.getGlobalTime(clip) - currentTime) <= KEYFRAME_KNOT_ACTIVE_SECONDS;
    }

    private void styleKeyframeKnot(View knot, boolean active) {
        knot.setSelected(active); // the flag that says which colour it has now
        knot.setBackgroundColor(active ? getColor(R.color.keyframe_active) : Color.WHITE);
    }

    /** Colours the selected clip's diamonds: the accent while the playhead is on one, white otherwise. */
    private void refreshKeyframeKnotHighlight() {
        Clip clip = selectedClip;
        if (clip == null || clip.viewRef == null) return;
        for (int i = 0; i < clip.viewRef.getChildCount(); i++) {
            View knot = clip.viewRef.getChildAt(i);
            Object tag = knot.getTag(R.id.keyframe_knot_tag);
            if (!(tag instanceof Keyframe)) continue;
            boolean active = keyframeAtPlayhead(clip, (Keyframe) tag);
            if (knot.isSelected() != active) styleKeyframeKnot(knot, active);
        }
    }

    /** Rebuilds the clip's diamonds from its keyframes (after anything added, removed or replaced them). */
    private void syncKeyframeKnots(Clip clip) {
        if (clip == null || clip.viewRef == null) return;
        clearKeyframeUi(clip);
        for (Keyframe k : clip.keyframes.keyframes) addKeyframeUi(clip, k);
        refreshClipCurves(clip);
    }

    /** The clip's opacity / volume curves are drawn from its data: draw them again after the data changed. */
    private void refreshClipCurves(Clip clip) {
        if (clip != null && clip.viewRef != null && clip.viewRef.getCurves() != null) clip.viewRef.getCurves().refresh();
    }

    /** What the curves drawn on a clip need from the editor: undo steps, the frame rate and moving the playhead. */
    private final ClipCurveView.Host curveHost = new ClipCurveView.Host() {
        @Override public Object begin(Clip clip) { return KeyframeSnapshot.of(clip); }
        @Override public void commit(String name, Clip clip, Object before) {
            commitKeyframeEdit(name, clip, (KeyframeSnapshot) before);   // an undo step only when something changed
            syncKeyframeKnots(clip);
        }
        @Override public int frameRate() { return settings.frameRate; }
        @Override public void seek(float globalTime) { snapPlayheadTo(globalTime); }
    };

    // ---- mask keyframes on the timeline --------------------------------------------------------

    private static final int MASK_KNOT_COLOR = 0xFF2DD4BF, MASK_KNOT_ACTIVE_COLOR = 0xFFFF9F0A;

    private void styleMaskKnot(View knot, boolean active) {
        knot.setSelected(active);
        knot.setBackgroundColor(active ? MASK_KNOT_ACTIVE_COLOR : MASK_KNOT_COLOR);
    }

    /** The playhead is on this mask keyframe (to within half a frame). */
    private boolean maskKeyAtPlayhead(Clip clip, ClipMask.Key key) {
        return Math.abs(clip.startTime + key.time - currentTime) <= 0.5f / Math.max(1, settings.frameRate);
    }

    /** Rebuilds the clip's mask diamonds (small, along the bottom edge, a different colour from the clip's own keyframes). */
    private void syncMaskKnots(Clip clip) {
        if (clip == null || clip.viewRef == null) return;
        for (int i = clip.viewRef.getChildCount() - 1; i >= 0; i--) {
            View child = clip.viewRef.getChildAt(i);
            if (child.getTag(R.id.mask_knot_tag) != null) clip.viewRef.removeView(child);
        }
        // The diamonds of the mask being edited (several masks each have their own keyframes).
        ClipMask editedMask = maskController == null ? (clip.hasMasks() ? clip.masks.get(0) : null) : maskController.editedMask(clip);
        if (editedMask == null || editedMask.keys == null) return;
        int size = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 8, getResources().getDisplayMetrics());
        int edge = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 4, getResources().getDisplayMetrics());
        int height = clip.viewRef.getHeight() > 0 ? clip.viewRef.getHeight()
                : (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 40, getResources().getDisplayMetrics());
        for (ClipMask.Key key : editedMask.keys) {
            if (key.time < -0.01f) continue;   // before the clip's start (a split keeps it for the shape)
            View knot = new View(this);
            knot.setRotation(45f);
            knot.setPivotX(size / 2f);
            knot.setPivotY(size / 2f);
            knot.setVisibility(selectedClip == clip ? View.VISIBLE : View.GONE);
            knot.setTag(R.id.mask_knot_tag, key);
            knot.setTag(R.id.clip_knot_tag, clip);
            styleMaskKnot(knot, maskKeyAtPlayhead(clip, key));
            RelativeLayout.LayoutParams params = new RelativeLayout.LayoutParams(size, size);
            params.topMargin = height - size - edge;
            knot.setX(key.time * pixelsPerSecond - size / 2f + 2);
            knot.setOnClickListener(v -> snapPlayheadTo(clip.startTime + key.time)); // a tap moves the playhead there
            clip.viewRef.addView(knot, params);
        }
    }

    /** The selected clip's mask diamonds: orange while the playhead is on one. */
    private void refreshMaskKnotHighlight() {
        Clip clip = selectedClip;
        if (clip == null || clip.viewRef == null) return;
        for (int i = 0; i < clip.viewRef.getChildCount(); i++) {
            View knot = clip.viewRef.getChildAt(i);
            Object tag = knot.getTag(R.id.mask_knot_tag);
            if (!(tag instanceof ClipMask.Key)) continue;
            boolean active = maskKeyAtPlayhead(clip, (ClipMask.Key) tag);
            if (knot.isSelected() != active) styleMaskKnot(knot, active);
        }
    }

    // ---- clip sheet ----------------------------------------------------------------------

    private float sheetLocalTime() {
        return Math.min(Math.max(currentTime - selectedClip.startTime, 0f), selectedClip.duration);
    }

    private boolean sheetPlayheadInsideClip() {
        return currentTime >= selectedClip.startTime - 0.001f && currentTime <= selectedClip.startTime + selectedClip.duration + 0.001f;
    }

    /** The slider properties keep the ranges the sheet always had. */
    private static float clampSheetValue(VideoProperties.ValueType type, float value) {
        switch (type) {
            case Opacity: return Math.clamp(value, 0f, 1f);
            case Speed: return Math.clamp(value, 0.01f, 10f);
            case Saturation: case Brightness: return Math.clamp(value, -10f, 10f);
            case Temperature: return Math.clamp(value, 1000f, 40000f);
            default: return value;
        }
    }

    /** What the sheet shows for a property right now (its fallback when a field holds no number). */
    private float readSheetValue(VideoProperties.ValueType type, float fallback) {
        ClipEditSpecificAreaScreen sheet = clipEditSpecificAreaScreen;
        switch (type) {
            case PosX: return ParserHelper.TryParse(sheet.positionXField.getText().toString(), fallback);
            case PosY: return ParserHelper.TryParse(sheet.positionYField.getText().toString(), fallback);
            case Rot: return ParserHelper.TryParse(sheet.rotationField.getText().toString(), fallback);
            case ScaleX: return ParserHelper.TryParse(sheet.scaleXField.getText().toString(), fallback);
            case ScaleY: return ParserHelper.TryParse(sheet.scaleYField.getText().toString(), fallback);
            case PivotX: return ParserHelper.TryParse(sheet.pivotXField.getText().toString(), fallback);
            case PivotY: return ParserHelper.TryParse(sheet.pivotYField.getText().toString(), fallback);
            case PerspX0: case PerspY0: case PerspX1: case PerspY1: case PerspX2: case PerspY2: case PerspX3: case PerspY3:
                return ParserHelper.TryParse(sheet.perspectiveFields[type.ordinal() - VideoProperties.ValueType.PerspX0.ordinal()].getText().toString(), fallback);
            case Hue: return ParserHelper.TryParse(sheet.hueField.getText().toString(), fallback);
            case Volume: return ParserHelper.TryParse(sheet.volumeField.getText().toString(), fallback);
            case Opacity: return clampSheetValue(type, sheet.opacitySeekbar.getProgressFloat());
            case Speed: return clampSheetValue(type, sheet.speedSeekbar.getProgressFloat());
            case Saturation: return clampSheetValue(type, sheet.saturationSeekbar.getProgressFloat());
            case Brightness: return clampSheetValue(type, sheet.brightnessSeekbar.getProgressFloat());
            case Temperature: return clampSheetValue(type, sheet.temperatureSeekbar.getProgressFloat());
            default: return fallback;
        }
    }

    /**
     * Writes what was edited in the sheet: each property whose value really changed (beyond the sliders' 2-decimal
     * rounding) goes into the keyframe at the playhead when some keyframe holds the property, else into the clip's static
     * value. Properties that did not change are left exactly as they were. Returns true when anything changed.
     */
    private boolean applySheetProperties() {
        Clip clip = selectedClip;
        if (clip == null) return false;
        boolean inside = sheetPlayheadInsideClip();
        float local = sheetLocalTime();
        Keyframe keyframeHere = clip.keyframes.keyframeAtLocal(local); // before any edit can add one
        boolean changed = false;
        boolean speedChanged = false;
        for (VideoProperties.ValueType type : VideoProperties.ValueType.SHEET) {
            float current = clampSheetValue(type, clip.keyframes.getValueAtTime(clip, currentTime, type));
            float edited = readSheetValue(type, current);
            if (Math.abs(edited - current) <= KeyframeChannels.SAME_VALUE_TOLERANCE) continue;
            if (type == VideoProperties.ValueType.Speed) speedChanged = true;
            if (clip.keyframes.isAnimated(type)) {
                if (!inside) continue; // a keyframe can't be placed outside the clip
                clip.keyframes.setKey(type, local, edited, clip, settings.frameRate, KEYFRAME_DEFAULT_EASING);
            } else {
                clip.videoProperties.setValue(edited, type);
            }
            changed = true;
        }
        // The easing belongs to the keyframe that was at the playhead when the sheet showed it.
        if (keyframeHere != null && clip.keyframes.keyframes.contains(keyframeHere)) {
            EasingType easing = clipEditSpecificAreaScreen.easingPicker.getEasing();
            if (easing != null && easing != keyframeHere.easing) {
                keyframeHere.easing = easing;
                changed = true;
            }
        }
        // Speed changes how long the clip plays its source: the timeline length follows (Desktop / iOS do the same).
        if (speedChanged) refitForSpeed(clip);
        if (changed) { syncKeyframeKnots(clip); refreshClipWaveform(clip); }
        return changed;
    }

    // ---- several clips selected: one sheet edits them together ("-" where they differ) ------------------------------------

    /** The selected clips a multi-sheet property applies to. */
    private List<Clip> multiTargets(VideoProperties.ValueType type) {
        List<Clip> out = new ArrayList<>();
        for (Clip c : selectedClips) {
            if (c == null) continue;
            if (type == VideoProperties.ValueType.Volume) {
                if (c.type == ClipType.AUDIO || (c.type == ClipType.VIDEO && c.isClipHasAudio())) out.add(c);
            } else if (c.type != ClipType.EFFECT && c.type != ClipType.AUDIO && c.type != ClipType.TRANSITION) {
                out.add(c);
            }
        }
        return out;
    }

    private static String multiText(float v) {
        if (v == (long) v) return String.valueOf((long) v);
        return String.format(java.util.Locale.US, "%.2f", v).replaceAll("0*$", "").replaceAll("\\.$", "");
    }

    /** Fills the multi-clip sheet: the shared value of each property at the playhead, or "-" when the clips differ. */
    private void populateMultiProperties() {
        ClipsEditSpecificAreaScreen sheet = clipsEditSpecificAreaScreen;
        for (Map.Entry<VideoProperties.ValueType, android.widget.EditText> e : sheet.multiFields.entrySet()) {
            VideoProperties.ValueType type = e.getKey();
            List<Clip> targets = multiTargets(type);
            sheet.multiRows.get(type).setVisibility(targets.isEmpty() ? View.GONE : View.VISIBLE);
            if (sheet.multiTitles.get(type) != null) sheet.multiTitles.get(type).setVisibility(targets.isEmpty() ? View.GONE : View.VISIBLE);
            String shown = "";
            if (!targets.isEmpty()) {
                float first = clampSheetValue(type, targets.get(0).keyframes.getValueAtTime(targets.get(0), currentTime, type));
                boolean same = true;
                for (Clip c : targets) {
                    float v = clampSheetValue(type, c.keyframes.getValueAtTime(c, currentTime, type));
                    if (Math.abs(v - first) > KeyframeChannels.SAME_VALUE_TOLERANCE) { same = false; break; }
                }
                shown = same ? multiText(first) : "-";
                sheet.multiFirst.put(type, first);
            }
            e.getValue().setText(shown);
            sheet.multiShown.put(type, shown);
        }
        sheet.syncSliders();
        for (VideoProperties.ValueType type : sheet.multiFields.keySet()) {
            int under = 0, on = 0;
            boolean animated = false;
            for (Clip c : multiTargets(type)) {
                animated |= c.keyframes.isAnimated(type);
                if (!playheadInside(c)) continue;
                under++;
                if (c.keyframes.keyframeIndex(currentTime - c.startTime, type) >= 0) on++;
            }
            sheet.showDiamond(type, under > 0 && on == under ? ClipEditSpecificAreaScreen.KeyMode.ON_KEY
                    : animated ? ClipEditSpecificAreaScreen.KeyMode.ANIMATED : ClipEditSpecificAreaScreen.KeyMode.OFF, under > 0);
        }
        sheet.muteShown = populateMultiToggle(sheet.muteSpinner, sheet.muteRow, true);
        sheet.lockShown = populateMultiToggle(sheet.lockSpinner, sheet.lockRow, false);
    }

    private boolean playheadInside(Clip c) { return currentTime >= c.startTime - 0.001f && currentTime <= c.startTime + c.duration + 0.001f; }

    /** A diamond of the several-clips sheet: the clips under the playhead all lose their key there, or those without get one. */
    private void onMultiKeyDiamond(VideoProperties.ValueType type) {
        applyMultiProperties();   // what was typed comes first
        List<Clip> under = new ArrayList<>(), some = new ArrayList<>();
        for (Clip c : multiTargets(type)) if (playheadInside(c)) under.add(c);
        boolean every = true;
        for (Clip c : under) every &= c.keyframes.keyframeIndex(currentTime - c.startTime, type) >= 0;
        for (Clip c : under) if ((c.keyframes.keyframeIndex(currentTime - c.startTime, type) >= 0) == every) some.add(c);
        final boolean remove = every;
        asOneStep(() -> {
            for (Clip c : some) {
                KeyframeSnapshot before = KeyframeSnapshot.of(c);
                float local = Math.min(Math.max(currentTime - c.startTime, 0f), c.duration);
                if (remove) {
                    Float removed = c.keyframes.removeKey(type, local);
                    if (removed != null && !c.keyframes.isAnimated(type)) c.videoProperties.setValue(removed, type);
                } else {
                    VideoProperties.ValueType partner = linkedPartner(type);
                    float value = c.keyframes.getValueAtTime(c, currentTime, type), other = partner == null ? 0f : c.keyframes.getValueAtTime(c, currentTime, partner);
                    boolean both = partner != null && !c.keyframes.isAnimated(partner);
                    c.keyframes.setKey(type, local, value, c, settings.frameRate, KEYFRAME_DEFAULT_EASING);
                    if (both) c.keyframes.setKey(partner, local, other, c, settings.frameRate, KEYFRAME_DEFAULT_EASING);
                }
                commitKeyframeEdit("Keyframe: " + c.getClipName(), c, before);
            }
        });
        populateMultiProperties();
    }

    private String multiDurationShown = "";

    /** The length typed for all clips. Left alone (or "-"), every clip keeps its own. */
    private void applyMultiDuration() {
        String text = clipsEditSpecificAreaScreen.clipsDurationContent.getText().toString().trim();
        final float seconds = text.equals(multiDurationShown) ? Float.NaN : ParserHelper.TryParse(text, Float.NaN);
        if (Float.isNaN(seconds) || seconds <= 0f) return;
        final List<Clip> clips = new ArrayList<>(selectedClips);
        final float[] before = new float[clips.size()];
        for (int i = 0; i < before.length; i++) before[i] = clips.get(i).duration;
        final Runnable shown = () -> { updateClipLayouts(); updateCurrentClipEnd(); };
        executeCommand(new TransformGestureCommand("Change length of " + clips.size() + " clips",
                () -> { for (Clip c : clips) c.setDuration(seconds); shown.run(); },
                () -> { for (int i = 0; i < before.length; i++) clips.get(i).setDuration(before[i]); shown.run(); }));
    }

    private static float cutoutEdgeOf(Clip c, int i) { return i == 0 ? c.removeBackgroundFeather : i == 1 ? c.removeBackgroundShift : c.removeBackgroundSharpness; }

    private void populateMultiCutout() {
        ClipsEditSpecificAreaScreen sheet = clipsEditSpecificAreaScreen;
        List<Clip> targets = cutoutClips.all();
        sheet.cutoutRow.setVisibility(targets.isEmpty() ? View.GONE : View.VISIBLE);
        int on = 0;
        boolean any = false;
        for (Clip c : targets) {
            any |= c.removeBackground;
            if (c.removeBackground && !BackgroundRemover.isManual(c, properties)) on++;
        }
        sheet.cutoutShown = on == 0 ? 1 : on == targets.size() ? 2 : 0;
        sheet.cutoutSpinner.setSelection(sheet.cutoutShown);
        cutoutClips.forget();
        for (int i = 0; i < 3; i++) {
            final int at = i;
            sheet.cutoutEdgeRows[i].setVisibility(any ? View.VISIBLE : View.GONE);
            float v = any ? cutoutClips.number(c -> c.removeBackground ? (Float) cutoutEdgeOf(c, at) : null) : 0f;
            sheet.cutoutEdgeShown[i] = Float.isNaN(v) ? "-" : String.valueOf(Math.round(v));
            sheet.cutoutEdge[i].setText(sheet.cutoutEdgeShown[i]);
        }
    }

    /** Remove Background for all selected pictures and videos: on / off and the edge, one undo step. The cut-outs are made one after another. */
    private void applyMultiCutout() {
        ClipsEditSpecificAreaScreen sheet = clipsEditSpecificAreaScreen;
        final List<Clip> targets = cutoutClips.all();
        final int choice = sheet.cutoutSpinner.getSelectedItemPosition();
        final boolean switched = choice != sheet.cutoutShown && choice != 0, on = choice == 2;
        final float[] typed = {Float.NaN, Float.NaN, Float.NaN};
        final float[] min = {0f, -100f, 0f};
        boolean edge = false;
        for (int i = 0; i < 3; i++) {
            String text = sheet.cutoutEdge[i].getText().toString().trim();
            if (!text.equals(sheet.cutoutEdgeShown[i])) typed[i] = Math.max(min[i], Math.min(100f, ParserHelper.TryParse(text, Float.NaN)));
            edge |= !Float.isNaN(typed[i]);
        }
        if (!switched && !edge) return;
        final boolean edges = edge;
        asOneStep(() -> {
            for (Clip c : targets) {
                final java.io.File strokesFile = BackgroundRemover.strokesFile(c, properties);
                final byte[] strokes = readFileBytes(strokesFile);
                final boolean before = c.removeBackground, wasAuto = before && strokes == null, turn = switched && wasAuto != on;
                if (!turn && !(edges && before)) continue;
                final float f0 = c.removeBackgroundFeather, s0 = c.removeBackgroundShift, h0 = c.removeBackgroundSharpness;
                executeCommand(new CutoutEditCommand(c, "Remove Background", () -> {
                    if (turn) {
                        c.removeBackground = on;
                        writeFileBytes(strokesFile, null);   // the brush work is dropped, as for one clip
                    }
                    if (!Float.isNaN(typed[0])) c.removeBackgroundFeather = typed[0];
                    if (!Float.isNaN(typed[1])) c.removeBackgroundShift = typed[1];
                    if (!Float.isNaN(typed[2])) c.removeBackgroundSharpness = typed[2];
                }, () -> {
                    c.removeBackground = before;
                    if (turn) writeFileBytes(strokesFile, strokes);
                    c.removeBackgroundFeather = f0;
                    c.removeBackgroundShift = s0;
                    c.removeBackgroundSharpness = h0;
                }));
            }
        });
    }

    private int populateMultiToggle(android.widget.Spinner spinner, View row, boolean mute) {
        List<Clip> targets = new ArrayList<>();
        for (Clip c : selectedClips) {
            if (c == null) continue;
            if (!mute || c.type == ClipType.VIDEO || c.type == ClipType.AUDIO) targets.add(c);
        }
        row.setVisibility(targets.isEmpty() ? View.GONE : View.VISIBLE);
        int on = 0;
        for (Clip c : targets) if (mute ? c.isMute() : c.isLockedForTemplate()) on++;
        int state = targets.isEmpty() ? 1 : (on == 0 ? 1 : on == targets.size() ? 2 : 0);
        spinner.setSelection(state);
        return state;
    }

    /**
     * Writes the multi-clip sheet back: every property the user changed (its text differs from what the sheet showed) is set on all
     * the clips it applies to, a key at the playhead for the ones with keyframes. One undo step for all clips.
     */
    private void applyMultiProperties() {
        ClipsEditSpecificAreaScreen sheet = clipsEditSpecificAreaScreen;
        List<Clip> all = new ArrayList<>(selectedClips);
        if (all.size() < 2) return;
        Map<Clip, KeyframeSnapshot> before = new java.util.IdentityHashMap<>();
        for (Clip c : all) before.put(c, KeyframeSnapshot.of(c));
        final Map<Clip, Boolean> speedTouched = new java.util.IdentityHashMap<>();
        boolean changed = false;
        for (Map.Entry<VideoProperties.ValueType, android.widget.EditText> e : sheet.multiFields.entrySet()) {
            VideoProperties.ValueType type = e.getKey();
            String text = e.getValue().getText().toString().trim();
            if (text.equals(sheet.multiShown.get(type)) || text.isEmpty() || text.equals("-")) continue;
            float edited = clampSheetValue(type, ParserHelper.TryParse(text, Float.NaN));
            if (Float.isNaN(edited)) continue;
            // Uniform scale: the other axis moves by the same factor on each clip (unless its own box was edited too).
            VideoProperties.ValueType partner = null;
            if (sheet.isUniformScale() && (type == VideoProperties.ValueType.ScaleX || type == VideoProperties.ValueType.ScaleY)) {
                partner = type == VideoProperties.ValueType.ScaleX ? VideoProperties.ValueType.ScaleY : VideoProperties.ValueType.ScaleX;
                String partnerText = sheet.multiFields.get(partner).getText().toString().trim();
                if (!partnerText.equals(sheet.multiShown.get(partner)) && !partnerText.isEmpty() && !partnerText.equals("-")) partner = null;
            }
            for (Clip c : multiTargets(type)) {
                if (partner != null) {
                    float local0 = Math.min(Math.max(currentTime - c.startTime, 0f), c.duration);
                    boolean inside0 = currentTime >= c.startTime - 0.001f && currentTime <= c.startTime + c.duration + 0.001f;
                    float old = c.keyframes.getValueAtTime(c, currentTime, type), oldOther = c.keyframes.getValueAtTime(c, currentTime, partner);
                    float followed = clampSheetValue(partner, Math.abs(old) < 1e-4f ? edited : oldOther * (edited / old));
                    if (c.keyframes.isAnimated(partner)) {
                        if (inside0) c.keyframes.setKey(partner, local0, followed, c, settings.frameRate, KEYFRAME_DEFAULT_EASING);
                    } else {
                        c.videoProperties.setValue(followed, partner);
                    }
                }
                float local = Math.min(Math.max(currentTime - c.startTime, 0f), c.duration);
                boolean inside = currentTime >= c.startTime - 0.001f && currentTime <= c.startTime + c.duration + 0.001f;
                if (c.keyframes.isAnimated(type)) {
                    if (!inside) continue;
                    c.keyframes.setKey(type, local, edited, c, settings.frameRate, KEYFRAME_DEFAULT_EASING);
                } else {
                    c.videoProperties.setValue(edited, type);
                }
                if (type == VideoProperties.ValueType.Speed) speedTouched.put(c, true);
                changed = true;
            }
        }
        int mute = sheet.muteSpinner.getSelectedItemPosition(), lock = sheet.lockSpinner.getSelectedItemPosition();
        if (mute != sheet.muteShown && mute != 0) {
            for (Clip c : all) if (c.type == ClipType.VIDEO || c.type == ClipType.AUDIO) c.setMute(mute == 2);
            changed = true;
        }
        if (lock != sheet.lockShown && lock != 0) {
            for (Clip c : all) c.setLockedForTemplate(lock == 2);
            changed = true;
        }
        if (!changed) return;
        for (Clip c : speedTouched.keySet()) refitForSpeed(c);
        final Map<Clip, KeyframeSnapshot> after = new java.util.IdentityHashMap<>();
        for (Clip c : all) after.put(c, KeyframeSnapshot.of(c));
        executeCommand(new TransformGestureCommand("Change properties of " + all.size() + " clips",
                () -> { for (Clip c : all) { String sp = c.speedSignature(); after.get(c).restoreInto(c); refitIfSpeedMoved(c, sp); keyframesRestored(c); } },
                () -> { for (Clip c : all) { String sp = c.speedSignature(); before.get(c).restoreInto(c); refitIfSpeedMoved(c, sp); keyframesRestored(c); } }));
        for (Clip c : all) { syncKeyframeKnots(c); refreshClipWaveform(c); }
        regeneratingTimelineRenderer();
    }

    // ---- quick picture actions (Freeze frame, Mirror, Rotate 90) ----------------------------------------------------

    /** The clips the quick actions work on: the multi-selection, else the selected clip; pictures only (video, image). */
    private List<Clip> pictureTargets() {
        List<Clip> out = new ArrayList<>();
        if (selectedClips != null && selectedClips.size() > 1) {
            for (Clip c : selectedClips) if (c != null && (c.type == ClipType.VIDEO || c.type == ClipType.IMAGE)) out.add(c);
        } else if (selectedClip != null && (selectedClip.type == ClipType.VIDEO || selectedClip.type == ClipType.IMAGE)) {
            out.add(selectedClip);
        }
        return out;
    }

    /** One undo step over the properties and keyframes of {@code clips}. */
    private void editPictures(String name, List<Clip> clips, java.util.function.Consumer<Clip> edit) {
        if (clips.isEmpty()) {
            new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();
            return;
        }
        final Map<Clip, KeyframeSnapshot> before = new java.util.IdentityHashMap<>();
        for (Clip c : clips) before.put(c, KeyframeSnapshot.of(c));
        for (Clip c : clips) edit.accept(c);
        final Map<Clip, KeyframeSnapshot> after = new java.util.IdentityHashMap<>();
        boolean changed = false;
        for (Clip c : clips) {
            after.put(c, KeyframeSnapshot.of(c));
            if (!before.get(c).sameAs(after.get(c))) changed = true;
        }
        if (!changed) return;
        executeCommand(new TransformGestureCommand(name,
                () -> { for (Clip c : clips) { after.get(c).restoreInto(c); keyframesRestored(c); } },
                () -> { for (Clip c : clips) { before.get(c).restoreInto(c); keyframesRestored(c); } }));
        autoSave.edited();
    }

    private void showMirrorChoice() {
        final List<Clip> clips = pictureTargets();
        if (clips.isEmpty()) {
            new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setItems(new CharSequence[]{getString(R.string.quick_mirror_h), getString(R.string.quick_mirror_v)}, (d, which) -> {
                    final boolean horizontal = which == 0;
                    final boolean target = !(horizontal ? clips.get(0).videoProperties.flipH : clips.get(0).videoProperties.flipV);
                    editPictures(getString(horizontal ? R.string.quick_mirror_h : R.string.quick_mirror_v), clips, c -> {
                        if (horizontal) c.videoProperties.flipH = target; else c.videoProperties.flipV = target;
                    });
                })
                .show();
    }

    /** Turns the picture a quarter turn clockwise (keyframes of the rotation turn with it). */
    private void rotateSelection90() {
        editPictures("Rotate 90", pictureTargets(), c -> {
            VideoProperties.ValueType rot = VideoProperties.ValueType.Rot;
            c.videoProperties.setValue(c.videoProperties.getValue(rot) + 90f, rot);
            for (Keyframe k : c.keyframes.keyframes) {
                if (k.animates(rot) && k.value != null) k.value.setValue(k.value.getValue(rot) + 90f, rot);
            }
        });
    }

    /** Freeze frame: holds the picture at the playhead for 3 s (the clip is cut there and the track ripples). */
    private void freezeFrameAtPlayhead() {
        Clip clip = selectedClip;
        if (!FreezeFrameCommand.canFreeze(clip, currentTime)) {
            new AlertDialog.Builder(this).setTitle(R.string.error).setMessage(R.string.you_need_to_pick_a_clip_first).show();
            return;
        }
        executeCommand(new FreezeFrameCommand(this, clip, currentTime, FreezeFrameCommand.DEFAULT_HOLD));
        scheduleGroupMarkRefresh();
        autoSave.edited();
    }

    /**
     * Internal crop / zoom / pan of one clip, in a window of its own with keyframes (see ClipCropWindow): its own picture is magnified
     * inside its frame (not the media file). Cancel puts everything back; OK is one undo step.
     */
    private void showCropDialog(final Clip clip) {
        if (clip == null || (clip.type != ClipType.VIDEO && clip.type != ClipType.IMAGE)) return;
        final KeyframeSnapshot before = KeyframeSnapshot.of(clip);
        new ClipCropWindow(this, clip, properties.getProjectPath(), currentTime, new ClipCropWindow.Host() {
            @Override public void changed() { if (timelineRenderer != null) timelineRenderer.renderNow(currentTime); }
            @Override public void closed(boolean ok) {
                if (ok) {
                    commitKeyframeEdit("Crop / Zoom / Pan", clip, before);
                    autoSave.edited();
                } else {
                    before.restoreInto(clip);
                    keyframesRestored(clip);
                }
            }
            @Override public boolean snaps() { return settings.isSnapGuides(); }
            @Override public int frameRate() { return settings.frameRate; }
            @Override public EasingType easing() { return KEYFRAME_DEFAULT_EASING; }
        }).show();
    }

    /**
     * Motion tracking: the clip (text, picture or video) follows an object in a video clip it overlaps, in a window of its own (see
     * MotionTrackWindow). Cancel puts everything back; OK is one undo step.
     */
    private void showMotionTracking(final Clip clip) {
        if (!MotionTrackApply.canFollow(clip)) {
            new AlertDialog.Builder(this).setTitle(R.string.motion_tracking).setMessage(R.string.tracking_pick_clip).show();
            return;
        }
        List<Clip> targets = MotionTrackApply.targets(timeline, clip);
        if (targets.isEmpty()) {
            new AlertDialog.Builder(this).setTitle(R.string.motion_tracking).setMessage(R.string.tracking_no_target).show();
            return;
        }
        final KeyframeSnapshot before = KeyframeSnapshot.of(clip);
        new MotionTrackWindow(this, clip, targets, MotionTrackApply.trackedTarget(timeline, clip), trackingStage(),
                properties.getProjectPath(), currentTime, new MotionTrackWindow.Host() {
            @Override public void changed() { if (timelineRenderer != null) timelineRenderer.renderNow(currentTime); }
            @Override public void closed(boolean ok) {
                if (ok) {
                    commitKeyframeEdit("Motion tracking: " + clip.getClipName(), clip, before);
                    autoSave.edited();
                } else {
                    before.restoreInto(clip);
                    keyframesRestored(clip);
                }
            }
        }).show();
    }

    private MotionTrackApply.Stage trackingStage() {
        return new MotionTrackApply.Stage(settings.videoWidth, settings.videoHeight, settings.isStretchToFull(), settings.frameRate);
    }

    /**
     * A clip that follows an object was moved / resized on the canvas: that is its new place relative to the object for the whole
     * track, not one odd keyframe in the middle of it. The clip is as it was before the gesture. False = it doesn't follow anything here.
     */
    private boolean moveTrackedClip(Clip clip, VideoProperties from, VideoProperties to) {
        if (clip.motionTracking == null || !clip.motionTracking.isApplied()) return false;
        Clip target = MotionTrackApply.trackedTarget(timeline, clip);
        if (target == null) return false;
        KeyframeSnapshot before = KeyframeSnapshot.of(clip);
        MotionTrackApply.adjust(clip, target, trackingStage(), clip.type == ClipType.TEXT ? com.vanvatcorporation.doubleclips.TextRasterizer.measure(clip) : null,
                currentTime, to.valuePosX - from.valuePosX, to.valuePosY - from.valuePosY,
                from.valueScaleX == 0f ? 1 : to.valueScaleX / from.valueScaleX, from.valueScaleY == 0f ? 1 : to.valueScaleY / from.valueScaleY);
        commitKeyframeEdit("Transform: " + clip.getClipName(), clip, before);
        return true;
    }

    // ---- In / Out animation strength (0 ... 2x, with a keyframe diamond) ----------------------------------------

    private AnimationPicker animPickerFor(boolean in) {
        if (selectedClip != null && selectedClip.type == ClipType.TEXT) {
            return in ? textEditSpecificAreaScreen.inAnimationPicker : textEditSpecificAreaScreen.outAnimationPicker;
        }
        return in ? clipEditSpecificAreaScreen.inAnimationPicker : clipEditSpecificAreaScreen.outAnimationPicker;
    }

    private AnimationClip animSlot(Clip clip, boolean in) {
        if (in) {
            if (clip.inAnimation == null) clip.inAnimation = new AnimationClip("none", 0.5f);
            return clip.inAnimation;
        }
        if (clip.outAnimation == null) clip.outAnimation = new AnimationClip("none", 0.5f);
        return clip.outAnimation;
    }

    /** The slider moved: not animated it is the animation's plain strength, animated it is the key at the playhead. */
    private void onAnimStrengthEdited(boolean in) {
        Clip clip = selectedClip;
        if (clip == null) return;
        float value = AnimStrength.clamp(animPickerFor(in).getStrength());
        VideoProperties.ValueType type = AnimStrength.typeOf(in);
        if (AnimStrength.isKeyed(clip, in)) {
            if (!sheetPlayheadInsideClip()) return;
            clip.keyframes.setKey(type, sheetLocalTime(), value, clip, settings.frameRate, KEYFRAME_DEFAULT_EASING);
        } else {
            animSlot(clip, in).strength = value;
        }
        refreshAnimStrengthKey(in);
        if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
    }

    private void onAnimStrengthDiamond(boolean in) {
        Clip clip = selectedClip;
        if (clip == null || !sheetPlayheadInsideClip()) return;
        VideoProperties.ValueType type = AnimStrength.typeOf(in);
        AnimationClip slot = animSlot(clip, in);
        float local = sheetLocalTime();
        if (clip.keyframes.keyframeIndex(local, type) >= 0) {
            Float removed = clip.keyframes.removeKey(type, local);
            // No longer animated: the strength stays where it was.
            if (removed != null && !clip.keyframes.isAnimated(type)) slot.strength = AnimStrength.clamp(removed);
        } else {
            clip.keyframes.setKey(type, local, AnimStrength.at(clip, in, currentTime), clip, settings.frameRate, KEYFRAME_DEFAULT_EASING);
        }
        syncKeyframeKnots(clip);
        animPickerFor(in).setStrengthValue(AnimStrength.at(clip, in, currentTime));
        refreshAnimStrengthKey(in);
        if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
    }

    private void refreshAnimStrengthKey(boolean in) {
        Clip clip = selectedClip;
        if (clip == null) return;
        VideoProperties.ValueType type = AnimStrength.typeOf(in);
        ClipEditSpecificAreaScreen.KeyMode mode = !clip.keyframes.isAnimated(type) ? ClipEditSpecificAreaScreen.KeyMode.OFF
                : (clip.keyframes.keyframeIndex(sheetLocalTime(), type) >= 0 ? ClipEditSpecificAreaScreen.KeyMode.ON_KEY
                : ClipEditSpecificAreaScreen.KeyMode.ANIMATED);
        animPickerFor(in).setStrengthKeyMode(mode, sheetPlayheadInsideClip());
    }

    /** Shows the strengths at the playhead (called when the sheet opens and when the playhead moves with it open). */
    private void populateAnimStrength() {
        Clip clip = selectedClip;
        if (clip == null) return;
        for (boolean in : new boolean[]{true, false}) {
            animPickerFor(in).setStrengthValue(AnimStrength.at(clip, in, currentTime));
            refreshAnimStrengthKey(in);
        }
    }

    private boolean sheetShows(Clip clip) {
        return clip != null && clip == selectedClip && !isClipSelectMultiple && sheetBefore != null
                && clipEditSpecificAreaScreen != null && clipEditSpecificAreaScreen.getVisibility() == View.VISIBLE;
    }

    /** A drag on the preview starts while the clip's sheet is open: what the sheet changed so far becomes its own undo step. */
    void sheetBeforeGesture(Clip clip) {
        if (!sheetShows(clip)) return;
        applySheetProperties();
        commitKeyframeEdit("Edit clip", clip, sheetBefore);
        sheetBefore = KeyframeSnapshot.of(clip);
    }

    /** The drag (or its undo) changed the clip: the open sheet shows the new values, or it would write its old ones back. */
    void sheetAfterGesture(Clip clip) {
        if (!sheetShows(clip)) return;
        sheetBefore = KeyframeSnapshot.of(clip);
        rebuildSheetKeyframeList();
        populateSheetProperties();
    }

    /** Properties back to their defaults, as one undo step: at the playhead the ones that are animated, else for the whole clip. */
    private void onResetProperties(List<VideoProperties.ValueType> types) {
        Clip clip = selectedClip;
        if (clip == null) return;
        sheetBeforeGesture(clip);   // what was typed comes first
        KeyframeSnapshot before = KeyframeSnapshot.of(clip);
        resetProperties(clip, types);
        commitKeyframeEdit("Reset: " + clip.getClipName(), clip, before);
        sheetBefore = KeyframeSnapshot.of(clip);
        rebuildSheetKeyframeList();
        populateSheetProperties();
        syncKeyframeKnots(clip);
        refreshClipWaveform(clip);
        if (timelineRenderer != null) { timelineRenderer.renderNow(currentTime); timelineRenderer.refreshGizmo(); }
    }

    /** An animated property gets a key with its default at the playhead (nothing outside the clip: there is no place for a key). */
    private void resetProperties(Clip clip, List<VideoProperties.ValueType> types) {
        for (VideoProperties.ValueType type : types) {
            float value = VideoProperties.defaultOf(type);
            if (!clip.keyframes.isAnimated(type)) clip.videoProperties.setValue(value, type);
            else if (playheadInside(clip)) clip.keyframes.setKey(type, Math.min(Math.max(currentTime - clip.startTime, 0f), clip.duration), value, clip, settings.frameRate, KEYFRAME_DEFAULT_EASING);
        }
    }

    /** The same for several clips: each clip only gets what it has (sound has no picture properties). */
    private void onMultiReset(List<VideoProperties.ValueType> types) {
        applyMultiProperties();
        final Map<Clip, List<VideoProperties.ValueType>> work = new java.util.LinkedHashMap<>();
        for (VideoProperties.ValueType type : types) for (Clip c : multiTargets(type)) work.computeIfAbsent(c, k -> new ArrayList<>()).add(type);
        asOneStep(() -> {
            for (Map.Entry<Clip, List<VideoProperties.ValueType>> e : work.entrySet()) {
                KeyframeSnapshot before = KeyframeSnapshot.of(e.getKey());
                resetProperties(e.getKey(), e.getValue());
                commitKeyframeEdit("Reset: " + e.getKey().getClipName(), e.getKey(), before);
            }
        });
        populateMultiProperties();
        for (Clip c : work.keySet()) refreshClipWaveform(c);
        if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
    }

    /** A slider or box of the sheet moved, scaled, turned or bent the clip: the preview follows (still one undo step when the sheet closes). */
    private void onSheetPlacementEdited() {
        if (!sheetShows(selectedClip) || !applySheetProperties()) return;
        refreshSheetDiamonds();
        if (timelineRenderer != null) { timelineRenderer.renderNow(currentTime); timelineRenderer.refreshGizmo(); }
    }

    /** Fills the sheet's properties, their diamonds and the easing from the clip at the playhead. */
    private void populateSheetProperties() {
        Clip clip = selectedClip;
        if (clip == null) return;
        ClipEditSpecificAreaScreen sheet = clipEditSpecificAreaScreen;
        float local = sheetLocalTime();
        populateAnimStrength();
        for (VideoProperties.ValueType type : VideoProperties.ValueType.SHEET) {
            float value = clip.keyframes.getValueAtTime(clip, currentTime, type);
            switch (type) {
                case PosX: sheet.positionXField.setText(String.valueOf(value)); break;
                case PosY: sheet.positionYField.setText(String.valueOf(value)); break;
                case Rot: sheet.rotationField.setText(String.valueOf(value)); break;
                case ScaleX: sheet.scaleXField.setText(String.valueOf(value)); break;
                case ScaleY: sheet.scaleYField.setText(String.valueOf(value)); break;
                case PivotX: sheet.pivotXField.setText(multiText(value)); break;
                case PivotY: sheet.pivotYField.setText(multiText(value)); break;
                case PerspX0: case PerspY0: case PerspX1: case PerspY1: case PerspX2: case PerspY2: case PerspX3: case PerspY3:
                    sheet.perspectiveFields[type.ordinal() - VideoProperties.ValueType.PerspX0.ordinal()].setText(multiText(value)); break;   // two decimals: the handles give long ones
                case Hue: sheet.hueField.setText(String.valueOf(value)); break;
                case Volume: sheet.volumeField.setText(String.valueOf(value)); break;
                case Opacity: sheet.opacitySeekbar.setProgress(value); break;
                case Speed: sheet.speedSeekbar.setProgress(value); break;
                case Saturation: sheet.saturationSeekbar.setProgress(value); break;
                case Brightness: sheet.brightnessSeekbar.setProgress(value); break;
                case Temperature: sheet.temperatureSeekbar.setProgress(value); break;
                default: break;
            }
        }
        if (sheet.modeController != null) sheet.modeController.sync();
        refreshSheetDiamonds();
        Keyframe here = clip.keyframes.keyframeAtLocal(local);
        if (here != null) sheet.easingPicker.setEasing(here.easing);
    }

    /** The diamonds of the open sheet at the playhead: one per property and one per section. */
    private void refreshSheetDiamonds() {
        Clip clip = selectedClip;
        if (clip == null) return;
        ClipEditSpecificAreaScreen sheet = clipEditSpecificAreaScreen;
        float local = sheetLocalTime();
        boolean inside = sheetPlayheadInsideClip();
        for (VideoProperties.ValueType type : VideoProperties.ValueType.SHEET) {
            sheet.setKeyMode(type, !clip.keyframes.isAnimated(type) ? ClipEditSpecificAreaScreen.KeyMode.OFF
                    : (clip.keyframes.keyframeIndex(local, type) >= 0 ? ClipEditSpecificAreaScreen.KeyMode.ON_KEY
                    : ClipEditSpecificAreaScreen.KeyMode.ANIMATED), inside);
        }
        for (int section = 0; section < 3; section++) {
            boolean any = false, all = true;
            for (VideoProperties.ValueType t : sectionTypes(section)) {
                if (clip.keyframes.isAnimated(t)) any = true;
                if (clip.keyframes.keyframeIndex(local, t) < 0) all = false;
            }
            sheet.setSectionKeyMode(section, all ? ClipEditSpecificAreaScreen.KeyMode.ON_KEY
                    : any ? ClipEditSpecificAreaScreen.KeyMode.ANIMATED : ClipEditSpecificAreaScreen.KeyMode.OFF, inside);
        }
    }

    // ---- effect strength keyframes (K2) ---------------------------------------------------

    /** An effect clip's static strength (effect.params["intensity"], 1 when absent). */
    private static float effectStaticStrength(Clip clip) {
        Object v = clip.effect == null || clip.effect.params == null ? null : clip.effect.params.get("intensity");
        return v instanceof Number ? ((Number) v).floatValue() : 1f;
    }

    private static void setEffectStaticStrength(Clip clip, float value) {
        if (clip.effect == null) return;
        if (clip.effect.params == null) clip.effect.params = new java.util.HashMap<>();
        clip.effect.params.put("intensity", (double) value);
    }

    /** The strength at a global time: keyframed when some keyframe holds it, else the static one. */
    private static float effectStrengthAt(Clip clip, float time) {
        return clip.keyframes.isAnimated(VideoProperties.ValueType.Strength)
                ? clip.keyframes.getValueAtTime(clip, time, VideoProperties.ValueType.Strength)
                : effectStaticStrength(clip);
    }

    /**
     * Writes the strength the effect panel shows: into the keyframe at the playhead when the strength is animated (a key
     * is added there when none is), else into the static strength. Picking a new style resets the strength to its own
     * default and writes that statically (its keyframes stay, like iOS). Does nothing for a style this build doesn't know.
     */
    private void applyEffectStrength() {
        Clip clip = selectedClip;
        if (clip == null || clip.effect == null || EffectStyleLoader.get(effectEditSpecificAreaScreen.getStyleId()) == null) return;
        float edited = effectEditSpecificAreaScreen.getStrength();
        if (effectEditSpecificAreaScreen.isStyleChanged()) {
            setEffectStaticStrength(clip, edited);
            effectEditSpecificAreaScreen.clearStyleChanged();
            return;
        }
        if (Math.abs(edited - effectStrengthAt(clip, currentTime)) <= KeyframeChannels.SAME_VALUE_TOLERANCE * 0.2f) return;
        if (clip.keyframes.isAnimated(VideoProperties.ValueType.Strength)) {
            if (!sheetPlayheadInsideClip()) return; // a keyframe can't be placed outside the clip
            clip.keyframes.setKey(VideoProperties.ValueType.Strength, sheetLocalTime(), edited, clip, settings.frameRate, KEYFRAME_DEFAULT_EASING);
            syncKeyframeKnots(clip);
        } else {
            setEffectStaticStrength(clip, edited);
        }
    }

    /** Shows the strength diamond's state at the playhead (hollow / half / filled). */
    private void refreshEffectStrengthKey() {
        Clip clip = selectedClip;
        if (clip == null) return;
        VideoProperties.ValueType type = VideoProperties.ValueType.Strength;
        ClipEditSpecificAreaScreen.KeyMode mode = !clip.keyframes.isAnimated(type) ? ClipEditSpecificAreaScreen.KeyMode.OFF
                : (clip.keyframes.keyframeIndex(sheetLocalTime(), type) >= 0 ? ClipEditSpecificAreaScreen.KeyMode.ON_KEY
                : ClipEditSpecificAreaScreen.KeyMode.ANIMATED);
        effectEditSpecificAreaScreen.setStrengthKeyMode(mode, sheetPlayheadInsideClip());
    }

    /** The strength diamond: animate the strength from here on, or take the keyframe at the playhead off. */
    private void onEffectStrengthDiamond() {
        Clip clip = selectedClip;
        if (clip == null || clip.effect == null || !sheetPlayheadInsideClip()
                || EffectStyleLoader.get(effectEditSpecificAreaScreen.getStyleId()) == null) return;
        VideoProperties.ValueType type = VideoProperties.ValueType.Strength;
        applyEffectStrength(); // a slider move that wasn't applied yet comes first
        float local = sheetLocalTime();
        if (clip.keyframes.keyframeIndex(local, type) >= 0) {
            Float removed = clip.keyframes.removeKey(type, local);
            // No longer animated: the strength stays where it was.
            if (removed != null && !clip.keyframes.isAnimated(type)) setEffectStaticStrength(clip, removed);
        } else {
            clip.keyframes.setKey(type, local, effectStrengthAt(clip, currentTime), clip, settings.frameRate, KEYFRAME_DEFAULT_EASING);
        }
        syncKeyframeKnots(clip);
        effectEditSpecificAreaScreen.setStrengthValue(effectStrengthAt(clip, currentTime));
        refreshEffectStrengthKey();
        if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
    }

    // ---- a clip's own effect (Clip.clipEffect): strength and keyframes, like an effect clip's ---------

    /** The picker of the screen that edits this clip (text has its own screen, the rest share the clip screen). */
    private ClipEffectPicker clipEffectPickerFor(Clip clip) {
        return clip.type == ClipType.TEXT ? textEditSpecificAreaScreen.clipEffectPicker : clipEditSpecificAreaScreen.clipEffectPicker;
    }

    private static float clipFxStaticStrength(Clip clip) {
        Object v = clip.clipEffect == null || clip.clipEffect.params == null ? null : clip.clipEffect.params.get("intensity");
        return v instanceof Number ? ((Number) v).floatValue() : 1f;
    }

    private static void setClipFxStaticStrength(Clip clip, float value) {
        if (clip.clipEffect == null) return;
        if (clip.clipEffect.params == null) clip.clipEffect.params = new java.util.HashMap<>();
        clip.clipEffect.params.put("intensity", (double) value);
    }

    /** The strength at a global time: keyframed when some keyframe holds it, else the static one. */
    private static float clipFxStrengthAt(Clip clip, float time) {
        return clip.keyframes.isAnimated(VideoProperties.ValueType.Strength)
                ? clip.keyframes.getValueAtTime(clip, time, VideoProperties.ValueType.Strength)
                : clipFxStaticStrength(clip);
    }

    /**
     * The user picked a style (or "None") in a clip's Effect section: write it into the clip right away, so the preview and the
     * strength keyframes work at once. A new style starts at its own default strength, written statically (keyframes stay, like
     * an effect clip). "None" takes the effect and its strength keyframes off.
     */
    private void onClipEffectStyleChanged() {
        Clip clip = selectedClip;
        if (clip == null) return;
        ClipEffectPicker picker = clipEffectPickerFor(clip);
        String style = picker.getStyleId();
        if (style.isEmpty()) {
            clip.clipEffect = null;
            for (Keyframe k : new ArrayList<>(clip.keyframes.keyframes)) {
                k.animate(VideoProperties.ValueType.Strength, false);
                if (KeyframeChannels.holdsNothing(k.channels)) clip.keyframes.keyframes.remove(k);
            }
            picker.clearStyleChanged();
        } else {
            if (clip.clipEffect == null) clip.clipEffect = new EffectTemplate(style, 0, 0);
            clip.clipEffect.style = style;
            picker.applyTimingTo(clip); // the window the section shows (the whole clip until it was changed)
            setClipFxStaticStrength(clip, picker.getStrength());
            picker.clearStyleChanged();
        }
        syncKeyframeKnots(clip);
        refreshClipEffectStrengthKey();
        if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
    }

    /**
     * Writes the strength the Effect section shows: into the keyframe at the playhead when the strength is animated (a key is
     * added there when none is), else into the static strength.
     */
    private void applyClipEffectStrength() {
        Clip clip = selectedClip;
        if (clip == null || clip.clipEffect == null) return;
        ClipEffectPicker picker = clipEffectPickerFor(clip);
        if (EffectStyleLoader.get(EffectStyleLoader.canonical(picker.getStyleId())) == null) return; // unknown style: keeps its strength
        float edited = picker.getStrength();
        if (Math.abs(edited - clipFxStrengthAt(clip, currentTime)) <= KeyframeChannels.SAME_VALUE_TOLERANCE * 0.2f) return;
        if (clip.keyframes.isAnimated(VideoProperties.ValueType.Strength)) {
            if (!sheetPlayheadInsideClip()) return; // a keyframe can't be placed outside the clip
            clip.keyframes.setKey(VideoProperties.ValueType.Strength, sheetLocalTime(), edited, clip, settings.frameRate, KEYFRAME_DEFAULT_EASING);
            syncKeyframeKnots(clip);
        } else {
            setClipFxStaticStrength(clip, edited);
        }
    }

    /** Shows the strength diamond's state at the playhead (hollow / half / filled). */
    private void refreshClipEffectStrengthKey() {
        Clip clip = selectedClip;
        if (clip == null || clip.type == ClipType.AUDIO || clip.type == ClipType.EFFECT) return;
        VideoProperties.ValueType type = VideoProperties.ValueType.Strength;
        ClipEditSpecificAreaScreen.KeyMode mode = !clip.keyframes.isAnimated(type) ? ClipEditSpecificAreaScreen.KeyMode.OFF
                : (clip.keyframes.keyframeIndex(sheetLocalTime(), type) >= 0 ? ClipEditSpecificAreaScreen.KeyMode.ON_KEY
                : ClipEditSpecificAreaScreen.KeyMode.ANIMATED);
        clipEffectPickerFor(clip).setStrengthKeyMode(mode, sheetPlayheadInsideClip());
    }

    /** The strength diamond: animate the strength from here on, or take the keyframe at the playhead off. */
    private void onClipEffectStrengthDiamond() {
        Clip clip = selectedClip;
        if (clip == null || clip.clipEffect == null || !sheetPlayheadInsideClip()) return;
        ClipEffectPicker picker = clipEffectPickerFor(clip);
        if (EffectStyleLoader.get(EffectStyleLoader.canonical(picker.getStyleId())) == null) return;
        VideoProperties.ValueType type = VideoProperties.ValueType.Strength;
        applyClipEffectStrength(); // a slider move that wasn't applied yet comes first
        float local = sheetLocalTime();
        if (clip.keyframes.keyframeIndex(local, type) >= 0) {
            Float removed = clip.keyframes.removeKey(type, local);
            // No longer animated: the strength stays where it was.
            if (removed != null && !clip.keyframes.isAnimated(type)) setClipFxStaticStrength(clip, removed);
        } else {
            clip.keyframes.setKey(type, local, clipFxStrengthAt(clip, currentTime), clip, settings.frameRate, KEYFRAME_DEFAULT_EASING);
        }
        syncKeyframeKnots(clip);
        picker.setStrengthValue(clipFxStrengthAt(clip, currentTime));
        refreshClipEffectStrengthKey();
        if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
    }

    /** A diamond beside a property was tapped: turn its animation on at the playhead, or take its keyframe there off. */
    private void onSheetKeyDiamond(VideoProperties.ValueType type) {
        Clip clip = selectedClip;
        if (clip == null || !sheetPlayheadInsideClip()) return;
        applySheetProperties(); // anything typed but not applied yet comes first, or toggling would lose it
        final String speedBefore = clip.speedSignature();
        float local = sheetLocalTime();
        if (clip.keyframes.keyframeIndex(local, type) >= 0) {
            Float removed = clip.keyframes.removeKey(type, local);
            // No longer animated: the property stays where it was.
            if (removed != null && !clip.keyframes.isAnimated(type)) clip.videoProperties.setValue(removed, type);
        } else {
            float value = clip.keyframes.getValueAtTime(clip, currentTime, type);
            // X / Y pairs (position, scale, pivot) are keyed together while neither of them has any keyframe yet.
            VideoProperties.ValueType partner = linkedPartner(type);
            float partnerValue = partner == null ? 0f : clip.keyframes.getValueAtTime(clip, currentTime, partner);
            boolean keyPartner = partner != null && !clip.keyframes.isAnimated(partner);
            clip.keyframes.setKey(type, local, value, clip, settings.frameRate, KEYFRAME_DEFAULT_EASING);
            if (keyPartner) clip.keyframes.setKey(partner, local, partnerValue, clip, settings.frameRate, KEYFRAME_DEFAULT_EASING);
        }
        // A speed key turned on / off: removing one changes the curve, and so what the clip plays.
        if (type == VideoProperties.ValueType.Speed) refitIfSpeedMoved(clip, speedBefore);
        syncKeyframeKnots(clip);
        rebuildSheetKeyframeList();
        populateSheetProperties();
        if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
    }

    /** The other half of a linked X / Y pair, or null (same pairs on every platform). */
    private static VideoProperties.ValueType linkedPartner(VideoProperties.ValueType type) {
        switch (type) {
            case PosX: return VideoProperties.ValueType.PosY;
            case PosY: return VideoProperties.ValueType.PosX;
            case ScaleX: return VideoProperties.ValueType.ScaleY;
            case ScaleY: return VideoProperties.ValueType.ScaleX;
            case PivotX: return VideoProperties.ValueType.PivotY;
            case PivotY: return VideoProperties.ValueType.PivotX;
            case PerspX0: return VideoProperties.ValueType.PerspY0;
            case PerspY0: return VideoProperties.ValueType.PerspX0;
            case PerspX1: return VideoProperties.ValueType.PerspY1;
            case PerspY1: return VideoProperties.ValueType.PerspX1;
            case PerspX2: return VideoProperties.ValueType.PerspY2;
            case PerspY2: return VideoProperties.ValueType.PerspX2;
            case PerspX3: return VideoProperties.ValueType.PerspY3;
            case PerspY3: return VideoProperties.ValueType.PerspX3;
            default: return null;
        }
    }

    private static List<VideoProperties.ValueType> sectionTypes(int section) {
        if (section == ClipEditSpecificAreaScreen.SECTION_PERSPECTIVE) return java.util.Arrays.asList(VideoProperties.ValueType.PERSPECTIVE);
        return section == ClipEditSpecificAreaScreen.SECTION_TRANSFORM
                ? ClipEditSpecificAreaScreen.TRANSFORM_TYPES : ClipEditSpecificAreaScreen.COLOR_TYPES;
    }

    /** The diamond beside a section title: every property of the section keyed at the playhead, or those keys taken off. */
    private void onSheetSectionDiamond(int section) {
        Clip clip = selectedClip;
        if (clip == null || !sheetPlayheadInsideClip()) return;
        applySheetProperties();
        final String speedBefore = clip.speedSignature();
        float local = sheetLocalTime();
        List<VideoProperties.ValueType> types = sectionTypes(section);
        boolean all = true;
        for (VideoProperties.ValueType t : types) if (clip.keyframes.keyframeIndex(local, t) < 0) all = false;
        if (all) {
            for (VideoProperties.ValueType t : types) {
                Float removed = clip.keyframes.removeKey(t, local);
                if (removed != null && !clip.keyframes.isAnimated(t)) clip.videoProperties.setValue(removed, t);
            }
        } else {
            List<Float> values = new ArrayList<>();
            for (VideoProperties.ValueType t : types) values.add(clip.keyframes.getValueAtTime(clip, currentTime, t));
            for (int i = 0; i < types.size(); i++) {
                if (clip.keyframes.keyframeIndex(local, types.get(i)) < 0)
                    clip.keyframes.setKey(types.get(i), local, values.get(i), clip, settings.frameRate, KEYFRAME_DEFAULT_EASING);
            }
        }
        if (section == ClipEditSpecificAreaScreen.SECTION_COLOR) refitIfSpeedMoved(clip, speedBefore);
        syncKeyframeKnots(clip);
        rebuildSheetKeyframeList();
        populateSheetProperties();
        if (timelineRenderer != null) timelineRenderer.renderNow(currentTime);
    }

    /** The sheet's list of the clip's keyframes: time, which properties each holds; tap = go there, long press = delete. */
    private void rebuildSheetKeyframeList() {
        Clip clip = selectedClip;
        if (clip == null) return;
        clipEditSpecificAreaScreen.keyframeScrollFrame.removeAllViews();
        for (Keyframe keyframe : new ArrayList<>(clip.keyframes.keyframes)) {
            clipEditSpecificAreaScreen.createKeyframeElement(clip, keyframe, () -> {
                applySheetProperties();
                snapPlayheadTo(keyframe.getGlobalTime(clip));
                populateSheetProperties();
            }, () -> deleteKeyframeFromSheet(clip, keyframe));
        }
    }

    /** Deletes a whole keyframe. A property that loses its last keyframe stays at the value that keyframe gave it. */
    private void deleteKeyframeFromSheet(Clip clip, Keyframe keyframe) {
        KeyframeSnapshot before = KeyframeSnapshot.of(clip);
        List<VideoProperties.ValueType> held = new ArrayList<>();
        for (VideoProperties.ValueType type : VideoProperties.ValueType.CHANNELS) {
            if (keyframe.animates(type)) held.add(type);
        }
        removeKeyframe(clip, keyframe);
        for (VideoProperties.ValueType type : held) {
            if (!clip.keyframes.isAnimated(type)) clip.videoProperties.setValue(keyframe.value.getValue(type), type);
        }
        commitKeyframeEdit("Remove keyframe: " + clip.getClipName(), clip, before);
        rebuildSheetKeyframeList();
        populateSheetProperties();
    }

    public void addKeyframe(Clip clip, Keyframe keyframe)
    {
        // Clamp keyframe in local time.
        if(!keyframe.isWithinClip(clip)) return;
        // Prevent duplication
        if(keyframe.isKeyframeExist(clip)) return;
        addKeyframeUi(clip, keyframe);

        clip.keyframes.keyframes.add(keyframe);

        clip.keyframes.sortKeyframe();
        clip.keyframes.reassignKeyframes(settings.frameRate);
    }
    public void addKeyframeUi(Clip clip, Keyframe keyframe)
    {
        if (ClipCurve.drawnAsCurvePoint(clip, keyframe)) return;   // it is a point on a curve drawn on the clip
        View knotView = new View(this);
        knotView.setBackgroundColor(Color.WHITE);
        knotView.setRotation(45f);
        knotView.setVisibility(this.selectedClip == clip ? View.VISIBLE : View.GONE);

        knotView.setTag(R.id.keyframe_knot_tag, keyframe);
        knotView.setTag(R.id.clip_knot_tag, clip);
        styleKeyframeKnot(knotView, keyframeAtPlayhead(clip, keyframe));
        
        int width = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 10, getResources().getDisplayMetrics());
        int height = width;

        knotView.setPivotX((float) width /2);
        knotView.setPivotY((float) height /2);

        RelativeLayout.LayoutParams params = new RelativeLayout.LayoutParams(width, height);
        params.topMargin = (clip.viewRef.getHeight() / 2) - (height / 2);
        knotView.setX((keyframe.getLocalTime() * pixelsPerSecond) - (width / 2f) + 2); // TODO: Temporary 4 px padding compensation

        clip.viewRef.addView(knotView, params);

        handleKeyframeInteraction(knotView);
    }


    public void removeKeyframe(Clip clip, Keyframe keyframe)
    {
        removeKeyframeUi(clip, keyframe);

        clip.keyframes.keyframes.remove(keyframe);
    }
    public void removeKeyframeUi(Clip clip, Keyframe keyframe)
    {
        for (int i = 0; i < clip.viewRef.getChildCount(); i++) {
            View knotView = clip.viewRef.getChildAt(i);
            if(knotView.getTag(R.id.keyframe_knot_tag) instanceof Keyframe && knotView.getTag(R.id.keyframe_knot_tag) == keyframe)
            {
                clip.viewRef.removeViewAt(i);
                break;
            }
        }
    }

    public void clearKeyframe(Clip clip)
    {
        clearKeyframeUi(clip);

        clip.keyframes.keyframes.clear();
        clip.motionTracking = null;   // what it followed with is gone
    }
    public void clearKeyframeUi(Clip clip)
    {
        // Backwards: removing a child shifts the ones after it, so a forward loop skipped every other knot.
        for (int i = clip.viewRef.getChildCount() - 1; i >= 0; i--) {
            View knotView = clip.viewRef.getChildAt(i);
            if(knotView.getTag(R.id.keyframe_knot_tag) instanceof Keyframe)
            {
                clip.viewRef.removeView(knotView);
            }
        }
    }
    public void revalidationClipView(Clip data)
    {
        ImageGroupView clipView = data.viewRef;
        clipView.getLayoutParams().width = (int) (data.duration * pixelsPerSecond);


    }
    private void handleEditZoneInteraction(View view) {
        view.setOnTouchListener((v, event) -> {
            switch (event.getAction())
            {
                case MotionEvent.ACTION_MOVE:
                    if(isPlaying)
                        stopPlayback(true);
                    break;
                // ACTION_UP is the action that invoke only if we clicked
                // that's mean its invoke if we didn't ACTION_MOVE
                case MotionEvent.ACTION_UP:
                    v.performClick();
                    break;
                // ACTION_CANCEL is when you accidentally click something and
                // drag it somewhere so it doesn't recognize that click anymore
                case MotionEvent.ACTION_CANCEL:
                    break;
            }
            return false;
        });
    }
    private void handleKeyframeInteraction(View view) {
        view.setOnClickListener(v -> {
            if(view.getTag(R.id.keyframe_knot_tag) instanceof Keyframe && view.getTag(R.id.clip_knot_tag) instanceof Clip)
            {
                Keyframe data = (Keyframe) view.getTag(R.id.keyframe_knot_tag);
                Clip data2 = (Clip) view.getTag(R.id.clip_knot_tag);

                snapPlayheadTo(data.getGlobalTime(data2));
            }

        });
    }
    private void handleKnotInteraction(View view) {
        view.setOnClickListener(v -> {
            if(view.getTag(R.id.transition_knot_tag) instanceof TransitionClip)
            {
                selectingKnot((TransitionClip) view.getTag(R.id.transition_knot_tag));
                editingSpecific(ClipType.TRANSITION);
            }

        });
    }
    // ------------------------------------  marquee: long press on empty space, then drag  ------------------------------------
    // The touch version of Desktop's click-drag rectangle: every clip it TOUCHES is selected (MarqueeSelection). Started in multi-select
    // mode it ADDS to the selection (Ctrl/Cmd+drag of desktop); otherwise it starts a fresh one. Near an edge of the timeline it scrolls.

    private boolean marqueeArmed, marqueeActive, marqueeWasMultiple;
    private float marqueeDownRawX, marqueeDownRawY, marqueeRawX, marqueeRawY;
    private float marqueeStartLocalX, marqueeStartLocalY;   // press point in the tracks container (it scrolls with the content)
    private View marqueeAnchorView;
    private android.graphics.drawable.GradientDrawable marqueeDrawable;
    private final List<Clip> marqueeBaseline = new ArrayList<>();
    private List<Clip> marqueeLastHits = new ArrayList<>();
    private Runnable marqueeScrollTick;
    private final Runnable marqueeLongPress = this::beginMarquee;

    private void armMarquee(View v, MotionEvent e) {
        if (e.getPointerCount() != 1 || timeline == null) return;
        marqueeArmed = true;
        marqueeDownRawX = marqueeRawX = e.getRawX();
        marqueeDownRawY = marqueeRawY = e.getRawY();
        marqueeAnchorView = v;
        v.removeCallbacks(marqueeLongPress);
        v.postDelayed(marqueeLongPress, android.view.ViewConfiguration.getLongPressTimeout());
    }

    private void disarmMarquee() {
        marqueeArmed = false;
        if (marqueeAnchorView != null) marqueeAnchorView.removeCallbacks(marqueeLongPress);
    }

    private void beginMarquee() {
        if (!marqueeArmed || marqueeActive || timeline == null) return;
        marqueeArmed = false;
        marqueeActive = true;
        if (isPlaying) stopPlayback(true);
        timelineScroll.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        if (marqueeAnchorView != null && marqueeAnchorView.getParent() != null) {
            marqueeAnchorView.getParent().requestDisallowInterceptTouchEvent(true); // the finger draws now, it doesn't scroll
        }

        marqueeWasMultiple = isClipSelectMultiple;
        marqueeBaseline.clear();
        if (isClipSelectMultiple) {
            marqueeBaseline.addAll(selectedClips);
        } else {
            // a fresh marquee drops the old selection right away, like a file manager
            deselectingTrack();
            deselectingClip();
            selectedClip = null;
        }
        marqueeLastHits = new ArrayList<>();

        int[] c = new int[2];
        timelineTracksContainer.getLocationOnScreen(c);
        marqueeStartLocalX = marqueeDownRawX - c[0];
        marqueeStartLocalY = marqueeDownRawY - c[1];

        marqueeDrawable = new android.graphics.drawable.GradientDrawable();
        marqueeDrawable.setColor(0x2600D4FF);
        marqueeDrawable.setStroke(Math.max(1, dpToPx(1.5f)), 0xFF00D4FF);
        marqueeDrawable.setBounds((int) marqueeStartLocalX, (int) marqueeStartLocalY, (int) marqueeStartLocalX, (int) marqueeStartLocalY);
        timelineTracksContainer.getOverlay().add(marqueeDrawable);
        startMarqueeScroll();
        updateMarquee(marqueeRawX, marqueeRawY);
    }

    private void updateMarquee(float rawX, float rawY) {
        marqueeRawX = rawX;
        marqueeRawY = rawY;
        if (!marqueeActive || marqueeDrawable == null) return;

        int[] c = new int[2];
        timelineTracksContainer.getLocationOnScreen(c);
        float x = rawX - c[0], y = rawY - c[1];
        float left = Math.min(marqueeStartLocalX, x), right = Math.max(marqueeStartLocalX, x);
        float top = Math.min(marqueeStartLocalY, y), bottom = Math.max(marqueeStartLocalY, y);
        marqueeDrawable.setBounds((int) left, (int) top, (int) right, (int) bottom);
        timelineTracksContainer.invalidate();

        // Clips are tested from their views, in the same container coordinates (clips scrolled out of sight are still found).
        List<Clip> hits = new ArrayList<>();
        int[] p = new int[2];
        for (Track track : timeline.tracks) {
            for (Clip clip : track.clips) {
                ImageGroupView cv = clip.viewRef;
                if (cv == null || !cv.isAttachedToWindow()) continue;
                cv.getLocationOnScreen(p);
                float cl = p[0] - c[0], ct = p[1] - c[1];
                if (MarqueeSelection.touches(left, top, right, bottom, cl, ct, cl + cv.getWidth(), ct + cv.getHeight())) hits.add(clip);
            }
        }
        hits.sort((a, b) -> a.trackIndex != b.trackIndex ? Integer.compare(a.trackIndex, b.trackIndex) : Float.compare(a.startTime, b.startTime));
        if (hits.equals(marqueeLastHits)) return; // nothing changed: skip the repaint
        marqueeLastHits = hits;

        List<Clip> sel = new ArrayList<>(marqueeBaseline);
        // Touching one member of a group takes the whole group.
        for (Clip h : ClipGrouping.expand(hits, timeline.getAllClips(), gc -> gc.groupId)) if (!sel.contains(h)) sel.add(h);
        deselectingClip();
        selectedClip = null;
        isClipSelectMultiple = true;
        for (Clip clip : sel) selectingClip(clip, false, false);
    }

    private void endMarquee() {
        if (!marqueeActive) return;
        marqueeActive = false;
        stopMarqueeScroll();
        if (marqueeDrawable != null) {
            timelineTracksContainer.getOverlay().remove(marqueeDrawable);
            marqueeDrawable = null;
            timelineTracksContainer.invalidate();
        }
        marqueeBaseline.clear();
        marqueeLastHits = new ArrayList<>();

        List<Clip> sel = new ArrayList<>(selectedClips);
        if (sel.isEmpty()) {
            isClipSelectMultiple = marqueeWasMultiple; // nothing was hit: back to how it was
            deselectingClip();
        } else if (sel.size() == 1) {
            selectClipsExact(sel); // a single clip is a normal selection (its own toolbar)
        } else {
            refreshPrimaryHandles();
        }
    }

    /** While the rectangle is being drawn, a finger near an edge of the timeline scrolls it (and the rectangle grows with it). */
    private void startMarqueeScroll() {
        stopMarqueeScroll();
        marqueeScrollTick = new Runnable() {
            @Override
            public void run() {
                if (!marqueeActive) return;
                float zone = TRACK_HEIGHT * 0.8f;
                int dx = 0, dy = 0;
                int[] loc = new int[2];
                timelineScroll.getLocationOnScreen(loc);
                if (marqueeRawX < loc[0] + zone) dx = EdgeScrollSpeed.scale(EditingActivity.this, -28 * Math.min(1f, (loc[0] + zone - marqueeRawX) / zone));
                else if (marqueeRawX > loc[0] + timelineScroll.getWidth() - zone)
                    dx = EdgeScrollSpeed.scale(EditingActivity.this, 28 * Math.min(1f, (marqueeRawX - (loc[0] + timelineScroll.getWidth() - zone)) / zone));
                timelineVerticalScroll.getLocationOnScreen(loc);
                if (marqueeRawY < loc[1] + zone) dy = EdgeScrollSpeed.scale(EditingActivity.this, -24 * Math.min(1f, (loc[1] + zone - marqueeRawY) / zone));
                else if (marqueeRawY > loc[1] + timelineVerticalScroll.getHeight() - zone)
                    dy = EdgeScrollSpeed.scale(EditingActivity.this, 24 * Math.min(1f, (marqueeRawY - (loc[1] + timelineVerticalScroll.getHeight() - zone)) / zone));
                if (dx != 0) timelineScroll.scrollBy(dx, 0);
                if (dy != 0) timelineVerticalScroll.scrollBy(0, dy);
                if (dx != 0 || dy != 0) updateMarquee(marqueeRawX, marqueeRawY); // the content moved under the finger
                edgeScrollHandler.postDelayed(this, 16);
            }
        };
        edgeScrollHandler.post(marqueeScrollTick);
    }

    private void stopMarqueeScroll() {
        if (marqueeScrollTick != null) {
            edgeScrollHandler.removeCallbacks(marqueeScrollTick);
            marqueeScrollTick = null;
        }
    }

    private void handleTrackInteraction(View view) {
        view.setOnClickListener(v -> {
            if(view instanceof TrackFrameLayout)
            {
                selectingTrack(((TrackFrameLayout) view).trackInfo);
            }
        });

        view.setOnTouchListener((v, event) -> {
            scaleDetector.onTouchEvent(event);
            switch (event.getAction())
            {
                case MotionEvent.ACTION_DOWN:
                    armMarquee(v, event); // a long press on empty space turns into a selection rectangle
                    break;
                case MotionEvent.ACTION_MOVE:
                    if(event.getPointerCount() == 2) {
                        disarmMarquee();
                        timelineScroll.requestDisallowInterceptTouchEvent(true);
                    } else if (marqueeActive) {
                        updateMarquee(event.getRawX(), event.getRawY());
                    } else if (marqueeArmed && Math.hypot(event.getRawX() - marqueeDownRawX, event.getRawY() - marqueeDownRawY)
                            > android.view.ViewConfiguration.get(this).getScaledTouchSlop()) {
                        disarmMarquee(); // the finger moved before the long press: it is a scroll
                    }
                    break;
                    // ACTION_UP is the action that invoke only if we clicked
                    // that's mean its invoke if we didn't ACTION_MOVE
                case MotionEvent.ACTION_UP:
                    if (marqueeActive) {
                        endMarquee(); // the rectangle ends here, it is not a tap on the track
                    } else {
                        disarmMarquee();
                        v.performClick();
                    }
                    currentTimeBeforeScrolling = -1;
                    timelineScroll.requestDisallowInterceptTouchEvent(false);
                    break;
                    // ACTION_CANCEL is when you accidentally click something and
                    // drag it somewhere so it doesn't recognize that click anymore
                case MotionEvent.ACTION_CANCEL:
                    disarmMarquee();
                    endMarquee();
                    currentTimeBeforeScrolling = -1;
                    timelineScroll.requestDisallowInterceptTouchEvent(false);
                    break;
            }
            return true;
        });

    }
    // =====================================================================================
    //  GROUP EDIT SUPPORT
    //  The three group commands (MoveClipsCommand, AddClipsCommand, DeleteClipsCommand) change
    //  the Timeline model themselves and call these to keep the views in step with it.
    // =====================================================================================

    /** Appends an empty track (model, row and header) to the end of the timeline. */
    public Track appendTrackUi() {
        return addNewTrack();
    }

    /** Removes the last track (model, row and header). The caller makes sure it is empty. */
    public void removeLastTrackUi() {
        if (timeline.tracks.isEmpty()) return;
        Track last = timeline.tracks.get(timeline.tracks.size() - 1);
        if (selectedTrack == last) selectedTrack = null;
        last.delete(timeline, timelineTracksContainer, trackInfoLayout, this);
        if (trackReorder != null) {
            if (timeline.tracks.size() < 2) { trackReorder.setEnabled(false); if (reorderTracksButton != null) reorderTracksButton.runAnimation(NavigationIconLayout.AnimationType.UNSELECTED); }
            else trackReorder.refresh();
        }
    }

    private static void detachView(View v) {
        if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }

    /** Takes every view of the clip (body, trim handles, transition knot) off its track. */
    public void detachClipUi(Clip clip) {
        detachView(clip.viewRef);
        detachView(clip.leftHandle);
        detachView(clip.rightHandle);
        detachView(clip.transitionKnotViewRef);
    }

    /** Builds the views of a clip that was just put on {@code track} (a paste, or the undo of a delete). */
    public void attachClipUi(Track track, Clip clip) {
        detachClipUi(clip); // views left over from an earlier life of this clip, if any
        addClipToTrackUi(track.viewRef, clip);
    }

    /**
     * Puts an already-built clip on the row of {@code clip.trackIndex}, at {@code clip.startTime}.
     * Its trim handles and transition knot follow. Used after a group move and after its undo.
     */
    public void placeClipUi(Clip clip) {
        if (clip.viewRef == null || clip.trackIndex < 0 || clip.trackIndex >= timeline.tracks.size()) return;
        TrackFrameLayout target = timeline.tracks.get(clip.trackIndex).viewRef;
        if (target == null) return;

        if (clip.viewRef.getParent() != target) {
            detachView(clip.viewRef);
            target.addView(clip.viewRef);
            clip.forceAddHandlesToTrack(target);
            clip.forceAddTransitionKnotToTrack(target);
        }
        clip.viewRef.setX(getTimeInX(clip.startTime));
        clip.viewRef.setVisibility(View.VISIBLE);
        clip.resetHandlesPosition();
        clip.resetTransitionKnotPosition();
    }

    /** Re-syncs everything that depends on the clip layout once a group command ran (or was undone). */
    public void afterGroupEdit() {
        scheduleGroupMarkRefresh();
        pruneSelection();
        pruneCut();
        updateCurrentClipEnd();
        // Views that were just created have no size yet: measure again once they are laid out.
        timelineTracksContainer.post(() -> updateCurrentClipEnd());
    }

    // ------------------------------------  clips grouping  ------------------------------------
    // Same rules as Desktop (ClipGrouping): clips that carry one groupId are a group (2+ members, else it is no group).
    // Touch: a tap on a grouped clip selects the whole group; a tap on a member while exactly that group is selected
    // narrows the selection to that one clip (Desktop's Alt+click).

    private static boolean sameClips(List<Clip> a, List<Clip> b) {
        return a.size() == b.size() && a.containsAll(b);
    }

    private void selectingGroupOf(Clip clip, List<Clip> members, boolean movePlayhead) {
        if (getClipSelectMultiple()) {
            boolean picked = selectedClips.contains(clip);
            if (picked && sameClips(selectedClips, members)) {
                // exactly this group is selected: narrow to the tapped clip
                isClipSelectMultiple = false;
                deselectingClip();
                selectedClip = null;
                selectingClip(clip, movePlayhead, false);
                return;
            }
            // the whole group goes in (or out) together
            for (Clip m : members) if (selectedClips.contains(m) == picked) selectingClip(m, false, false);
            if (!picked) {
                lastPickedClip = clip;
                refreshPrimaryHandles();
            }
            return;
        }
        if (this.selectedClip == clip) { // a narrowed member tapped again: the normal "tap to deselect"
            selectingClip(clip, movePlayhead, false);
            return;
        }
        selectClipsExact(members);
        lastPickedClip = clip;
        refreshPrimaryHandles();
        if (movePlayhead && currentTime < clip.startTime) setCurrentTime(clip.startTime);
    }

    /** Group the selected clips (two or more) / ungroup the grouped ones: ONE undo step each. */
    private void handleGroup() {
        List<Clip> sel = orderedSelection();
        if (sel.size() < 2) {
            LoggingManager.LogToToast(this, this.getString(R.string.group_pick_two_clips));
            return;
        }
        executeCommand(new GroupClipsCommand(this, this.getString(R.string.group_clips), ClipGrouping.planGroup(sel)));
    }

    private void handleUngroup() {
        java.util.Map<Clip, String> plan = ClipGrouping.planUngroup(orderedSelection(), timeline.getAllClips(), gc -> gc.groupId);
        if (plan.isEmpty()) {
            LoggingManager.LogToToast(this, this.getString(R.string.group_nothing_to_ungroup));
            return;
        }
        executeCommand(new GroupClipsCommand(this, this.getString(R.string.ungroup_clips), plan));
    }

    private boolean groupMarkRefreshPending;

    /** Coalesced: many clip views are built in one go when a project opens. */
    public void scheduleGroupMarkRefresh() {
        if (groupMarkRefreshPending || timelineTracksContainer == null) return;
        groupMarkRefreshPending = true;
        timelineTracksContainer.post(() -> {
            groupMarkRefreshPending = false;
            refreshGroupMarks();
        });
    }

    /** A dashed outline, one hue per group, on every clip that really is in a group; cleared on the others. */
    public void refreshGroupMarks() {
        if (timeline == null) return;
        List<Clip> all = timeline.getAllClips();
        java.util.Map<String, Integer> counts = ClipGrouping.counts(all, gc -> gc.groupId);
        float density = getResources().getDisplayMetrics().density;
        for (Clip c : all) {
            if (c.viewRef == null) continue;
            if (!ClipGrouping.isGrouped(c, counts, gc -> gc.groupId)) {
                c.viewRef.setForeground(null);
                continue;
            }
            int hue = Math.floorMod(c.groupId.hashCode(), 360);
            GradientDrawable mark = new GradientDrawable();
            mark.setColor(Color.TRANSPARENT);
            mark.setCornerRadius(3 * density);
            mark.setStroke(Math.max(1, (int) (1.5f * density)), Color.HSVToColor(new float[]{hue, 0.55f, 1f}), 5 * density, 3 * density);
            c.viewRef.setForeground(mark);
        }
    }

    // ------------------------------------  selection helpers  ------------------------------------

    /** The selected clips: the multi-selection, or the single selected clip. Never null. */
    private List<Clip> currentSelection() {
        List<Clip> sel = new ArrayList<>();
        if (!selectedClips.isEmpty()) sel.addAll(selectedClips);
        else if (selectedClip != null) sel.add(selectedClip);
        return sel;
    }

    /** The selection in timeline order (track first, then start time): what Copy and Cut write. */
    private List<Clip> orderedSelection() {
        List<Clip> sel = currentSelection();
        sel.sort((a, b) -> a.trackIndex != b.trackIndex
                ? Integer.compare(a.trackIndex, b.trackIndex)
                : Float.compare(a.startTime, b.startTime));
        return sel;
    }

    /** Drops selected clips that no longer exist in the timeline (deleted, or an add that was undone). */
    private void pruneSelection() {
        boolean changed = false;
        for (int i = selectedClips.size() - 1; i >= 0; i--) {
            if (timeline.getTrackFromClip(selectedClips.get(i)) == null) {
                selectedClips.remove(i);
                changed = true;
            }
        }
        if (lastPickedClip != null && !selectedClips.contains(lastPickedClip)) {
            lastPickedClip = selectedClips.isEmpty() ? null : selectedClips.get(selectedClips.size() - 1);
            changed = true;
        }
        if (selectedClip != null && timeline.getTrackFromClip(selectedClip) == null) {
            selectedClip = null;
            changed = true;
        }
        if (!changed) return;
        if (selectedClip == null && selectedClips.isEmpty()) deselectingClip(); // hides both clip toolbars
        else refreshPrimaryHandles();
    }

    /** Only the primary clip of a multi-selection shows trim handles. */
    private void refreshPrimaryHandles() {
        if (!selectedClips.isEmpty()) {
            for (Clip c : selectedClips) c.toggleHandlesVisibility(c == lastPickedClip);
        } else if (selectedClip != null) {
            selectedClip.toggleHandlesVisibility(true);
        }
    }

    /** Makes exactly these clips the selection (single clip: normal selection, several: multi-select). */
    private void selectClipsExact(List<Clip> clips) {
        deselectingClip();
        selectedClip = null;
        if (clips.isEmpty()) return;
        if (clips.size() == 1) {
            isClipSelectMultiple = false;
            selectingClip(clips.get(0), false, false);
        } else {
            isClipSelectMultiple = true;
            for (Clip c : clips) selectingClip(c, false, false);
        }
        for (Clip c : clips) refreshHandlesWhenLaidOut(c);
    }

    /** A clip that was just created has no width until it is laid out, so its handles are placed again afterwards. */
    private void refreshHandlesWhenLaidOut(Clip clip) {
        if (clip.viewRef == null) return;
        clip.viewRef.post(() -> clip.viewRef.post(() -> {
            if (clip.leftHandle != null && clip.leftHandle.getVisibility() == View.VISIBLE) clip.resetHandlesPosition();
        }));
    }

    /** Selects just this clip, without moving the playhead (grabbing an unselected clip to drag it). */
    private void selectOnly(Clip clip) {
        deselectingClip();
        selectedClip = null;
        selectingClip(clip, false, false);
    }

    // ------------------------------------  cut / copy / paste  ------------------------------------

    private void putOnClipboard(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("DoubleClips timeline", text));
    }

    private String readClipboardText() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) return null;
        ClipData data = cm.getPrimaryClip();
        if (data == null || data.getItemCount() == 0) return null;
        CharSequence text = data.getItemAt(0).coerceToText(this);
        return text == null ? null : text.toString();
    }

    /**
     * Copies the selected clips to the clipboard as a JSON ARRAY of clips (one element for a single clip), in
     * timeline order. With {@code trackOnly}, or when no clip is selected, the selected track is copied instead.
     */
    private void handleCopy(boolean trackOnly) {
        List<Clip> sel = trackOnly ? new ArrayList<>() : orderedSelection();
        if (!sel.isEmpty()) {
            cancelPendingCut(); // a new copy replaces the cut
            putOnClipboard(clipboardGson.toJson(sel.toArray(new Clip[0])));
            LoggingManager.LogToToast(this, sel.size() == 1 ? I18n.t("Clip copied") : I18n.f("%d clips copied", sel.size()));
        } else if (selectedTrack != null) {
            cancelPendingCut();
            putOnClipboard(clipboardGson.toJson(selectedTrack));
            LoggingManager.LogToToast(this, this.getString(R.string.track_copied));
        } else {
            LoggingManager.LogToToast(this, this.getString(R.string.select_a_clip_or_a_track_to_copy));
        }
    }

    /** Cut: copy the selected clips and dim them. Nothing is removed; the clips MOVE when pasted. */
    private void handleCut() {
        List<Clip> ordered = orderedSelection();
        if (ordered.isEmpty()) {
            LoggingManager.LogToToast(this, this.getString(R.string.select_clips_to_cut));
            return;
        }
        String json = clipboardGson.toJson(ordered.toArray(new Clip[0]));
        putOnClipboard(json);
        cancelPendingCut(); // brings an older cut back to full opacity
        pendingCut.addAll(ordered);
        pendingCutPayload = json;
        refreshCutVisuals();
        LoggingManager.LogToToast(this, this.getString(R.string.cut_paste_to_move));
    }

    private void cancelPendingCut() {
        if (pendingCut.isEmpty() && pendingCutPayload == null) return;
        pendingCut.clear();
        pendingCutPayload = null;
        refreshCutVisuals();
    }

    private void refreshCutVisuals() {
        for (Track t : timeline.tracks) {
            for (Clip c : t.clips) {
                if (c.viewRef != null) c.viewRef.setAlpha(pendingCut.contains(c) ? CUT_ALPHA : 1f);
            }
        }
    }

    /** Forgets cut clips that left the timeline; the cut is over once none is left. */
    private void pruneCut() {
        if (pendingCut.isEmpty()) return;
        boolean removed = false;
        for (int i = pendingCut.size() - 1; i >= 0; i--) {
            if (timeline.getTrackFromClip(pendingCut.get(i)) == null) {
                pendingCut.remove(i);
                removed = true;
            }
        }
        if (removed && pendingCut.isEmpty()) pendingCutPayload = null;
    }

    private boolean cutSourcesStillInTimeline() {
        for (Clip c : pendingCut) {
            if (c.trackIndex < 0 || c.trackIndex >= timeline.tracks.size()) return false;
            if (!timeline.tracks.get(c.trackIndex).clips.contains(c)) return false;
        }
        return true;
    }

    /**
     * Pastes from the clipboard. Understood: a JSON array of clips (what Copy writes), a single clip object
     * and a track object. Anything else is reported and ignored.
     */
    private void handlePaste() {
        String pasteText = readClipboardText();
        if (pasteText == null || pasteText.trim().isEmpty()) {
            LoggingManager.LogToToast(this, this.getString(R.string.clipboard_is_empty));
            return;
        }

        if (!pendingCut.isEmpty()) {
            if (pasteText.equals(pendingCutPayload) && cutSourcesStillInTimeline()) {
                pasteCut(); // moves the cut clips
                return;
            }
            cancelPendingCut(); // the clipboard moved on, or the cut clips are gone: a normal paste
        }

        JsonElement root;
        try {
            root = clipboardGson.fromJson(pasteText, JsonElement.class);
        } catch (RuntimeException e) {
            LoggingManager.LogToToast(this, this.getString(R.string.clipboard_doesn_t_hold_clips));
            return;
        }
        if (root == null) {
            LoggingManager.LogToToast(this, this.getString(R.string.clipboard_doesn_t_hold_clips));
            return;
        }

        if (root.isJsonObject() && root.getAsJsonObject().has("clips") && !root.getAsJsonObject().has("type")) {
            pasteTrack(root);
            return;
        }

        List<Clip> pasted = new ArrayList<>();
        try {
            if (root.isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray()) {
                    Clip c = parseClipFromJson(el);
                    if (c != null) pasted.add(c);
                }
            } else {
                Clip c = parseClipFromJson(root);
                if (c != null) pasted.add(c);
            }
        } catch (RuntimeException e) {
            LoggingManager.LogExceptionToNoteOverlay(this, e);
            return;
        }
        if (pasted.isEmpty()) {
            LoggingManager.LogToToast(this, this.getString(R.string.clipboard_doesn_t_hold_clips));
            return;
        }
        pasteClips(pasted);
    }

    /** One clip from clipboard JSON, or null when the element does not look like a clip. */
    private Clip parseClipFromJson(JsonElement el) {
        if (el == null || !el.isJsonObject()) return null;
        JsonObject obj = el.getAsJsonObject();
        if (!obj.has("clipName") && !obj.has("type")) return null;
        Clip c = clipboardGson.fromJson(obj, Clip.class);
        if (c == null) return null;
        c.filterNullAfterLoad();
        return c;
    }

    private final com.vanvatcorporation.doubleclips.activities.editing.ClipPresetsController clipPresets =
            new com.vanvatcorporation.doubleclips.activities.editing.ClipPresetsController(this, new com.vanvatcorporation.doubleclips.activities.editing.ClipPresetsController.Host() {
        @Override public String projectPath() { return properties.getProjectPath(); }
        @Override public int[] canvas() { return new int[]{ settings.videoWidth, settings.videoHeight, settings.frameRate }; }
        @Override public void paste(List<Clip> clips, com.vanvatcorporation.doubleclips.activities.editing.ClipPresetsController.Drop at) {
            for (Clip c : clips) if (c.keyframes != null) c.keyframes.reassignKeyframes(settings.frameRate);
            pasteClips(clips, at);
        }
        @Override public com.vanvatcorporation.doubleclips.activities.editing.ClipPresetsController.Drop dropAt(float rawX, float rawY) {
            Track over = trackAt(rawX, rawY);
            if (over == null && !isUnderLastTrack(rawX, rawY)) return null;
            return new com.vanvatcorporation.doubleclips.activities.editing.ClipPresetsController.Drop(timeAt(rawX), over != null ? timeline.tracks.indexOf(over) : timeline.tracks.size());
        }
        @Override public void filesAdded() { if (projectFilesEditSpecificAreaScreen != null) projectFilesEditSpecificAreaScreen.reloadingProject(); }
    });

    /** A clip copied from another project points at a media file this project doesn't have. */
    private boolean isClipMediaMissing(Clip c) {
        if (c.type != ClipType.VIDEO && c.type != ClipType.AUDIO && c.type != ClipType.IMAGE) return false;
        return !IOHelper.isFileExist(c.getAbsolutePath(properties));
    }

    /**
     * Pastes a group so it keeps its internal layout (same gaps in time, same track spacing). The earliest pasted
     * clip starts at the playhead (right after the selection when the playhead sits on the selection's start); the
     * topmost pasted clip goes on the topmost selected track. Missing tracks are created. One undo step, and the
     * pasted clips become the selection.
     */
    private void pasteClips(List<Clip> pasted) { pasteClips(pasted, null); }

    /** {@code at}: where the clips were dropped; null = at the playhead. */
    private void pasteClips(List<Clip> pasted, com.vanvatcorporation.doubleclips.activities.editing.ClipPresetsController.Drop at) {
        List<Clip> usable = new ArrayList<>();
        int skipped = 0;
        for (Clip c : pasted) {
            if (isClipMediaMissing(c)) skipped++;
            else usable.add(c);
        }
        if (skipped > 0) {
            LoggingManager.LogToToast(this, skipped == 1 ? I18n.t("1 clip skipped: media isn't in this project") : I18n.f("%d clips skipped: media isn't in this project", skipped));
        }
        if (usable.isEmpty()) return;

        // The copies form their own groups: they never join the groups of the originals.
        ClipGrouping.remapForCopy(usable, gc -> gc.groupId, (gc, gid) -> gc.groupId = gid);
        ClipGroupMath.PastePlan plan = at == null ? computePastePlan(usable, null)
                : ClipGroupMath.planPaste((float) usable.stream().mapToDouble(c -> c.startTime).min().orElse(0),
                Math.max(0, usable.stream().mapToInt(c -> c.trackIndex).min().orElse(0)), at.time, at.track);
        List<AddClipsCommand.Entry> entries = new ArrayList<>();
        for (Clip c : usable) {
            int newTrack = Math.max(0, c.trackIndex + plan.trackShift);
            float newStart = Math.max(0f, c.startTime + plan.timeShift);
            float shift = newStart - c.startTime;
            if (c.endTransition != null) { // keep its settings, move it along with the clip
                c.endTransition.trackIndex = newTrack;
                c.endTransition.startTime += shift;
                if (c.endTransition.effect != null) c.endTransition.effect.offset += shift; // the effect's offset mirrors the transition's start
            }
            c.startTime = newStart;
            c.trackIndex = newTrack;
            entries.add(new AddClipsCommand.Entry(c, newTrack));
        }
        executeCommand(new AddClipsCommand(this, entries));
        selectClipsExact(usable);
    }

    /**
     * Where a pasted (or cut-and-pasted) group lands. {@code ignoreInSelection} are clips that must not count as
     * "the selection": the cut clips, which are about to move.
     */
    private ClipGroupMath.PastePlan computePastePlan(List<Clip> group, List<Clip> ignoreInSelection) {
        float groupMinStart = Float.MAX_VALUE;
        int groupMinTrack = Integer.MAX_VALUE;
        for (Clip c : group) {
            groupMinStart = Math.min(groupMinStart, c.startTime);
            groupMinTrack = Math.min(groupMinTrack, c.trackIndex);
        }
        groupMinTrack = Math.max(0, groupMinTrack);

        float anchorStart = FrameHelper.calculateToNearestFrame(Math.max(0f, currentTime), settings.frameRate);
        int baseTrack = groupMinTrack;

        float selMinStart = Float.MAX_VALUE, selMaxEnd = 0f;
        int selMinTrack = Integer.MAX_VALUE;
        boolean haveSelection = false;
        for (Clip c : currentSelection()) {
            if (ignoreInSelection != null && ignoreInSelection.contains(c)) continue;
            haveSelection = true;
            selMinStart = Math.min(selMinStart, c.startTime);
            selMaxEnd = Math.max(selMaxEnd, c.startTime + c.duration);
            selMinTrack = Math.min(selMinTrack, c.trackIndex);
        }
        if (haveSelection) {
            baseTrack = selMinTrack;
            if (Math.abs(currentTime - selMinStart) < 0.001f) anchorStart = selMaxEnd;
        } else if (selectedTrack != null) {
            baseTrack = selectedTrack.timelineIndex; // no clip selected, but a track is: paste onto that track
        }
        return ClipGroupMath.planPaste(groupMinStart, groupMinTrack, anchorStart, baseTrack);
    }

    /**
     * Paste after a cut: the SAME clips are moved (identity, thumbnails and settings kept) instead of being copied
     * while the old ones are deleted. One undo step. The cut is then used up: pasting again inserts copies.
     */
    private void pasteCut() {
        List<Clip> group = new ArrayList<>(pendingCut);
        ClipGroupMath.PastePlan plan = computePastePlan(group, pendingCut);

        List<MoveClipsCommand.Entry> moves = new ArrayList<>();
        boolean nothingChanges = true;
        for (Clip c : group) {
            float newStart = Math.max(0f, c.startTime + plan.timeShift);
            int newTrack = Math.max(0, c.trackIndex + plan.trackShift);
            moves.add(new MoveClipsCommand.Entry(c, c.startTime, newStart, c.trackIndex, newTrack));
            if (Math.abs(newStart - c.startTime) > 1e-6f || newTrack != c.trackIndex) nothingChanges = false;
        }

        cancelPendingCut(); // before the move, so the clips come back at full opacity
        if (nothingChanges) return;

        executeCommand(new MoveClipsCommand(this, moves));
        selectClipsExact(group);
    }

    /** Pastes a copied track right below the selected track (or at the end), with its clips' times unchanged. One undo step. */
    private void pasteTrack(JsonElement root) {
        Track source;
        try {
            source = clipboardGson.fromJson(root, Track.class);
        } catch (RuntimeException e) {
            LoggingManager.LogToToast(this, this.getString(R.string.clipboard_doesn_t_hold_a_track));
            return;
        }
        if (source == null || source.clips == null || source.clips.isEmpty()) {
            LoggingManager.LogToToast(this, this.getString(R.string.the_copied_track_is_empty));
            return;
        }
        // A track copied from another project may point at media this project doesn't have: those clips are left out.
        List<Clip> kept = new ArrayList<>();
        int skipped = 0;
        for (Clip c : source.clips) {
            if (c == null) continue;
            c.filterNullAfterLoad();
            if (isClipMediaMissing(c)) { skipped++; continue; }
            kept.add(c);
        }
        if (skipped > 0) {
            LoggingManager.LogToToast(this, skipped == 1 ? I18n.t("1 clip skipped: media isn't in this project") : I18n.f("%d clips skipped: media isn't in this project", skipped));
        }
        if (kept.isEmpty()) return;
        source.clips.clear();
        source.clips.addAll(kept);
        ClipGrouping.remapForCopy(source.clips, gc -> gc.groupId, (gc, gid) -> gc.groupId = gid);
        // Like Desktop: below the track that was selected on purpose (no clip selected), else at the end.
        Track after = currentSelection().isEmpty() ? selectedTrack : null;
        executeCommand(new PasteTrackCommand(this, source, after));
    }

    // =====================================================================================
    //  CLIP INTERACTION: tap to select, long-press then drag to move the clip (or the whole selection)
    // =====================================================================================

    private void handleClipInteraction(View view) {
        final GroupDrag[] drag = new GroupDrag[1];   // non-null while a long-press drag is running
        final float[] down = new float[2];           // where the finger touched the clip (raw x, y)

        view.setOnClickListener(v -> {
            Clip clip = (Clip) view.getTag(); // Already stored
            selectingClip(clip);
        });

        view.setOnLongClickListener(v -> {
            Clip clip = (Clip) view.getTag();
            timelineScroll.requestDisallowInterceptTouchEvent(true);
            drag[0] = beginGroupDrag(clip, down[0], down[1]);
            return true;
        });

        view.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = event.getRawX();
                    down[1] = event.getRawY();
                    break;

                case MotionEvent.ACTION_MOVE:
                    if (drag[0] != null) {
                        updateGroupDrag(drag[0], event.getRawX(), event.getRawY());
                        return true;
                    }
                    break;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    timelineScroll.requestDisallowInterceptTouchEvent(false);
                    if (drag[0] != null) {
                        GroupDrag finished = drag[0];
                        drag[0] = null;
                        boolean commit = event.getAction() == MotionEvent.ACTION_UP;
                        // Not inside the touch dispatch: the dragged view is about to be re-parented. Posted to the timeline, not to the
                        // clip's own view: when that one was just taken out (a shared edit), it would never run and the ghosts stayed.
                        timelineScroll.post(() -> endGroupDrag(finished, commit));
                    }
                    break;
            }
            return false;
        });
    }

    /**
     * Starts a drag: the whole multi-selection if the pressed clip belongs to it, otherwise just that clip (which
     * becomes the selection). Every member gets a ghost, and its original is hidden while the ghost moves.
     */
    private GroupDrag beginGroupDrag(Clip clip, float rawX, float rawY) {
        GroupDrag d = new GroupDrag();
        if (selectedClips.contains(clip)) {
            d.members.addAll(selectedClips);
        } else {
            List<Clip> whole = ClipGrouping.membersOf(clip, timeline.getAllClips(), gc -> gc.groupId);
            if (whole.size() > 1) {
                // Grabbing one member of a group moves the whole group.
                selectClipsExact(whole);
                d.members.addAll(whole);
            } else {
                if (selectedClip != clip) selectOnly(clip);
                d.members.add(clip);
            }
        }
        d.anchor = clip;
        d.anchorTrack = clip.trackIndex;
        d.downRawX = rawX;
        d.downRawY = rawY;
        d.lastRawX = rawX;
        d.lastRawY = rawY;
        d.downScrollX = timelineScroll.getScrollX();

        d.minTrack = Integer.MAX_VALUE;
        d.maxTrack = 0;
        d.earliestStart = Float.MAX_VALUE;
        d.groupLeftPx = Float.MAX_VALUE;
        d.groupRightPx = 0f;
        for (Clip c : d.members) {
            d.minTrack = Math.min(d.minTrack, c.trackIndex);
            d.maxTrack = Math.max(d.maxTrack, c.trackIndex);
            d.earliestStart = Math.min(d.earliestStart, c.startTime);
            float left = c.viewRef.getX();
            d.groupLeftPx = Math.min(d.groupLeftPx, left);
            d.groupRightPx = Math.max(d.groupRightPx, left + c.viewRef.getWidth());

            ImageGroupView ghost = new ImageGroupView(c.viewRef.getContext());
            ghost.setLayoutParams(new TrackFrameLayout.LayoutParams(c.viewRef.getWidth(), c.viewRef.getHeight()));
            ghost.setFilledImageBitmap(c.viewRef.getFilledImageBitmap());
            ghost.copyWaveformFrom(c.viewRef);
            ghost.setAlpha(0.5f);
            timeline.tracks.get(c.trackIndex).viewRef.addView(ghost);
            ghost.setX(left);
            ghost.setY(c.viewRef.getY());
            d.ghosts.add(ghost);

            c.viewRef.setVisibility(View.INVISIBLE); // hide the original
            c.toggleHandlesVisibility(false);
        }
        startVerticalEdgeScroll(d);
        return d;
    }

    /** Moves every ghost by the same time delta and the same track delta, so the group keeps its shape. */
    private void updateGroupDrag(GroupDrag d, float rawX, float rawY) {
        d.lastRawX = rawX;
        d.lastRawY = rawY;
        // A finger that wobbles a few dp after the long press has not started moving the clip yet.
        if (!d.slopPassed) {
            float slop = Constants.CLIP_DRAG_SLOP_THRESHOLD_DP * getResources().getDisplayMetrics().density;
            boolean moved = Math.hypot(rawX - d.downRawX, rawY - d.downRawY) >= slop
                    || Math.abs(timelineScroll.getScrollX() - d.downScrollX) >= slop;   // the timeline scrolled under it (edge scroll)
            if (!moved) return;
            d.slopPassed = true;
        }
        int trackCount = timeline.tracks.size();

        // Track delta = the row under the finger minus the row of the clip that was grabbed. Rows are measured
        // from the first track on screen, so vertical scrolling is accounted for and rows past the last track count too.
        TrackFrameLayout firstRow = timeline.tracks.get(0).viewRef;
        int[] firstRowLoc = new int[2];
        firstRow.getLocationOnScreen(firstRowLoc);
        float rowHeight = firstRow.getHeight() > 0 ? firstRow.getHeight() : TRACK_HEIGHT;
        int pointerTrack = ClipGroupMath.rawTrackFromY(rawY - firstRowLoc[1], rowHeight);
        d.trackDelta = ClipGroupMath.clampTrackDelta(pointerTrack - d.anchorTrack, d.minTrack, d.maxTrack, trackCount);

        // Time delta: never before 0s (the earliest clip stops there), then snapped on the group's outer edges.
        float dx = (rawX - d.downRawX) + (timelineScroll.getScrollX() - d.downScrollX);
        float leftRoom = d.groupLeftPx - centerOffset;
        dx = (float) ClipGroupMath.clampTimeDeltaPx(dx, leftRoom);
        dx = (float) ClipGroupMath.clampTimeDeltaPx(dx + groupSnapAdjustment(d, dx), leftRoom);
        d.dxPx = dx;

        layoutGhosts(d);
    }

    /** How far to nudge the group so its start or end meets the playhead or a neighbouring clip, or 0. */
    private float groupSnapAdjustment(GroupDrag d, float dx) {
        float start = d.groupLeftPx + dx;
        float end = d.groupRightPx + dx;
        float threshold = Constants.TRACK_CLIPS_SNAP_THRESHOLD_PIXEL;
        float[] best = {0f, Float.MAX_VALUE}; // adjustment, its size

        float playheadX = (timelineScroll.getScrollX() + centerOffset) - 2;
        considerSnap(best, playheadX - start, threshold);
        considerSnap(best, playheadX - end, threshold);

        // Only the rows the group lands on and their neighbours, like the single-clip drag always did.
        int first = Math.max(0, d.minTrack + d.trackDelta - 1);
        int last = Math.min(timeline.tracks.size() - 1, d.maxTrack + d.trackDelta + 1);
        for (int j = first; j <= last; j++) {
            for (Clip other : timeline.tracks.get(j).clips) {
                if (d.members.contains(other) || other.viewRef == null) continue; // the group never snaps to itself
                float otherStart = other.viewRef.getX();
                float otherEnd = otherStart + other.viewRef.getWidth();
                considerSnap(best, otherEnd - start, threshold);   // group start meets another clip's end
                considerSnap(best, otherStart - end, threshold);   // group end meets another clip's start
            }
        }
        return best[0];
    }

    /**
     * Where a trim handle lands: {@code time}, or the playhead / the edge of a clip near it on this track and its neighbours (the
     * same threshold as a clip drag). Their edges are on frames, so the release, which settles on frames, leaves it there.
     */
    float snapTrimEdge(Clip clip, float time) {
        float threshold = Constants.TRACK_CLIPS_SNAP_THRESHOLD_PIXEL / pixelsPerSecond;
        float[] best = {0f, Float.MAX_VALUE};
        considerSnap(best, currentTime - time, threshold);
        int first = Math.max(0, clip.trackIndex - 1), last = Math.min(timeline.tracks.size() - 1, clip.trackIndex + 1);
        for (int j = first; j <= last; j++) {
            for (Clip other : timeline.tracks.get(j).clips) {
                if (other == clip) continue;
                considerSnap(best, other.startTime - time, threshold);
                considerSnap(best, other.startTime + other.duration - time, threshold);
            }
        }
        return time + best[0];
    }

    private static void considerSnap(float[] best, float adjustment, float threshold) {
        float size = Math.abs(adjustment);
        if (size < threshold && size < best[1]) {
            best[0] = adjustment;
            best[1] = size;
        }
    }

    /** Puts each ghost on the row of its target track. Rows past the last track are blank ones made for the drag. */
    private void layoutGhosts(GroupDrag d) {
        int trackCount = timeline.tracks.size();
        int lowest = ClipGroupMath.lowestTrackAfterMove(d.maxTrack, d.trackDelta);
        // Row index trackCount is the blank row the timeline always keeps below the last track; more are added after it.
        ensurePhantomRows(d, Math.max(0, lowest - trackCount));

        for (int i = 0; i < d.members.size(); i++) {
            Clip c = d.members.get(i);
            View ghost = d.ghosts.get(i);
            ViewGroup row = rowForTrack(d, c.trackIndex + d.trackDelta);
            if (ghost.getParent() != row) {
                detachView(ghost);
                row.addView(ghost);
            }
            ghost.setX(c.viewRef.getX() + d.dxPx);
            ghost.setY(c.viewRef.getY());
        }
    }

    private ViewGroup rowForTrack(GroupDrag d, int index) {
        int trackCount = timeline.tracks.size();
        if (index < trackCount) return timeline.tracks.get(index).viewRef;
        if (index == trackCount) return addNewTrackBlankTrackSpacer;
        return d.phantomRows.get(index - trackCount - 1);
    }

    private void ensurePhantomRows(GroupDrag d, int count) {
        while (d.phantomRows.size() < count) {
            TrackFrameLayout row = new TrackFrameLayout(this);
            row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, TRACK_HEIGHT));
            row.setBackgroundColor(Color.parseColor("#222222"));
            row.setPadding(4, 4, 4, 4);
            timelineTracksContainer.addView(row); // after the blank row, so row order matches track order
            d.phantomRows.add(row);
        }
        while (d.phantomRows.size() > count) {
            TrackFrameLayout row = d.phantomRows.remove(d.phantomRows.size() - 1);
            timelineTracksContainer.removeView(row);
        }
    }

    /** Finger up: ghosts and blank rows go first, then the move is committed as ONE undoable command. */
    private void endGroupDrag(GroupDrag d, boolean commit) {
        stopVerticalEdgeScroll();

        // Before the command runs, so tracks it creates land at the right index.
        for (View g : d.ghosts) detachView(g);
        ensurePhantomRows(d, 0);

        boolean moved = commit && (Math.abs(d.dxPx) >= 1f || d.trackDelta != 0);
        List<MoveClipsCommand.Entry> moves = new ArrayList<>();
        boolean changes = false;
        if (moved) {
            // Frame snapping on the earliest clip; every member gets the same delta so gaps are preserved.
            float desiredEarliest = Math.max(0f, d.earliestStart + d.dxPx / pixelsPerSecond);
            float snappedEarliest = FrameHelper.calculateToNearestFrame(desiredEarliest, settings.frameRate);
            float dt = snappedEarliest - d.earliestStart;
            for (Clip c : d.members) {
                float newStart = Math.max(0f, c.startTime + dt);
                int newTrack = c.trackIndex + d.trackDelta;
                moves.add(new MoveClipsCommand.Entry(c, c.startTime, newStart, c.trackIndex, newTrack));
                if (Math.abs(newStart - c.startTime) > 1e-6f || newTrack != c.trackIndex) changes = true;
            }
        }

        if (changes) {
            executeCommand(new MoveClipsCommand(this, moves));
        } else {
            for (Clip c : d.members) {
                if (c.viewRef == null) continue;
                c.viewRef.setVisibility(View.VISIBLE);
                c.resetTransitionKnotPosition();
            }
        }
        giveRoomBack();
        refreshPrimaryHandles();
    }

    /** Pixels per tick a finger at {@code rawX} scrolls the timeline sideways: 0 away from its left and right edges, more the closer it gets. */
    private int sidewaysEdgeSpeed(float rawX) {
        int[] loc = new int[2];
        timelineScroll.getLocationOnScreen(loc);
        float density = getResources().getDisplayMetrics().density;
        float zone = 44 * density, left = loc[0] + zone, right = loc[0] + timelineScroll.getWidth() - zone;
        float push = rawX < left ? -Math.min(1f, (left - rawX) / zone) : rawX > right ? Math.min(1f, (rawX - right) / zone) : 0;
        return EdgeScrollSpeed.scale(this, push * 6 * density);
    }

    /**
     * The tracks end half a screen after the last clip. While something is dragged past that, they are made longer, so there is
     * somewhere to scroll to; {@link #updateCurrentClipEnd()} gives them their real length back.
     *
     * @param rightPx where the dragged clip ends, in the tracks
     */
    private void makeRoomRight(int rightPx) {
        int wanted = rightPx + timelineScroll.getWidth();
        View content = timelineScroll.getChildAt(0);
        if (content == null || wanted <= content.getWidth()) return;
        for (Track track : timeline.tracks) {
            ViewGroup.LayoutParams lp = track.viewRef.getLayoutParams();
            if (lp == null) continue;
            lp.width = wanted + timelineScroll.getWidth();
            track.viewRef.setLayoutParams(lp);
        }
        updateRuler((wanted + timelineScroll.getWidth()) / (float) pixelsPerSecond, currentRulerInterval);
        madeRoomRight = true;
    }
    private boolean madeRoomRight;

    /** The end of a drag: the tracks get their own length back, also when nothing changed. */
    private void giveRoomBack() {
        if (!madeRoomRight) return;
        madeRoomRight = false;
        updateCurrentClipEnd();
        updateRuler(timeline.duration, currentRulerInterval);
    }

    /** One place a trim handle is dragged to; returns where the edge ended up, in the tracks (pixels). */
    interface TrimStep { float trimTo(float rawX); }

    private Runnable trimScrollTick;
    private float trimRawX;

    /** A trim handle moved: trims, and while the finger is at the left or right edge the timeline scrolls and the trim goes on. */
    void trimHandleMoved(float rawX, TrimStep step) {
        trimRawX = rawX;
        step.trimTo(rawX);
        if (sidewaysEdgeSpeed(rawX) == 0) {
            stopTrimScroll();
            return;
        }
        if (trimScrollTick != null) return;
        trimScrollTick = new Runnable() {
            @Override
            public void run() {
                int dx = sidewaysEdgeSpeed(trimRawX);
                if (dx == 0) { trimScrollTick = null; return; }
                float edge = step.trimTo(trimRawX);
                int[] loc = new int[2];
                timelineScroll.getLocationOnScreen(loc);
                float finger = timelineScroll.getScrollX() + trimRawX - loc[0];
                // Where the clip can't be trimmed further the edge stays behind the finger: no use scrolling on.
                float behind = dx > 0 ? finger - edge : edge - finger;
                if (behind < 40 * getResources().getDisplayMetrics().density) {
                    if (dx > 0) makeRoomRight((int) edge);
                    timelineScroll.scrollBy(dx, 0);
                    step.trimTo(trimRawX);
                }
                edgeScrollHandler.postDelayed(this, 16);
            }
        };
        edgeScrollHandler.post(trimScrollTick);
    }

    void stopTrimScroll() {
        if (trimScrollTick != null) edgeScrollHandler.removeCallbacks(trimScrollTick);
        trimScrollTick = null;
    }

    /** While dragging near an edge of the tracks area, scroll it: up and down to reach the other rows, sideways to reach other times. */
    private void startVerticalEdgeScroll(GroupDrag d) {
        stopVerticalEdgeScroll();
        edgeScrollTick = new Runnable() {
            @Override
            public void run() {
                // Sideways once the clip really moves: a long press on a clip that lies at the edge shouldn't scroll by itself.
                int dx = d.slopPassed ? sidewaysEdgeSpeed(d.lastRawX) : 0;
                if (dx != 0) {
                    int before = timelineScroll.getScrollX();
                    if (dx > 0) makeRoomRight((int) (d.groupRightPx + d.dxPx));
                    timelineScroll.scrollBy(dx, 0);
                    if (timelineScroll.getScrollX() != before) updateGroupDrag(d, d.lastRawX, d.lastRawY);
                }
                int[] loc = new int[2];
                timelineVerticalScroll.getLocationOnScreen(loc);
                float top = loc[1];
                float bottom = top + timelineVerticalScroll.getHeight();
                float zone = TRACK_HEIGHT * 0.6f;
                int speed = 0;
                if (d.lastRawY < top + zone) {
                    speed = EdgeScrollSpeed.scale(EditingActivity.this, -24 * Math.min(1f, (top + zone - d.lastRawY) / zone));
                } else if (d.lastRawY > bottom - zone) {
                    speed = EdgeScrollSpeed.scale(EditingActivity.this, 24 * Math.min(1f, (d.lastRawY - (bottom - zone)) / zone));
                }
                if (speed != 0) {
                    timelineVerticalScroll.scrollBy(0, speed);
                    updateGroupDrag(d, d.lastRawX, d.lastRawY); // the rows moved under the finger
                }
                edgeScrollHandler.postDelayed(this, 16);
            }
        };
        edgeScrollHandler.post(edgeScrollTick);
    }

    private void stopVerticalEdgeScroll() {
        if (edgeScrollTick != null) {
            edgeScrollHandler.removeCallbacks(edgeScrollTick);
            edgeScrollTick = null;
        }
    }

    void updateCurrentClipEnd()
    {
        updateCurrentClipEnd(true);
    }

    /** An {@link #updateCurrentClipEnd()} is waiting for the next frame. */
    private boolean clipEndUpdatePending;

    /** {@link #updateCurrentClipEnd()} once, on the next frame, however many clips ask for it before then. UI thread. */
    void scheduleClipEndUpdate()
    {
        if (clipEndUpdatePending) return;
        clipEndUpdatePending = true;
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            clipEndUpdatePending = false;
            updateCurrentClipEnd();
        });
    }
    void updateCurrentClipEnd(boolean updateRuler)
    {
        int newTimelineEnd = 0;
        // 🧠 Recalculate max right edge of all clips in all tracks
        for (Track trackCpn : timeline.tracks) {
            for (int i = 0; i < trackCpn.viewRef.getChildCount(); i++) {
                View child = trackCpn.viewRef.getChildAt(i);
                if (child.getTag() != null && child.getTag() instanceof Clip) { // It's a clip
                    // From the clip's own start and length, NOT the view's getWidth(): right after a layout change (a trim handle
                    // released, a zoom) the view hasn't been measured yet and still has its OLD width, which left the timeline
                    // as long as before the trim: the playhead then ran on past the last clip.
                    Clip clipData = (Clip) child.getTag();
                    int right = (int) (getTimeInX(clipData.startTime) + (int) (clipData.duration * pixelsPerSecond));
                    if (right > newTimelineEnd) newTimelineEnd = right;

                    // For keyframe syncing
                    if(child instanceof ImageGroupView)
                    {
                        ImageGroupView clipViewRef = ((ImageGroupView) child);
                        for (int j = 0; j < clipViewRef.getChildCount(); j++) {
                            View child1 = clipViewRef.getChildAt(j);
                            if(child1.getTag(R.id.keyframe_knot_tag) instanceof Keyframe) {
                                child1.setX(((Keyframe) child1.getTag(R.id.keyframe_knot_tag)).getLocalTime() * pixelsPerSecond);
                            } else if (child1.getTag(R.id.mask_knot_tag) instanceof ClipMask.Key) {
                                child1.setX(((ClipMask.Key) child1.getTag(R.id.mask_knot_tag)).time * pixelsPerSecond - child1.getWidth() / 2f + 2);
                            }
                        }
                    }
                }
            }
        }
        currentTimelineEnd = newTimelineEnd;

        // Get time (- centerOffset mean remove the start spacer)
        float totalSeconds = (currentTimelineEnd - centerOffset) / (float) pixelsPerSecond;
        durationTimePosText.post(() -> durationTimePosText.setText(DateHelper.convertTimestampToMMSSFormat((long) (totalSeconds * 1000L))));
        timeline.duration = totalSeconds;
        if(updateRuler)
            updateRuler(totalSeconds, currentRulerInterval);
        // 🧱 Expand end spacer
        for (Track trackCpn : timeline.tracks) {
            updateEndSpacer(trackCpn);
            updateTrackWidth(trackCpn);
            updateTransitionKnot(trackCpn);
        }



        //refreshPreviewClip();
    }
    void updateTransitionKnot(Track track)
    {
        // Check for snapped track
        for (int i = 1; i < track.clips.size(); i++) {
            Clip at = track.clips.get(i - 1);
            Clip other = track.clips.get(i);
            if (!at.canTransition() || !other.canTransition()) {   // nothing to blend: no knot, and clips next to each other can be joined
                at.setEndTransitionEnabled(false);
                other.setEndTransitionEnabled(false);              // the next round turns it on again if the clip after it can
                continue;
            }
            // Snap ghost start to other end
            if (Math.abs(at.startTime - (other.startTime + other.duration)) <= Constants.TRACK_CLIPS_SNAP_THRESHOLD_SECONDS) {
                addTransitionBridge(other, at, Constants.TRANSITION_DEFAULT_SECONDS);
            }
            else {
                other.setEndTransitionEnabled(false);
            }
            // Snap ghost end to other start
            if (Math.abs((at.startTime + at.duration) - other.startTime) <= Constants.TRACK_CLIPS_SNAP_THRESHOLD_SECONDS) {
                addTransitionBridge(at, other, Constants.TRANSITION_DEFAULT_SECONDS);
            }
            else {
                at.setEndTransitionEnabled(false);
            }
        }
        // Fallback if track only has 1 clip element
        if(track.clips.size() == 1) {
            Clip other = track.clips.get(0);
            other.setEndTransitionEnabled(false);
        }
    }
    void updateTrackWidth(Track track)
    {
        track.viewRef.setLayoutParams(new LinearLayout.LayoutParams(
                centerOffset + currentTimelineEnd, // End spacer = centerOffset
                TRACK_HEIGHT
        ));
    }
    private void updateEndSpacer(Track track) {
        View existingSpacer = track.viewRef.findViewWithTag("end_spacer");
        if (existingSpacer != null) {
            track.viewRef.removeView(existingSpacer);
        }

        View endSpacer = new View(this);
        endSpacer.setTag("end_spacer");
        TrackFrameLayout.LayoutParams params = new TrackFrameLayout.LayoutParams(
                centerOffset, // Always half screen
                ViewGroup.LayoutParams.MATCH_PARENT
        );
        endSpacer.setLayoutParams(params);
        track.viewRef.addView(endSpacer);
    }
    private void updateRuler(float totalSeconds, float interval) {
        // TimelineRulerView draws everything via Canvas — just update its parameters.
        rulerContainer.setStartOffset(centerOffset);
        rulerContainer.setFps(settings.frameRate);
        rulerContainer.setPixelsPerSecond(pixelsPerSecond);
        rulerContainer.setRulerInterval(interval);          // drives tick density
//        rulerContainer.setTotalDuration(totalSeconds + 2f); // +2s buffer
        rulerContainer.setTotalDuration(totalSeconds); // no buffer, no infinite ruler trick
    }
    float currentRulerInterval = 1f;
    float changedRulerInterval = 1f;

    private void updateRulerEfficiently() {
        // All drawing is handled by TimelineRulerView.onDraw() — just push the new pps.
        rulerContainer.setPixelsPerSecond(pixelsPerSecond);

        // Determine the best major-tick interval for the current zoom.
        if(pixelsPerSecond < 10  && pixelsPerSecond > 5)    { changedRulerInterval = 32f;    }
        if(pixelsPerSecond < 15  && pixelsPerSecond > 10)   { changedRulerInterval = 16f;    }
        if(pixelsPerSecond < 25  && pixelsPerSecond > 15)   { changedRulerInterval = 8f;     }
        if(pixelsPerSecond < 50  && pixelsPerSecond > 25)   { changedRulerInterval = 4f;     }
        if(pixelsPerSecond < 100 && pixelsPerSecond > 50)   { changedRulerInterval = 2f;     }
        if(pixelsPerSecond < 200 && pixelsPerSecond > 100)  { changedRulerInterval = 1f;     }
        if(pixelsPerSecond < 500 && pixelsPerSecond > 200)  { changedRulerInterval = 0.5f;   }
        if(pixelsPerSecond < 1000 && pixelsPerSecond > 500) { changedRulerInterval = 0.2f;   }
        if(pixelsPerSecond < 2000 && pixelsPerSecond > 1000){ changedRulerInterval = 0.1f;   }
        if(pixelsPerSecond < 5000 && pixelsPerSecond > 2000){ changedRulerInterval = 0.05f;  }
        if(pixelsPerSecond < 10000 && pixelsPerSecond > 5000) { changedRulerInterval = 0.02f; }
        if(pixelsPerSecond < 20000 && pixelsPerSecond > 10000){ changedRulerInterval = 0.01f; }
        if(pixelsPerSecond < 50000 && pixelsPerSecond > 20000){ changedRulerInterval = 0.005f;}

        // Push the interval live so the ruler re-draws immediately during pinch-zoom.
        rulerContainer.setRulerInterval(changedRulerInterval);
    }

    private void updateClipLayouts() {
        for (Track track : timeline.tracks) {
            for (int i = 0; i < track.viewRef.getChildCount(); i++) {
                View clip = track.viewRef.getChildAt(i);
                if (clip.getTag() instanceof Clip) {
                    Clip data = (Clip) clip.getTag();

                    TrackFrameLayout.LayoutParams params = new TrackFrameLayout.LayoutParams(
                            (int) (data.duration * pixelsPerSecond),
                            TRACK_HEIGHT - 4);
                    //params.leftMargin = (int) (centerOffset + data.startTime * pixelsPerSecond);
                    //params.topMargin = 4;\
                    clip.setX(getTimeInX(data.startTime));
                    clip.setLayoutParams(params);
                    if (clip instanceof ImageGroupView) ((ImageGroupView) clip).getWaveformBand().invalidate(); // new width / trim
                }
                if(clip.getTag(R.id.transition_knot_tag) instanceof TransitionClip) {
                    TransitionClip data = (TransitionClip) clip.getTag(R.id.transition_knot_tag);
                    Clip data2 = (Clip) clip.getTag(R.id.clip_knot_tag);

                    clip.setX(getTimeInX(data2.duration) - (clip.getWidth() / 2));
                    //clip.setX(getTimeInX(data.time));
                }
                if(clip.getTag(R.id.keyframe_knot_tag) instanceof Keyframe) {
                    Keyframe data = (Keyframe) clip.getTag(R.id.keyframe_knot_tag);
                    Clip data2 = (Clip) clip.getTag(R.id.clip_knot_tag);

                    clip.setX(getTimeInX(data.getGlobalTime(data2)));
                }
            }
        }
    }
    private void updateEndSpacers()
    {
        for (Track track : timeline.tracks) {
            updateEndSpacer(track);
        }
    }

    private void updateTimelineZoom() {
        if (timelineScroll != null) timelineScroll.post(this::updateVisualsWindow);   // other clips are on screen at the new zoom
        updateRulerEfficiently();
        boolean rulerChanged = false;
        if(changedRulerInterval != currentRulerInterval)
        {
            currentRulerInterval = changedRulerInterval;
            rulerChanged = true;
            updateRuler(timeline.duration, currentRulerInterval);
        }

        updateClipLayouts();
        updateCurrentClipEnd(false);
        //updateEndSpacers(); // updateCurrentClipEnd did it
        //updateEndSpacers(); // Optional: recalculate based on new width

        // Let playhead froze when scrolling
        setCurrentTime(currentTimeBeforeScrolling);


        //Todo: Still resource-intensive, recode it by cache the created thumbnail, then insert/remove accordingly.
        if(rulerChanged)
        {
            for (Track track : timeline.tracks) {
                for (Clip clip : track.clips) {
                    //clip.viewRef.setFilledImageBitmap(combineThumbnails(extractThumbnail(this, clip.filePath, clip.type)));
                }
            }
        }
    }
    private void addTransitionBridge(Clip clipA, Clip clipB, float transitionDuration)
    {
        //if (clipA.startTime + clipA.duration == clipB.startTime)
        {
            // If null then define new transition, else keep the transition from the clip.
            if(clipA.endTransition == null)
            {
                clipA.endTransition = new TransitionClip(clipA, clipB, transitionDuration);
            }

            if(clipA.transitionKnotViewRef.getParent() instanceof TrackFrameLayout && clipA.viewRef.getParent() instanceof TrackFrameLayout)
                if(clipA.transitionKnotViewRef.getParent() != clipA.viewRef.getParent()) {
                    clipA.forceAddTransitionKnotToTrack((TrackFrameLayout) clipA.viewRef.getParent());
                }
            clipA.transitionKnotRoom = clipB.duration;
            clipA.setEndTransitionEnabled(true);

            //addTransitionBridgeUi(clipA.endTransition, clipA);
        }

    }
//    private void addTransitionBridgeUi(TransitionClip transitionClip, Clip clip)
//    {
//        addKnotTransition(transitionClip, clip);
//    }





    private void selectingClip(Clip selectedClip)
    {
        selectingClip(selectedClip, true);
    }

    /**
     * @param movePlayhead false when a clip gets selected as a side effect (grabbing it to drag, a paste), so the
     *                     playhead stays where it is.
     */
    private void selectingClip(Clip selectedClip, boolean movePlayhead)
    {
        selectingClip(selectedClip, movePlayhead, true);
    }

    /**
     * @param wholeGroup true: a clip that belongs to a group selects / toggles the whole group (see {@link #selectingGroupOf});
     *                   false: only this clip (loops that already list every clip, the multi-select switch).
     */
    private void selectingClip(Clip selectedClip, boolean movePlayhead, boolean wholeGroup)
    {
        if (wholeGroup) {
            List<Clip> members = ClipGrouping.membersOf(selectedClip, timeline.getAllClips(), gc -> gc.groupId);
            if (members.size() > 1) {
                selectingGroupOf(selectedClip, members, movePlayhead);
                return;
            }
        }
        if(getClipSelectMultiple())
        {
            // In multi-select a tap toggles the clip in or out of the selection (the Ctrl/Cmd+click of desktop).
            this.selectedClip = null;
            if(selectedClips.contains(selectedClip))
            {
                selectedClips.remove(selectedClip);
                selectedClip.deselect();
                if(lastPickedClip == selectedClip)
                    lastPickedClip = selectedClips.isEmpty() ? null : selectedClips.get(selectedClips.size() - 1);
                if(selectedClips.isEmpty())
                    toolbarClips.setVisibility(View.GONE);
            }
            else
            {
                selectedClips.add(selectedClip);
                selectedClip.select();
                lastPickedClip = selectedClip;
                toolbarClip.setVisibility(View.GONE);
                toolbarClips.setVisibility(View.VISIBLE);
            }
            refreshPrimaryHandles();
        }
        else {
            deselectingClip();

            if(this.selectedClip != null && this.selectedClip == selectedClip){
                this.selectedClip = null;
            }
            else {
                Track clipTrack = timeline.getTrackFromClip(selectedClip);
                if(this.selectedTrack == null || this.selectedTrack != clipTrack)
                    selectingTrack(clipTrack);

                selectedClip.select();
                this.selectedClip = selectedClip;
                toolbarClip.setVisibility(View.VISIBLE);
                toolbarClips.setVisibility(View.GONE);
                refreshDetachAudioButton();

                // TODO: Still reappear when interacting other the second time
                // Hide all transition knots cleanly to declutter when focusing a clip
                for (Track track : timeline.tracks) {
                    for (Clip clip : track.clips) {
                        if (clip.transitionKnotViewRef != null) {
                            clip.transitionKnotViewRef.setVisibility(View.GONE);
                        }
                    }
                }
            }
            if(movePlayhead && currentTime < selectedClip.startTime)
                setCurrentTime(selectedClip.startTime);
            refreshKeyframeKnotHighlight();
        }
        if (maskController != null) maskController.onSelectionChanged();
        if (chromaController != null) chromaController.onSelectionChanged();
        if (motionController != null) motionController.onSelectionChanged();
        if (speedPanel != null) speedPanel.onSelectionChanged();
        if (colorPanel != null) colorPanel.onSelectionChanged();
        if (audioEditSpecificAreaScreen != null) audioEditSpecificAreaScreen.onSelectionChanged();
        if (looksPanel != null) looksPanel.onSelectionChanged();
        refreshJoinButton();

        if(timelineRenderer != null) timelineRenderer.refreshGizmo();
    }
    private void selectingTrack(Track selectedTrack)
    {
        deselectingTrack();

        if(selectedTrack == null) {
            deselectingClip();
            this.selectedClip = null;
            return;
        }
        if(this.selectedTrack != null && this.selectedTrack == selectedTrack){
            this.selectedTrack = null;
            deselectingClip();
            this.selectedClip = null;
        }
        else {
            deselectingClip();
            this.selectedClip = null;
            selectedTrack.select();
            this.selectedTrack = selectedTrack;
            toolbarTrack.setVisibility(View.VISIBLE);
            refreshMuteButton();
        }
    }
    private void selectingKnot(TransitionClip selectedKnot)
    {
        this.selectedKnot = selectedKnot;
        refreshTransitionKnotLooks();
    }
    /** After another knot was chosen, or the style of a transition changed. */
    private void refreshTransitionKnotLooks()
    {
        for (Track track : timeline.tracks) for (Clip clip : track.clips) clip.refreshTransitionKnotLook();
    }
    public void deselectingClip()
    {
        toolbarClip.setVisibility(View.GONE);
        toolbarClips.setVisibility(View.GONE);
//        if(getClipSelectMultiple())
        selectedClips.clear();
        lastPickedClip = null;

        for (Track track : timeline.tracks) {
            for (Clip clip : track.clips) {
                clip.deselect();
                if (clip.transitionKnotViewRef != null) {
                    clip.toggleTransitionKnotVisibility(clip.endTransitionEnabled);
                }
            }
        }
        if(timelineRenderer != null) timelineRenderer.refreshGizmo();
    }
    private void deselectingTrack()
    {
        toolbarTrack.setVisibility(View.GONE);
        for (Track track : timeline.tracks) {
            track.deselect();
        }
    }




    private void refreshPreviewClip()
    {
        //FFmpegEdit.generatePreviewVideo(this, timeline, settings, properties, this::reloadPreviewClip);
    }


    // Native Android user only
    private static List<Bitmap> extractThumbnail(Context context, String filePath, Clip clip)
    {
        return extractThumbnail(context, filePath, clip, -1);
    }
    private static List<Bitmap> extractThumbnail(Context context, String filePath, Clip clip, int frameCountOverride)
    {
        List<Bitmap> thumbnails = new ArrayList<>();
        if(clip.type == null)
            clip.type = ClipType.EFFECT;
        Drawable drawable = ResourcesCompat.getDrawable(context.getResources(), R.drawable.ic_launcher_background, null);
        switch (clip.type)
        {
            case VIDEO:
                try {
                    MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                    retriever.setDataSource(filePath);

                    long durationMs = (long) (clip.duration * 1000);
                    int frameCount = frameCountOverride;
                    // Every 1s will have a thumbnail
                    // Math.ceil will make sure 0.1 will be 1, and clamp to 1 using Math.max to make sure not 0 or below
                    // TODO: Convert it to other thread in order to prevent lag
                    if(frameCountOverride == -1) frameCount = (int) Math.max(1, Math.ceil((double) durationMs / 1000));
                    int originalWidth = Integer.parseInt(Objects.requireNonNull(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)));
                    int originalHeight = Integer.parseInt(Objects.requireNonNull(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)));

                    int desiredWidth = originalWidth / Constants.SAMPLE_SIZE_PREVIEW_CLIP;
                    int desiredHeight = originalHeight / Constants.SAMPLE_SIZE_PREVIEW_CLIP;

                    for (int i = 0; i < frameCount; i++) {
                        long timeUs = (long) (clip.startClipTrim * 1_000_000) +  ((durationMs * 1000L * i) / frameCount);
                        Bitmap frame;
                        if (android.os.Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                            frame = retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, desiredWidth, desiredHeight);
                        }
                        else {
                            frame = Bitmap.createScaledBitmap(
                                    Objects.requireNonNull(retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)),
                                    desiredWidth, desiredHeight, true);

                        }
                        if (frame != null) {
                            thumbnails.add(frame);
                        }
                    }
                    retriever.release();
                    retriever.close();
                    if (thumbnails.isEmpty()) {
                        // The retriever decoded no frame at all (10-bit / Dolby Vision it can't read, with no preview
                        // proxy to read instead). Callers index the first thumbnail, so never hand back an empty list.
                        drawable.setColorFilter(0x33FF0000, PorterDuff.Mode.SRC_ATOP);
                        thumbnails.add(ImageHelper.createBitmapFromDrawable(drawable));
                    }
                } catch (Exception e) {
                    LoggingManager.LogExceptionToNoteOverlay(context, e);
                    drawable.setColorFilter(0x33FF0000, PorterDuff.Mode.SRC_ATOP);
                    thumbnails.add(ImageHelper.createBitmapFromDrawable(drawable));
                }
                break;
            case IMAGE:
                thumbnails.add(IOImageHelper.LoadFileAsPNGImage(context, filePath, Constants.SAMPLE_SIZE_PREVIEW_CLIP));
                break;
            case TEXT:
                drawable.setColorFilter(0xAAFF0000, PorterDuff.Mode.SRC_ATOP);
                thumbnails.add(ImageHelper.createBitmapFromDrawable(drawable));
                break;
            case AUDIO:
                // Just the backdrop: the waveform itself is a view drawn at the clip's current width (see loadClipVisuals),
                // not a bitmap here, which was capped at 4096 px and stretched when zooming.
                thumbnails.add(ImageHelper.createSolidColorBitmap(100, 100, 0xFF0D1B2A));
                break;
            case EFFECT:
                drawable.setColorFilter(0xAAFFFF00, PorterDuff.Mode.SRC_ATOP);
                thumbnails.add(ImageHelper.createBitmapFromDrawable(drawable));
                break;

        }


        return thumbnails;

    }

    /**
     * The clip's thumbnail strip (its frames side by side). Runs on a background thread. A video clip's sound is NOT part of it
     * any more: baked into this bitmap the waveform was stretched with it when zooming (see {@link #loadClipVisuals}).
     */
    private Bitmap thumbnailStrip(Clip clip)
    {
        try {
            // Only picture / sound clips have a file behind them; an effect, text or 3D clip has none (its thumbnail is a tint).
            boolean hasFile = clip.type == ClipType.VIDEO || clip.type == ClipType.IMAGE || clip.type == ClipType.AUDIO;
            String path = hasFile ? clip.getAbsoluteVideoSourcePath(properties, settings.isUseProxyPreview()) : "";
            return combineThumbnails(extractThumbnail(this, path, clip));
        } catch (Exception | OutOfMemoryError e) {
            // Whatever goes wrong, the caller (a background thread) must still get a bitmap: without one the clip's loading
            // circle never stops and the drag ghost, which copies that bitmap, is invisible.
            return ImageHelper.createSolidColorBitmap(100, 100, 0xFF333333);
        }
    }

    /** What a clip's waveform view asks on every draw: its length, which source second plays where (trim + speed), the volume heard. */
    private WaveformBandView.Window waveformWindow(Clip clip)
    {
        return new WaveformBandView.Window() {
            @Override public float durationSeconds() { return clip.duration; }
            @Override public float sourceSecondsAt(float localSeconds) {
                if (clip.playsBackwards()) {
                    // reversed: the clip starts at the source's used END and plays back towards its start
                    return Math.max(0f, (clip.originalDuration - clip.endClipTrim) - (float) clip.timeMap().sourceOffset(localSeconds));
                }
                return clip.startClipTrim + (float) clip.timeMap().sourceOffset(localSeconds); // speed 1: just the trim + local time
            }
            @Override public float gainAtLocal(float localSeconds) {
                return clip.volumeGainAt(clip.startTime + localSeconds);
            }
        };
    }

    /** Redraws a clip's waveform after something it depends on (volume, speed) changed. */
    private void refreshClipWaveform(Clip clip)
    {
        if (clip != null && clip.viewRef != null && clip.viewRef.getWaveformBand() != null)
            clip.viewRef.getWaveformBand().invalidate();
    }

    /** The height of a video clip's waveform band, as a share of the clip's height (like iOS). */
    private static final float WAVEFORM_BAND_HEIGHT_SHARE = 0.3f;

    /**
     * Fills a clip's view on a background thread: its thumbnail strip, then its sound as a waveform (a thin band on video clips, the whole clip on audio clips). The band
     * is a view that draws itself from the decoded loudness at the clip's current width, so zooming a long video no longer
     * stretches it and nothing is regenerated on zoom. A video without an audio track just has no band.
     */
    // ── Clip visuals, loaded as they come on screen ─────────────────────────────
    // Every clip used to start its own thread at once (a project of 2000 clips: 2000 threads decoding video and audio together,
    // and never shut down). Now the clips wait in a list and two workers take the ones on screen (and a screen either side),
    // nearest the middle first; scrolling / zooming brings the others in turn. A clip nobody scrolls to costs nothing.

    private final Object visualsLock = new Object();
    /** Clip views waiting for their thumbnails / waveform, in the order they were asked for. */
    private final java.util.LinkedHashMap<ImageGroupView, Clip> pendingVisuals = new java.util.LinkedHashMap<>();
    private final ExecutorService visualsPool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "clip-visuals");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private int visualsRunning;
    /** The stretch of the timeline (seconds) whose clips may load now: what is on screen and a screen either side. UI thread writes. */
    private volatile float visualsFromSec = 0f, visualsToSec = 60f, visualsCenterSec = 0f;

    /** Asks for the clip's thumbnails / waveform; they are made when the clip is near the screen. */
    private void loadClipVisuals(Clip clip, ImageGroupView view)
    {
        if (clip.type != ClipType.VIDEO && clip.type != ClipType.IMAGE && clip.type != ClipType.AUDIO) {
            // A text / effect / 3D clip has no file: its tint is shared and shown at once (no worker, no loading circle).
            view.setFilledImageBitmap(tintBitmapFor(clip));
            return;
        }
        // Waiting (maybe far off screen) shows no spinner: a thousand animating spinners nobody sees cost frames. The worker shows it.
        view.hideLoading();
        synchronized (visualsLock) {
            pendingVisuals.remove(view);
            pendingVisuals.put(view, clip);
        }
        pumpClipVisuals();
    }

    /** The timeline scrolled or zoomed: which clips are near the screen now. UI thread. */
    private void updateVisualsWindow()
    {
        if (timelineScroll == null || pixelsPerSecond <= 0) return;
        int width = timelineScroll.getWidth() > 0 ? timelineScroll.getWidth() : getResources().getDisplayMetrics().widthPixels;
        float left = (timelineScroll.getScrollX() - centerOffset) / (float) pixelsPerSecond;
        float span = width / (float) pixelsPerSecond;
        visualsFromSec = left - span;
        visualsToSec = left + 2 * span;
        visualsCenterSec = left + span / 2f;
        pumpClipVisuals();
    }

    /** Starts workers on the waiting clips that are near the screen, nearest the middle first (any thread). */
    private void pumpClipVisuals()
    {
        while (true) {
            final Clip clip;
            final ImageGroupView view;
            synchronized (visualsLock) {
                if (visualsRunning >= 2 || pendingVisuals.isEmpty()) return;
                float from = visualsFromSec, to = visualsToSec, center = visualsCenterSec;
                ImageGroupView best = null;
                float bestDistance = Float.MAX_VALUE;
                for (java.util.Map.Entry<ImageGroupView, Clip> e : pendingVisuals.entrySet()) {
                    Clip c = e.getValue();
                    float start = c.startTime, end = c.startTime + c.duration;
                    if (end < from || start > to) continue;                     // far from the screen: later
                    float distance = center < start ? start - center : (center > end ? center - end : 0f);
                    if (distance < bestDistance) { bestDistance = distance; best = e.getKey(); }
                }
                if (best == null) return;
                view = best;
                clip = pendingVisuals.remove(best);
                visualsRunning++;
            }
            try {
                visualsPool.execute(() -> {
                    try {
                        // The clip was deleted, or its view replaced, meanwhile: nothing to fill.
                        if (clip.viewRef == null || clip.viewRef == view) makeClipVisuals(clip, view);
                    } finally {
                        synchronized (visualsLock) { visualsRunning--; }
                        pumpClipVisuals();
                    }
                });
            } catch (java.util.concurrent.RejectedExecutionException closed) {
                synchronized (visualsLock) { visualsRunning--; }
                return;
            }
        }
    }

    /** One tint bitmap per kind of file-less clip, shared by every such clip (each used to make its own from the launcher art). */
    private final java.util.Map<ClipType, Bitmap> tintBitmaps = new java.util.EnumMap<>(ClipType.class);

    private Bitmap tintBitmapFor(Clip clip)
    {
        ClipType type = clip.type == null ? ClipType.EFFECT : clip.type;
        synchronized (tintBitmaps) {
            Bitmap b = tintBitmaps.get(type);
            if (b == null) {
                b = thumbnailStrip(clip);
                tintBitmaps.put(type, b);
            }
            return b;
        }
    }

    /** The work of {@link #loadClipVisuals}, on a worker thread. */
    private void makeClipVisuals(Clip clip, ImageGroupView view)
    {
        view.post(view::showLoading);   // setFilledImageBitmap hides it again
        {
            Bitmap strip = thumbnailStrip(clip);
            view.post(() -> view.setFilledImageBitmap(strip));
            if (clip.type == ClipType.AUDIO) {
                try {
                    String audioPath = clip.getAbsolutePreviewPath(properties, Constants.DEFAULT_PREVIEW_CLIP_VIDEO_EXTENSION);
                    AudioUtils.WaveformLevels sound = AudioUtils.decodeWaveformLevels(audioPath, clip);
                    view.post(() -> view.setAudioWaveform(sound.levels, sound.startSec, sound.spanSec,
                            waveformWindow(clip),
                            thumbnailAudioBarWidth, thumbnailAudioBarGap));
                } catch (Exception | OutOfMemoryError e) {
                    // Couldn't decode: a tinted placeholder, as before
                    view.post(() -> view.setFilledImageBitmap(ImageHelper.createSolidColorBitmap(100, 100, 0xFF1565C0)));
                }
                return;
            }
            if (clip.type != ClipType.VIDEO) return;
            try {
                AudioUtils.WaveformLevels sound = AudioUtils.decodeWaveformLevels(clip.getAbsolutePath(properties), clip);
                // The band reads the clip's trim, speed and volume on every draw: no new decode when they change.
                view.post(() -> view.setWaveform(sound.levels, sound.startSec, sound.spanSec,
                        waveformWindow(clip),
                        Math.round(TRACK_HEIGHT * WAVEFORM_BAND_HEIGHT_SHARE), thumbnailAudioBarWidth, thumbnailAudioBarGap));
            } catch (Exception | OutOfMemoryError e) {
                // No audio track (or it couldn't be decoded): the clip just has no waveform band.
            }
        }
    }

    private static Bitmap combineThumbnails(List<Bitmap> frames)
    {
        frames.removeIf(java.util.Objects::isNull); // a frame that failed to decode is skipped
        if (frames.isEmpty()) return ImageHelper.createSolidColorBitmap(100, 100, 0xFF333333);
        int totalWidth = frames.size() * frames.get(0).getWidth();
        int height = frames.get(0).getHeight();

        Bitmap combined = Bitmap.createBitmap(totalWidth, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(combined);

        int x = 0;
        for (Bitmap bmp : frames) {
            canvas.drawBitmap(bmp, x, 0, null);
            x += bmp.getWidth();
        }

        return combined;
    }




    // End Native Android




    public static int previewToRenderConversionX(float previewX, float renderResolutionX)
    {
        return (int) previewX;
    }
    public static int previewToRenderConversionY(float previewY, float renderResolutionY)
    {
        return (int) previewY;
    }

    public static int renderToPreviewConversionX(float renderX, float renderResolutionX)
    {
        return (int) renderX;
    }
    public static int renderToPreviewConversionY(float renderY, float renderResolutionY)
    {
        return (int) renderY;
    }

    // TODO: Using the same ratio system like below because multiplication and division is in the same order, no plus and subtract
    //  the matrix of the preview clip are not using the previewAvailable ratio system yet, so 1366 width
    //  in the 1080px screen the movement will be jittered

    public static float previewToRenderConversionScalingX(float clipScaleX, float renderResolutionX)
    {
        return clipScaleX;
    }
    public static float previewToRenderConversionScalingY(float clipScaleY, float renderResolutionY)
    {
        return clipScaleY;
    }

    public static float renderToPreviewConversionScalingX(float clipScaleX, float renderResolutionX)
    {
        return clipScaleX;
    }
    public static float renderToPreviewConversionScalingY(float clipScaleY, float renderResolutionY)
    {
        return clipScaleY;
    }

    public static float getRenderRatio(float previewAvailable, float renderResolution)
    {
        return 1f;
    }

    // TODO: For the scaling. When passing the previewAvailableWidth/Height. We get
    //  the previewAvailable / renderResolution for the ratio. And we divide the render scale by the ratio to
    //  get the preview












    public static class Timeline implements Serializable, UnknownKeysHolder {

        /** Keys of this object's JSON that this build has no field for (another platform's), kept across a save. See ProjectGson. */
        private transient JsonObject unknownKeys;
        @Override public JsonObject getUnknownKeys() { return unknownKeys; }
        @Override public void setUnknownKeys(JsonObject keys) { unknownKeys = keys; }
        @Expose
        public List<Track> tracks = new ArrayList<>();
        @Expose
        public float duration;

        public void addTrack(Track track) {
            track.timelineIndex = tracks.size();
            tracks.add(track);
        }

        public void removeTrack(Track track) {
            tracks.remove(track);
            reloadTrackIndex();
        }

        public void reloadTrackIndex() {
            for (int i = 0; i < tracks.size(); i++) {
                tracks.get(i).timelineIndex = i;
                for (Clip clip : tracks.get(i).clips) {
                    clip.trackIndex = i;
                    // The transition at the end of a clip carries its own copy of the track number, and the
                    // knot code finds its track by it: keep it in step, or a reorder points knots at the wrong track.
                    if (clip.endTransition != null) clip.endTransition.trackIndex = i;
                }
            }
        }
        /**
         * Reassign keyframe into the current timeline in respect of framePerSecond
         * @param framePerSecond
         */
        public void reassignClips(int framePerSecond) {
            if (framePerSecond <= 0) return;

            for (Track track : tracks) {
                track.reassignClips(framePerSecond);
            }
        }

        public List<Clip> getClipsAtCurrentTime(float playheadTime) {
            List<Clip> clips = new ArrayList<>();
            for (Track track : tracks) {
                for (Clip clip : track.clips) {
                    if (playheadTime >= clip.startTime && playheadTime < clip.startTime + clip.duration) {
                        clips.add(clip);
                    }
                }
            }
            return clips; // No clip at this time
        }

        public void recalculateDuration() {
            float max = 0f;
            for (Track track : tracks) {
                float endTime = track.getTrackEndTime();
                if (endTime > max) {
                    max = endTime;
                }
                track.sortClips();
            }
            duration = max;
        }
        public Track getTrackFromClip(Clip selectedClip) {
            for (Track track : tracks) {
                if(track.clips.contains(selectedClip))
                    return track;
            }
            return null;
        }



        /** What each project's preview.png was last made from, so a save does not decode the same frame again. */
        private static final java.util.Map<String, String> PREVIEW_MADE_FROM = new java.util.concurrent.ConcurrentHashMap<>();
        private static final java.util.Set<String> SIZE_PENDING = java.util.concurrent.ConcurrentHashMap.newKeySet();
        private static final ExecutorService PROJECT_BOOKKEEPING = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "project-size");
            t.setDaemon(true);
            return t;
        });

        private static void scheduleProjectSize(Context appContext, MainAreaScreen.ProjectData data)
        {
            if (!SIZE_PENDING.add(data.getProjectPath())) return;   // one already waiting covers this save too
            PROJECT_BOOKKEEPING.execute(() -> {
                SIZE_PENDING.remove(data.getProjectPath());
                try {
                    data.setProjectSize(IOHelper.getFileSize(appContext, data.getProjectPath()));
                    data.savePropertiesAtProject(appContext);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
        }

        /** Writes projects in the background, one after the other. */
        static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> new Thread(r, "project-writer"));
        private static final java.util.concurrent.atomic.AtomicLong SNAPSHOTS = new java.util.concurrent.atomic.AtomicLong();
        /** The newest snapshot each project's files were written from; also the lock around writing them. */
        private static final java.util.Map<String, Long> WRITTEN = new java.util.HashMap<>();

        public static boolean saveTimeline(Context context, Timeline timeline, MainAreaScreen.ProjectData data, VideoSettings settings)
        {
            boolean worked = snapshot(timeline, data, settings).write(context);
            LiveEditing.projectSaved(timeline);
            return worked;
        }

        /** What a project's files will hold: taken on the main thread, where it is edited, and written on any. */
        static final class Snapshot {
            private final long number = SNAPSHOTS.incrementAndGet();
            private final MainAreaScreen.ProjectData data;
            private final String timeline, settings;
            private final Clip first;

            Snapshot(MainAreaScreen.ProjectData data, String timeline, String settings, Clip first) {
                this.data = data;
                this.timeline = timeline;
                this.settings = settings;
                this.first = first;
            }

            String content() { return timeline + settings; }

            /** False: the files couldn't be written. */
            boolean write(Context context) {
                String folder = data.getProjectPath();
                synchronized (WRITTEN) {
                    Long newest = WRITTEN.get(folder);
                    if (newest != null && newest > number) return true;     // something newer is in the files already
                    if (!IOHelper.writeWholeFile(context, IOHelper.CombinePath(folder, Constants.DEFAULT_TIMELINE_FILENAME), timeline)) return false;
                    if (!IOHelper.writeWholeFile(context, IOHelper.CombinePath(folder, Constants.DEFAULT_VIDEO_SETTINGS_FILENAME), settings)) return false;
                    WRITTEN.put(folder, number);
                    data.savePropertiesAtProject(context);
                    if (first != null) writePreview(context, first);
                }
                // The folder size (a walk over every file of the project) is for the project list: worked out in the background,
                // once for a burst of saves, then written to project.properties.
                scheduleProjectSize(context.getApplicationContext(), data);
                return true;
            }

            private void writePreview(Context context, Clip nearestClip) {
                // Every save decoded a frame and wrote preview.png on the UI thread: now only when it would be a different picture.
                String previewPath = IOHelper.CombinePath(data.getProjectPath(), "preview.png");
                String sourcePath = nearestClip.getAbsolutePreviewPath(data, Constants.DEFAULT_PREVIEW_CLIP_VIDEO_EXTENSION);
                String wanted = sourcePath + "@" + nearestClip.type + "@" + nearestClip.startClipTrim;
                if (!wanted.equals(PREVIEW_MADE_FROM.get(data.getProjectPath())) || !new java.io.File(previewPath).exists()) {
                    List<Bitmap> previewFrames = extractThumbnail(context, sourcePath, nearestClip, 1);
                    // A clip whose frame can't be read (unsupported format) leaves the project's preview.png as it was.
                    if (!previewFrames.isEmpty() && previewFrames.get(0) != null) {
                        IOImageHelper.SaveFileAsPNGImage(context, previewPath, previewFrames.get(0), 25);
                        PREVIEW_MADE_FROM.put(data.getProjectPath(), wanted);
                    }
                }
            }
        }

        static Snapshot snapshot(Timeline timeline, MainAreaScreen.ProjectData data, VideoSettings settings)
        {
            float max = 0;
            for (Track trackCpn : timeline.tracks) {
                float endTime = trackCpn.getTrackEndTime();
                if(endTime > max) max = endTime;

                trackCpn.sortClips();
            }
            timeline.duration = max;

            Clip nearestClip = null;
            for (Track trackCpn : timeline.tracks) {
                for (Clip c : trackCpn.clips)
                {
                    nearestClip = c;
                    break;
                }
                if(nearestClip != null) break;
            }
            data.setProjectTimestamp(new Date().getTime());
            data.setProjectDuration((long) (timeline.duration * 1000));
            return new Snapshot(data, GsonHelper.createExposeOnlyGson().toJson(timeline), settings.toFile(), nearestClip);
        }
        public static Timeline loadRawTimeline(Context context, MainAreaScreen.ProjectData data)
        {
            String json = IOHelper.readFromFile(context, IOHelper.CombinePath(data.getProjectPath(), Constants.DEFAULT_TIMELINE_FILENAME));
            return ProjectGson.forLoad().fromJson(json, Timeline.class);
        }
        public static Timeline loadTimeline(Context context, EditingActivity instance, MainAreaScreen.ProjectData data)
        {
            return loadTimeline(context, instance, loadRawTimeline(context, data));
        }
        public static Timeline loadTimeline(Context context, EditingActivity instance, Timeline timeline)
        {
            if(timeline == null) return new Timeline();
            for (Track track : timeline.tracks) {
                instance.loadExistingTrack(track);
            }
            timeline.reloadTrackIndex();


            return timeline;
        }

        public int getAllClipCount() {
            int clipCount = 0;
            for (EditingActivity.Track track : tracks) {
                clipCount += track.clips.size();
            }
            return clipCount;
        }
        public List<Clip> getAllClips() {
            List<Clip> all = new ArrayList<>();
            for (Track track : tracks) {
                all.addAll(track.clips);
            }
            return all;
        }
        public Clip[] getStreamOfClip() {
            Clip[] clips = new Clip[getAllClipCount()];
            int i = 0;
            for (EditingActivity.Track track : tracks) {
                for (Clip clip : track.clips) {
                    clips[i] = clip;
                    i++;
                }
            }
            return clips;
        }

        public int getAllReplacementClipCount() {
            return getAllClipCount() - getLockedForTemplateClip().length;
        }

        public Clip[] getLockedForTemplateClip() {
            List<Clip> clips = new ArrayList<>();
            for (EditingActivity.Clip clip : getStreamOfClip()) {
                if(clip.isLockedForTemplate())
                {
                    clips.add(clip);
                }
            }

            return clips.toArray(new Clip[0]);
        }
    }

    public static class Track implements Serializable, UnknownKeysHolder {

        /** Keys of this object's JSON that this build has no field for (another platform's), kept across a save. See ProjectGson. */
        private transient JsonObject unknownKeys;
        @Override public JsonObject getUnknownKeys() { return unknownKeys; }
        @Override public void setUnknownKeys(JsonObject keys) { unknownKeys = keys; }
        @Expose
        public int timelineIndex;
        @Expose
        public List<Clip> clips = new ArrayList<>();

        /** The track's sound is off in the preview and in the export (Desktop: track.muted). Missing in older projects = false. */
        @Expose
        public boolean muted;

        //Not serializing
        public transient TrackFrameLayout viewRef;



        public Track(TrackFrameLayout viewRef) {
            this.viewRef = viewRef;
        }
        public Track() {
        }

        public void addClip(Clip clip) {
            clip.trackIndex = timelineIndex;
            clips.add(clip);
        }

        public void removeClip(Clip clip) {
            clips.remove(clip);
        }
        public void sortClips()
        {
            clips.sort((o1, o2) -> (Float.compare(o1.startTime, o2.startTime)));
        }

        public float getTrackEndTime() {
            float max = 0f;
            for (Clip clip : clips) {
                float end = clip.startTime + clip.duration;
                if (end > max) max = end;
            }
            return max;
        }

        public void reassignClips(int framePerSecond) {
            if (framePerSecond <= 0) return;

            for (Clip clip : clips) {
                clip.setStartTime(clip.getStartTime(), framePerSecond);
                clip.snapEndToFrame(framePerSecond); // the end too, or a trimmed clip ends between frames and leaves a gap
            }
        }
        public List<Clip> getClipsAtCurrentTime(float playheadTime) {
            List<Clip> clipsSelected = new ArrayList<>();
            for (Clip clip : clips) {
                if (playheadTime >= clip.startTime && playheadTime < clip.startTime + clip.duration) {
                    clipsSelected.add(clip);
                }
            }
            return clipsSelected; // No clip at this time
        }

        public void select() {
            viewRef.setBackgroundColor(0xFFAAAAAA);
        }
        public void deselect() {
            viewRef.setBackgroundColor(0xFF222222);
        }

        public void clearTransition() {
            for (Clip clip : clips) {
                clip.endTransition = null;
            }
            removeTransitionUi();
        }
        public void disableTransitions() {
            for (Clip clip : clips) {
                clip.setEndTransitionEnabled(false);
            }
            removeTransitionUi();
        }

        public void removeTransitionUi() {

            for (int i = 0; i < viewRef.getChildCount(); i++) {
                View targetView = viewRef.getChildAt(i);

                if (targetView != null && targetView.getTag(R.id.transition_knot_tag) != null) {
                    viewRef.removeView(targetView);
                    break;
                }
            }
        }



        public void delete(Timeline timeline, ViewGroup trackContainer, ViewGroup trackInfo, EditingActivity activity) {
            activity.deselectingTrack();

            timeline.removeTrack(timeline.tracks.get(timelineIndex));

            // Lower the higher indexes track by 1 to fill up the remove one.
            // When removed, trackIndex element become the next element
            List<Track> tracks = timeline.tracks;
            for (int i = timelineIndex; i < tracks.size(); i++) {
                Track higherTrack = tracks.get(i);
                higherTrack.timelineIndex--;
                // Change trackIndex for Clip as well
                for (Clip clip : higherTrack.clips) {
                    clip.trackIndex = higherTrack.timelineIndex;
                }
            }

            trackContainer.removeView(viewRef);

            // Since the track #n is following the pattern, we just need to delete the last track # text and it does the job
            // -1 for the count to index, like count is 4 but index should be 3
            // -1 for the index for the button
            trackInfo.removeView(trackInfo.getChildAt(trackInfo.getChildCount() - 2));

            // Decrease the trackIndex from the global scope
            activity.trackCount--;
        }

    }
        public static class AnimationClip implements Serializable, UnknownKeysHolder {

            /** Keys of this object's JSON that this build has no field for (another platform's), kept across a save. See ProjectGson. */
            private transient JsonObject unknownKeys;
            @Override public JsonObject getUnknownKeys() { return unknownKeys; }
            @Override public void setUnknownKeys(JsonObject keys) { unknownKeys = keys; }
            @Expose
            public String type;
            @Expose
            public float duration;
            /** How hard the animation plays: 1 = as designed, 0 = no effect, 2 = twice as far from neutral. A keyframed strength
             *  (ValueType.AnimInStrength / AnimOutStrength) overrules it. Old JSON has none: 1. */
            @Expose
            public float strength = 1f;

            public AnimationClip(String type, float duration) {
                this.type = type;
                this.duration = duration;
            }

            public AnimationClip(AnimationClip other) {
                copyUnknownKeysFrom(other);
                if (other != null) {
                    this.type = other.type;
                    this.duration = other.duration;
                    this.strength = other.strength;
                } else {
                    this.type = "none";
                    this.duration = 0.5f;
                }
            }
        }

    public static class Clip implements Serializable, UnknownKeysHolder {

        /** Keys of this object's JSON that this build has no field for (another platform's), kept across a save. See ProjectGson. */
        private transient JsonObject unknownKeys;
        @Override public JsonObject getUnknownKeys() { return unknownKeys; }
        @Override public void setUnknownKeys(JsonObject keys) { unknownKeys = keys; }

        /**
         * A TEXT clip last saved by the desktop port has its look in flat keys (textColor, textBold, ...) and no
         * "textStyle": build the style from them. See TextStyleInterop.
         */
        /**
         * Clip masks (iOS and desktop key "masks", see ClipMask), combined in order by each mask's mode: they limit where the clip
         * is visible, and each has its own keyframes. Not loaded by the project loader but parsed here, so a mask that can't be
         * read never costs the clip: it stays in the clip's unknown keys, untouched, and the clip just has no masks on this side.
         * Null (never an empty list) = no mask.
         */
        public transient List<ClipMask> masks;

        /** True when the clip has at least one mask. */
        public boolean hasMasks() {
            return masks != null && !masks.isEmpty();
        }

        // The editor hands the timeline to the export screen in an Intent, which is Java serialization, and that skips transient
        // fields: carry the masks and the other platform's unknown keys along, or an exported video would have no masks.
        private void writeObject(java.io.ObjectOutputStream out) throws java.io.IOException {
            out.defaultWriteObject();
            out.writeObject(masks == null ? null : new ArrayList<>(masks));
            out.writeObject(getUnknownKeys() == null ? null : getUnknownKeys().toString());
        }

        @SuppressWarnings("unchecked")
        private void readObject(java.io.ObjectInputStream in) throws java.io.IOException, ClassNotFoundException {
            in.defaultReadObject();
            try {
                masks = (List<ClipMask>) in.readObject();
                String unknown = (String) in.readObject();
                if (unknown != null) setUnknownKeys(com.google.gson.JsonParser.parseString(unknown).getAsJsonObject());
            } catch (java.io.OptionalDataException e) {
                masks = null; // a stream from before clips carried masks
            }
        }

        @Override
        public void onLoaded(JsonObject raw) {
            if (type == ClipType.TEXT && textStyle == null) textStyle = TextStyleInterop.fromDesktopKeys(raw);
            List<ClipMask> loadedMasks = ClipMask.readAllFrom(raw, unknownKeys);
            if (loadedMasks != null) {
                masks = loadedMasks;
                if (unknownKeys != null && unknownKeys.size() == 0) unknownKeys = null;
            }
        }

        /** Writes the desktop port's flat text keys next to "textStyle", so a project saved here still looks right there. */
        @Override
        public void onSaving(JsonObject tree) {
            if (type == ClipType.TEXT) TextStyleInterop.writeDesktopKeys(tree, textStyle != null ? textStyle : TextStyle.DEFAULT);
            // Masks this build couldn't read are still in the tree (as an unknown key) and are left as they are.
            ClipMask.writeAllTo(tree, masks);
        }
        public static final int ELEVATION_HANDLERS = 2;
        public static final int ELEVATION_TRANSITION_KNOT = 1;


        @Expose
        public ClipType type;
        @Expose
        private String clipName;
        @Expose
        public float startTime; // in seconds
        @Expose
        public float duration;  // in seconds
        @Expose
        public float startClipTrim; // in seconds
        @Expose
        public float endClipTrim; // in seconds
        @Expose
        public float originalDuration;  // in seconds
        @Expose
        public int trackIndex;

        @Expose
        public int width;
        @Expose
        public int height;
        /** The size of the picture when the clip's frame (width x height) has another shape and the picture is cut to fill it; 0 = the
         *  frame is the picture's own. See {@link com.vanvatcorporation.doubleclips.FrameFill}. */
        @Expose
        public int mediaWidth;
        @Expose
        public int mediaHeight;

        @Expose
        public String additionalFFmpegCommand;



        @Expose
        public VideoProperties videoProperties;


        @Expose
        public AnimatedProperty keyframes = new AnimatedProperty();

        // FX support (for EFFECT type)
        @Expose
        public EffectTemplate effect; // for EFFECT type
        @Expose
        public String textContent;    // for TEXT type
        @Expose
        public float fontSize;    // for TEXT type
        @Expose
        public TextStyle textStyle; // for TEXT type: colour, outline, font. null = TextStyle.DEFAULT (older projects)
        @Expose
        public String sceneConfig; // for SCENE_3D type
        @Expose
        public String textureClipName; // for SCENE_3D type


        // TODO: End transition for clip later that attached to the end of this clip.
        //  this will make more sense than begin Transition as no one would merge the beginning of the clip and call it a transition.
        //  Save this endTransition alongside with this clip.
        @Expose
        public TransitionClip endTransition = null;
        @Expose
        public boolean endTransitionEnabled = false;

        /**
         * For VIDEO type.
         * When import, check whether the clip has audio or not
         * When export, decide to include audio stream or not to prevent "match no stream" ffmpeg error.
         */
        @Expose
        public boolean isClipHasAudio;    // for VIDEO type

        /**
         * For VIDEO type.
         * Can use this to mute video when export
         */
        @Expose
        public boolean isMute;    // for VIDEO type
        /**
         * Audio effects (see {@link com.vanvatcorporation.doubleclips.AudioFx}); the defaults change nothing and the same keys are
         * written by iOS and Desktop. The two channel volumes are boxed: the project loader builds a clip without running the field
         * initializers, so a missing key must read as "absent" (= 1), never as 0.
         */
        @Expose public float audioGainDb;
        /** -1 (left) ... 1 (right), a balance. */
        @Expose public float audioPan;
        @Expose public Float audioVolumeL;
        @Expose public Float audioVolumeR;
        /** Fade lengths in seconds of the clip's own time. */
        @Expose public float audioFadeIn;
        @Expose public float audioFadeOut;
        /** Peak normalize: when on, {@code audioNormalizeDb} (measured when it was switched on) is added to the gain. Same keys as iOS / Desktop. */
        @Expose public boolean audioNormalize;
        @Expose public float audioNormalizeDb;
        /** Ducking: this clip lowers every other clip's sound by {@code audioDuckDb} (null = -12) while it plays (AudioDuck). */
        @Expose public boolean audioDuck;
        @Expose public Float audioDuckDb;
        /** Noise reduction by {@code audioDenoiseDb} dB (AudioDenoise); 0 = the default. Same keys as Desktop / iOS. */
        @Expose public boolean audioDenoise;
        @Expose public float audioDenoiseDb;
        /** Voice clean-up of a clip's sound (audio or video): "echo", "enhance" or null = off (VoiceCleanup). Same key on Desktop / iOS. */
        @Expose public String voiceCleanup;
        /** Voice filter (VoiceFilter): its id, null = none, and how strong it is (0 ... 1; null = 1). Same keys as Desktop / iOS. */
        @Expose public String voiceFilter;
        @Expose public Float voiceFilterAmount;
        public float voiceFilterAmount() { return voiceFilterAmount == null ? 1f : voiceFilterAmount; }
        /** Pitch shift in semitones (-12 ... 12), the duration kept. */
        @Expose public float audioPitchSemitones;
        /**
         * Whether the clip's speed also changes its pitch (faster = higher, the old varispeed). Boxed: a project saved before this
         * existed has no key and reads as null = true, so it sounds as it always did; a clip made now starts with false.
         */
        @Expose public Boolean audioAdjustPitch;
        @Expose
        public boolean isLockedForTemplate;    // for VIDEO type
        /** TEXT: whoever uses this project as a template may also change the text's font and colour (its words can be changed unless it is locked). */
        @Expose public boolean allowTemplateStyle;
        /**
         * Template group: clips that share one source (the pieces of one split video, one photo used several times) carry the same id
         * ("g1", "g2", ... in order of first appearance; only groups of 2+). Read by the "Use template" screen only, which lets one
         * pick fill the whole group; null = not in a group. Written by iOS; this build keeps and copies it.
         */
        @Expose
        public String templateGroup;
        /**
         * Clips Grouping (same JSON key as Desktop): clips that carry the same id form a group. Selecting one selects all,
         * and they move, copy, cut and delete together. A group needs two or more members; an id nobody else shares means
         * "not grouped" (see ClipGrouping). Not the same thing as {@link #templateGroup}.
         */
        @Expose
        public String groupId;
        @Expose
        public boolean isReverse;    // for VIDEO type
        /**
         * The name (inside Clips/) of the reversed copy of this clip's source file, once it has been made (see ReverseManager).
         * The same JSON key as iOS and Desktop. null = no copy yet (or not reversed).
         */
        @Expose
        public String reversedCopy;
        @Expose
        public boolean removeBackground;
        /** Remove Background's Edge controls (see MaskEdge): feather 0...100, shift -100...100 (shrink / grow), sharpness 0...100. */
        @Expose
        public float removeBackgroundFeather, removeBackgroundShift, removeBackgroundSharpness;

        @Expose
        public AnimationClip inAnimation = null;
        @Expose
        public AnimationClip outAnimation = null;
        @Expose
        public AnimationClip comboAnimation = null;
        /**
         * A text clip's own animations ("Text animations"), apart from its In / Out animation: {@code type} is the id of a
         * SharedPackage.TextAnimation, a loop's {@code duration} is one period. null = none (and every project saved before they existed).
         */
        @Expose
        public AnimationClip textInAnimation, textOutAnimation, textLoopAnimation;

        public AnimationClip textAnimation(ClipAnimation.Direction d) {
            return d == ClipAnimation.Direction.IN ? textInAnimation : d == ClipAnimation.Direction.OUT ? textOutAnimation : textLoopAnimation;
        }

        public void setTextAnimation(ClipAnimation.Direction d, AnimationClip slot) {
            if (d == ClipAnimation.Direction.IN) textInAnimation = slot;
            else if (d == ClipAnimation.Direction.OUT) textOutAnimation = slot;
            else textLoopAnimation = slot;
        }

        /**
         * An effect applied to THIS clip only (CapCut's "Effects" inside a clip), as opposed to an EFFECT clip, which filters
         * every layer below it. Same styles as an effect clip (EffectStyleLoader); the strength is params["intensity"].
         * null = none (and every project saved before this existed).
         */
        @Expose
        public EffectTemplate clipEffect = null;

        /**
         * Colours removed from this clip's picture (the "Background" panel), see {@link ChromaKey}: up to
         * {@link ChromaKey#MAX_KEYS}, a pixel matching any of them goes transparent. Acts on the clip's own picture, before the
         * colour grade and the masks. null / empty = none. Same JSON as desktop ("chromaKeys").
         */
        @Expose
        public List<ChromaKey> chromaKeys = null;

        /**
         * How the clip mixes with what is drawn below it (the Blend panel), see {@link com.vanvatcorporation.doubleclips.ClipBlendMode};
         * null = normal. Same JSON as iOS and Desktop ("blendMode"); effect and audio clips have none.
         */
        @Expose
        public com.vanvatcorporation.doubleclips.ClipBlendMode blendMode = null;

        /**
         * Frame interpolation of this clip (the Motion panel), see {@link ClipOpticalFlow}; null = off. Same JSON as iOS and
         * desktop ("opticalFlow").
         */
        @Expose
        public ClipOpticalFlow opticalFlow = null;
        /** The look that comes and goes with the clip's speed curve (see {@link com.vanvatcorporation.doubleclips.VelocityEffect}): its id, null = none. */
        @Expose public String velocityEffect;
        /** The Adjust panel: colour grading of a video or picture clip. null = none. */
        @Expose public com.vanvatcorporation.doubleclips.ColorGrade colorGrade;
        /** Streaks along the clip's motion (the Motion panel), see {@link ClipMotionBlur}; null = off. Same JSON ("motionBlur"). */
        @Expose
        public ClipMotionBlur motionBlur = null;
        /**
         * The object in a video clip this clip follows (the Motion tracking window), see {@link com.vanvatcorporation.doubleclips.MotionTracking};
         * null = none. Its position / scale keyframes are made from it, so nothing that draws the clip reads this.
         */
        @Expose
        public com.vanvatcorporation.doubleclips.MotionTracking motionTracking = null;

        /** Is this clip's optical flow switched on? */
        public boolean hasOpticalFlow() { return opticalFlow != null && opticalFlow.enabled; }

        /** Is this clip's motion blur switched on? */
        public boolean hasMotionBlur() { return motionBlur != null && motionBlur.enabled; }

        /** Does a chroma key that is switched on key this clip? */
        public boolean hasChromaKeys() {
            if (chromaKeys == null) return false;
            for (ChromaKey k : chromaKeys) if (k != null && k.enabled) return true;
            return false;
        }


        //Not serializing
        public transient View leftHandle, rightHandle;
        public transient ImageView transitionKnotViewRef;
        /** Seconds of the clip after the knot (0 = not known yet). */
        public transient float transitionKnotRoom;
        public transient ImageGroupView viewRef;
        public transient LinearLayout clipPropertiesLinearLayoutGroup;
        public transient ImageView templateLockViewRef, noSoundViewRef, muteViewRef, reverseViewRef, customCommandViewRef;
        public transient HorizontalScrollView timelineScrollViewRef;
        public transient TextView durationText;


        public Clip(String clipName, float startTime, float duration, int trackIndex, ClipType type, boolean isClipHasAudio, int width, int height) {
            this.clipName = clipName;
            this.startTime = startTime;
            this.startClipTrim = 0;
            this.endClipTrim = 0;
            this.duration = duration;
            this.originalDuration = duration;
            this.trackIndex = trackIndex;
            this.type = type;
            this.isClipHasAudio = isClipHasAudio;

            this.width = width;
            this.height = height;

            this.videoProperties = new VideoProperties();
            this.isMute = false;
            this.audioAdjustPitch = Boolean.FALSE;      // a new clip keeps its pitch at any speed
            this.isReverse = false;
            this.removeBackground = false;
            this.removeBackgroundFeather = 0;
            this.removeBackgroundShift = 0;
            this.removeBackgroundSharpness = 0;

            this.inAnimation = new AnimationClip("none", 0.5f);
            this.outAnimation = new AnimationClip("none", 0.5f);
            this.comboAnimation = new AnimationClip("none", 0.5f);
        }

        public Clip(Clip clip) {
            copyUnknownKeysFrom(clip);
            this.masks = ClipMask.copyMasks(clip.masks);
            this.clipName = clip.clipName;
            this.startTime = clip.startTime;
            this.startClipTrim = clip.startClipTrim;
            this.endClipTrim = clip.endClipTrim;
            this.duration = clip.duration;
            this.originalDuration = clip.originalDuration;
            this.trackIndex = clip.trackIndex;
            this.type = clip.type;
            this.isClipHasAudio = clip.isClipHasAudio;

            this.width = clip.width;
            this.height = clip.height;
            this.mediaWidth = clip.mediaWidth;
            this.mediaHeight = clip.mediaHeight;

            this.videoProperties = new VideoProperties(clip.videoProperties);
            this.isMute = clip.isMute;
            this.audioGainDb = clip.audioGainDb;
            this.audioPan = clip.audioPan;
            this.audioVolumeL = clip.audioVolumeL;
            this.audioVolumeR = clip.audioVolumeR;
            this.audioFadeIn = clip.audioFadeIn;
            this.audioFadeOut = clip.audioFadeOut;
            this.audioNormalize = clip.audioNormalize;
            this.audioNormalizeDb = clip.audioNormalizeDb;
            this.audioDuck = clip.audioDuck;
            this.audioDuckDb = clip.audioDuckDb;
            this.audioDenoise = clip.audioDenoise;
            this.voiceCleanup = clip.voiceCleanup;
            this.voiceFilter = clip.voiceFilter;
            this.voiceFilterAmount = clip.voiceFilterAmount;
            this.audioDenoiseDb = clip.audioDenoiseDb;
            this.audioPitchSemitones = clip.audioPitchSemitones;
            this.audioAdjustPitch = clip.audioAdjustPitch;
            this.templateGroup = clip.templateGroup;
            this.groupId = clip.groupId;
            this.isReverse = clip.isReverse;
            this.reversedCopy = clip.reversedCopy;
            this.removeBackground = clip.removeBackground;
            this.removeBackgroundFeather = clip.removeBackgroundFeather;
            this.removeBackgroundShift = clip.removeBackgroundShift;
            this.removeBackgroundSharpness = clip.removeBackgroundSharpness;
            this.isLockedForTemplate = clip.isLockedForTemplate;
            this.allowTemplateStyle = clip.allowTemplateStyle;

            this.additionalFFmpegCommand = clip.additionalFFmpegCommand;
            this.endTransition = clip.endTransition;

            this.keyframes = new AnimatedProperty(clip.keyframes);
            this.chromaKeys = ChromaKey.copyAll(clip.chromaKeys);
            this.blendMode = clip.blendMode;
            this.velocityEffect = clip.velocityEffect;
            this.colorGrade = com.vanvatcorporation.doubleclips.ColorGrade.copy(clip.colorGrade);
            this.opticalFlow = clip.opticalFlow == null ? null : new ClipOpticalFlow(clip.opticalFlow);
            this.motionBlur = clip.motionBlur == null ? null : new ClipMotionBlur(clip.motionBlur);
            this.motionTracking = com.vanvatcorporation.doubleclips.MotionTracking.copy(clip.motionTracking);

            this.inAnimation = new AnimationClip(clip.inAnimation);
            this.outAnimation = new AnimationClip(clip.outAnimation);
            this.comboAnimation = new AnimationClip(clip.comboAnimation);
            this.textInAnimation = clip.textInAnimation == null ? null : new AnimationClip(clip.textInAnimation);
            this.textOutAnimation = clip.textOutAnimation == null ? null : new AnimationClip(clip.textOutAnimation);
            this.textLoopAnimation = clip.textLoopAnimation == null ? null : new AnimationClip(clip.textLoopAnimation);
            if (clip.clipEffect != null) {
                this.clipEffect = new EffectTemplate(clip.clipEffect.style, clip.clipEffect.duration, clip.clipEffect.offset);
                this.clipEffect.type = clip.clipEffect.type;
                this.clipEffect.params = clip.clipEffect.params == null ? null : new java.util.HashMap<>(clip.clipEffect.params);
            }


            if(clip.type == ClipType.TEXT)
            {
                this.textContent = clip.textContent;
                this.fontSize = clip.fontSize;
                this.textStyle = clip.textStyle == null ? null : new TextStyle(clip.textStyle);
            }
            if(clip.type == ClipType.EFFECT)
            {
                this.effect = clip.effect;
            }
            if(clip.type == ClipType.SCENE_3D)
            {
                this.sceneConfig = clip.sceneConfig;
                this.textureClipName = clip.textureClipName;
            }
        }


        /**
         * Full transfer to this new Clip.
         * Safe enough to filter the null when the new update rolled out.
         * @param loadedClip Clip that loaded from JSON and are potentially contains null variables
         */
        public void safeLoad(Clip loadedClip)
        {
            // ? WTF am I writing this for. Make no sense!
        }


        public void filterNullAfterLoad()
        {
            if(type == null) type = ClipType.VIDEO;
            if(videoProperties == null) videoProperties = new VideoProperties();
            if(keyframes == null) keyframes = new AnimatedProperty();
            if(keyframes.keyframes == null) keyframes.keyframes = new ArrayList<>();
            if(additionalFFmpegCommand == null) additionalFFmpegCommand = "";

            if(inAnimation == null) inAnimation = new AnimationClip("none", 0.5f);
            if(outAnimation == null) outAnimation = new AnimationClip("none", 0.5f);
            if(comboAnimation == null) comboAnimation = new AnimationClip("none", 0.5f);

            if(sceneConfig == null && type == ClipType.SCENE_3D) {
                sceneConfig = "{\"camera\":{\"position\":[0.0,0.0,6.0],\"lookAt\":[0.0,0.0,0.0]},\"objects\":[]}";
            }
        }
        public void resetHandlesPosition()
        {
            leftHandle.setX(viewRef.getX() - 35);
            // The width it is about to get: during a trim getWidth() is still the one from before the last movement.
            ViewGroup.LayoutParams size = viewRef.getLayoutParams();
            rightHandle.setX(viewRef.getX() + (size != null && size.width > 0 ? size.width : viewRef.getWidth()));
        }
        public void addHandlesToTrack(TrackFrameLayout trackViewRef)
        {
            if(leftHandle.getParent() == null)
                trackViewRef.addView(leftHandle);
            if(rightHandle.getParent() == null)
                trackViewRef.addView(rightHandle);
        }
        public void forceAddHandlesToTrack(TrackFrameLayout trackViewRef)
        {
            if(leftHandle.getParent() != null) ((ViewGroup)leftHandle.getParent()).removeView(leftHandle);
            if(rightHandle.getParent() != null) ((ViewGroup)rightHandle.getParent()).removeView(rightHandle);
            addHandlesToTrack(trackViewRef);
        }
        public void toggleHandlesVisibility(boolean isVisible)
        {
            leftHandle.setVisibility(isVisible ? View.VISIBLE : View.GONE);
            rightHandle.setVisibility(isVisible ? View.VISIBLE : View.GONE);
            if(isVisible)
                resetHandlesPosition();
        }
        public void resetTransitionKnotPosition()
        {
            int size = transitionKnotViewRef.getLayoutParams() == null ? transitionKnotViewRef.getWidth() : transitionKnotViewRef.getLayoutParams().width;
            transitionKnotViewRef.setX(viewRef.getX() + (duration * pixelsPerSecond) - size / 2f);
            // Knots of very short clips shrink, so they don't cover each other.
            float room = Math.min(duration, transitionKnotRoom > 0 ? transitionKnotRoom : duration) * pixelsPerSecond;
            float fit = size <= 0 ? 1f : Math.max(0.45f, Math.min(1f, room / size));
            transitionKnotViewRef.setScaleX(fit);
            transitionKnotViewRef.setScaleY(fit);
        }
        /** Dark = a plain cut, white = the cut has a transition, blue = the one being edited. */
        public void refreshTransitionKnotLook()
        {
            if (transitionKnotViewRef == null) return;
            String style = endTransition == null || endTransition.effect == null ? null : endTransition.effect.style;
            boolean on = style != null && !style.isEmpty() && !style.equals("none");
            boolean chosen = endTransition != null && endTransition == selectedKnot;
            float dip = transitionKnotViewRef.getResources().getDisplayMetrics().density;
            int blue = transitionKnotViewRef.getContext().getColor(R.color.ios_blue);
            android.graphics.drawable.GradientDrawable tile = new android.graphics.drawable.GradientDrawable();
            tile.setCornerRadius(6 * dip);
            tile.setColor(chosen ? blue : on ? Color.WHITE : 0xFF2C2C32);
            tile.setStroke(Math.round((chosen ? 2 : 1) * dip), chosen ? Color.WHITE : on ? 0x59000000 : 0x8CFFFFFF);
            transitionKnotViewRef.setBackground(new android.graphics.drawable.InsetDrawable(tile, Math.round(3 * dip)));
            int pad = Math.round(8 * dip);
            transitionKnotViewRef.setPadding(pad, pad, pad, pad);
            transitionKnotViewRef.setColorFilter(chosen ? Color.WHITE : on ? blue : 0xCCFFFFFF, PorterDuff.Mode.SRC_IN);
        }
        public void addTransitionKnotToTrack(TrackFrameLayout trackViewRef)
        {
            if(transitionKnotViewRef.getParent() == null) {
                trackViewRef.addView(transitionKnotViewRef);
            }
        }
        public void forceAddTransitionKnotToTrack(TrackFrameLayout trackViewRef)
        {
            if(transitionKnotViewRef.getParent() != null) ((ViewGroup)transitionKnotViewRef.getParent()).removeView(transitionKnotViewRef);
            addTransitionKnotToTrack(trackViewRef);
        }
        public void toggleTransitionKnotVisibility(boolean isVisible)
        {
            transitionKnotViewRef.setVisibility(isVisible ? View.VISIBLE : View.GONE);
            if(isVisible) {
                resetTransitionKnotPosition();
                refreshTransitionKnotLook();
            }
        }


        public void addKnotTransitionUi(EditingActivity activity, TransitionClip clip, Clip clipA)
        {
            transitionKnotViewRef = new ImageView(activity);
            transitionKnotViewRef.setElevation(ELEVATION_TRANSITION_KNOT);

            transitionKnotViewRef.setImageResource(R.drawable.ic_transition_knot);
            refreshTransitionKnotLook();

            transitionKnotViewRef.setVisibility(View.VISIBLE);

            transitionKnotViewRef.setTag(R.id.transition_knot_tag, clip);
            transitionKnotViewRef.setTag(R.id.clip_knot_tag, clipA);
            // Position it between clips
            int width = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 28, activity.getResources().getDisplayMetrics());
            int height = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 28, activity.getResources().getDisplayMetrics());

            transitionKnotViewRef.setPivotX((float) width /2);
            transitionKnotViewRef.setPivotY((float) height /2);

            TrackFrameLayout.LayoutParams params = new TrackFrameLayout.LayoutParams(width, height);
            //params.leftMargin = clipB.getLeft() - (width / 2); // center between clips
            params.gravity = Gravity.CENTER_VERTICAL;
            //params.topMargin = clipA.viewRef.getTop() + (clipA.viewRef.getHeight() / 2) - (height / 2);
            transitionKnotViewRef.setLayoutParams(params);
            resetTransitionKnotPosition();
//            addTransitionKnotToTrack(activity.timeline.tracks.get(clip.trackIndex).viewRef);

            activity.handleKnotInteraction(transitionKnotViewRef);
        }

        public void registerClipHandles(ImageGroupView clipView, EditingActivity activity, HorizontalScrollView timelineScroll) {
            int handleWidthDip = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 16, activity.getResources().getDisplayMetrics());

            leftHandle = new ImageView(clipView.getContext());
            leftHandle.setElevation(ELEVATION_HANDLERS);
            leftHandle.setBackgroundColor(activity.getColor(R.color.ios_blue));
            ((ImageView) leftHandle).setImageResource(R.drawable.baseline_more_vert_24);
            ((ImageView) leftHandle).setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
            ((ImageView) leftHandle).setScaleType(ImageView.ScaleType.CENTER);
            RelativeLayout.LayoutParams leftParams = new RelativeLayout.LayoutParams(handleWidthDip, ViewGroup.LayoutParams.MATCH_PARENT);
            //leftParams.addRule(RelativeLayout.ALIGN_PARENT_START);
            //leftParams.setMarginStart(-35);   for rendering the part outside of clip to match Capcut
            // For beginning initization
            leftHandle.setX(activity.getTimeInX(startTime) - handleWidthDip);
            leftHandle.setLayoutParams(leftParams);

            rightHandle = new ImageView(clipView.getContext());
            rightHandle.setElevation(ELEVATION_HANDLERS);
            rightHandle.setBackgroundColor(activity.getColor(R.color.ios_blue));
            ((ImageView) rightHandle).setImageResource(R.drawable.baseline_more_vert_24);
            ((ImageView) rightHandle).setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
            ((ImageView) rightHandle).setScaleType(ImageView.ScaleType.CENTER);
            RelativeLayout.LayoutParams rightParams = new RelativeLayout.LayoutParams(handleWidthDip, ViewGroup.LayoutParams.MATCH_PARENT);
            //rightParams.addRule(RelativeLayout.ALIGN_PARENT_END);
            //rightParams.setMarginEnd(-35);   for rendering the part outside of clip to match Capcut
            rightHandle.setX(activity.getTimeInX(startTime + duration));
            rightHandle.setLayoutParams(rightParams);
            // No need to reset in the beginning, above code do more accurate before viewRef being scale.
//            resetHandlesPosition();

            leftHandle.setOnTouchListener(
                    new View.OnTouchListener() {
                        // Where the drag started: a speed curve is integrated from the START of the drag (one number per press, not a sum of
                        // small steps), with the map frozen then. Same as Desktop's trim handles.
                        float downX, startTime0, duration0, startTrim0, endTrim0;
                        int downScroll;
                        ClipTimeMap map0;
                        private float edge() {
                            Clip clip = (Clip) clipView.getTag();
                            return activity.getTimeInX(clip.startTime);
                        }

                        /** Trims to a finger at {@code rawX}. The way it went counts the scrolling under it. Returns where the edge is now. */
                        private float trimTo(float rawX) {
                            Clip clip = (Clip) clipView.getTag();
                            int minWidth = (int) (MIN_CLIP_DURATION * pixelsPerSecond);
                            int maxWidth = (int) (clip.fullSpeedDuration() * pixelsPerSecond);
                            // Where the edge goes: the finger's way from where it landed, caught by the playhead or a clip.
                            float edge = activity.snapTrimEdge(clip, startTime0 + (rawX - downX + timelineScroll.getScrollX() - downScroll) / pixelsPerSecond);
                            float deltaX = (edge - clip.startTime) * pixelsPerSecond;

                            if ((type == ClipType.VIDEO || type == ClipType.AUDIO) && map0 != null) {
                                // The handle moves in TIMELINE seconds; the trim is in SOURCE seconds (they differ when the speed
                                // is not 1, and a curve needs the integral). Measured from where the drag began.
                                float delta = edge - startTime0;
                                delta = Math.min(duration0 - MIN_CLIP_DURATION, delta);
                                delta = Math.max(-startTime0, delta); // the clip never starts before 0 on the timeline (Desktop)
                                double source = map0.sourceOffset(delta);
                                // A reversed video shows the source's END at its left edge: the left handle eats endClipTrim.
                                final float lead0 = clip.playsBackwards() ? endTrim0 : startTrim0;
                                if (source < -lead0) { // cannot go before the first frame of the file (past the last one, reversed)
                                    source = -lead0;
                                    delta = (float) (source / map0.speedAt(0));
                                }
                                float newDuration = duration0 - delta;
                                if (newDuration * pixelsPerSecond < Constants.TRACK_CLIPS_SHRINK_LIMIT_PIXEL) return edge();
                                clip.startTime = startTime0 + delta;
                                clip.assignLeadTrim(lead0 + (float) source);
                                clip.setDuration(newDuration);

                                clipView.getLayoutParams().width = (int) (clip.duration * pixelsPerSecond);
                                clipView.setX(activity.getTimeInX(clip.startTime));
                                clipView.requestLayout();
                                resetHandlesPosition();
                                return edge();
                            }

                            float currentWidthExact = clip.duration * pixelsPerSecond;

                            // Clamping only for video and audio as these type has limited duration
                            if (type == ClipType.VIDEO || type == ClipType.AUDIO) {
                                deltaX = (Math.min(-deltaX, clip.startRoomOnTimeline() * pixelsPerSecond));
                                deltaX = -deltaX;
                            }
                            // Growing to the left stops at time 0 for every clip type (a negative deltaX grows the clip).
                            deltaX = Math.max(deltaX, -clip.startTime * pixelsPerSecond);

                            float proposedNewWidthExact = currentWidthExact - deltaX;

                            if (type == ClipType.VIDEO || type == ClipType.AUDIO) {
                                if (proposedNewWidthExact < minWidth) return edge();
                                proposedNewWidthExact = Math.max(minWidth, Math.min(proposedNewWidthExact, maxWidth));
                            }

                            if(proposedNewWidthExact < Constants.TRACK_CLIPS_SHRINK_LIMIT_PIXEL) return edge();

                            // Recalculate true deltaX after clamped width
                            deltaX = currentWidthExact - proposedNewWidthExact;
                            float deltaTime = deltaX / pixelsPerSecond;

                            if (type == ClipType.VIDEO || type == ClipType.AUDIO) {
                                // deltaTime is timeline time, the trim is in source seconds: a speed != 1 stretches it
                                // (read the map before the start moves). At speed 1 this is exactly the old line.
                                clip.assignLeadTrim(clip.leadTrim() + (float) clip.timeMap().sourceOffset(deltaTime));
                                clip.startTime += deltaTime;
                                clip.setDuration(clip.fittedDuration());
                            } else {
                                clip.startTime += deltaTime;
                                clip.startClipTrim += deltaTime;
                                clip.setDuration(clip.originalDuration - clip.endClipTrim - clip.startClipTrim);
                            }

                            // In sync with clip metadata perfectly
                            clipView.getLayoutParams().width = (int) (clip.duration * pixelsPerSecond);
                            clipView.setX(activity.getTimeInX(clip.startTime));
                            clipView.requestLayout();

                            resetHandlesPosition();
                            return edge();
                        }

                        @Override
                        public boolean onTouch(View v, MotionEvent event) {
                            Clip clip = (Clip) clipView.getTag();
                            switch (event.getAction()) {
                                case MotionEvent.ACTION_DOWN:
                                    downX = event.getRawX();
                                    downScroll = timelineScroll.getScrollX();
                                    // At once: with a fast first movement the scroll view would take the touch before the handle sees it.
                                    timelineScroll.requestDisallowInterceptTouchEvent(true);
                                    startTime0 = clip.startTime;
                                    duration0 = clip.duration;
                                    startTrim0 = clip.startClipTrim;
                                    endTrim0 = clip.endClipTrim;
                                    map0 = clip.timeMapSnapshot();
                                    break;
                                case MotionEvent.ACTION_MOVE:
                                    timelineScroll.requestDisallowInterceptTouchEvent(true);
                                    activity.trimHandleMoved(event.getRawX(), this::trimTo);
                                    break;

                                case MotionEvent.ACTION_UP:
                                case MotionEvent.ACTION_CANCEL:
                                    timelineScroll.requestDisallowInterceptTouchEvent(false);
                                    activity.stopTrimScroll();
                                    v.post(activity::giveRoomBack);     // after the trim itself is settled below

                                    if(clip.startTime < 0)
                                    {
                                        clipView.setX(activity.getTimeInX(0));
                                        clip.startTime = 0;
                                    }

                                    // The handle moves freely while dragging; on release both edges settle on whole frames.
                                    clip.snapToFrames(activity.settings.frameRate);
                                    activity.updateClipLayouts();
                                    resetHandlesPosition();

                                    activity.updateCurrentClipEnd();
                                    break;

                            }
                            return true;
                        }
                    }
            );

            rightHandle.setOnTouchListener(
                    new View.OnTouchListener() {
                        // Where the drag started: a speed curve is integrated from the START of the drag (one number per press, not a sum of
                        // small steps), with the map frozen then. Same as Desktop's trim handles.
                        float downX, startTime0, duration0, startTrim0, endTrim0;
                        int downScroll;
                        ClipTimeMap map0;
                        private float edge() {
                            Clip clip = (Clip) clipView.getTag();
                            return activity.getTimeInX(clip.startTime + clip.duration);
                        }

                        /** Trims to a finger at {@code rawX}. The way it went counts the scrolling under it. Returns where the edge is now. */
                        private float trimTo(float rawX) {
                            Clip clip = (Clip) clipView.getTag();
                            int minWidth = (int) (MIN_CLIP_DURATION * pixelsPerSecond);
                            int maxWidth = (int) (clip.fullSpeedDuration() * pixelsPerSecond);
                            // Where the edge goes: the finger's way from where it landed, caught by the playhead or a clip.
                            float edge = activity.snapTrimEdge(clip, startTime0 + duration0 + (rawX - downX + timelineScroll.getScrollX() - downScroll) / pixelsPerSecond);
                            float deltaX = (edge - (clip.startTime + clip.duration)) * pixelsPerSecond;

                            if ((type == ClipType.VIDEO || type == ClipType.AUDIO) && map0 != null) {
                                float delta = edge - (startTime0 + duration0);
                                delta = Math.max(-(duration0 - MIN_CLIP_DURATION), delta);
                                double base = map0.sourceOffset(duration0);
                                double source = map0.sourceOffset(duration0 + delta) - base; // source the drag adds (+) or gives back (-)
                                // Forward: the right edge is the source's END (endClipTrim). Reversed: the source's START (startClipTrim).
                                final float tail0 = clip.playsBackwards() ? startTrim0 : endTrim0;
                                if (source > tail0) { // cannot go past the last frame of the file (before the first one, reversed)
                                    source = tail0;
                                    delta = (float) (map0.localTime(base + source) - duration0);
                                }
                                float newDuration = duration0 + delta;
                                if (newDuration * pixelsPerSecond < Constants.TRACK_CLIPS_SHRINK_LIMIT_PIXEL) return edge();
                                clip.setDuration(newDuration);
                                clip.assignTailTrim(tail0 - (float) source);

                                clipView.getLayoutParams().width = (int) (clip.duration * pixelsPerSecond);
                                clipView.requestLayout();
                                resetHandlesPosition();
                                return edge();
                            }

                            float currentWidthExact = clip.duration * pixelsPerSecond;

                            // Clamping only for video and audio as these type has limited duration
                            if(type == ClipType.VIDEO || type == ClipType.AUDIO) {
                                deltaX = Math.min(deltaX, clip.endRoomOnTimeline() * pixelsPerSecond);
                            }

                            float proposedNewWidthExact = currentWidthExact + deltaX;

                            if(type == ClipType.VIDEO || type == ClipType.AUDIO) {
                                if (proposedNewWidthExact < minWidth) return edge();
                                proposedNewWidthExact = Math.max(minWidth, Math.min(proposedNewWidthExact, maxWidth));
                            }

                            if(proposedNewWidthExact < Constants.TRACK_CLIPS_SHRINK_LIMIT_PIXEL) return edge();

                            deltaX = proposedNewWidthExact - currentWidthExact;
                            float deltaTime = deltaX / pixelsPerSecond;

                            if (type == ClipType.VIDEO || type == ClipType.AUDIO) {
                                // the new timeline length consumes this much source (a speed != 1 stretches it); at speed 1
                                // endClipTrim ends up exactly where the old "-= deltaTime" put it.
                                double newDuration = clip.duration + deltaTime;
                                clip.assignTailTrim((float) (clip.originalDuration - clip.leadTrim() - clip.timeMap().sourceOffset(newDuration)));
                                clip.setDuration((float) newDuration);
                            } else {
                                clip.endClipTrim -= deltaTime;
                                clip.setDuration(clip.originalDuration - clip.endClipTrim - clip.startClipTrim);
                            }

                            // In sync with clip metadata perfectly
                            clipView.getLayoutParams().width = (int) (clip.duration * pixelsPerSecond);
                            clipView.requestLayout();

                            resetHandlesPosition();
                            return edge();
                        }

                        @Override
                        public boolean onTouch(View v, MotionEvent event) {
                            Clip clip = (Clip) clipView.getTag();
                            switch (event.getAction())
                            {
                                case MotionEvent.ACTION_DOWN:
                                    downX = event.getRawX();
                                    downScroll = timelineScroll.getScrollX();
                                    // At once: with a fast first movement the scroll view would take the touch before the handle sees it.
                                    timelineScroll.requestDisallowInterceptTouchEvent(true);
                                    startTime0 = clip.startTime;
                                    duration0 = clip.duration;
                                    startTrim0 = clip.startClipTrim;
                                    endTrim0 = clip.endClipTrim;
                                    map0 = clip.timeMapSnapshot();
                                    break;
                                case MotionEvent.ACTION_MOVE:
                                    timelineScroll.requestDisallowInterceptTouchEvent(true);
                                    activity.trimHandleMoved(event.getRawX(), this::trimTo);
                                    break;

                                case MotionEvent.ACTION_UP:
                                case MotionEvent.ACTION_CANCEL:
                                    timelineScroll.requestDisallowInterceptTouchEvent(false);
                                    activity.stopTrimScroll();
                                    v.post(activity::giveRoomBack);     // after the trim itself is settled below
                                    // The handle moves freely while dragging; on release both edges settle on whole frames.
                                    clip.snapToFrames(activity.settings.frameRate);
                                    activity.updateClipLayouts();
                                    resetHandlesPosition();
                                    activity.updateCurrentClipEnd();
                                    break;

                            }

                            return true;
                        }
                    }
            );


//            new Handler().postDelayed(() -> {
//                addHandlesToTrack(activity.timeline.getTrackFromClip(this).viewRef);
//            }, 2000);
        }

        public void initClip(ImageGroupView clipView, EditingActivity activity, HorizontalScrollView timelineScroll) {
            viewRef = clipView;
            viewRef.getCurves().bind(this, activity.curveHost);
            timelineScrollViewRef = timelineScroll;

            // Dimensions in DP
            int dp20 = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 20, activity.getResources().getDisplayMetrics());
            int dp5 = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 5, activity.getResources().getDisplayMetrics());
            int dp4 = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 4, activity.getResources().getDisplayMetrics());

            // Group for properties like duration, template lock, effect, etc...
            clipPropertiesLinearLayoutGroup = new LinearLayout(activity);
            ImageGroupView.LayoutParams clipPropertiesLinearLayoutGroupLayoutParams = new ImageGroupView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clipPropertiesLinearLayoutGroupLayoutParams.setMargins(dp5, dp5, 0, 0);
            clipPropertiesLinearLayoutGroup.setLayoutParams(clipPropertiesLinearLayoutGroupLayoutParams);
            clipPropertiesLinearLayoutGroup.setOrientation(LinearLayout.HORIZONTAL);
            clipPropertiesLinearLayoutGroup.setGravity(Gravity.CENTER_VERTICAL);
            viewRef.addView(clipPropertiesLinearLayoutGroup);

            LinearLayout.LayoutParams clipPropertiesLayoutParams = new LinearLayout.LayoutParams(dp20, dp20);
            clipPropertiesLayoutParams.setMargins(0, 0, dp5, 0);

            // Helper to style property icon badges
            java.util.function.Consumer<ImageView> styleBadgeIcon = img -> {
                img.setBackgroundResource(R.drawable.bg_drag_handle); //bg_search_bar
                img.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0x88000000));
                img.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
                img.setPadding(dp4, dp4, dp4, dp4);
                img.setLayoutParams(clipPropertiesLayoutParams);
            };

            // Lock display for isLockedForTemplate
            templateLockViewRef = new ImageView(activity);
            styleBadgeIcon.accept(templateLockViewRef);
            templateLockViewRef.setImageResource(R.drawable.baseline_lock_24);
            clipPropertiesLinearLayoutGroup.addView(templateLockViewRef);
            templateLockViewRef.setVisibility(isLockedForTemplate ? View.VISIBLE : View.GONE);

            // No sound display
            noSoundViewRef = new ImageView(activity);
            styleBadgeIcon.accept(noSoundViewRef);
            noSoundViewRef.setImageResource(R.drawable.baseline_music_off_24);
            clipPropertiesLinearLayoutGroup.addView(noSoundViewRef);
            noSoundViewRef.setVisibility(!isClipHasAudio ? View.VISIBLE : View.GONE);

            // Mute display
            muteViewRef = new ImageView(activity);
            styleBadgeIcon.accept(muteViewRef);
            muteViewRef.setImageResource(R.drawable.baseline_volume_off_24);
            clipPropertiesLinearLayoutGroup.addView(muteViewRef);
            muteViewRef.setVisibility(isMute ? View.VISIBLE : View.GONE);

            // Reverse display
            reverseViewRef = new ImageView(activity);
            styleBadgeIcon.accept(reverseViewRef);
            reverseViewRef.setImageResource(R.drawable.baseline_rotate_left_24);
            clipPropertiesLinearLayoutGroup.addView(reverseViewRef);
            reverseViewRef.setVisibility(isReverse ? View.VISIBLE : View.GONE);

            // Custom Command display
            customCommandViewRef = new ImageView(activity);
            styleBadgeIcon.accept(customCommandViewRef);
            customCommandViewRef.setImageResource(R.drawable.baseline_code_24);
            clipPropertiesLinearLayoutGroup.addView(customCommandViewRef);
            customCommandViewRef.setVisibility((additionalFFmpegCommand != null && !additionalFFmpegCommand.isEmpty()) ? View.VISIBLE : View.GONE);

            durationText = new TextView(activity);
            durationText.setBackgroundResource(R.drawable.bg_drag_handle); //bg_search_bar
            durationText.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0x88000000));
            durationText.setTextColor(Color.WHITE);
            durationText.setPadding(dp5 * 2, dp4 / 2, dp5 * 2, dp4 / 2);
            durationText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            durationText.setText(StringFormatHelper.smartRound(duration, 2, true) + "s");
            durationText.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams durationLayoutParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            durationText.setLayoutParams(durationLayoutParams);
            clipPropertiesLinearLayoutGroup.addView(durationText);

            registerClipHandles(clipView, activity, timelineScroll);
            if(endTransition == null)
                endTransition = new TransitionClip(this);
            addKnotTransitionUi(activity, endTransition, this);


            deselect();
        }

        public void movePropertiesLayoutAlong(int scrollX) {
            clipPropertiesLinearLayoutGroup.post(() -> {
                // Normal position (moves with layout)
                float normalLeft = viewRef.getX(); // If scrolled left past the TextView, pin it to screen
                float normalRight = viewRef.getWidth() + viewRef.getX(); // If scrolled right past the TextView, stop
                if (scrollX > normalLeft) {
                    if(scrollX < normalRight)
                        clipPropertiesLinearLayoutGroup.setTranslationX(scrollX - normalLeft);
                } else {
                    clipPropertiesLinearLayoutGroup.setTranslationX(0); // reset
                }
            });
        }

        public void select() {
            // TODO: Outer border of Clip when selected. Failed.
            // viewRef.getFilledImageView().setColorFilter(0x77AAAAAA);
            GradientDrawable border = new GradientDrawable();
            border.setColor(Color.TRANSPARENT);
            int strokeWidth = (int) (2 * viewRef.getContext().getResources().getDisplayMetrics().density);
            border.setStroke(strokeWidth, viewRef.getContext().getColor(R.color.ios_blue));
            
            // Use negative inset to push the border outwards
            android.graphics.drawable.InsetDrawable outwardBorder = new android.graphics.drawable.InsetDrawable(
                border, -strokeWidth, -strokeWidth, -strokeWidth, -strokeWidth);
            viewRef.setBackground(outwardBorder);

            // If handles isn't being added yet
            if(viewRef.getParent() instanceof TrackFrameLayout) {
                ((TrackFrameLayout) viewRef.getParent()).setClipChildren(false);
                addHandlesToTrack(((TrackFrameLayout) viewRef.getParent()));
                addTransitionKnotToTrack(((TrackFrameLayout) viewRef.getParent()));
            }

            toggleHandlesVisibility(true);
            clipPropertiesLinearLayoutGroup.setVisibility(View.VISIBLE);
            viewRef.getCurves().setActive(true);   // its opacity / volume curves can be edited now
            
            // Show clip's own keyframes
            for (int i = 0; i < viewRef.getChildCount(); i++) {
                View child = viewRef.getChildAt(i);
                if (child.getTag(R.id.keyframe_knot_tag) != null || child.getTag(R.id.mask_knot_tag) != null) {
                    child.setVisibility(View.VISIBLE);
                }
            }

            // Starting point when selecting clip
            if (timelineScrollViewRef != null)
                movePropertiesLayoutAlong(timelineScrollViewRef.getScrollX());
        }

        public void deselect() {
            // viewRef.getFilledImageView().setColorFilter(0x00000000);
            viewRef.setBackgroundColor(0xFF000000);

            toggleHandlesVisibility(false);
            clipPropertiesLinearLayoutGroup.setVisibility(View.GONE);
            viewRef.getCurves().setActive(false);
            
            // Hide clip's own keyframes
            for (int i = 0; i < viewRef.getChildCount(); i++) {
                View child = viewRef.getChildAt(i);
                if (child.getTag(R.id.keyframe_knot_tag) != null || child.getTag(R.id.mask_knot_tag) != null) {
                    child.setVisibility(View.GONE);
                }
            }
        }



        public void deleteClip(Timeline timeline, EditingActivity activity)
        {
            activity.deselectingClip();

            Track currentTrack = timeline.tracks.get(trackIndex);

            currentTrack.removeClip(this);
            currentTrack.viewRef.removeView(viewRef);
        }

        public void splitClip(EditingActivity activity, Timeline timeline, float currentGlobalTime)
        {
            Track currentTrack = timeline.tracks.get(trackIndex);
            Clip secondaryClip = splitOff(currentGlobalTime, activity.settings.frameRate);
            activity.addClipToTrack(currentTrack, secondaryClip);
            activity.revalidationClipView(this);
        }

        /**
         * Cuts this clip at {@code currentGlobalTime} (timeline seconds), model only: this clip becomes the left half and the
         * returned new clip, which starts at the cut, is the right half (not on any track yet). The cut follows the clip's
         * speed, a number or a curve, the same way Desktop and iOS cut. Every split path (the toolbars and
         * {@link com.vanvatcorporation.doubleclips.commands.SplitClipCommand}) goes through here.
         */
        public Clip splitOff(float currentGlobalTime, int frameRate)
        {
            final ClipTimeMap map = timeMap();
            boolean constantSpeed = !(keyframes != null && keyframes.keyframes != null && keyframes.isAnimated(VideoProperties.ValueType.Speed));
            ClipSplitMath.Result r = ClipSplitMath.split(originalDuration, startClipTrim, endClipTrim, duration,
                    getLocalClipTime(currentGlobalTime), playsBackwards(), followsSpeed(), constantSpeed,
                    map::sourceOffset, map::localTime);

            Clip secondaryClip = new Clip(this);
            secondaryClip.startTime = currentGlobalTime;

            startClipTrim = r.left.startClipTrim;
            endClipTrim = r.left.endClipTrim;
            setDuration(r.left.duration);

            secondaryClip.startClipTrim = r.right.startClipTrim;
            secondaryClip.endClipTrim = r.right.endClipTrim;
            secondaryClip.setDuration(r.right.duration);
            // Keyframe times count from the clip's start: they move back with the cut, and the animation goes on instead of starting over.
            KeyframeCut.shift(secondaryClip, -r.left.duration, frameRate);
            KeyframeCut.foldStart(secondaryClip, frameRate);
            // The fade-in stays with the first part and the fade-out goes to the second: the cut itself is a plain join.
            secondaryClip.audioFadeIn = 0f;
            audioFadeOut = 0f;
            return secondaryClip;
        }
        public void restate() {
            videoProperties = new VideoProperties();
        }

        public void mergingVideoPropertiesFromSingleKeyframe() {
            if(hasOnlyOneAnimatedProperties())
            {
                // Only what the keyframe holds: the other properties are this clip's static values (a keyframe's fill for
                // them is not an instruction).
                Keyframe only = keyframes.keyframes.get(0);
                VideoProperties merged = new VideoProperties(videoProperties);
                for (VideoProperties.ValueType type : VideoProperties.ValueType.CHANNELS) {
                    if (only.animates(type)) merged.setValue(only.value.getValue(type), type);
                }

                applyPropertiesToClip(merged);
            }
        }
        public void applyPropertiesToClip(VideoProperties properties) {
            this.videoProperties = new VideoProperties(properties);
        }
        /** Can a transition join this clip to its neighbour? Sound has no picture to blend, and an effect clip only filters what is under it. */
        public boolean canTransition()
        {
            return type != ClipType.AUDIO && type != ClipType.EFFECT;
        }

        public boolean isClipTransitionAvailable()
        {
            return isEndTransitionEnabled() && endTransition != null;
        }




        /**
         * To ensure rendering keyframe correctly, there must have more than 2 keyframe to form a line for
         * lerping back and forth.
         * 2 points create 1 line, 3 points create 2 lines, 4 points create 3 lines, etc...
         * @return true if keyframe list has more than 2 element, false otherwise.
         */
        public boolean hasAnimatedProperties() {
            return keyframes.keyframes.size() > 1;
        }

        /**
         * If there's not enough keyframe to render, then we just merging the video properties to
         * the main video.
         * @return true if keyframe list has only 1 element, false otherwise.
         */
        public boolean hasOnlyOneAnimatedProperties() {
            return keyframes.keyframes.size() == 1;
        }


        /**
         * Used for FFmpeg and other output that requires original quality.
         *
         * @param properties The Project Data.
         * @return The path for original file.
         */
        public String getAbsolutePath(MainAreaScreen.ProjectData properties) {
            return getAbsolutePath(properties.getProjectPath());
        }
        // TODO: Mark the clip to NO_MEDIA if it return the non-existence pathname, maybe the file was deleted, corrupted.
        //  If possible, consent to user to re-import the lost file and merge it with the new one.
        public String getAbsolutePath(String projectPath) {
            // A copy in Clips is read from there; media imported as a pointer is read from where it was left (MediaLinks).
            return com.vanvatcorporation.doubleclips.MediaLinks.resolveFile(projectPath, getClipName()).getPath();
        }
        /**
         * Used for EditingActivity in which didn't need high quality video. Fit for real-time preview.
         *
         * @param properties The Project Data.
         * @return The path for preview file.
         */
//        public String getAbsolutePreviewPath(MainAreaScreen.ProjectData properties) {
//            return getAbsolutePreviewPath(properties.getProjectPath());
//        }
//        public String getAbsolutePreviewPath(String projectPath) {
//            String path = IOHelper.CombinePath(projectPath, Constants.DEFAULT_PREVIEW_CLIP_DIRECTORY, getClipName());
//            if (removeBackground) {
//                String cutoutPath = getCutoutPath(projectPath);
//                if (IOHelper.isFileExist(cutoutPath)) {
//                    path = cutoutPath;
//                }
//            }
//            // Fallback if not available yet.
//            // TODO: Temporary fix for the soon preview loading. Consider block main thread for preview to have time to load first
//            if(!IOHelper.isFileExist(path))
//                path = getAbsolutePath(projectPath);
//            return path;
//        }

        public String getCutoutPath(MainAreaScreen.ProjectData properties) {
            return getCutoutPath(properties.getProjectPath());
        }

        public String getCutoutPath(String projectPath) {
            String extension = ".png"; // Default for images
            if (type == ClipType.VIDEO) {
                extension = ".mp4"; // Mask video
            }
            String baseName = getClipName();
            int lastDot = baseName.lastIndexOf('.');
            if (lastDot > 0) {
                baseName = baseName.substring(0, lastDot);
            }
            return IOHelper.CombinePath(projectPath, Constants.DEFAULT_CUTOUT_DIRECTORY, baseName + "_cutout" + extension);
        }
        /**
         * Used for EditingActivity in which didn't need high quality video. Fit for real-time preview.
         *
         * @param properties The Project Data.
         * @return The path for preview file.
         */
        public String getAbsolutePreviewPath(MainAreaScreen.ProjectData properties, String previewExtension) {
            return getAbsolutePreviewPath(properties.getProjectPath(), previewExtension);
        }
        // TODO: Raise a Popup consent to user to regenerate Preview media if not available.
        //  before that, check if it was VIDEO or AUDIO type, IMAGE and other don't need preview.
        public String getAbsolutePreviewPath(String projectPath, String previewExtension) {
            // Effect / text / 3D clips are named "EFFECT", "TEXT", "3DScene": no extension, and no preview file either.
            String name = getClipName() == null ? "" : getClipName();
            int dot = name.lastIndexOf('.');
            String path = IOHelper.CombinePath(projectPath, Constants.DEFAULT_PREVIEW_CLIP_DIRECTORY, (dot > 0 ? name.substring(0, dot) : name).replace('\\', '/') + previewExtension);
            // Fallback if not available yet.
            // TODO: Temporary fix for the soon preview loading. Consider block main thread for preview to have time to load first
            if(!IOHelper.isFileExist(path)) {
                path = getAbsolutePath(projectPath);
                // A video MediaCodec / the retriever can't read has a compat copy instead (see MediaCompat).
                if (type == ClipType.VIDEO && Constants.DEFAULT_PREVIEW_CLIP_VIDEO_EXTENSION.equals(previewExtension))
                    path = com.vanvatcorporation.doubleclips.utils.MediaCompat.resolveSource(projectPath, getClipName(), path);
            }
            return path;
        }
        /**
         * The file the legacy preview and the timeline thumbnails read a clip's PICTURES from. "Use proxy" off means off: the original
         * (a video MediaCodec can't decode: its compatible copy), even when a proxy from an earlier time is still in PreviewClips. On: the
         * proxy when it exists, else the same fallback as {@link #getAbsolutePreviewPath(String, String)}.
         */
        public String getAbsoluteVideoSourcePath(MainAreaScreen.ProjectData properties, boolean useProxy) {
            if (useProxy) return getAbsolutePreviewPath(properties, Constants.DEFAULT_PREVIEW_CLIP_VIDEO_EXTENSION);
            String path = getAbsolutePath(properties.getProjectPath());
            if (type == ClipType.VIDEO)
                path = com.vanvatcorporation.doubleclips.utils.MediaCompat.resolveSource(properties.getProjectPath(), getClipName(), path);
            return path;
        }
        public float getLocalClipTime(float playheadTime) {
            return playheadTime - startTime;
        }

        public float getTrimmedLocalTime(float localClipTime) {
            return localClipTime + startClipTrim;
        }

        public float getCutoutDuration() {
            return duration - startClipTrim - endClipTrim;
        }


        public boolean isEndTransitionEnabled() {
            return endTransitionEnabled;
        }

        public void setEndTransitionEnabled(boolean endTransitionEnabled) {
            this.endTransitionEnabled = endTransitionEnabled;
            toggleTransitionKnotVisibility(endTransitionEnabled);
        }

        public boolean isLockedForTemplate()
        {
            return isLockedForTemplate;
        }
        public void setLockedForTemplate(boolean value)
        {
            isLockedForTemplate = value;
            templateLockViewRef.setVisibility(value ? View.VISIBLE : View.GONE);
        }

        public String getAdditionalFFmpegCommand() {
            return additionalFFmpegCommand;
        }

        public void setAdditionalFFmpegCommand(String additionalFFmpegCommand) {
            this.additionalFFmpegCommand = additionalFFmpegCommand;
            customCommandViewRef.setVisibility((additionalFFmpegCommand != null && !additionalFFmpegCommand.isEmpty()) ? View.VISIBLE : View.GONE);
        }

        public boolean isMute() {
            return isMute;
        }

        public void setMute(boolean mute) {
            isMute = mute;
            muteViewRef.setVisibility(mute ? View.VISIBLE : View.GONE);
        }

        public boolean isClipHasAudio() {
            return isClipHasAudio;
        }

        public void setClipHasAudio(boolean clipHasAudio) {
            isClipHasAudio = clipHasAudio;
            noSoundViewRef.setVisibility(!clipHasAudio ? View.VISIBLE : View.GONE);
        }

        // ---- speed: timeline time <-> source time ----------------------------------------------------

        private transient ClipTimeMap timeMapCache;
        private transient String timeMapSignature;

        /**
         * The clip's speed over its local time: the static Speed value, or a curve when speed has keyframes. Cached until
         * the speed or the speed keyframes change, so it is cheap to ask for on every frame (preview and export).
         */
        public ClipTimeMap timeMap() {
            float base = videoProperties == null ? 1f : videoProperties.valueSpeed;
            boolean animated = keyframes != null && keyframes.keyframes != null && keyframes.isAnimated(VideoProperties.ValueType.Speed);
            StringBuilder sig = new StringBuilder();
            sig.append(animated ? 'c' : 'k').append(base);
            if (animated) {
                sig.append('|').append(startTime);
                for (Keyframe k : keyframes.keyframes) {
                    if (!k.animates(VideoProperties.ValueType.Speed)) continue;
                    sig.append(';').append(k.getLocalTime()).append(',').append(k.value.getValue(VideoProperties.ValueType.Speed)).append(',').append(k.easing);
                }
            }
            String signature = sig.toString();
            ClipTimeMap cached = timeMapCache;
            if (cached != null && signature.equals(timeMapSignature)) return cached;
            ClipTimeMap map = animated
                    ? ClipTimeMap.curve(t -> keyframes.getValueAtTime(this, startTime + (float) t, VideoProperties.ValueType.Speed))
                    : ClipTimeMap.constant(base);
            timeMapCache = map;
            timeMapSignature = signature;
            return map;
        }

        /**
         * A speed map frozen at the clip's CURRENT start time, not cached: for the export's audio graph, which reads it
         * once per clip while the clip may still be moved afterwards.
         */
        /** Changes whenever the speed map would (the static speed, or any speed keyframe): a cache key, and how an edit tells it moved the speed. */
        public String speedSignature() {
            timeMap();
            return timeMapSignature;
        }

        public ClipTimeMap timeMapSnapshot() {
            float base = videoProperties == null ? 1f : videoProperties.valueSpeed;
            boolean animated = keyframes != null && keyframes.keyframes != null && keyframes.isAnimated(VideoProperties.ValueType.Speed);
            if (!animated) return ClipTimeMap.constant(base);
            final float frozenStart = startTime;
            return ClipTimeMap.curve(t -> keyframes.getValueAtTime(this, frozenStart + (float) t, VideoProperties.ValueType.Speed));
        }

        /**
         * The volume heard at {@code playheadTime} (timeline seconds): the keyframed value when volume has keyframes, else the
         * static one, as a multiplier (1 = as recorded, 0 = silent). The preview's audio, and the waveform drawn on the clip.
         */
        public float volumeGainAt(float playheadTime) {
            boolean animated = keyframes != null && keyframes.keyframes != null && keyframes.isAnimated(VideoProperties.ValueType.Volume);
            float v = animated ? keyframes.getValueAtTime(this, playheadTime, VideoProperties.ValueType.Volume)
                    : (videoProperties == null ? 1f : videoProperties.valueVolume);
            return Float.isNaN(v) || Float.isInfinite(v) ? 1f : Math.max(0f, v);
        }

        /** Whether the volume is anything but a flat 100 %: false means the audio can be played untouched. */
        /** Whether the audio effects (gain, pan, L/R, fades) change the sound. */
        public boolean hasAudioFx() { return !AudioFx.isDefault(this); }

        public boolean changesVolume() {
            boolean animated = keyframes != null && keyframes.keyframes != null && keyframes.isAnimated(VideoProperties.ValueType.Volume);
            return animated || (videoProperties != null && Math.abs(videoProperties.valueVolume - 1f) > 1e-3f);
        }

        public boolean isReverse()
        {
            return isReverse;
        }
        public void setReverse(boolean value)
        {
            isReverse = value;
            reverseViewRef.setVisibility(value ? View.VISIBLE : View.GONE);
        }


        public String getClipName()
        {
            return clipName;
        }
        /** Points the clip at another file WITHOUT touching any file on disk (a template slot taking the user's media). */
        public void adoptMedia(String clipName)
        {
            this.clipName = clipName;
        }
        /** The clip is made from a media file, which it finds by its name: it is renamed with the file (renameProjectFile). */
        public boolean isMedia()
        {
            return type == ClipType.VIDEO || type == ClipType.AUDIO || type == ClipType.IMAGE || type == ClipType.SCENE_3D;
        }

        public float getStartTime() {
            return startTime;
        }

        public void setStartTime(float startTime) {
            this.startTime = startTime;
        }
        public void setStartTime(float startTime, int frameRate) {
            this.startTime = FrameHelper.calculateToNearestFrame(startTime, frameRate);
        }

        /**
         * Moves the END of the clip (start + duration) to the nearest frame, keeping the start; a video / audio clip's end trim
         * follows in source seconds and never past the end of the source (see {@link ClipEndSnap}). Same as Desktop.
         */
        public void snapEndToFrame(int frameRate) {
            boolean trims = followsSpeed();
            // The trim at the clip's right edge: the end trim, or for a reversed video (which plays backwards) the start trim.
            ClipEndSnap.Result r = ClipEndSnap.snap(startTime, duration, tailTrim(), frameRate, trims ? timeMapSnapshot() : null, trims);
            if (!r.changed) return;
            setDuration(r.duration);
            assignTailTrim(r.endClipTrim);
        }

        /** Both edges of the clip (its start and its end) on whole frames. */
        public void snapToFrames(int frameRate) {
            if (frameRate <= 0) return;
            setStartTime(startTime, frameRate);
            snapEndToFrame(frameRate);
        }
        public float getDuration()
        {
            return duration;
        }
        public void setDuration(float value)
        {
            duration = value;
            if(durationText != null)
                durationText.setText(StringFormatHelper.smartRound(duration, 2, true) + "s");
        }
        public float getStartClipTrim()
        {
            return startClipTrim;
        }
        public void setStartClipTrim(float value)
        {
            startClipTrim = value;
            setDuration(fittedDuration());
        }
        public float getEndClipTrim()
        {
            return endClipTrim;
        }
        public void setEndClipTrim(float value)
        {
            endClipTrim = value;
            setDuration(fittedDuration());
        }

        private boolean followsSpeed() {
            return (type == ClipType.VIDEO || type == ClipType.AUDIO) && originalDuration > 0;
        }

        /**
         * A reversed video plays its used range backwards, so the clip's LEFT edge on the timeline is the source's END and its right
         * edge the source's START. Everything that works on "the trim at the left / right edge" goes through {@link #leadTrim} /
         * {@link #tailTrim} so the left handle always eats what the clip shows first (|4-3-2-1| -> |3-2-1|). Same as iOS and Desktop.
         */
        public boolean playsBackwards() {
            return (type == ClipType.VIDEO || type == ClipType.AUDIO) && isReverse;   // a reversed audio clip: e.g. a detached reversed video
        }

        /** The trim at the clip's left edge: the start trim, or for a reversed video the end trim (source seconds). */
        public float leadTrim() {
            return playsBackwards() ? endClipTrim : startClipTrim;
        }

        /** The trim at the clip's right edge: the end trim, or for a reversed video the start trim (source seconds). */
        public float tailTrim() {
            return playsBackwards() ? startClipTrim : endClipTrim;
        }

        /** Sets {@link #leadTrim} without touching the duration (the trim handles set that themselves). */
        public void assignLeadTrim(float value) {
            if (playsBackwards()) endClipTrim = value;
            else startClipTrim = value;
        }

        /** Sets {@link #tailTrim} without touching the duration. */
        public void assignTailTrim(float value) {
            if (playsBackwards()) startClipTrim = value;
            else endClipTrim = value;
        }

        /**
         * The timeline length that plays the source between the trims at the clip's speed (Desktop / iOS store this as the
         * duration). The trims stay in SOURCE seconds; only the length on the timeline stretches or shrinks with the speed.
         * At speed 1 (and for every other clip type) it is the plain {@code originalDuration - trims}, exactly as before.
         */
        public float fittedDuration() {
            float source = originalDuration - endClipTrim - startClipTrim;
            if (!followsSpeed()) return source;
            return (float) timeMap().localTime(Math.max(0, source));
        }

        /** Sets the duration to what the trims and the speed need (video / audio). Call after a speed or speed-key edit. */
        public void refitDuration() {
            if (followsSpeed()) setDuration(fittedDuration());
        }

        /** The timeline length of the WHOLE source at the clip's speed: how wide the clip can be dragged out to. */
        public float fullSpeedDuration() {
            if (!followsSpeed()) return originalDuration;
            return (float) timeMap().localTime(originalDuration);
        }

        /** How much longer (timeline seconds) the clip can be dragged out at its end before it runs out of source. */
        public float endRoomOnTimeline() {
            if (!followsSpeed()) return tailTrim();
            return (float) Math.max(0, timeMap().localTime(originalDuration - leadTrim()) - duration);
        }

        /** How much of the clip's start (timeline seconds) can be dragged in front of it before the source starts. */
        public float startRoomOnTimeline() {
            if (!followsSpeed()) return leadTrim();
            return (float) timeMap().localTime(Math.max(0, leadTrim()));
        }

        public void resetKeyframes(EditingActivity instance) {
            instance.clearKeyframe(this);
        }
        public void addKeyframe(EditingActivity instance, Keyframe keyframe)
        {
            instance.addKeyframe(this, keyframe);
        }
        public void importKeyframes(EditingActivity instance, AnimatedProperty sourceProperty) {
            resetKeyframes(instance);
            for (Keyframe keyframe : sourceProperty.keyframes) {
                addKeyframe(instance, keyframe);
            }
        }
        // Joining two clips lives in ClipCombiner (the rules) and CombineClipsCommand (the undo step); the old combineClips() here
        // built a merged clip and threw it away.
    }




    public enum ClipType {
        VIDEO,
        AUDIO,
        IMAGE,
        TEXT,
        TRANSITION,
        EFFECT,
        SCENE_3D
    }
    public static class EffectTemplate implements Serializable, UnknownKeysHolder {

        /** Keys of this object's JSON that this build has no field for (another platform's), kept across a save. See ProjectGson. */
        private transient JsonObject unknownKeys;
        @Override public JsonObject getUnknownKeys() { return unknownKeys; }
        @Override public void setUnknownKeys(JsonObject keys) { unknownKeys = keys; }

        /** Projects saved by older builds hold "radial " / "circleopen " (trailing space): see FXRegistry.normalizeId. */
        @Override
        public void onLoaded(JsonObject raw) {
            style = FXCommandEmitter.FXRegistry.normalizeId(style);
        }
        @Expose
        public String type; // "transition", "overlay", etc
        @Expose
        public String style; // "fade", "zoom", "glitch"
        @Expose
        public double duration;
        @Expose
        public double offset;
        @Expose
        public Map<String, Object> params;

        public EffectTemplate(String style, double duration, double offset)
        {
            this.style = style;
            this.duration = duration;
            this.offset = offset;
        }

    }


    /** State of one running clip drag: the dragged clips (one, or the whole multi-selection) and their ghosts. */
    static class GroupDrag {
        final List<Clip> members = new ArrayList<>();
        final List<View> ghosts = new ArrayList<>();
        /** Blank rows added below the timeline while the group hangs past its last track. */
        final List<TrackFrameLayout> phantomRows = new ArrayList<>();
        Clip anchor;          // the clip the finger grabbed
        int anchorTrack;
        int minTrack, maxTrack;
        int trackDelta;
        float earliestStart;  // seconds
        float groupLeftPx, groupRightPx;
        float dxPx;           // current horizontal shift, after clamping and snapping
        float downRawX, downRawY, lastRawX, lastRawY;
        /** The finger has left the press point by Constants.CLIP_DRAG_SLOP_THRESHOLD_DP: from then on the ghosts follow it. */
        boolean slopPassed;
        int downScrollX;
    }

    /** The lengths of the clips on both sides of the transition at the end of clip {@code i} (its own twice when nothing follows it). */
    private static float[] transitionSides(Track track, int i) {
        float a = track.clips.get(i).duration;
        return new float[]{a, i + 1 < track.clips.size() ? track.clips.get(i + 1).duration : a};
    }

    public static class TransitionClip implements Serializable, UnknownKeysHolder {

        /** Keys of this object's JSON that this build has no field for (another platform's), kept across a save. See ProjectGson. */
        private transient JsonObject unknownKeys;
        @Override public JsonObject getUnknownKeys() { return unknownKeys; }
        @Override public void setUnknownKeys(JsonObject keys) { unknownKeys = keys; }
        @Expose
        public int trackIndex;
        @Expose
        public float startTime;
        @Expose
        public float duration;

        @Expose
        public EffectTemplate effect; // e.g. xfade, zoom, etc.

        @Expose
        public TransitionMode mode;

        /**
         * Seconds from the cut to the middle of the blend, used when {@link #custom} is on. Null in a file made before it existed: OVERLAP
         * ran up to the cut then (see {@link #timing}). Every transition written since has a number here.
         */
        @Expose
        public Float offset;
        /** The Custom mode: {@link #offset} says where the blend sits. A separate flag, because older versions fail on a mode they don't know (they play Overlap). */
        @Expose
        public boolean custom;

        /** When the blend happens. Ask this, not {@link #mode}. */
        public com.vanvatcorporation.doubleclips.TransitionTiming.Mode timing() {
            if (custom) return com.vanvatcorporation.doubleclips.TransitionTiming.Mode.CUSTOM;
            if (mode == null) return com.vanvatcorporation.doubleclips.TransitionTiming.Mode.OVERLAP;
            if (mode == TransitionMode.OVERLAP && offset == null) return com.vanvatcorporation.doubleclips.TransitionTiming.Mode.END_FIRST;
            return com.vanvatcorporation.doubleclips.TransitionTiming.Mode.valueOf(mode.name());
        }

        /** The custom offset, 0 when there is none. */
        public float offsetSeconds() { return offset == null ? 0f : offset; }

        /** Chooses the mode; {@code offsetSeconds} counts for CUSTOM only. */
        public void setTiming(com.vanvatcorporation.doubleclips.TransitionTiming.Mode chosen, float offsetSeconds) {
            custom = chosen == com.vanvatcorporation.doubleclips.TransitionTiming.Mode.CUSTOM;
            mode = custom ? TransitionMode.OVERLAP : TransitionMode.valueOf(chosen.name());
            offset = custom ? offsetSeconds : 0f;
        }

        /** The longest this transition may be between clips of these lengths. */
        public float maxDuration(float aDuration, float bDuration) {
            return com.vanvatcorporation.doubleclips.TransitionTiming.maxDuration(timing(), aDuration, bDuration, offsetSeconds());
        }

        /** Where the blend is on the timeline, or null when it is too short to draw. */
        public com.vanvatcorporation.doubleclips.TransitionTiming.Window window(float aStart, float aDuration, float bDuration) {
            return com.vanvatcorporation.doubleclips.TransitionTiming.window(timing(), aStart, aDuration, bDuration, duration, offsetSeconds());
        }

        /** Copies when the blend happens (the mode and the offset) from {@code other}. */
        public void copyTimingFrom(TransitionClip other) {
            mode = other.mode;
            offset = other.offset;
            custom = other.custom;
        }

        public TransitionClip(Clip clipA, Clip clipB, float transitionDuration)
        {
            trackIndex = clipA.trackIndex;
            startTime = clipB.startTime - transitionDuration / 2;
            duration = transitionDuration;
            effect = new EffectTemplate("none", transitionDuration, startTime);
            mode = TransitionClip.TransitionMode.OVERLAP;
            offset = 0f;
        }

        public TransitionClip(Clip clipA)
        {
            trackIndex = clipA.trackIndex;
            startTime = 0;
            duration = 0;
            effect = new EffectTemplate("none", 0, startTime);
            mode = TransitionClip.TransitionMode.OVERLAP;
            offset = 0f;
        }


        public enum TransitionMode {
            END_FIRST,
            OVERLAP,
            BEGIN_SECOND
        }
    }



    public static class VideoSettings implements Serializable, UnknownKeysHolder {

        /** Keys of this object's JSON that this build has no field for (another platform's), kept across a save. See ProjectGson. */
        private transient JsonObject unknownKeys;
        @Override public JsonObject getUnknownKeys() { return unknownKeys; }
        @Override public void setUnknownKeys(JsonObject keys) { unknownKeys = keys; }
        int videoWidth;
        int videoHeight;
        int frameRate;
        int crf;
        int bitrate;
        int clipCap;
        String preset;
        String tune;
        boolean isStretchToFull;
        boolean useHardwareAccel;
        /** The file an export ends in ({@link com.vanvatcorporation.doubleclips.ExportFormat}); null in older projects = MP4. Same key on Desktop and iOS. */
        String exportFormat;
        /** How big an exported GIF gets ({@link com.vanvatcorporation.doubleclips.ExportFormat.GifSize}). */
        String exportGifSize;
        public String getExportFormat() { return exportFormat; }
        public void setExportFormat(String ext) { exportFormat = ext; }
        public String getExportGifSize() { return exportGifSize; }
        public void setExportGifSize(String id) { exportGifSize = id; }
        // "ffmpeg" or "opengl". Default ffmpeg: OpenGL export doesn't have feature
        // parity yet (single-clip only, no compositing/transitions/effects — see
        // OpenGLEditNative). Old saved project JSON won't have this field; Gson
        // leaves it null, loadSettingsFromProject below falls back to "ffmpeg".
        String renderEngine;
        // True once the user picked an engine. Until then every project exports with OpenGL (an old project's saved "ffmpeg"
        // was only the old default, not a choice).
        boolean renderEngineChosen;
        // Preview engine. false (default, and for old project.settings files that lack the field) =
        // GPU preview (PreviewEngine); true = the legacy per-clip-view preview.
        boolean legacyPreview;
        // "Use proxy": play / show the lightweight proxy copies instead of the original clips. OFF by default (making a proxy of a
        // large clip is expensive): null = never chosen here = off. Earlier builds stored it inverted as noProxyPreview, which every
        // file carries (false = on, the old default), so that key can't tell a choice from a default and is only WRITTEN now, kept
        // in step with proxyPreview so an older build opening the project reads the same thing.
        Boolean proxyPreview;
        boolean noProxyPreview;
        // On-canvas gizmo: true switches the snapping to canvas edges / other clips off. Stored inverted so
        // that settings files from before this existed (field absent -> false) keep snapping on.
        boolean noSnapGuides;
        public boolean isSnapGuides() { return !noSnapGuides; }
        public boolean isLegacyPreview() { return legacyPreview; }
        public boolean isUseProxyPreview() { return proxyPreview != null && proxyPreview; }
        public void setUseProxyPreview(boolean on) {
            proxyPreview = on;
            noProxyPreview = !on;
        }
        public VideoSettings(int videoWidth, int videoHeight, int frameRate, int crf, int clipCap, String preset, String tune, boolean isStretchToFull)
        {
            this.videoWidth = videoWidth;
            this.videoHeight = videoHeight;
            this.frameRate = frameRate;
            this.crf = crf;
            this.bitrate = 15;
            this.clipCap = clipCap;
            this.preset = preset;
            this.tune = tune;
            this.isStretchToFull = isStretchToFull;
            this.useHardwareAccel = true;
            this.renderEngine = "opengl";
            this.noProxyPreview = true;   // a new project: "Use proxy" off (an older build reads this key)
        }

        public VideoSettings(int videoWidth, int videoHeight, int frameRate, int crf, int clipCap, String preset, String tune)
        {
            this.videoWidth = videoWidth;
            this.videoHeight = videoHeight;
            this.frameRate = frameRate;
            this.crf = crf;
            this.bitrate = 15;
            this.clipCap = clipCap;
            this.preset = preset;
            this.tune = tune;
            this.isStretchToFull = false;
            this.useHardwareAccel = true;
            this.renderEngine = "opengl";
            this.noProxyPreview = true;   // a new project: "Use proxy" off (an older build reads this key)
        }

        public int getVideoWidth() {
            return videoWidth;
        }
        public int getVideoHeight() {
            return videoHeight;
        }
        public int getFrameRate() {
            return frameRate;
        }
        public int getCRF() {
            return crf;
        }
        public int getBitrate() {
            return bitrate;
        }
        public int getClipCap() {
            return clipCap;
        }
        public String getPreset() {
            return preset;
        }
        public String getTune() {
            return tune;
        }
        public boolean isStretchToFull() {
            return isStretchToFull;
        }
        public boolean isUseHardwareAccel() {
            return useHardwareAccel;
        }
        public String getRenderEngine() {
            return renderEngineChosen && renderEngine != null ? renderEngine : "opengl";
        }
        public void setRenderEngine(String renderEngine) {
            this.renderEngine = renderEngine;
            this.renderEngineChosen = true;
        }
        public boolean isOpenGlRenderEngine() {
            return "opengl".equals(getRenderEngine());
        }


        /**
         * Special getter for rendering
         * @param isTemplate distinguish the render type reason
         * @return width output by the type accordingly
         */
        public String getRenderVideoWidth(boolean isTemplate) {
            return isTemplate ? Constants.DEFAULT_TEMPLATE_CLIP_SCALE_WIDTH_MARK : String.valueOf(videoWidth);
        }
        /**
         * Special getter for rendering
         * @param isTemplate distinguish the render type reason
         * @return width output by the type accordingly
         */
        public String getRenderVideoHeight(boolean isTemplate) {
            return isTemplate ? Constants.DEFAULT_TEMPLATE_CLIP_SCALE_HEIGHT_MARK : String.valueOf(videoHeight);
        }


        public void saveSettings(Context context, MainAreaScreen.ProjectData data) {
            IOHelper.writeToFile(context, IOHelper.CombinePath(data.getProjectPath(), Constants.DEFAULT_VIDEO_SETTINGS_FILENAME), toFile());
        }
        /** Plain layout like before, plus the keys this build doesn't know. */
        String toFile() { return ProjectGson.forLoad().toJson(this); }
        public void loadSettingsFromProject(Context context, MainAreaScreen.ProjectData data)
        {
            VideoSettings loadSettings = loadSettings(context, data);
            if (loadSettings == null) return;       // no readable file: keep what we have
            this.videoWidth = loadSettings.videoWidth;
            this.videoHeight = loadSettings.videoHeight;
            this.frameRate = loadSettings.frameRate;
            this.crf = loadSettings.crf;
            this.bitrate = loadSettings.bitrate > 0 ? loadSettings.bitrate : 15;
            this.clipCap = loadSettings.clipCap;
            this.preset = loadSettings.preset;
            this.tune = loadSettings.tune;
            this.isStretchToFull = loadSettings.isStretchToFull;
            this.useHardwareAccel = loadSettings.useHardwareAccel;
            this.renderEngine = loadSettings.renderEngine != null ? loadSettings.renderEngine : "opengl";
            this.renderEngineChosen = loadSettings.renderEngineChosen;
            this.exportFormat = loadSettings.exportFormat;
            this.exportGifSize = loadSettings.exportGifSize;
        }
        public static VideoSettings loadSettings(Context context, MainAreaScreen.ProjectData data) {
            return ProjectGson.forLoad().fromJson(IOHelper.readFromFile(context, IOHelper.CombinePath(data.getProjectPath(), Constants.DEFAULT_VIDEO_SETTINGS_FILENAME)), VideoSettings.class);
        }

        /*
        // Low
videoWidth = 640;
videoHeight = 360;
frameRate = 24;

// Medium
videoWidth = 1280;
videoHeight = 720;
frameRate = 30;

// High
videoWidth = 1920;
videoHeight = 1080;
frameRate = 60;

         */


        public class FfmpegPreset
        {
            public static final String PLACEBO = "placebo";
            public static final String VERYSLOW = "veryslow";
            public static final String SLOWER = "slower";
            public static final String SLOW = "slow";
            public static final String MEDIUM = "medium";
            public static final String FAST = "fast";
            public static final String FASTER = "faster";
            public static final String VERYFAST = "veryfast";
            public static final String SUPERFAST = "superfast";
            public static final String ULTRAFAST = "ultrafast";
        }

        public class FfmpegTune
        {
            public static final String FILM = "film";
            public static final String ANIMATION = "animation";
            public static final String GRAIN = "grain";
            public static final String STILLIMAGE = "stillimage";
            public static final String FASTDECODE = "fastdecode";
            public static final String ZEROLATENCY = "zerolatency";
        }

    }
    public static class VideoProperties implements Serializable, UnknownKeysHolder {

        /** Keys of this object's JSON that this build has no field for (another platform's), kept across a save. See ProjectGson. */
        private transient JsonObject unknownKeys;
        @Override public JsonObject getUnknownKeys() { return unknownKeys; }
        @Override public void setUnknownKeys(JsonObject keys) { unknownKeys = keys; }
        @Expose
        public float valuePosX;
        @Expose
        public float valuePosY;
        @Expose
        public float valueRot;
        @Expose
        public float valueScaleX;
        @Expose
        public float valueScaleY;
        @Expose
        public float valueOpacity;
        @Expose
        public float valueSpeed;
        @Expose
        public float valueVolume;
        @Expose
        public float valueHue;
        @Expose
        public float valueSaturation;
        @Expose
        public float valueBrightness;
        @Expose
        public float valueTemperature;
        /** Normalized pivot X within the scaled clip [0.0 = left … 1.0 = right].
         *  PosX/PosY represent the canvas position of this pivot point.
         *  Default 0.5 (centre) — Gson leaves the field at this value when loading
         *  old project JSON that doesn't contain the field, preserving backwards
         *  compatibility for unrotated clips. */
        @Expose
        public float valuePivotX;
        /** Internal crop of THIS clip's picture (not the media file): the content is magnified by valueCropZoom (>= 1) inside the
         *  clip's own frame; valueCropPanX/Y (-1..1) slide the visible window (0 = centred). Not keyframed. */
        @Expose
        public float valueCropZoom = 1f;
        /** The crop box's shape and turn: its height is valueCropZoom x valueCropRatio times smaller than the picture (1 = the frame's own
         *  shape, else it is shown undistorted inside the frame), valueCropRot degrees clockwise. See CropBox. */
        @Expose
        public float valueCropRatio = 1f;
        @Expose
        public float valueCropRot = 0f;
        @Expose
        public float valueCropPanX = 0f;
        /** Perspective: how far the corners 0 TL, 1 TR, 2 BR, 3 BL are pulled, as fractions of the clip's box (see Perspective). Keyframed like the crop. */
        public float valuePerspX0 = 0f;
        public float valuePerspY0 = 0f;
        public float valuePerspX1 = 0f;
        public float valuePerspY1 = 0f;
        public float valuePerspX2 = 0f;
        public float valuePerspY2 = 0f;
        public float valuePerspX3 = 0f;
        public float valuePerspY3 = 0f;
        @Expose
        public float valueCropPanY = 0f;
        /** Mirror of THIS clip's picture (left/right, top/bottom); not keyframed. */
        @Expose
        public boolean flipH = false;
        @Expose
        public boolean flipV = false;
        /** The clip's perspective: x and y of the corners TL, TR, BR, BL, how far each is pulled, as fractions of the box (see Perspective). */
        public float[] perspective() {
            return new float[]{valuePerspX0, valuePerspY0, valuePerspX1, valuePerspY1, valuePerspX2, valuePerspY2, valuePerspX3, valuePerspY3};
        }

        public void setPerspective(float[] c) {
            valuePerspX0 = c == null ? 0f : c[0];
            valuePerspY0 = c == null ? 0f : c[1];
            valuePerspX1 = c == null ? 0f : c[2];
            valuePerspY1 = c == null ? 0f : c[3];
            valuePerspX2 = c == null ? 0f : c[4];
            valuePerspY2 = c == null ? 0f : c[5];
            valuePerspX3 = c == null ? 0f : c[6];
            valuePerspY3 = c == null ? 0f : c[7];
        }

        public boolean hasCrop() { return valueCropZoom > 1.0001f || valueCropRatio != 1f || valueCropRot != 0f; }
        @Expose
        public float valuePivotY;
        /**
         * An effect clip's strength, only ever animated (an effect's static strength is its params["intensity"], so this
         * is never read for a clip without a "strength" keyframe). iOS's valueStrength: same key, default 1.
         */
        @Expose
        public float valueStrength = 1;
        /**
         * What the chroma-key sliders (see {@link ChromaKey}) were in a keyframe, per key per slider ({@link ValueType#chromaIndex()}).
         * Only keyframes ever carry them: the plain values live in the ChromaKey itself, so this stays null (and out of the file)
         * for a clip's own properties and for any keyframe that doesn't key a slider. Desktop's "valueChroma".
         */
        @Expose
        public float[] valueChroma;
        /**
         * The Motion panel's Blur / Blend sliders (0 ... 100), plain or keyframed (channels "motionBlur" / "motionBlend"; the
         * names iOS and desktop use). Like the strength they are held only by a keyframe that lists them.
         */
        @Expose
        public float valueMotionBlur = ClipMotionBlur.DEFAULT_BLUR;
        @Expose
        public float valueMotionBlend = ClipMotionBlur.DEFAULT_BLEND;
        /**
         * The clip's audio effects (see AudioFx), plain or keyframed (channels "audioGain", "audioPan", "audioLeft", "audioRight",
         * "audioPitch"): gain in dB, pan -1 ... 1, left / right channel volume (1 = as is), pitch in semitones. Held only by a keyframe
         * that lists them.
         */
        @Expose public float valueAudioGain = 0f;
        @Expose public float valueAudioPan = 0f;
        @Expose public float valueAudioLeft = 1f;
        @Expose public float valueAudioRight = 1f;
        @Expose public float valueAudioPitch = 0f;
        /** Strength of the clip's In / Out animation, only ever animated (the plain one is AnimationClip.strength). */
        @Expose public float valueAnimInStrength = 1f;
        @Expose public float valueAnimOutStrength = 1f;

        public VideoProperties()
        {
            this.valuePosX = 0;
            this.valuePosY = 0;
            this.valueRot = 0;
            this.valueScaleX = 1;
            this.valueScaleY = 1;
            this.valueOpacity = 1;
            this.valueSpeed = 1;
            this.valueVolume = 1;
            this.valueHue = 0;
            this.valueSaturation = 1;
            this.valueBrightness = 0;
            this.valueTemperature = 6500;
            this.valuePivotX = 0.5f;
            this.valuePivotY = 0.5f;
            this.valueAudioLeft = 1;
            this.valueAudioRight = 1;
        }
        public VideoProperties(float valuePosX, float valuePosY,
                               float valueRot,
                               float valueScaleX, float valueScaleY,
                               float valuePivotX, float valuePivotY,
                               float valueOpacity, float valueSpeed,
                               float valueVolume,
                               float valueHue, float valueSaturation,
                               float valueBrightness, float valueTemperature)
        {
            this.valuePosX = valuePosX;
            this.valuePosY = valuePosY;
            this.valueRot = valueRot;
            this.valueScaleX = valueScaleX;
            this.valueScaleY = valueScaleY;
            this.valuePivotX = valuePivotX;
            this.valuePivotY = valuePivotY;
            this.valueOpacity = valueOpacity;
            this.valueSpeed = valueSpeed;
            this.valueVolume = valueVolume;
            this.valueHue = valueHue;
            this.valueSaturation = valueSaturation;
            this.valueBrightness = valueBrightness;
            this.valueTemperature = valueTemperature;
        }

        public VideoProperties(VideoProperties properties)
        {
            copyUnknownKeysFrom(properties);
            this.valuePosX = properties.valuePosX;
            this.valueCropZoom = properties.valueCropZoom;
            this.valueCropRatio = properties.valueCropRatio;
            this.valueCropRot = properties.valueCropRot;
            this.valueCropPanX = properties.valueCropPanX;
            this.valueCropPanY = properties.valueCropPanY;
            setPerspective(properties.perspective());
            this.flipH = properties.flipH;
            this.flipV = properties.flipV;
            this.valuePosY = properties.valuePosY;
            this.valueRot = properties.valueRot;
            this.valueScaleX = properties.valueScaleX;
            this.valueScaleY = properties.valueScaleY;
            this.valuePivotX = properties.valuePivotX;
            this.valuePivotY = properties.valuePivotY;
            this.valueOpacity = properties.valueOpacity;
            this.valueSpeed = properties.valueSpeed;
            this.valueVolume = properties.valueVolume;
            this.valueHue = properties.valueHue;
            this.valueSaturation = properties.valueSaturation;
            this.valueBrightness = properties.valueBrightness;
            this.valueTemperature = properties.valueTemperature;
            this.valueStrength = properties.valueStrength;
            this.valueChroma = properties.valueChroma == null ? null : properties.valueChroma.clone();
            this.valueMotionBlur = properties.valueMotionBlur;
            this.valueMotionBlend = properties.valueMotionBlend;
            this.valueAudioGain = properties.valueAudioGain;
            this.valueAudioPan = properties.valueAudioPan;
            this.valueAudioLeft = properties.valueAudioLeft;
            this.valueAudioRight = properties.valueAudioRight;
            this.valueAudioPitch = properties.valueAudioPitch;
            this.valueAnimInStrength = properties.valueAnimInStrength;
            this.valueAnimOutStrength = properties.valueAnimOutStrength;
        }

        public float getValue(ValueType valueType) {

            switch (valueType)
            {
                case PosX:
                    return valuePosX;
                case PosY:
                    return valuePosY;
                case Rot:
                    return valueRot;
                case RotInRadians:
                    return (float) Math.toRadians(valueRot);
                case ScaleX:
                    return valueScaleX;
                case ScaleY:
                    return valueScaleY;
                case PivotX:
                    return valuePivotX;
                case PivotY:
                    return valuePivotY;
                case Opacity:
                    return valueOpacity;
                case Speed:
                    return valueSpeed;
                case Volume:
                    return valueVolume;
                case Hue:
                    return valueHue;
                case Saturation:
                    return valueSaturation;
                case Brightness:
                    return valueBrightness;
                case Temperature:
                    return valueTemperature;
                case Strength:
                    return valueStrength;
                case MotionBlur:
                    return valueMotionBlur;
                case MotionBlend:
                    return valueMotionBlend;
                case AudioGain:
                    return valueAudioGain;
                case AudioPan:
                    return valueAudioPan;
                case AudioLeft:
                    return valueAudioLeft;
                case AudioRight:
                    return valueAudioRight;
                case AudioPitch:
                    return valueAudioPitch;
                case AnimInStrength:
                    return valueAnimInStrength;
                case AnimOutStrength:
                    return valueAnimOutStrength;
                case CropZoom:
                    return valueCropZoom;
                case CropRatio:
                    return valueCropRatio;
                case CropRot:
                    return valueCropRot;
                case CropPanX:
                    return valueCropPanX;
                case CropPanY:
                    return valueCropPanY;
                case PerspX0: return valuePerspX0;
                case PerspY0: return valuePerspY0;
                case PerspX1: return valuePerspX1;
                case PerspY1: return valuePerspY1;
                case PerspX2: return valuePerspX2;
                case PerspY2: return valuePerspY2;
                case PerspX3: return valuePerspX3;
                case PerspY3: return valuePerspY3;
                default:
                    if (valueType.isChroma()) return valueChroma == null ? 0f : valueChroma[valueType.chromaIndex()];
                    return 1;

            }
        }

        /** What the reset buttons go back to. */
        public static float defaultOf(ValueType type) {
            switch (type) {
                case ScaleX: case ScaleY: case Opacity: case Speed: case Volume: case Saturation: return 1f;
                case PivotX: case PivotY: return 0.5f;
                case Temperature: return 6500f;
                default: return 0f;
            }
        }

        public void setValue(float v, ValueType valueType) {

            switch (valueType)
            {
                case PosX:
                    valuePosX = v;
                    break;
                case PosY:
                    valuePosY = v;
                    break;
                case Rot:
                    valueRot = v;
                    break;
                case ScaleX:
                    valueScaleX = v;
                    break;
                case ScaleY:
                    valueScaleY = v;
                    break;
                case PivotX:
                    valuePivotX = v;
                    break;
                case PivotY:
                    valuePivotY = v;
                    break;
                case Opacity:
                    valueOpacity = v;
                    break;
                case Speed:
                    valueSpeed = v;
                    break;
                case Volume:
                    valueVolume = v;
                    break;
                case Hue:
                    valueHue = v;
                    break;
                case Saturation:
                    valueSaturation = v;
                    break;
                case Brightness:
                    valueBrightness = v;
                    break;
                case Temperature:
                    valueTemperature = v;
                    break;
                case Strength:
                    valueStrength = v;
                    break;
                case MotionBlur:
                    valueMotionBlur = v;
                    break;
                case MotionBlend:
                    valueMotionBlend = v;
                    break;
                case AudioGain:
                    valueAudioGain = v;
                    break;
                case AudioPan:
                    valueAudioPan = v;
                    break;
                case AudioLeft:
                    valueAudioLeft = v;
                    break;
                case AudioRight:
                    valueAudioRight = v;
                    break;
                case AudioPitch:
                    valueAudioPitch = v;
                    break;
                case AnimInStrength:
                    valueAnimInStrength = v;
                    break;
                case AnimOutStrength:
                    valueAnimOutStrength = v;
                    break;
                case CropZoom:
                    valueCropZoom = v;
                    break;
                case CropRatio:
                    valueCropRatio = v;
                    break;
                case CropRot:
                    valueCropRot = v;
                    break;
                case CropPanX:
                    valueCropPanX = v;
                    break;
                case CropPanY:
                    valueCropPanY = v;
                    break;
                case PerspX0: valuePerspX0 = v; break;
                case PerspY0: valuePerspY0 = v; break;
                case PerspX1: valuePerspX1 = v; break;
                case PerspY1: valuePerspY1 = v; break;
                case PerspX2: valuePerspX2 = v; break;
                case PerspY2: valuePerspY2 = v; break;
                case PerspX3: valuePerspX3 = v; break;
                case PerspY3: valuePerspY3 = v; break;
                default:
                    if (valueType.isChroma()) {
                        if (valueChroma == null) {
                            if (v == 0f) break; // nothing to keep: stay null
                            valueChroma = new float[ChromaKey.MAX_KEYS * ChromaKey.PARAM_COUNT];
                        }
                        valueChroma[valueType.chromaIndex()] = v;
                    }
                    break;
            }
        }

        public void setAllValue(float valuePosX, float valuePosY, float valueRot, float valueScaleX, float valueScaleY, float valuePivotX, float valuePivotY, float valueHue, float valueOpacity, float valueSpeed, float valueVolume, float valueSaturation, float valueBrightness, float valueTemperature) {
            setValue(valuePosX, VideoProperties.ValueType.PosX);
            setValue(valuePosY, VideoProperties.ValueType.PosY);
            setValue(valueRot, VideoProperties.ValueType.Rot);
            setValue(valueScaleX, VideoProperties.ValueType.ScaleX);
            setValue(valueScaleY, VideoProperties.ValueType.ScaleY);
            setValue(valuePivotX, VideoProperties.ValueType.PivotX);
            setValue(valuePivotY, VideoProperties.ValueType.PivotY);
            setValue(valueHue, VideoProperties.ValueType.Hue);

            setValue(valueOpacity, VideoProperties.ValueType.Opacity);
            setValue(valueSpeed, VideoProperties.ValueType.Speed);
            setValue(valueVolume, VideoProperties.ValueType.Volume);
            setValue(valueSaturation, VideoProperties.ValueType.Saturation);
            setValue(valueBrightness, VideoProperties.ValueType.Brightness);
            setValue(valueTemperature, VideoProperties.ValueType.Temperature);
        }

        public enum ValueType {
            PosX, PosY, Rot, RotInRadians, ScaleX, ScaleY, PivotX, PivotY, Opacity, Speed, Volume, Hue, Saturation, Brightness, Temperature,
            /** An effect clip's strength (iOS .strength): not in {@link #CHANNELS}, an "all properties" keyframe never holds it. */
            Strength,
            /** The Motion panel's sliders: like Strength, not in {@link #CHANNELS}. Before the chroma constants, which have to stay the LAST ones. */
            MotionBlur, MotionBlend,
            /** The audio effects (AudioFx): like Strength, not in CHANNELS; only a keyframe that names one holds it. Before the chroma constants. */
            AudioGain, AudioPan, AudioLeft, AudioRight, AudioPitch,
            /** The strength of the In / Out animation: like Strength, not in CHANNELS; only a keyframe that names one holds it. */
            AnimInStrength, AnimOutStrength,
            /** The internal crop (zoom, pan X, pan Y): like the strengths, not in CHANNELS; only a keyframe that names one holds it. */
            CropZoom, CropRatio, CropRot, CropPanX, CropPanY,
            /** The perspective corners (x, y of TL, TR, BR, BL): like the crop, only a keyframe that names one holds it. */
            PerspX0, PerspY0, PerspX1, PerspY1, PerspX2, PerspY2, PerspX3, PerspY3,
            // The chroma-key sliders (see ChromaKey), one per key per slider: the LAST constants, in this order, which isChroma() and
            // chromaIndex() rely on. Not in CHANNELS either: only a keyframe that names one holds it. Raising ChromaKey.MAX_KEYS
            // needs a group more here.
            ChromaIntensity0, ChromaShadow0, ChromaFeather0, ChromaCleanUp0,
            ChromaIntensity1, ChromaShadow1, ChromaFeather1, ChromaCleanUp1,
            ChromaIntensity2, ChromaShadow2, ChromaFeather2, ChromaCleanUp2,
            ChromaIntensity3, ChromaShadow3, ChromaFeather3, ChromaCleanUp3,
            ChromaIntensity4, ChromaShadow4, ChromaFeather4, ChromaCleanUp4,
            ChromaIntensity5, ChromaShadow5, ChromaFeather5, ChromaCleanUp5;

            static {
                if (values().length - ChromaIntensity0.ordinal() != ChromaKey.MAX_KEYS * ChromaKey.PARAM_COUNT) {
                    throw new IllegalStateException("ValueType has " + (values().length - ChromaIntensity0.ordinal())
                            + " chroma constants but ChromaKey.MAX_KEYS * PARAM_COUNT is " + ChromaKey.MAX_KEYS * ChromaKey.PARAM_COUNT);
                }
            }

            /** One of the chroma-key sliders. */
            public boolean isChroma() { return ordinal() >= ChromaIntensity0.ordinal(); }
            /** 0 ... MAX_KEYS * PARAM_COUNT - 1: the slot in {@link VideoProperties#valueChroma}. */
            public int chromaIndex() { return ordinal() - ChromaIntensity0.ordinal(); }
            /** Which key of the clip's list (0-based) this chroma slider belongs to. */
            public int chromaKey() { return chromaIndex() / ChromaKey.PARAM_COUNT; }
            /** Which slider: ChromaKey.INTENSITY ... CLEAN_UP. */
            public int chromaParam() { return chromaIndex() % ChromaKey.PARAM_COUNT; }

            /** The channel of slider {@code param} (ChromaKey.INTENSITY ...) of key number {@code key} (0 ... MAX_KEYS - 1). */
            public static ValueType chroma(int key, int param) {
                if (key < 0 || key >= ChromaKey.MAX_KEYS || param < 0 || param >= ChromaKey.PARAM_COUNT) {
                    throw new IndexOutOfBoundsException("chroma key " + key + ", slider " + param);
                }
                return values()[ChromaIntensity0.ordinal() + key * ChromaKey.PARAM_COUNT + param];
            }

            /**
             * The properties an "all properties" keyframe holds (RotInRadians is only Rot in radians), in the order of
             * {@link KeyframeChannels#ALL}.
             */
            /** The audio effects that can be keyed. */
            public static final ValueType[] AUDIO_TYPES = {AudioGain, AudioPan, AudioLeft, AudioRight, AudioPitch};

            /** The perspective corners: x, y of TL, TR, BR, BL. */
            public static final ValueType[] PERSPECTIVE = {PerspX0, PerspY0, PerspX1, PerspY1, PerspX2, PerspY2, PerspX3, PerspY3};

            public static final ValueType[] CHANNELS = {
                    PosX, PosY, Rot, ScaleX, ScaleY, PivotX, PivotY, Opacity, Speed, Volume, Hue, Saturation, Brightness, Temperature
            };

            /** What the clip sheet has a row for. */
            public static final ValueType[] SHEET = java.util.stream.Stream.concat(java.util.Arrays.stream(CHANNELS), java.util.Arrays.stream(PERSPECTIVE)).toArray(ValueType[]::new);

            /** The name a keyframe's {@code channels} list uses for this property ("posX", "scaleY"...): iOS's raw values. */
            public String channelName() {
                String n = this == RotInRadians ? "Rot" : name();
                return Character.toLowerCase(n.charAt(0)) + n.substring(1);
            }

            /** The property a {@link #channelName()} names, or null (a name this build doesn't know, like iOS's "strength"). */
            public static ValueType fromChannelName(String channelName) {
                for (ValueType type : CHANNELS) {
                    if (type.channelName().equals(channelName)) return type;
                }
                if (Strength.channelName().equals(channelName)) return Strength;
                if (MotionBlur.channelName().equals(channelName)) return MotionBlur;
                if (MotionBlend.channelName().equals(channelName)) return MotionBlend;
                for (ValueType type : AUDIO_TYPES) if (type.channelName().equals(channelName)) return type;
                if (AnimInStrength.channelName().equals(channelName)) return AnimInStrength;
                if (AnimOutStrength.channelName().equals(channelName)) return AnimOutStrength;
                if (CropZoom.channelName().equals(channelName)) return CropZoom;
                if (CropRatio.channelName().equals(channelName)) return CropRatio;
                if (CropRot.channelName().equals(channelName)) return CropRot;
                if (CropPanX.channelName().equals(channelName)) return CropPanX;
                if (CropPanY.channelName().equals(channelName)) return CropPanY;
                for (ValueType type : PERSPECTIVE) if (type.channelName().equals(channelName)) return type;
                if (channelName != null && channelName.startsWith(KeyframeChannels.CHROMA_PREFIX)) {
                    for (ValueType type : values()) if (type.isChroma() && type.channelName().equals(channelName)) return type;
                }
                return null;
            }

            /** How the editor names the property: "Pos X", "Scale Y", "Rotation"... */
            public String displayName() {
                switch (this) {
                    case PosX: return "Pos X";
                    case PosY: return "Pos Y";
                    case Rot: case RotInRadians: return "Rotation";
                    case ScaleX: return "Scale X";
                    case ScaleY: return "Scale Y";
                    case PivotX: return "Pivot X";
                    case PivotY: return "Pivot Y";
                    case MotionBlur: return "Motion blur";
                    case MotionBlend: return "Motion blend";
                    case AudioGain: return "Audio gain";
                    case AudioPan: return "Audio pan";
                    case AudioLeft: return "Audio left volume";
                    case AudioRight: return "Audio right volume";
                    case AudioPitch: return "Audio pitch";
                    case AnimInStrength: return "In animation strength";
                    case AnimOutStrength: return "Out animation strength";
                    case CropZoom: return "Crop zoom";
                    case CropRatio: return "Crop shape";
                    case CropRot: return "Crop rotation";
                    case CropPanX: return "Crop pan X";
                    case CropPanY: return "Crop pan Y";
                    case PerspX0: return "Perspective top left X";
                    case PerspY0: return "Perspective top left Y";
                    case PerspX1: return "Perspective top right X";
                    case PerspY1: return "Perspective top right Y";
                    case PerspX2: return "Perspective bottom right X";
                    case PerspY2: return "Perspective bottom right Y";
                    case PerspX3: return "Perspective bottom left X";
                    case PerspY3: return "Perspective bottom left Y";
                    default:
                        if (isChroma()) {
                            String[] params = {"intensity", "shadow", "feather edge", "clean up edge"};
                            return "Chroma " + (chromaKey() + 1) + " " + params[chromaParam()];
                        }
                        return name();
                }
            }
        }
    }
    public static class Keyframe implements Serializable, UnknownKeysHolder {

        /** Keys of this object's JSON that this build has no field for (another platform's), kept across a save. See ProjectGson. */
        private transient JsonObject unknownKeys;
        @Override public JsonObject getUnknownKeys() { return unknownKeys; }
        @Override public void setUnknownKeys(JsonObject keys) { unknownKeys = keys; }
        @Expose
        private float time; // seconds, in local clip time
        @Expose private long frame; // frames, in local clip frame
        @Expose
        public VideoProperties value;
        @Expose
        public EasingType easing;
        /**
         * The properties this keyframe animates, by {@link VideoProperties.ValueType#channelName()}; null = all of them,
         * which is what every keyframe written before per-property keyframes means (see {@link KeyframeChannels}). iOS
         * writes it; names this build doesn't know are kept as they are.
         */
        @Expose
        public List<String> channels;


        public Keyframe(float time, VideoProperties value, EasingType easing)
        {
            this.time = time;
            this.value = value;
            this.easing = easing;
        }



        public float getLocalTime() {
            return time;
        }
        public void setLocalTime(float time) {
            this.time = time;
        }

        /** Does this keyframe hold {@code type}? (An old-style keyframe, channels == null, holds everything.) */
        public boolean animates(VideoProperties.ValueType type) {
            return KeyframeChannels.holds(channels, type.channelName());
        }

        /** Makes the keyframe hold (or stop holding) one property. Holding every property is stored as null. */
        public void animate(VideoProperties.ValueType type, boolean on) {
            channels = KeyframeChannels.with(channels, type.channelName(), on);
        }

        /** "All", or "Pos X, Scale Y": which properties this keyframe animates. */
        public String channelSummary() {
            if (channels == null) return I18n.t("All");
            StringBuilder sb = new StringBuilder();
            for (String name : channels) {
                if (sb.length() > 0) sb.append(", ");
                VideoProperties.ValueType type = VideoProperties.ValueType.fromChannelName(name);
                if (type != null) sb.append(I18n.t(type.displayName()));
                else if (!name.isEmpty()) sb.append(Character.toUpperCase(name.charAt(0))).append(name.substring(1));
            }
            return sb.toString();
        }

        /** An independent copy (own look, own channels list), for undo snapshots. */
        public Keyframe copy() {
            Keyframe c = new Keyframe(time, new VideoProperties(value), easing);
            c.frame = frame;
            c.channels = KeyframeChannels.copy(channels);
            c.copyUnknownKeysFrom(this);
            return c;
        }

        public long getLocalFrame() {
            return frame;
        }
        public void setLocalFrame(long frame) {
            this.frame = frame;
        }

        public float getGlobalTime(Clip clip) {
            return time + clip.startTime;
        }

        public boolean isWithinClip(Clip clip) {
            return (time >= 0 && time <= clip.duration);
        }
        public boolean isKeyframeExist(Clip clip) {
            boolean isExist = false;
            for (Keyframe keyframe : clip.keyframes.keyframes) {
                if(Math.abs(keyframe.time - this.time) <= Constants.TRACK_CLIPS_MINIMUM_KEYFRAME_SPACE_SECONDS)
                {
                    isExist = true;
                    break;
                }
            }
            return isExist;
        }
    }
    public static class AnimatedProperty implements Serializable, UnknownKeysHolder {

        /** Keys of this object's JSON that this build has no field for (another platform's), kept across a save. See ProjectGson. */
        private transient JsonObject unknownKeys;
        @Override public JsonObject getUnknownKeys() { return unknownKeys; }
        @Override public void setUnknownKeys(JsonObject keys) { unknownKeys = keys; }

        @Expose
        public List<Keyframe> keyframes = new ArrayList<>();
        public AnimatedProperty() {}

        public AnimatedProperty(AnimatedProperty keyframes) {
            copyUnknownKeysFrom(keyframes);
            this.keyframes.addAll(keyframes.keyframes);
        }

        /**
         * Get keyframe at global clip time
         * @param clip the clip that contains keyframe to get its global time
         * @param playheadTime the global time
         * @return keyframe that matched exactly the global time, null if there's no keyframe match the provided global time.
         */
        public Keyframe getKeyframeAtTime(Clip clip, float playheadTime)
        {
            for (Keyframe k : keyframes) {
                //if(k.getGlobalTime(clip) == playheadTime) return k;
                // Adjust tolerance (0.01s)
                if(Math.abs(k.getGlobalTime(clip) - playheadTime) <= Constants.TRACK_CLIPS_MINIMUM_KEYFRAME_SPACE_SECONDS) return k;
            }
            return null;
        }
        /**
         * One property of the clip at a global time. Only the keyframes that hold the property take part (an old-style
         * keyframe holds all of them); none holds it = the clip's static value (also when there are no keyframes at all).
         * Before the first keyframe that holds it, it holds that keyframe's value; after the last, the last one's.
         */
        public float getValueAtTime(Clip clip, float playheadTime, VideoProperties.ValueType valueType) {
            float staticValue = clip.videoProperties.getValue(valueType); // previously return -1, but it's not suitable for fallback
            if (keyframes.isEmpty()) return staticValue;
            // preprocessing the global time to match the local time of the clip
            return KeyframeChannels.valueAt(new KeyView(valueType), playheadTime - clip.startTime, staticValue);
        }

        /** Does any keyframe hold this property? (Otherwise it is just its static value.) */
        public boolean isAnimated(VideoProperties.ValueType type) {
            for (Keyframe k : keyframes) if (k.animates(type)) return true;
            return false;
        }

        /** Any keyframe at this local clip time (within the keyframe spacing), or null. */
        public Keyframe keyframeAtLocal(float localTime) {
            for (Keyframe k : keyframes) {
                if (Math.abs(k.getLocalTime() - localTime) <= Constants.TRACK_CLIPS_MINIMUM_KEYFRAME_SPACE_SECONDS) return k;
            }
            return null;
        }

        /** Index of the keyframe at this local time that holds {@code type}, or -1. */
        public int keyframeIndex(float localTime, VideoProperties.ValueType type) {
            for (int i = 0; i < keyframes.size(); i++) {
                Keyframe k = keyframes.get(i);
                if (Math.abs(k.getLocalTime() - localTime) <= Constants.TRACK_CLIPS_MINIMUM_KEYFRAME_SPACE_SECONDS && k.animates(type)) return i;
            }
            return -1;
        }

        /** Every property of the clip at a global time (static values for those no keyframe holds). */
        public VideoProperties resolved(Clip clip, float playheadTime) {
            VideoProperties look = new VideoProperties(clip.videoProperties);
            for (VideoProperties.ValueType type : VideoProperties.ValueType.CHANNELS) {
                look.setValue(getValueAtTime(clip, playheadTime, type), type);
            }
            return look;
        }

        /**
         * Gives {@code type} the value {@code value} at this local clip time: updates the keyframe that already holds it
         * there, makes a keyframe that is already there hold it, or adds a keyframe that holds only it (its stored look is
         * what every other property is at that moment, so nothing jumps).
         */
        public void setKey(VideoProperties.ValueType type, float localTime, float value, Clip clip, int frameRate, EasingType easing) {
            Keyframe here = keyframeAtLocal(localTime);
            if (here != null) {
                here.animate(type, true);
                here.value.setValue(value, type);
                return;
            }
            VideoProperties look = resolved(clip, clip.startTime + localTime);
            look.setValue(value, type);
            Keyframe added = new Keyframe(localTime, look, easing);
            added.channels = new ArrayList<>(Arrays.asList(type.channelName()));
            keyframes.add(added);
            sortKeyframe();
            reassignKeyframes(frameRate);
        }

        /**
         * Takes {@code type} off the keyframe at this local time (the keyframe goes when it holds nothing else). Returns the
         * value it had there, so the caller can keep the property at that value; null when there was no such keyframe.
         */
        public Float removeKey(VideoProperties.ValueType type, float localTime) {
            int i = keyframeIndex(localTime, type);
            if (i < 0) return null;
            Keyframe k = keyframes.get(i);
            float value = k.value.getValue(type);
            k.animate(type, false);
            if (KeyframeChannels.holdsNothing(k.channels)) keyframes.remove(i);
            return value;
        }

        /**
         * The toolbar's "keyframe" button: keys EVERY property at this local time from the look at that moment (so nothing
         * jumps). A keyframe of just some properties already there is made to hold all of them. Returns false when there was
         * nothing to do (outside the clip, or an all-property keyframe is already there).
         */
        public boolean keyAll(Clip clip, float localTime, int frameRate, EasingType easing) {
            if (localTime < 0f || localTime > clip.duration) return false;
            VideoProperties look = resolved(clip, clip.startTime + localTime);
            Keyframe here = keyframeAtLocal(localTime);
            if (here != null) {
                if (here.channels == null) return false;
                here.channels = null;
                here.value = look;
                return true;
            }
            keyframes.add(new Keyframe(localTime, look, easing));
            sortKeyframe();
            reassignKeyframes(frameRate);
            return true;
        }

        /** The keyframes as one property sees them, for {@link KeyframeChannels#valueAt}. */
        private final class KeyView implements KeyframeChannels.Keys {
            private final VideoProperties.ValueType type;

            KeyView(VideoProperties.ValueType type) { this.type = type; }

            @Override public int size() { return keyframes.size(); }
            @Override public boolean holds(int i) { return keyframes.get(i).animates(type); }
            @Override public float time(int i) { return keyframes.get(i).getLocalTime(); }
            @Override public float value(int i) { return keyframes.get(i).value.getValue(type); }
            @Override public float ease(int i, float t) { return AnimatedProperty.this.ease(t, keyframes.get(i).easing); }
        }
        public float getValueAtPoint(int keyframeIndex, VideoProperties.ValueType valueType) {
            if (keyframes.isEmpty()) return 0f;

            return keyframes.get(keyframeIndex).value.getValue(valueType);
        }

        private float lerp(float a, float b, float t) {
            return a + (b - a) * t;
        }

        /** The easing curve by type: 0..1 in, 0..1 out (NONE is always 0). Pure maths, also used by clip masks (ClipMaskResolver). */
        public static float ease(float t, EasingType type) {
            switch (type) {
                // None
                case NONE: return 0;

                // Linear
                case LINEAR: return t;

                // Sine
                case EASE_IN_SINE: return (float)(1 - Math.cos((t * Math.PI) / 2));
                case EASE_OUT_SINE: return (float)(Math.sin((t * Math.PI) / 2));
                case EASE_IN_OUT_SINE: return (float)(-(Math.cos(Math.PI * t) - 1) / 2);

                // Quadratic
                case EASE_IN_QUAD: return t * t;
                case EASE_OUT_QUAD: return (float)(1 - (1 - t) * (1 - t));
                case EASE_IN_OUT_QUAD: return t < 0.5f ? 2 * t * t : (float)(1 - Math.pow(-2 * t + 2, 2) / 2);

                // Cubic
                case EASE_IN_CUBIC: return t * t * t;
                case EASE_OUT_CUBIC: return (float)(1 - Math.pow(1 - t, 3));
                case EASE_IN_OUT_CUBIC: return t < 0.5f ? 4 * t * t * t : (float)(1 - Math.pow(-2 * t + 2, 3) / 2);

                // Quartic
                case EASE_IN_QUART: return t * t * t * t;
                case EASE_OUT_QUART: return (float)(1 - Math.pow(1 - t, 4));
                case EASE_IN_OUT_QUART: return t < 0.5f ? 8 * t * t * t * t : (float)(1 - Math.pow(-2 * t + 2, 4) / 2);

                // Quintic
                case EASE_IN_QUINT: return t * t * t * t * t;
                case EASE_OUT_QUINT: return (float)(1 - Math.pow(1 - t, 5));
                case EASE_IN_OUT_QUINT: return t < 0.5f ? 16 * t * t * t * t * t : (float)(1 - Math.pow(-2 * t + 2, 5) / 2);

                // Exponential
                case EASE_IN_EXPO: return (t == 0) ? 0 : (float)Math.pow(2, 10 * t - 10);
                case EASE_OUT_EXPO: return (t == 1) ? 1 : (float)(1 - Math.pow(2, -10 * t));
                case EASE_IN_OUT_EXPO:
                    if (t == 0) return 0;
                    if (t == 1) return 1;
                    return t < 0.5f
                            ? (float)(Math.pow(2, 20 * t - 10) / 2)
                            : (float)((2 - Math.pow(2, -20 * t + 10)) / 2);

                // Circular
                case EASE_IN_CIRC: return (float)(1 - Math.sqrt(1 - t * t));
                case EASE_OUT_CIRC: return (float)(Math.sqrt(1 - Math.pow(t - 1, 2)));
                case EASE_IN_OUT_CIRC:
                    return t < 0.5f
                            ? (float)((1 - Math.sqrt(1 - Math.pow(2 * t, 2))) / 2)
                            : (float)((Math.sqrt(1 - Math.pow(-2 * t + 2, 2)) + 1) / 2);

                // Back
                case EASE_IN_BACK: {
                    float c1 = 1.70158f;
                    float c3 = c1 + 1;
                    return c3 * t * t * t - c1 * t * t;
                }
                case EASE_OUT_BACK: {
                    float c1 = 1.70158f;
                    float c3 = c1 + 1;
                    return (float)(1 + c3 * Math.pow(t - 1, 3) + c1 * Math.pow(t - 1, 2));
                }
                case EASE_IN_OUT_BACK: {
                    float c1 = 1.70158f;
                    float c2 = c1 * 1.525f;
                    return t < 0.5f
                            ? (float)(Math.pow(2 * t, 2) * ((c2 + 1) * 2 * t - c2)) / 2
                            : (float)((Math.pow(2 * t - 2, 2) * ((c2 + 1) * (t * 2 - 2) + c2) + 2) / 2);
                }

                // Elastic
                case EASE_IN_ELASTIC:
                    if (t == 0) return 0;
                    if (t == 1) return 1;
                    return (float)(-Math.pow(2, 10 * t - 10) * Math.sin((t * 10 - 10.75) * ((2 * Math.PI) / 3)));
                case EASE_OUT_ELASTIC:
                    if (t == 0) return 0;
                    if (t == 1) return 1;
                    return (float)(Math.pow(2, -10 * t) * Math.sin((t * 10 - 0.75) * ((2 * Math.PI) / 3)) + 1);
                case EASE_IN_OUT_ELASTIC:
                    if (t == 0) return 0;
                    if (t == 1) return 1;
                    return t < 0.5f
                            ? (float)(-(Math.pow(2, 20 * t - 10) * Math.sin((20 * t - 11.125) * ((2 * Math.PI) / 4.5))) / 2)
                            : (float)((Math.pow(2, -20 * t + 10) * Math.sin((20 * t - 11.125) * ((2 * Math.PI) / 4.5))) / 2 + 1);

                // Bounce
                case EASE_IN_BOUNCE: return 1 - ease(1 - t, EasingType.EASE_OUT_BOUNCE);
                case EASE_OUT_BOUNCE:
                    if (t < 1 / 2.75f) {
                        return 7.5625f * t * t;
                    } else if (t < 2 / 2.75f) {
                        t -= 1.5f / 2.75f;
                        return 7.5625f * t * t + 0.75f;
                    } else if (t < 2.5 / 2.75) {
                        t -= 2.25f / 2.75f;
                        return 7.5625f * t * t + 0.9375f;
                    } else {
                        t -= 2.625f / 2.75f;
                        return 7.5625f * t * t + 0.984375f;
                    }
                case EASE_IN_OUT_BOUNCE:
                    return t < 0.5f
                            ? (1 - ease(1 - 2 * t, EasingType.EASE_OUT_BOUNCE)) / 2
                            : (1 + ease(2 * t - 1, EasingType.EASE_OUT_BOUNCE)) / 2;

                default: return t;
            }
        }

        /**
         * Reassign keyframe into the current timeline in respect of framePerSecond
         * @param framePerSecond
         */
        public void reassignKeyframes(int framePerSecond) {
            if (framePerSecond <= 0) return;

            for (Keyframe k : keyframes) {
                double currentTime = k.getLocalTime();

                // 1. Find which frame index we are closest to
                // Example: 3.14 * 30 = 94.2. Round(94.2) = 94.
                long closestFrameIndex = Math.round(currentTime * framePerSecond);

                k.setLocalTime(FrameHelper.calculateToNearestFrame(k.getLocalTime(), framePerSecond));
                k.setLocalFrame(closestFrameIndex);
            }
        }


        public void sortKeyframe() {
            keyframes.sort((o1, o2) -> (Float.compare(o1.time, o2.time)));
        }
    }
//    public static class SpringProperty implements Serializable {
//        public float mass = 1f;
//        public float stiffness = 12f;
//        public float damping = 0.5f;
//
//        public float getValueAt(float t) {
//            // Critically damped spring motion
//            return 1 - (float)Math.exp(-damping * t) * (1 + damping * t);
//        }
//    }

    public enum EasingType {
        // None
        NONE,

        // Linear
        LINEAR,

        // Sine
        EASE_IN_SINE,
        EASE_OUT_SINE,
        EASE_IN_OUT_SINE,

        // Quadratic
        EASE_IN_QUAD,
        EASE_OUT_QUAD,
        EASE_IN_OUT_QUAD,

        // Cubic
        EASE_IN_CUBIC,
        EASE_OUT_CUBIC,
        EASE_IN_OUT_CUBIC,

        // Quartic
        EASE_IN_QUART,
        EASE_OUT_QUART,
        EASE_IN_OUT_QUART,

        // Quintic
        EASE_IN_QUINT,
        EASE_OUT_QUINT,
        EASE_IN_OUT_QUINT,

        // Exponential
        EASE_IN_EXPO,
        EASE_OUT_EXPO,
        EASE_IN_OUT_EXPO,

        // Circular
        EASE_IN_CIRC,
        EASE_OUT_CIRC,
        EASE_IN_OUT_CIRC,

        // Back
        EASE_IN_BACK,
        EASE_OUT_BACK,
        EASE_IN_OUT_BACK,

        // Elastic
        EASE_IN_ELASTIC,
        EASE_OUT_ELASTIC,
        EASE_IN_OUT_ELASTIC,

        // Bounce
        EASE_IN_BOUNCE,
        EASE_OUT_BOUNCE,
        EASE_IN_OUT_BOUNCE
    }



    public static class ClipRenderer {
        public final Clip clip;

        private MediaExtractor videoExtractor;
        private MediaCodec videoDecoder;

        private MediaExtractor audioExtractor;
        private AudioTrack audioTrack;

        /** Applies "Mute project" to this clip's audio track (volume 0 while a voiceover take records). */
        /** The clip's track is muted (set when the renderer is built and when the track's switch changes). */
        volatile boolean trackMuted;

        /** Tells the level meter what this clip just played (nothing while its sound is muted). */
        private void meterPcm(byte[] pcm, int byteLength, int channels) {
            if (TimelineRenderer.projectMuted || trackMuted) return;
            com.vanvatcorporation.doubleclips.impl.AudioLevelMeterView.feed(this, pcm, byteLength, channels);
        }

        private void meterPcm(short[] pcm, int count, int channels) {
            if (TimelineRenderer.projectMuted || trackMuted) return;
            com.vanvatcorporation.doubleclips.impl.AudioLevelMeterView.feed(this, pcm, count, channels);
        }

        void applyProjectMute() {
            AudioTrack t = audioTrack;
            if (t == null) return;
            try {
                t.setVolume(TimelineRenderer.projectMuted || trackMuted ? 0f : 1f);
            } catch (RuntimeException ignored) {
            }
            applyPreviewSpeed();   // every place that starts the sound calls this: the speed goes with it
        }

        /** Plays this clip's sound at the preview speed, pitch kept (see TimelineRenderer.previewSpeed). */
        void applyPreviewSpeed() {
            AudioTrack t = audioTrack;
            if (t == null || android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M) return;
            float speed = Math.max(0.25f, Math.min(4f, TimelineRenderer.previewSpeed));
            try {
                android.media.PlaybackParams p = t.getPlaybackParams();
                if (Math.abs(p.getSpeed() - speed) < 1e-3f && Math.abs(p.getPitch() - 1f) < 1e-3f) return;
                t.setPlaybackParams(p.setSpeed(speed).setPitch(1f)
                        .setAudioFallbackMode(android.media.PlaybackParams.AUDIO_FALLBACK_MODE_DEFAULT));
            } catch (RuntimeException ignored) {
                // a speed this device's time-stretcher refuses: the sound stays at 1x, as before
            }
        }

        // Preallocate once as a field — not every call
        private ByteBuffer audioBuffer = ByteBuffer.allocate(32768); // larger for WAV chunks
        private byte[] audioChunk = new byte[32768];

        public boolean isPlaying;

        private TextureView textureView;
        private org.rajawali3d.view.SurfaceView surfaceView;
        private Context context;

        private ExecutorService renderThreadExecutorAudio = Executors.newFixedThreadPool(1);
        private ExecutorService renderThreadExecutorVideo = Executors.newFixedThreadPool(1);



        private Matrix matrix = new Matrix();
        private float scaleX = 1, scaleY = 1;
        private float rot = 0;
        private float posX = 0, posY = 0;
        private float pivotX = 0, pivotY = 0;
        private float opacity = 1;
        private float hue = 0;
        private float saturation = 1;
        private float brightness = 0;
        private float temperature = 6500;


        private float scaleMatrixX = 1, scaleMatrixY = 1;
        private float rotMatrix = 0;
        private float posMatrixX = 0, posMatrixY = 0;


        // true when PreviewEngine draws VIDEO/IMAGE clips: no per-clip view or video decoder here,
        // this renderer then only plays the clip's audio.
        private final boolean gpuVisuals;
        private MainAreaScreen.ProjectData data;

        private final EditingActivity hostActivity;

        public ClipRenderer(Context context, Clip clip, MainAreaScreen.ProjectData data, VideoSettings settings, EditingActivity editingActivity, FrameLayout previewViewGroup, TextView textCanvasControllerInfo, boolean gpuVisuals) {
            this.hostActivity = editingActivity;
            this.context = context;
            this.clip = clip;
            this.gpuVisuals = gpuVisuals;
            this.data = data;

            try
            {

                switch (clip.type)
                {
                    case VIDEO:
                    {

                        // VIDEO






                        visual:
                        {
                        if (gpuVisuals) break visual;
                        textureView = new TextureView(context);
                        textureView.setOpaque(false);
                        RelativeLayout.LayoutParams textureViewLayoutParams =
                                new RelativeLayout.LayoutParams(clip.width, clip.height);
                        previewViewGroup.addView(textureView, textureViewLayoutParams);


                        textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                            @Override
                            public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surfaceTexture, int width, int height) {
                                try {
                                    Surface surface = new Surface(surfaceTexture);

                                    // Step 1: Extractor setup
                                    videoExtractor = new MediaExtractor();
                                    videoExtractor.setDataSource(clip.getAbsoluteVideoSourcePath(data, settings.isUseProxyPreview())); // "Use proxy" off: the original

                                    int trackIndex = TimelineUtils.findMediaTrackIndex(videoExtractor, clip.type);
                                    videoExtractor.selectTrack(trackIndex);

                                    MediaFormat format = videoExtractor.getTrackFormat(trackIndex);

                                    // Step 2: Codec setup
                                    videoDecoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
                                    videoDecoder.configure(format, surface, null, 0);
                                    videoDecoder.start();


                                    surfaceTexture.setDefaultBufferSize(clip.width, clip.height); // or your target resolution

                                    posX = (EditingActivity.renderToPreviewConversionX(clip.videoProperties.getValue(VideoProperties.ValueType.PosX), settings.videoWidth));
                                    posY = (EditingActivity.renderToPreviewConversionY(clip.videoProperties.getValue(VideoProperties.ValueType.PosY), settings.videoHeight));
                                    scaleX = (EditingActivity.renderToPreviewConversionScalingX(clip.videoProperties.getValue(VideoProperties.ValueType.ScaleX), settings.videoWidth));
                                    scaleY = (EditingActivity.renderToPreviewConversionScalingY(clip.videoProperties.getValue(VideoProperties.ValueType.ScaleY), settings.videoHeight));
                                    rot = (clip.videoProperties.getValue(VideoProperties.ValueType.Rot));
                                    pivotX = clip.videoProperties.getValue(VideoProperties.ValueType.PivotX);
                                    pivotY = clip.videoProperties.getValue(VideoProperties.ValueType.PivotY);
                                    opacity = clip.videoProperties.getValue(VideoProperties.ValueType.Opacity);


                                    applyTransformation();
                                    applyPostTransformation();

                                } catch (Exception e) {
                                    LoggingManager.LogExceptionToNoteOverlay(context, e);
                                }
                            }

                            @Override
                            public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {
                                // Handle resize if needed
                            }

                            @Override
                            public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) {
                                return true; // release resources if needed
                            }

                            @Override
                            public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {
                                // Called every frame
                            }
                        });












                        } // end visual

                        // AUDIO: its player (an extractor and an AudioTrack) is made when the clip is about to sound (ensureAudio).
                        // Made here for every clip, a long project ran into Android's limit on audio tracks (and its memory).
                        audioWanted = true;


                        break;
                    }
                    case IMAGE:
                    {
                        if (gpuVisuals) break;
                        textureView = new TextureView(context);
                        textureView.setOpaque(false);
                        RelativeLayout.LayoutParams textureViewLayoutParams =
                                new RelativeLayout.LayoutParams(clip.width, clip.height);
                        previewViewGroup.addView(textureView, textureViewLayoutParams);

                        textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                            @Override
                            public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surfaceTexture, int width, int height) {
                                // Create a Surface from the TextureView

                                // For IMAGE rendering
                                // TODO: WTF sample size 1? Yes for rendering. We don't know how to forcefully extend the 8 old sampleSize
                                Bitmap image = IOImageHelper.LoadFileAsPNGImage(context, clip.getAbsolutePreviewPath(data, Constants.DEFAULT_PREVIEW_CLIP_VIDEO_EXTENSION), 1);

                                // Resize TextureView to match bitmap size
                                ViewGroup.LayoutParams params = textureView.getLayoutParams();
                                params.width = clip.width;
                                params.height = clip.height;
                                textureView.setLayoutParams(params);

                                // Draw the bitmap onto the TextureView’s canvas
                                Canvas canvas = textureView.lockCanvas();
                                if (canvas != null) {
                                    //canvas.drawColor(Color.BLACK); // optional background
                                    canvas.drawBitmap(image, 0, 0, null); // draw at top-left
                                    textureView.unlockCanvasAndPost(canvas);
                                }


                                surfaceTexture.setDefaultBufferSize(clip.width, clip.height); // or your target resolution

                                posX = (EditingActivity.renderToPreviewConversionX(clip.videoProperties.getValue(VideoProperties.ValueType.PosX), settings.videoWidth));
                                posY = (EditingActivity.renderToPreviewConversionY(clip.videoProperties.getValue(VideoProperties.ValueType.PosY), settings.videoHeight));
                                scaleX = (EditingActivity.renderToPreviewConversionScalingX(clip.videoProperties.getValue(VideoProperties.ValueType.ScaleX), settings.videoWidth));
                                scaleY = (EditingActivity.renderToPreviewConversionScalingY(clip.videoProperties.getValue(VideoProperties.ValueType.ScaleY), settings.videoHeight));
                                rot = (clip.videoProperties.getValue(VideoProperties.ValueType.Rot));
                                pivotX = clip.videoProperties.getValue(VideoProperties.ValueType.PivotX);
                                pivotY = clip.videoProperties.getValue(VideoProperties.ValueType.PivotY);
                                opacity = clip.videoProperties.getValue(VideoProperties.ValueType.Opacity);

                                applyTransformation();
                                applyPostTransformation();

                            }

                            @Override
                            public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {}

                            @Override
                            public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) {
                                return true;
                            }

                            @Override
                            public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {}
                        });


                        break;
                    }
                    case SCENE_3D:
                    {
                        surfaceView = new org.rajawali3d.view.SurfaceView(context);
                        surfaceView.setZOrderOnTop(true);
                        surfaceView.setEGLConfigChooser(8, 8, 8, 8, 16, 0); 
                        surfaceView.getHolder().setFormat(android.graphics.PixelFormat.TRANSPARENT);
                        surfaceView.setFrameRate(30);
                        surfaceView.setRenderMode(android.opengl.GLSurfaceView.RENDERMODE_WHEN_DIRTY);

                        com.vanvatcorporation.doubleclips.ext.rajawali.RajawaliSceneRenderer renderer = new com.vanvatcorporation.doubleclips.ext.rajawali.RajawaliSceneRenderer(context, clip.sceneConfig);
                        surfaceView.setSurfaceRenderer(renderer);

                        RelativeLayout.LayoutParams surfaceViewLayoutParams =
                                new RelativeLayout.LayoutParams(clip.width, clip.height);
                        previewViewGroup.addView(surfaceView, surfaceViewLayoutParams);

                        posX = (EditingActivity.renderToPreviewConversionX(clip.videoProperties.getValue(VideoProperties.ValueType.PosX), settings.videoWidth));
                        posY = (EditingActivity.renderToPreviewConversionY(clip.videoProperties.getValue(VideoProperties.ValueType.PosY), settings.videoHeight));
                        scaleX = (EditingActivity.renderToPreviewConversionScalingX(clip.videoProperties.getValue(VideoProperties.ValueType.ScaleX), settings.videoWidth));
                        scaleY = (EditingActivity.renderToPreviewConversionScalingY(clip.videoProperties.getValue(VideoProperties.ValueType.ScaleY), settings.videoHeight));
                        rot = (clip.videoProperties.getValue(VideoProperties.ValueType.Rot));
                        pivotX = clip.videoProperties.getValue(VideoProperties.ValueType.PivotX);
                        pivotY = clip.videoProperties.getValue(VideoProperties.ValueType.PivotY);
                        opacity = clip.videoProperties.getValue(VideoProperties.ValueType.Opacity);

                        applyPostTransformation();
                        break;
                    }
                    case AUDIO:
                    {
                        audioWanted = true;   // the player is made when the clip is about to sound (ensureAudio)
                        break;
                    }
                }


                if(textureView != null)
                {
                    setPivot();
                    attachGestureControls(textureView, clip, settings, editingActivity, textCanvasControllerInfo);
                }
                else if(surfaceView != null)
                {
                    attachGestureControls(surfaceView, clip, settings, editingActivity, textCanvasControllerInfo);
                }


            }
            catch (Exception e)
            {
                LoggingManager.LogExceptionToNoteOverlay(context, e);
            }
        }


        public boolean isVisible(float playheadTime) {
            return playheadTime >= clip.startTime &&
                    playheadTime <= clip.startTime + clip.duration;
        }

        public void renderFrame(float playheadTime, boolean isSeekingOnly) {
            if (!isVisible(playheadTime)) {
//                if(surfaceView != null)
//                {
//                    Canvas canvas = surfaceHolder.lockCanvas();
//                    if (canvas != null) {
//                        canvas.drawColor(Color.BLACK); // Fill canvas with black
//                        surfaceHolder.unlockCanvasAndPost(canvas);
//                    }
//                }
                return;
            }
//            if(isPlaying && !isSeekingOnly) return;

            startPlayingAt(playheadTime, isSeekingOnly);
        }

        private void pumpDecoderVideoSeek(float playheadTime) {
            if (videoDecoder == null || textureView == null) return;
            if (textureView.getVisibility() == View.GONE) return;

            float clipTime = playheadTime - clip.startTime + clip.startClipTrim;
            long ptsUs = (long)(clipTime * 1_000_000L);

            // ✅ Seek BEFORE reading — your original code read first, then seeked
            videoExtractor.seekTo(ptsUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            int inputIndex = videoDecoder.dequeueInputBuffer(5_000L); // small timeout vs 0
            if (inputIndex >= 0) {
                ByteBuffer inputBuffer = videoDecoder.getInputBuffer(inputIndex);
                inputBuffer.clear();
                int sampleSize = videoExtractor.readSampleData(inputBuffer, 0);

                if (sampleSize >= 0) {
                    videoDecoder.queueInputBuffer(inputIndex, 0, sampleSize, ptsUs, 0);
                } else {
                    videoDecoder.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                }
            }

            MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
            int outputIndex = videoDecoder.dequeueOutputBuffer(bufferInfo, 5_000L);
            if (outputIndex >= 0) {
                videoDecoder.releaseOutputBuffer(outputIndex, true);
            }
        }
        /** This clip has sound to play (a video or audio clip): {@link #ensureAudio} makes its player on demand. */
        private boolean audioWanted;
        /** Making the player failed once (no sound track, file still being made...): not retried on every frame. */
        private long audioSetupFailedAtMs;

        /**
         * Makes the clip's sound player (extractor + AudioTrack) if it has none yet. Called right before the clip plays or seeks
         * its sound, so only the clips at the playhead hold one (see {@link #releaseAudioIfFar}).
         */
        private synchronized boolean ensureAudio() {
            if (audioTrack != null && audioExtractor != null) return true;
            if (!audioWanted) return false;
            if (audioSetupFailedAtMs != 0 && System.currentTimeMillis() - audioSetupFailedAtMs < 3000) return false;
            MediaExtractor extractor = null;
            try {
                String audioPath = audioSourcePath();
                if (audioPath == null) return false;   // the preview sound is still being made: silence
                extractor = new MediaExtractor();
                extractor.setDataSource(audioPath);
                int audioTrackIndex = TimelineUtils.findMediaTrackIndex(extractor, ClipType.AUDIO);
                extractor.selectTrack(audioTrackIndex);
                MediaFormat audioFormat = extractor.getTrackFormat(audioTrackIndex);
                if (!Objects.requireNonNull(audioFormat.getString(MediaFormat.KEY_MIME)).startsWith("audio/")) {
                    extractor.release();
                    audioSetupFailedAtMs = System.currentTimeMillis();
                    return false;
                }
                int sampleRate = audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                int channelConfig = (audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) == 1) ?
                        AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
                int audioFormatPCM = clip.type == ClipType.AUDIO && audioFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ? audioFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        : AudioFormat.ENCODING_PCM_16BIT;
                int minBufferSize = AudioTrack.getMinBufferSize(sampleRate, channelConfig, audioFormatPCM);
                AudioTrack track = new AudioTrack(AudioManager.STREAM_MUSIC, sampleRate, channelConfig, audioFormatPCM,
                        minBufferSize, AudioTrack.MODE_STREAM);
                track.play();
                audioExtractor = extractor;
                audioTrack = track;
                audioSetupFailedAtMs = 0;
                applyProjectMute();
                return true;
            } catch (Exception e) {
                if (extractor != null) try { extractor.release(); } catch (Exception ignored) {}
                audioSetupFailedAtMs = System.currentTimeMillis();
                return false;
            }
        }

        /**
         * The playhead is far from this clip: its sound player is let go (on the audio thread, after anything still writing to it).
         * It is made again when the playhead comes back.
         */
        private void releaseAudioIfFar(float playheadTime) {
            if (audioTrack == null) return;
            if (playheadTime >= clip.startTime - 3f && playheadTime <= clip.startTime + clip.duration + 3f) return;
            audioRunning = false;
            final AudioTrack t;
            final MediaExtractor x;
            synchronized (this) {
                // Taken off the clip now (coming back makes new ones); let go on the audio thread, after any task still on it.
                t = audioTrack;
                x = audioExtractor;
                audioTrack = null;
                audioExtractor = null;
            }
            Runnable dispose = () -> {
                if (t != null) {
                    try { t.pause(); t.flush(); } catch (Exception ignored) {}
                    try { t.release(); } catch (Exception ignored) {}
                }
                if (x != null) try { x.release(); } catch (Exception ignored) {}
            };
            try {
                renderThreadExecutorAudio.execute(dispose);
            } catch (java.util.concurrent.RejectedExecutionException closed) {
                dispose.run();
            }
        }

        private void pumpDecoderAudioSeek(float playheadTime) {
            if (!ensureAudio()) return;
            float clipTime = audioBase() + (float) clip.timeMap().sourceOffset(playheadTime - clip.startTime);
            long ptsUs = (long)(clipTime * 1_000_000); // override presentation timestamp
            audioTrack.flush(); // discard stale buffered audio from previous position
            audioExtractor.seekTo(ptsUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            audioBuffer.clear();
            int sampleSize = audioExtractor.readSampleData(audioBuffer, 0);
            if (sampleSize < 0) return; // End of stream

            // Reuse chunk array, resize only if needed
            if (audioChunk.length < sampleSize) {
                audioChunk = new byte[sampleSize];
            }

            audioBuffer.get(audioChunk, 0, sampleSize);
            if (canApplyGain()) {
                filterVoice(audioChunk, sampleSize, Math.max(1, audioTrack.getChannelCount()), audioTrack.getSampleRate(), playheadTime - clip.startTime);
                float g = gainAt(playheadTime);
                applyGainPcm16(audioChunk, sampleSize, Math.max(1, audioTrack.getChannelCount()), g, g);
                AudioFx.applyPcm16(audioChunk, sampleSize, Math.max(1, audioTrack.getChannelCount()), audioTrack.getSampleRate(), clip, playheadTime - clip.startTime);
            }
            audioTrack.write(audioChunk, 0, sampleSize, AudioTrack.WRITE_NON_BLOCKING);
            meterPcm(audioChunk, sampleSize, Math.max(1, audioTrack.getChannelCount()));
        }
        /** Scales interleaved 16-bit little-endian PCM by a gain that ramps from {@code g0} to {@code g1} across the block (no clicks). */
        private static void applyGainPcm16(byte[] data, int length, int channels, float g0, float g1) {
            int frames = length / (2 * channels);
            for (int f = 0; f < frames; f++) {
                float g = frames > 1 ? g0 + (g1 - g0) * f / (frames - 1) : g0;
                for (int c = 0; c < channels; c++) {
                    int i = (f * channels + c) * 2;
                    int v = Math.round(((short) ((data[i] & 0xFF) | (data[i + 1] << 8))) * g);
                    if (v > 32767) v = 32767; else if (v < -32768) v = -32768;
                    data[i] = (byte) v;
                    data[i + 1] = (byte) (v >> 8);
                }
            }
        }
        private static void applyGainPcm16(short[] data, int count, int channels, float g0, float g1) {
            int frames = count / channels;
            for (int f = 0; f < frames; f++) {
                float g = frames > 1 ? g0 + (g1 - g0) * f / (frames - 1) : g0;
                for (int c = 0; c < channels; c++) {
                    int v = Math.round(data[f * channels + c] * g);
                    data[f * channels + c] = (short) (v > 32767 ? 32767 : Math.max(v, -32768));
                }
            }
        }
        private com.vanvatcorporation.doubleclips.VoiceFilter.Chain voiceChain;
        private float[] voiceBuffer = new float[0];

        /** Runs the clip's voice filter over interleaved 16-bit samples, before the volume and the effects. {@code local}: clip seconds at the first one. */
        private void filterVoice(short[] data, int count, int channels, int rate, double local) {
            voiceChain = com.vanvatcorporation.doubleclips.VoiceFilter.Chain.keep(voiceChain, clip.voiceFilter, clip.voiceFilterAmount(), rate);
            if (voiceChain == null) return;
            final int frames = count / channels;
            if (voiceBuffer.length < frames * 2) voiceBuffer = new float[frames * 2];
            for (int f = 0; f < frames; f++) {
                voiceBuffer[f * 2] = data[f * channels];
                voiceBuffer[f * 2 + 1] = data[f * channels + (channels > 1 ? 1 : 0)];
            }
            voiceChain.process(voiceBuffer, frames, Math.round(local * rate), 32768f);
            for (int f = 0; f < frames; f++) {
                if (channels == 1) data[f] = clip16((voiceBuffer[f * 2] + voiceBuffer[f * 2 + 1]) * 0.5f);
                else for (int c = 0; c < channels; c++) data[f * channels + c] = clip16(voiceBuffer[f * 2 + Math.min(c, 1)]);
            }
        }

        private void filterVoice(byte[] data, int length, int channels, int rate, double local) {
            if (!com.vanvatcorporation.doubleclips.VoiceFilter.active(clip.voiceFilter, clip.voiceFilterAmount())) return;
            short[] pcm = new short[length / 2];
            java.nio.ShortBuffer view = ByteBuffer.wrap(data, 0, length).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            view.get(pcm);
            filterVoice(pcm, pcm.length, channels, rate, local);
            view.rewind();
            view.put(pcm);
        }

        /** The preview's audio is plain 16-bit PCM; anything else is played untouched (no gain). */
        private boolean canApplyGain() {
            return audioTrack != null && audioTrack.getAudioFormat() == AudioFormat.ENCODING_PCM_16BIT
                    && (clip.changesVolume() || clip.hasAudioFx() || !duckZones().isEmpty());
        }

        private java.util.List<AudioDuck.Zone> duckCache = java.util.Collections.emptyList();
        private long duckCacheAt = -1000;

        /** The ducking zones that lower this clip (none for a clip that ducks others itself); re-read at most every 400 ms. */
        private java.util.List<AudioDuck.Zone> duckZones() {
            if (clip.audioDuck) return java.util.Collections.emptyList();
            long now = android.os.SystemClock.uptimeMillis();
            if (now - duckCacheAt > 400) {
                java.util.function.Supplier<java.util.List<AudioDuck.Zone>> p = AudioDuck.provider;
                duckCache = p == null ? java.util.Collections.<AudioDuck.Zone>emptyList() : p.get();
                duckCacheAt = now;
            }
            return duckCache;
        }

        /** The clip's volume at a global time, lowered by the clips that duck it. */
        private float gainAt(float globalTime) {
            float g = clip.volumeGainAt(globalTime);
            java.util.List<AudioDuck.Zone> zones = duckZones();
            return zones.isEmpty() ? g : g * AudioDuck.factor(zones, globalTime);
        }

        /**
         * Length (seconds) of the reversed preview WAV this renderer plays, or -1 when the clip plays its normal sound. A reversed clip
         * with its reversed copy ready plays {@link ReverseWav}'s twin of the preview WAV, so its audio is reversed too.
         */
        private float reverseAudioLength = -1f;

        /** The file the clip's preview sound is read from: the reversed twin for a reversed clip whose copy is ready, else the normal WAV. */
        private String audioSourcePath() {
            reverseAudioLength = -1f;
            // No preview sound (yet): silence. Falling back to the original would push its compressed bytes through the speaker.
            if (!PreviewMedia.hasAudioFile(data.getProjectPath(), clip)) return null;
            String path = clip.getAbsolutePreviewPath(data, Constants.DEFAULT_PREVIEW_CLIP_AUDIO_EXTENSION);
            // Voice clean-up on: its cleaned copy plays (full rate, the export reads the same file); until it is made the original
            // plays and the preview is rebuilt once it exists.
            if (com.vanvatcorporation.doubleclips.VoiceCleanup.active(clip)) {
                File cleaned = com.vanvatcorporation.doubleclips.VoiceCleanup.readyCopy(data.getProjectPath(), clip);
                if (cleaned != null) path = cleaned.getPath();
                else if (hostActivity != null) {
                    final EditingActivity host = hostActivity;
                    com.vanvatcorporation.doubleclips.VoiceCleanup.ensure(data.getProjectPath(), clip,
                            () -> new android.os.Handler(android.os.Looper.getMainLooper()).post(host::regeneratingTimelineRenderer));
                }
            }
            // Noise reduction on: the denoised copy plays; when it is not made yet the plain sound plays, and the preview is rebuilt
            // once the copy exists.
            if (AudioDenoise.active(clip)) {
                File plain = new File(path);
                File cleaned = AudioDenoise.readyCopy(plain, clip);
                if (cleaned != null) path = cleaned.getPath();
                else if (hostActivity != null) {
                    final EditingActivity host = hostActivity;
                    AudioDenoise.ensure(plain, clip, () -> new android.os.Handler(android.os.Looper.getMainLooper()).post(host::regeneratingTimelineRenderer));
                }
            }
            // A reversed video plays the reversed twin once its picture copy is ready (so sound and picture turn together); a reversed
            // audio clip (the sound detached from a reversed video) has no picture to wait for and plays it at once.
            boolean reversedVideoReady = clip.type == ClipType.VIDEO && ReverseManager.wantsCopy(clip)
                    && ReverseManager.copyFileOf(clip, new File(data.getProjectPath(), Constants.DEFAULT_CLIP_DIRECTORY)) != null;
            boolean reversedAudio = clip.type == ClipType.AUDIO && clip.isReverse();
            if (reversedVideoReady || reversedAudio) {
                File reversed = ReverseWav.ensure(new File(path));
                if (reversed != null) {
                    double length = ReverseWav.lengthSeconds(reversed);
                    if (length > 0) {
                        reverseAudioLength = (float) length;
                        return reversed.getPath();
                    }
                }
            }
            return path;
        }

        /**
         * Where, in the file {@link #audioSourcePath} opened, the clip's sound starts: its trim-in for a normal clip; for a reversed one
         * the same place the video copy starts (the audio file is flipped about its own length, so the sound stays in step with the picture).
         * Every audio time is this plus the source time the speed has consumed.
         */
        private float audioBase() {
            if (reverseAudioLength > 0) {
                return (float) ReverseMap.copyTime(reverseAudioLength, clip.originalDuration, clip.endClipTrim, 0.0);
            }
            return clip.startClipTrim;
        }

        boolean audioRunning;
        private void streamContinuousAudio(float clipTime) {
            if (!ensureAudio()) return;

            stopAudio();
            audioRunning = true;

            // At another speed the audio is resampled to follow it (same varispeed as the export's audio graph).
            final ClipTimeMap speedMap = clip.timeMap();
            if (AudioPitch.needed(AudioFx.pitch(clip), AudioFx.adjustPitch(clip), speedMap) || AudioFx.pitchKeyed(clip)) {
                streamPitchedAudio(clipTime, speedMap);
                return;
            }
            if (!speedMap.isIdentity()) {
                streamVarispeedAudio(clipTime, speedMap);
                return;
            }

            renderThreadExecutorAudio.execute(() -> {
                try {
                    long ptsUs = (long) (clipTime * 1_000_000L);

                    // 2. Seek the extractor to the correct timestamp
                    audioExtractor.seekTo(ptsUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

                    // 3. MUST call play() before a blocking write loop, otherwise it deadlocks
                    // when the internal hardware buffer fills up!
                    audioTrack.play();
                    applyProjectMute();

                    // Allocate a reusable buffer
                    ByteBuffer buffer = ByteBuffer.allocate(65536);

                    // The clip's end in SOURCE seconds: the audio stops there, not at the end of the file (a trimmed clip kept
                    // playing its source past the trim).
                    final long endUs = (long) ((audioBase() + (float) speedMap.sourceOffset(clip.duration)) * 1_000_000L);
                    final int rate = audioTrack.getSampleRate();
                    final int channels = Math.max(1, audioTrack.getChannelCount());
                    final boolean gain = canApplyGain();
                    boolean lastChunk = false;

                    while (audioRunning) {
                        // Clear buffer for the next read
                        buffer.clear();

                        // Read the sample data
                        int sampleSize = audioExtractor.readSampleData(buffer, 0);
                        if (sampleSize < 0) {
                            break; // End of stream reached
                        }

                        long chunkUs = audioExtractor.getSampleTime();
                        if (chunkUs >= endUs) break; // past the end of the clip
                        int frames = sampleSize / (2 * channels);
                        long framesLeft = (endUs - chunkUs) * rate / 1_000_000L;
                        if (framesLeft < frames) { // the clip ends inside this chunk: play only up to its end
                            sampleSize = (int) framesLeft * 2 * channels;
                            frames = (int) framesLeft;
                            lastChunk = true;
                            if (sampleSize <= 0) break;
                        }
                        if (gain) {
                            // The volume at the start and at the end of this chunk (timeline seconds), ramped between them.
                            float local0 = Math.max(0f, chunkUs / 1_000_000f - audioBase()); // speed 1 here: local time = source time - trim
                            float g0 = gainAt(clip.startTime + local0);
                            float g1 = gainAt(clip.startTime + local0 + (float) frames / rate);
                            filterVoice(buffer.array(), sampleSize, channels, rate, local0);
                            applyGainPcm16(buffer.array(), sampleSize, channels, g0, g1);
                            AudioFx.applyPcm16(buffer.array(), sampleSize, channels, rate, clip, local0);
                        }

                        // 4. Write to AudioTrack in BLOCKING mode.
                        // Using the API 21+ ByteBuffer signature to avoid creating new byte[] arrays on every loop.
                        int written = audioTrack.write(buffer, sampleSize, AudioTrack.WRITE_BLOCKING);
                        meterPcm(buffer.array(), sampleSize, channels);

                        if (written < 0) {
                            System.err.println("AudioTrack write error: " + written);
                            break; // Handle error state
                        }

                        // 5. CRITICAL: Advance the extractor to the next chunk of audio!
                        audioExtractor.advance();
                        if (lastChunk) break;
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    // Optional: If the loop finishes naturally (end of file), stop the track
                    if (audioRunning && audioTrack.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
                        audioTrack.stop();
                    }
                }
            });
        }

        /**
         * Plays the clip's audio at the clip's speed, from {@code clipTime} (SOURCE seconds): the source is read at the pace
         * the speed map consumes it and resampled (linear) into the track's own rate, so the pitch follows the speed like
         * the export's asetrate graph (AudioSpeedGraph). A changing speed is followed block by block (about 10 ms): each block
         * consumes exactly what the integral of the curve says, so it cannot drift. Ends with the clip.
         */
        private void streamVarispeedAudio(float clipTime, ClipTimeMap map) {
            renderThreadExecutorAudio.execute(() -> {
                try {
                    final int rate = audioTrack.getSampleRate();
                    final int channels = Math.max(1, audioTrack.getChannelCount());
                    final long ptsUs = (long) (clipTime * 1_000_000L);

                    audioExtractor.seekTo(ptsUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                    audioTrack.play();
                    applyProjectMute();

                    // The extractor lands on the chunk at or before the wanted time: skip to the exact frame inside it.
                    long chunkStartUs = audioExtractor.getSampleTime();
                    double pos = chunkStartUs >= 0 ? Math.max(0, ptsUs - chunkStartUs) * rate / 1_000_000.0 : 0;

                    final int block = 512; // output frames per step
                    short[] in = new short[0]; // source frames not consumed yet, interleaved
                    int inFrames = 0;
                    boolean sourceEnded = false;
                    short[] out = new short[block * channels];
                    ByteBuffer chunk = ByteBuffer.allocate(65536).order(java.nio.ByteOrder.LITTLE_ENDIAN);

                    // timeline seconds into the clip at the first output frame (the inverse of the speed integral)
                    double t = map.localTime(Math.max(0, clipTime - audioBase()));

                    while (audioRunning && t < clip.duration) {
                        double t1 = t + (double) block / rate;
                        // source frames this block of output consumes, from the integral of the speed
                        double step = Math.max(0, (map.sourceOffset(t1) - map.sourceOffset(t)) * rate / block);

                        int produced = 0;
                        for (; produced < block; produced++) {
                            int i0 = (int) pos;
                            while (i0 + 1 >= inFrames && !sourceEnded) {
                                // drop what was consumed, append the next chunk
                                chunk.clear();
                                int size = audioExtractor.readSampleData(chunk, 0);
                                if (size < 0) { sourceEnded = true; break; }
                                audioExtractor.advance();
                                int newFrames = size / (2 * channels);
                                int keepFrames = Math.max(0, inFrames - i0);
                                short[] merged = new short[(keepFrames + newFrames) * channels];
                                System.arraycopy(in, i0 * channels, merged, 0, keepFrames * channels);
                                chunk.position(0).limit(newFrames * 2 * channels);
                                chunk.asShortBuffer().get(merged, keepFrames * channels, newFrames * channels);
                                in = merged;
                                inFrames = keepFrames + newFrames;
                                pos -= i0;
                                i0 = 0;
                            }
                            if (i0 >= inFrames) break; // out of source
                            double frac = pos - i0;
                            boolean hasNext = i0 + 1 < inFrames;
                            for (int c = 0; c < channels; c++) {
                                int a = in[i0 * channels + c];
                                int b = hasNext ? in[(i0 + 1) * channels + c] : a;
                                out[produced * channels + c] = (short) (a + (b - a) * frac);
                            }
                            pos += step;
                        }
                        if (produced > 0) {
                            if (canApplyGain()) {
                                filterVoice(out, produced * channels, channels, rate, t);
                                applyGainPcm16(out, produced * channels, channels,
                                        gainAt(clip.startTime + (float) t), gainAt(clip.startTime + (float) t1));
                                AudioFx.applyPcm16(out, produced * channels, channels, rate, clip, t);
                            }
                            int written = audioTrack.write(out, 0, produced * channels, AudioTrack.WRITE_BLOCKING);
                            meterPcm(out, produced * channels, channels);
                            if (written < 0) break;
                        }
                        if (produced < block) break; // the source ended inside this block
                        t = t1;
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    if (audioRunning && audioTrack.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
                        audioTrack.stop();
                    }
                }
            });
        }

        /**
         * A pitch shift, or a speed that keeps the pitch (AudioPitch, what the export's asetrate + atempo does): the used part of the
         * source is decoded once (about 10 MB a minute), then played block by block through the grain engine from the playhead.
         */
        private void streamPitchedAudio(float clipTime, ClipTimeMap map) {
            renderThreadExecutorAudio.execute(() -> {
                try {
                    final int rate = audioTrack.getSampleRate();
                    final int channels = Math.max(1, audioTrack.getChannelCount());
                    final double base = audioBase();
                    final double usedSeconds = map.sourceOffset(clip.duration);
                    if (usedSeconds > 600) { streamVarispeedAudioFallback(clipTime, map); return; }

                    // decode [base - 1 s, base + used + 1 s) into memory
                    final double from = Math.max(0, base - 1.0);
                    audioExtractor.seekTo((long) (from * 1_000_000L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                    final long endUs = (long) ((base + usedSeconds + 1.0) * 1_000_000L);
                    java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                    ByteBuffer chunk = ByteBuffer.allocate(65536);
                    long firstUs = -1;
                    while (audioRunning) {
                        chunk.clear();
                        int size = audioExtractor.readSampleData(chunk, 0);
                        if (size < 0) break;
                        long us = audioExtractor.getSampleTime();
                        if (us >= endUs) break;
                        if (firstUs < 0) firstUs = us;
                        bytes.write(chunk.array(), 0, size);
                        audioExtractor.advance();
                    }
                    if (!audioRunning || bytes.size() == 0) return;
                    final long firstFrame = Math.round(Math.max(0, firstUs) * (double) rate / 1_000_000.0);
                    final java.nio.ShortBuffer pcm = ByteBuffer.wrap(bytes.toByteArray()).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                    final int totalFrames = pcm.limit() / channels;
                    AudioPitch.Source source = (frame, ch) -> {
                        long f = frame - firstFrame;
                        if (f < 0 || f >= totalFrames) return 0f;
                        return pcm.get((int) f * channels + Math.min(ch, channels - 1));
                    };

                    audioTrack.play();
                    applyProjectMute();
                    final int block = 1024;
                    float[] stereo = new float[block * 2];
                    short[] out = new short[block * channels];
                    double localStart = map.localTime(Math.max(0, clipTime - base));
                    long n = Math.round(localStart * rate);
                    final long endFrame = (long) (clip.duration * rate);
                    final boolean adjust = AudioFx.adjustPitch(clip);
                    while (audioRunning && n < endFrame) {
                        int frames = (int) Math.min(block, endFrame - n);
                        AudioPitch.render(source, rate, rate, map, adjust, AudioFx.pitchAt(clip, clip.startTime + (float) ((n + frames / 2.0) / rate)), base, Double.NaN, n, frames, stereo);
                        for (int f = 0; f < frames; f++) {
                            if (channels == 1) out[f] = clip16((stereo[f * 2] + stereo[f * 2 + 1]) * 0.5f);
                            else for (int c = 0; c < channels; c++) out[f * channels + c] = clip16(stereo[f * 2 + Math.min(c, 1)]);
                        }
                        if (canApplyGain()) {
                            double t0 = (double) n / rate, t1 = (double) (n + frames) / rate;
                            filterVoice(out, frames * channels, channels, rate, t0);
                            applyGainPcm16(out, frames * channels, channels,
                                    gainAt(clip.startTime + (float) t0), gainAt(clip.startTime + (float) t1));
                            AudioFx.applyPcm16(out, frames * channels, channels, rate, clip, t0);
                        }
                        int written = audioTrack.write(out, 0, frames * channels, AudioTrack.WRITE_BLOCKING);
                        meterPcm(out, frames * channels, channels);
                        if (written < 0) break;
                        n += frames;
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    if (audioRunning && audioTrack.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
                        audioTrack.stop();
                    }
                }
            });
        }

        /** A clip too long to decode into memory plays with the plain varispeed instead. */
        private void streamVarispeedAudioFallback(float clipTime, ClipTimeMap map) {
            streamVarispeedAudio(clipTime, map);
        }

        private static short clip16(float v) {
            int r = Math.round(v);
            return (short) (r > 32767 ? 32767 : Math.max(r, -32768));
        }

        private void stopAudio() {
            softStopAudio();

            if (audioTrack != null) {
                // Pause stops the hardware from playing immediately
                if (audioTrack.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
                    audioTrack.pause();
                }
                // Flush instantly dumps the unplayed audio in the hardware buffer.
                // This is crucial for a video editor so you don't hear a "tail" of audio
                // after the user hits the pause button.
                audioTrack.flush();
            }
        }
        private void softStopAudio() {
            audioRunning = false; // This gracefully breaks the while loop in the Executor
        }




        public void startPlayingAt(float playheadTime, boolean isSeekingOnly) {
            if (!isVisible(playheadTime)) {
                releaseAudioIfFar(playheadTime);
//                Canvas canvas = surfaceHolder.lockCanvas();
//                if (canvas != null) {
//                    canvas.drawColor(Color.BLACK); // Fill canvas with black
//                    surfaceHolder.unlockCanvasAndPost(canvas);
//                }
                return;
            }


            try {

                if(textureView != null)
                {
                    float x = clip.keyframes.getValueAtTime(clip, playheadTime, VideoProperties.ValueType.PosX);
                    float y = clip.keyframes.getValueAtTime(clip, playheadTime, VideoProperties.ValueType.PosY);
                    float rotation = clip.keyframes.getValueAtTime(clip, playheadTime, VideoProperties.ValueType.Rot);
                    float sx = clip.keyframes.getValueAtTime(clip, playheadTime, VideoProperties.ValueType.ScaleX);
                    float sy = clip.keyframes.getValueAtTime(clip, playheadTime, VideoProperties.ValueType.ScaleY);
                    float px = clip.keyframes.getValueAtTime(clip, playheadTime, VideoProperties.ValueType.PivotX);
                    float py = clip.keyframes.getValueAtTime(clip, playheadTime, VideoProperties.ValueType.PivotY);
                    float op = clip.keyframes.getValueAtTime(clip, playheadTime, VideoProperties.ValueType.Opacity);

                    hue = clip.keyframes.getValueAtTime(clip, playheadTime, VideoProperties.ValueType.Hue);
                    saturation = clip.keyframes.getValueAtTime(clip, playheadTime, VideoProperties.ValueType.Saturation);
                    brightness = clip.keyframes.getValueAtTime(clip, playheadTime, VideoProperties.ValueType.Brightness);
                    temperature = clip.keyframes.getValueAtTime(clip, playheadTime, VideoProperties.ValueType.Temperature);

                    posX = x;
                    posY = y;
                    rot = rotation;
                    scaleX = sx == -1 ? scaleX : sx;
                    scaleY = sy == -1 ? scaleY : sy;
                    pivotX = px;
                    pivotY = py;
                    opacity = op < 0 ? opacity : op;



                    applyPostTransformation();
                    //applyPostMatrixTransformation();
                }

                switch (clip.type)
                {
//                    case VIDEO:
//                    {
//
////                        if(clip.getLocalClipTime(playheadTime) * 1000 > 0 && clip.getLocalClipTime(playheadTime) * 1000 < clip.duration)
////                        {
////                            videoPlayer.seekTo((long) (clip.getTrimmedLocalTime(clip.getLocalClipTime(playheadTime)) * 1000000));
////                            System.err.println(videoPlayer.getCurrentPosition());
////                            if(!isSeekingOnly)
////                            {
////                                videoPlayer.start();
////                                isPlaying = true;
////                            }
////                        }
//                        renderThreadExecutorVideo.execute(() -> pumpDecoderVideoSeek(playheadTime));
//
//                        if(clip.isClipHasAudio())
//                            renderThreadExecutorAudio.execute(() -> pumpDecoderAudioSeek(playheadTime));
//                        break;
//                    }
//                    case AUDIO:
//                    {
////                        if(clip.getLocalClipTime(playheadTime) * 1000 > 0 && clip.getLocalClipTime(playheadTime) * 1000 < clip.duration)
////                        {
////                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
////                                audioPlayer.seekTo((int) (clip.getTrimmedLocalTime(clip.getLocalClipTime(playheadTime)) * 1000), android.media.MediaPlayer.SEEK_CLOSEST);
////                            }
////                            else {
////                                audioPlayer.seekTo((int) (clip.getTrimmedLocalTime(clip.getLocalClipTime(playheadTime)) * 1000));
////                            }
////                            if(!isSeekingOnly)
////                            {
////                                audioPlayer.start();
////                                isPlaying = true;
////                            }
////                        }
//
//
//                        renderThreadExecutorAudio.execute(() -> pumpDecoderAudioSeek(playheadTime));
//                        break;
//                    }
                    case SCENE_3D:
                    {
                        if (surfaceView != null && !isSeekingOnly) {
                            surfaceView.requestRender();
                        }
                        break;
                    }

                }

                // SOURCE seconds the playhead is at: the trim plus what the speed has consumed (identical to the old
                // "playhead - start + trim" at speed 1).
                float clipTime = audioBase() + (float) clip.timeMap().sourceOffset(Math.max(0, playheadTime - clip.startTime));

                if (isSeekingOnly) {
                    softStopAudio();
                    isPlaying = false;
                    if (clip.type == ClipType.VIDEO || clip.type == ClipType.AUDIO) {
                        if (clip.type == ClipType.VIDEO)
                            renderThreadExecutorVideo.execute(() -> pumpDecoderVideoSeek(playheadTime));
                        renderThreadExecutorAudio.execute(() -> pumpDecoderAudioSeek(playheadTime));
                    }
                } else {
                    if (clip.type == ClipType.VIDEO) {
                        renderThreadExecutorVideo.execute(() -> pumpDecoderVideoSeek(playheadTime));
                    }
                    if (!isPlaying) {
                        isPlaying = true;
                        streamContinuousAudio(clipTime);
                    }
                }



            } catch (Exception e) {
                LoggingManager.LogExceptionToNoteOverlay(context, e);
            }
        }





        private void setPivot() {
            textureView.post(() -> {
                textureView.setPivotX(pivotX * textureView.getWidth());
                textureView.setPivotY(pivotY * textureView.getHeight());
            });

        }


        EditMode currentMode = EditMode.NONE;


        private void attachGestureControls(View tv, Clip clip, VideoSettings settings, EditingActivity editingActivity, TextView textCanvasControllerInfo) {
            final GestureDetector tapDrag = new GestureDetector(tv.getContext(), new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent e) { return true; } // must return true to receive events
                @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {

                    if(currentMode != EditMode.NONE && currentMode != EditMode.MOVE) return true;
                    currentMode = EditMode.MOVE;

                    // Move
                    posX -= dx;
                    posY -= dy;
                    posMatrixX -= dx / clip.videoProperties.getValue(VideoProperties.ValueType.ScaleX);
                    posMatrixY -= dy / clip.videoProperties.getValue(VideoProperties.ValueType.ScaleY);
                    applyTransformation();

                    // Sync model
                    clip.videoProperties.setValue(EditingActivity.previewToRenderConversionX(posX, settings.videoWidth), VideoProperties.ValueType.PosX);
                    clip.videoProperties.setValue(EditingActivity.previewToRenderConversionY(posY, settings.videoHeight), VideoProperties.ValueType.PosY);

                    textCanvasControllerInfo.setText(I18n.f("Pos X: %.0f | Pos Y: %.0f", clip.videoProperties.getValue(VideoProperties.ValueType.PosX), clip.videoProperties.getValue(VideoProperties.ValueType.PosY)));
                    return true;
                }
                @Override public boolean onSingleTapUp(MotionEvent e) {
                    editingActivity.selectingClip(clip);
                    return true;
                }
            });

            final ScaleGestureDetector scaler = new ScaleGestureDetector(tv.getContext(), new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector detector) {

                    if(currentMode != EditMode.NONE && currentMode != EditMode.SCALE && currentMode != EditMode.ROTATE) return true;
                    currentMode = EditMode.SCALE;

                    scaleX *= detector.getScaleFactor();
                    scaleY *= detector.getScaleFactor();
                    scaleMatrixX *= detector.getScaleFactor();
                    scaleMatrixY *= detector.getScaleFactor();

                    applyTransformation();

                    // TODO: Before we going further. Let calculate first the aspect ratio of video
                    //  only after that we based on the width and height of the following aspect ratio
                    //  and use it for preview scaling inside the screen that smaller than the video. (Clamping)
                    // Sync model
                    clip.videoProperties.setValue(EditingActivity.previewToRenderConversionScalingX(scaleX, settings.videoWidth), VideoProperties.ValueType.ScaleX);
                    clip.videoProperties.setValue(EditingActivity.previewToRenderConversionScalingY(scaleY, settings.videoHeight), VideoProperties.ValueType.ScaleY);

                    setPivot();

                    textCanvasControllerInfo.setText(I18n.f("Scale X: %.2f | Scale Y: %.2f\nRot: %.1f", clip.videoProperties.getValue(VideoProperties.ValueType.ScaleX), clip.videoProperties.getValue(VideoProperties.ValueType.ScaleY), clip.videoProperties.getValue(VideoProperties.ValueType.Rot)));

                    return true;
                }
            });

            // Simple rotation detector
            final float[] lastAngle = { Float.NaN };
            tv.setOnTouchListener((v, event) -> {
                tapDrag.onTouchEvent(event);
                scaler.onTouchEvent(event);


                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_POINTER_DOWN:
                    case MotionEvent.ACTION_MOVE:
                        if (event.getPointerCount() >= 2) {

                            if(currentMode != EditMode.NONE && currentMode != EditMode.ROTATE && currentMode != EditMode.SCALE) break;
                            currentMode = EditMode.ROTATE;

                            float ax = event.getX(0), ay = event.getY(0);
                            float bx = event.getX(1), by = event.getY(1);
                            float angle = (float) Math.toDegrees(Math.atan2(by - ay, bx - ax)); // [-180,180]
                            if (Float.isNaN(lastAngle[0])) {
                                lastAngle[0] = angle;
                            } else {
                                float delta = normalizeAngle(angle - lastAngle[0]);
                                rot += delta;
                                rotMatrix += delta;

                                // Normalize to [-360, 360]
                                rot = ((rot + 360f) % 720f) - 360f;
                                rotMatrix = ((rotMatrix + 360f) % 720f) - 360f;

                                // Snap to nearest multiple of 90
                                float nearest = Math.round(rot / Constants.CANVAS_ROTATE_SNAP_DEGREE) * Constants.CANVAS_ROTATE_SNAP_DEGREE;
                                if (Math.abs(rot - nearest) <= Constants.CANVAS_ROTATE_SNAP_THRESHOLD_DEGREE) {
                                    rot = nearest;
                                }
                                nearest = Math.round(rotMatrix / Constants.CANVAS_ROTATE_SNAP_DEGREE) * Constants.CANVAS_ROTATE_SNAP_DEGREE;
                                if (Math.abs(rotMatrix - nearest) <= Constants.CANVAS_ROTATE_SNAP_THRESHOLD_DEGREE) {
                                    rotMatrix = nearest;
                                }

                                applyTransformation();
                                clip.videoProperties.setValue(rot, VideoProperties.ValueType.Rot);

                                textCanvasControllerInfo.setText(I18n.f("Scale X: %.2f | Scale Y: %.2f\nRot: %.1f", clip.videoProperties.getValue(VideoProperties.ValueType.ScaleX), clip.videoProperties.getValue(VideoProperties.ValueType.ScaleY), clip.videoProperties.getValue(VideoProperties.ValueType.Rot)));

                                lastAngle[0] = angle;
                            }
                        }
                        break;
                    case MotionEvent.ACTION_POINTER_UP:
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        lastAngle[0] = Float.NaN;
                        currentMode = EditMode.NONE;
                        applyPostTransformation();
                        break;
                }
                return true;
            });
        }

        // TODO: Isn't handling scale properly yet.
        // TODO: Rotation is based on shared pivot. matrix.postRotate() does have 3 parameters and the last 2 are pivot maybe.
        private void applyTransformation() {
            matrix.reset();

            matrix.postScale(scaleMatrixX, scaleMatrixY);
            matrix.postRotate(rotMatrix);
            // TODO: Research later. Can be useful (#2)
//            matrix.postScale(scaleMatrixX, scaleMatrixY, textureView.getPivotX(), textureView.getPivotY());
//            matrix.postRotate(rotMatrix, textureView.getPivotX(), textureView.getPivotY());
            matrix.postTranslate(posMatrixX, posMatrixY);

            if (textureView != null) {
                textureView.setTransform(matrix);
                textureView.setAlpha(opacity);
                applyColorEffects(textureView);
                textureView.invalidate();
            } else if (surfaceView != null) {
                // Not ideal, but SurfaceView doesn't support Matrix transforms natively like TextureView
                surfaceView.setTranslationX(posX);
                surfaceView.setTranslationY(posY);
                surfaceView.setScaleX(scaleX);
                surfaceView.setScaleY(scaleY);
                surfaceView.setRotation(rot);
                surfaceView.setAlpha(opacity);
                applyColorEffectsToSurfaceView(surfaceView);
            }
        }
        private void applyPostTransformation() {
            View targetView = textureView != null ? textureView : surfaceView;
            if (targetView == null) return;
            
            targetView.post(() -> {
                // Reset the matrix state for next drag
                scaleMatrixX = 1;
                scaleMatrixY = 1;
                rotMatrix = 0;
                posMatrixX = 0;
                posMatrixY = 0;
                matrix.reset();

                if (textureView != null) {
                    textureView.setTransform(matrix);
                    textureView.invalidate();
                }

                targetView.setPivotX(pivotX * clip.width);
                targetView.setPivotY(pivotY * clip.height);
                targetView.setTranslationX(posX);
                targetView.setTranslationY(posY);
                targetView.setScaleX(scaleX);
                targetView.setScaleY(scaleY);
                targetView.setRotation(rot);
                targetView.setAlpha(opacity);


                if(targetView instanceof TextureView)
                    applyColorEffects((TextureView)targetView);
                else
                    applyColorEffectsToSurfaceView((SurfaceView) targetView);
            });
        }
        private void applyPostMatrixTransformation() {
            matrix.reset();
            matrix.setScale(scaleX, scaleY);
            matrix.setRotate(rot);
            matrix.setTranslate(posX, posY);

            textureView.setTransform(matrix);
            textureView.invalidate();
        }



// -----------------------------------------------------------------------
// Shared: build the combined ColorMatrix from hue/saturation/brightness
// -----------------------------------------------------------------------

        /**
         * Builds a combined ColorMatrix that applies hue rotation, saturation, and
         * brightness — mirroring the JavaFX ColorAdjust logic exactly.
         */
        private android.graphics.ColorMatrix buildColorAdjustMatrix() {
            android.graphics.ColorMatrix result = new android.graphics.ColorMatrix();

            // --- Brightness ---
            // JavaFX: brightness / 10.0f, clamped to [-1, 1].
            // A value of 0.0 is neutral; 10.0 maps to +1.0 (pure white shift).
            // In ColorMatrix we add (brightness * 255) to each RGB channel via the
            // translate column (indices 4, 9, 14).
            float brightnessNorm = Math.max(-1f, Math.min(1f, brightness / 10.0f));
            float brightnessTranslate = brightnessNorm * 255f;
            android.graphics.ColorMatrix brightnessMatrix = new android.graphics.ColorMatrix(new float[]{
                    1, 0, 0, 0, brightnessTranslate,
                    0, 1, 0, 0, brightnessTranslate,
                    0, 0, 1, 0, brightnessTranslate,
                    0, 0, 0, 1, 0
            });

            // --- Saturation ---
            // JavaFX: model 1.0 is neutral.
            //   saturation >= 1.0 → jfxSaturation = (saturation - 1) / 9,  range [0, 1]
            //   saturation <  1.0 → jfxSaturation = (saturation - 1) / 11, range [-1, 0)
            // Android setSaturation(0) = greyscale, (1) = unchanged, so we map:
            //   jfxSaturation  0.0 → androidSat 1.0  (neutral)
            //   jfxSaturation  1.0 → androidSat 2.0  (fully saturated boost)
            //   jfxSaturation -1.0 → androidSat 0.0  (greyscale)
            float jfxSaturation;
            if (saturation >= 1.0f) {
                jfxSaturation = (saturation - 1.0f) / 9.0f;
            } else {
                jfxSaturation = (saturation - 1.0f) / 11.0f;
            }
            jfxSaturation = Math.max(-1f, Math.min(1f, jfxSaturation));
            float androidSat = jfxSaturation + 1.0f; // shift: [-1,1] → [0,2]
            android.graphics.ColorMatrix saturationMatrix = new android.graphics.ColorMatrix();
            saturationMatrix.setSaturation(androidSat);

            // --- Hue ---
            // JavaFX: hue in [-360, 360], mapped to [-1, 1] via / 360.
            // We rotate the hue angle in degrees using a YIQ-based rotation matrix.
            float hueNorm = hue;
            if (Math.abs(hueNorm) > 360) hueNorm %= 360;
            android.graphics.ColorMatrix hueMatrix = buildHueRotationMatrix(hueNorm);

            // Combine: result = hue × saturation × brightness  (post-concat order)
            result.set(brightnessMatrix);
            result.postConcat(saturationMatrix);
            result.postConcat(hueMatrix);

            return result;
        }

        /**
         * Builds a hue-rotation ColorMatrix for the given angle in degrees.
         * Uses the standard YIQ/luminance-preserving rotation approach.
         */
        private android.graphics.ColorMatrix buildHueRotationMatrix(float degrees) {
            float rad = (float) Math.toRadians(degrees);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);

            // Luminance weights (ITU-R BT.601)
            float lr = 0.213f, lg = 0.715f, lb = 0.072f;

            return new android.graphics.ColorMatrix(new float[]{
                    lr + cos*(1-lr) + sin*(-lr),   lg + cos*(-lg)  + sin*(-lg),   lb + cos*(-lb)  + sin*(1-lb), 0, 0,
                    lr + cos*(-lr)  + sin*(0.143f), lg + cos*(1-lg) + sin*(0.140f),lb + cos*(-lb)  + sin*(-0.283f),0, 0,
                    lr + cos*(-lr)  + sin*(-(1-lr)),lg + cos*(-lg)  + sin*(lg),    lb + cos*(1-lb) + sin*(lb),   0, 0,
                    0,                              0,                              0,                             1, 0
            });
        }

// -----------------------------------------------------------------------
// Temperature tint — mirrors getTemperatureColor() + SOFT_LIGHT blend
// -----------------------------------------------------------------------

        /**
         * Returns a temperature tint as a pre-multiplied ColorMatrix that approximates
         * the JavaFX SOFT_LIGHT blend of a solid color over the image.
         *
         * SOFT_LIGHT formula (per channel): if src <= 0.5 → dst - (1-2*src)*dst*(1-dst)
         *                                   if src >  0.5 → dst + (2*src-1)*(D(dst)-dst)
         *   where D(x) = sqrt(x) for the brighter branch.
         *
         * Because ColorMatrix is linear, we approximate the per-pixel blend with a
         * linear scale + translate that matches the curve at dst = 0.5 (midtone target).
         */
        private android.graphics.ColorMatrix buildTemperatureMatrix() {
            if (Math.abs(temperature - 6500) <= 10) {
                // Neutral — identity matrix
                android.graphics.ColorMatrix m = new android.graphics.ColorMatrix();
                m.reset();
                return m;
            }

            float r, g, b, alpha;
            if (temperature < 6500) {
                // Warm: yellow/orange tint — Color(1.0, 0.6, 0.0, 0.4 * t)
                double t = Math.max(0, Math.min(1, (6500 - temperature) / 5000.0));
                r = 1.0f; g = 0.6f; b = 0.0f;
                alpha = (float)(0.4 * t);
            } else {
                // Cool: blue tint — Color(0.0, 0.4, 1.0, 0.4 * t)
                double t = Math.max(0, Math.min(1, (temperature - 6500) / 5000.0));
                r = 0.0f; g = 0.4f; b = 1.0f;
                alpha = (float)(0.4 * t);
            }

            // Linearise the SOFT_LIGHT approximation at dst=0.5:
            //   src <= 0.5 branch: scale = 1 - (1-2*src)*(1-dst)*... ≈ 1 + (2*src-1)*0.25
            //   Simplified to: out = scale*dst + translate, solved at dst=0 and dst=1.
            //
            // At dst=0: soft_light(src,0)=0  → translate = 0
            // At dst=1: soft_light(src,1)=1  → scale = 1
            // The tint manifests as a midtone push, so we encode it as:
            //   out_channel = dst * (1 - alpha*src) + alpha*src*sqrt(dst)  [continuous approx]
            // For ColorMatrix (linear only) we pick the tangent at dst=0.5:
            //   d/d(dst) at 0.5 ≈ (1 - alpha*src) + alpha*src/(2*sqrt(0.5))
            float scaleR  = 1f - alpha * r  + alpha * r  * 0.7071f; // 1/sqrt(2) ≈ 0.7071
            float scaleG  = 1f - alpha * g  + alpha * g  * 0.7071f;
            float scaleB  = 1f - alpha * b  + alpha * b  * 0.7071f;
            // Translate: the "lift" at dst=0 from the bright-src branch is 0 in soft-light,
            // but the warm/cool shift introduces a small toe — we add half the alpha*src push.
            float transR = alpha * r  * 0.5f * 255f;
            float transG = alpha * g  * 0.5f * 255f;
            float transB = alpha * b  * 0.5f * 255f;

            return new android.graphics.ColorMatrix(new float[]{
                    scaleR, 0,      0,      0, transR,
                    0,      scaleG, 0,      0, transG,
                    0,      0,      scaleB, 0, transB,
                    0,      0,      0,      1, 0
            });
        }

// -----------------------------------------------------------------------
// Apply to TextureView  (supports ColorFilter directly)
// -----------------------------------------------------------------------

        private void applyColorEffects(android.view.TextureView tv) {
            android.graphics.ColorMatrix combined = buildColorAdjustMatrix();
            combined.postConcat(buildTemperatureMatrix());
            tv.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null);
            android.graphics.Paint paint = new android.graphics.Paint();
            paint.setColorFilter(new android.graphics.ColorMatrixColorFilter(combined));
            tv.setLayerPaint(paint);
        }

// -----------------------------------------------------------------------
// Apply to Rajawali SurfaceView  (no Paint support — drive via material)
// -----------------------------------------------------------------------

        /**
         * Rajawali's SurfaceView renders through OpenGL, so we can't use
         * ColorMatrixColorFilter. Instead we expose the computed values so the
         * Rajawali material/renderer can consume them (e.g. as uniform floats
         * passed into a custom fragment shader or via Object3D tinting).
         *
         * Call getRajawaliColorMatrix() from your renderer whenever you rebuild
         * the material for this clip's surface.
         */
        private android.graphics.ColorMatrix rajawaliColorMatrix;

        private void applyColorEffectsToSurfaceView(org.rajawali3d.view.SurfaceView sv) {
            android.graphics.ColorMatrix combined = buildColorAdjustMatrix();
            combined.postConcat(buildTemperatureMatrix());
            rajawaliColorMatrix = combined;

            // If your renderer exposes a method to accept a ColorMatrix or its
            // float[20] array, call it here, for example:
            //
            //   if (renderer != null) {
            //       renderer.setColorMatrix(combined.getArray());
            //   }
            //
            // The float[20] layout is:
            //   [ scaleR, 0,      0,      0,  translateR*255,
            //     0,      scaleG, 0,      0,  translateG*255,
            //     0,      0,      scaleB, 0,  translateB*255,
            //     0,      0,      0,      1,  0              ]
        }

        /** Exposes the latest combined colour matrix for the Rajawali renderer. */
        public float[] getRajawaliColorMatrix() {
            return rajawaliColorMatrix != null ? rajawaliColorMatrix.getArray() : null;
        }










        private float normalizeAngle(float a) {
            // Map to [-180, 180] to avoid jump
            while (a > 180f) a -= 360f;
            while (a < -180f) a += 360f;
            return a;
        }












        public enum EditMode {
            MOVE, SCALE, ROTATE, NONE
        }


        public void release() {
            if (audioExtractor != null) {
                audioExtractor.release();
            }
            if(videoDecoder != null) {
                videoDecoder.release();
            }
            if(videoExtractor != null) {
                videoExtractor.release();
            }
            if(renderThreadExecutorAudio != null) {
                renderThreadExecutorAudio.shutdownNow();
            }
            if(renderThreadExecutorVideo != null) {
                renderThreadExecutorVideo.shutdownNow();
            }
            audioRunning = false;
            if (audioTrack != null) {
                try { audioTrack.pause(); audioTrack.flush(); } catch (Exception ignored) {}
                try { audioTrack.release(); } catch (Exception ignored) {}
                audioTrack = null;
            }

        }
    }


    public static class TimelineRenderer {
        /** "Mute project" of a voiceover take: every clip's preview sound is silent (the clock keeps running). */
        static volatile boolean projectMuted;
        /**
         * The preview speed the clips' sound plays at. Before, the sound always played at 1x while the playhead moved at the
         * preview speed: at 0.5x each clip's sound finished half way through the clip and was then silent until the next clip
         * (it sounded like scrubbing). Each clip's AudioTrack now plays at this speed with its pitch kept (PlaybackParams,
         * Android's own time-stretcher; iOS: AVPlayer rate + timeDomain).
         */
        static volatile float previewSpeed = 1f;

        /** Sets {@link #previewSpeed} and applies it to the clips' sound right away. */
        public void setPreviewSpeed(float speed) {
            if (!(speed > 0f)) speed = 1f;
            if (Math.abs(speed - previewSpeed) < 1e-4f) return;
            previewSpeed = speed;
            for (List<ClipRenderer> layer : trackLayers) {
                for (ClipRenderer cr : layer) cr.applyPreviewSpeed();
            }
        }

        /** A track's mute switch changed: its clips' preview sound follows at once (matched by clip, so a reorder cannot confuse it). */
        public void setTrackMuted(Track track) {
            for (List<ClipRenderer> layer : trackLayers) {
                for (ClipRenderer cr : layer) {
                    if (cr != null && track.clips.contains(cr.clip)) {
                        cr.trackMuted = track.muted;
                        cr.applyProjectMute();
                    }
                }
            }
        }

        /** Silences / restores the preview sound of all clips, also the ones already playing. */
        public void setProjectMuted(boolean muted) {
            projectMuted = muted;
            for (List<ClipRenderer> track : trackLayers) {
                for (ClipRenderer cr : track) if (cr != null) cr.applyProjectMute();
            }
        }

        private final Context context;
        private List<List<ClipRenderer>> trackLayers = new ArrayList<>();

        // GPU preview. null engine = legacy per-clip-view preview.
        private PreviewEngine engine;
        private Timeline renderedTimeline;
        private boolean gpuDisabledThisSession;
        // On-canvas move/scale/rotate overlay for the GPU preview (lives next to the canvas pane, not inside it)
        private PreviewGizmoView gizmo;
        /** The mask outline and handles (MaskGizmoView), built the first time a mask is edited; hidden otherwise. */
        private MaskGizmoView maskGizmo;
        private Context maskGizmoContext;
        private EditingActivity maskGizmoActivity;
        private FrameLayout maskGizmoPane;
        private VideoSettings maskGizmoSettings;
        private View blackBoxView, gpuSurfaceView;
        private FrameLayout canvasPane;

        private void removeGizmo() {
            if (gizmo != null) {
                gizmo.cancel();
                if (gizmo.getParent() instanceof ViewGroup) ((ViewGroup) gizmo.getParent()).removeView(gizmo);
                gizmo = null;
            }
        }

        /** Redraws the gizmo box (selection / time / layout changed). */
        public void refreshGizmo() {
            if (gizmo != null) gizmo.refresh();
            if (maskGizmo != null) maskGizmo.refresh();
        }

        /** The mask panel opened / closed: the mask's outline and handles replace the transform gizmo on the canvas. */
        // ---- the Background panel's eyedropper -------------------------------------------------------

        private FrameLayout colorPickOverlay;

        /**
         * Waits for a tap on the preview (a transparent layer over it, above the clip gizmo, with a hint on top), reads the colour
         * there with {@code clip}'s own chroma keys switched off, and reports it to {@code pick} on the UI thread.
         */
        public void startColorPick(Clip clip, ChromaEditController.ColorPick pick) {
            cancelColorPick();
            if (engine == null || gpuSurfaceView == null || maskGizmoPane == null || !(maskGizmoPane.getParent() instanceof ViewGroup)) {
                pick.onCancelled();
                return;
            }
            final Context context = maskGizmoContext;
            final ViewGroup outer = (ViewGroup) maskGizmoPane.getParent();
            final FrameLayout overlay = new FrameLayout(context);
            overlay.setClickable(true);
            TextView hint = new TextView(context);
            hint.setText(R.string.tap_the_picture_to_pick_a_colour);
            hint.setTextColor(0xFFFFFFFF);
            hint.setTextSize(13f);
            float density = context.getResources().getDisplayMetrics().density;
            hint.setPadding((int) (14 * density), (int) (7 * density), (int) (14 * density), (int) (7 * density));
            android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
            pill.setCornerRadius(18 * density);
            pill.setColor(0xB0000000);
            hint.setBackground(pill);
            FrameLayout.LayoutParams hintParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
            hintParams.topMargin = (int) (10 * density);
            overlay.addView(hint, hintParams);
            overlay.setOnTouchListener((v, event) -> {
                if (event.getAction() != android.view.MotionEvent.ACTION_UP) return true;
                int[] at = new int[2];
                gpuSurfaceView.getLocationOnScreen(at);
                float nx = (event.getRawX() - at[0]) / Math.max(1, gpuSurfaceView.getWidth());
                float ny = (event.getRawY() - at[1]) / Math.max(1, gpuSurfaceView.getHeight());
                if (nx < 0f || nx > 1f || ny < 0f || ny > 1f) return true; // outside the picture: stay armed
                final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
                engine.pickColor(clip, nx, ny, new PreviewEngine.PickListener() {
                    @Override public void onPicked(int argb) {
                        ui.post(() -> {
                            cancelColorPick();
                            pick.onPicked(argb);
                        });
                    }

                    @Override public void onFailed() {
                        ui.post(() -> {
                            cancelColorPick();
                            pick.onCancelled();
                        });
                    }
                });
                return true;
            });
            outer.addView(overlay, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            colorPickOverlay = overlay;
        }

        /** Takes the eyedropper's layer off the preview (no callback: the caller already knows). */
        public void cancelColorPick() {
            if (colorPickOverlay != null && colorPickOverlay.getParent() instanceof ViewGroup) {
                ((ViewGroup) colorPickOverlay.getParent()).removeView(colorPickOverlay);
            }
            colorPickOverlay = null;
        }

        public void setMaskEditing(boolean on) {
            if (gizmo != null) gizmo.setSuspended(on);
            if (on && maskGizmo == null) buildMaskGizmo();
            if (maskGizmo != null) {
                maskGizmo.setVisibility(on ? View.VISIBLE : View.GONE);
                maskGizmo.refresh();
            }
        }

        /** The preview was built again, maybe at another canvas size: so is the mask overlay, if there is one. */
        private void rebuildMaskGizmo() {
            if (maskGizmo == null) return;
            boolean editing = maskGizmo.getVisibility() == View.VISIBLE;
            if (maskGizmo.getParent() instanceof ViewGroup) ((ViewGroup) maskGizmo.getParent()).removeView(maskGizmo);
            maskGizmo = null;
            if (editing) setMaskEditing(true);
        }

        private void buildMaskGizmo() {
            if (maskGizmoPane == null || !(maskGizmoPane.getParent() instanceof ViewGroup)
                    || maskGizmoActivity == null || maskGizmoActivity.maskController == null) return;
            final EditingActivity activity = maskGizmoActivity;
            final int canvasW = maskGizmoSettings.videoWidth, canvasH = maskGizmoSettings.videoHeight;
            MaskGizmoView.Host host = new MaskGizmoView.Host() {
                @Override public Clip selectedClip() { return EditingActivity.selectedClip; }
                @Override public boolean isPlaying() { return activity.isPlaying; }
                @Override public double[] boxQuad(Clip clip) {
                    if (clip == null) return null;
                    // An effect clip's mask works over the whole canvas; any other clip's in its own box.
                    if (clip.type == ClipType.EFFECT) return new double[]{0, 0, canvasW, 0, canvasW, canvasH, 0, canvasH};
                    return gizmo == null ? null : gizmo.boxQuad(clip, activity.currentTime);
                }
            };
            maskGizmo = new MaskGizmoView(maskGizmoContext, host, activity.maskController, maskGizmoPane, canvasW, canvasH);
            ViewGroup outer = (ViewGroup) maskGizmoPane.getParent();
            int above = Math.max(outer.indexOfChild(maskGizmoPane), outer.indexOfChild(gizmo != null ? gizmo : maskGizmoPane));
            outer.addView(maskGizmo, above + 1,
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            maskGizmo.setVisibility(View.GONE);
        }

        /** True when the GPU preview engine is running (false: the legacy per-clip views are in use). */
        public boolean hasGpuPreview() {
            return engine != null;
        }

        /** Re-renders the GPU preview at {@code time} without touching the legacy per-clip views. */
        public void renderNow(float time) {
            if (engine != null) engine.render(renderedTimeline, time, false);
        }

        public TimelineRenderer(Context context) {
            this.context = context;
        }

        public void buildTimeline(Timeline timeline, MainAreaScreen.ProjectData properties, VideoSettings settings, EditingActivity editingActivity, FrameLayout previewViewGroup, TextView textCanvasControllerInfo)
        {
            // Release the previous render session
            release();

            removeGizmo();
            canvasPane = previewViewGroup;
            previewViewGroup.removeAllViews();

            // Black box for blank video
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            );
            View blackBox = new View(context);
            blackBoxView = blackBox;
            blackBox.setBackgroundColor(Color.BLACK);
            previewViewGroup.addView(blackBox, params);

            renderedTimeline = timeline;
            if (!settings.isLegacyPreview() && !gpuDisabledThisSession) {
                try {
                    engine = new PreviewEngine(context, properties, settings.videoWidth, settings.videoHeight,
                            settings.isStretchToFull(), settings.isUseProxyPreview(), message ->
                            new Handler(Looper.getMainLooper()).post(() -> {
                                // The engine died (EGL/driver problem): fall back to the legacy preview once.
                                if (engine == null || gpuDisabledThisSession) return;
                                gpuDisabledThisSession = true;
                                LoggingManager.LogToToast(editingActivity, editingActivity.getString(R.string.gpu_preview_unavailable_using_the));
                                editingActivity.regeneratingTimelineRenderer();
                            }));
                    TextureView gpuView = new TextureView(context);
                    gpuView.setOpaque(true);
                    previewViewGroup.addView(gpuView, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                    gpuSurfaceView = gpuView;
                    engine.attach(gpuView);
                    attachGizmo(context, editingActivity, previewViewGroup, settings, textCanvasControllerInfo);
                    rebuildMaskGizmo();
                } catch (Exception e) {
                    LoggingManager.LogExceptionToNoteOverlay(context, e);
                    if (engine != null) { engine.close(); engine = null; }
                    gpuDisabledThisSession = true;
                }
            }

            trackLayers = new ArrayList<>();

            for (Track track : timeline.tracks) {
                List<ClipRenderer> renderers = new ArrayList<>();
                for (Clip clip : track.clips) {
                    switch (clip.type)
                    {
                        case VIDEO:
                        case AUDIO:
                        case IMAGE:
                        case SCENE_3D:
                            ClipRenderer clipRenderer = new ClipRenderer(context, clip, properties, settings, editingActivity, previewViewGroup, textCanvasControllerInfo, engine != null);
                            clipRenderer.trackMuted = track.muted;
                            renderers.add(clipRenderer);
                            break;
                    }
                }
                trackLayers.add(renderers);
            }
        }
        public void updateTime(float time, boolean isSeekingOnly)
        {
            for (List<ClipRenderer> trackRenderer : trackLayers) {
                for (ClipRenderer clipRenderer : trackRenderer) {
                    if(clipRenderer != null)
                    {
                        if(clipRenderer.isVisible(time))
                        {
                            if(clipRenderer.textureView != null)
                                clipRenderer.textureView.setVisibility(View.VISIBLE);
                            if(clipRenderer.surfaceView != null)
                                clipRenderer.surfaceView.setVisibility(View.VISIBLE);
                        }
                        else {
                            if(clipRenderer.textureView != null)
                                clipRenderer.textureView.setVisibility(View.GONE);
                            if(clipRenderer.surfaceView != null)
                                clipRenderer.surfaceView.setVisibility(View.GONE);
                            clipRenderer.isPlaying = false;
                        }
                        clipRenderer.renderFrame(time, isSeekingOnly);
                    }
                }
            }
            if (engine != null) engine.render(renderedTimeline, time, !isSeekingOnly);
            if (gizmo != null) gizmo.refresh();
            if (maskGizmo != null) maskGizmo.refresh();
        }

        private void attachGizmo(Context context, EditingActivity activity, FrameLayout pane, VideoSettings settings, TextView infoView) {
            if (!(pane.getParent() instanceof ViewGroup)) return;
            ViewGroup outer = (ViewGroup) pane.getParent();
            PreviewGizmoView.Host host = new PreviewGizmoView.Host() {
                @Override public Timeline timeline() { return renderedTimeline; }
                @Override public float currentTime() { return activity.currentTime; }
                @Override public boolean isPlaying() { return activity.isPlaying; }
                @Override public boolean isMultiSelect() { return activity.getClipSelectMultiple(); }
                @Override public Clip selectedClip() { return EditingActivity.selectedClip; }
                // Like Desktop: a tap on the canvas takes the clip's whole group; tapping it again narrows to that one clip.
                @Override public void selectClip(Clip clip) { activity.selectingClip(clip, false); }
                @Override public void commit(String name, Runnable redo, Runnable undo) {
                    activity.executeCommand(new TransformGestureCommand(name, redo, undo));
                }
                @Override public void requestRender() { renderNow(activity.currentTime); }
                @Override public void gestureStarts(Clip clip) { activity.sheetBeforeGesture(clip); }
                @Override public void clipChanged(Clip clip) {
                    activity.sheetAfterGesture(clip);
                    renderNow(activity.currentTime);
                    refreshGizmo();
                }
                @Override public boolean moveTracked(Clip clip, VideoProperties from, VideoProperties to) { return activity.moveTrackedClip(clip, from, to); }
                @Override public void addKeyframe(Clip clip, Keyframe keyframe) { activity.addKeyframe(clip, keyframe); }
                @Override public void removeKeyframe(Clip clip, Keyframe keyframe) { activity.removeKeyframe(clip, keyframe); }
                @Override public boolean claimedByOtherView(float cx, float cy) {
                    // The children are laid out in the pane's own pixels, not the canvas's.
                    float px = cx * pane.getWidth() / Math.max(1, settings.videoWidth), py = cy * pane.getHeight() / Math.max(1, settings.videoHeight);
                    android.graphics.Rect r = new android.graphics.Rect();
                    for (int i = 0; i < pane.getChildCount(); i++) {
                        View child = pane.getChildAt(i);
                        if (child == blackBoxView || child == gpuSurfaceView || child.getVisibility() != View.VISIBLE) continue;
                        child.getHitRect(r);
                        if (r.contains((int) px, (int) py)) return true;
                    }
                    return false;
                }
                @Override public void showInfo(String text) {
                    if (infoView != null) infoView.setText(text);
                }
            };
            gizmo = new PreviewGizmoView(context, host, pane, settings.videoWidth, settings.videoHeight,
                    settings.isStretchToFull(), settings.frameRate);
            gizmo.setSnapEnabled(settings.isSnapGuides());
            maskGizmoContext = context;
            maskGizmoActivity = activity;
            maskGizmoPane = pane;
            maskGizmoSettings = settings;
            // Directly above the canvas pane, below any alert panels that follow it.
            outer.addView(gizmo, outer.indexOfChild(pane) + 1,
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        /** On-canvas gizmo snapping on/off, live. */
        public void setSnapGuides(boolean on) {
            if (gizmo != null) gizmo.setSnapEnabled(on);
        }

        /** Remove Background wrote its files again: the GPU preview lets go of the old ones and shows the new. */
        public void refreshCutouts() {
            if (engine != null) engine.refreshCutouts();
        }

        /** Proxy vs original clips for the GPU preview; no effect on the legacy preview. */
        public void setUseProxyPreview(boolean useProxy) {
            if (engine != null) engine.setUseProxy(useProxy);
        }


        public void startPlayAt(float playheadTime) {

            if (engine != null) engine.render(renderedTimeline, playheadTime, true);
            boolean renderedAny = false;

            for (List<ClipRenderer> track : trackLayers) {
                for (ClipRenderer clipRenderer : track) {
                    if (clipRenderer.isVisible(playheadTime)) {
                        clipRenderer.renderFrame(playheadTime, false);
                        renderedAny = true;
                    }
                }
            }

            if (!renderedAny) {
                renderSolidBlack();
            }
        }

        private void renderSolidBlack() {
//            GLES20.glClearColor(0f, 0f, 0f, 1f);
//            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        }

        public void release() {
            removeGizmo();
            if (engine != null) {
                engine.close();
                engine = null;
            }
            for (List<ClipRenderer> track : trackLayers) {
                for (ClipRenderer cr : track) cr.release();
            }
            trackLayers.clear();
        }
    }



    private void processBackgroundRemoval(Clip clip) {
        runBackgroundCutout(clip, false);
    }

    /**
     * Makes the cut-out of a picture or video clip (Remove Background). {@code force}: finish it again even though it exists (the Edge
     * sliders or the brush strokes changed; only the quick finish step runs, not the model).
     */
    private void runBackgroundCutout(Clip clip, boolean force) {
        if (clip == null || (clip.type != ClipType.IMAGE && clip.type != ClipType.VIDEO)) return;
        if (!force && BackgroundRemover.exists(clip, properties)) {
            // Already processed
            timelineRenderer.updateTime(currentTime, true);
            return;
        }
        clipEditSpecificAreaScreen.removeBackgroundProgress.setVisibility(View.VISIBLE);
        clipEditSpecificAreaScreen.removeBackgroundProgress.setIndeterminate(true);
        BackgroundRemover.run(this, clip, properties, new BackgroundRemover.Callback() {
            @Override
            public void onProgress(int percent) {
                runOnUiThread(() -> {
                    clipEditSpecificAreaScreen.removeBackgroundProgress.setIndeterminate(false);
                    clipEditSpecificAreaScreen.removeBackgroundProgress.setProgress(percent);
                });
            }

            @Override
            public void onSuccess() {
                runOnUiThread(() -> {
                    clipEditSpecificAreaScreen.removeBackgroundProgress.setVisibility(View.GONE);
                    if (clip.type == ClipType.VIDEO) {
                        LoggingManager.LogToToast(EditingActivity.this, EditingActivity.this.getString(R.string.video_background_mask_generated));
                    }
                    timelineRenderer.refreshCutouts();
                    timelineRenderer.updateTime(currentTime, true);
                });
            }

            @Override
            public void onFailure(Exception e) {
                runOnUiThread(() -> {
                    clipEditSpecificAreaScreen.removeBackgroundProgress.setVisibility(View.GONE);
                    LoggingManager.LogToToast(EditingActivity.this, I18n.f("Failed to remove background: %s", e.getMessage()));
                    clip.removeBackground = false;
                    if (selectedClip == clip) bindBackgroundEdgeControls(clip);
                    timelineRenderer.updateTime(currentTime, true);
                });
            }
        });
    }

    /** The Edge sliders and the brush of Remove Background, shown while the cut-out is on. */
    private void bindBackgroundEdgeControls(Clip clip) {
        final ClipEditSpecificAreaScreen sheet = clipEditSpecificAreaScreen;
        sheet.removeBackgroundEdgeBox.setVisibility(clip.removeBackground ? View.VISIBLE : View.GONE);
        // Auto Remove Background (the model) and Manual (the brush) replace each other: the switch is on for the automatic one only.
        sheet.removeBackgroundCheckbox.setOnCheckedChangeListener(null);
        sheet.removeBackgroundCheckbox.setChecked(clip.removeBackground && !BackgroundRemover.isManual(clip, properties));
        sheet.removeBackgroundCheckbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            final Clip target = selectedClip;
            if (target == null) return;
            final boolean beforeRemove = target.removeBackground;
            final java.io.File strokesFile = BackgroundRemover.strokesFile(target, properties);
            final byte[] strokesBefore = readFileBytes(strokesFile);
            final boolean wasAuto = beforeRemove && strokesBefore == null;
            if (isChecked == wasAuto) return;
            executeCommand(new CutoutEditCommand(target, "Auto Remove Background", () -> {
                target.removeBackground = isChecked;
                writeFileBytes(strokesFile, null); // the brush work is dropped
            }, () -> {
                target.removeBackground = beforeRemove;
                writeFileBytes(strokesFile, strokesBefore);
            }));
        });
        sheet.removeBackgroundFeatherSeek.setOnSeekBarChangeListener(null);
        sheet.removeBackgroundShiftSeek.setOnSeekBarChangeListener(null);
        sheet.removeBackgroundSharpnessSeek.setOnSeekBarChangeListener(null);
        sheet.removeBackgroundFeatherSeek.setProgress(Math.round(clip.removeBackgroundFeather));
        sheet.removeBackgroundShiftSeek.setProgress(Math.round(clip.removeBackgroundShift) + 100);
        sheet.removeBackgroundSharpnessSeek.setProgress(Math.round(clip.removeBackgroundSharpness));
        final float[] startValues = new float[3];
        android.widget.SeekBar.OnSeekBarChangeListener released = new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar bar, int progress, boolean fromUser) {}
            @Override public void onStartTrackingTouch(android.widget.SeekBar bar) {
                if (selectedClip == null) return;
                startValues[0] = selectedClip.removeBackgroundFeather;
                startValues[1] = selectedClip.removeBackgroundShift;
                startValues[2] = selectedClip.removeBackgroundSharpness;
            }
            @Override public void onStopTrackingTouch(android.widget.SeekBar bar) {
                if (selectedClip == null || !selectedClip.removeBackground) return;
                final Clip target = selectedClip;
                final float[] before = startValues.clone();
                final float[] after = {
                        sheet.removeBackgroundFeatherSeek.getProgress(),
                        sheet.removeBackgroundShiftSeek.getProgress() - 100,
                        sheet.removeBackgroundSharpnessSeek.getProgress()};
                if (before[0] == after[0] && before[1] == after[1] && before[2] == after[2]) return;
                // One undo step for the let-go of a slider: the three values before and after, and the cut-out finished again.
                executeCommand(new CutoutEditCommand(target, "Remove Background edge", () -> {
                    target.removeBackgroundFeather = after[0];
                    target.removeBackgroundShift = after[1];
                    target.removeBackgroundSharpness = after[2];
                }, () -> {
                    target.removeBackgroundFeather = before[0];
                    target.removeBackgroundShift = before[1];
                    target.removeBackgroundSharpness = before[2];
                }));
            }
        };
        sheet.removeBackgroundFeatherSeek.setOnSeekBarChangeListener(released);
        sheet.removeBackgroundShiftSeek.setOnSeekBarChangeListener(released);
        sheet.removeBackgroundSharpnessSeek.setOnSeekBarChangeListener(released);
        sheet.removeBackgroundBrushButton.setOnClickListener(v -> {
            final Clip target = selectedClip;
            if (target == null) return;
            double inSource = Math.max(0.0, target.startClipTrim + (currentTime - target.startTime));
            final java.io.File strokesFile = BackgroundRemover.strokesFile(target, properties);
            final byte[] strokesBefore = readFileBytes(strokesFile);
            BackgroundBrushDialog.show(this, target, properties, inSource, changed -> {
                if (!changed) return;
                // The dialog has written (or deleted) the strokes file: one undo step holding the file's old and new bytes.
                final byte[] strokesAfter = readFileBytes(strokesFile);
                final boolean beforeRemove = target.removeBackground;
                executeCommand(new CutoutEditCommand(target, "Manual Remove Background", () -> {
                    writeFileBytes(strokesFile, strokesAfter);
                    target.removeBackground = strokesAfter != null; // strokes in: the manual cut-out replaces the automatic one; all cleared: nothing is cut out
                }, () -> {
                    writeFileBytes(strokesFile, strokesBefore);
                    target.removeBackground = beforeRemove;
                }));
            });
        });
    }

    /** The file's bytes, null when it doesn't exist. */
    private static byte[] readFileBytes(java.io.File file) {
        if (file == null || !file.isFile()) return null;
        try (java.io.FileInputStream in = new java.io.FileInputStream(file);
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            return null;
        }
    }

    /** Puts the bytes back; null deletes the file. */
    private static void writeFileBytes(java.io.File file, byte[] data) {
        if (file == null) return;
        if (data == null) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            return;
        }
        if (file.getParentFile() != null) //noinspection ResultOfMethodCallIgnored
            file.getParentFile().mkdirs();
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
            out.write(data);
        } catch (java.io.IOException ignored) {
            // the next finish then simply sees the file as it is
        }
    }

    /**
     * An undo step of Remove Background's Edge sliders or brush: running it applies the change ({@code apply}) and finishes the
     * cut-out again; undoing puts the old state back ({@code revert}) and finishes it again. The cut-out is only finished while
     * the clip's Remove Background is on.
     */
    private final class CutoutEditCommand implements CommandUtils.Command {
        private final Clip clip;
        private final String name;
        private final Runnable apply, revert;

        CutoutEditCommand(Clip clip, String name, Runnable apply, Runnable revert) {
            this.clip = clip;
            this.name = name;
            this.apply = apply;
            this.revert = revert;
        }

        private void finishAgain() {
            if (clip.removeBackground) runBackgroundCutout(clip, true);
            else {
                timelineRenderer.refreshCutouts();
                timelineRenderer.updateTime(currentTime, true);
            }
            if (selectedClip == clip) bindBackgroundEdgeControls(clip);
        }

        @Override public void execute() { apply.run(); finishAgain(); }
        @Override public void undo() { revert.run(); finishAgain(); }
        @Override public String toString() { return "Change " + name + ": " + clip.getClipName(); }
    }
}



