package com.vanvatcorporation.doubleclips.voiceover;

import com.vanvatcorporation.doubleclips.VoiceCleanup;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;

import com.vanvatcorporation.doubleclips.PreviewMedia;
import com.vanvatcorporation.doubleclips.R;
import com.vanvatcorporation.doubleclips.constants.Constants;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Runs a voiceover take (Android port of the desktop VoiceoverController): opens the Voiceover panel, records from the
 * microphone while the timeline plays from the playhead, shows a temporary clip that grows with the take, and when the
 * recording ends turns it into a real audio clip - one undo step.
 * <p>
 * The recording is cleaned up AFTER it stops (echo reduction first, then "Enhance voice"), because the speaker signal the
 * echo canceller needs is exactly the timeline's own mix, which can be rendered for any time span ({@link VoiceoverReference}).
 * When the platform's own echo canceler attached to the recording, the app's canceller is skipped (never cancel twice).
 */
public final class VoiceoverController {

    /** What the editor offers the controller (implemented by EditingActivity). */
    public interface Host {
        Activity activity();
        /** The editor's content view: the panel is docked at its bottom. */
        ViewGroup panelHost();
        float playhead();
        /** The track the take goes on: an existing audio-only track that is free from {@code start} on, else a new one at the end. */
        int chooseTrack(float start);
        /** Starts the timeline clock from the playhead at normal speed forward; it keeps running past the end of the timeline. */
        void beginPlayback();
        void endPlayback();
        void setProjectMuted(boolean muted);
        void liveShow(int track, float start);
        void liveUpdate(double seconds, float[] peaks, int blocks);
        void liveHide();
        /** The speaker mix of [t0, t0 + seconds) as mono samples at {@code rate} (background thread). */
        float[] audioReference(double t0, double seconds, int rate);
        String projectPath();
        /** Adds an audio clip on {@code track} as ONE undo step, selects it, refreshes the timeline and saves the project (UI thread). */
        /** {@code cleanup}: the clip's voice clean-up ("echo" / "enhance" / null), its copy already written. */
        void addClip(String fileName, float start, float duration, int track, String cleanup);
        void showError(String message);
        /** Runs {@code granted} when RECORD_AUDIO is (or becomes) granted; shows the refusal itself when it is denied. */
        void ensureMicPermission(Runnable granted);
    }

    private static final long TICK_MS = 33;

    private final Host host;
    private final VoiceoverPanel panel;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private VoiceRecorder recorder;
    private boolean closing;

