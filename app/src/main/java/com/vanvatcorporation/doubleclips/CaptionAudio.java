package com.vanvatcorporation.doubleclips;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.activities.main.MainAreaScreen;
import com.vanvatcorporation.doubleclips.helper.IOHelper;
import com.vanvatcorporation.doubleclips.impl.java.RunnableImpl;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * The audio of a part of the timeline, ready to send to speech-to-text: the SAME native mix the export makes (clip speed, volume, a
 * muted track ...), cut to the range, mono 16 kHz AAC (small to upload, and what the recogniser wants anyway).
 */
public final class CaptionAudio {
    private CaptionAudio() {}

    /** The range has nothing to hear (no audio clip in it). */
    public static final class NoAudioException extends IOException {
        public NoAudioException() { super(I18n.t("There is no audio in that part of the timeline.")); }
    }

    /** A copy of the timeline's track layout holding only {@code keep}, so the export's mix of it hears only those clips. */
    public static EditingActivity.Timeline onlyClips(EditingActivity.Timeline source, Set<EditingActivity.Clip> keep) {
        EditingActivity.Timeline sub = new EditingActivity.Timeline();
        for (EditingActivity.Track original : source.tracks) {
            EditingActivity.Track t = new EditingActivity.Track();
            t.timelineIndex = original.timelineIndex;
            t.muted = original.muted;
            for (EditingActivity.Clip c : original.clips) if (keep.contains(c)) t.clips.add(c);
            sub.tracks.add(t);
        }
        sub.recalculateDuration();
        return sub;
    }

    /**
     * Mixes {@code timeline} and cuts {@code [rangeStart, rangeEnd]} out of it. Blocks until done (call it on a worker thread).
     * The mix is the export's native one ({@link AudioMixdown}): no FFmpeg filter graph, which gave up on timelines with dozens of
     * clips. FFmpeg only decodes each source once and encodes the part that was asked for.
     *
     * @return a temporary file in the project folder: the caller deletes it
     * @throws NoAudioException when the timeline has no audio at all
     */
    public static File extract(Context context, EditingActivity.Timeline timeline, MainAreaScreen.ProjectData project,
                               double rangeStart, double rangeEnd, BooleanSupplier cancelled) throws IOException {
        File mix = new File(IOHelper.CombinePath(project.getProjectPath(), "captions_mix_" + System.currentTimeMillis() + ".wav"));
        AudioMixdown.Prepared sources = AudioMixdown.prepare(timeline, project.getProjectPath(), cancelled, null);
        try {
            if (cancelled.getAsBoolean()) throw new java.io.InterruptedIOException("Interrupted");
            if (sources.paths.isEmpty() || rangeEnd <= Math.max(0, rangeStart)) throw new NoAudioException();
            // Only as far as the range reaches: the mix starts at 0 and the cut drops what is before rangeStart.
            if (!AudioMixdown.render(timeline, sources.paths, rangeEnd, mix, null, cancelled)) throw new java.io.InterruptedIOException("Interrupted");
            return encode(context, project, mix, Math.max(0, rangeStart), Math.max(0.1, rangeEnd - rangeStart));
        } finally {
            sources.cleanup();
            //noinspection ResultOfMethodCallIgnored
            mix.delete();
        }
    }

    private static File encode(Context context, MainAreaScreen.ProjectData project, File mix, double start, double length) throws IOException {
        File out = new File(IOHelper.CombinePath(project.getProjectPath(), "captions_audio_" + System.currentTimeMillis() + ".m4a"));
        String cmd = String.format(Locale.US, "-y -i \"%s\" -ss %.3f -t %.3f -vn -ac 1 -ar 16000 -c:a aac -b:a 48k \"%s\"",
                mix.getPath(), start, length, out.getPath());

        final CountDownLatch done = new CountDownLatch(1);
        final AtomicBoolean ok = new AtomicBoolean(false);
        RunnableImpl ignore = new RunnableImpl() {
            @Override public <T> void runWithParam(T param) { }
        };
        FFmpegEdit.runAnyCommand(context, cmd, "Captions - audio",
                () -> { ok.set(true); done.countDown(); },
                done::countDown,
                ignore, ignore);
        try {
            done.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            out.delete();
            throw new java.io.InterruptedIOException("Interrupted");
        }
        if (!ok.get() || !out.isFile() || out.length() == 0) {
            out.delete();
            throw new IOException(I18n.t("Could not prepare the audio of the timeline."));
        }
        return out;
    }

    /** The first and last second of the clips: the range a "selected clips" transcription covers. {-1,-1} for none. */
    public static double[] rangeOf(Collection<EditingActivity.Clip> clips) {
        double start = Double.MAX_VALUE, end = -1;
        for (EditingActivity.Clip c : clips) {
            start = Math.min(start, c.startTime);
            end = Math.max(end, c.startTime + c.duration);
        }
        return end < 0 ? new double[]{-1, -1} : new double[]{start, end};
    }
}
