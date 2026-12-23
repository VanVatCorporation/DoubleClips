package com.vanvatcorporation.doubleclips;

import android.content.Context;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.FFmpegKitConfig;
import com.arthenica.ffmpegkit.FFmpegSession;

import java.io.FileDescriptor;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Reads a video's frames one after the other, small and as packed RGB: decoded by FFmpeg in one go and handed over through a pipe,
 * so nothing is written to disk and no frame is searched for. Frame n is the picture the video shows at n / {@link #FPS} seconds.
 * Blocks: call it off the main thread.
 */
public final class VideoFrameReader {

    public static final int FPS = 30;
    /** Frames asked for in front of the first one, so FFmpeg's seek can't leave it out. */
    private static final int LEAD = 6;

    public interface Sink {
        /** One frame; the array is used again for the next one. Return false to stop. */
        boolean frame(int index, byte[] rgb);
    }

    private VideoFrameReader() {}

    /** @return how many frames were handed over ({@code count}, or fewer at the end of the file or after a stop) */
    public static int read(Context context, String path, int first, int count, int width, int height, Sink sink) throws IOException {
        String pipe = FFmpegKitConfig.registerNewFFmpegPipe(context);
        if (pipe == null) throw new IOException("no pipe");
        final AtomicBoolean done = new AtomicBoolean();
        FileDescriptor in = null;
        FFmpegSession session = null;
        int handed = 0;
        try {
            // Opened for reading first and without waiting: a decoder that fails before it opens its end can't leave us hanging.
            in = Os.open(pipe, OsConstants.O_RDONLY | OsConstants.O_NONBLOCK, 0);
            int lead = Math.min(LEAD, first);
            // Each frame is placed on the first slot at or after its time, i.e. a slot holds the frame on screen at that moment.
            String filter = String.format(Locale.US, "setpts=PTS+0.031/TB,fps=%d:round=down:start_time=0,scale=%d:%d", FPS, width, height);
            session = FFmpegKit.executeWithArgumentsAsync(new String[]{"-y", "-ss", String.format(Locale.US, "%.6f", (first - lead) / (double) FPS),
                    "-i", path, "-an", "-sn", "-vf", filter, "-pix_fmt", "rgb24", "-frames:v", String.valueOf(count + lead),
                    "-f", "rawvideo", pipe}, s -> done.set(true));
            byte[] rgb = new byte[width * height * 3];
            int filled = 0, index = -lead;
            boolean stopped = false;
            while (true) {
                boolean finished = done.get();   // asked before the read: what is in the pipe then is all there is
                int n = 0;
                try {
                    n = Os.read(in, rgb, filled, rgb.length - filled);
                } catch (ErrnoException e) {
                    if (e.errno != OsConstants.EAGAIN && e.errno != OsConstants.EINTR) throw new IOException(e);
                }
                if (n <= 0) {
                    if (finished) break;
                    try { Thread.sleep(2); } catch (InterruptedException e) { stopped = true; FFmpegKit.cancel(session.getSessionId()); }
                    continue;
                }
                filled += n;
                if (filled < rgb.length) continue;
                filled = 0;
                int at = index++;
                if (at < 0 || stopped || handed >= count) continue;   // after a stop the pipe is emptied until FFmpeg has ended
                handed++;
                if (!sink.frame(first + at, rgb)) {
                    stopped = true;
                    FFmpegKit.cancel(session.getSessionId());
                }
            }
            return handed;
        } catch (ErrnoException e) {
            throw new IOException(e);
        } finally {
            if (session != null && !done.get()) FFmpegKit.cancel(session.getSessionId());
            if (in != null) try { Os.close(in); } catch (ErrnoException ignored) { }
            FFmpegKitConfig.closeFFmpegPipe(pipe);
        }
    }
}