    // the current take
    private float startTime;
    private int track;
    private boolean echo, enhance, muted;
    private volatile double lastRms;
    private float[] livePeaks = new float[0];
    private int liveBlocks;
    private final float[][] peakBuf = new float[1][];
    private int frameCounter;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (recorder == null) return;
            tick();
            if (recorder != null) ui.postDelayed(this, TICK_MS);
        }
    };

    public VoiceoverController(Host host) {
        this.host = host;
        this.panel = new VoiceoverPanel(host.activity(), new VoiceoverPanel.Callbacks() {
            @Override public void onRecordClicked() { toggleRecording(); }
            @Override public void onVolumeChanged(double volumePercent) {
                VoiceRecorder r = recorder;
                if (r != null) r.setGain(volumePercent / 100.0);
            }
            @Override public void onClosed() { onDismissed(); }
        });
    }

    public boolean isRecording() {
        return panel.state() == VoiceoverPanel.State.RECORDING;
    }

    /** The microphone button: opens the panel (or does nothing when it is already open). */
    public void open() {
        if (panel.isShown()) return;
        panel.show(host.panelHost());
    }

    /** The panel went away (closed). A running take is ended and kept. */
    private void onDismissed() {
        if (!closing && isRecording()) stopRecording();
    }

    /** The editor is closing: drop a running take without making a clip. */
    public void shutdown() {
        closing = true;
        ui.removeCallbacks(ticker);
        VoiceRecorder r = recorder;
        recorder = null;
        if (r != null) {
            r.abort();
            host.setProjectMuted(false);
            host.liveHide();
        }
        panel.dismiss();
        worker.shutdown();
    }

    /** The play button / back / the app going to the background while recording: ends the take and keeps it. */
    public void stopFromEditor() {
        if (isRecording()) stopRecording();
    }

    // ---- start / stop -----------------------------------------------------------------------------

    private void toggleRecording() {
        if (panel.state() == VoiceoverPanel.State.IDLE) host.ensureMicPermission(this::startRecording);
        else if (panel.state() == VoiceoverPanel.State.RECORDING) stopRecording();
    }

    private void startRecording() {
        if (panel.state() != VoiceoverPanel.State.IDLE) return;
        VoiceRecorder r = new VoiceRecorder();
        panel.setStatus(host.activity().getString(R.string.voiceover_waiting));
        echo = panel.echoReduction();
        try {
            r.setGain(panel.volumeLinear());
            r.start(host.activity(), panel.selectedDevice(), echo, (rms, peak) -> lastRms = rms);
        } catch (Exception | Error e) {
            panel.setState(VoiceoverPanel.State.IDLE, host.activity().getString(R.string.voiceover_not_started));
            host.showError(host.activity().getString(R.string.voiceover_open_failed, String.valueOf(e.getMessage())));
            return;
        }
        recorder = r;
        startTime = host.playhead();
        track = host.chooseTrack(startTime);
        enhance = panel.enhanceVoice();
        muted = panel.muteProject();
        host.setProjectMuted(muted);
        host.liveShow(track, startTime);
        host.beginPlayback();
        frameCounter = 0;
        liveBlocks = 0;
        livePeaks = new float[2 * 3000];
        panel.setTimer(0);
        panel.setState(VoiceoverPanel.State.RECORDING, host.activity().getString(R.string.voiceover_recording));
        ui.postDelayed(ticker, TICK_MS);
    }

    private void tick() {
        VoiceRecorder r = recorder;
        if (r == null) return;
        if (r.failure() != null) {
            host.showError(host.activity().getString(R.string.voiceover_stopped, String.valueOf(r.failure())));
            stopRecording();
            return;
        }
        double seconds = r.seconds();
        panel.setTimer(seconds);
        panel.setLevel(lastRms);
        if (seconds > 1.5 && r.isSilentSoFar()) panel.setStatus(host.activity().getString(R.string.voiceover_no_sound));
        else panel.setStatus(host.activity().getString(R.string.voiceover_recording));
        if ((frameCounter++ & 1) == 0) {
            // only the blocks that are new since the last update
            int added = r.copyPeaks(liveBlocks, peakBuf);
            if (added > 0) {
                if (2 * (liveBlocks + added) > livePeaks.length)
                    livePeaks = java.util.Arrays.copyOf(livePeaks, Math.max(livePeaks.length * 2, 2 * (liveBlocks + added)));
                System.arraycopy(peakBuf[0], 0, livePeaks, 2 * liveBlocks, 2 * added);
                liveBlocks += added;
            }
            host.liveUpdate(seconds, livePeaks, liveBlocks);
        }
    }

    private void stopRecording() {
        final VoiceRecorder r = recorder;
        if (r == null) return;
        ui.removeCallbacks(ticker);
        recorder = null;
        host.endPlayback();
        final float[] take = r.stop();
        final int rate = r.sampleRate();
        final boolean systemAec = r.systemEchoCancelled();
        host.setProjectMuted(false);

        if (take.length < rate / 10) {                       // under 0.1 s: a mis-click, nothing to keep
            host.liveHide();
            panel.setState(VoiceoverPanel.State.IDLE, host.activity().getString(R.string.voiceover_not_started));
            panel.setTimer(0);
            return;
        }
        panel.setState(VoiceoverPanel.State.PROCESSING, host.activity().getString(R.string.voiceover_processing));

        final float start = startTime;
        final int onTrack = track;
        final boolean doEcho = echo, doEnhance = enhance, wasMuted = muted;
        try {
            worker.execute(() -> process(take, rate, start, onTrack, doEcho, doEnhance, wasMuted, systemAec));
        } catch (RuntimeException rejected) {                // the worker was shut down with the editor
            host.liveHide();
        }
    }

    // ---- processing (background thread) ----------------------------------------------------------------

    /**
     * What the two switches do (same as Desktop's VoiceoverController):
     * Echo reduction takes the project's sound the microphone heard out ({@link EchoCanceller}, then its residue) and the
     * steady background noise, lightly; Enhance voice does the same at a higher level (it also takes the project's sound
     * out), plus clicks, a gate, presence and an even level. With Mute project on, or when the system's echo canceller
     * already ran on the microphone, the slow echo search is skipped and only the cleanup runs.
     */
    private void process(float[] take, int rate, float start, int onTrack, boolean doEcho, boolean doEnhance,
                         boolean projectMuted, boolean systemHandled) {
        float[] x = take;
        float[] withoutProject = null;     // the take with the project's sound taken out (only when the canceller ran)
        String note = null;
        try {
            if (doEcho || doEnhance) {
                final int label = doEnhance ? R.string.voiceover_enhancing : R.string.voiceover_reducing_echo;
                status(host.activity().getString(label, 0));
                float[] echoEstimate = null;
                boolean search = !projectMuted && !systemHandled;
                if (search) {
                    float[] ref = host.audioReference(start, take.length / (double) rate, rate);
                    EchoCanceller.Result res = EchoCanceller.cancel(x, ref, rate,
                            p -> status(host.activity().getString(label, (int) Math.round(p * 50))));
                    x = res.output;
                    if (res.applied) withoutProject = res.output;
                    echoEstimate = res.echoEstimate;
                    if (!res.applied && doEcho && !doEnhance) note = host.activity().getString(R.string.voiceover_no_echo_found);
                }
                final int from = search ? 50 : 0;
                VoiceEnhancer.Options options = doEnhance ? VoiceEnhancer.Options.enhance() : VoiceEnhancer.Options.echoCleanup();
                x = VoiceEnhancer.process(x, rate, options, echoEstimate,
                        p -> status(host.activity().getString(label, (int) Math.round(from + p * (100 - from)))));
            }
            File clipsDir = new File(host.projectPath(), Constants.DEFAULT_CLIP_DIRECTORY);
            String base = nextName(clipsDir);
            String fileName = base + ".wav";
            // Non-destructive (VoiceCleanup): the clip's file is the untouched take; the cleaned version is its voice clean-up copy,
            // so the Audio tab can switch it off or change it later. The take without the project's sound is kept too: it can
            // only be made now, while the project's mix as it played is known.
            WavFiles.writeMono16(new File(clipsDir, fileName), take, rate);
            // the preview copy the audio engine reads for every audio clip: PreviewClips/<name>.wav, 22.05 kHz mono
            File preview = PreviewMedia.audioFile(host.projectPath(), fileName);
            WavFiles.writeMono16(preview, WavFiles.resample(take, rate, 22050), 22050);
            final String mode = doEnhance ? VoiceCleanup.ENHANCE : doEcho ? VoiceCleanup.ECHO : null;
            if (mode != null) {
                String stem = preview.getPath().substring(0, preview.getPath().length() - 4);
                if (withoutProject != null) WavFiles.writeMono16(new File(stem + ".vc-src.wav"), withoutProject, rate);
                WavFiles.writeMono16(new File(stem + ".vc-" + mode + ".wav"), x, rate);
            }

            final float duration = take.length / (float) rate;
            final String finalNote = note;
            ui.post(() -> finish(fileName, start, duration, onTrack, finalNote, mode));
        } catch (Exception | Error e) {
            ui.post(() -> {
                host.liveHide();
                panel.setState(VoiceoverPanel.State.IDLE, host.activity().getString(R.string.voiceover_not_started));
                host.showError(host.activity().getString(R.string.voiceover_save_failed, String.valueOf(e)));
            });
        }
    }

    private void status(String text) {
        ui.post(() -> panel.setStatus(text));
    }

    private void finish(String fileName, float start, float duration, int onTrack, String note, String cleanup) {
        String error = null;
        try {
            host.liveHide();
            host.addClip(fileName, start, duration, onTrack, cleanup);
        } catch (Throwable t) {
            error = String.valueOf(t);
        } finally {
            // Whatever happened, the panel must not stay in "Processing..." forever.
            panel.setState(VoiceoverPanel.State.IDLE, note == null
                    ? host.activity().getString(R.string.voiceover_not_started)
                    : host.activity().getString(R.string.voiceover_done_note, note));
            panel.setTimer(0);
        }
        if (error != null) host.showError(host.activity().getString(R.string.voiceover_add_failed, fileName, error));
    }

    /** "Voiceover1.wav", "Voiceover2.wav", ... the first one not used in the project's clip folder. */
    public static String nextName(File clipsDir) {
        for (int n = 1; ; n++) {
            String base = "Voiceover" + n;
            if (!new File(clipsDir, base + ".wav").exists()) return base;
        }
    }
}
