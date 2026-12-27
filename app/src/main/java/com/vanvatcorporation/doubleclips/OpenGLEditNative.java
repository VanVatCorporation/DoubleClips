package com.vanvatcorporation.doubleclips;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;

import com.vanvatcorporation.doubleclips.activities.EditingActivity;
import com.vanvatcorporation.doubleclips.constants.Constants;
import com.vanvatcorporation.doubleclips.manager.LoggingManager;

import java.util.List;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;

/**
 * Android-specific half of OpenGLEdit. Owns the headless EGL context used for
 * export rendering (no on-screen Surface/View involved — this is not the preview
 * path), and per-clip MediaCodec decode -> GL texture plumbing.
 *
 * Frame-in (MediaCodec -> GL texture), frame-out (GL -> MediaCodec encoder ->
 * video-only mp4) and the multi-clip timeline driver. Effects, transitions and
 * color grading are later steps (see PLAN.md).
 */
public class OpenGLEditNative {

    // Held for LoggingManager calls only (it requires Context on this platform).
    // Set once at construction, unlike FFmpegEditNative's static methods which
    // take Context per-call — this class is already instance-based (owns the
    // EGL context/GL thread), so a field is the natural fit here.
    private final Context context;
    /** The export's "Fast speedup" step, see ClipFrameSource.nearKeyframeFromUs. */
    private double nearKeyframeFromUs = Double.POSITIVE_INFINITY;

    public OpenGLEditNative(Context context) {
        this.context = context;
    }

    /**
     * Lets the UI follow an export without this class knowing about any screen.
     * Called from the GL thread - the listener must hop to the UI thread itself.
     */
    public interface ExportListener {
        void onLog(String message);
        /** frameIndex counts from 0; totalFrames is the whole export. */
        void onProgress(int frameIndex, int totalFrames);
    }

    private volatile boolean cancelled = false;

    /** Safe from any thread. exportTimeline stops at the next frame and still finalizes/cleans up. */
    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    // ---- Headless EGL context -------------------------------------------------

    private EGLDisplay eglDisplay = EGL14.EGL_NO_DISPLAY;
    private EGLContext eglContext = EGL14.EGL_NO_CONTEXT;
    private EGLSurface eglDummySurface = EGL14.EGL_NO_SURFACE; // 1x1 pbuffer, never rendered to
    private EGLConfig eglConfig; // kept: also needed to create the encoder's window surface later

    // Export needs its own Looper thread: SurfaceTexture.OnFrameAvailableListener
    // requires one, and there is no Activity/main thread involved in a headless export.
    private HandlerThread glThread;
    private Handler glHandler;

    // Frame-available callbacks must NOT be delivered on glThread: advanceToTime()
    // blocks glThread waiting for a frame, so if the callback were posted to
    // glHandler it would sit in the queue behind that block and never run
    // (self-deadlock). A separate thread delivers the callback and wakes
    // glThread via wait()/notifyAll() on frameLock instead.
    private HandlerThread callbackThread;
    private Handler callbackHandler;

    /** True when this export's context is OpenGL ES 3.x (asked for by {@link #start(boolean)}); false = plain ES 2. */
    private boolean glEs3 = false;
    private boolean wantEs3 = false;

    /** Does this timeline have a clip with optical flow or motion blur on (they need an OpenGL ES 3.0 context)? */
    public static boolean timelineUsesMotion(EditingActivity.Timeline timeline) {
        if (timeline == null || timeline.tracks == null) return false;
        for (EditingActivity.Track track : timeline.tracks) {
            if (track == null || track.clips == null) continue;
            for (EditingActivity.Clip clip : track.clips) {
                if (clip != null && clip.type == EditingActivity.ClipType.VIDEO && (clip.hasOpticalFlow() || clip.hasMotionBlur())) return true;
            }
        }
        return false;
    }

    public void start() {
        start(false);
    }

    /**
     * @param needsEs3 ask for an OpenGL ES 3.0 context (optical flow, motion blur). Every other export keeps the ES 2 context it
     *                 always had; when 3.0 can't be made the export falls back to ES 2 and motion clips export without motion.
     */
    public void start(boolean needsEs3) {
        wantEs3 = needsEs3;
        glThread = new HandlerThread("OpenGLEdit-Export-GLThread");
        glThread.start();
        glHandler = new Handler(glThread.getLooper());

        callbackThread = new HandlerThread("OpenGLEdit-Export-FrameCallback");
        callbackThread.start();
        callbackHandler = new Handler(callbackThread.getLooper());

        runOnGlThreadAndWait(this::initEgl);
    }

    public void shutdown() {
        runOnGlThreadAndWait(this::releaseEgl);
        if (glThread != null) {
            glThread.quitSafely();
            glThread = null;
        }
        if (callbackThread != null) {
            callbackThread.quitSafely();
            callbackThread = null;
        }
    }

    private void initEgl() {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
            throw new RuntimeException("Unable to get EGL14 display");
        }

