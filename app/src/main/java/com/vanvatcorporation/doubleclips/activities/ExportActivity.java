package com.vanvatcorporation.doubleclips.activities;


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
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;

import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.Log;
import com.arthenica.ffmpegkit.Statistics;
import com.vanvatcorporation.doubleclips.AdsHandler;
import com.vanvatcorporation.doubleclips.AudioMixdown;
import com.vanvatcorporation.doubleclips.FFmpegEdit;
import com.vanvatcorporation.doubleclips.OpenGLEdit;
import com.vanvatcorporation.doubleclips.OpenGLEditNative;
import com.vanvatcorporation.doubleclips.FFmpegEditNative;
import com.vanvatcorporation.doubleclips.ExportEstimate;
import com.vanvatcorporation.doubleclips.ExportFormat;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.activities.export.VideoPropertiesExportSpecificAreaScreen;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.constants.Constants;
import com.vanvatcorporation.doubleclips.ReverseMap;
import com.vanvatcorporation.doubleclips.ReverseProcessor;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.AuthRepository;
import com.vanvatcorporation.doubleclips.dynamiclibs.auth.LoginActivity;
import com.vanvatcorporation.doubleclips.TemplatePackager;
import com.vanvatcorporation.doubleclips.helper.AppNotifications;
import com.vanvatcorporation.doubleclips.helper.IOHelper;
import com.vanvatcorporation.doubleclips.helper.ParserHelper;
import com.vanvatcorporation.doubleclips.impl.AppCompatActivityImpl;
import com.vanvatcorporation.doubleclips.impl.SectionView;
import com.vanvatcorporation.doubleclips.impl.java.RunnableImpl;
import com.vanvatcorporation.doubleclips.manager.LoggingManager;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.RequestBody;
import okhttp3.Response;
import okio.Buffer;
import okio.BufferedSink;
import okio.ForwardingSink;
import okio.Okio;
import okio.Sink;

public class ExportActivity extends AppCompatActivityImpl {

    EditingActivity.Timeline timeline;
    MainAreaScreen.ProjectData properties;
    EditingActivity.VideoSettings settings;


    private VideoPropertiesExportSpecificAreaScreen videoPropertiesExportSpecificAreaScreen;

    RelativeLayout modifyZone;

    ProgressBar statusBar, globalStatusBar;
    TextView logText, statusText, globalStatusText;
    EditText commandText;
    ScrollView logScroll;
    CheckBox logCheckbox, truncateCheckbox, scrollLockCheckbox;
    Button exportButton;
    /** Ticked: the export becomes a template instead of a file (its preview is always an .mp4). Not remembered. */
    CheckBox exportAsTemplateCheckbox;

    android.widget.RadioGroup renderEngineRadioGroup;

    /** The Output summary: what the export will make and its estimated size. */
    TextView outputResolution, outputFrameRate, outputQualityLabel, outputQuality, outputDuration, outputFormat, outputEstimate, outputEstimateNote;

    SectionView logSection, advancedSection;


    /** A video was just saved: Play's rating popup comes when the user is back from the player that shows it (onResume). */
    private boolean reviewWhenBack = false;

    private ActivityResultLauncher<Intent> filePickerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    Uri uri = result.getData().getData();
                    ExportFormat format = ExportFormat.waitingIn(properties.getProjectPath());
                    if (format == null) return;
                    File exported = format.fileIn(properties.getProjectPath());

                    if (!saveTo(exported, uri)) return;     // the file stays in the project: offered again the next time this screen opens

                    IOHelper.deleteFile(exported.getPath());
                    reviewWhenBack = true;


