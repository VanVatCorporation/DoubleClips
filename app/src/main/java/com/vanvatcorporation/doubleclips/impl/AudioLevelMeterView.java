package com.vanvatcorporation.doubleclips.impl;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The two level bars (left / right) next to the preview's play button. Each clip that is playing reports the peaks of the sound it
 * writes ({@link #feed}); the bars show the sum of what was reported in the last moments, rise at once and fall back smoothly,
 * and go from green through yellow to red the louder it gets (a bar is a window onto one fixed gradient).
 */
public class AudioLevelMeterView extends View {

    // ---- what the clips report (any thread) ----------------------------------------------------------

    private static final long FRESH_NANOS = 110_000_000L;      // a report counts for this long
    private static final class Peak { volatile float left, right; volatile long at; }
    private static final Map<Object, Peak> PEAKS = new ConcurrentHashMap<>();

    /** A clip played a block of interleaved 16 bit PCM ({@code byteLength} bytes, little endian). */
    public static void feed(Object source, byte[] pcm, int byteLength, int channels) {
        if (pcm == null || channels < 1) return;
        int frames = Math.min(byteLength, pcm.length) / (2 * channels);
        int l = 0, r = 0;
        for (int f = 0; f < frames; f++) {
            int i = f * channels * 2;
            int a = Math.abs((short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8)));
            int b = a;
            if (channels > 1) b = Math.abs((short) ((pcm[i + 2] & 0xFF) | (pcm[i + 3] << 8)));
            if (a > l) l = a;
            if (b > r) r = b;
        }
        report(source, l, r);
    }

    /** The same for samples already as shorts ({@code count} of them, interleaved). */
    public static void feed(Object source, short[] pcm, int count, int channels) {
        if (pcm == null || channels < 1) return;
        int frames = Math.min(count, pcm.length) / channels;
        int l = 0, r = 0;
        for (int f = 0; f < frames; f++) {
            int a = Math.abs(pcm[f * channels]);
            int b = channels > 1 ? Math.abs(pcm[f * channels + 1]) : a;
            if (a > l) l = a;
            if (b > r) r = b;
        }
        report(source, l, r);
    }

    private static void report(Object source, int l, int r) {
        Peak p = PEAKS.get(source);
        if (p == null) {
            p = new Peak();
            PEAKS.put(source, p);
        }
        p.left = l / 32768f;
        p.right = r / 32768f;
        p.at = System.nanoTime();
    }

    /** A clip stopped for good. */
    public static void forget(Object source) {
        PEAKS.remove(source);
    }

    /** Sums what the clips reported lately (0 ... 1, linear) into {@code lr}. */
    static void read(float[] lr) {
        lr[0] = 0f;
        lr[1] = 0f;
        long now = System.nanoTime();
        for (Iterator<Peak> it = PEAKS.values().iterator(); it.hasNext(); ) {
            Peak p = it.next();
            long age = now - p.at;
            if (age > 2_000_000_000L) { it.remove(); continue; }
            if (age > FRESH_NANOS) continue;
            lr[0] += p.left;
            lr[1] += p.right;
        }
        lr[0] = Math.min(1f, lr[0]);
        lr[1] = Math.min(1f, lr[1]);
    }

    // ---- the view -----------------------------------------------------------------------------------

    private static final double FLOOR_DB = -48.0;
    private static final float FALL_PER_SECOND = 1.4f;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float[] raw = new float[2];
    private float left, right;
    private long lastFrame;

    public AudioLevelMeterView(Context context) { super(context); init(); }
    public AudioLevelMeterView(Context context, AttributeSet attrs) { super(context, attrs); init(); }
    public AudioLevelMeterView(Context context, AttributeSet attrs, int defStyle) { super(context, attrs, defStyle); init(); }

    private void init() {
        track.setColor(Color.argb(40, 255, 255, 255));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        fill.setShader(new LinearGradient(0, h, 0, 0,
                new int[]{Color.parseColor("#27C93F"), Color.parseColor("#7FD62A"), Color.parseColor("#F5C518"), Color.parseColor("#FF3B30")},
                new float[]{0f, 0.6f, 0.8f, 1f}, Shader.TileMode.CLAMP));
    }

    /** 0 ... 1 for a linear level: -48 dB and below is 0, 0 dB is 1. */
    static float toFraction(float linear) {
        if (linear <= 0f) return 0f;
        double db = 20.0 * Math.log10(linear);
        return (float) Math.max(0.0, Math.min(1.0, (db - FLOOR_DB) / -FLOOR_DB));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        read(raw);
        left = Math.max(toFraction(raw[0]), left - FALL_PER_SECOND * dt);
        right = Math.max(toFraction(raw[1]), right - FALL_PER_SECOND * dt);

        float w = getWidth(), h = getHeight();
        float gap = 3f * getResources().getDisplayMetrics().density;
        float barW = Math.max(2f, (w - gap) / 2f);
        float x0 = (w - (2 * barW + gap)) / 2f;
        float[] levels = {left, right};
        for (int i = 0; i < 2; i++) {
            float x = x0 + i * (barW + gap);
            rect.set(x, 0, x + barW, h);
            canvas.drawRoundRect(rect, barW / 2f, barW / 2f, track);
            float height = h * levels[i];
            if (height > 0.5f) {
                canvas.save();
                canvas.clipRect(x, h - height, x + barW, h);
                canvas.drawRoundRect(rect, barW / 2f, barW / 2f, fill);
                canvas.restore();
            }
        }
        // redraw while something is still moving; a started playback invalidates it again through the next report
        if (left > 0.002f || right > 0.002f || raw[0] > 0f || raw[1] > 0f) postInvalidateOnAnimation();
        else idle = true;
    }

    private boolean idle;

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // an idle meter does not redraw by itself: poll lightly so a playing clip lights it up
        postDelayed(poll, 50);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(poll);
        super.onDetachedFromWindow();
    }

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            read(raw);
            if (idle && (raw[0] > 0f || raw[1] > 0f)) {
                idle = false;
                invalidate();
            }
            postDelayed(this, 50);
        }
    };
}