        int[] version = new int[2];
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
            eglDisplay = null;
            throw new RuntimeException("Unable to initialize EGL14");
        }

        EGLConfig[] configs = new EGLConfig[1];
        int[] numConfigs = new int[1];
        glEs3 = false;
        if (wantEs3) {
            // Optical flow / motion blur need OpenGL ES 3.0. A 3.0 context runs the 2.0 shaders too, so only exports that use
            // them ask for it; any failure here simply leaves the ES 2 path below.
            try {
                if (EGL14.eglChooseConfig(eglDisplay, exportConfigAttribs(android.opengl.EGLExt.EGL_OPENGL_ES3_BIT_KHR), 0, configs, 0, 1, numConfigs, 0)
                        && numConfigs[0] > 0 && configs[0] != null) {
                    EGLContext es3 = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT,
                            new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
                    if (es3 != EGL14.EGL_NO_CONTEXT) {
                        eglConfig = configs[0];
                        eglContext = es3;
                        glEs3 = true;
                    }
                }
            } catch (RuntimeException ignored) { /* ES 2 below */ }
        }
        if (!glEs3) {
            if (!EGL14.eglChooseConfig(eglDisplay, exportConfigAttribs(EGL14.EGL_OPENGL_ES2_BIT), 0, configs, 0, 1, numConfigs, 0)) {
                throw new RuntimeException("Unable to find suitable EGLConfig");
            }
            eglConfig = configs[0];

            int[] contextAttribs = {
                    EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                    EGL14.EGL_NONE
            };
            eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, contextAttribs, 0);
            if (eglContext == EGL14.EGL_NO_CONTEXT) {
                throw new RuntimeException("Unable to create EGL context");
            }
        }

        // 1x1 pbuffer purely to satisfy eglMakeCurrent's surface requirement.
        // Nothing is ever drawn into this — real output happens via the encoder
        // Surface in step 2.
        int[] pbufferAttribs = {
                EGL14.EGL_WIDTH, 1,
                EGL14.EGL_HEIGHT, 1,
                EGL14.EGL_NONE
        };
        eglDummySurface = EGL14.eglCreatePbufferSurface(eglDisplay, eglConfig, pbufferAttribs, 0);
        if (eglDummySurface == EGL14.EGL_NO_SURFACE) {
            throw new RuntimeException("Unable to create dummy pbuffer surface");
        }

        if (!EGL14.eglMakeCurrent(eglDisplay, eglDummySurface, eglDummySurface, eglContext)) {
            throw new RuntimeException("Unable to make EGL context current");
        }
    }

    private static int[] exportConfigAttribs(int renderableBit) {
        return new int[]{
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, renderableBit,
                // Needs BOTH bits: PBUFFER for our throwaway dummy surface,
                // WINDOW because the encoder's input Surface (step 2) also
                // needs an EGLSurface from this same config.
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT | EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_NONE
        };
    }

    private void releaseEgl() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(eglDisplay, eglDummySurface);
            EGL14.eglDestroyContext(eglDisplay, eglContext);
            EGL14.eglReleaseThread();
            EGL14.eglTerminate(eglDisplay);
        }
        eglDisplay = EGL14.EGL_NO_DISPLAY;
        eglContext = EGL14.EGL_NO_CONTEXT;
        eglDummySurface = EGL14.EGL_NO_SURFACE;
    }

    private void runOnGlThreadAndWait(Runnable r) {
        CountDownLatch latch = new CountDownLatch(1);
        final Throwable[] error = new Throwable[1];
        glHandler.post(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                error[0] = t;
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (error[0] != null) {
            LoggingManager.LogToPersistentDataPath(context, "OpenGLEditNative: error running on GL thread: " + error[0].getMessage());
            throw new RuntimeException(error[0]);
        }
    }


    // ---- Per-clip frame-in: MediaCodec decode -> GL_TEXTURE_EXTERNAL_OES ------

    /**
     * Owns one clip's decode pipeline: extractor + decoder + the OES texture
     * its frames land on. One instance per clip that needs decoding for the
     * current output frame (see step 4, multi-track scheduling, for how many
     * of these are alive at once).
     */
    /**
     * Tells a codec this is an offline job, not real-time playback or recording: best-effort priority and the
     * highest operating rate, so it can run as fast as the hardware allows. Codecs that don't know the keys ignore
     * them; one that rejects them makes the caller retry without (see the callers).
     */
    static void applyThroughputHints(MediaFormat format) {
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            format.setInteger(MediaFormat.KEY_PRIORITY, 1);                    // 0 = real time, 1 = best effort
            format.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE); // "as fast as possible"
        }
    }

    /** Optical flow / motion blur engine of this export (GL thread only); built on first use, closed when the export ends. */
    private OpticalFlowGl opticalFlow;
    private final java.util.Set<EditingActivity.Clip> motionWarned = new java.util.HashSet<>();

    private OpticalFlowGl opticalFlow() {
        if (opticalFlow == null) opticalFlow = new OpticalFlowGl(OpticalFlowMath.EXPORT_FLOW_SIDE);
        return opticalFlow;
    }

    public class ClipFrameSource {

        private final String clipPath;
        private final MediaExtractor extractor = new MediaExtractor();
        private MediaCodec decoder;

        private int textureId = -1;
        private SurfaceTexture surfaceTexture;
        private Surface decoderSurface;

        // Guards frameAvailable. Callback thread sets+notifies; GL thread waits+clears.
        private final Object frameLock = new Object();
        private boolean frameAvailable = false;

        private boolean sawInputEos = false;
        private boolean sawOutputEos = false;

        // One decoded-but-not-yet-released output buffer, held as a lookahead so
        // we can tell whether the NEXT frame is still in the future (see
        // advanceToTime). At most one is held between calls.
        private int pendingIndex = -1;
        private long pendingPtsUs = 0;
        // True once textureId holds a real frame; it keeps holding it (last
        // frame stays on screen) if the stream ends before the clip does.
        private boolean hasLatchedFrame = false;
        private boolean seekedToStart = false;

        // ---- High speed: a second extractor that only looks up keyframes (the first one can't go back to where it was).
        private MediaExtractor scout;
        private boolean scoutFailed = false;
        private long lastTargetUs = 0;
        /** The latest sample given to the decoder since it was last flushed. */
        private long fedUntilUs = Long.MIN_VALUE;

        // ---- Optical flow / motion blur: the last two decoded frames, kept as plain textures (see enableFrames).
        private boolean keepFrames = false;
        private final int[] pairTex = {0, 0}, pairFbo = {0, 0};
        private int pairW = 0, pairH = 0, currentSlot = 0;
        private long currentPtsUs = 0, previousPtsUs = 0;
        private boolean hasCurrent = false, hasPrevious = false;
        private long frameSerial = 0;
        private final float[] lastTexMatrix = new float[16];
        private int videoW = 0, videoH = 0;
        private long defaultFrameUs = 33_333;
        /** The clip's optical flow state (the pyramid and made picture textures); made on first use by the export. */
        OpticalFlowGl.State motionState;

        // Diagnostics only (export log): what the source is and what its first frame cost.
        String diagFormat = "";
        boolean diagSeeked = false;
        boolean diagFirstFrameLogged = false;
        /** Video length (seconds) of the reversed copy this source reads, or -1 when it isn't one (see the time mapping in drawClip). */
        double reverseCopyLength = -1;

        /** Steps of this many microseconds and more may show a keyframe close by instead of the exact frame (FastSpeedup). */
        double nearKeyframeFromUs = Double.POSITIVE_INFINITY;

        public ClipFrameSource(String clipPath) {
            this.clipPath = clipPath;
        }

        /** Must be called on the GL thread. */
        public void open() throws IOException {
            extractor.setDataSource(clipPath);
            int trackIndex = selectVideoTrack(extractor);
            if (trackIndex < 0) {
                throw new IOException("No video track found in " + clipPath);
            }
            extractor.selectTrack(trackIndex);
            MediaFormat format = extractor.getTrackFormat(trackIndex);

            textureId = createExternalOesTexture();
            surfaceTexture = new SurfaceTexture(textureId);
            surfaceTexture.setOnFrameAvailableListener(st -> {
                synchronized (frameLock) {
                    frameAvailable = true;
                    frameLock.notifyAll();
                }
            }, callbackHandler);
            decoderSurface = new Surface(surfaceTexture);

            String mime = format.getString(MediaFormat.KEY_MIME);
            decoder = MediaCodec.createDecoderByType(mime);
            try {
                // Exporting is not playback: let the codec run as fast as it can instead of pacing itself.
                MediaFormat hinted = extractor.getTrackFormat(trackIndex);   // a second copy; MediaFormat's copying constructor needs Android 10
                applyThroughputHints(hinted);
                decoder.configure(hinted, decoderSurface, null, 0);
            } catch (RuntimeException hintsRejected) {
                decoder.release(); // a codec that refuses the hints: plain configuration, as before
                decoder = MediaCodec.createDecoderByType(mime);
                decoder.configure(format, decoderSurface, null, 0);
            }
            decoder.start();
            try {
                int w = format.getInteger(MediaFormat.KEY_WIDTH), h = format.getInteger(MediaFormat.KEY_HEIGHT);
                int rotation = format.containsKey(MediaFormat.KEY_ROTATION) ? format.getInteger(MediaFormat.KEY_ROTATION) : 0;
                boolean turned = rotation == 90 || rotation == 270;   // the surface's texture matrix turns the picture upright
                videoW = turned ? h : w;
                videoH = turned ? w : h;
                if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    float fps;
                    try { fps = format.getInteger(MediaFormat.KEY_FRAME_RATE); }
                    catch (ClassCastException notAnInteger) { fps = format.getFloat(MediaFormat.KEY_FRAME_RATE); }
                    if (fps >= 1f) defaultFrameUs = Math.round(1_000_000.0 / fps);
                }
            } catch (RuntimeException ignored) { /* the first frame decides */ }
            try {
                diagFormat = mime + " " + format.getInteger(MediaFormat.KEY_WIDTH) + "x" + format.getInteger(MediaFormat.KEY_HEIGHT)
                        + (format.containsKey(MediaFormat.KEY_FRAME_RATE) ? " @" + format.getInteger(MediaFormat.KEY_FRAME_RATE) + "fps" : "")
                        + (format.containsKey(MediaFormat.KEY_BIT_RATE) ? " " + format.getInteger(MediaFormat.KEY_BIT_RATE) / 1000 + "kbps" : "")
                        + ", decoder " + decoder.getName();
            } catch (RuntimeException ignored) { diagFormat = mime; }
        }

        private int selectVideoTrack(MediaExtractor extractor) {
            // First video track a decoder here accepts (a Dolby Vision file lists its unplayable
            // "video/dolby-vision" track before the "video/hevc" one), see MediaCompat.
            return com.vanvatcorporation.doubleclips.utils.MediaCompat.selectVideoTrack(extractor);
        }

        private int createExternalOesTexture() {
            int[] textures = new int[1];
            GLES20.glGenTextures(1, textures, 0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textures[0]);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            return textures[0];
        }

        /**
         * Makes textureId hold the frame that belongs on screen at targetTimeUs:
         * the frame with the greatest presentation time <= targetTimeUs. If the
         * next decoded frame is still in the future, the current frame is simply
         * kept (no new decode, no re-render) - that is what lets a 25fps source
         * play at the right speed inside a 30fps export. Skipped frames are
         * released without rendering. If the stream ends first, the last frame is
         * held (FFmpeg's tpad stop_mode=clone equivalent).
         *
         * The previous version returned the first frame at/after the target and
         * always consumed at least one new frame per call, so a 25fps clip in a
         * 30fps export ran 1.2x fast and ran out of frames at ~83% of its length.
         *
         * Returns false only if no frame has ever been decoded for this clip.
         * Targets must be non-decreasing (export only moves forward).
         */
        public boolean advanceToTime(long targetTimeUs, long timeoutUsPerStep) {
            if (!seekedToStart) {
                seekedToStart = true;
                // Clip trimmed to start late: jump to the nearest earlier keyframe
                // instead of decoding everything before it. Safe here because
                // nothing has been fed to the decoder yet.
                if (targetTimeUs > 1_000_000L) {
                    extractor.seekTo(targetTimeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                    diagSeeked = true;
                }
            }

            targetTimeUs = jumpTowards(targetTimeUs);

            // Keep the decoder's input queue full before and while we wait on it (see feedInput).
            feedInput(MAX_FEED_PER_CALL);

            int candidateIndex = -1; // best frame so far (pts <= target), unreleased
            long candidatePtsUs = 0;

            while (true) {
                if (pendingIndex < 0) {
                    fillPending(timeoutUsPerStep);
                    if (pendingIndex < 0) break; // stream ended
                }
                // The very first frame is accepted even if it starts after the
                // target (clip whose first frame is slightly late).
                boolean acceptFirstFrame = !hasLatchedFrame && candidateIndex < 0;
                if (pendingPtsUs <= targetTimeUs || acceptFirstFrame) {
                    if (candidateIndex >= 0) {
                        // Optical flow / motion blur follow the motion from the frame before the one that stays, so with them
                        // every frame passed over is shown once (copied into the pair) instead of being dropped.
                        if (keepFrames) latchIntoPair(candidateIndex, candidatePtsUs);
                        else decoder.releaseOutputBuffer(candidateIndex, false);
                    }
                    candidateIndex = pendingIndex;
                    candidatePtsUs = pendingPtsUs;
                    pendingIndex = -1;
                } else {
                    break; // pending frame is in the future: keep it for later
                }
            }

            if (candidateIndex >= 0) {
                if (keepFrames) {
                    latchIntoPair(candidateIndex, candidatePtsUs);
                } else {
                    synchronized (frameLock) {
                        frameAvailable = false;
                    }
                    decoder.releaseOutputBuffer(candidateIndex, true); // render this one only
                    waitForFrameAvailable();
                    surfaceTexture.updateTexImage();
                }
                hasLatchedFrame = true;
            }
            // Refill right now, before the caller draws and encodes this frame: the decoder then works on the
            // next frames in parallel with us instead of sitting idle until we ask for them.
            feedInput(MAX_FEED_PER_CALL);
            return hasLatchedFrame;
        }

        /**
         * A fast clip shows one source frame in many (at 480x one every 16 seconds), and decoding all of them in between took
         * longer than the recording. When the file has a keyframe between what was decoded and the target, the decoder starts
         * again there. A clip at the "Fast speedup" setting or above (FastSpeedup) shows a keyframe within a quarter of a step instead of the exact
         * frame: a quarter of an output frame off at most, and it is the only one to decode (the desktop's rule, LibavFrameSource).
         *
         * @return the time to show: the target, or that keyframe's
         */
        private long jumpTowards(long targetUs) {
            final long step = targetUs - lastTargetUs;
            lastTargetUs = targetUs;
            // (the decoder must have given a picture before it may be flushed, or it can lose its setup data)
            if (!hasLatchedFrame || scoutFailed || step < 8 * defaultFrameUs) return targetUs;
            try {
                if (scout == null) {
                    scout = new MediaExtractor();
                    scout.setDataSource(clipPath);
                    scout.selectTrack(selectVideoTrack(scout));
                }
                // Optical flow / motion blur also need the frames just before the target.
                scout.seekTo(keepFrames ? targetUs - 2 * defaultFrameUs : targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                long sync = scout.getSampleTime();
                long show = targetUs;
                if (!keepFrames && step + 1_000 >= nearKeyframeFromUs) {
                    if (sync >= 0 && sync <= targetUs && targetUs - sync <= step / 4) {
                        show = sync;
                    } else {
                        scout.seekTo(targetUs, MediaExtractor.SEEK_TO_NEXT_SYNC);
                        long next = scout.getSampleTime();
                        if (next >= targetUs && next - targetUs <= step / 4) show = sync = next;
                    }
                }
                // Starting again costs the decoder's filled pipeline: not for a few frames.
                if (sync < 0 || sync > show || sync <= fedUntilUs + 250_000L) return show;

                extractor.seekTo(sync, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                decoder.flush();               // every output buffer held is gone with it
                pendingIndex = -1;
                sawInputEos = false;
                sawOutputEos = false;
                fedUntilUs = Long.MIN_VALUE;
                return show;
            } catch (IOException | RuntimeException e) {
                scoutFailed = true;            // plain decoding still works
                LoggingManager.LogToPersistentDataPath(context, "OpenGLEditNative: can't look up keyframes of " + clipPath + ": " + e.getMessage());
                return targetUs;
            }
        }

        /** Input buffers fed per call. A hardware decoder wants several frames in flight (it reorders and pipelines). */
        private static final int MAX_FEED_PER_CALL = 8;

        /**
         * Queues compressed samples into every free decoder input buffer, up to {@code max}. The old code fed ONE per
         * loop and then waited for output, so the decoder's pipeline never filled: each frame paid the decoder's whole
         * latency, and nothing was fed while the GPU drew or the encoder ran.
         */
        private void feedInput(int max) {
            for (int i = 0; i < max && !sawInputEos; i++) {
                int inputIndex = decoder.dequeueInputBuffer(0);
                if (inputIndex < 0) return; // all buffers are in flight already: the pipeline is full
                java.nio.ByteBuffer inputBuffer = decoder.getInputBuffer(inputIndex);
                int sampleSize = extractor.readSampleData(inputBuffer, 0);
                if (sampleSize < 0) {
                    decoder.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    sawInputEos = true;
                    return;
                }
                fedUntilUs = Math.max(fedUntilUs, extractor.getSampleTime());
                decoder.queueInputBuffer(inputIndex, 0, sampleSize, extractor.getSampleTime(), 0);
                extractor.advance();
            }
        }

        /** Feeds input and dequeues output until one decoded frame is pending, or the stream ends. */
        private void fillPending(long timeoutUsPerStep) {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int idleSpins = 0;
            while (pendingIndex < 0 && !sawOutputEos) {
                feedInput(MAX_FEED_PER_CALL);

                int outputIndex = decoder.dequeueOutputBuffer(info, timeoutUsPerStep);
                if (outputIndex >= 0) {
                    idleSpins = 0;
                    boolean isEos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    if (info.size == 0) {
                        decoder.releaseOutputBuffer(outputIndex, false); // no picture in it
                    } else {
                        pendingIndex = outputIndex;
                        pendingPtsUs = info.presentationTimeUs;
                    }
                    if (isEos) sawOutputEos = true;
                } else if (outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    // Normal for a few iterations while the decoder pipeline
                    // fills; a long run of them means it is genuinely stuck.
                    if (++idleSpins > 50) {
                        LoggingManager.LogToPersistentDataPath(context,
                                "OpenGLEditNative: decoder produced nothing for " + clipPath + ", treating as end of stream");
                        sawOutputEos = true;
                    }
                }
            }
        }

        /**
         * Blocks glThread (safe: it's not the thread delivering the callback)
         * until the callback thread signals a frame arrived, or 1s elapses.
         * A timeout here means the decoder stalled — treated as EOS by the caller
         * rather than hanging the export forever.
         */
        private void waitForFrameAvailable() {
            synchronized (frameLock) {
                long deadline = System.currentTimeMillis() + 1000;
                while (!frameAvailable) {
                    long remaining = deadline - System.currentTimeMillis();
                    if (remaining <= 0) {
                        LoggingManager.LogToPersistentDataPath(context,
                                "OpenGLEditNative: timed out waiting for frame from " + clipPath);
                        return;
                    }
                    try {
                        frameLock.wait(remaining);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                frameAvailable = false;
            }
        }

        public int getTextureId() {
            return textureId;
        }

        /**
         * SurfaceTexture frames aren't necessarily upright/uncropped in texture
         * space — this matrix corrects that (a well-known MediaCodec/SurfaceTexture
         * requirement; skipping it can silently flip or misalign the image).
         * Valid only after a successful advanceToTime() call.
         */
        public float[] getTexTransformMatrix() {
            float[] matrix = new float[16];
            surfaceTexture.getTransformMatrix(matrix);
            return matrix;
        }

        // ---- the frame pair (optical flow / motion blur) ---------------------------------------------------

        /** From now on every decoded frame that is shown is also copied into a plain texture, and the one before it is kept. */
        void enableFrames() {
            keepFrames = true;
        }

        boolean framesKept() {
            return keepFrames;
        }

        /** Renders one decoded frame, copies it into the pair (the old current frame becomes the previous one). */
        private void latchIntoPair(int index, long ptsUs) {
            synchronized (frameLock) {
                frameAvailable = false;
            }
            decoder.releaseOutputBuffer(index, true);
            waitForFrameAvailable();
            surfaceTexture.updateTexImage();
            surfaceTexture.getTransformMatrix(lastTexMatrix);
            if (pairTex[0] == 0) {
                pairW = Math.max(2, videoW);
                pairH = Math.max(2, videoH);
                for (int i = 0; i < 2; i++) {
                    pairTex[i] = OpticalFlowGl.createFrameTexture(pairW, pairH);
                    pairFbo[i] = OpticalFlowGl.createFramebuffer(pairTex[i]);
                }
            }
            int next = hasCurrent ? 1 - currentSlot : 0;
            opticalFlow().blitFrame(textureId, lastTexMatrix, pairFbo[next], pairTex[next], pairW, pairH);
            previousPtsUs = currentPtsUs;
            hasPrevious = hasCurrent;
            currentSlot = next;
            currentPtsUs = ptsUs;
            hasCurrent = true;
            frameSerial++;
            hasLatchedFrame = true;
        }

        boolean hasCurrentFrame() { return hasCurrent; }
        boolean hasPreviousFrame() { return hasPrevious; }
        int currentFrameTexture() { return pairTex[currentSlot]; }
        int previousFrameTexture() { return pairTex[1 - currentSlot]; }
        long currentFramePtsUs() { return currentPtsUs; }
        long previousFramePtsUs() { return previousPtsUs; }
        /** Counts the frames copied into the pair: the pair is the same while this is. */
        long frameSerial() { return frameSerial; }
        int pairWidth() { return pairW; }
        int pairHeight() { return pairH; }

        /** How far ahead of the time the decode has to run so the frame after it is there too (one frame interval). */
        long lookaheadUs() {
            return hasPrevious && currentPtsUs > previousPtsUs ? currentPtsUs - previousPtsUs : defaultFrameUs;
        }

        /** Must be called on the GL thread. */
        public void release() {
            if (motionState != null && opticalFlow != null) opticalFlow.destroyState(motionState);
            motionState = null;
            for (int i = 0; i < 2; i++) {
                if (pairTex[i] != 0) GLES20.glDeleteTextures(1, new int[]{pairTex[i]}, 0);
                if (pairFbo[i] != 0) GLES20.glDeleteFramebuffers(1, new int[]{pairFbo[i]}, 0);
                pairTex[i] = 0;
                pairFbo[i] = 0;
            }
            try {
                if (decoder != null) {
                    decoder.stop();
                    decoder.release();
                }
            } catch (Exception e) {
                LoggingManager.LogToPersistentDataPath(context, "OpenGLEditNative: error releasing decoder for " + clipPath + ": " + e.getMessage());
            }
            if (surfaceTexture != null) surfaceTexture.release();
            if (decoderSurface != null) decoderSurface.release();
            extractor.release();
            if (scout != null) scout.release();
            if (textureId != -1) {
                GLES20.glDeleteTextures(1, new int[]{textureId}, 0);
            }
        }
    }

    /** Runs r on the dedicated GL/export thread and blocks until it completes. */
    public void runOnGlThread(Runnable r) {
        runOnGlThreadAndWait(r);
    }


    // ---- Image clips: single-decode-then-hold GL_TEXTURE_2D source -------------
    // Deliberately NOT a GL_TEXTURE_EXTERNAL_OES texture (that type expects its
    // content to come from a SurfaceTexture/EGLImage — uploading arbitrary pixel
    // data into one via glTexImage2D is undefined behavior on real drivers, even
    // though it happens to compile). A plain 2D texture needs its own shader
    // (ImageTransformShader, sampler2D) since GLSL's samplerExternalOES and
    // sampler2D are different types — see TransformShader for the video path.

    /**
     * Owns one image clip's texture. Unlike ClipFrameSource there is no decode
     * loop: the bitmap is decoded and uploaded once in open(), and the same
     * texture is reused for every frame the clip is active — matching how an
     * image clip has no source timeline to advance through.
     */
    public class ImageFrameSource {

        private final String imagePath;
        private int textureId = -1;
        private AnimatedImageFrames.Player animation;

        public ImageFrameSource(String imagePath) {
            this.imagePath = imagePath;
        }

        /** Must be called on the GL thread. */
        public void open() throws IOException {
            // An animated image (GIF / APNG / animated WebP) plays its frames by time; see textureAt.
            if (AnimatedImageFrames.isAnimated(imagePath)) {
                AnimatedImageFrames.Player player = AnimatedImageFrames.Player.startBlocking(imagePath);
                if (!player.isFailed()) {
                    animation = player;
                    return;
                }
            }
            android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeFile(imagePath);
            if (bitmap == null) {
                throw new IOException("Could not decode image: " + imagePath);
            }
            try {
                int[] textures = new int[1];
                GLES20.glGenTextures(1, textures, 0);
                textureId = textures[0];
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
                android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
            } finally {
                bitmap.recycle();
            }
        }

        public int getTextureId() {
            return textureId;
        }

        /** The texture to draw {@code localSeconds} into the clip: the animation's frame, else the still. GL thread. */
        public int textureAt(double localSeconds) {
            return animation != null ? animation.textureAt(localSeconds) : textureId;
        }

        /** Must be called on the GL thread. */
        public void release() {
            if (animation != null) {
                animation.release();
                animation = null;
            }
            if (textureId != -1) {
                GLES20.glDeleteTextures(1, new int[]{textureId}, 0);
                textureId = -1;
            }
        }
    }


    // ---- Frame-out: composited GL frame -> MediaCodec encoder Surface ---------

    /**
     * Owns the export's video encoder: MediaCodec configured for Surface input
     * (so GL renders directly into it, no glReadPixels/CPU round-trip), the
     * EGLSurface wrapping its input Surface, and a MediaMuxer that wraps the
     * encoded stream into a video-only mp4.
     *
     * Audio is NOT handled here — see PLAN.md decisions log. This mp4 is handed
     * to FFmpeg afterward as a previousRenderedClipPath stage for audio mixing
     * and final mux (-c:v copy, no re-encode).
     */
    public class ExportEncoder {

        private MediaCodec encoder;
        private EGLSurface encoderEglSurface = EGL14.EGL_NO_SURFACE;
        private MediaMuxer muxer;
        private int muxerVideoTrackIndex = -1;
        private boolean muxerStarted = false;

        private final MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();

        /** A new one each time: MediaFormat's copying constructor needs Android 10. */
        private MediaFormat plainFormat(int width, int height, int bitrate, int frameRate, int iFrameIntervalSeconds) {
            MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
            format.setInteger(MediaFormat.KEY_FRAME_RATE, frameRate);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, iFrameIntervalSeconds);
            return format;
        }

        /** Must be called on the GL thread. outputPath is the video-only mp4 this stage produces. */
        public void open(int width, int height, int bitrate, int frameRate, int iFrameIntervalSeconds, String outputPath) throws IOException {
            MediaFormat format = plainFormat(width, height, bitrate, frameRate, iFrameIntervalSeconds);

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            try {
                MediaFormat hinted = plainFormat(width, height, bitrate, frameRate, iFrameIntervalSeconds);
                applyThroughputHints(hinted);
                encoder.configure(hinted, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            } catch (RuntimeException hintsRejected) {
                encoder.release(); // plain configuration, as before
                encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            }

            Surface inputSurface = encoder.createInputSurface();
            encoder.start();

            int[] surfaceAttribs = { EGL14.EGL_NONE };
            encoderEglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, inputSurface, surfaceAttribs, 0);
            if (encoderEglSurface == EGL14.EGL_NO_SURFACE) {
                throw new RuntimeException("Unable to create EGL window surface for encoder input");
            }
            // inputSurface itself isn't retained past this — the EGLSurface owns
            // the connection to it now.
            inputSurface.release();

            muxer = new MediaMuxer(outputPath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        }

        /** Must be called on the GL thread, after drawing this frame's content into the encoder EGL surface. */
        public void makeEncoderSurfaceCurrent() {
            if (!EGL14.eglMakeCurrent(eglDisplay, encoderEglSurface, encoderEglSurface, eglContext)) {
                throw new RuntimeException("Unable to make encoder EGL surface current");
            }
            // Leave the swap interval at EGL's default of 1. With 0 a new frame replaces the one still waiting for the
            // encoder instead of waiting itself, so whenever drawing is faster than encoding, frames go missing from the file.
        }

        /**
         * Call after drawing one composited frame into the encoder surface.
         * presentationTimeNs must be strictly increasing across calls — use the
         * output frame's timeline position, not wall-clock time (export runs
         * faster or slower than real time).
         */
        public void swapAndPresent(long presentationTimeNs) {
            android.opengl.EGLExt.eglPresentationTimeANDROID(eglDisplay, encoderEglSurface, presentationTimeNs);
            if (!EGL14.eglSwapBuffers(eglDisplay, encoderEglSurface)) {
                throw new RuntimeException("eglSwapBuffers failed for encoder surface");
            }
            drainEncoder(false);
        }

        /**
         * Pumps available encoded output to the muxer. endOfStream=true signals
         * the encoder to flush and finalizes the muxer once drained.
         */
        private void drainEncoder(boolean endOfStream) {
            if (endOfStream) {
                encoder.signalEndOfInputStream();
            }

            while (true) {
                // Mid-export: take only what is ready and carry on. Waiting here made every frame idle for up to
                // 10 ms (the frame just submitted is never ready yet), which alone caps the export near 100 fps.
                // The input surface blocks eglSwapBuffers if the encoder falls behind (at swap interval 1, see
                // makeEncoderSurfaceCurrent), so nothing can pile up or get lost.
                int outputIndex = encoder.dequeueOutputBuffer(bufferInfo, endOfStream ? 10_000 : 0);

                if (outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (!endOfStream) break; // nothing ready yet, come back on the next frame
                    // else: keep polling, we must drain fully before finishing
                } else if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (muxerStarted) {
                        throw new RuntimeException("Encoder format changed twice — unexpected");
                    }
                    MediaFormat newFormat = encoder.getOutputFormat();
                    muxerVideoTrackIndex = muxer.addTrack(newFormat);
                    muxer.start();
                    muxerStarted = true;
                } else if (outputIndex >= 0) {
                    java.nio.ByteBuffer encodedData = encoder.getOutputBuffer(outputIndex);
                    if (encodedData == null) {
                        throw new RuntimeException("Encoder returned null output buffer at index " + outputIndex);
                    }

                    // MediaCodec can emit a codec-config buffer with size>0 that
                    // must NOT be passed to the muxer directly (format already
                    // carries it via addTrack).
                    if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        bufferInfo.size = 0;
                    }

                    if (bufferInfo.size != 0) {
                        if (!muxerStarted) {
                            throw new RuntimeException("Muxer not started before encoder produced data");
                        }
                        encodedData.position(bufferInfo.offset);
                        encodedData.limit(bufferInfo.offset + bufferInfo.size);
                        muxer.writeSampleData(muxerVideoTrackIndex, encodedData, bufferInfo);
                    }

                    encoder.releaseOutputBuffer(outputIndex, false);

                    if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break; // fully drained
                    }
                }
            }
        }

        /** Must be called on the GL thread. Flushes remaining frames and finalizes the mp4. */
        public void close() {
            try {
                drainEncoder(true);
            } finally {
                if (encoder != null) {
                    encoder.stop();
                    encoder.release();
                }
                if (muxer != null) {
                    if (muxerStarted) muxer.stop();
                    muxer.release();
                }
                if (encoderEglSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(eglDisplay, encoderEglSurface);
                }
            }
        }
    }


    // ---- Multi-clip compositing shader (step 4) --------------------------------
    // Applies SurfaceTexture's texture matrix, plus: an MVP matrix
    // (position/scale/rotation, computed by OpenGLEdit.buildClipMvp) applied to
    // vertex position instead of a fixed fullscreen quad, an opacity uniform,
    // and GL_BLEND enabled so multiple clips composite correctly track-over-track.

    // ---- in-animation frame warp (ClipAnimation "warp.*" channels; shared shader snippets) ----------------
    // Done per-pixel in the FRAGMENT shader as an inverse mapping with edge
    // clamping, not by moving the quad: for every output pixel we work out which
    // source pixel the warped picture would have there. The warp squeezes the
    // clip's box toward its top-center - the TOP edge is uUnfoldTopX wide, the
    // BOTTOM edge uUnfoldBottomX wide (both relative to normal, about the vertical
    // center line), and the height is scaled by uUnfoldHeight keeping the top edge
    // fixed. Source positions outside the clip are clamped to its edge, so the
    // area the shrunken picture no longer covers is filled with edge pixels (what
    // the reference does) instead of showing a gap.
    // Quad space is Y-down: (-1,-1) = top-left, matching QUAD_VERTICES below.
    // uUnfoldActive is 0 for every normal clip: the shader then uses the original
    // interpolated texture coordinate untouched, so ordinary clips are bit-for-bit
    // what they were before. These uniforms default to 0 in GL, so every drawClip
    // MUST set them (the old overloads pass 1,1,1 / inactive).
    private static final String UNFOLD_WARP_VERTEX_DECLS =
            "varying vec2 vQuadPos;\n";
    private static final String UNFOLD_WARP_VERTEX_BODY =
            "    vQuadPos = aPosition.xy;\n";
    private static final String UNFOLD_WARP_FRAGMENT_DECLS =
            "varying vec2 vQuadPos;\n" +
            "uniform float uUnfoldActive;\n" +
            "uniform float uUnfoldTopX;\n" +
            "uniform float uUnfoldBottomX;\n" +
            "uniform float uUnfoldHeight;\n" +
            "uniform float uContrast;\n" +
            "vec2 unfoldSourceQuadPos(vec2 q) {\n" +
            "    float srcY = clamp((q.y + 1.0) / uUnfoldHeight - 1.0, -1.0, 1.0);\n" +
            // Edge width follows the OUTPUT row (q.y), not the source row - that is how the
            // squish was measured against the reference (top edge -> bottom edge, linear).
            "    float edgeW = mix(uUnfoldTopX, uUnfoldBottomX, (q.y + 1.0) * 0.5);\n" +
            "    float srcX = clamp(q.x / edgeW, -1.0, 1.0);\n" +
            "    return vec2(srcX, srcY);\n" +
            "}\n";

    /**
     * Clip masks (see ClipMaskTextures): the mask is an alpha-only picture of the clip's own box, and vQuadPos is the
     * position in that box (-1..1, y down), so it is sampled at vQuadPos * 0.5 + 0.5 whatever the clip's rotation,
     * position or scale. uMaskMode: 0 = no mask (one uniform branch, no texture read), 1 = mask, 2 = inverted mask.
     * uMask is always on texture unit 1: two sampler types on one unit would be a draw error.
     */
    private static final String MASK_FRAGMENT_DECLS =
            "uniform sampler2D uMask;\n" +
            "uniform float uMaskMode;\n" +
            "float maskCoverage() {\n" +
            "    if (uMaskMode < 0.5) return 1.0;\n" +
            "    float m = texture2D(uMask, vQuadPos * 0.5 + 0.5).a;\n" +
            "    return uMaskMode > 1.5 ? 1.0 - m : m;\n" +
            "}\n";

    /**
     * Chroma keys (the clip's "Background" panel, see ChromaKey): colours made transparent. Works on the clip's own picture, before
     * the colour grade and the masks, like desktop's shader. Per key the colour is compared in the chroma plane (BT.601 u, v: the
     * same matrix the grade uses), so how bright a pixel is matters little:
     *  - intensity widens the distance that still counts as the key colour;
     *  - shadow also counts the darker shades of it (the same chroma direction, down to a fraction of its size);
     *  - feather widens the soft ramp from "removed" to "kept";
     *  - clean up edge shrinks the kept area by a pixel or two (the least kept of the pixel and its four neighbours) and takes the
     *    key colour's tint off the pixels along that edge.
     * A pixel is removed when ANY key removes it (the alphas multiply). uKeyCount is 0 for every clip without keys: one uniform
     * branch, no extra texture read. GLSL ES 1.00: no textureSize (uKeyStep says how far a neighbour is), and no uniform array
     * indexed by a function parameter (keyKeep gets the key's values, copied out in the loop). The shader defines
     * KEY_NEIGHBOR(uv, offset) before this: the picture one step away, in its own texture space.
     */
    private static final String CHROMA_KEY_FRAGMENT_DECLS =
            "#define MAX_KEYS " + ChromaKey.MAX_KEYS + "\n" +
            "uniform int uKeyCount;\n" +
            "uniform vec3 uKeyColor[MAX_KEYS];\n" +
            "uniform vec4 uKeyParam[MAX_KEYS];\n" + // intensity, shadow, feather, clean up edge: 0..1
            "uniform vec2 uKeyStep;\n" +            // one canvas pixel of the clip's box, in the picture's 0..1 space (x right, y down)
            "const float KEY_TOLERANCE = 0.5;\n" +    // chroma distance removed at intensity 1
            "const float KEY_SOFT_MIN = 0.02;\n" +    // softness of the edge at feather 0 ...
            "const float KEY_SOFT_FEATHER = 0.3;\n" + // ... plus this at feather 1
            "const float KEY_SHADOW_SPAN = 0.8;\n" +  // at shadow 1 shades down to 20 % of the key's chroma still count
            "const float KEY_CHOKE_PIXELS = 3.0;\n" + // pixels the edge can shrink by at clean up edge 1
            "vec2 keyChroma(vec3 c) {\n" +
            "    return vec2(dot(c, vec3(-0.14713, -0.28886, 0.43600)), dot(c, vec3(0.61500, -0.51499, -0.10001)));\n" +
            "}\n" +
            "float keyLuma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }\n" +
            // 0 = this colour is the key (removed), 1 = kept
            "float keyKeep(vec3 c, vec3 keyRgb, vec4 prm) {\n" +
            "    vec2 pc = keyChroma(c);\n" +
            "    vec2 kc = keyChroma(keyRgb);\n" +
            "    float d = length(pc - kc);\n" +
            "    float kk = dot(kc, kc);\n" +
            "    if (prm.y > 0.0 && kk > 0.0001 && keyLuma(c) <= keyLuma(keyRgb) * 1.1 + 0.02) {\n" +
            "        float s = dot(pc, kc) / kk;\n" +                                 // how much of the key's chroma this pixel has
            "        if (s >= 1.0 - prm.y * KEY_SHADOW_SPAN) d = min(d, length(pc - min(s, 1.0) * kc));\n" +
            "    }\n" +
            "    float tol = prm.x * KEY_TOLERANCE;\n" +
            "    return smoothstep(tol, tol + KEY_SOFT_MIN + prm.z * KEY_SOFT_FEATHER, d);\n" +
            "}\n" +
            "vec4 applyChromaKeys(vec4 c, vec2 uv) {\n" +
            "    vec3 rgb = c.rgb;\n" +
            "    float alpha = c.a;\n" +
            "    for (int i = 0; i < MAX_KEYS; i++) {\n" +
            "        if (i >= uKeyCount) break;\n" +
            "        vec3 keyRgb = uKeyColor[i];\n" +
            "        vec4 prm = uKeyParam[i];\n" +
            "        float clean = prm.w;\n" +
            "        float keep = keyKeep(rgb, keyRgb, prm);\n" +
            "        float nearest = keep;\n" +                                        // the least kept of this pixel and its neighbours
            "        if (clean > 0.0) {\n" +
            "            vec2 o = uKeyStep * (0.5 + clean * KEY_CHOKE_PIXELS);\n" +
            "            vec4 n0 = KEY_NEIGHBOR(uv, vec2(o.x, 0.0));\n" +
            "            vec4 n1 = KEY_NEIGHBOR(uv, vec2(-o.x, 0.0));\n" +
            "            vec4 n2 = KEY_NEIGHBOR(uv, vec2(0.0, o.y));\n" +
            "            vec4 n3 = KEY_NEIGHBOR(uv, vec2(0.0, -o.y));\n" + // a neighbour that is already transparent isn't a keyed one
            "            nearest = min(nearest, n0.a < 0.01 ? 1.0 : keyKeep(n0.rgb, keyRgb, prm));\n" +
            "            nearest = min(nearest, n1.a < 0.01 ? 1.0 : keyKeep(n1.rgb, keyRgb, prm));\n" +
            "            nearest = min(nearest, n2.a < 0.01 ? 1.0 : keyKeep(n2.rgb, keyRgb, prm));\n" +
            "            nearest = min(nearest, n3.a < 0.01 ? 1.0 : keyKeep(n3.rgb, keyRgb, prm));\n" +
            "            vec2 kc = keyChroma(keyRgb);\n" +
            "            float kl = length(kc);\n" +
            "            if (kl > 0.01) {\n" +                                        // take the key colour's tint off the edge pixels
            "                vec2 kn = kc / kl;\n" +
            "                vec2 pc = keyChroma(rgb);\n" +
            "                float y = keyLuma(rgb);\n" +
            "                float amount = clean * max(1.0 - nearest, 1.0 - keep);\n" +
            "                pc -= amount * max(0.0, dot(pc, kn)) * kn;\n" +
            "                rgb = clamp(vec3(y + 1.13983 * pc.y, y - 0.39465 * pc.x - 0.58060 * pc.y, y + 2.03211 * pc.x), 0.0, 1.0);\n" +
            "            }\n" +
            "        }\n" +
            "        alpha *= mix(keep, nearest, min(1.0, clean * 1.5));\n" +
            "    }\n" +
            "    return vec4(rgb, alpha);\n" +
            "}\n";

    /** Uploads the packed chroma keys of the next draw (or switches them off); shared by both clip shaders. */
    private static void uploadChromaKeys(ChromaKey.Packed keys, int countLoc, int colorLoc, int paramLoc, int stepLoc) {
        if (keys != null && keys.count > 0) {
            GLES20.glUniform1i(countLoc, keys.count);
            GLES20.glUniform3fv(colorLoc, keys.count, keys.color, 0);
            GLES20.glUniform4fv(paramLoc, keys.count, keys.param, 0);
            GLES20.glUniform2f(stepLoc, keys.stepX, keys.stepY);
        } else {
            GLES20.glUniform1i(countLoc, 0);
        }
    }

    public static class TransformShader {
        private static final String VERTEX_SHADER =
                "attribute vec4 aPosition;\n" +
                "attribute vec2 aTexCoord;\n" +
                "uniform mat4 uMvpMatrix;\n" +
                "uniform mat4 uTexMatrix;\n" +
                "uniform vec4 uCrop;\n" +            // the crop box: a 2 x 2 matrix, by rows (CropBox.window)
                "uniform vec2 uCropShift;\n" +
                "varying vec2 vTexCoord;\n" +
                "varying vec2 vBaseUv;\n" +
                UNFOLD_WARP_VERTEX_DECLS +
                "void main() {\n" +
                UNFOLD_WARP_VERTEX_BODY +
                "    gl_Position = uMvpMatrix * aPosition;\n" +
                "    vec2 cropUv = vec2(dot(uCrop.xy, aTexCoord - 0.5), dot(uCrop.zw, aTexCoord - 0.5)) + 0.5 + uCropShift;\n" +
                "    vTexCoord = (uTexMatrix * vec4(cropUv, 0.0, 1.0)).xy;\n" +
                "    vBaseUv = cropUv;\n" +
                "}\n";

        private static final String FRAGMENT_SHADER =
                "#extension GL_OES_EGL_image_external : require\n" +
                "precision mediump float;\n" +
                "varying vec2 vTexCoord;\n" +
                "varying vec2 vBaseUv;\n" +
                "uniform samplerExternalOES uTexture;\n" +
                // Remove Background of a video: the cut-out mask video (grey, full range) decoded into its own external texture;
                // its red channel multiplies the picture's alpha. uCutoutTexMatrix is that decoder's own SurfaceTexture matrix.
                "uniform samplerExternalOES uCutoutTex;\n" +
                "uniform mat4 uCutoutTexMatrix;\n" +
                "uniform float uCutoutOn;\n" +
                "uniform float uOpacity;\n" +
                "uniform vec2 uCropFit;\n" +        // how much of the frame the crop box takes; nothing shows beside it
                // Same YUV-based model FFmpeg's hue filter uses: hue rotates the
                // chroma (U,V) plane by uHueDegrees, uSaturation scales chroma
                // magnitude, uBrightness offsets luma (Y) - matches
                // FFmpegEdit.java's hue=h=..:s=..:b=.. filter in intent, though
                // exact pixel values can differ slightly (rounding, color-space
                // assumptions) between this shader and FFmpeg's software filter.
                "uniform float uHueDegrees;\n" +
                "uniform float uSaturation;\n" +
                // uBrightness arrives in the app's own -10..10 range (same range
                // fed straight into FFmpeg's hue filter's b= parameter) and is
                // scaled by 0.1 before being added to normalized (0..1) luma -
                // matching FFmpeg's own internal *25.5 scaling of that parameter
                // in 8-bit (0..255) terms (25.5/255 = 0.1). This is based on my
                // knowledge of vf_hue.c's behavior, not something re-verified
                // against FFmpeg's source in this session - if brightness looks
                // off versus the FFmpeg export, this factor is the first thing to check.
                "uniform float uBrightness;\n" +
                // Color temperature: a linear warm/cool RGB tint around 6500K
                // (neutral), NOT FFmpeg's Planckian-locus colortemperature filter.
                // Visually similar direction (warmer above 6500K, cooler below),
                // not a pixel match - flagging so this isn't mistaken for parity.
                "uniform float uTemperatureKelvin;\n" +
                // The fragment stage can't share uTexMatrix with the vertex stage
                // (different default float precision = link error), so the same
                // matrix is uploaded a second time under this name.
                "uniform mat4 uUnfoldTexMatrix;\n" +
                UNFOLD_WARP_FRAGMENT_DECLS +
                MASK_FRAGMENT_DECLS +
                // A step of (x right, y down) in the picture is (x, -y) in the quad's texture coordinates (v is up there), then the
                // texture matrix turns it into the texture's own space: a direction, so no translation (w = 0).
                "#define KEY_NEIGHBOR(uv, o) texture2D(uTexture, (uv) + (uUnfoldTexMatrix * vec4((o).x, -(o).y, 0.0, 0.0)).xy)\n" +
                CHROMA_KEY_FRAGMENT_DECLS +
                GradeGl.declarations("texture2D(uTexture, at)") +
                "void main() {\n" +
                "    vec2 sampleUv = vTexCoord;\n" +
                "    if (uUnfoldActive > 0.5) {\n" +
                "        vec2 s = unfoldSourceQuadPos(vQuadPos);\n" +
                // quad y=-1 (top) samples v=1, y=+1 (bottom) samples v=0 - see QUAD_VERTICES
                "        sampleUv = (uUnfoldTexMatrix * vec4(s.x * 0.5 + 0.5, 0.5 - s.y * 0.5, 0.0, 1.0)).xy;\n" +
                "    }\n" +
                "    vec4 color = texture2D(uTexture, sampleUv);\n" +
                "    if (uKeyCount > 0) color = applyChromaKeys(color, sampleUv);\n" + // chroma keys first: the grade and masks act on what stays
                "    if (uCutoutOn > 0.5) {\n" +
                "        vec2 baseUv = vBaseUv;\n" +
                "        if (uUnfoldActive > 0.5) {\n" +
                "            vec2 s2 = unfoldSourceQuadPos(vQuadPos);\n" +
                "            baseUv = vec2(s2.x * 0.5 + 0.5, 0.5 - s2.y * 0.5);\n" +
                "        }\n" +
                "        color.a *= texture2D(uCutoutTex, (uCutoutTexMatrix * vec4(baseUv, 0.0, 1.0)).xy).r;\n" +
                "    }\n" +
                "    if (uGradeOn > 0.5) color.rgb = applyGrade(color.rgb, sampleUv, vQuadPos * 0.5 + 0.5);\n" +
                "    vec3 rgb = color.rgb;\n" +
                "    float y = dot(rgb, vec3(0.299, 0.587, 0.114));\n" +
                "    float u = dot(rgb, vec3(-0.14713, -0.28886, 0.43600));\n" +
                "    float v = dot(rgb, vec3(0.61500, -0.51499, -0.10001));\n" +
                "    float hueRad = radians(uHueDegrees);\n" +
                "    float cosH = cos(hueRad);\n" +
                "    float sinH = sin(hueRad);\n" +
                "    float u2 = (u * cosH - v * sinH) * uSaturation;\n" +
                "    float v2 = (u * sinH + v * cosH) * uSaturation;\n" +
                "    float y2 = clamp((y - 0.5) * uContrast + 0.5 + uBrightness * 0.1, 0.0, 1.0);\n" +
                "    rgb = vec3(\n" +
                "        y2 + 1.13983 * v2,\n" +
                "        y2 - 0.39465 * u2 - 0.58060 * v2,\n" +
                "        y2 + 2.03211 * u2\n" +
                "    );\n" +
                "    float tempNorm = clamp((uTemperatureKelvin - 6500.0) / 6500.0, -1.0, 1.0);\n" +
                "    rgb.r *= (1.0 + tempNorm * 0.3);\n" +
                "    rgb.b *= (1.0 - tempNorm * 0.3);\n" +
                "    gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), color.a * uOpacity * maskCoverage() * step(abs(vQuadPos.x), uCropFit.x) * step(abs(vQuadPos.y), uCropFit.y));\n" +
                "}\n";

        // Unit quad (-1,-1)..(1,1); OpenGLEdit's model matrix scales/rotates/
        // translates this into the clip's actual on-canvas position and size.
        // NOTE the flipped V: OpenGLEdit works in Y-DOWN canvas pixels (matching
        // FFmpeg's overlay), so model-space (-1,-1) lands at the TOP-left of the
        // output. SurfaceTexture's transform matrix follows the GL Y-UP
        // convention (v=1 is the top of the picture), so the top-left vertex must
        // sample v=1. Without this every clip renders upside-down.
        private static final float[] QUAD_VERTICES = {
                // x, y,      u, v
                -1f, -1f,     0f, 1f,
                 1f, -1f,     1f, 1f,
                -1f,  1f,     0f, 0f,
                 1f,  1f,     1f, 0f,
        };

        private int program;
        private int aPositionLoc;
        private int aTexCoordLoc;
        private int uTextureLoc;
        private int uTexMatrixLoc;
        private int uUnfoldTexMatrixLoc;
        private int uMvpMatrixLoc;
        private int uOpacityLoc;

        // Internal crop of the clip being drawn (set by setCrop before the draw), CropBox.window. The vertex shader turns the
        // quad's texture coordinates into the box; the fragment shader leaves out what is beside it.
        private int uCropLoc, uCropShiftLoc, uCropFitLoc;
        private float[] crop = {1f, 0f, 0f, 1f, 0f, 0f, 1f, 1f};
        /** @param videoV true for the video shader, whose v runs up (a pan down is then -v). */
        public void setCrop(OpenGLEdit.DrawCommand cmd, boolean videoV) {
            crop = cmd.cropWindow();
            if (videoV) for (int i : new int[]{1, 2, 5}) crop[i] = -crop[i];
        }
        private int uHueLoc;
        private int uSaturationLoc;
        private int uBrightnessLoc;
        private int uTemperatureLoc;
        private int uUnfoldActiveLoc;
        private int uUnfoldTopXLoc;
        private int uUnfoldBottomXLoc;
        private int uUnfoldHeightLoc;
        private int uContrastLoc;
        private int uMaskLoc;
        private int uMaskModeLoc;
        private int uKeyCountLoc, uKeyColorLoc, uKeyParamLoc, uKeyStepLoc;
        private int maskTexture;
        private int maskMode; // 0 none, 1 mask, 2 inverted: used by the NEXT drawClip only
        private int uCutoutTexLoc, uCutoutTexMatrixLoc, uCutoutOnLoc;
        private int cutoutTexture;          // the NEXT drawClip's cut-out mask video texture (external), 0 = none
        private float[] cutoutTexMatrix;
        private ChromaKey.Packed chromaKeys; // the NEXT drawClip's chroma keys, null = none

        /** Removes the key colours from the next drawClip's picture (see CHROMA_KEY_FRAGMENT_DECLS); null = none. Consumed by that draw. */
        public void setChromaKeys(ChromaKey.Packed keys) {
            chromaKeys = keys;
        }

        private final GradeGl.Program gradeProgram = new GradeGl.Program();
        private ColorGrade.Look grade;
        /** The colour grading of the next drawClip's picture; null = none. Consumed by that draw. */
        public void setGrade(ColorGrade.Look look) { grade = look; }

        /**
         * The cut-out of a video clip (Remove Background): the decoded mask video's external texture and its SurfaceTexture matrix. Its
         * grey level is the picture's alpha for the NEXT drawClip only; 0 = no cut-out.
         */
        public void setCutout(int externalTextureId, float[] texMatrix) {
            cutoutTexture = externalTextureId;
            cutoutTexMatrix = texMatrix;
        }

        /** Masks the next drawClip with this mask picture ({@link ClipMaskTextures}); 0 = no mask. Consumed by that draw. */
        public void setMask(int maskTextureId, boolean invert) {
            maskTexture = maskTextureId;
            maskMode = maskTextureId == 0 ? 0 : (invert ? 2 : 1);
        }
        private java.nio.FloatBuffer vertexBuffer;

        /** Must be called on the GL thread, once, after EGL context is current. */
        public void init() {
            program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER);
            aPositionLoc = GLES20.glGetAttribLocation(program, "aPosition");
            aTexCoordLoc = GLES20.glGetAttribLocation(program, "aTexCoord");
            uTextureLoc = GLES20.glGetUniformLocation(program, "uTexture");
            uTexMatrixLoc = GLES20.glGetUniformLocation(program, "uTexMatrix");
            uUnfoldTexMatrixLoc = GLES20.glGetUniformLocation(program, "uUnfoldTexMatrix");
            uMvpMatrixLoc = GLES20.glGetUniformLocation(program, "uMvpMatrix");
            uOpacityLoc = GLES20.glGetUniformLocation(program, "uOpacity");
            uCropLoc = GLES20.glGetUniformLocation(program, "uCrop");
            uCropShiftLoc = GLES20.glGetUniformLocation(program, "uCropShift");
            uCropFitLoc = GLES20.glGetUniformLocation(program, "uCropFit");
            uHueLoc = GLES20.glGetUniformLocation(program, "uHueDegrees");
            uSaturationLoc = GLES20.glGetUniformLocation(program, "uSaturation");
            uBrightnessLoc = GLES20.glGetUniformLocation(program, "uBrightness");
            uTemperatureLoc = GLES20.glGetUniformLocation(program, "uTemperatureKelvin");
            uUnfoldActiveLoc = GLES20.glGetUniformLocation(program, "uUnfoldActive");
            uUnfoldTopXLoc = GLES20.glGetUniformLocation(program, "uUnfoldTopX");
            uUnfoldBottomXLoc = GLES20.glGetUniformLocation(program, "uUnfoldBottomX");
            uUnfoldHeightLoc = GLES20.glGetUniformLocation(program, "uUnfoldHeight");
            uContrastLoc = GLES20.glGetUniformLocation(program, "uContrast");
            uMaskLoc = GLES20.glGetUniformLocation(program, "uMask");
            uMaskModeLoc = GLES20.glGetUniformLocation(program, "uMaskMode");
            uKeyCountLoc = GLES20.glGetUniformLocation(program, "uKeyCount");
            uKeyColorLoc = GLES20.glGetUniformLocation(program, "uKeyColor");
            uKeyParamLoc = GLES20.glGetUniformLocation(program, "uKeyParam");
            uKeyStepLoc = GLES20.glGetUniformLocation(program, "uKeyStep");
            gradeProgram.init(program);
            uCutoutTexLoc = GLES20.glGetUniformLocation(program, "uCutoutTex");
            uCutoutTexMatrixLoc = GLES20.glGetUniformLocation(program, "uCutoutTexMatrix");
            uCutoutOnLoc = GLES20.glGetUniformLocation(program, "uCutoutOn");

            java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocateDirect(QUAD_VERTICES.length * 4);
            bb.order(java.nio.ByteOrder.nativeOrder());
            vertexBuffer = bb.asFloatBuffer();
            vertexBuffer.put(QUAD_VERTICES);
            vertexBuffer.position(0);
        }

        /** Call once per output frame, before drawing any clips: sets viewport, clears, enables blending. */
        public void beginFrame(int viewportWidth, int viewportHeight) {
            GLES20.glViewport(0, 0, viewportWidth, viewportHeight);
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        }

        /** Call once per active clip, in back-to-front (track index ascending) order. */
        public void drawClip(int oesTextureId, float[] texMatrix, float[] mvpMatrix, float opacity,
                              float hueDegrees, float saturation, float brightness, float temperatureKelvin) {
            drawClip(oesTextureId, texMatrix, mvpMatrix, opacity, hueDegrees, saturation, brightness, temperatureKelvin, 1f, 1f, 1f, 1f);
        }

        /** Same as above plus the in-animation frame warp (1,1,1 = none) and contrast (1 = none) - see UNFOLD_WARP_FRAGMENT_DECLS. */
        public void drawClip(int oesTextureId, float[] texMatrix, float[] mvpMatrix, float opacity,
                              float hueDegrees, float saturation, float brightness, float temperatureKelvin,
                              float unfoldTopX, float unfoldBottomX, float unfoldHeight, float contrast) {
            GLES20.glUseProgram(program);

            vertexBuffer.position(0);
            GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);
            GLES20.glEnableVertexAttribArray(aPositionLoc);

            vertexBuffer.position(2);
            GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);
            GLES20.glEnableVertexAttribArray(aTexCoordLoc);

            GLES20.glUniformMatrix4fv(uMvpMatrixLoc, 1, false, mvpMatrix, 0);
            GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0);
            GLES20.glUniform1f(uOpacityLoc, opacity);
            GLES20.glUniform4f(uCropLoc, crop[0], crop[1], crop[2], crop[3]);
            GLES20.glUniform2f(uCropShiftLoc, crop[4], crop[5]);
            GLES20.glUniform2f(uCropFitLoc, crop[6] >= 1f ? 2f : crop[6], crop[7] >= 1f ? 2f : crop[7]);   // 2 = no edge
            GLES20.glUniform1f(uHueLoc, hueDegrees);
            GLES20.glUniform1f(uSaturationLoc, saturation);
            GLES20.glUniform1f(uBrightnessLoc, brightness);
            GLES20.glUniform1f(uTemperatureLoc, temperatureKelvin);
            GLES20.glUniformMatrix4fv(uUnfoldTexMatrixLoc, 1, false, texMatrix, 0);
            boolean unfoldActive = unfoldTopX != 1f || unfoldBottomX != 1f || unfoldHeight != 1f;
            GLES20.glUniform1f(uUnfoldActiveLoc, unfoldActive ? 1f : 0f);
            GLES20.glUniform1f(uUnfoldTopXLoc, unfoldTopX);
            GLES20.glUniform1f(uUnfoldBottomXLoc, unfoldBottomX);
            GLES20.glUniform1f(uUnfoldHeightLoc, unfoldHeight);
            GLES20.glUniform1f(uContrastLoc, contrast);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId);
            GLES20.glUniform1i(uTextureLoc, 0);
            GLES20.glUniform1i(uMaskLoc, 1);
            GLES20.glUniform1f(uMaskModeLoc, maskMode);
            if (maskMode != 0) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTexture);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            }
            maskMode = 0;
            maskTexture = 0;
            boolean cutout = cutoutTexture != 0 && cutoutTexMatrix != null;
            GLES20.glUniform1f(uCutoutOnLoc, cutout ? 1f : 0f);
            GLES20.glUniform1i(uCutoutTexLoc, 2);
            if (cutout) {
                GLES20.glUniformMatrix4fv(uCutoutTexMatrixLoc, 1, false, cutoutTexMatrix, 0);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cutoutTexture);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            } else {
                // an unbound external sampler would read black on some drivers even when never sampled: keep it bound to the picture
                GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            }
            cutoutTexture = 0;
            cutoutTexMatrix = null;
            uploadChromaKeys(chromaKeys, uKeyCountLoc, uKeyColorLoc, uKeyParamLoc, uKeyStepLoc);
            chromaKeys = null;
            gradeProgram.use(grade);
            grade = null;

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

            GLES20.glDisableVertexAttribArray(aPositionLoc);
            GLES20.glDisableVertexAttribArray(aTexCoordLoc);
        }

        private int buildProgram(String vertexSrc, String fragmentSrc) {
            int vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc);
            int fragmentShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc);

            int prog = GLES20.glCreateProgram();
            GLES20.glAttachShader(prog, vertexShader);
            GLES20.glAttachShader(prog, fragmentShader);
            GLES20.glLinkProgram(prog);

            int[] linkStatus = new int[1];
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0);
            if (linkStatus[0] == 0) {
                String log = GLES20.glGetProgramInfoLog(prog);
                GLES20.glDeleteProgram(prog);
                throw new RuntimeException("Shader program link failed: " + log);
            }
            return prog;
        }

        private int compileShader(int type, String src) {
            int shader = GLES20.glCreateShader(type);
            GLES20.glShaderSource(shader, src);
            GLES20.glCompileShader(shader);

            int[] compileStatus = new int[1];
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compileStatus, 0);
            if (compileStatus[0] == 0) {
                String log = GLES20.glGetShaderInfoLog(shader);
                GLES20.glDeleteShader(shader);
                throw new RuntimeException("Shader compile failed: " + log);
            }
            return shader;
        }
    }


    // ---- Image compositing shader -----------------------------------------------
    // Same MVP/opacity/color-grading math as TransformShader, kept as a SEPARATE
    // class rather than sharing code with it: the sampler type differs
    // (sampler2D vs samplerExternalOES are different GLSL types, so the fragment
    // shader source itself must differ), and duplicating this small amount of
    // code is a safer choice than restructuring the already-tested video path
    // while adding a new feature. Revisit if this drifts out of sync with
    // TransformShader after future color-grading changes.
    //
    // No texture-matrix uniform: that exists only to correct SurfaceTexture's
    // hardware-dependent crop/orientation quirks (MediaCodec/camera output),
    // which don't apply to a plain decoded bitmap.

    public static class ImageTransformShader {
        private static final String VERTEX_SHADER =
                "attribute vec4 aPosition;\n" +
                "attribute vec2 aTexCoord;\n" +
                "uniform mat4 uMvpMatrix;\n" +
                "uniform vec4 uCrop;\n" +            // the crop box: a 2 x 2 matrix, by rows (CropBox.window)
                "uniform vec2 uCropShift;\n" +
                "varying vec2 vTexCoord;\n" +
                UNFOLD_WARP_VERTEX_DECLS +
                "void main() {\n" +
                UNFOLD_WARP_VERTEX_BODY +
                "    gl_Position = uMvpMatrix * aPosition;\n" +
                "    vTexCoord = vec2(dot(uCrop.xy, aTexCoord - 0.5), dot(uCrop.zw, aTexCoord - 0.5)) + 0.5 + uCropShift;\n" +
                "}\n";

        private static final String FRAGMENT_SHADER =
                "precision mediump float;\n" +
                "varying vec2 vTexCoord;\n" +
                "uniform sampler2D uTexture;\n" +
                "uniform float uOpacity;\n" +
                "uniform vec2 uCropFit;\n" +        // how much of the frame the crop box takes; nothing shows beside it
                "uniform float uHueDegrees;\n" +
                "uniform float uSaturation;\n" +
                "uniform float uBrightness;\n" +
                "uniform float uTemperatureKelvin;\n" +
                UNFOLD_WARP_FRAGMENT_DECLS +
                MASK_FRAGMENT_DECLS +
                "#define KEY_NEIGHBOR(uv, o) texture2D(uTexture, (uv) + (o))\n" + // the image's v already runs down, like the step
                CHROMA_KEY_FRAGMENT_DECLS +
                GradeGl.declarations("texture2D(uTexture, at)") +
                "void main() {\n" +
                "    vec2 sampleUv = vTexCoord;\n" +
                "    if (uUnfoldActive > 0.5) {\n" +
                "        vec2 s = unfoldSourceQuadPos(vQuadPos);\n" +
                // quad y=-1 (top) samples v=0, y=+1 (bottom) samples v=1 - see QUAD_VERTICES
                "        sampleUv = vec2(s.x * 0.5 + 0.5, s.y * 0.5 + 0.5);\n" +
                "    }\n" +
                "    vec4 color = texture2D(uTexture, sampleUv);\n" +
                "    if (uKeyCount > 0) color = applyChromaKeys(color, sampleUv);\n" + // chroma keys first: the grade and masks act on what stays
                "    if (uGradeOn > 0.5) color.rgb = applyGrade(color.rgb, sampleUv, vQuadPos * 0.5 + 0.5);\n" +
                "    vec3 rgb = color.rgb;\n" +
                "    float y = dot(rgb, vec3(0.299, 0.587, 0.114));\n" +
                "    float u = dot(rgb, vec3(-0.14713, -0.28886, 0.43600));\n" +
                "    float v = dot(rgb, vec3(0.61500, -0.51499, -0.10001));\n" +
                "    float hueRad = radians(uHueDegrees);\n" +
                "    float cosH = cos(hueRad);\n" +
                "    float sinH = sin(hueRad);\n" +
                "    float u2 = (u * cosH - v * sinH) * uSaturation;\n" +
                "    float v2 = (u * sinH + v * cosH) * uSaturation;\n" +
                "    float y2 = clamp((y - 0.5) * uContrast + 0.5 + uBrightness * 0.1, 0.0, 1.0);\n" +
                "    rgb = vec3(\n" +
                "        y2 + 1.13983 * v2,\n" +
                "        y2 - 0.39465 * u2 - 0.58060 * v2,\n" +
                "        y2 + 2.03211 * u2\n" +
                "    );\n" +
                "    float tempNorm = clamp((uTemperatureKelvin - 6500.0) / 6500.0, -1.0, 1.0);\n" +
                "    rgb.r *= (1.0 + tempNorm * 0.3);\n" +
                "    rgb.b *= (1.0 - tempNorm * 0.3);\n" +
                "    gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), color.a * uOpacity * maskCoverage() * step(abs(vQuadPos.x), uCropFit.x) * step(abs(vQuadPos.y), uCropFit.y));\n" +
                "}\n";

        // NOT flipped, unlike TransformShader's quad: GLUtils.texImage2D uploads
        // the Android Bitmap's rows in order (row 0 = top of the image) directly
        // into texture memory, and GL samples v=0 as the first row supplied — so
        // v=0 already lands on the TOP of the image here, matching our Y-down
        // pixel-space model where (-1,-1) is the top-left. This is based on the
        // standard/documented behavior of GLUtils.texImage2D, not confirmed by
        // an on-device render in this session — if an image clip comes out
        // upside-down, swap this quad for TransformShader's flipped one.
        private static final float[] QUAD_VERTICES = {
                // x, y,      u, v
                -1f, -1f,     0f, 0f,
                 1f, -1f,     1f, 0f,
                -1f,  1f,     0f, 1f,
                 1f,  1f,     1f, 1f,
        };

        private int program;
        private int aPositionLoc;
        private int aTexCoordLoc;
        private int uTextureLoc;
        private int uMvpMatrixLoc;
        private int uOpacityLoc;

        // Internal crop of the clip being drawn (set by setCrop before the draw), CropBox.window. The vertex shader turns the
        // quad's texture coordinates into the box; the fragment shader leaves out what is beside it.
        private int uCropLoc, uCropShiftLoc, uCropFitLoc;
        private float[] crop = {1f, 0f, 0f, 1f, 0f, 0f, 1f, 1f};
        /** @param videoV true for the video shader, whose v runs up (a pan down is then -v). */
        public void setCrop(OpenGLEdit.DrawCommand cmd, boolean videoV) {
            crop = cmd.cropWindow();
            if (videoV) for (int i : new int[]{1, 2, 5}) crop[i] = -crop[i];
        }
        private int uHueLoc;
        private int uSaturationLoc;
        private int uBrightnessLoc;
        private int uTemperatureLoc;
        private int uUnfoldActiveLoc;
        private int uUnfoldTopXLoc;
        private int uUnfoldBottomXLoc;
        private int uUnfoldHeightLoc;
        private int uContrastLoc;
        private int uMaskLoc;
        private int uMaskModeLoc;
        private int uKeyCountLoc, uKeyColorLoc, uKeyParamLoc, uKeyStepLoc;
        private int maskTexture;
        private int maskMode; // 0 none, 1 mask, 2 inverted: used by the NEXT drawClip only
        private ChromaKey.Packed chromaKeys; // the NEXT drawClip's chroma keys, null = none

        /** Removes the key colours from the next drawClip's picture (see CHROMA_KEY_FRAGMENT_DECLS); null = none. Consumed by that draw. */
        public void setChromaKeys(ChromaKey.Packed keys) {
            chromaKeys = keys;
        }

        private final GradeGl.Program gradeProgram = new GradeGl.Program();
        private ColorGrade.Look grade;
        /** The colour grading of the next drawClip's picture; null = none. Consumed by that draw. */
        public void setGrade(ColorGrade.Look look) { grade = look; }

        /** Masks the next drawClip with this mask picture ({@link ClipMaskTextures}); 0 = no mask. Consumed by that draw. */
        public void setMask(int maskTextureId, boolean invert) {
            maskTexture = maskTextureId;
            maskMode = maskTextureId == 0 ? 0 : (invert ? 2 : 1);
        }
        private java.nio.FloatBuffer vertexBuffer;

        /** Must be called on the GL thread, once, after EGL context is current. */
        public void init() {
            program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER);
            aPositionLoc = GLES20.glGetAttribLocation(program, "aPosition");
            aTexCoordLoc = GLES20.glGetAttribLocation(program, "aTexCoord");
            uTextureLoc = GLES20.glGetUniformLocation(program, "uTexture");
            uMvpMatrixLoc = GLES20.glGetUniformLocation(program, "uMvpMatrix");
            uOpacityLoc = GLES20.glGetUniformLocation(program, "uOpacity");
            uCropLoc = GLES20.glGetUniformLocation(program, "uCrop");
            uCropShiftLoc = GLES20.glGetUniformLocation(program, "uCropShift");
            uCropFitLoc = GLES20.glGetUniformLocation(program, "uCropFit");
            uHueLoc = GLES20.glGetUniformLocation(program, "uHueDegrees");
            uSaturationLoc = GLES20.glGetUniformLocation(program, "uSaturation");
            uBrightnessLoc = GLES20.glGetUniformLocation(program, "uBrightness");
            uTemperatureLoc = GLES20.glGetUniformLocation(program, "uTemperatureKelvin");
            uUnfoldActiveLoc = GLES20.glGetUniformLocation(program, "uUnfoldActive");
            uUnfoldTopXLoc = GLES20.glGetUniformLocation(program, "uUnfoldTopX");
            uUnfoldBottomXLoc = GLES20.glGetUniformLocation(program, "uUnfoldBottomX");
            uUnfoldHeightLoc = GLES20.glGetUniformLocation(program, "uUnfoldHeight");
            uContrastLoc = GLES20.glGetUniformLocation(program, "uContrast");
            uMaskLoc = GLES20.glGetUniformLocation(program, "uMask");
            uMaskModeLoc = GLES20.glGetUniformLocation(program, "uMaskMode");
            uKeyCountLoc = GLES20.glGetUniformLocation(program, "uKeyCount");
            uKeyColorLoc = GLES20.glGetUniformLocation(program, "uKeyColor");
            uKeyParamLoc = GLES20.glGetUniformLocation(program, "uKeyParam");
            uKeyStepLoc = GLES20.glGetUniformLocation(program, "uKeyStep");
            gradeProgram.init(program);

            java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocateDirect(QUAD_VERTICES.length * 4);
            bb.order(java.nio.ByteOrder.nativeOrder());
            vertexBuffer = bb.asFloatBuffer();
            vertexBuffer.put(QUAD_VERTICES);
            vertexBuffer.position(0);
        }

        /** Call once per active image clip. Caller is responsible for beginFrame() (viewport/clear/blend) once per output frame. */
        public void drawClip(int texture2DId, float[] mvpMatrix, float opacity,
                              float hueDegrees, float saturation, float brightness, float temperatureKelvin) {
            drawClip(texture2DId, mvpMatrix, opacity, hueDegrees, saturation, brightness, temperatureKelvin, 1f, 1f, 1f, 1f);
        }

        /** Same as above plus the in-animation frame warp (1,1,1 = none) and contrast (1 = none) - see UNFOLD_WARP_FRAGMENT_DECLS. */
        public void drawClip(int texture2DId, float[] mvpMatrix, float opacity,
                              float hueDegrees, float saturation, float brightness, float temperatureKelvin,
                              float unfoldTopX, float unfoldBottomX, float unfoldHeight, float contrast) {
            GLES20.glUseProgram(program);

            vertexBuffer.position(0);
            GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);
            GLES20.glEnableVertexAttribArray(aPositionLoc);

            vertexBuffer.position(2);
            GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);
            GLES20.glEnableVertexAttribArray(aTexCoordLoc);

            GLES20.glUniformMatrix4fv(uMvpMatrixLoc, 1, false, mvpMatrix, 0);
            GLES20.glUniform1f(uOpacityLoc, opacity);
            GLES20.glUniform4f(uCropLoc, crop[0], crop[1], crop[2], crop[3]);
            GLES20.glUniform2f(uCropShiftLoc, crop[4], crop[5]);
            GLES20.glUniform2f(uCropFitLoc, crop[6] >= 1f ? 2f : crop[6], crop[7] >= 1f ? 2f : crop[7]);   // 2 = no edge
            GLES20.glUniform1f(uHueLoc, hueDegrees);
            GLES20.glUniform1f(uSaturationLoc, saturation);
            GLES20.glUniform1f(uBrightnessLoc, brightness);
            GLES20.glUniform1f(uTemperatureLoc, temperatureKelvin);
            boolean unfoldActive = unfoldTopX != 1f || unfoldBottomX != 1f || unfoldHeight != 1f;
            GLES20.glUniform1f(uUnfoldActiveLoc, unfoldActive ? 1f : 0f);
            GLES20.glUniform1f(uUnfoldTopXLoc, unfoldTopX);
            GLES20.glUniform1f(uUnfoldBottomXLoc, unfoldBottomX);
            GLES20.glUniform1f(uUnfoldHeightLoc, unfoldHeight);
            GLES20.glUniform1f(uContrastLoc, contrast);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture2DId);
            GLES20.glUniform1i(uTextureLoc, 0);
            GLES20.glUniform1i(uMaskLoc, 1);
            GLES20.glUniform1f(uMaskModeLoc, maskMode);
            if (maskMode != 0) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTexture);
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            }
            maskMode = 0;
            maskTexture = 0;
            uploadChromaKeys(chromaKeys, uKeyCountLoc, uKeyColorLoc, uKeyParamLoc, uKeyStepLoc);
            chromaKeys = null;
            gradeProgram.use(grade);
            grade = null;

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

            GLES20.glDisableVertexAttribArray(aPositionLoc);
            GLES20.glDisableVertexAttribArray(aTexCoordLoc);
        }

        private int buildProgram(String vertexSrc, String fragmentSrc) {
            int vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc);
            int fragmentShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc);

            int prog = GLES20.glCreateProgram();
            GLES20.glAttachShader(prog, vertexShader);
            GLES20.glAttachShader(prog, fragmentShader);
            GLES20.glLinkProgram(prog);

            int[] linkStatus = new int[1];
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0);
            if (linkStatus[0] == 0) {
                String log = GLES20.glGetProgramInfoLog(prog);
                GLES20.glDeleteProgram(prog);
                throw new RuntimeException("Shader program link failed: " + log);
            }
            return prog;
        }

        private int compileShader(int type, String src) {
            int shader = GLES20.glCreateShader(type);
            GLES20.glShaderSource(shader, src);
            GLES20.glCompileShader(shader);

            int[] compileStatus = new int[1];
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compileStatus, 0);
            if (compileStatus[0] == 0) {
                String log = GLES20.glGetShaderInfoLog(shader);
                GLES20.glDeleteShader(shader);
                throw new RuntimeException("Shader compile failed: " + log);
            }
            return shader;
        }
    }


    // ---- Offscreen FBO target: one clip's full-canvas transparent layer ---------
    // Needed for transitions: FFmpeg's xfade blends two FULL-CANVAS renders (each
    // clip already scaled/rotated/positioned/color-graded, composited onto a
    // transparent canvas-sized background), not two raw clip textures at a shared
    // position (see PLAN.md decisions log). So each side of a transition gets
    // rendered here first, then TransitionBlendShader blends the two results.
    // FBOs don't need their own EGLSurface/eglMakeCurrent - glBindFramebuffer is
    // enough to redirect drawing within the SAME EGL context, and binding 0
    // afterward returns to whichever EGLSurface is still current (the encoder's).

    public class OffscreenTarget {
        private int framebufferId = -1;
        private int textureId = -1;
        private int width, height;

        /** Must be called on the GL thread. */
        public void create(int width, int height) {
            this.width = width;
            this.height = height;

            int[] tex = new int[1];
            GLES20.glGenTextures(1, tex, 0);
            textureId = tex[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

            int[] fb = new int[1];
            GLES20.glGenFramebuffers(1, fb, 0);
            framebufferId = fb[0];
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebufferId);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, textureId, 0);

            int status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
            if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                throw new RuntimeException("Offscreen framebuffer incomplete: 0x" + Integer.toHexString(status));
            }
        }

        /** Redirects drawing here (still the same EGL context — no eglMakeCurrent). */
        public void bindForDrawing() {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebufferId);
            GLES20.glViewport(0, 0, width, height);
        }

        /** Transparent, not opaque black — this is a layer to be blended, not a final frame. */
        public void clearTransparent() {
            GLES20.glClearColor(0f, 0f, 0f, 0f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        }

        public int getTextureId() {
            return textureId;
        }

        public int getFramebufferId() {
            return framebufferId;
        }

        /** Must be called on the GL thread. */
        public void release() {
            if (framebufferId != -1) {
                GLES20.glDeleteFramebuffers(1, new int[]{framebufferId}, 0);
                framebufferId = -1;
            }
            if (textureId != -1) {
                GLES20.glDeleteTextures(1, new int[]{textureId}, 0);
                textureId = -1;
            }
        }
    }


    // ---- Transition blend: combines two full-canvas layers into the final frame -
    // Fullscreen quad (no MVP — both inputs are already canvas-sized and
    // pre-positioned), sampling two plain 2D textures. Style IDs match
    // styleToId() below, which must stay in sync with
    // OpenGLEdit.SUPPORTED_TRANSITION_STYLES.

    public static class TransitionBlendShader {
        public static final int STYLE_FADE = 0;
        public static final int STYLE_WIPE_LEFT = 1;
        public static final int STYLE_WIPE_RIGHT = 2;
        public static final int STYLE_SLIDE_LEFT = 3;
        public static final int STYLE_SLIDE_RIGHT = 4;
        public static final int STYLE_SLIDE_UP = 5;
        public static final int STYLE_SLIDE_DOWN = 6;

        public static int styleToId(String style) {
            switch (style) {
                case "fade": case "dissolve": return STYLE_FADE; // dissolve approximated as a fade — see OpenGLEdit's SUPPORTED_TRANSITION_STYLES comment
                case "wipeleft": return STYLE_WIPE_LEFT;
                case "wiperight": return STYLE_WIPE_RIGHT;
                case "slideleft": return STYLE_SLIDE_LEFT;
                case "slideright": return STYLE_SLIDE_RIGHT;
                case "slideup": return STYLE_SLIDE_UP;
                case "slidedown": return STYLE_SLIDE_DOWN;
                default: return STYLE_FADE; // shouldn't happen — caller filters to SUPPORTED_TRANSITION_STYLES first
            }
        }

        private static final String VERTEX_SHADER =
                "attribute vec4 aPosition;\n" +
                "attribute vec2 aTexCoord;\n" +
                "varying vec2 vTexCoord;\n" +
                "void main() {\n" +
                "    gl_Position = aPosition;\n" +
                "    vTexCoord = aTexCoord;\n" +
                "}\n";

        // wipeleft/right sweep direction and slide direction are a best-effort
        // match to FFmpeg's xfade of the same name — not re-verified pixel-for-
        // pixel against an FFmpeg export in this session. If a direction looks
        // reversed compared to FFmpeg's output, swap the comparison/offset sign
        // for that style here.
        private static final String FRAGMENT_SHADER =
                "precision mediump float;\n" +
                "varying vec2 vTexCoord;\n" +
                "uniform sampler2D uTextureA;\n" +
                "uniform sampler2D uTextureB;\n" +
                "uniform float uProgress;\n" +
                "uniform int uStyle;\n" +
                "void main() {\n" +
                "    vec4 result;\n" +
                "    if (uStyle == 1) {\n" + // wipeleft: B revealed from the right edge moving left
                "        result = (vTexCoord.x > 1.0 - uProgress) ? texture2D(uTextureB, vTexCoord) : texture2D(uTextureA, vTexCoord);\n" +
                "    } else if (uStyle == 2) {\n" + // wiperight: B revealed from the left edge moving right
                "        result = (vTexCoord.x < uProgress) ? texture2D(uTextureB, vTexCoord) : texture2D(uTextureA, vTexCoord);\n" +
                "    } else if (uStyle == 3 || uStyle == 4 || uStyle == 5 || uStyle == 6) {\n" +
                // Push-slide: both layers move together as one strip; whichever
                // offset lands in [0,1] this pixel is the one shown, the other
                // is skipped entirely (not sampled) rather than clamped, so
                // there's no smeared/stretched edge.
                "        vec2 axis = (uStyle == 3) ? vec2(1.0, 0.0) : (uStyle == 4) ? vec2(-1.0, 0.0) : (uStyle == 5) ? vec2(0.0, 1.0) : vec2(0.0, -1.0);\n" +
                "        vec2 uvA = vTexCoord + axis * uProgress;\n" +
                "        vec2 uvB = vTexCoord - axis * (1.0 - uProgress);\n" +
                "        bool inA = uvA.x >= 0.0 && uvA.x <= 1.0 && uvA.y >= 0.0 && uvA.y <= 1.0;\n" +
                "        result = inA ? texture2D(uTextureA, uvA) : texture2D(uTextureB, uvB);\n" +
                "    } else {\n" + // fade / dissolve
                "        result = mix(texture2D(uTextureA, vTexCoord), texture2D(uTextureB, vTexCoord), uProgress);\n" +
                "    }\n" +
                "    gl_FragColor = result;\n" +
                "}\n";

        // Same (non-flipped) convention as ImageTransformShader: FBO color
        // attachments are plain 2D textures like a decoded bitmap, not
        // SurfaceTexture/OES ones — see the comment above exportTimeline's
        // transition handling for the full reasoning.
        private static final float[] QUAD_VERTICES = {
                -1f, -1f,     0f, 0f,
                 1f, -1f,     1f, 0f,
                -1f,  1f,     0f, 1f,
                 1f,  1f,     1f, 1f,
        };

        private int program;
        private int aPositionLoc, aTexCoordLoc, uTextureALoc, uTextureBLoc, uProgressLoc, uStyleLoc;
        private java.nio.FloatBuffer vertexBuffer;

        /** Must be called on the GL thread, once, after EGL context is current. */
        public void init() {
            program = buildSharedProgram(VERTEX_SHADER, FRAGMENT_SHADER);
            aPositionLoc = GLES20.glGetAttribLocation(program, "aPosition");
            aTexCoordLoc = GLES20.glGetAttribLocation(program, "aTexCoord");
            uTextureALoc = GLES20.glGetUniformLocation(program, "uTextureA");
            uTextureBLoc = GLES20.glGetUniformLocation(program, "uTextureB");
            uProgressLoc = GLES20.glGetUniformLocation(program, "uProgress");
            uStyleLoc = GLES20.glGetUniformLocation(program, "uStyle");

            java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocateDirect(QUAD_VERTICES.length * 4);
            bb.order(java.nio.ByteOrder.nativeOrder());
            vertexBuffer = bb.asFloatBuffer();
            vertexBuffer.put(QUAD_VERTICES);
            vertexBuffer.position(0);
        }

        /** Draws into whatever framebuffer is currently bound (the caller sets viewport/clear beforehand). */
        public void draw(int textureAId, int textureBId, float progress, int styleId) {
            GLES20.glUseProgram(program);

            vertexBuffer.position(0);
            GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);
            GLES20.glEnableVertexAttribArray(aPositionLoc);

            vertexBuffer.position(2);
            GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);
            GLES20.glEnableVertexAttribArray(aTexCoordLoc);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureAId);
            GLES20.glUniform1i(uTextureALoc, 0);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureBId);
            GLES20.glUniform1i(uTextureBLoc, 1);

            GLES20.glUniform1f(uProgressLoc, progress);
            GLES20.glUniform1i(uStyleLoc, styleId);

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

            GLES20.glDisableVertexAttribArray(aPositionLoc);
            GLES20.glDisableVertexAttribArray(aTexCoordLoc);
        }

        private int buildSharedProgram(String vertexSrc, String fragmentSrc) {
            int vertexShader = compileSharedShader(GLES20.GL_VERTEX_SHADER, vertexSrc);
            int fragmentShader = compileSharedShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc);

            int prog = GLES20.glCreateProgram();
            GLES20.glAttachShader(prog, vertexShader);
            GLES20.glAttachShader(prog, fragmentShader);
            GLES20.glLinkProgram(prog);

            int[] linkStatus = new int[1];
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0);
            if (linkStatus[0] == 0) {
                String log = GLES20.glGetProgramInfoLog(prog);
                GLES20.glDeleteProgram(prog);
                throw new RuntimeException("Shader program link failed: " + log);
            }
            return prog;
        }

        private int compileSharedShader(int type, String src) {
            int shader = GLES20.glCreateShader(type);
            GLES20.glShaderSource(shader, src);
            GLES20.glCompileShader(shader);

            int[] compileStatus = new int[1];
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compileStatus, 0);
            if (compileStatus[0] == 0) {
                String log = GLES20.glGetShaderInfoLog(shader);
                GLES20.glDeleteShader(shader);
                throw new RuntimeException("Shader compile failed: " + log);
            }
            return shader;
        }
    }


    // ---- in-animation blur -------------------------------------------
    // Two-pass separable Gaussian blur (sigma in output pixels), reusing the same offscreen-FBO idea as
    // transitions: render the clip once into a full-canvas texture, then a
    // horizontal blur pass, then a vertical blur pass composited onto the real
    // target. Fixed 17-tap kernel per pass (compile-time bounded — no unbounded
    // shader loops, matching the safety stance from the community-shader
    // discussion) with TAP SPACING scaled by uSigmaPixels, so one compiled
    // shader covers the whole 0..peak blur range instead of needing a shader
    // per sigma. Measured against an ideal Gaussian at 1080p-class sizes (sigma 27..48 px)
    // the single pass is within ~1.5/255 RMS in the interior, so no multi-pass is needed.

    public static class GaussianBlurShader {
        private static final String VERTEX_SHADER =
                "attribute vec4 aPosition;\n" +
                "attribute vec2 aTexCoord;\n" +
                "varying vec2 vTexCoord;\n" +
                "void main() {\n" +
                "    gl_Position = aPosition;\n" +
                "    vTexCoord = aTexCoord;\n" +
                "}\n";

        // Separable Gaussian, applied along uDirection only - call once with direction=(1,0),
        // then again on its output with direction=(0,1). 17 taps (centre + 8 per side) spaced
        // sigma/3 apart, so the kernel spans +-8 taps = +-2.67 sigma: the weights below are
        // exp(-i^2/18) normalised (9 distinct values, sum of all 17 taps = 1) and give a true
        // Gaussian of standard deviation uSigmaPixels for ANY sigma, from one compiled shader.
        private static final String FRAGMENT_SHADER =
                "precision mediump float;\n" +
                "varying vec2 vTexCoord;\n" +
                "uniform sampler2D uTexture;\n" +
                "uniform vec2 uDirection;\n" + // (1,0) horizontal pass, (0,1) vertical pass
                "uniform vec2 uTexelSize;\n" + // 1/width, 1/height
                "uniform float uSigmaPixels;\n" +
                "void main() {\n" +
                "    vec2 step = uDirection * uTexelSize * (uSigmaPixels / 3.0);\n" +
                "    vec4 sum = texture2D(uTexture, vTexCoord) * 0.133571;\n" +
                "    sum += (texture2D(uTexture, vTexCoord + step * 1.0) + texture2D(uTexture, vTexCoord - step * 1.0)) * 0.126353;\n" +
                "    sum += (texture2D(uTexture, vTexCoord + step * 2.0) + texture2D(uTexture, vTexCoord - step * 2.0)) * 0.106955;\n" +
                "    sum += (texture2D(uTexture, vTexCoord + step * 3.0) + texture2D(uTexture, vTexCoord - step * 3.0)) * 0.081015;\n" +
                "    sum += (texture2D(uTexture, vTexCoord + step * 4.0) + texture2D(uTexture, vTexCoord - step * 4.0)) * 0.054913;\n" +
                "    sum += (texture2D(uTexture, vTexCoord + step * 5.0) + texture2D(uTexture, vTexCoord - step * 5.0)) * 0.033306;\n" +
                "    sum += (texture2D(uTexture, vTexCoord + step * 6.0) + texture2D(uTexture, vTexCoord - step * 6.0)) * 0.018077;\n" +
                "    sum += (texture2D(uTexture, vTexCoord + step * 7.0) + texture2D(uTexture, vTexCoord - step * 7.0)) * 0.008779;\n" +
                "    sum += (texture2D(uTexture, vTexCoord + step * 8.0) + texture2D(uTexture, vTexCoord - step * 8.0)) * 0.003816;\n" +
                "    gl_FragColor = sum;\n" +
                "}\n";

        // Same (non-flipped) convention as ImageTransformShader/TransitionBlendShader:
        // this always samples a plain-2D FBO texture, never a SurfaceTexture/OES one.
        private static final float[] QUAD_VERTICES = {
                -1f, -1f,     0f, 0f,
                 1f, -1f,     1f, 0f,
                -1f,  1f,     0f, 1f,
                 1f,  1f,     1f, 1f,
        };

        private int program;
        private int aPositionLoc, aTexCoordLoc, uTextureLoc, uDirectionLoc, uTexelSizeLoc, uSigmaLoc;
        private java.nio.FloatBuffer vertexBuffer;

        public void init() {
            program = buildSharedProgram(VERTEX_SHADER, FRAGMENT_SHADER);
            aPositionLoc = GLES20.glGetAttribLocation(program, "aPosition");
            aTexCoordLoc = GLES20.glGetAttribLocation(program, "aTexCoord");
            uTextureLoc = GLES20.glGetUniformLocation(program, "uTexture");
            uDirectionLoc = GLES20.glGetUniformLocation(program, "uDirection");
            uTexelSizeLoc = GLES20.glGetUniformLocation(program, "uTexelSize");
            uSigmaLoc = GLES20.glGetUniformLocation(program, "uSigmaPixels");

            java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocateDirect(QUAD_VERTICES.length * 4);
            bb.order(java.nio.ByteOrder.nativeOrder());
            vertexBuffer = bb.asFloatBuffer();
            vertexBuffer.put(QUAD_VERTICES);
            vertexBuffer.position(0);
        }

        /** Draws into whatever framebuffer is currently bound. */
        public void draw(int textureId, float dirX, float dirY, int textureWidth, int textureHeight, float sigmaPixels) {
            GLES20.glUseProgram(program);

            vertexBuffer.position(0);
            GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);
            GLES20.glEnableVertexAttribArray(aPositionLoc);

            vertexBuffer.position(2);
            GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);
            GLES20.glEnableVertexAttribArray(aTexCoordLoc);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
            GLES20.glUniform1i(uTextureLoc, 0);
            GLES20.glUniform2f(uDirectionLoc, dirX, dirY);
            GLES20.glUniform2f(uTexelSizeLoc, 1f / textureWidth, 1f / textureHeight);
            GLES20.glUniform1f(uSigmaLoc, sigmaPixels);

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

            GLES20.glDisableVertexAttribArray(aPositionLoc);
            GLES20.glDisableVertexAttribArray(aTexCoordLoc);
        }

        private int buildSharedProgram(String vertexSrc, String fragmentSrc) {
            int vertexShader = compileSharedShader(GLES20.GL_VERTEX_SHADER, vertexSrc);
            int fragmentShader = compileSharedShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc);

            int prog = GLES20.glCreateProgram();
            GLES20.glAttachShader(prog, vertexShader);
            GLES20.glAttachShader(prog, fragmentShader);
            GLES20.glLinkProgram(prog);

            int[] linkStatus = new int[1];
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0);
            if (linkStatus[0] == 0) {
                String log = GLES20.glGetProgramInfoLog(prog);
                GLES20.glDeleteProgram(prog);
                throw new RuntimeException("Shader program link failed: " + log);
            }
            return prog;
        }

        private int compileSharedShader(int type, String src) {
            int shader = GLES20.glCreateShader(type);
            GLES20.glShaderSource(shader, src);
            GLES20.glCompileShader(shader);

            int[] compileStatus = new int[1];
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compileStatus, 0);
            if (compileStatus[0] == 0) {
                String log = GLES20.glGetShaderInfoLog(shader);
                GLES20.glDeleteShader(shader);
                throw new RuntimeException("Shader compile failed: " + log);
            }
            return shader;
        }
    }


    // ---- whole-picture effects (data-driven transition channels) -------------------
    // One pass over a canvas-sized layer that already holds the finished clip (transform, colour, warp applied):
    // exposure, edge fill, edge slide, horizontal squeeze and motion blur, in the order the iOS compositor applies
    // them (fill -> slide -> squeeze -> streak, then the Gaussian blur as a separate pass). Done as ONE inverse mapping:
    // for every output pixel work out where in the layer it comes from, clamping to the picture's box at every step,
    // which is what Core Image's clampedToExtent / cropped(to:) do. Fixed tap count (at most 31), no unbounded loops.
    // Texture space: u right, v UP (the layers are rendered with the canvas top at v = 1, same as GaussianBlurShader).
    // With fx == null it is an identity copy, which is how the layer gets onto the frame when only blur is wanted.

    public static class PostFxShader {
        private static final int MAX_TAPS = 31;

        private static final String VERTEX_SHADER =
                "attribute vec4 aPosition;\n" +
                "attribute vec2 aTexCoord;\n" +
                "varying vec2 vTexCoord;\n" +
                "void main() {\n" +
                "    gl_Position = aPosition;\n" +
                "    vTexCoord = aTexCoord;\n" +
                "}\n";

        // pictureAt(uv): the layer with every effect above applied; main() is added below, with or without the shape stage.
        private static final String PICTURE =
                "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
                "precision highp float;\n" +
                "#else\n" +
                "precision mediump float;\n" +
                "#endif\n" +
                "varying vec2 vTexCoord;\n" +
                "uniform sampler2D uTexture;\n" +
                "uniform float uExposure;\n" +
                "uniform float uRedTint;\n" +    // red cast: lifts red, cuts green / blue
                "uniform float uWhiteMix;\n" +   // wash-out toward white
                "uniform vec4 uBox;\n" +        // the picture's own bounding box (minU, minV, maxU, maxV), inside the canvas
                "uniform float uEdgeFill;\n" +  // 1: the picture's edge pixels cover the whole canvas
                "uniform vec2 uSlide;\n" +      // picture offset in canvas fractions (+u right, +v up)
                "uniform float uSqueeze;\n" +   // horizontal squeeze, 1 = none
                "uniform float uAnchor;\n" +    // 0 = squeeze toward the box's left edge, 1 = right edge
                "uniform vec2 uStreak;\n" +     // half-length of the motion-blur line (du, dv)
                "uniform float uTaps;\n" +      // samples along the streak, 1 = none
                "uniform vec2 uHalfTexel;\n" +
                "uniform vec2 uPixel;\n" +      // pixelate: block size in u / v, 0 = none
                "uniform vec2 uPixelOrigin;\n" + // where the block grid starts: the picture's box corner
                "vec2 clampTo(vec2 p, vec4 box) { return clamp(p, box.xy, box.zw); }\n" +
                "vec4 pictureAt(vec2 p) {\n" +
                "    vec4 box1 = uEdgeFill > 0.5 ? vec4(0.0, 0.0, 1.0, 1.0) : uBox;\n" +
                // cropped(to: box): nothing outside the picture's box (the whole canvas with edge fill)
                "    if (p.x < box1.x || p.y < box1.y || p.x > box1.z || p.y > box1.w) return vec4(0.0);\n" +
                "    float anchorU = box1.x + uAnchor * (box1.z - box1.x);\n" +
                "    float n = max(uTaps, 1.0);\n" +
                "    vec4 sum = vec4(0.0);\n" +
                "    for (int i = 0; i < " + MAX_TAPS + "; i++) {\n" +
                "        if (float(i) >= n) break;\n" +
                "        float k = n > 1.0 ? (float(i) / (n - 1.0) - 0.5) * 2.0 : 0.0;\n" +
                "        vec2 r = clampTo(p + uStreak * k, box1);\n" +                          // streak (clamped to the extent)
                "        vec2 q = vec2(anchorU + (r.x - anchorU) / max(uSqueeze, 0.02), r.y);\n" + // inverse squeeze
                "        q = clampTo(q, box1);\n" +
                "        vec2 u = clampTo(q - uSlide, box1);\n" +                               // inverse slide
                "        if (uPixel.x > 0.0) u = clampTo((floor((u - uPixelOrigin) / uPixel) + 0.5) * uPixel + uPixelOrigin, box1);\n" + // pixelate
                "        vec2 v = uEdgeFill > 0.5 ? clamp(u, uBox.xy + uHalfTexel, uBox.zw - uHalfTexel) : u;\n" + // edge fill
                "        sum += texture2D(uTexture, v);\n" +
                "    }\n" +
                "    sum /= n;\n" +
                // iOS ClipCompositor.colorAdjusted: exposure x (1 + 0.15 tint | 1 - 0.6 tint), then toward white by the alpha.
                "    vec3 rgbOut = sum.rgb * uExposure * vec3(1.0 + 0.15 * uRedTint, 1.0 - 0.6 * uRedTint, 1.0 - 0.6 * uRedTint);\n" +
                "    rgbOut = rgbOut * (1.0 - uWhiteMix) + vec3(uWhiteMix) * sum.a;\n" +
                "    return vec4(rgbOut, sum.a);\n" +
                "}\n";
        private static final String FRAGMENT_SHADER = PICTURE + "void main() { gl_FragColor = pictureAt(vTexCoord); }\n";
        /** The same with the shape stage (ShapeFx) around it: its own program, built the first time a style needs it. */
        private static final String SHAPE_FRAGMENT_SHADER = PICTURE + ShapeFx.GLSL + "void main() { gl_FragColor = shapeAt(vTexCoord); }\n";

        private static final float[] QUAD_VERTICES = {
                -1f, -1f,     0f, 0f,
                 1f, -1f,     1f, 0f,
                -1f,  1f,     0f, 1f,
                 1f,  1f,     1f, 1f,
        };

        private int program, uShapeLoc = -1;
        private PostFxShader shaped;        // the shape variant; null until needed
        private boolean shapeBroken;        // it would not compile on this GPU: shapes are left out, everything else still draws
        private int aPositionLoc, aTexCoordLoc, uTextureLoc, uExposureLoc, uBoxLoc, uEdgeFillLoc, uSlideLoc,
                uSqueezeLoc, uAnchorLoc, uStreakLoc, uTapsLoc, uHalfTexelLoc, uRedTintLoc, uWhiteMixLoc, uPixelLoc, uPixelOriginLoc;
        private java.nio.FloatBuffer vertexBuffer;

        public void init() { init(FRAGMENT_SHADER); }

        private void init(String fragmentShader) {
            program = buildSharedProgram(VERTEX_SHADER, fragmentShader);
            uShapeLoc = GLES20.glGetUniformLocation(program, "uShape[0]");
            aPositionLoc = GLES20.glGetAttribLocation(program, "aPosition");
            aTexCoordLoc = GLES20.glGetAttribLocation(program, "aTexCoord");
            uTextureLoc = GLES20.glGetUniformLocation(program, "uTexture");
            uExposureLoc = GLES20.glGetUniformLocation(program, "uExposure");
            uRedTintLoc = GLES20.glGetUniformLocation(program, "uRedTint");
            uWhiteMixLoc = GLES20.glGetUniformLocation(program, "uWhiteMix");
            uBoxLoc = GLES20.glGetUniformLocation(program, "uBox");
            uEdgeFillLoc = GLES20.glGetUniformLocation(program, "uEdgeFill");
            uSlideLoc = GLES20.glGetUniformLocation(program, "uSlide");
            uSqueezeLoc = GLES20.glGetUniformLocation(program, "uSqueeze");
            uAnchorLoc = GLES20.glGetUniformLocation(program, "uAnchor");
            uStreakLoc = GLES20.glGetUniformLocation(program, "uStreak");
            uTapsLoc = GLES20.glGetUniformLocation(program, "uTaps");
            uHalfTexelLoc = GLES20.glGetUniformLocation(program, "uHalfTexel");
            uPixelLoc = GLES20.glGetUniformLocation(program, "uPixel");
            uPixelOriginLoc = GLES20.glGetUniformLocation(program, "uPixelOrigin");

            java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocateDirect(QUAD_VERTICES.length * 4);
            bb.order(java.nio.ByteOrder.nativeOrder());
            vertexBuffer = bb.asFloatBuffer();
            vertexBuffer.put(QUAD_VERTICES);
            vertexBuffer.position(0);
        }

        /** Draws the layer into whatever framebuffer is currently bound. {@code fx} null = plain copy. */
        public void draw(int textureId, OpenGLEdit.PostFx fx, int targetWidth, int targetHeight) {
            if (fx != null && fx.shape != null && uShapeLoc < 0 && !shapeBroken) {
                try {
                    if (shaped == null) {
                        PostFxShader made = new PostFxShader();
                        made.init(SHAPE_FRAGMENT_SHADER);
                        shaped = made;
                    }
                    shaped.draw(textureId, fx, targetWidth, targetHeight);
                    return;
                } catch (RuntimeException e) {
                    shapeBroken = true;
                    android.util.Log.w("PostFxShader", "Shape effects are switched off on this GPU: " + e.getMessage());
                }
            }
            GLES20.glUseProgram(program);
            if (uShapeLoc >= 0 && fx != null && fx.shape != null) GLES20.glUniform4fv(uShapeLoc, ShapeFx.VECTORS, fx.shape, 0);

            vertexBuffer.position(0);
            GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);
            GLES20.glEnableVertexAttribArray(aPositionLoc);
            vertexBuffer.position(2);
            GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer);
            GLES20.glEnableVertexAttribArray(aTexCoordLoc);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId);
            GLES20.glUniform1i(uTextureLoc, 0);
            GLES20.glUniform2f(uHalfTexelLoc, 0.5f / targetWidth, 0.5f / targetHeight);

            if (fx == null) {
                GLES20.glUniform1f(uExposureLoc, 1f);
                GLES20.glUniform1f(uRedTintLoc, 0f);
                GLES20.glUniform1f(uWhiteMixLoc, 0f);
                GLES20.glUniform4f(uBoxLoc, 0f, 0f, 1f, 1f);
                GLES20.glUniform1f(uEdgeFillLoc, 0f);
                GLES20.glUniform2f(uSlideLoc, 0f, 0f);
                GLES20.glUniform1f(uSqueezeLoc, 1f);
                GLES20.glUniform1f(uAnchorLoc, 0.5f);
                GLES20.glUniform2f(uStreakLoc, 0f, 0f);
                GLES20.glUniform1f(uTapsLoc, 1f);
                GLES20.glUniform2f(uPixelLoc, 0f, 0f);
                GLES20.glUniform2f(uPixelOriginLoc, 0f, 0f);
            } else {
                // The box can poke out of the canvas (a clip bigger than the frame); the layer only holds the canvas.
                float minU = Math.max(0f, fx.boxMinU), minV = Math.max(0f, fx.boxMinV);
                float maxU = Math.min(1f, fx.boxMaxU), maxV = Math.min(1f, fx.boxMaxV);
                GLES20.glUniform1f(uExposureLoc, fx.exposure);
                GLES20.glUniform1f(uRedTintLoc, fx.redTint);
                GLES20.glUniform1f(uWhiteMixLoc, fx.whiteMix);
                GLES20.glUniform4f(uBoxLoc, minU, minV, Math.max(minU, maxU), Math.max(minV, maxV));
                GLES20.glUniform1f(uEdgeFillLoc, fx.edgeFill ? 1f : 0f);
                GLES20.glUniform2f(uSlideLoc, fx.slideU, fx.slideV);
                GLES20.glUniform1f(uSqueezeLoc, fx.squeezeX);
                GLES20.glUniform1f(uAnchorLoc, fx.squeezeAnchor);
                GLES20.glUniform2f(uStreakLoc, fx.streakU, fx.streakV);
                GLES20.glUniform1f(uTapsLoc, tapsFor(fx.streakLengthFraction * targetWidth));
                GLES20.glUniform2f(uPixelLoc, fx.pixelU, fx.pixelV);
                GLES20.glUniform2f(uPixelOriginLoc, fx.boxMinU, fx.boxMinV);
            }

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

            GLES20.glDisableVertexAttribArray(aPositionLoc);
            GLES20.glDisableVertexAttribArray(aTexCoordLoc);
        }

        /** Odd tap count for a streak of this many pixels: about one tap per 1.5 px, 1 when there is no streak. */
        static float tapsFor(float streakLengthPixels) {
            if (streakLengthPixels < 1.5f) return 1f;
            int taps = (int) (streakLengthPixels / 1.5f) | 1;
            return Math.max(3, Math.min(MAX_TAPS, taps));
        }

        private int buildSharedProgram(String vertexSrc, String fragmentSrc) {
            int vertexShader = compileSharedShader(GLES20.GL_VERTEX_SHADER, vertexSrc);
            int fragmentShader = compileSharedShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc);

            int prog = GLES20.glCreateProgram();
            GLES20.glAttachShader(prog, vertexShader);
            GLES20.glAttachShader(prog, fragmentShader);
            GLES20.glLinkProgram(prog);

            int[] linkStatus = new int[1];
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0);
            if (linkStatus[0] == 0) {
                String log = GLES20.glGetProgramInfoLog(prog);
                GLES20.glDeleteProgram(prog);
                throw new RuntimeException("Shader program link failed: " + log);
            }
            return prog;
        }

        private int compileSharedShader(int type, String src) {
            int shader = GLES20.glCreateShader(type);
            GLES20.glShaderSource(shader, src);
            GLES20.glCompileShader(shader);

            int[] compileStatus = new int[1];
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compileStatus, 0);
            if (compileStatus[0] == 0) {
                String log = GLES20.glGetShaderInfoLog(shader);
                GLES20.glDeleteShader(shader);
                throw new RuntimeException("Shader compile failed: " + log);
            }
            return shader;
        }
    }


    // ---- Step 4: multi-clip/multi-track timeline export ------------------------

    /**
     * Full timeline export: walks every output frame via OpenGLEdit, opening/
     * closing each clip's ClipFrameSource lazily (only while that clip is
     * actually active - clips don't overlap within a track, so once a clip
     * drops out of the active set it's done and its decoder is released
     * immediately rather than held for the rest of the export).
     *
     * What is (not) reproduced is defined by OpenGLEdit - see its capability
     * flags. Audio is not handled here (see PLAN.md: audio stays on FFmpeg).
     *
     * @param listener optional; receives log lines and frame progress
     */
    /**
     * @param reversedClipPaths maps a reversed clip to the pre-rendered,
     *        already-reversed intermediate file OpenGLEditNative should decode
     *        for it instead of its original source (see PLAN.md - MediaCodec
     *        can't decode backward, so this is built by an FFmpeg pre-pass
     *        before this method runs). Clips not in the map use their normal
     *        source path regardless of isReverse() - pass an empty map, never
     *        null, if there are none.
     * @param stretchToFull matches VideoSettings.isStretchToFull(): use the
     *        output canvas size instead of each clip's own size as the base
     *        for its Scale - see OpenGLEdit.buildClipMvp.
     */
    public void exportTimeline(EditingActivity.Timeline timeline, OpenGLEdit edit, String projectPath,
                                int width, int height, int bitrate, int frameRate, String outputPath,
                                java.util.Map<EditingActivity.Clip, String> reversedClipPaths, boolean stretchToFull,
                                ExportListener listener) {
        OpenGLEdit.textMeasurer = TextRasterizer::measure;
        OpenGLEdit.textUnitProvider = TextRasterizer::units;
        TextRasterizer.setFontRoot(projectPath);
        TextRasterizer.setCanvasWidth(width); // text wraps at a fraction of the canvas width
        prepareClipAnimations(timeline, listener);
        runOnGlThreadAndWait(() -> {
            java.util.Map<EditingActivity.Clip, ClipFrameSource> activeSources = new java.util.IdentityHashMap<>();
            java.util.Map<EditingActivity.Clip, ImageFrameSource> activeImageSources = new java.util.IdentityHashMap<>();
            java.util.Set<EditingActivity.Clip> reportedNoFrame =
                    java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            TransformShader shader = new TransformShader();
            ImageTransformShader imageShader = new ImageTransformShader();
            // Transitions only: two full-canvas layers, one per side, blended by
            // TransitionBlendShader. Created lazily below only if this timeline
            // actually uses a supported transition, so a project with none pays
            // no extra memory/setup cost for them.
            OffscreenTarget transitionLayerA = null;
            OffscreenTarget transitionLayerB = null;
            TransitionBlendShader blendShader = null;
            // in-animation blur only: lazily created the first time any
            // clip actually needs it, same pattern as the transition layers above.
            OffscreenTarget blurScratchA = null;
            OffscreenTarget blurScratchB = null;
            GaussianBlurShader blurShader = null;
            PostFxShader postFxShader = null; // whole-picture effects (data-driven transition channels), same lazy pattern
            EffectLayerRenderer effectRenderer = null; // effect clips (adjustment layers), same lazy pattern
            OffscreenTarget clipFxTarget = null;       // a clip with its own effect (Clip.clipEffect) is drawn here first
            int screenFbo = 0;                         // where "the frame" draws go: 0, or clipFxTarget while a clip's layer is built
            ClipBlendRenderer blender = null;          // clip blend modes, created on first use
            TransitionMaskRenderer maskRenderer = null; // data-driven mask transitions, same lazy pattern
            ExportEncoder encoder = new ExportEncoder();

            // Frame watchdog: if a single frame's rendering (decode + draw +
            // encode) stalls past Constants.OPENGL_FRAME_RENDER_TIMEOUT_SECONDS,
            // stop the export instead of hanging indefinitely. This is a
            // cooperative check, not a forced kill — it flips the SAME
            // `cancelled` flag the user-facing cancel() uses, which the main
            // loop below already checks at the top of every frame. That means
            // it correctly recovers a Java-side stall (e.g. a decoder that
            // eventually gives up), but it CANNOT interrupt a genuine GPU
            // driver hang (an in-flight native/driver call blocks its Java
            // thread with no way to preempt it) — only an OS-level process
            // kill could, which isn't what this does. Named timeout lives in
            // Constants, not hardcoded here, per Viet's note.
            java.util.concurrent.atomic.AtomicInteger watchdogFrameIndex = new java.util.concurrent.atomic.AtomicInteger(-1);
            java.util.concurrent.atomic.AtomicLong watchdogFrameStartMs = new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());
            java.util.concurrent.atomic.AtomicInteger watchdogTotalFrames = new java.util.concurrent.atomic.AtomicInteger(0);
            long timeoutMs = Constants.OPENGL_FRAME_RENDER_TIMEOUT_SECONDS * 1000L;
            Thread watchdogThread = new Thread(() -> {
                while (!cancelled) {
                    long stuckMs = System.currentTimeMillis() - watchdogFrameStartMs.get();
                    if (watchdogFrameIndex.get() >= 0 && stuckMs > timeoutMs) {
                        report(listener, "OpenGL: frame " + watchdogFrameIndex.get() + "/" + watchdogTotalFrames.get()
                                + " timed out after " + Constants.OPENGL_FRAME_RENDER_TIMEOUT_SECONDS + "s — stopping export");
                        cancel();
                        break;
                    }
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        break;
                    }
                }
            }, "OpenGLEdit-Export-Watchdog");
            watchdogThread.start();

            try {
                shader.init();
                imageShader.init();
                nearKeyframeFromUs = com.vanvatcorporation.doubleclips.helper.FastSpeedup.minStep(context, frameRate) * 1_000_000.0;
                encoder.open(width, height, bitrate, frameRate, /*iFrameIntervalSeconds*/ 1, outputPath);

                long timeoutUsPerStep = 100_000;
                float timelineDuration = timeline != null ? timeline.duration : 0f;
                // Frame count and every timestamp come from integer maths on the frame
                // index, so nothing drifts however long the timeline is.
                int totalFrames = (int) Math.max(1, Math.ceil(timelineDuration * frameRate - 1e-6));
                watchdogTotalFrames.set(totalFrames);

                report(listener, "OpenGL: compositing " + totalFrames + " frames at " + width + "x" + height + " @" + frameRate + "fps");
                profiler = new FrameProfiler(60, System::nanoTime, line -> report(listener, "OpenGL: " + line));

                int frameIndex = 0;
                for (; frameIndex < totalFrames; frameIndex++) {
                    if (cancelled) {
                        report(listener, "OpenGL: export cancelled");
                        break;
                    }
                    watchdogFrameIndex.set(frameIndex);
                    watchdogFrameStartMs.set(System.currentTimeMillis());
                    profiler.frameStart();

                    long outputTimeUs = Math.round(frameIndex * 1_000_000.0 / frameRate);
                    float outputTimeSeconds = (float) (outputTimeUs / 1_000_000.0);

                    List<OpenGLEdit.FrameLayer> layers = edit.computeFrameForTimestamp(timeline, outputTimeSeconds, width, height, stretchToFull);

                    // Close sources for clips no longer active this frame - they
                    // don't recur (clips don't loop/repeat within a track). Both
                    // sides of a transition layer count as active.
                    java.util.Set<EditingActivity.Clip> stillActive =
                            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
                    for (OpenGLEdit.FrameLayer layer : layers) {
                        if (layer.simpleDraw != null) {
                            stillActive.add(layer.simpleDraw.clip);
                        } else if (layer.transition != null) {
                            if (layer.transition.clipACommand != null) stillActive.add(layer.transition.clipACommand.clip);
                            if (layer.transition.clipBCommand != null) stillActive.add(layer.transition.clipBCommand.clip);
                        } // an effect layer holds no source of its own
                    }
                    releaseInactive(activeSources, stillActive);
                    releaseInactive(activeImageSources, stillActive);

                    encoder.makeEncoderSurfaceCurrent();
                    shader.beginFrame(width, height); // clears the frame + enables blending; imageShader/blendShader draw into the same state

                    // Draw layers in EXACT order — this is track stacking order,
                    // and simple/transition layers must interleave correctly, not
                    // be grouped into two passes (see OpenGLEdit.computeFrameForTimestamp).
                    OpenGLEdit.EffectCommand groupEffect = null; // the own effect of the clip whose layers are being drawn into clipFxTarget
                    // Blend modes (Desktop / iOS rules): nothing drawn below = drawn normally; inside a clip's own-effect layer
                    // the mode waits for the finished layer.
                    boolean backdrop = false, backdropBeforeGroup = false;
                    int groupBlend = 0;
                    for (OpenGLEdit.FrameLayer layer : layers) {
                        if (layer.beginClipEffect != null) {
                            backdropBeforeGroup = backdrop;
                            backdrop = false;
                            groupBlend = layer.groupBlendMode;
                            // A clip with its own effect: its layers (one, or a text clip's units) are drawn, blur / post passes
                            // included, into a transparent layer; the effect filters that layer alone; then the layer goes onto the
                            // frame (at the matching end marker).
                            if (clipFxTarget == null) {
                                clipFxTarget = new OffscreenTarget();
                                clipFxTarget.create(width, height);
                            }
                            clipFxTarget.bindForDrawing();
                            clipFxTarget.clearTransparent();
                            screenFbo = clipFxTarget.getFramebufferId();
                            // True alpha in the layer (plain SRC_ALPHA would square it): the clip keeps its opacity.
                            GLES20.glBlendFuncSeparate(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
                            groupEffect = layer.beginClipEffect;
                            continue;
                        }
                        if (layer.endClipEffect) {
                            if (groupEffect != null) {
                                screenFbo = 0;
                                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
                                if (effectRenderer == null) effectRenderer = new EffectLayerRenderer();
                                effectRenderer.applyToLayer(groupEffect, clipFxTarget.getFramebufferId(), width, height);
                                if (groupBlend != 0 && backdropBeforeGroup) {
                                    if (blender == null) blender = new ClipBlendRenderer();
                                    blender.compositeTexture(0, clipFxTarget.getTextureId(), groupBlend, width, height);
                                } else {
                                    effectRenderer.composite(clipFxTarget.getTextureId(), width, height);
                                }
                                groupEffect = null;
                            }
                            backdrop = true;
                            groupBlend = 0;
                            continue;
                        }
                        if (layer.effect != null) {
                            // Adjustment layer: filter everything drawn so far, in place.
                            if (effectRenderer == null) effectRenderer = new EffectLayerRenderer();
                            effectRenderer.apply(layer.effect, width, height);
                            continue;
                        }
                        if (layer.simpleDraw != null) {
                            boolean hasBlur = layer.simpleDraw.blurSigmaPixels > 0f;
                            boolean hasPost = layer.simpleDraw.post != null;
                            int blendMode = groupEffect != null ? 0 : layer.simpleDraw.blendMode;
                            boolean blended = blendMode != 0 && backdrop;
                            int frameFbo = screenFbo;
                            if (blended && (hasBlur || hasPost) && blurScratchA == null) {
                                // made before the blend layer is bound (creating a target binds the default framebuffer)
                                blurScratchA = new OffscreenTarget();
                                blurScratchA.create(width, height);
                                blurScratchB = new OffscreenTarget();
                                blurScratchB.create(width, height);
                                blurShader = new GaussianBlurShader();
                                blurShader.init();
                                postFxShader = new PostFxShader();
                                postFxShader.init();
                            }
                            if (blended) {
                                // The finished clip (blur / post passes included) is built in a layer, then mixed with the frame.
                                if (blender == null) blender = new ClipBlendRenderer();
                                screenFbo = blender.beginLayer(width, height);
                            }
                            if (hasBlur || hasPost) {
                                // Whole-picture effects and / or in-animation blur: render the clip into a scratch layer,
                                // run the post pass (exposure, edge fill / slide, squeeze, motion blur) over it, then the
                                // blur in two passes (H then V). The LAST pass composites straight onto the main frame
                                // (it's just another textured quad draw - blending is already enabled from
                                // shader.beginFrame above, no separate blit needed).
                                if (blurScratchA == null) {
                                    blurScratchA = new OffscreenTarget();
                                    blurScratchA.create(width, height);
                                    blurScratchB = new OffscreenTarget();
                                    blurScratchB.create(width, height);
                                    blurShader = new GaussianBlurShader();
                                    blurShader.init();
                                    postFxShader = new PostFxShader();
                                    postFxShader.init();
                                }

                                blurScratchA.bindForDrawing();
                                blurScratchA.clearTransparent();
                                renderDrawCommand(layer.simpleDraw, shader, imageShader, activeSources, activeImageSources,
                                        reportedNoFrame, reversedClipPaths, projectPath, timeoutUsPerStep, outputTimeSeconds, listener);

                                OffscreenTarget source = blurScratchA, other = blurScratchB;
                                if (hasPost && hasBlur) {
                                    other.bindForDrawing();
                                    other.clearTransparent();
                                    postFxShader.draw(source.getTextureId(), layer.simpleDraw.post, width, height);
                                    OffscreenTarget swap = source; source = other; other = swap;
                                }
                                if (hasBlur) {
                                    other.bindForDrawing();
                                    other.clearTransparent();
                                    blurShader.draw(source.getTextureId(), 1f, 0f, width, height, layer.simpleDraw.blurSigmaPixels);

                                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, screenFbo);
                                    GLES20.glViewport(0, 0, width, height);
                                    blurShader.draw(other.getTextureId(), 0f, 1f, width, height, layer.simpleDraw.blurSigmaPixels);
                                } else {
                                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, screenFbo);
                                    GLES20.glViewport(0, 0, width, height);
                                    postFxShader.draw(source.getTextureId(), layer.simpleDraw.post, width, height);
                                }
                            } else {
                                renderDrawCommand(layer.simpleDraw, shader, imageShader, activeSources, activeImageSources,
                                        reportedNoFrame, reversedClipPaths, projectPath, timeoutUsPerStep, outputTimeSeconds, listener);
                            }
                            if (blended) {
                                screenFbo = frameFbo;
                                blender.composite(frameFbo, blendMode);
                            }
                            backdrop = true;
                            continue;
                        }

                        // Transition: render each side to its own full-canvas
                        // transparent layer, then blend those two layers - NOT
                        // the raw clip textures - onto the main frame. This is
                        // what makes it match FFmpeg's xfade (see the class
                        // comment above OffscreenTarget).
                        if (transitionLayerA == null) {
                            transitionLayerA = new OffscreenTarget();
                            transitionLayerA.create(width, height);
                            transitionLayerB = new OffscreenTarget();
                            transitionLayerB.create(width, height);
                            blendShader = new TransitionBlendShader();
                            blendShader.init();
                        }

                        OpenGLEdit.TransitionCommand transition = layer.transition;

                        transitionLayerA.bindForDrawing();
                        transitionLayerA.clearTransparent();
                        if (transition.clipACommand != null) {
                            if (transition.clipAEffect != null) GLES20.glBlendFuncSeparate(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
                            renderDrawCommand(transition.clipACommand, shader, imageShader, activeSources, activeImageSources,
                                    reportedNoFrame, reversedClipPaths, projectPath, timeoutUsPerStep, outputTimeSeconds, listener);
                            if (transition.clipAEffect != null) {
                                // Its own effect filters this side's layer alone, before the two are blended.
                                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
                                if (effectRenderer == null) effectRenderer = new EffectLayerRenderer();
                                effectRenderer.applyToLayer(transition.clipAEffect, transitionLayerA.getFramebufferId(), width, height);
                            }
                        }

                        transitionLayerB.bindForDrawing();
                        transitionLayerB.clearTransparent();
                        if (transition.clipBCommand != null) {
                            if (transition.clipBEffect != null) GLES20.glBlendFuncSeparate(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
                            renderDrawCommand(transition.clipBCommand, shader, imageShader, activeSources, activeImageSources,
                                    reportedNoFrame, reversedClipPaths, projectPath, timeoutUsPerStep, outputTimeSeconds, listener);
                            if (transition.clipBEffect != null) {
                                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
                                if (effectRenderer == null) effectRenderer = new EffectLayerRenderer();
                                effectRenderer.applyToLayer(transition.clipBEffect, transitionLayerB.getFramebufferId(), width, height);
                            }
                        }

                        // Back to the main frame's own framebuffer - still the
                        // same EGL context/surface the whole time, only the FBO
                        // binding changed, so no eglMakeCurrent is needed here.
                        int transitionBlend = groupEffect != null ? 0 : transition.blendMode();
                        boolean transitionBlended = transitionBlend != 0 && backdrop;
                        if (transitionBlended && maskRenderer == null && transition.mask != null) maskRenderer = new TransitionMaskRenderer();
                        if (transitionBlended) {
                            if (blender == null) blender = new ClipBlendRenderer();
                            blender.beginLayer(width, height);       // the transition's result is built here, then blended
                        } else {
                            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
                            GLES20.glViewport(0, 0, width, height);
                        }
                        if (transition.mask != null) {
                            // Data-driven mask style: B revealed through the style's mask shape.
                            if (maskRenderer == null) maskRenderer = new TransitionMaskRenderer();
                            maskRenderer.draw(transitionLayerA.getTextureId(), transitionLayerB.getTextureId(), transition.mask, width, height);
                        } else {
                            blendShader.draw(transitionLayerA.getTextureId(), transitionLayerB.getTextureId(),
                                    transition.progress, TransitionBlendShader.styleToId(transition.style));
                        }
                        if (transitionBlended) blender.composite(0, transitionBlend);
                        backdrop = true;
                    }

                    profiler.begin(FrameProfiler.ENCODE);
                    encoder.swapAndPresent(outputTimeUs * 1000L);
                    profiler.end(FrameProfiler.ENCODE);
                    profiler.frameEnd();

                    if (listener != null) {
                        if (frameIndex % 5 == 0) listener.onProgress(frameIndex, totalFrames);
                        if (frameIndex % 30 == 0 && frameIndex > 0) {
                            listener.onLog("OpenGL: frame " + frameIndex + "/" + totalFrames + " (t=" + String.format(java.util.Locale.US, "%.2f", outputTimeSeconds) + "s)");
                        }
                    }
                }

                if (listener != null) listener.onProgress(frameIndex, totalFrames);
                report(listener, "OpenGL: " + profiler.summary());
                report(listener, "OpenGL: timeline export finished, " + frameIndex + " frames -> " + outputPath);
            } catch (IOException e) {
                LoggingManager.LogExceptionToNoteOverlay(context, e);
            } finally {
                watchdogThread.interrupt();
                for (ClipFrameSource source : activeSources.values()) {
                    source.release();
                }
                for (ImageFrameSource source : activeImageSources.values()) {
                    source.release();
                }
                if (textCache != null) {
                    textCache.closeAll();
                    textCache = null;
                }
                if (maskTextures != null) {
                    maskTextures.release();
                    maskTextures = null;
                }
                if (opticalFlow != null) {
                    opticalFlow.close();
                    opticalFlow = null;
                }
                if (transitionLayerA != null) transitionLayerA.release();
                if (transitionLayerB != null) transitionLayerB.release();
                if (blurScratchA != null) blurScratchA.release();
                if (blurScratchB != null) blurScratchB.release();
                if (effectRenderer != null) effectRenderer.release();
                if (blender != null) blender.release();
                if (clipFxTarget != null) clipFxTarget.release();
                if (maskRenderer != null) maskRenderer.release();
                encoder.close();
            }
        });
    }

    /**
     * Opens (if needed), advances (video only), and draws one clip's
     * DrawCommand into whatever framebuffer is currently bound — the main
     * encoder surface for a normal draw, or an OffscreenTarget for one side of
     * a transition. Returns true if something was actually drawn.
     */
    /** Rasterised text textures for TEXT clips; created on first use on the GL thread, freed when the export ends. */
    private TextTextureCache textCache;
    /** Mask pictures of clip masks (see ClipMaskTextures), created on first use, freed with the text cache. */
    private ClipMaskTextures maskTextures;

    /** The mask picture of this command's clip for this frame (a GL texture), or 0 when it has no mask. The export draws at canvas size. */
    private int maskTextureOf(OpenGLEdit.DrawCommand cmd) {
        if (cmd.mask == null) return 0;
        if (maskTextures == null) maskTextures = new ClipMaskTextures();
        return maskTextures.textureFor(cmd.mask, 1f, ClipMaskTextures.EXPORT_CAP);
    }

    /** Where the export's time goes; printed to the export log every 60 frames and once at the end. */
    private FrameProfiler profiler;

    private boolean renderDrawCommand(OpenGLEdit.DrawCommand cmd, TransformShader shader, ImageTransformShader imageShader,
                                       java.util.Map<EditingActivity.Clip, ClipFrameSource> activeSources,
                                       java.util.Map<EditingActivity.Clip, ImageFrameSource> activeImageSources,
                                       java.util.Set<EditingActivity.Clip> reportedNoFrame,
                                       java.util.Map<EditingActivity.Clip, String> reversedClipPaths,
                                       String projectPath, long timeoutUsPerStep, float outputTimeSeconds, ExportListener listener) {
        shader.setCrop(cmd, true);
        imageShader.setCrop(cmd, false);
        if (cmd.clip.type == EditingActivity.ClipType.TEXT) {
            if (textCache == null) textCache = new TextTextureCache();
            int textTexture = cmd.textUnit == null ? textCache.texture(cmd.clip) : textCache.unitTexture(cmd.clip, cmd.textUnit);
            if (textTexture == 0) return false;
            imageShader.setMask(maskTextureOf(cmd), cmd.mask != null && cmd.mask.shaderInvert());
            imageShader.drawClip(textTexture, cmd.mvpMatrix, cmd.opacity,
                    cmd.hueDegrees, cmd.saturation, cmd.brightness, cmd.temperatureKelvin,
                    cmd.unfoldTopWidth, cmd.unfoldBottomWidth, cmd.unfoldHeight, cmd.contrast);
            return true;
        }
        if (cmd.clip.type == EditingActivity.ClipType.IMAGE) {
            ImageFrameSource imageSource = activeImageSources.get(cmd.clip);
            if (imageSource == null) {
                imageSource = new ImageFrameSource(cmd.clip.getAbsolutePath(projectPath));
                try {
                    imageSource.open();
                } catch (IOException | RuntimeException e) {
                    if (reportedNoFrame.add(cmd.clip)) {
                        report(listener, "OpenGL: could not open an image clip, it will be missing from the export: " + e.getMessage());
                    }
                    return false;
                }
                activeImageSources.put(cmd.clip, imageSource);
            }
            imageShader.setMask(maskTextureOf(cmd), cmd.mask != null && cmd.mask.shaderInvert());
            imageShader.setChromaKeys(cmd.chromaKeys);
            imageShader.setGrade(cmd.grade);
            double imageLocal = outputTimeSeconds - cmd.clip.startTime;
            try { imageLocal = cmd.clip.timeMap().sourceOffset(Math.max(0, imageLocal)); } catch (RuntimeException ignored) { }
            imageShader.drawClip(imageSource.textureAt(imageLocal), cmd.mvpMatrix, cmd.opacity,
                    cmd.hueDegrees, cmd.saturation, cmd.brightness, cmd.temperatureKelvin,
                    cmd.unfoldTopWidth, cmd.unfoldBottomWidth, cmd.unfoldHeight, cmd.contrast);
            return true;
        }

        ClipFrameSource source = activeSources.get(cmd.clip);
        if (source == null) {
            String overridePath = reversedClipPaths != null ? reversedClipPaths.get(cmd.clip) : null;
            String sourcePath = overridePath != null ? overridePath : cmd.clip.getAbsolutePath(projectPath);
            source = new ClipFrameSource(sourcePath);
            source.nearKeyframeFromUs = nearKeyframeFromUs;
            // A reversed clip is read from the project's reversed copy of its source (ReverseMap); remember how long the copy is
            // for the time mapping below.
            if (cmd.clip.type == EditingActivity.ClipType.VIDEO && cmd.clip.isReverse() && overridePath != null
                    && ReverseMap.isCacheName(new java.io.File(overridePath).getName())) {
                source.reverseCopyLength = ReverseCopies.videoLength(overridePath);
            }
            long diagOpenStart = System.nanoTime();
            try {
                source.open();
                report(listener, "OpenGL: opened " + new java.io.File(sourcePath).getName() + " at output t="
                        + String.format(java.util.Locale.US, "%.2f", outputTimeSeconds) + "s in "
                        + (System.nanoTime() - diagOpenStart) / 1_000_000L + " ms (" + source.diagFormat + ")");
            } catch (IOException | RuntimeException e) {
                if (reportedNoFrame.add(cmd.clip)) {
                    report(listener, "OpenGL: could not open a clip, it will be missing from the export: " + e.getMessage());
                }
                return false;
            }
            if (cmd.motion != null) {
                if (glEs3 && opticalFlow().ready()) {
                    source.enableFrames();
                } else if (motionWarned.add(cmd.clip)) {
                    report(listener, "OpenGL: optical flow / motion blur are not available here ("
                            + (glEs3 ? opticalFlow().failure() : "no OpenGL ES 3.0 context") + "), the clip is exported without them");
                }
            }
            activeSources.put(cmd.clip, source);
        }

        // cmd.localSourceTimeSeconds of a reversed clip is the source time ELAPSED since its in-point (it plays its trimmed range from
        // the end backwards); in the reversed copy that is ReverseMap.copyTime. Anything else is already a position in the file.
        double localSourceSeconds = cmd.localSourceTimeSeconds;
        if (source.reverseCopyLength > 0) {
            localSourceSeconds = ReverseMap.copyTime(source.reverseCopyLength, cmd.clip.originalDuration, cmd.clip.endClipTrim, localSourceSeconds);
        }
        long localSourceTimeUs = Math.round(localSourceSeconds * 1_000_000.0);
        if (profiler != null) profiler.begin(FrameProfiler.DECODE);
        long diagAdvanceStart = System.nanoTime();
        final boolean motionOn = cmd.motion != null && source.framesKept();
        // Optical flow draws between a frame and the one after it, so the decode runs one frame interval ahead of the time.
        boolean gotFrame = source.advanceToTime(motionOn && cmd.motion.flow ? localSourceTimeUs + source.lookaheadUs() : localSourceTimeUs,
                timeoutUsPerStep);
        long diagAdvanceMs = (System.nanoTime() - diagAdvanceStart) / 1_000_000L;
        if (profiler != null) profiler.end(FrameProfiler.DECODE);
        if (!source.diagFirstFrameLogged) {
            source.diagFirstFrameLogged = true;
            report(listener, "OpenGL: first frame of " + new java.io.File(cmd.clip.getAbsolutePath(projectPath)).getName()
                    + " took " + diagAdvanceMs + " ms (source time " + localSourceTimeUs / 1000 + " ms"
                    + (source.diagSeeked ? ", jumped to the keyframe before it" : ", from the start") + ")");
        } else if (diagAdvanceMs >= 80) {
            report(listener, "OpenGL: slow decode " + diagAdvanceMs + " ms at output t="
                    + String.format(java.util.Locale.US, "%.2f", outputTimeSeconds) + "s, source time " + localSourceTimeUs / 1000
                    + " ms (" + new java.io.File(cmd.clip.getAbsolutePath(projectPath)).getName() + ")");
        }
        if (!gotFrame) {
            // Only when the decoder never produced a single frame.
            // Reported once per clip, not once per frame.
            if (reportedNoFrame.add(cmd.clip)) {
                report(listener, "OpenGL: a clip produced no frames (from output t=" + outputTimeSeconds + "s)");
            }
            return false;
        }

        if (motionOn) {
            int motionTexture = motionPicture(source, cmd.motion, localSourceTimeUs);
            if (motionTexture != 0) {
                // The made picture is a plain texture, drawn like an image clip's: mask, chroma key, grade and transform all apply.
                imageShader.setMask(maskTextureOf(cmd), cmd.mask != null && cmd.mask.shaderInvert());
                imageShader.setChromaKeys(cmd.chromaKeys);
                imageShader.setGrade(cmd.grade);
                imageShader.drawClip(motionTexture, cmd.mvpMatrix, cmd.opacity,
                        cmd.hueDegrees, cmd.saturation, cmd.brightness, cmd.temperatureKelvin,
                        cmd.unfoldTopWidth, cmd.unfoldBottomWidth, cmd.unfoldHeight, cmd.contrast);
                return true;
            }
        }
        shader.setMask(maskTextureOf(cmd), cmd.mask != null && cmd.mask.shaderInvert());
        shader.setChromaKeys(cmd.chromaKeys);
        shader.setGrade(cmd.grade);
        shader.drawClip(source.getTextureId(), source.getTexTransformMatrix(), cmd.mvpMatrix, cmd.opacity,
                cmd.hueDegrees, cmd.saturation, cmd.brightness, cmd.temperatureKelvin,
                cmd.unfoldTopWidth, cmd.unfoldBottomWidth, cmd.unfoldHeight, cmd.contrast);
        return true;
    }


    /**
     * The picture of a clip with optical flow and/or motion blur at {@code sourceTimeUs}: the frame before and the frame after
     * it (the source keeps both), the in-between picture made from them, the streak drawn on it. 0 = nothing to draw this way
     * (the caller draws the decoded frame as it is).
     */
    private int motionPicture(ClipFrameSource source, ClipMotionFrame motion, long sourceTimeUs) {
        if (!source.hasCurrentFrame()) return 0;
        if (!source.hasPreviousFrame()) return source.currentFrameTexture();   // the clip's first frame: nothing to follow yet
        OpticalFlowGl.State state = source.motionState;
        if (state == null) {
            state = opticalFlow().createState(source.pairWidth(), source.pairHeight());
            source.motionState = state;
        }
        double alpha = 1.0;   // without optical flow the picture is the current frame, only smeared along the motion before it
        if (motion.flow) {
            long a = source.previousFramePtsUs(), b = source.currentFramePtsUs();
            alpha = b > a ? Math.max(0.0, Math.min(1.0, (sourceTimeUs - a) / (double) (b - a))) : 1.0;
        }
        OpticalFlowGl.Blur blur = motion.smears() ? new OpticalFlowGl.Blur(motion.blurLength, motion.blend, motion.direction, motion.passes) : null;
        return opticalFlow().render(state, source.frameSerial(), source.previousFrameTexture(), source.currentFrameTexture(),
                alpha, motion.flow, motion.blendOnly, motion.glitch, blur);
    }

    /** Releases and removes every entry whose clip is not in stillActive. Shared by the video and image source maps. */
    private <T> void releaseInactive(java.util.Map<EditingActivity.Clip, T> sources, java.util.Set<EditingActivity.Clip> stillActive) {
        java.util.Iterator<java.util.Map.Entry<EditingActivity.Clip, T>> it = sources.entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<EditingActivity.Clip, T> entry = it.next();
            if (!stillActive.contains(entry.getKey())) {
                Object value = entry.getValue();
                if (value instanceof ClipFrameSource) ((ClipFrameSource) value).release();
                else if (value instanceof ImageFrameSource) ((ImageFrameSource) value).release();
                it.remove();
            }
        }
    }

    /** Persistent log always; on-screen log too when a listener is attached. */
    /**
     * Loads the bundled clip animations (idempotent) and warns once per unusable animation used by
     * this timeline: an id that isn't installed, or one of the wrong direction (an "out" animation in
     * the in slot or the reverse). Such a clip exports WITHOUT that animation (OpenGLEdit.animationFor) -
     * this makes that visible instead of silent.
     */
    private void prepareClipAnimations(EditingActivity.Timeline timeline, ExportListener listener) {
        for (String problem : ClipAnimationAssets.loadAll(context)) {
            report(listener, "OpenGL: animation file problem - " + problem);
        }
        if (timeline == null || timeline.tracks == null) return;
        java.util.Set<String> warned = new java.util.HashSet<>();
        for (EditingActivity.Track track : timeline.tracks) {
            if (track == null || track.clips == null) continue;
            for (EditingActivity.Clip clip : track.clips) {
                if (clip == null) continue;
                warnIfUnusable(clip.inAnimation, ClipAnimation.Direction.IN, warned, listener);
                warnIfUnusable(clip.outAnimation, ClipAnimation.Direction.OUT, warned, listener);
                for (EditingActivity.AnimationClip text : new EditingActivity.AnimationClip[]{clip.textInAnimation, clip.textOutAnimation, clip.textLoopAnimation}) {
                    if (text == null || text.type == null || SharedPackage.textAnimation(text.type) != null || !warned.add("text:" + text.type)) continue;
                    report(listener, "OpenGL: text animation '" + text.type + "' is not installed - clips using it export without it");
                }
            }
        }
    }

    private void warnIfUnusable(EditingActivity.AnimationClip slot, ClipAnimation.Direction wanted,
                                java.util.Set<String> warned, ExportListener listener) {
        if (slot == null || slot.type == null || slot.type.isEmpty() || "none".equals(slot.type)) return;
        if (!warned.add(wanted.json + ":" + slot.type)) return;
        ClipAnimation def = ClipAnimationLoader.get(slot.type);
        if (def == null) {
            report(listener, "OpenGL: " + wanted.json + "-animation '" + slot.type + "' is not installed - clips using it export without it");
        } else if (def.getDirection() != wanted) {
            report(listener, "OpenGL: animation '" + slot.type + "' is an " + def.getDirection().json + " animation - it can't be used as an "
                    + wanted.json + "-animation");
        }
    }

    private void report(ExportListener listener, String message) {
        LoggingManager.LogToPersistentDataPath(context, "OpenGLEditNative: " + message);
        if (listener != null) listener.onLog(message);
    }
}