                    // Create an intent to view the media
                    Intent intent = new Intent(Intent.ACTION_VIEW);
                    intent.setDataAndType(uri, format.isAudioOnly() ? "audio/*" : format.isGif() ? "image/gif" : "video/*");
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); // Grant permission if needed

                    // Start the activity
                    if (intent.resolveActivity(getPackageManager()) != null) {
                        startActivity(intent);
                    } else {
                        // Handle the case where no app can handle the intent
                        System.out.println("No app available to open this media.");
                    }
                }
            }
    );


    /** Copies the finished file to the place the user picked, piece by piece (a video can be bigger than the memory an app gets). */
    private boolean saveTo(File exported, Uri uri) {
        try (java.io.InputStream in = new java.io.FileInputStream(exported);
             java.io.OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
            if (out == null) throw new java.io.IOException(I18n.f("Can't write to %s", uri));
            byte[] buffer = new byte[256 * 1024];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return true;
        } catch (java.io.IOException | SecurityException e) {
            LoggingManager.LogExceptionToNoteOverlay(this, e);
            return false;
        }
    }

    /**
     * An export that was never saved is replaced by the one that starts now, whatever format it had. Only once it really starts: the
     * user can still cancel at a warning, or have no sound to export.
     */
    private void deleteUnsavedExports() {
        for (ExportFormat old : ExportFormat.values()) {
            File left = old.fileIn(properties.getProjectPath());
            if (left.isFile()) IOHelper.deleteFile(left.getPath());
        }
    }

    // ---- File format ----------------------------------------------------------------------------------------------

    private ExportFormat chosenFormat() { return ExportFormat.of(settings.getExportFormat()); }
    private ExportFormat.GifSize gifSize() { return ExportFormat.GifSize.of(settings.getExportGifSize()); }

    private String gifSizeName(ExportFormat.GifSize size) {
        int name = size == ExportFormat.GifSize.SMALL ? R.string.export_gif_small : size == ExportFormat.GifSize.MEDIUM ? R.string.export_gif_medium
                : size == ExportFormat.GifSize.LARGE ? R.string.export_gif_large : R.string.export_gif_full;
        return getString(name) + " \u00B7 " + size.describe(settings.getVideoWidth(), settings.getVideoHeight(), settings.getFrameRate());
    }

    private void pickFormat() {
        ExportFormat[] all = ExportFormat.values();
        String[] names = new String[all.length];
        for (int i = 0; i < all.length; i++) names[i] = all[i].label;
        new AlertDialog.Builder(this)
                .setTitle(R.string.export_summary_format)
                .setSingleChoiceItems(names, chosenFormat().ordinal(), (dialog, which) -> {
                    settings.setExportFormat(all[which].ext);
                    settings.saveSettings(this, properties);
                    refreshOutputSummary();
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void pickGifSize() {
        ExportFormat.GifSize[] all = ExportFormat.GifSize.values();
        String[] names = new String[all.length];
        for (int i = 0; i < all.length; i++) names[i] = gifSizeName(all[i]);
        new AlertDialog.Builder(this)
                .setTitle(R.string.export_gif_size)
                .setSingleChoiceItems(names, gifSize().ordinal(), (dialog, which) -> {
                    settings.setExportGifSize(all[which].id);
                    settings.saveSettings(this, properties);
                    refreshOutputSummary();
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** A rendered video into a GIF, as two tasks of the queue: its 256 colors, then the pictures. */
    private void queueGif(String video, String gif, Runnable onDone) {
        final String palette = IOHelper.CombinePath(properties.getProjectPath(), "export_gif_palette_tmp.png");
        final int width = settings.getVideoWidth(), height = settings.getVideoHeight(), fps = settings.getFrameRate();
        final Runnable failed = () -> {
            FFmpegEdit.queue.cancelAllTask();
            for (String path : new String[]{palette, gif, video}) IOHelper.deleteFile(path);
            finishExportRendering();
        };
        FFmpegEdit.runAnyCommand(this, ExportFormat.gifPaletteCommand(video, palette, gifSize(), width, height, fps), "GIF colors",
                () -> { }, failed, ffmpegLogCallback(), ffmpegStatsCallback());
        FFmpegEdit.runAnyCommand(this, ExportFormat.gifCommand(video, palette, gif, gifSize(), width, height, fps), "GIF",
                () -> {
                    IOHelper.deleteFile(palette);
                    onDone.run();
                }, failed, ffmpegLogCallback(), ffmpegStatsCallback());
    }

    /** MP3 / M4A / WAV: the project's sound, mixed as in the preview. No picture is rendered, so the engine doesn't matter. */
    private void exportSoundOnly(ExportFormat format) {
        if (!timelineHasAudio()) {
            new AlertDialog.Builder(this).setTitle(R.string.export).setMessage(R.string.export_no_sound)
                    .setPositiveButton(R.string.ok, null).show();
            return;
        }
        deleteUnsavedExports();
        startExportRendering();
        AdsHandler.loadBothAds(this, this);
        final String projectPath = properties.getProjectPath();
        final File out = format.fileIn(projectPath);
        final File mix = format == ExportFormat.WAV ? out : new File(projectPath, "export_sound_only_tmp.wav");
        final Runnable done = () -> runOnUiThread(() -> {
            exportRendered(false);
            exportClipTo(false, "", 0, new ArrayList<>(), new ArrayList<>());
        });
        final java.util.concurrent.CountDownLatch queued = new java.util.concurrent.CountDownLatch(1);

        queueAudioMix(mix, queued, format == ExportFormat.WAV ? done : null);      // a .wav is the mix itself
        if (format != ExportFormat.WAV) {
            FFmpegEdit.runAnyCommand(this, format.audioCommand(mix.getPath(), out.getPath()), "Finalizing Export (" + format.ext.toUpperCase(java.util.Locale.ROOT) + ")",
                    () -> {
                        IOHelper.deleteFile(mix.getPath());
                        done.run();
                    },
                    () -> {
                        IOHelper.deleteFile(mix.getPath());
                        IOHelper.deleteFile(out.getPath());
                        finishExportRendering();
                    },
                    ffmpegLogCallback(), ffmpegStatsCallback());
        }
        queued.countDown();
        if (!isLogUpdateRunning) runLogUpdate();
    }

    /** The queue's task that mixes the project's sound into a .wav (the same maths as the preview). {@code onDone} only when it is the last one. */
    private void queueAudioMix(File wav, java.util.concurrent.CountDownLatch queued, @Nullable Runnable onDone) {
        FFmpegEdit.queue.enqueue(new FFmpegEdit.FfmpegRenderQueue.FfmpegRenderQueueInfo("Mixing Audio", () ->
                new Thread(() -> {
                    boolean ok = false;
                    AudioMixdown.Prepared prepared = null;
                    try {
                        queued.await();
                        appendToLogWindow("Mixing audio (native)...");
                        prepared = AudioMixdown.prepare(timeline, properties.getProjectPath(), () -> reverseCancelled, this::appendToLogWindow);
                        ok = AudioMixdown.render(timeline, prepared.paths, timeline.duration, wav,
                                fraction -> setTaskProgress((int) (fraction * 100)), () -> reverseCancelled);
                    } catch (Exception | OutOfMemoryError e) {
                        LoggingManager.LogToPersistentDataPath(this, "Native audio mix failed: " + LoggingManager.getStackTraceFromException(e instanceof Exception ? (Exception) e : new RuntimeException(e)));
                        appendToLogWindow("Audio mix failed: " + e.getMessage());
                    } finally {
                        if (prepared != null) prepared.cleanup();
                    }
                    if (!ok) {
                        // Stop the chain: without the audio file the next step can't work.
                        IOHelper.deleteFile(wav.getPath());
                        FFmpegEdit.queue.cancelAllTask();
                        finishExportRendering();
                    } else {
                        FFmpegEdit.queue.taskCompleted();
                        if (onDone != null) onDone.run();
                    }
                }).start()));
    }

    boolean isLogUpdateRunning = false;
    Handler logUpdateHandler = new Handler(Looper.getMainLooper());
    Runnable logUpdateRunnable = new Runnable() {
        @Override
        public void run() {
            if (FFmpegEdit.queue.currentRenderQueue == null) return;
            statusText.setText(I18n.loose(FFmpegEdit.queue.currentRenderQueue.taskName));

            globalStatusBar.setMax(FFmpegEdit.queue.totalQueue);
            globalStatusBar.setProgress(FFmpegEdit.queue.queueDone);

            globalStatusText.setText(I18n.f("Running tasks: (%d/%d)", FFmpegEdit.queue.queueDone, FFmpegEdit.queue.totalQueue));

            if (!FFmpegEdit.queue.isRunning) {
                isLogUpdateRunning = false;
            }
            if (isLogUpdateRunning)
                logUpdateHandler.postDelayed(logUpdateRunnable, 500);
        }
    };


    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.layout_export);

        properties = (MainAreaScreen.ProjectData) createrBundle.getSerializable("ProjectProperties");
        com.vanvatcorporation.doubleclips.TextRasterizer.setFontRoot(properties.getProjectPath()); // imported fonts, for the FFmpeg export
        timeline = (EditingActivity.Timeline) createrBundle.getSerializable("ProjectTimeline");
        settings = (EditingActivity.VideoSettings) createrBundle.getSerializable("ProjectSettings");


        findViewById(R.id.backButton).setOnClickListener(v -> {
            finish();
        });
        findViewById(R.id.settingsButton).setOnClickListener(v -> {
            videoPropertiesExportSpecificAreaScreen.open();
        });
        findViewById(R.id.generateCmdButton).setOnClickListener(v -> {
            generateCommand();
        });
        findViewById(R.id.generateTemplateCmdButton).setOnClickListener(v -> {
            generateTemplateCommand();
        });
        exportButton = findViewById(R.id.exportButton);
        exportButton.setOnClickListener(v -> {
            boolean asTemplate = exportAsTemplateCheckbox.isChecked();
            // Before the long render, not after it.
            if (asTemplate && AuthRepository.getInstance(this).getCurrentUser() == null) {
                new AlertDialog.Builder(this)
                        .setTitle(R.string.login_required)
                        .setMessage(R.string.export_template_login)
                        .setPositiveButton(R.string.sign_in, (dialog, which) -> startActivity(new Intent(this, LoginActivity.class)))
                        .setNegativeButton(R.string.cancel, null)
                        .show();
                return;
            }
            exportClipViaChosenEngine(asTemplate);
        });

        exportAsTemplateCheckbox = findViewById(R.id.exportAsTemplateCheckbox);
        exportAsTemplateCheckbox.setOnCheckedChangeListener((box, checked) -> refreshOutputSummary());

        renderEngineRadioGroup = findViewById(R.id.renderEngineRadioGroup);
        if (settings.isOpenGlRenderEngine()) {
            renderEngineRadioGroup.check(R.id.renderEngineOpenGlRadio);
        }
        renderEngineRadioGroup.setOnCheckedChangeListener((group, checkedId) -> {
            settings.setRenderEngine(checkedId == R.id.renderEngineOpenGlRadio ? "opengl" : "ffmpeg");
            settings.saveSettings(this, properties);
            refreshOutputSummary();   // the two engines pick their bitrate differently
        });

        modifyZone = findViewById(R.id.modifyZone);

        outputResolution = findViewById(R.id.outputResolution);
        outputFrameRate = findViewById(R.id.outputFrameRate);
        outputQualityLabel = findViewById(R.id.outputQualityLabel);
        outputQuality = findViewById(R.id.outputQuality);
        outputDuration = findViewById(R.id.outputDuration);
        outputFormat = findViewById(R.id.outputFormat);
        outputEstimate = findViewById(R.id.outputEstimate);
        outputEstimateNote = findViewById(R.id.outputEstimateNote);
        findViewById(R.id.outputFormatRow).setOnClickListener(v -> pickFormat());
        findViewById(R.id.outputGifSizeRow).setOnClickListener(v -> pickGifSize());
        refreshOutputSummary();

        logText = findViewById(R.id.logText);
        statusBar = findViewById(R.id.statusBar);
        globalStatusBar = findViewById(R.id.globalStatusBar);
        statusText = findViewById(R.id.statusText);
        globalStatusText = findViewById(R.id.globalStatusText);
        logScroll = findViewById(R.id.logScroll);
        logCheckbox = findViewById(R.id.logCheckbox);
        truncateCheckbox = findViewById(R.id.truncateCheckbox);
        scrollLockCheckbox = findViewById(R.id.scrollLockCheckbox);

        commandText = findViewById(R.id.exportCommand);

        logSection = findViewById(R.id.logSection);
        advancedSection = findViewById(R.id.advancedSection);


        // Detect the last export session, if exist, try to export again.
        if (ExportFormat.waitingIn(properties.getProjectPath()) != null) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.you_have_an_unexported_video)
                    .setMessage(R.string.would_you_like_to_export_it_now)
                    .setPositiveButton(R.string.yes, (dialog, which) -> {

                        exportClipTo(false, "", 0, new ArrayList<>(), new ArrayList<>());
                        dialog.dismiss();
                    })
                    .setNegativeButton(R.string.no, (dialog, which) -> {
                        dialog.dismiss();
                    })
                    .show();
        }


        setupSpecificEdit();



    }


    private void setupSpecificEdit() {


        // ===========================       VIDEO PROPERTIES ZONE       ====================================
        videoPropertiesExportSpecificAreaScreen = (VideoPropertiesExportSpecificAreaScreen) LayoutInflater.from(this).inflate(R.layout.view_export_specific_video_properties, null);
        modifyZone.addView(videoPropertiesExportSpecificAreaScreen);
        // ===========================       VIDEO PROPERTIES ZONE       ====================================


        // ===========================       VIDEO PROPERTIES ZONE       ====================================

        videoPropertiesExportSpecificAreaScreen.onClose.add(() -> {
            settings.videoWidth = ParserHelper.TryParse(videoPropertiesExportSpecificAreaScreen.resolutionXField.getText().toString(), settings.videoWidth);
            settings.videoHeight = ParserHelper.TryParse(videoPropertiesExportSpecificAreaScreen.resolutionYField.getText().toString(), settings.videoHeight);
            settings.frameRate = ParserHelper.TryParse(videoPropertiesExportSpecificAreaScreen.frameRateText.getText().toString(), settings.frameRate);
            settings.crf = ParserHelper.TryParse(videoPropertiesExportSpecificAreaScreen.crfText.getText().toString(), settings.crf);
            settings.bitrate = ParserHelper.TryParse(videoPropertiesExportSpecificAreaScreen.bitrateText.getText().toString(), settings.bitrate);
            settings.clipCap = ParserHelper.TryParse(videoPropertiesExportSpecificAreaScreen.clipCapText.getText().toString(), settings.clipCap);
            settings.preset = videoPropertiesExportSpecificAreaScreen.presetSpinner.getSelectedItem().toString();
            settings.tune = videoPropertiesExportSpecificAreaScreen.tuneSpinner.getSelectedItem().toString();
            settings.isStretchToFull = videoPropertiesExportSpecificAreaScreen.stretchMediaToFullCheckbox.isChecked();
            settings.useHardwareAccel = videoPropertiesExportSpecificAreaScreen.hardwareAccelCheckbox.isChecked();

            settings.saveSettings(this, properties);
            refreshOutputSummary();


            // Recommended value not in range pop up [10, 30]
            if (settings.clipCap > 30 || settings.clipCap < 10) {
                new AlertDialog.Builder(this)
                        .setTitle(R.string.clip_cap_out_of_recommended_range)
                        .setMessage(R.string.clip_cap_out_of_recommended_range_2)
                        .setPositiveButton(R.string.yes, (dialog, which) -> {
                            dialog.dismiss();
                        })
                        .setNegativeButton(R.string.no, (dialog, which) -> {
                            // Set back to default (30)
                            settings.clipCap = 30;
                            settings.saveSettings(this, properties);
                            dialog.dismiss();
                        })
                        .show();
            }
        });
        videoPropertiesExportSpecificAreaScreen.onOpen.add(() -> {
            videoPropertiesExportSpecificAreaScreen.resolutionXField.setText(String.valueOf(settings.getVideoWidth()));
            videoPropertiesExportSpecificAreaScreen.resolutionYField.setText(String.valueOf(settings.getVideoHeight()));
            videoPropertiesExportSpecificAreaScreen.frameRateText.setText(String.valueOf(settings.getFrameRate()));
            videoPropertiesExportSpecificAreaScreen.crfText.setText(String.valueOf(settings.getCRF()));
            videoPropertiesExportSpecificAreaScreen.bitrateText.setText(String.valueOf(settings.getBitrate()));
            videoPropertiesExportSpecificAreaScreen.clipCapText.setText(String.valueOf(settings.getClipCap()));
            videoPropertiesExportSpecificAreaScreen.presetSpinner.setSelection(videoPropertiesExportSpecificAreaScreen.presetAdapter.getPosition(settings.getPreset()));
            videoPropertiesExportSpecificAreaScreen.tuneSpinner.setSelection(videoPropertiesExportSpecificAreaScreen.tuneAdapter.getPosition(settings.getTune()));
            videoPropertiesExportSpecificAreaScreen.stretchMediaToFullCheckbox.setChecked(settings.isStretchToFull());
            videoPropertiesExportSpecificAreaScreen.hardwareAccelCheckbox.setChecked(settings.isUseHardwareAccel());
            videoPropertiesExportSpecificAreaScreen.updateHardwareAccelState(settings.isUseHardwareAccel());

        });


        // ===========================       VIDEO PROPERTIES ZONE       ====================================


    }


    private void runLogUpdate() {
        isLogUpdateRunning = true;
        logUpdateHandler.post(logUpdateRunnable);
    }

    private void generateCommand() {
        FFmpegEdit.RenderSettings renderSettings = new FFmpegEdit.RenderSettings(settings, timeline, new EditingActivity.Clip[0], properties, 0, false, false, false);
        String cmd = FFmpegEdit.generateCmdFull(this, renderSettings);
        commandText.setText(cmd);
    }
    private void generateTemplateCommand() {
        FFmpegEdit.RenderSettings renderSettings = new FFmpegEdit.RenderSettings(settings, timeline, new EditingActivity.Clip[0], properties, 0, false, true, true);
        String cmd = FFmpegEdit.generateCmdFull(this, renderSettings);
        commandText.setText(cmd);
    }


    private void exportClip(boolean exportAsTemplate) {
        preRender3DScenesThenExport(() -> exportClipImpl(exportAsTemplate));
    }
    
    private void exportClipImpl(boolean exportAsTemplate) {

        deleteUnsavedExports();
        startExportRendering();
        // This engine always renders export.mp4; another format is made from it as the remaining tasks.
        final ExportFormat format = exportAsTemplate ? ExportFormat.MP4 : chosenFormat();

        logText.post(() -> logText.setTextIsSelectable(false));
        FFmpegKit.cancel();

        if (commandText.getText().toString().isEmpty())
            generateCommand();

        String cmd = commandText.getText().toString();


        AdsHandler.loadBothAds(this, this);

        List<File> videoFiles = new ArrayList<>();
        for (EditingActivity.Clip clip : timeline.getLockedForTemplateClip()) {
            videoFiles.add(new File(clip.getAbsolutePath(properties)));
        }

        List<File> previewFiles = Arrays.asList(new File(IOHelper.CombinePath(properties.getProjectPath(), "preview.png")),
                new File(IOHelper.CombinePath(properties.getProjectPath(), "preview.mp4")));



        // Detect when the child layout changes size
        logScroll.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (bottom - top != oldBottom - oldTop) {
                // Size changed — force ScrollView to re-measure and update

                if (scrollLockCheckbox.isChecked())
                    logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
            }
        });


        String[] cmdAfterSplit = cmd.split(Constants.DEFAULT_MULTI_FFMPEG_COMMAND_REGEX);
        for (int i = 0; i < cmdAfterSplit.length; i++) {
            String cmdEach = cmdAfterSplit[i];
            FFmpegEdit.runAnyCommand(this, cmdEach, "Exporting Video (FFmpeg)", (i == cmdAfterSplit.length - 1 ? () -> {
                final Runnable done = () -> {
                    exportRendered(exportAsTemplate);
                    exportClipTo(exportAsTemplate, cmd, timeline.getAllReplacementClipCount(), videoFiles, previewFiles);
                };
                if (format == ExportFormat.MP4) {
                    done.run();
                    return;
                }
                final String mp4 = ExportFormat.MP4.fileIn(properties.getProjectPath()).getPath();
                final String out = format.fileIn(properties.getProjectPath()).getPath();
                if (format.isGif()) {
                    queueGif(mp4, out, () -> {
                        IOHelper.deleteFile(mp4);
                        done.run();
                    });
                    return;
                }
                FFmpegEdit.runAnyCommand(this, format.remuxCommand(mp4, out, settings.getFrameRate()), "Finalizing Export (" + format.ext.toUpperCase(java.util.Locale.ROOT) + ")",
                        () -> {
                            IOHelper.deleteFile(mp4);
                            done.run();
                        },
                        () -> {
                            IOHelper.deleteFile(mp4);
                            IOHelper.deleteFile(out);
                            finishExportRendering();
                        },
                        ffmpegLogCallback(), ffmpegStatsCallback());
            } : () -> {
                    }), this::finishExportRendering
                    , new RunnableImpl() {
                        @Override
                        public <T> void runWithParam(T param) {
                            Log log = (Log) param;
                            if (logCheckbox.isChecked()) {
                                logText.post(() -> {
                                    String logStr = logText.getText() + "\n" + log.getMessage();
                                    if (logStr.length() > Constants.DEFAULT_LOGGING_LIMIT_CHARACTERS && truncateCheckbox.isChecked())
                                        logStr = logStr.substring(logStr.length() - Constants.DEFAULT_LOGGING_LIMIT_CHARACTERS);
                                    logText.setText(logStr);
                                    // Already handled above.
                                    if (scrollLockCheckbox.isChecked())
                                        logScroll.fullScroll(View.FOCUS_DOWN);
                                });
                            }
                        }
                    }, new RunnableImpl() {
                        @Override
                        public <T> void runWithParam(T param) {
                            //MediaInformationSession session = FFprobeKit.getMediaInformation(properties.getProjectPath());
                            //double duration = Double.parseDouble(session.getMediaInformation().getDuration());
                            double duration = properties.getProjectDuration();

                            Statistics statistics = (Statistics) param;
                            {
                                if (statistics.getTime() > 0) {
                                    float progress = (float) ((statistics.getTime() * 100) / (float) duration);
                                    statusBar.setMax(100);
                                    statusBar.setProgress((int)progress);

                                    int totalFrames = (int) (duration / 1000.0 * settings.getFrameRate());
                                    float fps = statistics.getVideoFps();
                                    String fpsStr = String.format(java.util.Locale.US, "%.2f", fps);
                                    final String percentStr = String.format(java.util.Locale.US, "%.1f", progress);
                                    statusText.setText(
                                            new StringBuilder()
                                                    .append(I18n.loose(FFmpegEdit.queue.currentRenderQueue.taskName))
                                                    .append("...")
                                                    .append(" (")
                                                    .append(statistics.getVideoFrameNumber())
                                                    .append("/")
                                                    .append(totalFrames)
                                                    .append(" ").append(I18n.t("frames")).append(" - ")
                                                    .append(fpsStr)
                                                    .append(" ").append(I18n.t("frames per second")).append(")")
                                                    .append(" (")
                                                    .append(percentStr)
                                                    .append("%)")

                                                    .toString());

                                }
                            }
                        }
                    });
        }


        if (!isLogUpdateRunning)
            runLogUpdate();
    }


    // Kept so leaving the screen can stop a running GPU export (the FFmpeg queue's
    // cancelAllTask() only knows about FFmpeg sessions).
    private volatile OpenGLEditNative activeOpenGlExport;
    // Set when the screen is left: a reverse running for the export stops at its next check.
    private volatile boolean reverseCancelled;

    /**
     * Routes export to whichever engine is selected. What the OpenGL renderer
     * can't reproduce yet is defined in ONE place - OpenGLEdit's capability
     * flags / getUnsupportedFeatures() - so when a feature (e.g. transitions)
     * is implemented there, this screen stops warning about it with no change
     * here. If something is unsupported the user chooses: FFmpeg (everything
     * works), OpenGL anyway (unsupported parts are skipped), or cancel.
     */
    private void exportClipViaChosenEngine(boolean exportAsTemplate) {
        // A template's preview is always an .mp4, whatever the project exports to.
        if (!exportAsTemplate && chosenFormat().isAudioOnly()) {
            exportSoundOnly(chosenFormat());
            return;
        }
        if (!settings.isOpenGlRenderEngine()) {
            // FFmpeg plays every feature except a few animation channels (scale / rotation / temperature
            // animations, or animations that aren't installed) - tell the user before they wait for an export.
            List<String> animationGaps = FFmpegEdit.getUnsupportedAnimationFeatures(this, timeline);
            if (animationGaps.isEmpty()) {
                exportClip(exportAsTemplate);
                return;
            }
            StringBuilder gapMessage = new StringBuilder(I18n.t("FFmpeg export can't reproduce these:") + "\n");
            for (String gap : animationGaps) gapMessage.append("\n  \u2022 ").append(I18n.loose(gap));
            gapMessage.append("\n\n" + I18n.t("Switch the render engine to OpenGL to get them, or continue and they will be left out of this export."));
            new AlertDialog.Builder(this)
                    .setTitle(R.string.some_effects_are_not_available)
                    .setMessage(gapMessage.toString())
                    .setPositiveButton(R.string.continue_with_ffmpeg, (dialog, which) -> exportClip(exportAsTemplate))
                    .setNegativeButton(R.string.cancel, (dialog, which) -> dialog.dismiss())
                    .show();
            return;
        }

        List<String> unsupported = OpenGLEdit.getUnsupportedFeatures(timeline);
        if (unsupported.isEmpty()) {
            preRender3DScenesThenExport(() -> exportClipOpenGLImpl(exportAsTemplate));
            return;
        }

        StringBuilder message = new StringBuilder(I18n.t("OpenGL export can't reproduce these yet:") + "\n");
        for (String feature : unsupported) message.append("\n  \u2022 ").append(I18n.loose(feature));
        message.append("\n\n").append(I18n.t("Use FFmpeg to get them all, or continue with OpenGL and they will be left out of this export."));

        new AlertDialog.Builder(this)
                .setTitle(R.string.opengl_export_not_complete_yet)
                .setMessage(message.toString())
                .setPositiveButton(R.string.use_ffmpeg, (dialog, which) -> exportClip(exportAsTemplate))
                .setNeutralButton(R.string.use_opengl_anyway, (dialog, which) ->
                        preRender3DScenesThenExport(() -> exportClipOpenGLImpl(exportAsTemplate)))
                .setNegativeButton(R.string.cancel, (dialog, which) -> dialog.dismiss())
                .show();
    }

    /**
     * Estimates a MediaCodec target bitrate from resolution/frame rate. NOTE:
     * settings.getCRF() (constant-quality) is what the FFmpeg path uses, but
     * MediaCodec's hardware encoder is rate-based, not CRF-based - CRF doesn't
     * translate here. This is a standard-quality rule-of-thumb (~0.1 bits/pixel),
     * not derived from the user's CRF setting. Revisit if output quality/size
     * doesn't match user expectations relative to their FFmpeg exports.
     */
    private int estimateOpenGlBitrate(int width, int height, int frameRate) {
        return ExportEstimate.openGlBitrate(width, height, frameRate);   // one place for the rule: the summary uses it too
    }

    /**
     * The Output summary (resolution, frame rate, bitrate or quality, duration, format) and the estimated size of the file,
     * like the iOS and Desktop export screens. Called when the screen opens, when the video settings close and when the
     * render engine changes, since the engines choose their bitrate differently (see {@link ExportEstimate}).
     */
    private void refreshOutputSummary() {
        if (outputEstimate == null || settings == null) return;
        double seconds = timeline != null ? timeline.duration : 0;
        if (seconds <= 0 && properties != null) seconds = properties.getProjectDuration() / 1000.0;   // ProjectData keeps milliseconds

        final boolean openGl = settings.isOpenGlRenderEngine();
        final boolean hardware = settings.isUseHardwareAccel();
        ExportEstimate estimate = ExportEstimate.of(settings.getVideoWidth(), settings.getVideoHeight(), settings.getFrameRate(),
                settings.getCRF(), settings.getBitrate(), openGl, hardware, seconds);

        outputResolution.setText(settings.getVideoWidth() + " \u00D7 " + settings.getVideoHeight());
        outputFrameRate.setText(getString(R.string.export_summary_fps, settings.getFrameRate()));
        if (estimate.basis == ExportEstimate.Basis.CRF) {
            outputQualityLabel.setText(R.string.export_summary_quality_crf);
            outputQuality.setText(String.valueOf(settings.getCRF()));
        } else {
            outputQualityLabel.setText(estimate.basis == ExportEstimate.Basis.OPENGL_BITRATE
                    ? R.string.export_summary_bitrate_gpu : R.string.export_summary_bitrate_hw);
            outputQuality.setText(ExportEstimate.formatMbps(estimate.videoBitsPerSecond));
        }
        outputDuration.setText(ExportEstimate.formatDuration(seconds));
        final boolean asTemplate = exportAsTemplateCheckbox.isChecked();
        final ExportFormat format = asTemplate ? ExportFormat.MP4 : chosenFormat();
        outputFormat.setText(format.label);
        findViewById(R.id.outputFormatRow).setEnabled(!asTemplate && !rendering);
        findViewById(R.id.outputGifSizeRow).setEnabled(!rendering);
        outputFormat.setAlpha(asTemplate ? 0.5f : 1f);
        ((TextView) findViewById(R.id.outputGifSize)).setText(gifSizeName(gifSize()));
        outputEstimate.setText("\u2248 " + ExportEstimate.formatBytes(format.estimateBytes(estimate.bytes, seconds, gifSize(),
                settings.getVideoWidth(), settings.getVideoHeight(), settings.getFrameRate())));
        int note = asTemplate ? R.string.export_as_template_hint : format.isGif() ? R.string.export_gif_note : format.isAudioOnly() ? R.string.export_sound_only_note
                : estimate.isRough() ? R.string.export_summary_rough_note : 0;
        if (note != 0) outputEstimateNote.setText(note);
        outputEstimateNote.setVisibility(note != 0 ? View.VISIBLE : View.GONE);

        // Only the rows that mean something for the chosen format.
        for (TextView value : new TextView[]{outputResolution, outputFrameRate, outputQuality})
            ((View) value.getParent()).setVisibility(format.isVideo() ? View.VISIBLE : View.GONE);
        findViewById(R.id.outputGifSizeRow).setVisibility(format.isGif() ? View.VISIBLE : View.GONE);
        for (int i = 0; i < renderEngineRadioGroup.getChildCount(); i++) renderEngineRadioGroup.getChildAt(i).setEnabled(!format.isAudioOnly());
    }

    /** Mirrors FFmpegEdit's own rule for which clips contribute audio. */
    private boolean timelineHasAudio() {
        if (timeline == null || timeline.tracks == null) return false;
        for (EditingActivity.Track track : timeline.tracks) {
            if (track == null || track.clips == null || track.muted) continue;     // a muted track adds no sound
            for (EditingActivity.Clip clip : track.clips) {
                if (clip == null) continue;
                if (clip.type == EditingActivity.ClipType.AUDIO) return true;
                if (clip.type == EditingActivity.ClipType.VIDEO && clip.isClipHasAudio() && !clip.isMute()) return true;
            }
        }
        return false;
    }

    // ---- On-screen log/progress (same views the FFmpeg callbacks drive) ----------

    private void appendToLogWindow(String message) {
        if (!logCheckbox.isChecked()) return;
        logText.post(() -> {
            String logStr = logText.getText() + "\n" + message;
            if (logStr.length() > Constants.DEFAULT_LOGGING_LIMIT_CHARACTERS && truncateCheckbox.isChecked())
                logStr = logStr.substring(logStr.length() - Constants.DEFAULT_LOGGING_LIMIT_CHARACTERS);
            logText.setText(logStr);
            if (scrollLockCheckbox.isChecked())
                logScroll.fullScroll(View.FOCUS_DOWN);
        });
    }

    private void setTaskProgress(int percent) {
        statusBar.post(() -> {
            statusBar.setMax(100);
            statusBar.setProgress(percent);
        });
    }

    private RunnableImpl ffmpegLogCallback() {
        return new RunnableImpl() {
            @Override
            public <T> void runWithParam(T param) {
                appendToLogWindow(((Log) param).getMessage());
            }
        };
    }

    private RunnableImpl ffmpegStatsCallback() {
        return new RunnableImpl() {
            @Override
            public <T> void runWithParam(T param) {
                double duration = properties.getProjectDuration();
                Statistics statistics = (Statistics) param;
                if (statistics.getTime() > 0 && (int) duration > 0) {
                    setTaskProgress((int) ((statistics.getTime() * 100) / (int) duration));
                }
            }
        };
    }

    /**
     * OpenGL export as three queued tasks, so the log window's "Running tasks
     * (i/n)" works exactly like the FFmpeg path:
     *   1. Compositing Video (OpenGL)  - GPU, video-only mp4
     *   2. Mixing Audio                - FFmpeg, audio-only (skipped if no audio)
     *   3. Finalizing Export           - FFmpeg, -c copy mux of the two
     * Audio stays on FFmpeg on purpose (see PLAN.md).
     */
    private void exportClipOpenGLImpl(boolean exportAsTemplate) {
        deleteUnsavedExports();
        startExportRendering();

        logText.post(() -> logText.setTextIsSelectable(false));
        AdsHandler.loadBothAds(this, this);

        // Same auto-scroll behaviour as the FFmpeg path.
        logScroll.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (bottom - top != oldBottom - oldTop) {
                if (scrollLockCheckbox.isChecked())
                    logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
            }
        });

        String projectPath = properties.getProjectPath();
        String videoOnlyPath = IOHelper.CombinePath(projectPath, "opengl_video_only_tmp.mp4");
        String audioOnlyPath = IOHelper.CombinePath(projectPath, "opengl_audio_only_tmp.wav");
        final ExportFormat format = exportAsTemplate ? ExportFormat.MP4 : chosenFormat();
        String finalOutputPath = format.fileIn(projectPath).getPath();

        int width = settings.getVideoWidth();
        int height = settings.getVideoHeight();
        int frameRate = settings.getFrameRate();
        int bitrate = estimateOpenGlBitrate(width, height, frameRate);

        // Exactly what the FFmpeg path hands to exportClipTo - "export as template"
        // needs the locked clips' files to bundle with the template.
        List<File> videoFiles = new ArrayList<>();
        for (EditingActivity.Clip clip : timeline.getLockedForTemplateClip()) {
            videoFiles.add(new File(clip.getAbsolutePath(properties)));
        }
        List<File> previewFiles = Arrays.asList(new File(IOHelper.CombinePath(projectPath, "preview.png")),
                new File(IOHelper.CombinePath(projectPath, "preview.mp4")));
        Runnable onExportDone = () -> runOnUiThread(() -> {
            exportRendered(exportAsTemplate);
            exportClipTo(exportAsTemplate, "", timeline.getAllReplacementClipCount(), videoFiles, previewFiles);
        });

        boolean hasAudio = format.hasSound() && timelineHasAudio();
        // The rendered picture is the finished file only for a silent .mp4; everything else has at least one more task.
        final boolean lastTask = !hasAudio && format == ExportFormat.MP4;

        // Reversed clips: MediaCodec can't decode backward, so a reversed clip plays a reversed COPY of its whole source file
        // (ReverseMap / ReverseProcessor, the same copy the editor's preview plays: <clipName>.reversed.mp4 in Clips). It is
        // made when the user switches Reverse on, so here it normally exists and is just reused; one that is missing (or was cut
        // short) is made now, once per source file. The GL export then reads the copy through the same override map as the
        // compat files below, and maps the clip's time onto it (OpenGLEditNative). Video only - the sound of a reversed clip is
        // still reversed inside FFmpegEdit's own areverse in the audio-only pass below, against the ORIGINAL file.
        List<EditingActivity.Clip> reversedClips = new ArrayList<>();
        if (timeline != null && timeline.tracks != null) {
            for (EditingActivity.Track track : timeline.tracks) {
                if (track == null || track.clips == null) continue;
                for (EditingActivity.Clip clip : track.clips) {
                    if (clip != null && clip.type == EditingActivity.ClipType.VIDEO && clip.isReverse()) {
                        reversedClips.add(clip);
                    }
                }
            }
        }
        // synchronizedMap: written on the reverse task's thread (before the GL task starts), read later on the GL
        // export thread. IdentityHashMap because Clip doesn't override equals().
        java.util.Map<EditingActivity.Clip, String> reversedClipPaths =
                java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>());

        // FfmpegRenderQueue isn't thread-safe: a GPU / reverse task starts running the moment it is enqueued, so it waits
        // here until the UI thread has queued the rest.
        java.util.concurrent.CountDownLatch tasksQueued = new java.util.concurrent.CountDownLatch(1);

        if (!reversedClips.isEmpty()) {
            final java.util.Map<String, List<EditingActivity.Clip>> reversedBySource = new java.util.LinkedHashMap<>();
            for (EditingActivity.Clip clip : reversedClips) {
                List<EditingActivity.Clip> group = reversedBySource.get(clip.getClipName());
                if (group == null) {
                    group = new ArrayList<>();
                    reversedBySource.put(clip.getClipName(), group);
                }
                group.add(clip);
            }
            final File reverseClipsDir = new File(projectPath, Constants.DEFAULT_CLIP_DIRECTORY);

            FFmpegEdit.queue.enqueue(new FFmpegEdit.FfmpegRenderQueue.FfmpegRenderQueueInfo("Reversing Clips", () ->
                    new Thread(() -> {
                        boolean ok = true;
                        try {
                            tasksQueued.await();
                            int index = 0;
                            for (java.util.Map.Entry<String, List<EditingActivity.Clip>> entry : reversedBySource.entrySet()) {
                                if (reverseCancelled) throw new ReverseProcessor.Cancelled();
                                final int shown = ++index;
                                final int total = reversedBySource.size();
                                final String name = entry.getKey();
                                final File copy = new File(reverseClipsDir, ReverseMap.cacheName(name));
                                // a converted (compat) file when the original isn't decodable, else the original
                                String source = com.vanvatcorporation.doubleclips.utils.MediaCompat.resolveSource(
                                        projectPath, name, entry.getValue().get(0).getAbsolutePath(properties));
                                appendToLogWindow("Reversing " + name + " (" + shown + "/" + total + ")");
                                // build() reuses a copy that is already there and complete, so this is instant for a clip
                                // that was reversed in the editor
                                ReverseProcessor.build(source, copy, p -> {
                                    setTaskProgress((int) (p * 100));
                                    final String percent = String.format(java.util.Locale.US, "%.1f", p * 100);
                                    statusText.post(() -> statusText.setText(I18n.f("Reversing Clip (%d/%d)... (%s%%)", shown, total, percent)));
                                }, () -> reverseCancelled);
                                for (EditingActivity.Clip clip : entry.getValue()) reversedClipPaths.put(clip, copy.getPath());
                            }
                        } catch (ReverseProcessor.Cancelled cancelled) {
                            ok = false;
                        } catch (Exception | OutOfMemoryError e) {
                            LoggingManager.LogToPersistentDataPath(this, "Reverse failed: " + LoggingManager.getStackTraceFromException(e instanceof Exception ? (Exception) e : new RuntimeException(e)));
                            appendToLogWindow("Could not reverse a clip: " + e.getMessage());
                            ok = false;
                        }
                        if (!ok) {
                            // Stop the chain: OpenGL would otherwise play the original (forward) file for this clip with no warning.
                            FFmpegEdit.queue.cancelAllTask();
                            finishExportRendering();
                        } else {
                            FFmpegEdit.queue.taskCompleted();
                        }
                    }).start()));
        }

        // Compatibility pre-pass: OpenGL decodes through MediaCodec, which can't read every codec
        // (ProRes, for one). Such a clip is converted once to a hardware-decodable H.264 file
        // (kept in PreviewClips, so later exports reuse it) and OpenGL is pointed at that file via
        // the same override map as the reversed clips. Reversed clips are skipped: their FFmpeg
        // pass above already reads any format. See MediaCompat.
        java.util.Map<String, List<EditingActivity.Clip>> compatPending = new java.util.LinkedHashMap<>();
        if (timeline != null && timeline.tracks != null) {
            for (EditingActivity.Track track : timeline.tracks) {
                if (track == null || track.clips == null) continue;
                for (EditingActivity.Clip clip : track.clips) {
                    if (clip == null || clip.type != EditingActivity.ClipType.VIDEO || clip.isReverse()) continue;
                    String compat = com.vanvatcorporation.doubleclips.utils.MediaCompat.compatPath(projectPath, clip.getClipName());
                    if (new File(compat).isFile()) {
                        reversedClipPaths.put(clip, compat);
                        continue;
                    }
                    if (com.vanvatcorporation.doubleclips.utils.MediaCompat.isVideoDecodable(clip.getAbsolutePath(properties))) continue;
                    List<EditingActivity.Clip> users = compatPending.get(compat);
                    if (users == null) {
                        users = new ArrayList<>();
                        compatPending.put(compat, users);
                    }
                    users.add(clip);
                }
            }
        }
        int compatIndex = 0;
        for (java.util.Map.Entry<String, List<EditingActivity.Clip>> entry : compatPending.entrySet()) {
            final String compatPath = entry.getKey();
            final List<EditingActivity.Clip> users = entry.getValue();
            final int shownIndex = ++compatIndex;
            File compatDir = new File(compatPath).getParentFile();
            if (compatDir != null) compatDir.mkdirs();

            String compatCmd = com.vanvatcorporation.doubleclips.utils.MediaCompat.buildCompatCommand(users.get(0).getAbsolutePath(properties),
                    com.vanvatcorporation.doubleclips.utils.MediaCompat.tempPath(compatPath));

            FFmpegEdit.runAnyCommand(this, compatCmd,
                    "Converting Clip for Compatibility (" + shownIndex + "/" + compatPending.size() + ")",
                    () -> {
                        if (com.vanvatcorporation.doubleclips.utils.MediaCompat.commit(compatPath)) {
                            for (EditingActivity.Clip user : users) reversedClipPaths.put(user, compatPath);
                        } else {
                            FFmpegEdit.queue.cancelAllTask();
                            finishExportRendering();
                        }
                    },
                    () -> {
                        com.vanvatcorporation.doubleclips.utils.MediaCompat.discard(compatPath);
                        // Stop the chain: OpenGL would otherwise open the undecodable original
                        // and silently render black for this clip.
                        FFmpegEdit.queue.cancelAllTask();
                        finishExportRendering();
                    },
                    ffmpegLogCallback(), ffmpegStatsCallback());
        }

        // Commands are built up front so all tasks are queued before anything runs
        // and the window can show "(1/3)" from the start.
        // The sound is mixed natively (AudioMixdown, the same maths as the preview); FFmpeg only decodes each source once and
        // encodes the finished mix to AAC while muxing.
        String muxCmd = format.isGif() ? null : format.muxCommand(videoOnlyPath, hasAudio ? audioOnlyPath : null, finalOutputPath, frameRate);

        FFmpegEdit.queue.enqueue(new FFmpegEdit.FfmpegRenderQueue.FfmpegRenderQueueInfo("Compositing Video (OpenGL)", () ->
                new Thread(() -> {
                    OpenGLEditNative gl = new OpenGLEditNative(this);
                    activeOpenGlExport = gl;
                    boolean ok = false;
                    try {
                        tasksQueued.await();
                        gl.start(OpenGLEditNative.timelineUsesMotion(timeline));   // optical flow / motion blur need OpenGL ES 3.0
                        gl.exportTimeline(timeline, new OpenGLEdit(), projectPath, width, height, bitrate, frameRate, videoOnlyPath,
                                reversedClipPaths, settings.isStretchToFull(),
                                new OpenGLEditNative.ExportListener() {
                                    // FPS tracking state for onProgress
                                    private final long[] lastProgressTimeMs = {System.currentTimeMillis()};
                                    private final int[] lastFrameIndex = {0};

                                    @Override
                                    public void onLog(String message) {
                                        appendToLogWindow(message);
                                    }

                                    @Override
                                    public void onProgress(int frameIndex, int totalFrames) {
                                        float percent = ((float) (frameIndex * 100L) / totalFrames);
                                        setTaskProgress(totalFrames > 0 ? (int) percent : 0);

                                        long now = System.currentTimeMillis();
                                        long elapsedMs = now - lastProgressTimeMs[0];
                                        float fps = 0f;
                                        if (elapsedMs > 0) {
                                            fps = (frameIndex - lastFrameIndex[0]) * 1000f / elapsedMs;
                                        }
                                        lastProgressTimeMs[0] = now;
                                        lastFrameIndex[0] = frameIndex;

                                        final String fpsStr = String.format(java.util.Locale.US, "%.2f", fps);
                                        final String percentStr = String.format(java.util.Locale.US, "%.1f", percent);
                                        statusText.post(() -> statusText.setText(
                                                new StringBuilder()
                                                        .append(I18n.loose(FFmpegEdit.queue.currentRenderQueue.taskName))
                                                        .append("...")
                                                        .append(" (")
                                                        .append(frameIndex)
                                                        .append("/")
                                                        .append(totalFrames)
                                                        .append(" ").append(I18n.t("frames")).append(" - ")
                                                        .append(fpsStr)
                                                        .append(" ").append(I18n.t("frames per second")).append(")")
                                                        .append(" (")
                                                        .append(percentStr)
                                                        .append("%)")


                                                        .toString())
                                        );
                                    }
                                });
                        ok = !gl.isCancelled();
                    } catch (Exception e) {
                        LoggingManager.LogToPersistentDataPath(this, "OpenGL export failed: " + LoggingManager.getStackTraceFromException(e));
                        appendToLogWindow("OpenGL export failed: " + e.getMessage());
                    } finally {
                        try {
                            gl.shutdown();
                        } catch (Exception ignored) {
                        }
                        activeOpenGlExport = null;
                    }

                    if (!ok) {
                        FFmpegEdit.queue.cancelAllTask();
                        finishExportRendering();
                    } else if (lastTask) {
                        new File(videoOnlyPath).renameTo(new File(finalOutputPath));
                        for (String overridePath : reversedClipPaths.values()) if (!ReverseMap.isCacheName(new File(overridePath).getName())) IOHelper.deleteFile(overridePath); // the reversed copies are the project's cache: kept
                        FFmpegEdit.queue.taskCompleted(); // queue is empty: resets itself
                        onExportDone.run();
                    } else {
                        FFmpegEdit.queue.taskCompleted(); // -> audio, GIF or finalizing task
                    }
                }).start()));

        if (hasAudio) {
            queueAudioMix(new File(audioOnlyPath), tasksQueued, null);
        }

        final Runnable cleanUp = () -> {
            IOHelper.deleteFile(videoOnlyPath);
            if (hasAudio) IOHelper.deleteFile(audioOnlyPath);
            for (String overridePath : reversedClipPaths.values()) if (!ReverseMap.isCacheName(new File(overridePath).getName())) IOHelper.deleteFile(overridePath); // the reversed copies are the project's cache: kept
        };
        if (format.isGif()) {
            queueGif(videoOnlyPath, finalOutputPath, () -> {
                cleanUp.run();
                onExportDone.run();
            });
        } else if (!lastTask) {
            FFmpegEdit.runAnyCommand(this, muxCmd, "Finalizing Export (OpenGL)",
                    () -> {
                        cleanUp.run();
                        onExportDone.run();
                    },
                    () -> {
                        IOHelper.deleteFile(finalOutputPath);
                        finishExportRendering();
                    },
                    ffmpegLogCallback(), ffmpegStatsCallback());
        }

        tasksQueued.countDown();

        // This poller drives "Running tasks (i/n)" - the FFmpeg path starts it
        // too; without it the window never updates for an OpenGL export.
        if (!isLogUpdateRunning)
            runLogUpdate();
    }


    private void preRender3DScenesThenExport(Runnable onComplete) {
        startExportRendering();
        List<EditingActivity.Clip> scenes = new ArrayList<>();
        
        if (timeline == null) {
            onComplete.run();
            return;
        }

        // Gather all 3D scenes
        for (EditingActivity.Track track : timeline.tracks) {
            if (track == null || track.clips == null) continue;
            for (EditingActivity.Clip clip : track.clips) {
                if (clip.type == EditingActivity.ClipType.SCENE_3D) {
                    scenes.add(clip);
                }
            }
        }

        processNext3DScene(scenes, 0, onComplete);
    }

    private void processNext3DScene(List<EditingActivity.Clip> scenes, int index, Runnable onComplete) {
        if (index >= scenes.size()) {
            onComplete.run();
            return;
        }
        EditingActivity.Clip sceneClip = scenes.get(index);
        EditingActivity.Clip textureClip = null;
        if (sceneClip.textureClipName != null && !sceneClip.textureClipName.isEmpty()) {
            // Find texture clip anywhere
            for (EditingActivity.Track track : timeline.tracks) {
                if(track == null || track.clips == null) continue;
                for (EditingActivity.Clip clip : track.clips) {
                    if (clip.getClipName().equals(sceneClip.textureClipName)) {
                        textureClip = clip;
                        break;
                    }
                }
            }
        }
        
        com.vanvatcorporation.doubleclips.utils.Scene3dExportGenerator.generatePreRenderedScene(
            this, modifyZone, sceneClip, textureClip, properties, settings.getFrameRate(), 
            settings.getVideoWidth(), settings.getVideoHeight(), 
            new com.vanvatcorporation.doubleclips.utils.Scene3dExportGenerator.Callback() {
                long lastLogTime = System.currentTimeMillis();
                @Override
                public void onProgress(int current, int total) {
                    if (System.currentTimeMillis() - lastLogTime > 1000) {
                        runOnUiThread(() -> {
                            String msg = I18n.f("Rendering 3D Scene '%s': %d/%d frames", sceneClip.getClipName(), current, total);
                            if (logCheckbox.isChecked()) {
                                logText.append("\n" + msg);
                                if (scrollLockCheckbox.isChecked()) logScroll.fullScroll(View.FOCUS_DOWN);
                            } else {
                                statusText.setText(msg);
                            }
                        });
                        lastLogTime = System.currentTimeMillis();
                    }
                }
                @Override
                public void onSuccess(String imageSequencePathDir) {
                    runOnUiThread(() -> {
                        if (logCheckbox.isChecked()) {
                            logText.append("\n3D Scene '" + sceneClip.getClipName() + "' pre-rendered successfully.");
                            if (scrollLockCheckbox.isChecked()) logScroll.fullScroll(View.FOCUS_DOWN);
                        }
                    });
                    processNext3DScene(scenes, index + 1, onComplete);
                }
                @Override
                public void onFailure(Exception e) {
                    runOnUiThread(() -> {
                        LoggingManager.LogExceptionToNoteOverlay(ExportActivity.this, e);
                        finishExportRendering();
                    });
                }
        });
    }

    /**
     * A fresh export finished rendering (not the "you have an unexported video" resume): a notification if the app is in the
     * background, no reminder for this project until it changes again, and - the first time - the notification permission.
     */
    private void exportRendered(boolean exportAsTemplate) {
        AppNotifications.exportFinished(this, properties.getProjectPath(), properties.getProjectTitle(), exportAsTemplate);
        runOnUiThread(() -> AppNotifications.askPermissionOnce(this));
    }

    //TODO: Delete the exported clip inside project path. Detect in the beginning the export.mp4 if its exist then do the same with this method to extract it out.
    private void exportClipTo(boolean exportAsTemplate, String ffmpegCommand, int totalClip, List<File> videoFiles, List<File> previewFiles) {
        FFmpegEdit.queue.cancelAllTask();

        logText.post(() -> logText.setTextIsSelectable(true));


        IOHelper.deleteFilesInDir(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_CLIP_TEMP_DIRECTORY));
        // Request permission to create a file
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        ExportFormat waiting = ExportFormat.waitingIn(properties.getProjectPath());
        ExportFormat format = waiting == null ? ExportFormat.MP4 : waiting;
        intent.setType(format.mime);
        intent.putExtra(Intent.EXTRA_TITLE, "export." + format.ext);

        if(!exportAsTemplate)
            filePickerLauncher.launch(Intent.createChooser(intent, I18n.t("Select Export")));
        else {
            // A template is the timeline plus its resources (iOS's format): package it first, so a project that can't be a
            // template (nothing for a user to replace) is refused before anything else happens.
            TemplatePackager.Draft draft;
            try {
                String timelineJson = IOHelper.readFromFile(this, IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_TIMELINE_FILENAME));
                draft = TemplatePackager.make(properties.getProjectPath(), timelineJson,
                        settings.getVideoWidth(), settings.getVideoHeight(), settings.getFrameRate(), settings.isStretchToFull());
            } catch (TemplatePackager.PackageException e) {
                LoggingManager.LogToToast(this, e.getMessage());
                finishExportRendering();
                return;
            }
            String timelineFilePath = IOHelper.CombinePath(properties.getProjectPath(), "template_timeline.json");
            IOHelper.writeToFile(this, timelineFilePath, draft.timelineJson); // too big for an Intent: the post screen reads it from here

            new File(IOHelper.CombinePath(properties.getProjectPath(), Constants.DEFAULT_EXPORT_CLIP_FILENAME))
                    .renameTo(new File(IOHelper.CombinePath(properties.getProjectPath(), "preview.mp4")));

            FFmpegEdit.RenderSettings renderSettings = new FFmpegEdit.RenderSettings(settings, timeline, new EditingActivity.Clip[0], properties, 0, false, true, false);
            ffmpegCommand = FFmpegEdit.generateCmdFull(this, renderSettings);

            ArrayList<String> strVideoFiles = new ArrayList<>();
            ArrayList<String> strVideoNames = new ArrayList<>();
            for (TemplatePackager.PostFile post : draft.contentFiles) {
                strVideoFiles.add(post.file.getAbsolutePath());
                strVideoNames.add(post.name);
            }

            ArrayList<String> strPreviewFiles = new ArrayList<>();
            for (File file : previewFiles) strPreviewFiles.add(file.getAbsolutePath());

            ArrayList<String> strSlotMedia = new ArrayList<>();
            for (File file : draft.slotMedia) strSlotMedia.add(file.getAbsolutePath());

            Intent templateIntent = new Intent(this, PostTemplateActivity.class);
            templateIntent.putExtra("ffmpegCommand", ffmpegCommand);
            templateIntent.putExtra("totalClip", draft.replaceableCount);
            templateIntent.putExtra("templateTimelinePath", timelineFilePath);
            templateIntent.putStringArrayListExtra("videoFileNames", strVideoNames);
            templateIntent.putStringArrayListExtra("slotMedia", strSlotMedia);          // thumbnails of Custom group
            templateIntent.putStringArrayListExtra("templateWarnings", new ArrayList<>(draft.warnings));
            templateIntent.putStringArrayListExtra("videoFilePaths", strVideoFiles);
            templateIntent.putStringArrayListExtra("previewFilePaths", strPreviewFiles);
            templateIntent.putExtra("defaultTitle", properties.getProjectTitle());
            templateIntent.putExtra("projectPath", properties.getProjectPath());       // for "Edit with my resources"

            startActivity(templateIntent);
        }



        finishExportRendering();
    }
    /** An export is running: its format and size can't be changed under it. UI thread. */
    private boolean rendering;

    void startExportRendering()
    {
        runOnUiThread(() -> {
            rendering = true;
            refreshOutputSummary();
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

            logText.setTextIsSelectable(false);

            exportButton.setEnabled(false);
            exportAsTemplateCheckbox.setEnabled(false);

        });
    }
    void finishExportRendering()
    {
        runOnUiThread(() -> {
            // After rendering, set back to default
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

            logText.setTextIsSelectable(true);

            exportButton.setEnabled(true);
            exportAsTemplateCheckbox.setEnabled(true);
            rendering = false;
            refreshOutputSummary();
        });
    }





    @Override
    public void finish() {
        super.finish();
        cancelOpenGlExport();
        FFmpegEdit.queue.cancelAllTask();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cancelOpenGlExport();
        FFmpegEdit.queue.cancelAllTask();
    }

    private void cancelOpenGlExport() {
        reverseCancelled = true;
        OpenGLEditNative gl = activeOpenGlExport;
        if (gl != null) gl.cancel();
    }

    @Override
    protected void onResume() {
        super.onResume();
        AdsHandler.displayThanksForShowingAds(this);
        // A moment later: right after saving, this screen resumes only to open the player over itself.
        if (reviewWhenBack) logUpdateHandler.postDelayed(() -> {
            if (!reviewWhenBack || !hasWindowFocus()) return;
            reviewWhenBack = false;
            com.vanvatcorporation.doubleclips.helper.StoreReview.askOnce(this);
        }, 1200);
    }














    public interface UploadCallback {
        void onResult(boolean success, String result);
        void onProgress(int progress);
    }

    public static class CountingRequestBody extends RequestBody {
        protected RequestBody delegate;
        protected UploadCallback listener;
        protected CountingSink countingSink;

        public CountingRequestBody(RequestBody delegate, UploadCallback listener) {
            this.delegate = delegate;
            this.listener = listener;
        }

        @Override
        public MediaType contentType() {
            return delegate.contentType();
        }

        @Override
        public long contentLength() {
            try {
                return delegate.contentLength();
            } catch (IOException e) {
                return -1;
            }
        }

        @Override
        public void writeTo(BufferedSink sink) throws IOException {
            countingSink = new CountingSink(sink);
            BufferedSink bufferedSink = Okio.buffer(countingSink);
            delegate.writeTo(bufferedSink);
            bufferedSink.flush();
        }

        protected final class CountingSink extends ForwardingSink {
            private long bytesWritten = 0;
            private long contentLength = 0;

            public CountingSink(Sink delegate) {
                super(delegate);
            }

            @Override
            public void write(Buffer source, long byteCount) throws IOException {
                super.write(source, byteCount);
                bytesWritten += byteCount;
                if (listener != null) {
                    if (contentLength == 0) contentLength = contentLength();
                    if(contentLength > 0) {
                        int progress = (int) ((bytesWritten * 100) / contentLength);
                        listener.onProgress(progress);
                    }
                }
            }
        }
    }

    public static void uploadTemplateNecessityItems(Context context,
                                                    String serverUrl,
                                                    Map<String, String> fields,
                                                    List<File> videoFiles,
                                                    List<File> previewFiles,
                                                    UploadCallback callback) {
        List<TemplatePackager.PostFile> content = new ArrayList<>();
        if (videoFiles != null) for (File f : videoFiles) content.add(new TemplatePackager.PostFile(f, f.getName()));
        List<TemplatePackager.PostFile> previews = new ArrayList<>();
        if (previewFiles != null) for (File f : previewFiles) previews.add(new TemplatePackager.PostFile(f, f.getName()));
        uploadTemplatePackage(context, serverUrl, fields, content, previews, null, callback);
    }

    /**
     * Posts a template: the text fields, the resources ("videoFiles") and the previews, each file under its posted name and MIME type,
     * and (when not null) the author's project as a ZIP of its own ({@link com.vanvatcorporation.doubleclips.TemplateProjectZip}).
     */
    public static void uploadTemplatePackage(Context context,
                                             String serverUrl,
                                             Map<String, String> fields,
                                             List<TemplatePackager.PostFile> contentFiles,
                                             List<TemplatePackager.PostFile> previewFiles,
                                             File projectZip,
                                             UploadCallback callback) {
        OkHttpClient client = new OkHttpClient();
        try {
            // Build multipart body
            MultipartBody.Builder multipartBuilder = new MultipartBody.Builder()
                    .setType(MultipartBody.FORM);

            // Add text fields
            for (Map.Entry<String, String> entry : fields.entrySet()) {
                multipartBuilder.addFormDataPart(entry.getKey(), entry.getValue());
            }

            // Add video files
            if (contentFiles != null) {
                for (TemplatePackager.PostFile post : contentFiles) {
                    RequestBody fileBody = RequestBody.create(post.file, MediaType.parse(post.mimeType()));
                    multipartBuilder.addFormDataPart("videoFiles", post.name, fileBody);
                }
            }

            // Add preview files
            if (previewFiles != null) {
                for (TemplatePackager.PostFile post : previewFiles) {
                    RequestBody fileBody = RequestBody.create(post.file, MediaType.parse(post.mimeType()));
                    multipartBuilder.addFormDataPart("previewFiles", post.name, fileBody);
                }
            }

            // The author's project, when viewers may edit it with its resources
            if (projectZip != null) {
                multipartBuilder.addFormDataPart(com.vanvatcorporation.doubleclips.TemplateProjectZip.PART_NAME,
                        com.vanvatcorporation.doubleclips.TemplateProjectZip.POSTED_NAME,
                        RequestBody.create(projectZip, MediaType.parse("application/zip")));
            }

            RequestBody requestBody = multipartBuilder.build();
            CountingRequestBody countingBody = new CountingRequestBody(requestBody, callback);

            // Build request
            Request.Builder builder = new Request.Builder().url(serverUrl).post(countingBody);
            // The account's login: the server's proof of who posts (iOS sends it too).
            String token = com.vanvatcorporation.doubleclips.dynamiclibs.auth.RetrofitClient.getInstance(context).getAuthToken();
            if (token != null && !token.isEmpty()) builder.header("Authorization", "Bearer " + token);
            Request request = builder.build();

            // Execute asynchronously
            client.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(Call call, IOException e) {
                    LoggingManager.LogExceptionToNoteOverlay(context, e);
                    if (callback != null) {
                        callback.onResult(false, e.getMessage());
                    }
                }

                @Override
                public void onResponse(Call call, Response response) throws IOException {
                    if (response.isSuccessful()) {
                        String responseBody = response.body().string();
                        LoggingManager.LogToToast(context, "Server returned OK status: " + responseBody);
                        System.err.println(responseBody);
                        if (callback != null) {
                            callback.onResult(true, responseBody);
                        }
                    } else {
                        LoggingManager.LogToToast(context, "Server returned non-OK status: " + response.code());
                        if (callback != null) {
                            callback.onResult(false, I18n.f("Server returned non-OK status: %s", response.code()));
                        }
                    }
                }
            });

        } catch (Exception e) {
            LoggingManager.LogExceptionToNoteOverlay(context, e);
            if (callback != null) {
                callback.onResult(false, e.getMessage());
            }
        }
    }
}
